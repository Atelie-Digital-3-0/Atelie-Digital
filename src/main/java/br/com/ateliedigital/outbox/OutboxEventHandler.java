package br.com.ateliedigital.outbox;

import tools.jackson.databind.JsonNode;

import java.util.Map;

/** Implementado pelos módulos que querem reagir a um tipo de evento da Outbox. Deve ser idempotente. */
public interface OutboxEventHandler {
    String eventType();

    void handle(Map<String, Object> payload);

    /** Enquanto {@code false}, os eventos do tipo não são reservados e permanecem pendentes na outbox. */
    default boolean isEnabled() {
        return true;
    }

    /** Quando {@code true}, o evento é reenviado até ter sucesso e nunca é marcado como {@code DEAD}. */
    default boolean retryUntilDelivered() {
        return false;
    }
}
