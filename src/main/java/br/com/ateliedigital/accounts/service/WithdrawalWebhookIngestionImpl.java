package br.com.ateliedigital.accounts.service;

import br.com.ateliedigital.accounts.audit.WithdrawalAuditTrail;
import br.com.ateliedigital.accounts.model.WithdrawalEvent;
import br.com.ateliedigital.accounts.repository.WithdrawalEventRepository;
import br.com.ateliedigital.accounts.repository.WithdrawalRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;

public class WithdrawalWebhookIngestionImpl implements WithdrawalWebhookIngestion {
    private final WithdrawalRepository withdrawals;
    private final WithdrawalEventRepository events;
    private final TransactionTemplate transactions;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final byte[] expectedSecret;
    private final byte[] signingKey;
    private final boolean development;
    private final WithdrawalAuditTrail auditTrail;

    public WithdrawalWebhookIngestionImpl(WithdrawalRepository withdrawals, WithdrawalEventRepository events,
                                          TransactionTemplate transactions, ObjectMapper mapper,
                                          String secret, String signingKey, boolean development,
                                          WithdrawalAuditTrail auditTrail) {
        this(withdrawals, events, transactions, mapper, Clock.systemUTC(), secret, signingKey, development, auditTrail);
    }
    public WithdrawalWebhookIngestionImpl(WithdrawalRepository withdrawals, WithdrawalEventRepository events,
                                          TransactionTemplate transactions, ObjectMapper mapper, Clock clock,
                                          String secret, String signingKey, boolean development,
                                          WithdrawalAuditTrail auditTrail) {
        if (secret == null || secret.length() < 32 || signingKey == null || signingKey.isBlank())
            throw new IllegalArgumentException("Webhook verification configuration required");
        this.withdrawals = withdrawals; this.events = events; this.transactions = transactions;
        this.mapper = mapper; this.clock = clock; this.development = development; this.auditTrail = auditTrail;
        expectedSecret = secret.getBytes(StandardCharsets.UTF_8);
        this.signingKey = signingKey.getBytes(StandardCharsets.UTF_8);
    }

    @Override public void receive(byte[] rawBody, String secret, String signature) {
        if (rawBody == null || rawBody.length == 0 || rawBody.length > 262_144)
            throw new IllegalArgumentException("Invalid webhook size");
        verify(rawBody, secret, signature);
        Map<?, ?> payload;
        try { payload = mapper.readValue(rawBody, Map.class); }
        catch (RuntimeException malformed) { throw new IllegalArgumentException("Malformed webhook body"); }
        if (!(payload.get("id") instanceof String eventId) || eventId.isBlank()
                || !Integer.valueOf(2).equals(payload.get("apiVersion"))
                || !Boolean.valueOf(development).equals(payload.get("devMode"))
                || !(payload.get("event") instanceof String event)
                || !java.util.Set.of("transfer.completed", "transfer.failed").contains(event)
                || !(payload.get("data") instanceof Map<?, ?> data)
                || !(data.get("transfer") instanceof Map<?, ?> transfer)
                || !(transfer.get("id") instanceof String providerId) || !providerId.startsWith("tran_")
                || !(transfer.get("externalId") instanceof String externalId) || externalId.isBlank()
                || !"PIX".equals(transfer.get("method"))
                || !(transfer.get("amount") instanceof Number amountRaw)
                || !(transfer.get("platformFee") instanceof Number feeRaw))
            throw new IllegalArgumentException("Invalid transfer event");
        String status = event.equals("transfer.completed") ? "COMPLETE" : "FAILED";
        if (!status.equals(transfer.get("status"))) throw new IllegalArgumentException("Transfer event status mismatch");
        long amount = integer(amountRaw), fee = integer(feeRaw);
        String hash = HexFormat.of().formatHex(sha256(rawBody));
        var stored = events.findByEventId(eventId).orElse(null);
        if (stored == null) {
            try {
                stored = events.saveAndFlush(new WithdrawalEvent(eventId, hash, externalId, providerId,
                        amount, fee, status, clock.instant()));
            } catch (DataIntegrityViolationException race) {
                stored = events.findByEventId(eventId).orElseThrow(() -> race);
            }
        }
        if (!stored.payloadHash().equals(hash)) throw new IllegalStateException("Webhook ID reused with different body");
        process(stored);
    }

    private boolean process(WithdrawalEvent event) {
        if (event.processedAt() != null) return false;
        if (withdrawals.findByExternalId(event.externalId()).isEmpty()) return false;
        transactions.executeWithoutResult(tx -> {
            var withdrawal = withdrawals.lockByExternalId(event.externalId()).orElse(null);
            if (withdrawal == null || withdrawal.amount() != event.amount())
                throw new IllegalStateException("Withdrawal event amount mismatch");
            var before = auditTrail.snapshot(withdrawal);
            withdrawal.apply(event.providerId(), event.fee(), event.providerStatus());
            auditTrail.providerEventApplied(before, withdrawal);
            event.processed(clock.instant());
            events.save(event);
        });
        return true;
    }
    @Override public int recoverPending(int limit) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid event recovery limit");
        int count = 0;
        for (var event : events.findByProcessedAtIsNullOrderByReceivedAtAsc(PageRequest.of(0, limit))) {
            if (process(event)) count++;
        }
        return count;
    }
    private void verify(byte[] body, String secret, String signature) {
        byte[] supplied = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expectedSecret, supplied)) throw new SecurityException("Invalid webhook secret");
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKey, "HmacSHA256"));
            byte[] actual = signature == null ? new byte[0] : Base64.getDecoder().decode(signature);
            if (!MessageDigest.isEqual(mac.doFinal(body), actual)) throw new SecurityException("Invalid webhook signature");
        } catch (SecurityException invalid) { throw invalid; }
        catch (Exception invalid) { throw new SecurityException("Invalid webhook signature"); }
    }
    private static byte[] sha256(byte[] body) {
        try { return MessageDigest.getInstance("SHA-256").digest(body); }
        catch (Exception impossible) { throw new IllegalStateException("SHA-256 unavailable", impossible); }
    }
    private static long integer(Number value) {
        try { return new BigDecimal(value.toString()).longValueExact(); }
        catch (ArithmeticException invalid) { throw new IllegalArgumentException("Invalid webhook amount"); }
    }
}
