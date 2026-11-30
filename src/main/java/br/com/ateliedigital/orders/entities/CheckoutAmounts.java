package br.com.ateliedigital.orders.entities;

import java.util.List;
import java.util.UUID;
import java.util.ArrayList;
import java.util.HashSet;

/** Monetary amounts are in BRL cents. Inputs must come from server-side quotes. */
public record CheckoutAmounts(long products, long shipping, long commission, long total,
                              List<StoreSplit> splits) {
    public record StoreAmount(UUID storeId, long products, long shipping) {}
    public record StoreSplit(UUID storeId, long products, long commission, long transfer) {}

    public static CheckoutAmounts calculate(List<StoreAmount> stores, long expectedPixFee) {
        if (stores == null || stores.isEmpty() || stores.size() > 10 || expectedPixFee < 0) {
            throw new IllegalArgumentException("Expected 1 to 10 stores and a nonnegative PIX fee");
        }
        long products = 0, shipping = 0, commission = 0;
        var ids = new HashSet<UUID>();
        var splits = new ArrayList<StoreSplit>();
        for (var store : stores) {
            if (store == null || store.storeId() == null || !ids.add(store.storeId())
                    || store.products() <= 0 || store.shipping() < 0) {
                throw new IllegalArgumentException("Invalid or duplicate store amounts");
            }
            // 5% = 1/20. Quotient/remainder avoids overflow even at Long.MAX_VALUE.
            long fee = store.products() / 20 + (store.products() % 20 >= 10 ? 1 : 0);
            products = Math.addExact(products, store.products());
            shipping = Math.addExact(shipping, store.shipping());
            commission = Math.addExact(commission, fee);
            splits.add(new StoreSplit(store.storeId(), store.products(), fee, store.products() - fee));
        }
        if (commission < expectedPixFee) {
            throw new IllegalArgumentException("Commission does not cover the expected PIX fee");
        }
        return new CheckoutAmounts(products, shipping, commission,
                Math.addExact(products, shipping), List.copyOf(splits));
    }
}
