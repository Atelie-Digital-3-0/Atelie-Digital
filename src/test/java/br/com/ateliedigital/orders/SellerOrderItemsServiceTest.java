package br.com.ateliedigital.orders;

import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.orders.repositories.OrderItemRepository;
import br.com.ateliedigital.orders.services.OrderReadService;
import br.com.ateliedigital.orders.services.SellerOrderItemsService;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class SellerOrderItemsServiceTest {
    @Test void rejectsOtherStoresOrderBeforeReadingItsProducts() {
        var orders = mock(OrderReadService.class);
        var items = mock(OrderItemRepository.class);
        var sellerId = UUID.randomUUID();
        var orderId = UUID.randomUUID();
        when(orders.sellerOrder(sellerId, orderId)).thenThrow(new ResourceNotFoundException("Order not found"));

        assertThrows(ResourceNotFoundException.class,
                () -> new SellerOrderItemsService(orders, items).forSeller(sellerId, orderId));
        verifyNoInteractions(items);
    }
}
