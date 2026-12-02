package br.com.ateliedigital.outbox.repository;

import br.com.ateliedigital.outbox.model.OutboxEvent;
import br.com.ateliedigital.outbox.model.OutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;



public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    @Query(value = """
            SELECT *
            FROM integration.outbox_event
            WHERE event_type NOT IN (:excludedTypes)
            AND (
                (
                    status = 'PENDING'
                    AND next_attempt_at <= :now
                )
                OR (
                    status = 'PROCESSING'
                    AND locked_until <= :now
                )
            )
            ORDER BY created_at ASC, id ASC
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> findClaimable(
            @Param("now") Instant now,
            @Param("batchSize") int batchSize,
            @Param("excludedTypes") Collection<String> excludedTypes
    );

    /** Quantidade de eventos por tipo e status (metrica {@code atelie.outbox.backlog}). */
    @Query("""
            SELECT e.eventType AS eventType, e.status AS status, COUNT(e) AS total
            FROM OutboxEvent e
            GROUP BY e.eventType, e.status
            """)
    List<BacklogRow> countByTypeAndStatus();

    /** Criacao do evento PENDING mais antigo de cada tipo (metrica {@code atelie.outbox.oldest_pending.age}). */
    @Query("""
            SELECT e.eventType AS eventType, MIN(e.createdAt) AS oldestCreatedAt
            FROM OutboxEvent e
            WHERE e.status = br.com.ateliedigital.outbox.model.OutboxStatus.PENDING
            GROUP BY e.eventType
            """)
    List<OldestPendingRow> findOldestPendingByType();

    interface BacklogRow {
        String getEventType();

        OutboxStatus getStatus();

        long getTotal();
    }

    interface OldestPendingRow {
        String getEventType();

        Instant getOldestCreatedAt();
    }
}
