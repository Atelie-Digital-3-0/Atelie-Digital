package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.services.OrderReadService;
import br.com.ateliedigital.orders.services.ShipmentViewServiceImpl;
import br.com.ateliedigital.orders.repositories.ShipmentRepository;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShipmentViewServiceTest {
    @Test void unauthorizedOrderNeverLoadsShipment() {
        var orders = mock(OrderReadService.class); var shipments = mock(ShipmentRepository.class);
        var customer = UUID.randomUUID(); var order = UUID.randomUUID();
        when(orders.customerOrder(customer, order)).thenThrow(new ResourceNotFoundException("Order not found"));
        var service = new ShipmentViewServiceImpl(orders, shipments);
        assertThrows(ResourceNotFoundException.class, () -> service.forCustomer(customer, order));
        verifyNoInteractions(shipments);
    }
}
