package br.com.ateliedigital.orders;

import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.orders.entities.Checkout;
import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.entities.OrderItem;
import br.com.ateliedigital.orders.entities.Shipment;
import br.com.ateliedigital.orders.enums.OrderStatus;
import br.com.ateliedigital.orders.enums.ShipmentStatus;
import br.com.ateliedigital.orders.integrations.melhorenvio.MelhorEnvioLabelGateway;
import br.com.ateliedigital.orders.integrations.ShippingGateway;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.orders.repositories.ShipmentRepository;
import br.com.ateliedigital.orders.services.ShipmentLabelService;
import br.com.ateliedigital.store.model.StoreModel;
import br.com.ateliedigital.store.repository.StoreRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ShipmentLabelServiceTest {
    private final UUID sellerId = UUID.randomUUID(), storeId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID(), orderId = UUID.randomUUID();
    private final StoreOwnership ownership = mock(StoreOwnership.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final ShipmentRepository shipments = mock(ShipmentRepository.class);
    private final StoreRepository stores = mock(StoreRepository.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final EntityManager em = mock(EntityManager.class);
    private final MelhorEnvioLabelGateway gateway = mock(MelhorEnvioLabelGateway.class);
    private final ShippingGateway shippingGateway = mock(ShippingGateway.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private ShipmentLabelService service;
    private Shipment shipment;

    @BeforeEach void setup() {
        when(manager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        when(ownership.ownedStoreId(sellerId)).thenReturn(storeId);
        var order = mock(Order.class);
        var checkout = mock(Checkout.class);
        when(order.id()).thenReturn(orderId);
        when(order.storeId()).thenReturn(storeId);
        when(order.status()).thenReturn(OrderStatus.PAID);
        when(order.checkout()).thenReturn(checkout);
        when(checkout.customerId()).thenReturn(customerId);
        when(order.productsAmount()).thenReturn(10000L);
        String address = "{\"street\":\"Rua Um\",\"number\":\"10\",\"neighborhood\":\"Centro\",\"city\":\"Natal\",\"state\":\"RN\",\"postalCode\":\"59000000\"}";
        when(order.originSnapshot()).thenReturn(address);
        when(order.deliveryAddressSnapshot()).thenReturn(address);
        when(orders.findByIdAndStoreId(orderId, storeId)).thenReturn(Optional.of(order));
        String quote = "{\"id\":1,\"packages\":[{\"dimensions\":{\"height\":10,\"width\":12,\"length\":15},\"weight\":0.3}]}";
        shipment = new Shipment(order, quote, 2000);
        when(shipments.findByOrderId(orderId)).thenReturn(Optional.of(shipment));
        when(shipments.lockByOrderId(orderId)).thenReturn(Optional.of(shipment));
        var store = new StoreModel();
        store.setArtisanId(sellerId.toString()); store.setName("Loja");
        store.setEmail("loja@example.com"); store.setPhone("84999999999");
        when(stores.findByIdAndDeletedAtIsNull(storeId)).thenReturn(Optional.of(store));
        var seller = new Account();
        seller.setCpf("12345678909");
        var customer = new Account();
        customer.setCpf("98765432100"); customer.setFirstName("Cliente"); customer.setLastName("Silva");
        customer.setEmail("cliente@example.com"); customer.setCellphone("84988888888");
        when(accounts.findByKeycloakId(sellerId)).thenReturn(Optional.of(seller));
        when(accounts.findByKeycloakId(customerId)).thenReturn(Optional.of(customer));
        @SuppressWarnings("unchecked") TypedQuery<OrderItem> query = mock(TypedQuery.class);
        when(em.createQuery("select i from OrderItem i where i.order.id = :id", OrderItem.class)).thenReturn(query);
        when(query.setParameter("id", orderId)).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of(new OrderItem(order, UUID.randomUUID(), null, "Peça", null, 10000, 1)));
        service = new ShipmentLabelService(ownership, orders, shipments, stores, accounts, em,
                new ObjectMapper(), gateway, shippingGateway, manager);
    }

    @Test void purchasesOnceAndExposesPrintLink() {
        when(gateway.addToCart(any())).thenReturn(new MelhorEnvioLabelGateway.CartItem("label-1", 1500));
        when(gateway.status("label-1")).thenReturn("released", "generated");
        when(gateway.printUrl("label-1")).thenReturn("https://example.com/label.pdf");
        var result = service.create(sellerId, orderId, "1".repeat(44), "ISENTO");
        assertEquals(ShipmentStatus.LABEL_GENERATED, result.status());
        assertEquals("https://example.com/label.pdf", result.printUrl());
        assertEquals(1500L, result.actualAmount());
        assertThrows(RuntimeException.class, () -> service.create(sellerId, orderId, "1".repeat(44), "ISENTO"));
        verify(gateway, times(1)).purchase("label-1");
    }

    @Test void blocksUnexpectedPriceBeforePayment() {
        when(gateway.addToCart(any())).thenReturn(new MelhorEnvioLabelGateway.CartItem("label-2", 2500));
        assertThrows(RuntimeException.class, () -> service.create(sellerId, orderId, "1".repeat(44), "ISENTO"));
        assertEquals(ShipmentStatus.LABEL_REQUESTED, shipment.status());
        assertEquals("label-2", shipment.providerLabelId());
        verify(gateway, never()).purchase(any());
    }

    @Test void contingencyLabelAllowsPlatformToCoverDifference() {
        var request = new ShippingGateway.QuoteRequest("59000000", "59000000", List.of(
                new ShippingGateway.Product("item", 100, 100, 100, 300, 10000, 1)));
        var fallback = new ObjectMapper().writeValueAsString(java.util.Map.of(
                "fallback", true, "quoteRequest", request));
        shipment = new Shipment(shipment.order(), fallback, 2500);
        when(shipments.findByOrderId(orderId)).thenReturn(Optional.of(shipment));
        when(shipments.lockByOrderId(orderId)).thenReturn(Optional.of(shipment));
        String providerQuote = "{\"id\":1,\"packages\":[{\"dimensions\":{\"height\":10,\"width\":12,\"length\":15},\"weight\":0.3}]}";
        when(shippingGateway.quote(any())).thenReturn(List.of(
                new ShippingGateway.Quote("1", "Correios", 3000, 5, providerQuote)));
        when(gateway.addToCart(any())).thenReturn(new MelhorEnvioLabelGateway.CartItem("label-fallback", 3000));
        when(gateway.status("label-fallback")).thenReturn("released", "generated");
        when(gateway.printUrl("label-fallback")).thenReturn("https://example.com/fallback.pdf");

        var result = service.create(sellerId, orderId, "1".repeat(44), "ISENTO");

        assertEquals(ShipmentStatus.LABEL_GENERATED, result.status());
        assertEquals(3000L, result.actualAmount());
        verify(gateway).purchase("label-fallback");
    }

    @Test void doesNotRepeatUncertainPurchase() {
        when(gateway.addToCart(any())).thenReturn(new MelhorEnvioLabelGateway.CartItem("label-3", 1500));
        doThrow(new IllegalStateException("timeout")).when(gateway).purchase("label-3");
        assertThrows(RuntimeException.class, () -> service.create(sellerId, orderId, "1".repeat(44), "ISENTO"));
        assertThrows(RuntimeException.class, () -> service.create(sellerId, orderId, "1".repeat(44), "ISENTO"));
        verify(gateway, times(1)).purchase("label-3");
    }

    @Test void waitsForProviderPaymentBeforeGenerating() {
        when(gateway.addToCart(any())).thenReturn(new MelhorEnvioLabelGateway.CartItem("label-4", 1500));
        when(gateway.status("label-4")).thenReturn("pending");
        var result = service.create(sellerId, orderId, "1".repeat(44), "ISENTO");
        assertEquals(ShipmentStatus.LABEL_REQUESTED, result.status());
        verify(gateway, never()).generate(any());
        verify(gateway, times(1)).purchase("label-4");
    }
}
