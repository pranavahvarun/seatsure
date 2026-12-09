package com.seatsure.seat;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "seat")
public class Seat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "row_label", nullable = false)
    private String rowLabel;

    @Column(name = "seat_number", nullable = false)
    private int seatNumber;

    @Column(nullable = false)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)          // stored as text 'AVAILABLE', not a number
    @Column(nullable = false)
    private SeatStatus status;

    @Column(name = "hold_id")
    private UUID holdId;

    @Version                              // optimistic lock column (used in the locking experiment)
    private long version;

    protected Seat() { }

    public Long getId() { return id; }
    public Long getEventId() { return eventId; }
    public String getRowLabel() { return rowLabel; }
    public int getSeatNumber() { return seatNumber; }
    public BigDecimal getPrice() { return price; }
    public SeatStatus getStatus() { return status; }
    public UUID getHoldId() { return holdId; }

    public boolean isAvailable() { return status == SeatStatus.AVAILABLE; }

    /** Used by the pessimistic and optimistic strategies; Hibernate bumps version on flush. */
    public void holdFor(UUID holdId) {
        this.status = SeatStatus.HELD;
        this.holdId = holdId;
    }
}
