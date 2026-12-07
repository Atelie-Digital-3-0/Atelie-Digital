package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.services.OrderReadServiceImpl;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.orders.entities.Checkout;
import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Page;
import br.com.ateliedigital.orders.enums.OrderStatus;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderReadServiceTest {
    @Test void sellerStatusFilterIsScopedToOwnStore() {
        var orders = mock(OrderRepository.class);
        var ownership = mock(StoreOwnership.class);
        var seller = UUID.randomUUID(); var ownStore = UUID.randomUUID();
        var pageable = PageRequest.of(0, 10);
        when(ownership.ownedStoreId(seller)).thenReturn(ownStore);
        when(orders.findByStoreIdAndStatus(ownStore, OrderStatus.PAID, pageable))
                .thenReturn(Page.empty(pageable));

        new OrderReadServiceImpl(orders, ownership, mock(AccountRepository.class)).sellerOrders(seller, OrderStatus.PAID, pageable);

        verify(orders).findByStoreIdAndStatus(ownStore, OrderStatus.PAID, pageable);
        verify(orders, never()).findByStoreId(any(), any());
    }
    @Test void sellerCanOnlyReadOrdersForOwnStore() {
        var orders = mock(OrderRepository.class);
        var ownership = mock(StoreOwnership.class);
        var seller = UUID.randomUUID(); var ownStore = UUID.randomUUID(); var order = UUID.randomUUID();
        when(ownership.ownedStoreId(seller)).thenReturn(ownStore);
        when(orders.findByIdAndStoreId(order, ownStore)).thenReturn(Optional.empty());
        var service = new OrderReadServiceImpl(orders, ownership, mock(AccountRepository.class));
        assertThrows(ResourceNotFoundException.class, () -> service.sellerOrder(seller, order));
        verify(orders).findByIdAndStoreId(order, ownStore);
        verify(orders, never()).findById(order);
    }

    @Test void sellerReadsOnlyTheAddressSnapshotOfOwnOrder() {
        var orders = mock(OrderRepository.class);
        var ownership = mock(StoreOwnership.class);
        var seller = UUID.randomUUID(); var store = UUID.randomUUID(); var orderId = UUID.randomUUID();
        var order = mock(Order.class);
        when(ownership.ownedStoreId(seller)).thenReturn(store);
        when(orders.findByIdAndStoreId(orderId, store)).thenReturn(Optional.of(order));
        when(order.deliveryAddressSnapshot()).thenReturn("""
                {"postalCode":"01018020","street":"Rua Exemplo","number":"12",
                 "neighborhood":"Centro","city":"São Paulo","state":"SP"}
                """);

        var result = new OrderReadServiceImpl(orders, ownership, mock(AccountRepository.class))
                .sellerDeliveryAddress(seller, orderId);

        assertEquals("Rua Exemplo", result.street());
        assertEquals("01018020", result.postalCode());
        verify(orders).findByIdAndStoreId(orderId, store);
    }

    @Test void customerQueryIsScopedByIdentity() {
        var orders = mock(OrderRepository.class);
        var ownership = mock(StoreOwnership.class);
        var customer = UUID.randomUUID(); var order = UUID.randomUUID();
        var service = new OrderReadServiceImpl(orders, ownership, mock(AccountRepository.class));
        assertThrows(ResourceNotFoundException.class, () -> service.customerOrder(customer, order));
        verify(orders).findByIdAndCheckoutCustomerId(order, customer);
        verifyNoInteractions(ownership);
    }

    @Test void sellerListIncludesCustomerNameOnlyForOrdersInOwnStore() {
        var orders = mock(OrderRepository.class);
        var ownership = mock(StoreOwnership.class);
        var accounts = mock(AccountRepository.class);
        var seller = UUID.randomUUID(); var store = UUID.randomUUID(); var customerId = UUID.randomUUID();
        var checkoutId = UUID.randomUUID();
        var pageable = PageRequest.of(0, 10);
        var order = mock(Order.class); var checkout = mock(Checkout.class);
        var account = new Account();
        account.setId(customerId); account.setFirstName("Ana"); account.setLastName("Silva");
        when(ownership.ownedStoreId(seller)).thenReturn(store);
        when(orders.findByStoreId(store, pageable)).thenReturn(new org.springframework.data.domain.PageImpl<>(java.util.List.of(order)));
        when(order.checkout()).thenReturn(checkout);
        when(checkout.id()).thenReturn(checkoutId);
        when(checkout.customerId()).thenReturn(customerId);
        when(accounts.findAllById(java.util.List.of(customerId))).thenReturn(java.util.List.of(account));

        var result = new OrderReadServiceImpl(orders, ownership, accounts).sellerOrders(seller, pageable);

        assertEquals("Ana Silva", result.getContent().getFirst().customerName());
        verify(orders).findByStoreId(store, pageable);
    }
}
