package br.com.ateliedigital.orders.integrations.melhorenvio;

import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Calls that can spend Melhor Envio wallet funds are kept separate from quoting. */
public class MelhorEnvioLabelGateway {
    private final RestClient client;
    private final ObjectMapper mapper;

    public record CartItem(String id, long priceInCents) {}

    public MelhorEnvioLabelGateway(RestClient client, ObjectMapper mapper) {
        this.client = client;
        this.mapper = mapper;
    }

    public CartItem addToCart(Map<String, Object> request) {
        String response = client.post().uri("/cart").contentType(MediaType.APPLICATION_JSON)
                .body(request).retrieve().body(String.class);
        var data = object(response);
        String id = string(data.get("id"));
        Object price = data.get("price");
        if (id == null || price == null) throw new IllegalStateException("Melhor Envio cart response incomplete");
        long cents = new BigDecimal(price.toString()).movePointRight(2).longValueExact();
        if (cents < 0) throw new IllegalStateException("Melhor Envio cart price invalid");
        return new CartItem(id, cents);
    }

    public void purchase(String id) {
        client.post().uri("/shipment/checkout").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("orders", List.of(id))).retrieve().toBodilessEntity();
    }

    public void generate(String id) {
        client.post().uri("/shipment/generate").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("orders", List.of(id))).retrieve().toBodilessEntity();
    }

    public String printUrl(String id) {
        String response = client.post().uri("/shipment/print").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("orders", List.of(id), "mode", "public")).retrieve().body(String.class);
        String url = null;
        if (response != null && !response.isBlank()) {
            String trimmed = response.trim();
            if (trimmed.startsWith("{")) url = string(object(trimmed).get("url"));
            else if (trimmed.startsWith("\"")) url = mapper.readValue(trimmed, String.class);
            else url = trimmed;
        }
        if (url == null || !url.startsWith("https://")) throw new IllegalStateException("Melhor Envio print URL unavailable");
        return url;
    }

    public String status(String id) {
        String response = client.get().uri("/orders/{id}", id).retrieve().body(String.class);
        String status = string(object(response).get("status"));
        if (status == null) throw new IllegalStateException("Melhor Envio label status unavailable");
        return status.toLowerCase(java.util.Locale.ROOT);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> object(String response) {
        if (response == null || response.isBlank()) throw new IllegalStateException("Empty Melhor Envio response");
        Object value = mapper.readValue(response, Map.class);
        if (!(value instanceof Map<?, ?> data)) throw new IllegalStateException("Invalid Melhor Envio response");
        return (Map<String, Object>) data;
    }

    private static String string(Object value) {
        return value instanceof String text && !text.isBlank() ? text : null;
    }
}
