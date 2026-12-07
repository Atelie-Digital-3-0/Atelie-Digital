package br.com.ateliedigital.orders.repositories;

import br.com.ateliedigital.orders.entities.WebhookEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;
import java.util.List;
import org.springframework.data.domain.Pageable;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {
    Optional<WebhookEvent> findByEventId(String eventId);
    List<WebhookEvent> findByPaymentExternalIdAndProcessedAtIsNullOrderByReceivedAtAsc(String paymentExternalId);
    List<WebhookEvent> findByProcessedAtIsNullOrderByReceivedAtAsc(Pageable pageable);
}
