package br.com.ateliedigital.accounts.integration.audit;

import br.com.ateliedigital.accounts.dto.AccountRequests.CompleteAccountRequest;
import br.com.ateliedigital.accounts.dto.AddressRequests.AddressRequest;
import br.com.ateliedigital.accounts.service.AccountService;
import br.com.ateliedigital.audit.cleanup.AuditCleanupService;
import br.com.ateliedigital.outbox.worker.OutboxEventProcessor;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import br.com.ateliedigital.support.TestUser;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.LocalDate;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Caminho completo ate a mensageria, com a configuracao da aplicacao, a publicacao ligada e um RabbitMQ real. */
class AuditDeliveryIntegrationTest extends PostgresIntegrationTest {
    private static final GenericContainer<?> RABBIT =
            new GenericContainer<>(DockerImageName.parse("rabbitmq:4-management-alpine"))
                    .withExposedPorts(5672)
                    .waitingFor(Wait.forLogMessage(".*Server startup complete.*", 1)
                            .withStartupTimeout(Duration.ofMinutes(2)));

    static {
        RABBIT.start();
    }

    @DynamicPropertySource
    static void rabbit(DynamicPropertyRegistry registry) {
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", () -> RABBIT.getMappedPort(5672));
        registry.add("spring.rabbitmq.username", () -> "guest");
        registry.add("spring.rabbitmq.password", () -> "guest");
        registry.add("spring.rabbitmq.virtual-host", () -> "/");
        registry.add("atelie.audit.publish-enabled", () -> "true");
    }

    @Autowired AccountService accountService;
    @Autowired AuditCleanupService cleanup;
    @Autowired OutboxEventProcessor processor;
    @Autowired RabbitAdmin rabbitAdmin;
    @Autowired RabbitTemplate rabbitTemplate;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper objectMapper;

    @Test
    void logIsRetriedUntilItReachesAQueue() {
        TestUser user = TestUser.random();
        UUID accountId = accountService.completeCurrent(user.token(), new CompleteAccountRequest(
                "Maria", "Silva", "11999999999", LocalDate.of(1990, 5, 20), user.cpf(), "bio",
                new AddressRequest("01001000", "Rua A", "10", null, "Centro", "Sao Paulo", "SP", true))).id();

        // Sem a fila do consumidor a mensagem e devolvida: o log nao pode ser dado como entregue.
        processUntil(() -> lastError(accountId) != null);
        assertTrue(lastError(accountId).contains("not routed"), lastError(accountId));
        assertEquals("PENDING", status(accountId));

        // Mesmo apos o limite padrao de tentativas, o evento nao vira DEAD.
        jdbc.update("UPDATE integration.outbox_event SET attempts = 50, last_error = NULL WHERE aggregate_id = ?",
                accountId);
        makeDue(accountId);
        processUntil(() -> lastError(accountId) != null);
        assertEquals("PENDING", status(accountId));

        Queue queue = new Queue("logs.receiver.queue", true);
        rabbitAdmin.declareQueue(queue);
        rabbitAdmin.declareBinding(BindingBuilder.bind(queue)
                .to(new TopicExchange("logs.events")).with("logs.register"));
        makeDue(accountId);

        processUntil(() -> "PROCESSED".equals(status(accountId)));

        Message message = receive(accountId);
        assertEquals("application/json", message.getMessageProperties().getContentType());
        assertEquals(MessageDeliveryMode.PERSISTENT, message.getMessageProperties().getReceivedDeliveryMode());
        JsonNode log = objectMapper.readTree(message.getBody());
        assertEquals("INSERT", log.get("action").asString());
        assertEquals(message.getMessageProperties().getMessageId(), log.get("log_id").asString());

        // Entregue, o log deixa de existir nesta aplicacao.
        cleanup.purgeDelivered();
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM integration.outbox_event WHERE aggregate_id = ?",
                Long.class, accountId));
    }

    /** A fila tambem recebe logs pendentes de outros testes: procura o da conta informada. */
    private Message receive(UUID accountId) {
        Message message;
        while ((message = rabbitTemplate.receive("logs.receiver.queue", 2000)) != null) {
            if (objectMapper.readTree(message.getBody()).get("resource_id").asString().equals(accountId.toString())) {
                return message;
            }
        }
        return fail("Audit log not delivered for account " + accountId);
    }

    private void processUntil(BooleanSupplier done) {
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        while (!done.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "timed out waiting for the outbox");
            processor.processPending();
        }
    }

    private void makeDue(UUID accountId) {
        jdbc.update("""
                UPDATE integration.outbox_event SET next_attempt_at = now() - interval '1 minute'
                WHERE aggregate_id = ? AND status = 'PENDING'
                """, accountId);
    }

    private String status(UUID accountId) {
        return jdbc.queryForObject("SELECT status FROM integration.outbox_event WHERE aggregate_id = ?",
                String.class, accountId);
    }

    private String lastError(UUID accountId) {
        return jdbc.queryForObject("SELECT last_error FROM integration.outbox_event WHERE aggregate_id = ?",
                String.class, accountId);
    }
}
