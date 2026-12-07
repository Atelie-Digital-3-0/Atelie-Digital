package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.repositories.OrderItemRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@ConditionalOnProperty(prefix = "atelie.orders", name = "enabled", havingValue = "true")
public class SellerOrderItemsService {
    public record Item(UUID productId, UUID skuId, String name, String variation,
                       long unitPriceInCents, int quantity, long subtotal) {}

    private final OrderReadService orders;
    private final OrderItemRepository items;

    public SellerOrderItemsService(OrderReadService orders, OrderItemRepository items) {
        this.orders = orders;
        this.items = items;
    }

    @Transactional(readOnly = true)
    public List<Item> forSeller(UUID sellerId, UUID orderId) {
        orders.sellerOrder(sellerId, orderId);
        return items.findByOrderId(orderId).stream()
                .map(item -> new Item(item.productId(), item.skuId(), item.productNameSnapshot(),
                        item.skuSnapshot(), item.unitPriceInCents(), item.quantity(), item.subtotal()))
                .toList();
    }
}
