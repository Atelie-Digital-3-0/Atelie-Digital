package br.com.ateliedigital.orders.integrations.melhorenvio;

import br.com.ateliedigital.orders.integrations.ShippingGateway;
import org.springframework.web.client.RestClient;
import org.springframework.http.MediaType;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MelhorEnvioShippingGateway implements ShippingGateway {
    private final RestClient client;
    private final ObjectMapper mapper;

    public MelhorEnvioShippingGateway(RestClient client, ObjectMapper mapper) {
        this.client = java.util.Objects.requireNonNull(client);
        this.mapper = java.util.Objects.requireNonNull(mapper);
    }

    @Override
    public List<Quote> quote(QuoteRequest request) {
        if (request == null || !postalCode(request.originPostalCode())
                || !postalCode(request.destinationPostalCode())
                || request.products() == null || request.products().isEmpty()) {
            throw new IllegalArgumentException("Invalid shipping quote request");
        }
        var products = new ArrayList<Map<String, Object>>();
        for (var product : request.products()) {
            if (product == null || product.id() == null || product.id().isBlank()
                    || product.widthMm() <= 0 || product.heightMm() <= 0 || product.lengthMm() <= 0
                    || product.weightGrams() <= 0 || product.unitPriceInCents() <= 0 || product.quantity() <= 0) {
                throw new IllegalArgumentException("Invalid shipping product");
            }
            products.add(Map.of("id", product.id(),
                    "width", decimal(product.widthMm(), 10),
                    "height", decimal(product.heightMm(), 10),
                    "length", decimal(product.lengthMm(), 10),
                    "weight", decimal(product.weightGrams(), 1000),
                    "insurance_value", decimal(product.unitPriceInCents(), 100),
                    "quantity", product.quantity()));
        }
        var body = Map.of("from", Map.of("postal_code", request.originPostalCode()),
                "to", Map.of("postal_code", request.destinationPostalCode()), "products", products);
        String response = client.post().uri("/shipment/calculate").contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body).retrieve().body(String.class);
        var rawQuotes = mapper.readValue(response, List.class);
        var quotes = new ArrayList<Quote>();
        for (var raw : rawQuotes) {
            if (!(raw instanceof Map<?, ?> data) || data.get("custom_price") == null) continue;
            var company = data.get("company");
            if (!(company instanceof Map<?, ?> carrier) || carrier.get("name") == null
                    || data.get("id") == null || data.get("custom_delivery_time") == null) {
                throw new IllegalStateException("Incomplete shipping quote");
            }
            long cents = new BigDecimal(data.get("custom_price").toString())
                    .movePointRight(2).longValueExact();
            int days = Integer.parseInt(data.get("custom_delivery_time").toString());
            if (cents < 0 || days < 0) throw new IllegalStateException("Invalid shipping quote");
            quotes.add(new Quote(data.get("id").toString(), carrier.get("name").toString(),
                    cents, days, mapper.writeValueAsString(data)));
        }
        return List.copyOf(quotes);
    }

    private static boolean postalCode(String value) {
        return value != null && value.matches("[0-9]{8}");
    }

    private static BigDecimal decimal(long value, int divisor) {
        return BigDecimal.valueOf(value).divide(BigDecimal.valueOf(divisor));
    }
}
