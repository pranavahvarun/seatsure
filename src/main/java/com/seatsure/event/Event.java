package com.seatsure.event;

import jakarta.persistence.*;
import java.time.OffsetDateTime;

@Entity
@Table(name = "event")
public class Event {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String venue;

    @Column(name = "starts_at", nullable = false)
    private OffsetDateTime startsAt;

    protected Event() { }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getVenue() { return venue; }
    public OffsetDateTime getStartsAt() { return startsAt; }
}
