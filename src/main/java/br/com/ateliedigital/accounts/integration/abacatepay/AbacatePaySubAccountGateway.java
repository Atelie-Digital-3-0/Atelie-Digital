package br.com.ateliedigital.accounts.integration.abacatepay;

import org.springframework.web.client.RestClient;
import org.springframework.http.MediaType;

import java.util.Map;

public class AbacatePaySubAccountGateway implements SubAccountGateway {
    private final RestClient client;
    private final boolean development;

    public AbacatePaySubAccountGateway(RestClient client, boolean development) {
        this.client = java.util.Objects.requireNonNull(client);
        this.development = development;
    }

    @Override
    public SubAccount create(CreateSubAccount request) {
        if (request == null || request.name() == null || request.name().isBlank()
                || request.taxId() == null || !request.taxId().matches("[0-9.\\-/]{11,18}")
                || !java.util.Set.of(11, 14).contains(digits(request.taxId()).length())
                || request.externalId() == null || request.externalId().isBlank()) {
            throw new IllegalArgumentException("Invalid subaccount request");
        }
        var response = client.post().uri("/sub-accounts/create").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("name", request.name(), "taxId", request.taxId(),
                        "externalId", request.externalId())).retrieve().body(Map.class);
        var account = decode(response);
        if (!account.taxId().equals(digits(request.taxId()))
                || !account.externalId().equals(request.externalId())) {
            throw new IllegalStateException("Subaccount identity mismatch");
        }
        return account;
    }

    @Override
    public SubAccount get(String providerId) {
        if (providerId == null || !providerId.startsWith("sacc_")) {
            throw new IllegalArgumentException("Invalid subaccount ID");
        }
        var response = client.get().uri(builder -> builder.path("/sub-accounts/get")
                .queryParam("id", providerId).build()).retrieve().body(Map.class);
        var account = decode(response);
        if (!providerId.equals(account.providerId())) throw new IllegalStateException("Subaccount identity mismatch");
        return account;
    }

    private SubAccount decode(Map<?, ?> response) {
        if (response == null || !Boolean.TRUE.equals(response.get("success"))
                || response.get("error") != null || !(response.get("data") instanceof Map<?, ?> data)
                || !(data.get("balance") instanceof Map<?, ?> balance)
                || !(data.get("devMode") instanceof Boolean dev) || dev != development) {
            throw new IllegalStateException("Invalid subaccount response");
        }
        var id = string(data, "id");
        if (!id.startsWith("sacc_")) throw new IllegalStateException("Invalid subaccount ID");
        return new SubAccount(id, string(data, "taxId"), string(data, "externalId"),
                nonnegative(balance.get("available")), nonnegative(balance.get("blocked")), dev);
    }

    private static String digits(String value) {
        return value.replaceAll("\\D", "");
    }

    private static String string(Map<?, ?> data, String key) {
        if (!(data.get(key) instanceof String value) || value.isBlank()) {
            throw new IllegalStateException("Missing subaccount field");
        }
        return value;
    }

    private static long nonnegative(Object value) {
        if (!(value instanceof Number number)) throw new IllegalStateException("Invalid balance");
        long amount = new java.math.BigDecimal(number.toString()).longValueExact();
        if (amount < 0) throw new IllegalStateException("Invalid balance");
        return amount;
    }
}
