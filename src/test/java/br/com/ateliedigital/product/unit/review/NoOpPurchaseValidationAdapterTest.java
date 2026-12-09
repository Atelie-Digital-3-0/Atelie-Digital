package br.com.ateliedigital.product.unit.review;

import br.com.ateliedigital.product.review.port.NoOpPurchaseValidationAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NoOpPurchaseValidationAdapterTest {

    @Test
    @DisplayName("com a validacao de compra desligada, qualquer usuario pode avaliar qualquer produto")
    void alwaysAllowsReview() {
        var adapter = new NoOpPurchaseValidationAdapter();

        assertThat(adapter.hasPurchasedAndReceivedProduct(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                UUID.fromString("00000000-0000-0000-0000-000000000002"))).isTrue();
    }
}
