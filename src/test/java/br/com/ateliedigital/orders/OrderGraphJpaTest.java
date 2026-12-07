package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.entities.*;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.orders.repositories.PaymentRepository;
import br.com.ateliedigital.orders.repositories.ShipmentRepository;
import br.com.ateliedigital.orders.services.CustomerPurchaseService;
import br.com.ateliedigital.orders.services.OrderReadService;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;
import java.util.UUID;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class OrderGraphJpaTest extends PostgresIntegrationTest {
    @Autowired EntityManager em;
    @Autowired OrderRepository orders;
    @Autowired PaymentRepository payments;
    @Autowired ShipmentRepository shipments;
    @Autowired CustomerPurchaseService purchases;
    @Autowired OrderReadService orderReadService;
    @Autowired PlatformTransactionManager transactionManager;
    @Test void orderReadIncludesCheckoutIdOutsideThePersistenceContext() {
        var customerId = UUID.randomUUID();
        var storeId = UUID.randomUUID();
        var now = Instant.parse("2026-11-26T12:00:00Z");
        var amounts = CheckoutAmounts.calculate(List.of(
                new CheckoutAmounts.StoreAmount(storeId, 10000, 500)), 80);
        var checkoutId = new TransactionTemplate(transactionManager).execute(status -> {
            var checkout = new Checkout(customerId, UUID.randomUUID().toString(), "hash", now, amounts);
            em.persist(checkout);
            em.persist(new Order(checkout, storeId, amounts.splits().getFirst(), 500,
                    "delivery snapshot", "origin snapshot", now));
            em.flush();
            return checkout.id();
        });

        var page = orderReadService.customerOrders(customerId,
                org.springframework.data.domain.PageRequest.of(0, 10));
        assertEquals(1, page.getTotalElements());
        assertEquals(checkoutId, page.getContent().getFirst().checkoutId());
    }
    @Test @Transactional void twoStoresShareOnePaymentAndKeepIndependentSnapshots() {
        for (Class<?> type : List.of(Order.class,OrderItem.class,Shipment.class,PaymentSplit.class)) {
            assertTrue(em.getMetamodel().getEntities().stream().anyMatch(e -> e.getJavaType() == type),
                    type.getSimpleName() + " must be mapped");
        }
        var now = Instant.parse("2026-11-26T12:00:00Z");
        var amounts = CheckoutAmounts.calculate(List.of(
                new CheckoutAmounts.StoreAmount(UUID.randomUUID(),10000,1500),
                new CheckoutAmounts.StoreAmount(UUID.randomUUID(),20000,1500)),80);
        var checkout = new Checkout(UUID.randomUUID(),UUID.randomUUID().toString(),"hash",now,amounts);
        em.persist(checkout);
        em.persist(new Checkout(checkout.customerId(), UUID.randomUUID().toString(), "hash", now, amounts));
        var payment = new Payment(checkout,1,33000,80,now);
        em.persist(payment);
        for (var split : amounts.splits()) {
            var order = new Order(checkout,split.storeId(),split,1500,"delivery snapshot","origin snapshot",now);
            em.persist(order);
            em.persist(new OrderItem(order,UUID.randomUUID(),null,"Product snapshot",null,split.products(),1));
            em.persist(new Shipment(order,"quote and volumes snapshot",1500));
            em.persist(new PaymentSplit(payment,split,"sacc_" + split.storeId()));
        }
        em.flush();
        em.clear();
        assertEquals(2L, em.createQuery("select count(o) from Order o where o.checkout.id=:id",Long.class)
                .setParameter("id",checkout.id()).getSingleResult());
        Object[] values = (Object[]) em.createNativeQuery("select sum(products_amount), sum(commission_amount), sum(transfer_amount) from orders.payment_splits where payment_id=:id")
                .setParameter("id",payment.id()).getSingleResult();
        assertEquals("30000", values[0].toString());
        assertEquals("1500", values[1].toString());
        assertEquals("28500", values[2].toString());
        assertEquals(2L, em.createQuery("select count(s) from Shipment s where s.order.checkout.id=:id",Long.class)
                .setParameter("id",checkout.id()).getSingleResult());
        assertEquals(2, orders.findByCheckoutId(checkout.id()).size());
        var purchasePage = purchases.list(checkout.customerId(), org.springframework.data.domain.PageRequest.of(0, 20));
        assertEquals(1, purchasePage.getTotalElements());
        assertEquals(2, purchasePage.getContent().getFirst().orders().size());
        assertEquals(1, purchasePage.getContent().getFirst().orders().getFirst().items().size());
        assertEquals(2, purchases.get(checkout.customerId(), checkout.id()).orders().size());
        assertThrows(br.com.ateliedigital.exceptions.ResourceNotFoundException.class,
                () -> purchases.get(UUID.randomUUID(), checkout.id()));
        assertEquals(2, orders.findByCheckoutCustomerId(checkout.customerId(),
                org.springframework.data.domain.PageRequest.of(0, 20)).getTotalElements());
        assertEquals(0, orders.findByCheckoutCustomerId(UUID.randomUUID(),
                org.springframework.data.domain.PageRequest.of(0, 20)).getTotalElements());
        var one = orders.findByCheckoutId(checkout.id()).getFirst();
        var storePage = org.springframework.data.domain.PageRequest.of(0, 10);
        assertEquals(1, orders.findByStoreId(one.storeId(), storePage).getTotalElements());
        assertEquals(0, orders.findByStoreId(UUID.randomUUID(), storePage).getTotalElements());
        assertTrue(orders.findByIdAndStoreId(one.id(), one.storeId()).isPresent());
        assertTrue(orders.findByIdAndStoreId(one.id(), UUID.randomUUID()).isEmpty());
        assertTrue(orders.findByIdAndCheckoutCustomerId(one.id(), UUID.randomUUID()).isEmpty());
        assertEquals(1, payments.findByCheckoutId(checkout.id()).size());
        assertEquals(2, shipments.findByOrderCheckoutId(checkout.id()).size());
        assertEquals(List.of("Product snapshot","Product snapshot"),em.createQuery(
                "select i.productNameSnapshot from OrderItem i where i.order.checkout.id=:id",String.class)
                .setParameter("id",checkout.id()).getResultList());
    }
}
