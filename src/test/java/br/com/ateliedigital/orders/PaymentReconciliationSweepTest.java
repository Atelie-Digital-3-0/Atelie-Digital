package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.repositories.PaymentRepository;
import br.com.ateliedigital.orders.services.PaymentReconciliationSweepImpl;
import br.com.ateliedigital.orders.services.PaymentSettlementService;
import br.com.ateliedigital.orders.services.PaymentWebhookIngestion;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PaymentReconciliationSweepTest {
    @Test void duePaymentsAndPendingWebhooksAreRecoveredIndependently() {
        var payments = mock(PaymentRepository.class);
        var settlement = mock(PaymentSettlementService.class);
        var webhooks = mock(PaymentWebhookIngestion.class);
        var now = Instant.parse("2026-11-27T12:00:00Z");
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        when(payments.findDueForReconciliation(eq(now), any())).thenReturn(List.of(a, b));
        doThrow(new IllegalStateException("gateway down")).when(settlement).reconcile(a);
        when(webhooks.recoverPending(10)).thenReturn(1);
        var sweep = new PaymentReconciliationSweepImpl(payments, settlement, webhooks,
                Clock.fixed(now, ZoneOffset.UTC));
        assertEquals(2, sweep.runBatch(10));
        verify(settlement).reconcile(a);
        verify(settlement).reconcile(b);
        verify(webhooks).recoverPending(10);
    }
}
