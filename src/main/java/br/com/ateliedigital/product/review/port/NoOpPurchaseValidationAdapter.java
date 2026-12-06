package br.com.ateliedigital.product.review.port;

import br.com.ateliedigital.product.api.PurchaseValidationPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@ConditionalOnProperty(
        prefix = "atelie.product.reviews",
        name = "purchase-validation-enabled",
        havingValue = "false"
)
public class NoOpPurchaseValidationAdapter implements PurchaseValidationPort {

    @Override
    public boolean hasPurchasedAndReceivedProduct(UUID userId, UUID productId) {
        return true;
    }
}
