package com.seatsure.event;

import com.seatsure.seat.Seat;
import com.seatsure.seat.SeatStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** What the API sends back (kept separate from database entities). */
public final class EventDtos {
    private EventDtos() { }

    public record EventResponse(Long id, String name, String venue, OffsetDateTime startsAt) {
        static EventResponse from(Event e) {
            return new EventResponse(e.getId(), e.getName(), e.getVenue(), e.getStartsAt());
        }
    }

    public record SeatResponse(Long id, String row, int number, BigDecimal price, SeatStatus status) {
        static SeatResponse from(Seat s) {
            return new SeatResponse(s.getId(), s.getRowLabel(), s.getSeatNumber(), s.getPrice(), s.getStatus());
        }
    }

    public record SeatMapResponse(Long eventId, int total, long available, long held, long booked,
                                  List<SeatResponse> seats) { }
}
