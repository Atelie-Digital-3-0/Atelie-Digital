package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.enums.OrderStatus;
import br.com.ateliedigital.orders.enums.ShipmentStatus;
import br.com.ateliedigital.orders.integrations.melhorenvio.MelhorEnvioLabelGateway;
import br.com.ateliedigital.orders.repositories.ShipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

@Service
@ConditionalOnProperty(prefix = "atelie.orders.melhorenvio.labels", name = "enabled", havingValue = "true")
public class ShipmentTrackingJob {
    private static final Logger log = LoggerFactory.getLogger(ShipmentTrackingJob.class);
    private final ShipmentRepository shipments;
    private final MelhorEnvioLabelGateway gateway;
    private final TransactionTemplate transactions;

    public ShipmentTrackingJob(ShipmentRepository shipments, MelhorEnvioLabelGateway gateway,
                               PlatformTransactionManager manager) {
        this.shipments = shipments;
        this.gateway = gateway;
        this.transactions = new TransactionTemplate(manager);
    }

    @Scheduled(fixedDelayString = "${atelie.orders.melhorenvio.labels.poll-ms:300000}")
    public void poll() {
        for (var status : List.of(ShipmentStatus.LABEL_GENERATED, ShipmentStatus.SHIPPED)) {
            for (var shipment : shipments.findTop50ByStatusAndProviderLabelIdIsNotNullOrderByStatusChangedAtAsc(status)) {
                try {
                    String remote = gateway.status(shipment.providerLabelId());
                    if (remote.equals("posted") || remote.equals("delivered")) advance(shipment.id(), remote);
                } catch (RuntimeException failure) {
                    log.warn("Could not refresh shipment {} from Melhor Envio", shipment.id(), failure);
                }
            }
        }
    }

    private void advance(UUID shipmentId, String remote) {
        transactions.executeWithoutResult(tx -> {
            var shipment = shipments.lockById(shipmentId).orElseThrow();
            var order = shipment.order();
            if (shipment.status() == ShipmentStatus.LABEL_GENERATED) {
                if (order.status() == OrderStatus.PAID) order.markProcessing();
                if (order.status() == OrderStatus.PROCESSING) order.markShipped();
                shipment.markShipped();
            }
            if (remote.equals("delivered") && shipment.status() == ShipmentStatus.SHIPPED
                    && order.status() == OrderStatus.SHIPPED) {
                order.markDelivered();
                shipment.markDelivered();
            }
        });
    }
}
