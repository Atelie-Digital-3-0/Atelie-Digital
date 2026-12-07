package br.com.ateliedigital.accounts.integration.abacatepay;

import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;

/** POST /sub-accounts/withdraw. The provider fixes the destination to the subaccount tax ID. */
public class AbacatePayWithdrawalGateway implements WithdrawalGateway {
    private final RestClient client;
    private final boolean development;
    public AbacatePayWithdrawalGateway(RestClient client, boolean development) {
        this.client = Objects.requireNonNull(client);
        this.development = development;
    }
    @Override public Result withdraw(Request request) {
        if (request == null || request.subAccountId() == null || !request.subAccountId().startsWith("sacc_")
                || request.amount() < 100 || request.externalId() == null
                || request.externalId().isBlank() || request.externalId().length() > 100) {
            throw new IllegalArgumentException("Invalid withdrawal request");
        }
        var response = client.post().uri("/sub-accounts/withdraw").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("id", request.subAccountId(), "amount", request.amount(),
                        "externalId", request.externalId())).retrieve().body(Map.class);
        if (response == null || !Boolean.TRUE.equals(response.get("success")) || response.get("error") != null
                || !(response.get("data") instanceof Map<?, ?> data)
                || !(data.get("devMode") instanceof Boolean dev) || dev != development) {
            throw new IllegalStateException("Invalid withdrawal response");
        }
        String id = field(data, "id"), subAccountId = field(data, "subAccountId");
        String externalId = field(data, "externalId"), status = field(data, "status");
        long amount = integer(data.get("amount")), fee = integer(data.get("platformFee"));
        if (!id.startsWith("tran_") || !subAccountId.equals(request.subAccountId())
                || !externalId.equals(request.externalId()) || amount != request.amount()
                || fee < 0 || fee > amount || !java.util.Set.of("COMPLETE", "FAILED", "PENDING", "PROCESSING").contains(status)) {
            throw new IllegalStateException("Withdrawal identity or amount mismatch");
        }
        return new Result(id, subAccountId, externalId, amount, fee, amount - fee, status, dev);
    }
    private static String field(Map<?, ?> data, String key) {
        if (!(data.get(key) instanceof String value) || value.isBlank()) throw new IllegalStateException("Missing withdrawal field");
        return value;
    }
    private static long integer(Object value) {
        if (!(value instanceof Number number)) throw new IllegalStateException("Invalid withdrawal amount");
        return new BigDecimal(number.toString()).longValueExact();
    }
}
