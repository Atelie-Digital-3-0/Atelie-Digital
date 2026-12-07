package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.orders.entities.OrderItem;
import br.com.ateliedigital.orders.enums.OrderStatus;
import br.com.ateliedigital.orders.enums.ShipmentStatus;
import br.com.ateliedigital.orders.integrations.melhorenvio.MelhorEnvioLabelGateway;
import br.com.ateliedigital.orders.integrations.ShippingGateway;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.orders.repositories.ShipmentRepository;
import br.com.ateliedigital.store.repository.StoreRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import jakarta.persistence.EntityManager;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@ConditionalOnProperty(prefix = "atelie.orders.melhorenvio.labels", name = "enabled", havingValue = "true")
public class ShipmentLabelService {
    public record View(ShipmentStatus status, String printUrl, Long actualAmount) {}
    private record Prepared(Map<String, Object> request, long quotedAmount, boolean fallback) {}
    private record ProviderQuote(String snapshot, boolean fallback) {}

    private final StoreOwnership ownership;
    private final OrderRepository orders;
    private final ShipmentRepository shipments;
    private final StoreRepository stores;
    private final AccountRepository accounts;
    private final EntityManager em;
    private final ObjectMapper mapper;
    private final MelhorEnvioLabelGateway gateway;
    private final ShippingGateway shippingGateway;
    private final TransactionTemplate transactions;

    public ShipmentLabelService(StoreOwnership ownership, OrderRepository orders, ShipmentRepository shipments,
                                StoreRepository stores, AccountRepository accounts, EntityManager em,
                                ObjectMapper mapper, MelhorEnvioLabelGateway gateway, ShippingGateway shippingGateway,
                                PlatformTransactionManager manager) {
        this.ownership = ownership;
        this.orders = orders;
        this.shipments = shipments;
        this.stores = stores;
        this.accounts = accounts;
        this.em = em;
        this.mapper = mapper;
        this.gateway = gateway;
        this.shippingGateway = shippingGateway;
        this.transactions = new TransactionTemplate(manager);
    }

