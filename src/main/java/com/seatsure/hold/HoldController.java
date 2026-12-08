package com.seatsure.hold;

import com.seatsure.hold.HoldDtos.CreateHoldRequest;
import com.seatsure.hold.HoldDtos.HoldResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.UUID;

/** Users are identified by an X-User-Id header for now (real login is out of scope). */
@RestController
public class HoldController {

    private final HoldService service;

    public HoldController(HoldService service) { this.service = service; }

    // POST /events/1/holds   {"seatIds":[1,2]}   -> 201 Created, or 409 if a seat is taken
    @PostMapping("/events/{eventId}/holds")
    public ResponseEntity<HoldResponse> create(@PathVariable long eventId,
                                               @RequestHeader("X-User-Id") String userId,
                                               @Valid @RequestBody CreateHoldRequest req) {
        HoldResponse hold = service.createHold(eventId, userId, req.seatIds());
        return ResponseEntity.created(URI.create("/holds/" + hold.holdId())).body(hold);
    }

    // GET /holds/{id} -> 200, or 404 if not yours / doesn't exist
    @GetMapping("/holds/{holdId}")
    public HoldResponse get(@PathVariable UUID holdId, @RequestHeader("X-User-Id") String userId) {
        return service.getHold(holdId, userId);
    }

    // DELETE /holds/{id} -> 204 No Content; seats go back on sale immediately
    @DeleteMapping("/holds/{holdId}")
    public ResponseEntity<Void> cancel(@PathVariable UUID holdId, @RequestHeader("X-User-Id") String userId) {
        service.cancelHold(holdId, userId);
        return ResponseEntity.noContent().build();
    }
}
