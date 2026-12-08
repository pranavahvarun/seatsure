package com.seatsure.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {

    long countByPublishedAtIsNull();

    /** Oldest unsent events, locked. SKIP LOCKED lets several relay instances share the work safely. */
    @Query(value = """
            SELECT * FROM outbox
             WHERE published_at IS NULL
             ORDER BY created_at
             LIMIT :batch
             FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> lockUnpublished(@Param("batch") int batch);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE outbox SET published_at = now() WHERE id IN (:ids)", nativeQuery = true)
    int markPublished(@Param("ids") Collection<UUID> ids);
}
