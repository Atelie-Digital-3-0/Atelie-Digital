package br.com.ateliedigital.orders.dtos;

import java.util.List;
import java.util.UUID;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Client identifiers only. Prices, ownership and quote validity must be checked server-side. */
public record CheckoutRequest(UUID addressId, List<Item> items, List<ShippingSelection> shippingSelections) {
    public record Item(UUID productId, UUID skuId, int quantity) {}
    public record ShippingSelection(UUID storeId, UUID quoteId, String serviceId) {}
    public CheckoutRequest normalized() {
        return normalized(true);
    }
    private CheckoutRequest normalized(boolean requireSelection) {
        if (addressId == null || items == null || items.isEmpty() || items.size() > 1000
                || shippingSelections == null || (requireSelection && shippingSelections.isEmpty())
                || shippingSelections.size() > 10) {
            throw new IllegalArgumentException("Invalid checkout composition");
        }
        record Key(UUID product, UUID sku) {}
        var quantities = new HashMap<Key, Integer>();
        for (var item : items) {
            if (item == null || item.productId() == null || item.quantity() <= 0) {
                throw new IllegalArgumentException("Invalid checkout item");
            }
            quantities.merge(new Key(item.productId(), item.skuId()), item.quantity(), Math::addExact);
        }
        var stores = new HashSet<UUID>();
        String sharedService = null;
        for (var selection : shippingSelections) {
            if (selection == null || selection.storeId() == null || !stores.add(selection.storeId())
                    || selection.quoteId() == null || selection.serviceId() == null
                    || selection.serviceId().isBlank() || selection.serviceId().length() > 128) {
                throw new IllegalArgumentException("Invalid or duplicate shipping selection");
            }
            if (sharedService == null) sharedService = selection.serviceId();
            else if (!sharedService.equals(selection.serviceId())) {
                throw new IllegalArgumentException("One shipping service must cover all stores");
            }
        }
        var sortedItems = quantities.entrySet().stream()
                .map(e -> new Item(e.getKey().product(), e.getKey().sku(), e.getValue()))
                .sorted(Comparator.comparing(Item::productId)
                        .thenComparing(Item::skuId, Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        return new CheckoutRequest(addressId, sortedItems,
                shippingSelections.stream().sorted(Comparator.comparing(ShippingSelection::storeId)).toList());
    }
    /** Versioned, length-delimited canonical encoding; no ambiguous separator concatenation. */
    public String compositionHash() { return hash(false); }
    public String requestHash() { return hash(true); }

    private String hash(boolean includeShippingSelections) {
        var request = normalized(includeShippingSelections);
        try {
            var bytes = new ByteArrayOutputStream();
            var data = new DataOutputStream(bytes);
            data.writeInt(includeShippingSelections ? 1 : 2);
            data.writeUTF(request.addressId().toString());
            data.writeInt(request.items().size());
            for (var item : request.items()) {
                data.writeUTF(item.productId().toString());
                data.writeUTF(item.skuId() == null ? "" : item.skuId().toString());
                data.writeInt(item.quantity());
            }
            if (includeShippingSelections) {
                data.writeInt(request.shippingSelections().size());
                for (var selection : request.shippingSelections()) {
                    data.writeUTF(selection.storeId().toString());
                    data.writeUTF(selection.quoteId().toString());
                    data.writeUTF(selection.serviceId());
                }
            }
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch (IOException | NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Cannot encode checkout request", impossible);
        }
    }
}
