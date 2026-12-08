package com.seatsure.event;

import com.seatsure.cache.SeatMapCache;
import com.seatsure.common.NotFoundException;
import com.seatsure.event.EventDtos.EventResponse;
import com.seatsure.event.EventDtos.SeatMapResponse;
import com.seatsure.event.EventDtos.SeatResponse;
import com.seatsure.seat.SeatRepository;
import com.seatsure.seat.SeatStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class EventService {

    private final EventRepository events;
    private final SeatRepository seats;
    private final SeatMapCache cache;

    public EventService(EventRepository events, SeatRepository seats, SeatMapCache cache) {
        this.events = events;
        this.seats = seats;
        this.cache = cache;
    }

    @Transactional(readOnly = true)
    public List<EventResponse> listEvents() {
        return events.findAll().stream().map(EventResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public EventResponse getEvent(long id) {
        return events.findById(id).map(EventResponse::from)
                .orElseThrow(() -> new NotFoundException("event " + id + " not found"));
    }

    /** Served from the Redis cache when possible (see SeatMapCache). */
    public SeatMapResponse getSeatMap(long eventId) {
        return cache.getOrLoad(eventId, () -> loadSeatMap(eventId));
    }

    @Transactional(readOnly = true)
    public SeatMapResponse loadSeatMap(long eventId) {
        getEvent(eventId);   // 404 if the event doesn't exist
        List<SeatResponse> list = seats.findByEventIdOrderByRowLabelAscSeatNumberAsc(eventId)
                .stream().map(SeatResponse::from).toList();
        long available = list.stream().filter(s -> s.status() == SeatStatus.AVAILABLE).count();
        long held      = list.stream().filter(s -> s.status() == SeatStatus.HELD).count();
        long booked    = list.stream().filter(s -> s.status() == SeatStatus.BOOKED).count();
        return new SeatMapResponse(eventId, list.size(), available, held, booked, list);
    }
}
