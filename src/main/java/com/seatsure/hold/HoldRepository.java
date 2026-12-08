package com.seatsure.hold;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface HoldRepository extends JpaRepository<Hold, UUID> {

    /** Load a hold and lock its row (SELECT ... FOR UPDATE) so the expiry job can't touch it meanwhile. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from Hold h where h.id = :id")
    Optional<Hold> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Grab a batch of expired holds and LOCK them. SKIP LOCKED = if another app instance is
     * already processing a row, skip it instead of waiting, so two instances never fight.
     */
    @Query(value = """
            SELECT id FROM hold
             WHERE status = 'ACTIVE' AND expires_at < now()
             ORDER BY expires_at
             LIMIT :batch
             FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<UUID> lockExpiredHolds(@Param("batch") int batch);

    /**
     * Start the hold's timer using the DATABASE clock. Every expiry decision (the expiry job and
     * confirm) also uses the database clock, so app servers with drifting clocks can't disagree.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE hold SET expires_at = now() + make_interval(secs => :ttlSeconds) WHERE id = :id",
            nativeQuery = true)
    int startTimer(@Param("id") UUID id, @Param("ttlSeconds") double ttlSeconds);

    /** true if the hold's time is up, judged by the database clock. */
    @Query(value = "SELECT expires_at <= now() FROM hold WHERE id = :id", nativeQuery = true)
    boolean isExpiredByDbClock(@Param("id") UUID id);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE hold SET status = 'EXPIRED' WHERE id IN (:ids)", nativeQuery = true)
    int markExpired(@Param("ids") Collection<UUID> ids);
}
