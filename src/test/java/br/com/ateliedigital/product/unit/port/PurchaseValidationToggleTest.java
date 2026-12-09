package br.com.ateliedigital.product.unit.port;

import br.com.ateliedigital.product.api.PurchaseValidationPort;
import br.com.ateliedigital.product.review.port.NoOpPurchaseValidationAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Adaptador usado quando a validacao de compra das avaliacoes esta desligada
 * ({@code atelie.product.reviews.purchase-validation-enabled=false}): libera qualquer usuario/produto.
 */
class PurchaseValidationToggleTest {
    @Test
    @DisplayName("com a validacao desligada qualquer usuario pode avaliar qualquer produto")
    void allowsEveryone() {
        PurchaseValidationPort port = new NoOpPurchaseValidationAdapter();

        assertThat(port.hasPurchasedAndReceivedProduct(
                UUID.fromString("00000000-0000-0000-0000-00000000a001"),
                UUID.fromString("00000000-0000-0000-0000-000000000101"))).isTrue();
        assertThat(port.hasPurchasedAndReceivedProduct(null, null)).isTrue();
    }

    @Test
    @DisplayName("so e registrado quando a propriedade vale false")
    void onlyActiveWhenValidationIsDisabled() {
        ConditionalOnProperty condition = NoOpPurchaseValidationAdapter.class.getAnnotation(ConditionalOnProperty.class);

        assertThat(condition.prefix()).isEqualTo("atelie.product.reviews");
        assertThat(condition.name()).containsExactly("purchase-validation-enabled");
        assertThat(condition.havingValue()).isEqualTo("false");
        assertThat(condition.matchIfMissing()).isFalse();
    }
}
