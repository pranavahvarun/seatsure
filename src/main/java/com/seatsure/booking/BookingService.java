package com.seatsure.booking;

import com.seatsure.booking.BookingDtos.BookedSeat;
import com.seatsure.booking.BookingDtos.BookingResponse;
import com.seatsure.booking.BookingDtos.ConfirmResult;
import com.seatsure.common.BadRequestException;
import com.seatsure.common.ConflictException;
import com.seatsure.common.GoneException;
import com.seatsure.common.NotFoundException;
import com.seatsure.hold.Hold;
import com.seatsure.hold.HoldRepository;
import com.seatsure.hold.HoldStatus;
import com.seatsure.outbox.OutboxEvent;
import com.seatsure.outbox.OutboxRepository;
import com.seatsure.payment.PaymentGateway;
import com.seatsure.seat.Seat;
import com.seatsure.seat.SeatRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class BookingService {

    private final BookingRepository bookings;
    private final HoldRepository holds;
    private final SeatRepository seats;
    private final OutboxRepository outbox;
    private final PaymentGateway payments;

    public BookingService(BookingRepository bookings, HoldRepository holds, SeatRepository seats,
                          OutboxRepository outbox, PaymentGateway payments) {
        this.bookings = bookings;
        this.holds = holds;
        this.seats = seats;
        this.outbox = outbox;
        this.payments = payments;
    }

    /**
     * Turn a hold into a booking. Safe to retry: the same Idempotency-Key always returns the same
     * booking, and is never charged or booked twice.
     */
    @Transactional
    public ConfirmResult confirm(UUID holdId, String userId, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 100) {
            throw new BadRequestException("Idempotency-Key header must be 1-100 characters");
        }

        // 1) Retry? Return the original result instead of doing anything again.
        Optional<ConfirmResult> replay = replayIfSeen(idempotencyKey, holdId, userId);
        if (replay.isPresent()) return replay.get();

        // 2) Lock the hold row so two confirms of the same hold run one after the other.
        Hold hold = holds.findByIdForUpdate(holdId)
                .filter(h -> h.getUserId().equals(userId))
                .orElseThrow(() -> new NotFoundException("hold " + holdId + " not found"));

        // 3) While we waited for the lock, an identical retry may have finished: check again.
        replay = replayIfSeen(idempotencyKey, holdId, userId);
        if (replay.isPresent()) return replay.get();

        // 4) Is the hold still usable?
        if (hold.getStatus() == HoldStatus.CONFIRMED) {
            throw new ConflictException("this hold is already booked (use the original Idempotency-Key to fetch it)");
        }
        if (hold.getStatus() != HoldStatus.ACTIVE || holds.isExpiredByDbClock(holdId)) {   // DB clock, never the app's
            throw new GoneException("hold has expired or was cancelled; please pick your seats again");
        }

        // 5) Charge. If payment fails, nothing below runs and the hold stays ACTIVE, so the user can retry.
        List<Seat> held = seats.findByHoldIdOrderByRowLabelAscSeatNumberAsc(holdId);
        BigDecimal amount = held.stream().map(Seat::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        String paymentRef = payments.charge(userId, amount, idempotencyKey);

        // 6) Seats HELD -> BOOKED, hold -> CONFIRMED, booking row, outbox event: one transaction.
        int booked = seats.markBooked(holdId);
        if (booked != held.size()) {
            throw new ConflictException("seat state changed during checkout; please try again");
        }
        Hold locked = holds.findById(holdId).orElseThrow();      // re-load (repo calls clear the context)
        locked.confirm();
        Booking booking = bookings.save(new Booking(holdId, hold.getEventId(), userId, amount, idempotencyKey));
        outbox.save(new OutboxEvent(booking.getId().toString(), "BookingConfirmed",
                payload(booking, held, paymentRef)));

        return new ConfirmResult(toResponse(booking, held), false);
    }

    @Transactional(readOnly = true)
    public BookingResponse get(UUID bookingId, String userId) {
        Booking b = bookings.findById(bookingId)
                .filter(x -> x.getUserId().equals(userId))
                .orElseThrow(() -> new NotFoundException("booking " + bookingId + " not found"));
        return toResponse(b, seats.findByHoldIdOrderByRowLabelAscSeatNumberAsc(b.getHoldId()));
    }

    private Optional<ConfirmResult> replayIfSeen(String key, UUID holdId, String userId) {
        return bookings.findByIdempotencyKey(key).map(existing -> {
            if (!existing.getHoldId().equals(holdId) || !existing.getUserId().equals(userId)) {
                throw new ConflictException("this Idempotency-Key was already used for a different request");
            }
            List<Seat> s = seats.findByHoldIdOrderByRowLabelAscSeatNumberAsc(existing.getHoldId());
            return new ConfirmResult(toResponse(existing, s), true);
        });
    }

    private BookingResponse toResponse(Booking b, List<Seat> s) {
        List<BookedSeat> list = s.stream()
                .map(x -> new BookedSeat(x.getId(), x.getRowLabel(), x.getSeatNumber(), x.getPrice()))
                .toList();
        return new BookingResponse(b.getId(), b.getHoldId(), b.getEventId(), b.getUserId(),
                b.getStatus(), list, b.getAmount(), b.getCreatedAt());
    }

    private Map<String, Object> payload(Booking b, List<Seat> s, String paymentRef) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bookingId", b.getId().toString());
        m.put("eventId", b.getEventId());
        m.put("userId", b.getUserId());
        m.put("amount", b.getAmount());
        m.put("seats", s.stream().map(x -> x.getRowLabel() + x.getSeatNumber()).toList());
        m.put("paymentRef", paymentRef);
        m.put("createdAt", b.getCreatedAt().toString());
        return m;
    }
}
