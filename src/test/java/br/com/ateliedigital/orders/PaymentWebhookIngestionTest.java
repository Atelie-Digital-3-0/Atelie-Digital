package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.entities.Payment;
import br.com.ateliedigital.orders.entities.WebhookEvent;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import br.com.ateliedigital.orders.repositories.PaymentRepository;
import br.com.ateliedigital.orders.repositories.WebhookEventRepository;
import br.com.ateliedigital.orders.services.PaymentSettlementService;
import br.com.ateliedigital.orders.services.PaymentWebhookIngestionImpl;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PaymentWebhookIngestionTest {
    private final WebhookEventRepository events = mock(WebhookEventRepository.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final PaymentSettlementService settlement = mock(PaymentSettlementService.class);
    private final String secret = "0123456789abcdef0123456789abcdef";
    private final String key = "public-signing-key-for-test";
    private final PaymentWebhookIngestionImpl ingestion = new PaymentWebhookIngestionImpl(events, payments,
            settlement, new ObjectMapper(), Clock.systemUTC(), secret, key, true);
    private final byte[] body = """
            {"id":"log_1","event":"transparent.completed","apiVersion":2,"devMode":true,
             "data":{"transparent":{"id":"pix_1","amount":10500,"status":"PAID","platformFee":80,
             "devMode":true},"payerInformation":{"method":"PIX"},"customer":{"name":"PII"}}}
            """.getBytes(StandardCharsets.UTF_8);

    private String signature() throws Exception {
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(body));
    }

    @Test void authenticEventIsPersistedThenReconciledAndDuplicateDoesNotRepeat() throws Exception {
        var payment = mock(Payment.class);
        var paymentId = UUID.randomUUID();
        when(payment.id()).thenReturn(paymentId);
        when(payment.amount()).thenReturn(10_500L);
        when(payments.findByProviderExternalId("pix_1")).thenReturn(Optional.of(payment));
        when(settlement.confirmFromWebhook(paymentId, "pix_1", 10_500, 80)).thenReturn(PaymentStatus.PAID);
        when(events.saveAndFlush(any(WebhookEvent.class))).thenAnswer(call -> call.getArgument(0));
        ingestion.receive(body, secret, signature());
        var saved = org.mockito.ArgumentCaptor.forClass(WebhookEvent.class);
        verify(events).saveAndFlush(saved.capture());
        assertEquals("log_1", saved.getAllValues().getFirst().eventId());
        assertNotNull(saved.getAllValues().getFirst().payloadHash());
        verify(settlement).confirmFromWebhook(paymentId, "pix_1", 10_500, 80);
        var stored = saved.getAllValues().getFirst();
        when(events.findByEventId("log_1")).thenReturn(Optional.of(stored));
        ingestion.receive(body, secret, signature());
        verify(settlement, times(1)).confirmFromWebhook(paymentId, "pix_1", 10_500, 80);
    }

    @Test void invalidSecretOrSignatureCannotWriteOrSettle() throws Exception {
        assertThrows(SecurityException.class, () -> ingestion.receive(body, "wrong", signature()));
        assertThrows(SecurityException.class, () -> ingestion.receive(body, secret, "wrong"));
        verifyNoInteractions(events, payments, settlement);
    }
    @Test void eventArrivingBeforePixResponseIsRecoveredWithoutReplayingRawPii() throws Exception {
        when(events.saveAndFlush(any(WebhookEvent.class))).thenAnswer(call -> call.getArgument(0));
        ingestion.receive(body, secret, signature());
        var saved = org.mockito.ArgumentCaptor.forClass(WebhookEvent.class);
        verify(events).saveAndFlush(saved.capture());
        var event = saved.getValue();
        assertNull(event.processedAt());
        var payment = mock(Payment.class);
        var paymentId = UUID.randomUUID();
        when(payment.id()).thenReturn(paymentId);
        when(payment.amount()).thenReturn(10_500L);
        when(payments.findByProviderExternalId("pix_1")).thenReturn(Optional.of(payment));
        when(settlement.confirmFromWebhook(paymentId, "pix_1", 10_500, 80)).thenReturn(PaymentStatus.PAID);
        when(events.findByProcessedAtIsNullOrderByReceivedAtAsc(any())).thenReturn(java.util.List.of(event));
        assertEquals(1, ingestion.recoverPending(10));
        assertNotNull(event.processedAt());
        verify(settlement).confirmFromWebhook(paymentId, "pix_1", 10_500, 80);
    }

    @Test void eventArrivingBeforePixCommitIsReconciledAsSoonAsPaymentIsVisible() throws Exception {
        when(events.saveAndFlush(any(WebhookEvent.class))).thenAnswer(call -> call.getArgument(0));
        ingestion.receive(body, secret, signature());
        var saved = org.mockito.ArgumentCaptor.forClass(WebhookEvent.class);
        verify(events).saveAndFlush(saved.capture());
        var payment = mock(Payment.class);
        var paymentId = UUID.randomUUID();
        when(payment.id()).thenReturn(paymentId);
        when(payment.amount()).thenReturn(10_500L);
        when(payment.providerExternalId()).thenReturn("pix_1");
        when(payments.findById(paymentId)).thenReturn(Optional.of(payment));
        when(settlement.confirmFromWebhook(paymentId, "pix_1", 10_500, 80)).thenReturn(PaymentStatus.PAID);
        when(events.findByPaymentExternalIdAndProcessedAtIsNullOrderByReceivedAtAsc("pix_1"))
                .thenReturn(java.util.List.of(saved.getValue()));

        assertEquals(1, ingestion.recoverForPayment(paymentId));
        assertNotNull(saved.getValue().processedAt());
        verify(settlement).confirmFromWebhook(paymentId, "pix_1", 10_500, 80);
    }
}
