package com.seatsure.hold;

import com.seatsure.common.ConflictException;
import com.seatsure.common.NotFoundException;
import com.seatsure.event.EventRepository;
import com.seatsure.hold.HoldDtos.HeldSeat;
import com.seatsure.hold.HoldDtos.HoldResponse;
import com.seatsure.seat.Seat;
import com.seatsure.seat.SeatRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class HoldService {

    private final HoldRepository holds;
    private final SeatRepository seats;
    private final EventRepository events;
    private final Duration holdTtl;
    private final LockingStrategy locking;

    public HoldService(HoldRepository holds, SeatRepository seats, EventRepository events,
                       @Value("${seatsure.hold.ttl:5m}") Duration holdTtl,
                       @Value("${seatsure.hold.locking:ATOMIC_UPDATE}") LockingStrategy locking) {
        this.holds = holds;
        this.seats = seats;
        this.events = events;
        this.holdTtl = holdTtl;
        this.locking = locking;
    }

    /**
     * Hold seats for one user. All-or-nothing: if even one seat is taken, nothing is held (409).
     */
    @Transactional
    public HoldResponse createHold(long eventId, String userId, List<Long> requestedSeatIds) {
        return createHold(eventId, userId, requestedSeatIds, locking);
    }

    /** Same as above with an explicit locking strategy (used by the comparison test). */
    @Transactional
    public HoldResponse createHold(long eventId, String userId, List<Long> requestedSeatIds, LockingStrategy strategy) {
        if (!events.existsById(eventId)) {
            throw new NotFoundException("event " + eventId + " not found");
        }
        Set<Long> seatIds = new LinkedHashSet<>(requestedSeatIds);        // drop duplicates
        if (seats.countByEventIdAndIdIn(eventId, seatIds) != seatIds.size()) {
            throw new NotFoundException("one or more seats do not exist for event " + eventId);
        }

        // 1) create the hold row (must exist first: seat.hold_id points to it) and start its
        //    timer on the database clock
        Hold hold = holds.saveAndFlush(new Hold(eventId, userId, OffsetDateTime.now().plus(holdTtl)));
        holds.startTimer(hold.getId(), holdTtl.toMillis() / 1000.0);

        // 2) grab the seats; with ATOMIC_UPDATE only rows still AVAILABLE change
        int grabbed = switch (strategy) {
            case ATOMIC_UPDATE -> seats.holdIfAvailable(eventId, seatIds, hold.getId());
            case PESSIMISTIC   -> grabWithRowLocks(eventId, seatIds, hold.getId());
            case OPTIMISTIC    -> grabWithVersionCheck(eventId, seatIds, hold.getId());
        };

        // 3) all-or-nothing: if we didn't get every seat, throw -> @Transactional rolls back
        //    BOTH the seat updates and the hold row. Nothing half-done is left behind.
        if (grabbed != seatIds.size()) {
            throw new ConflictException("some of those seats were just taken by someone else; please pick again");
        }
        return toResponse(holds.findById(hold.getId()).orElseThrow());   // re-read: expiry set by the DB
    }

    /** Lock the rows, check them, update them. Competing buyers block until this transaction ends. */
    private int grabWithRowLocks(long eventId, Set<Long> seatIds, UUID holdId) {
        List<Seat> locked = seats.lockForUpdate(eventId, seatIds);
        if (!locked.stream().allMatch(Seat::isAvailable)) return 0;
        locked.forEach(seat -> seat.holdFor(holdId));
        seats.flush();
        return locked.size();
    }

    /** Read freely, then write with a version check. If anyone changed a seat in between, we lose. */
    private int grabWithVersionCheck(long eventId, Set<Long> seatIds, UUID holdId) {
        List<Seat> found = seats.findByEventIdAndIdIn(eventId, seatIds);
        if (!found.stream().allMatch(Seat::isAvailable)) return 0;
        found.forEach(seat -> seat.holdFor(holdId));
        try {
            seats.flush();               // UPDATE seat ... WHERE id = ? AND version = ?
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new ConflictException("some of those seats were just taken by someone else; please pick again");
        }
        return found.size();
    }

    @Transactional(readOnly = true)
    public HoldResponse getHold(UUID holdId, String userId) {
        Hold hold = holds.findById(holdId)
                .filter(h -> h.getUserId().equals(userId))                // others can't see your hold
                .orElseThrow(() -> new NotFoundException("hold " + holdId + " not found"));
        return toResponse(hold);
    }

    /** User changed their mind: release the seats now instead of waiting for expiry. */
    @Transactional
    public void cancelHold(UUID holdId, String userId) {
        Hold hold = holds.findByIdForUpdate(holdId)
                .filter(h -> h.getUserId().equals(userId))
                .orElseThrow(() -> new NotFoundException("hold " + holdId + " not found"));
        if (hold.getStatus() != HoldStatus.ACTIVE) {
            throw new ConflictException("hold is already " + hold.getStatus());
        }
        hold.cancel();                              // flushed before the next statement runs
        seats.releaseHolds(List.of(holdId));
    }

    /** Called by the expiry job. Returns how many holds it expired. */
    @Transactional
    public int expireBatch(int batchSize) {
        List<UUID> expired = holds.lockExpiredHolds(batchSize);
        if (expired.isEmpty()) return 0;
        holds.markExpired(expired);
        seats.releaseHolds(expired);
        return expired.size();
    }

    private HoldResponse toResponse(Hold hold) {
        List<Seat> held = seats.findByHoldIdOrderByRowLabelAscSeatNumberAsc(hold.getId());
        List<HeldSeat> list = held.stream()
                .map(s -> new HeldSeat(s.getId(), s.getRowLabel(), s.getSeatNumber(), s.getPrice()))
                .toList();
        BigDecimal total = held.stream().map(Seat::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new HoldResponse(hold.getId(), hold.getEventId(), hold.getUserId(), hold.getStatus(),
                list, total, hold.getExpiresAt());
    }
}
