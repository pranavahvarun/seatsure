package com.seatsure.seat;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface SeatRepository extends JpaRepository<Seat, Long> {

    List<Seat> findByEventIdOrderByRowLabelAscSeatNumberAsc(Long eventId);

    List<Seat> findByHoldIdOrderByRowLabelAscSeatNumberAsc(UUID holdId);

    long countByEventIdAndIdIn(Long eventId, Collection<Long> ids);

    List<Seat> findByEventIdAndIdIn(Long eventId, Collection<Long> ids);

    /** Pessimistic strategy: lock the rows. ORDER BY id makes every transaction lock in the same order, so no deadlocks. */
    @Query(value = "SELECT * FROM seat WHERE event_id = :eventId AND id IN (:seatIds) ORDER BY id FOR UPDATE",
           nativeQuery = true)
    List<Seat> lockForUpdate(@Param("eventId") long eventId, @Param("seatIds") Collection<Long> seatIds);

    /**
     * THE core of SeatSure: one atomic statement. The check (status = 'AVAILABLE') and the change
     * happen together, so two users can never both win the same seat. Returns how many rows changed.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE seat
               SET status = 'HELD', hold_id = :holdId, version = version + 1
             WHERE event_id = :eventId
               AND id IN (:seatIds)
               AND status = 'AVAILABLE'
            """, nativeQuery = true)
    int holdIfAvailable(@Param("eventId") long eventId,
                        @Param("seatIds") Collection<Long> seatIds,
                        @Param("holdId") UUID holdId);

    /** Payment succeeded: the hold's seats become permanently BOOKED. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE seat
               SET status = 'BOOKED', version = version + 1
             WHERE hold_id = :holdId
               AND status = 'HELD'
            """, nativeQuery = true)
    int markBooked(@Param("holdId") UUID holdId);

    /** Put every seat of these holds back on sale. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE seat
               SET status = 'AVAILABLE', hold_id = NULL, version = version + 1
             WHERE hold_id IN (:holdIds)
               AND status = 'HELD'
            """, nativeQuery = true)
    int releaseHolds(@Param("holdIds") Collection<UUID> holdIds);
}
