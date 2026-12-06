package br.com.ateliedigital.outbox;

import org.springframework.stereotype.Service;
import br.com.ateliedigital.outbox.model.OutboxEvent;
import br.com.ateliedigital.outbox.repository.OutboxEventRepository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import tools.jackson.core.type.TypeReference;
import java.util.Map;

import java.util.UUID;

@Service
public class OutboxManagement {

    private final OutboxEventRepository repository;
    private final ObjectMapper objectMapper;
    private final OutboxTraceContext traceContext;

    public OutboxManagement(
            OutboxEventRepository repository,
            ObjectMapper objectMapper,
            OutboxTraceContext traceContext) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.traceContext = traceContext;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(
            String aggregateType,
            UUID aggregateId,
            String eventType,
            Object payload) {

        OutboxEvent event = new OutboxEvent();

        event.setAggregateType(aggregateType);
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        Map<String, Object> payloadMap = objectMapper.convertValue(
                payload,
                new TypeReference<Map<String, Object>>() {}
        );

        event.setPayload(payloadMap);
        // Contexto do trace em coluna propria: o payload segue intocado.
        event.setTraceContext(traceContext.capture());

        repository.save(event);
    }
}
