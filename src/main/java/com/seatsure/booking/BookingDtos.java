package com.seatsure.booking;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class BookingDtos {
    private BookingDtos() { }

    public record BookedSeat(Long id, String row, int number, BigDecimal price) { }

    public record BookingResponse(UUID bookingId, UUID holdId, Long eventId, String userId,
                                  BookingStatus status, List<BookedSeat> seats, BigDecimal amount,
                                  OffsetDateTime createdAt) { }

    /** replayed = true when this was a retry and we returned the original booking. */
    public record ConfirmResult(BookingResponse booking, boolean replayed) { }
}
