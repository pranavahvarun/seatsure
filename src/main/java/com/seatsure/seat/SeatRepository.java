package com.seatsure.seat;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SeatRepository extends JpaRepository<Seat, Long> {

    // Spring builds the SQL from the method name:
    // SELECT * FROM seat WHERE event_id = ? ORDER BY row_label, seat_number
    List<Seat> findByEventIdOrderByRowLabelAscSeatNumberAsc(Long eventId);
}
