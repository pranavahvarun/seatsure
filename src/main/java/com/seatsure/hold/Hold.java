package com.seatsure.hold;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A short reservation: "these seats are mine for the next few minutes while I pay". */
@Entity
@Table(name = "hold")
public class Hold {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)     // random, unguessable id
    private UUID id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "user_id", nullable = false)
    private String userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private HoldStatus status;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected Hold() { }

    public Hold(Long eventId, String userId, OffsetDateTime expiresAt) {
        this.eventId = eventId;
        this.userId = userId;
        this.status = HoldStatus.ACTIVE;
        this.expiresAt = expiresAt;
        this.createdAt = OffsetDateTime.now();
    }

    public boolean isExpired() { return OffsetDateTime.now().isAfter(expiresAt); }
    public void cancel() { this.status = HoldStatus.CANCELLED; }
    public void confirm() { this.status = HoldStatus.CONFIRMED; }

    public UUID getId() { return id; }
    public Long getEventId() { return eventId; }
    public String getUserId() { return userId; }
    public HoldStatus getStatus() { return status; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
}