    public View view(UUID sellerId, UUID orderId) {
        UUID storeId = ownership.ownedStoreId(sellerId);
        orders.findByIdAndStoreId(orderId, storeId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        var shipment = shipments.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));
        return new View(shipment.status(), shipment.printUrl(), shipment.actualAmount());
    }

    /** Starts once. An uncertain provider response leaves a durable state for manual reconciliation. */
    public View create(UUID sellerId, UUID orderId, String invoiceKey, String stateRegister) {
        if (invoiceKey == null || !invoiceKey.matches("[0-9]{44}")
                || stateRegister == null || stateRegister.isBlank() || stateRegister.length() > 20)
            throw new IllegalArgumentException("Valid 44-digit invoice key and state register required");
        UUID storeId = ownership.ownedStoreId(sellerId);
        var initialShipment = shipments.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));
        ProviderQuote providerQuote = providerQuote(initialShipment.quoteSnapshot());
        Prepared prepared = transactions.execute(tx -> {
            var order = orders.findByIdAndStoreId(orderId, storeId)
                    .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
            var shipment = shipments.lockByOrderId(orderId)
                    .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));
            if (order.status() != OrderStatus.PAID || shipment.status() != ShipmentStatus.PENDING)
                throw new RuleConflit("Paid order with pending shipment required");
            var body = buildRequest(order, providerQuote.snapshot(), invoiceKey, stateRegister);
            shipment.requestLabel();
            return new Prepared(body, shipment.quotedAmount(), providerQuote.fallback());
        });

        var cart = gateway.addToCart(prepared.request());
        transactions.executeWithoutResult(tx -> {
            var shipment = shipments.findByOrderId(orderId).orElseThrow();
            shipment.attachProviderLabel(cart.id(), cart.priceInCents());
        });
        if (cart.priceInCents() > prepared.quotedAmount() && !prepared.fallback())
            throw new RuleConflit("Label costs more than customer shipping quote; review before purchase");
        gateway.purchase(cart.id());
        String afterPurchase = gateway.status(cart.id());
        if (!List.of("released", "generated", "posted", "delivered").contains(afterPurchase))
            return view(sellerId, orderId);
        transactions.executeWithoutResult(tx -> shipments.findByOrderId(orderId).orElseThrow().markLabelPurchased());
        if (afterPurchase.equals("released")) gateway.generate(cart.id());
        String afterGenerate = gateway.status(cart.id());
        if (!List.of("generated", "posted", "delivered").contains(afterGenerate))
            return view(sellerId, orderId);
        transactions.executeWithoutResult(tx -> shipments.findByOrderId(orderId).orElseThrow().markLabelGenerated());
        return refreshPrint(sellerId, orderId);
    }

    @SuppressWarnings("unchecked")
    private ProviderQuote providerQuote(String snapshot) {
        Map<String, Object> data = mapper.readValue(snapshot, Map.class);
        if (!Boolean.TRUE.equals(data.get("fallback"))) return new ProviderQuote(snapshot, false);
        var request = new ObjectMapper().convertValue(data.get("quoteRequest"), ShippingGateway.QuoteRequest.class);
        var options = shippingGateway.quote(request);
        if (options == null || options.isEmpty())
            throw new RuleConflit("Shipping provider has no service available for this contingency order");
        return options.stream()
                .filter(option -> {
                    try {
                        Map<String, Object> quote = mapper.readValue(option.providerSnapshot(), Map.class);
                        return quote.get("packages") instanceof List<?> packages && packages.size() == 1;
                    } catch (RuntimeException invalid) { return false; }
                })
                .min(java.util.Comparator.comparingLong(ShippingGateway.Quote::priceInCents))
                .map(option -> new ProviderQuote(option.providerSnapshot(), true))
                .orElseThrow(() -> new RuleConflit("No supported label service available for this contingency order"));
    }

    public View refreshPrint(UUID sellerId, UUID orderId) {
        UUID storeId = ownership.ownedStoreId(sellerId);
        var order = orders.findByIdAndStoreId(orderId, storeId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        var shipment = shipments.findByOrderId(order.id())
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));
        if (!List.of(ShipmentStatus.LABEL_GENERATED, ShipmentStatus.SHIPPED, ShipmentStatus.DELIVERED)
                .contains(shipment.status()) || shipment.providerLabelId() == null)
            throw new RuleConflit("Generated label required");
        if (shipment.printUrl() != null) return view(sellerId, orderId);
        String url = gateway.printUrl(shipment.providerLabelId());
        transactions.executeWithoutResult(tx -> shipments.findByOrderId(orderId).orElseThrow().attachPrintUrl(url));
        return view(sellerId, orderId);
    }

    public View reconcile(UUID sellerId, UUID orderId) {
        UUID storeId = ownership.ownedStoreId(sellerId);
        orders.findByIdAndStoreId(orderId, storeId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        var shipment = shipments.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found"));
        if (shipment.providerLabelId() == null) throw new RuleConflit("Provider label identifier unavailable");
        String remote = gateway.status(shipment.providerLabelId());
        transactions.executeWithoutResult(tx -> {
            var current = shipments.lockByOrderId(orderId).orElseThrow();
            if (current.status() == ShipmentStatus.LABEL_REQUESTED &&
                    List.of("released", "generated", "posted", "delivered").contains(remote)) {
                current.markLabelPurchased();
            }
            if (current.status() == ShipmentStatus.LABEL_PURCHASED &&
                    List.of("generated", "posted", "delivered").contains(remote)) {
                current.markLabelGenerated();
            }
        });
        if (view(sellerId, orderId).status() == ShipmentStatus.LABEL_PURCHASED && remote.equals("released")) {
            gateway.generate(shipment.providerLabelId());
            if (List.of("generated", "posted", "delivered").contains(gateway.status(shipment.providerLabelId())))
                transactions.executeWithoutResult(tx ->
                        shipments.lockByOrderId(orderId).orElseThrow().markLabelGenerated());
        }
        return view(sellerId, orderId);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildRequest(br.com.ateliedigital.orders.entities.Order order,
                                             String quoteSnapshot, String invoiceKey, String stateRegister) {
        var store = stores.findByIdAndDeletedAtIsNull(order.storeId())
                .orElseThrow(() -> new ResourceNotFoundException("Store not found"));
        var owner = accounts.findByKeycloakId(UUID.fromString(store.getArtisanId()))
                .orElseThrow(() -> new ResourceNotFoundException("Store owner account not found"));
        var customer = accounts.findByKeycloakId(order.checkout().customerId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer account not found"));
        var sourceAddress = object(order.originSnapshot());
        var destinationAddress = object(order.deliveryAddressSnapshot());
        var quote = object(quoteSnapshot);
        if (!(quote.get("packages") instanceof List<?> packages) || packages.size() != 1
                || !(packages.getFirst() instanceof Map<?, ?> packageData)
                || !(packageData.get("dimensions") instanceof Map<?, ?> dimensions)) {
            throw new RuleConflit("Selected service requires an unsupported package configuration");
        }
        var volume = Map.<String, Object>of(
                "height", decimal(dimensions.get("height")),
                "width", decimal(dimensions.get("width")),
                "length", decimal(dimensions.get("length")),
                "weight", decimal(packageData.get("weight")));
        var from = contact(store.getName(), store.getEmail(), store.getPhone(), owner.getCpf(), sourceAddress);
        from.put("state_register", stateRegister.trim());
        var to = contact(customer.getFirstName() + " " + customer.getLastName(), customer.getEmail(),
                customer.getCellphone(), customer.getCpf(), destinationAddress);
        to.put("country_id", "BR");
        var items = em.createQuery("select i from OrderItem i where i.order.id = :id", OrderItem.class)
                .setParameter("id", order.id()).getResultList();
        if (items.isEmpty()) throw new RuleConflit("Order has no products for shipping declaration");
        var products = new ArrayList<Map<String, Object>>();
        for (var item : items) products.add(Map.of(
                "name", item.productNameSnapshot(), "quantity", item.quantity(),
                "unitary_value", BigDecimal.valueOf(item.unitPriceInCents(), 2)));
        var options = Map.<String, Object>of("platform", "Ateliê Digital",
                "insurance_value", BigDecimal.valueOf(order.productsAmount(), 2),
                "invoice", Map.of("key", invoiceKey),
                "tags", List.of(Map.of("tag", order.id().toString())));
        return Map.of("service", Integer.parseInt(quote.get("id").toString()),
                "from", from, "to", to, "products", products, "volumes", List.of(volume), "options", options);
    }

    private static Map<String, Object> contact(String name, String email, String phone, String cpf,
                                               Map<String, Object> address) {
        if (cpf == null || !cpf.matches("[0-9]{11}")) throw new RuleConflit("Shipping contact CPF incomplete");
        var result = new LinkedHashMap<String, Object>();
        result.put("name", name); result.put("email", email);
        result.put("phone", phone.replaceAll("\\D", "")); result.put("document", cpf);
        result.put("address", address.get("street")); result.put("number", address.get("number"));
        result.put("district", address.get("neighborhood")); result.put("city", address.get("city"));
        result.put("postal_code", address.get("postalCode")); result.put("state_abbr", address.get("state"));
        result.put("complement", "");
        return result;
    }

    private Map<String, Object> object(String json) { return mapper.readValue(json, Map.class); }
    private static BigDecimal decimal(Object value) {
        if (value == null) throw new RuleConflit("Shipping package dimensions incomplete");
        var number = new BigDecimal(value.toString());
        if (number.signum() <= 0) throw new RuleConflit("Shipping package dimensions invalid");
        return number;
    }
}
