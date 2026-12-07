package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.repositories.PaymentRepository;
import br.com.ateliedigital.orders.repositories.WebhookEventRepository;
import br.com.ateliedigital.orders.entities.WebhookEvent;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.InvalidKeyException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public class PaymentWebhookIngestionImpl implements PaymentWebhookIngestion {
    private final WebhookEventRepository events;
    private final PaymentRepository payments;
    private final PaymentSettlementService settlement;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final byte[] expectedSecret;
    private final byte[] signingKey;
    private final boolean development;
    public PaymentWebhookIngestionImpl(WebhookEventRepository events, PaymentRepository payments,
                                       PaymentSettlementService settlement, ObjectMapper mapper,
                                       Clock clock, String expectedSecret, String signingKey,
                                       boolean development) {
        if (expectedSecret == null || expectedSecret.length() < 32 || signingKey == null || signingKey.isBlank()) {
            throw new IllegalArgumentException("Webhook verification configuration required");
        }
        this.events = events;
        this.payments = payments;
        this.settlement = settlement;
        this.mapper = mapper;
        this.clock = clock;
        this.expectedSecret = expectedSecret.getBytes(StandardCharsets.UTF_8);
        this.signingKey = signingKey.getBytes(StandardCharsets.UTF_8);
        this.development = development;
    }
    @Override public void receive(byte[] rawBody, String secret, String signature) {
        if (rawBody == null || rawBody.length == 0 || rawBody.length > 262_144) {
            throw new IllegalArgumentException("Invalid webhook size");
        }
        verify(rawBody, secret, signature);
        Map<?, ?> payload;
        try {
            payload = mapper.readValue(rawBody, Map.class);
        } catch (RuntimeException malformed) {
            throw new IllegalArgumentException("Malformed webhook body");
        }
        if (!"transparent.completed".equals(payload.get("event")) || !Integer.valueOf(2).equals(payload.get("apiVersion"))
                || !Boolean.valueOf(development).equals(payload.get("devMode"))
                || !(payload.get("id") instanceof String eventId) || eventId.isBlank()
                || !(payload.get("data") instanceof Map<?, ?> data)
                || !(data.get("transparent") instanceof Map<?, ?> pix)
                || !(pix.get("id") instanceof String externalId) || externalId.isBlank()
                || !"PAID".equals(pix.get("status"))
                || !Boolean.valueOf(development).equals(pix.get("devMode"))
                || !(pix.get("amount") instanceof Number amount)
                || !(pix.get("platformFee") instanceof Number providerFee)
                || !(data.get("payerInformation") instanceof Map<?, ?> payer)
                || !"PIX".equals(payer.get("method"))) {
            throw new IllegalArgumentException("Unsupported or inconsistent PIX event");
        }
        long cents, fee;
        try {
            cents = new java.math.BigDecimal(amount.toString()).longValueExact();
            fee = new java.math.BigDecimal(providerFee.toString()).longValueExact();
        } catch (ArithmeticException failure) {
            throw new IllegalArgumentException("Invalid webhook amount");
        }
        if (cents <= 0 || fee < 0) throw new IllegalArgumentException("Invalid webhook monetary evidence");
        var hash = sha256(rawBody);
        var stored = events.findByEventId(eventId).orElse(null);
        if (stored == null) {
            try {
                stored = events.saveAndFlush(new WebhookEvent(eventId, hash, externalId, clock.instant(), cents, fee));
            } catch (DataIntegrityViolationException race) {
                stored = events.findByEventId(eventId).orElseThrow(() -> race);
            }
        }
        if (!stored.payloadHash().equals(hash)) throw new IllegalStateException("Webhook ID reused with different body");
        if (stored.processedAt() != null) return;
        var payment = payments.findByProviderExternalId(externalId);
        if (payment.isEmpty()) return; // Response to PIX creation may not yet have been committed.
        if (payment.get().amount() != cents) throw new IllegalStateException("Webhook amount mismatch");
        process(stored, payment.get());
    }

    private void verify(byte[] rawBody, String secret, String signature) {
        var suppliedSecret = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expectedSecret, suppliedSecret)) throw new SecurityException("Invalid webhook secret");
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKey, "HmacSHA256"));
            var expected = mac.doFinal(rawBody);
            var actual = signature == null ? new byte[0] : Base64.getDecoder().decode(signature);
            if (!MessageDigest.isEqual(expected, actual)) throw new SecurityException("Invalid webhook signature");
        } catch (NoSuchAlgorithmException | InvalidKeyException | IllegalArgumentException failure) {
            throw new SecurityException("Invalid webhook signature");
        }
    }

    private static String sha256(byte[] raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    @Override public int recoverForPayment(UUID paymentId) {
        if (paymentId == null) throw new IllegalArgumentException("Payment required");
        var payment = payments.findById(paymentId).orElseThrow();
        if (payment.providerExternalId() == null) return 0;
        int processed = 0;
        for (var event : events.findByPaymentExternalIdAndProcessedAtIsNullOrderByReceivedAtAsc(payment.providerExternalId())) {
            if (event.amount() != null && event.fee() != null && event.amount() == payment.amount()
                    && process(event, payment)) processed++;
        }
        return processed;
    }

    private boolean process(WebhookEvent event, br.com.ateliedigital.orders.entities.Payment payment) {
        if (settlement.confirmFromWebhook(payment.id(), event.paymentExternalId(), event.amount(), event.fee()) != PaymentStatus.PAID)
            return false;
        event.processed(clock.instant());
        events.save(event);
        return true;
    }

    @Override public int recoverPending(int limit) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid recovery batch size");
        int processed = 0;
        for (var event : events.findByProcessedAtIsNullOrderByReceivedAtAsc(PageRequest.of(0, limit))) {
            if (event.amount() == null || event.fee() == null) continue;
            var payment = payments.findByProviderExternalId(event.paymentExternalId());
            if (payment.isEmpty() || payment.get().amount() != event.amount()) continue;
            if (process(event, payment.get())) processed++;
        }
        return processed;
    }
}
