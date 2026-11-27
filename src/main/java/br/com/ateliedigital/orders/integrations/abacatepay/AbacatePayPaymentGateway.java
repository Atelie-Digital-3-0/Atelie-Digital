package br.com.ateliedigital.orders.integrations.abacatepay;

import br.com.ateliedigital.orders.integrations.PaymentGateway;
import br.com.ateliedigital.orders.integrations.PaymentGatewayException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.http.MediaType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import static br.com.ateliedigital.orders.integrations.PaymentGatewayException.Outcome.*;

public class AbacatePayPaymentGateway implements PaymentGateway {
    private final RestClient client;
    private final boolean development;
    public AbacatePayPaymentGateway(RestClient client, boolean development) {
        this.client = java.util.Objects.requireNonNull(client);
        this.development = development;
    }
    public Pix create(CreatePix request) {
        validate(request);
        var body = Map.of("method", "PIX", "data", Map.of("amount", request.amount(), "expiresIn", 900,
                "externalId", request.correlationId().toString(), "splits", request.splits().stream()
                        .map(s -> Map.of("subAccountId", s.subAccountId(), "amount", s.amount())).toList()));
        try {
            var pix = decode(client.post().uri("/transparents/create").contentType(MediaType.APPLICATION_JSON)
                    .body(body).retrieve().body(Map.class));
            if (pix.amount() != request.amount() || pix.brCode() == null || pix.brCode().isBlank()) {
                throw new IllegalArgumentException("Inconsistent creation response");
            }
            return pix;
        } catch (RestClientResponseException failure) {
            // Only authentication rejection is classified as definitely not created here.
            // Other failures may follow an externally committed operation.
            throw new PaymentGatewayException(failure.getStatusCode().value() == 401 ? REJECTED : UNKNOWN);
        } catch (RuntimeException failure) {
            throw new PaymentGatewayException(UNKNOWN);
        }
    }
    public Observation get(String externalId) {
        if (externalId == null || externalId.isBlank()) throw new IllegalArgumentException("Payment ID required");
        try {
            var envelope = client.get().uri(b -> b.path("/transparents/check")
                    .queryParam("id", externalId).build()).retrieve().body(Map.class);
            if (envelope == null || envelope.get("error") != null
                    || !(envelope.get("data") instanceof Map<?, ?> data)) {
                throw new IllegalArgumentException("Invalid provider envelope");
            }
            var id = requiredString(data, "id");
            var status = requiredString(data, "status");
            if (!externalId.equals(id) || !Set.of("PENDING", "PAID", "EXPIRED", "CANCELLED").contains(status)) {
                throw new IllegalArgumentException("Mismatched PIX identity or status");
            }
            return new Observation(id, status, Instant.parse(requiredString(data, "expiresAt")));
        } catch (RuntimeException failure) {
            // In particular, a 404 is not evidence of definitive non-execution.
            throw new PaymentGatewayException(UNAVAILABLE);
        }
    }
    private void validate(CreatePix request) {
        if (request == null || request.correlationId() == null || request.amount() < 100
                || request.splits() == null || request.splits().isEmpty() || request.splits().size() > 10) {
            throw new IllegalArgumentException("Invalid PIX request");
        }
        var accounts = new HashSet<String>();
        long transfers = 0;
        for (var split : request.splits()) {
            if (split == null || split.subAccountId() == null || !split.subAccountId().startsWith("sacc_")
                    || !accounts.add(split.subAccountId()) || split.amount() <= 0) {
                throw new IllegalArgumentException("Invalid or duplicate split");
            }
            transfers = Math.addExact(transfers, split.amount());
        }
        if (transfers > request.amount()) throw new IllegalArgumentException("Splits exceed payment amount");
    }
    private Pix decode(Map<?, ?> envelope) {
        if (envelope == null || envelope.get("error") != null || !(envelope.get("data") instanceof Map<?, ?> data)) {
            throw new IllegalArgumentException("Invalid provider envelope");
        }
        var id = requiredString(data, "id");
        var status = requiredString(data, "status");
        if (!Set.of("PENDING", "EXPIRED", "CANCELLED", "PAID", "UNDER_DISPUTE", "REFUNDED",
                "REDEEMED", "APPROVED", "FAILED").contains(status)
                || !(data.get("devMode") instanceof Boolean dev) || dev != development) {
            throw new IllegalArgumentException("Unexpected provider environment or status");
        }
        long amount = cents(data.get("amount"));
        if (amount < 100) throw new IllegalArgumentException("Invalid payment amount");
        Long fee = data.get("platformFee") == null ? null : cents(data.get("platformFee"));
        return new Pix(id, amount, status, Instant.parse(requiredString(data, "expiresAt")),
                (String) data.get("brCode"), (String) data.get("brCodeBase64"), fee, development);
    }
    private static long cents(Object value) {
        if (!(value instanceof Number)) throw new IllegalArgumentException("Invalid monetary value");
        long amount = new BigDecimal(value.toString()).longValueExact();
        if (amount < 0) throw new IllegalArgumentException("Negative monetary value");
        return amount;
    }
    private static String requiredString(Map<?, ?> data, String key) {
        if (!(data.get(key) instanceof String value) || value.isBlank()) throw new IllegalArgumentException("Missing provider field");
        return value;
    }
}
