package com.seatsure.booking;

import com.seatsure.booking.BookingDtos.BookingResponse;
import com.seatsure.booking.BookingDtos.ConfirmResult;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.UUID;

@RestController
public class BookingController {

    private final BookingService service;

    public BookingController(BookingService service) { this.service = service; }

    /**
     * POST /holds/{id}/confirm  with headers X-User-Id and Idempotency-Key.
     * 201 = new booking. 200 = a retry with the same key; the original booking is returned.
     */
    @PostMapping("/holds/{holdId}/confirm")
    public ResponseEntity<BookingResponse> confirm(@PathVariable UUID holdId,
                                                   @RequestHeader("X-User-Id") String userId,
                                                   @RequestHeader("Idempotency-Key") String idempotencyKey) {
        ConfirmResult r = service.confirm(holdId, userId, idempotencyKey);
        if (r.replayed()) {
            return ResponseEntity.status(HttpStatus.OK).header("Idempotent-Replayed", "true").body(r.booking());
        }
        return ResponseEntity.created(URI.create("/bookings/" + r.booking().bookingId())).body(r.booking());
    }

    @GetMapping("/bookings/{bookingId}")
    public BookingResponse get(@PathVariable UUID bookingId, @RequestHeader("X-User-Id") String userId) {
        return service.get(bookingId, userId);
    }
}
