package br.com.ateliedigital.orders.integrations;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Provider-neutral PIX boundary. Unknown results must retain reservations and correlation. */
public interface PaymentGateway {
    record Split(String subAccountId, long amount) {}
    record CreatePix(UUID correlationId, long amount, List<Split> splits) {}
    record Pix(String externalId, long amount, String status, Instant expiresAt,
               String brCode, String brCodeBase64, Long actualFee, boolean development) {}
    record Observation(String externalId, String status, Instant expiresAt) {}
    Pix create(CreatePix request);
    Observation get(String externalId);
}
