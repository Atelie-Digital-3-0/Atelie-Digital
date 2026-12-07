package br.com.ateliedigital.audit;

import br.com.ateliedigital.audit.event.AuditLogPayload;
import br.com.ateliedigital.audit.event.AuditLogPublishHandler;
import br.com.ateliedigital.audit.model.CurrentActor;
import br.com.ateliedigital.outbox.OutboxManagement;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

@Service
public class AuditManagement {
    private static final String MICROSERVICE = "Core";

    private final OutboxManagement outbox;

    public AuditManagement(OutboxManagement outbox) {
        this.outbox = outbox;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AuditAction action, String resource, UUID resourceId,
                       Map<String, AuditChange> changes, String reason) {
        AuditLogPayload payload = new AuditLogPayload(
                UUID.randomUUID().toString(),
                Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                MICROSERVICE,
                new AuditLogPayload.Actor(CurrentActor.id()),
                action.name(),
                resource,
                resourceId.toString(),
                changes,
                reason);

        outbox.enqueue(resource, resourceId, AuditLogPublishHandler.EVENT_TYPE, payload);
    }
}
