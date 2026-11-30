package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.services.OrderReadServiceImpl;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderReadServiceTest {
    @Test void sellerCanOnlyReadOrdersForOwnStore() {
        var orders = mock(OrderRepository.class);
        var ownership = mock(StoreOwnership.class);
        var seller = UUID.randomUUID(); var ownStore = UUID.randomUUID(); var order = UUID.randomUUID();
        when(ownership.ownedStoreId(seller)).thenReturn(ownStore);
        when(orders.findByIdAndStoreId(order, ownStore)).thenReturn(Optional.empty());
        var service = new OrderReadServiceImpl(orders, ownership);
        assertThrows(ResourceNotFoundException.class, () -> service.sellerOrder(seller, order));
        verify(orders).findByIdAndStoreId(order, ownStore);
        verify(orders, never()).findById(order);
    }

    @Test void customerQueryIsScopedByIdentity() {
        var orders = mock(OrderRepository.class);
        var ownership = mock(StoreOwnership.class);
        var customer = UUID.randomUUID(); var order = UUID.randomUUID();
        var service = new OrderReadServiceImpl(orders, ownership);
        assertThrows(ResourceNotFoundException.class, () -> service.customerOrder(customer, order));
        verify(orders).findByIdAndCheckoutCustomerId(order, customer);
        verifyNoInteractions(ownership);
    }
}
