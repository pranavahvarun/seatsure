package com.seatsure.hold;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class HoldDtos {
    private HoldDtos() { }

    public record CreateHoldRequest(
            @NotEmpty(message = "pick at least one seat")
            @Size(max = 10, message = "you can hold at most 10 seats at once")
            List<@NotNull Long> seatIds) { }

    public record HeldSeat(Long id, String row, int number, BigDecimal price) { }

    public record HoldResponse(UUID holdId, Long eventId, String userId, HoldStatus status,
                               List<HeldSeat> seats, BigDecimal totalAmount,
                               OffsetDateTime expiresAt) { }
}
