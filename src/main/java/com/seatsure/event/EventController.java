package com.seatsure.event;

import com.seatsure.event.EventDtos.EventResponse;
import com.seatsure.event.EventDtos.SeatMapResponse;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/events")
public class EventController {

    private final EventService service;

    public EventController(EventService service) { this.service = service; }

    @GetMapping
    public List<EventResponse> list() { return service.listEvents(); }

    @GetMapping("/{id}")
    public EventResponse get(@PathVariable long id) { return service.getEvent(id); }

    @GetMapping("/{id}/seats")
    public SeatMapResponse seats(@PathVariable long id) { return service.getSeatMap(id); }
}
