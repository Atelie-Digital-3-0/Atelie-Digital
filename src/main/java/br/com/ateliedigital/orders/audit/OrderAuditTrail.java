package br.com.ateliedigital.orders.audit;

import br.com.ateliedigital.audit.AuditAction;
import br.com.ateliedigital.audit.AuditChange;
import br.com.ateliedigital.audit.AuditManagement;
import br.com.ateliedigital.orders.entities.Order;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * O que o módulo orders audita no pedido: a criação e a mudança de status. Antes de mudar o status, tire um retrato
 * com {@code snapshot}; depois, informe o retrato ao registrar a mudança. Mudança que não altera o status não gera log.
 * Os endereços de entrega e de origem não vão no log, por serem dados pessoais.
 */
@Component
public class OrderAuditTrail {
    private static final String ORDERS = "orders";

    private final AuditManagement audit;

    public OrderAuditTrail(AuditManagement audit) {
        this.audit = audit;
    }

    public Map<String, String> snapshot(Order order) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("status", Objects.toString(order.status(), null));
        return fields;
    }

    public void orderCreated(Order order) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("checkout_id", Objects.toString(order.checkout().id(), null));
        values.put("store_id", Objects.toString(order.storeId(), null));
        values.putAll(snapshot(order));
        values.put("products_amount", String.valueOf(order.productsAmount()));
        values.put("shipping_amount", String.valueOf(order.shippingAmount()));
        values.put("total_amount", String.valueOf(order.totalAmount()));
        values.put("commission_amount", String.valueOf(order.commissionAmount()));
        audit.record(AuditAction.INSERT, ORDERS, order.id(), AuditChange.created(values), "Criação do pedido.");
    }

    public void orderPaid(Map<String, String> before, Order order) {
        statusChanged(before, order, "Pagamento confirmado pelo provedor.");
    }

    public void orderCancelledByExpiredPayment(Map<String, String> before, Order order) {
        statusChanged(before, order, "Pagamento expirado ou cancelado no provedor.");
    }

    public void orderCancelledByRejectedPix(Map<String, String> before, Order order) {
        statusChanged(before, order, "Criação do PIX recusada pelo provedor.");
    }

    private void statusChanged(Map<String, String> before, Order order, String reason) {
        Map<String, AuditChange> changes = AuditChange.between(before, snapshot(order));
        if (!changes.isEmpty()) {
            audit.record(AuditAction.UPDATE, ORDERS, order.id(), changes, reason);
        }
    }
}
