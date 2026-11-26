package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.entities.Checkout;
import br.com.ateliedigital.orders.entities.CheckoutAmounts;
import br.com.ateliedigital.orders.enums.CheckoutStatus;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class CheckoutJpaTest extends PostgresIntegrationTest {
    @Autowired EntityManager em;

    @Test @Transactional void lifecycleAndFinancialSnapshotSurviveReload() {
        assertTrue(em.getMetamodel().getEntities().stream().anyMatch(e -> e.getJavaType() == Checkout.class),
                "Checkout must be mapped");
        var now = Instant.parse("2026-11-26T12:00:00Z");
        var amounts = CheckoutAmounts.calculate(List.of(new CheckoutAmounts.StoreAmount(UUID.randomUUID(), 10000, 1000)), 80);
        var checkout = new Checkout(UUID.randomUUID(), UUID.randomUUID().toString(), "hash", now, amounts);
        em.persist(checkout);
        checkout.requestCancellation(now);
        checkout.confirmPayment(now.plusSeconds(10));
        em.flush();
        var id = em.getEntityManagerFactory().getPersistenceUnitUtil().getIdentifier(checkout);
        em.clear();
        var restored = em.find(Checkout.class, id);
        assertEquals(CheckoutStatus.PAID, restored.status());
        assertEquals(now.plusSeconds(10), restored.paidAt());
        Object[] values = (Object[]) em.createNativeQuery("select products_amount, shipping_amount, total_amount, commission_amount, version from orders.checkouts where id=:id")
                .setParameter("id", id).getSingleResult();
        assertArrayEquals(new Object[]{10000L, 1000L, 11000L, 500L, 1L}, values);
    }
}
