package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.product.api.PurchaseValidationPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Component
@ConditionalOnProperty(
        prefix = "atelie.product.reviews",
        name = "purchase-validation-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class OrderPurchaseValidationAdapter implements PurchaseValidationPort {

    private final OrderRepository orderRepository;

    public OrderPurchaseValidationAdapter(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasPurchasedAndReceivedProduct(UUID userId, UUID productId) {
        return orderRepository.existsDeliveredOrderWithProduct(userId, productId);
    }
}
