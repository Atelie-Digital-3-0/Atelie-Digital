package br.com.ateliedigital.orders.audit;

import br.com.ateliedigital.audit.AuditAction;
import br.com.ateliedigital.audit.AuditChange;
import br.com.ateliedigital.audit.AuditManagement;
import br.com.ateliedigital.orders.entities.Payment;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * O que o módulo orders audita no pagamento: a criação da tentativa e as mudanças de status, do identificador no
 * provedor, da taxa real e da data de pagamento. Antes de mudar o pagamento, tire um retrato com {@code snapshot};
 * depois, informe o retrato ao registrar a mudança. Mudança que não altera esses campos não gera log.
 * O código PIX ({@code br_code}) nunca vai no log: ele é a própria cobrança.
 */
@Component
public class PaymentAuditTrail {
    private static final String PAYMENTS = "payments";

    private final AuditManagement audit;

    public PaymentAuditTrail(AuditManagement audit) {
        this.audit = audit;
    }

    public Map<String, String> snapshot(Payment payment) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("status", Objects.toString(payment.status(), null));
        fields.put("provider_external_id", payment.providerExternalId());
        fields.put("actual_fee", Objects.toString(payment.actualFee(), null));
        fields.put("paid_at", Objects.toString(payment.paidAt(), null));
        return fields;
    }

    public void paymentCreated(Payment payment) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("checkout_id", Objects.toString(payment.checkout().id(), null));
        values.put("attempt_number", String.valueOf(payment.attemptNumber()));
        values.put("amount", String.valueOf(payment.amount()));
        values.put("expected_fee", String.valueOf(payment.expectedFee()));
        values.put("status", Objects.toString(payment.status(), null));
        audit.record(AuditAction.INSERT, PAYMENTS, payment.id(), AuditChange.created(values),
                "Criação da tentativa de pagamento.");
    }

    public void pixCreated(Map<String, String> before, Payment payment) {
        updated(before, payment, "PIX criado no provedor.");
    }

    public void creationUnknown(Map<String, String> before, Payment payment) {
        updated(before, payment, "Resultado da criação do PIX desconhecido; aguardando conciliação.");
    }

    public void creationRejected(Map<String, String> before, Payment payment) {
        updated(before, payment, "Criação do PIX recusada pelo provedor.");
    }

    public void paymentConfirmed(Map<String, String> before, Payment payment) {
        updated(before, payment, "Pagamento confirmado pelo provedor.");
    }

    public void paymentExpired(Map<String, String> before, Payment payment) {
        updated(before, payment, "Pagamento expirado ou cancelado no provedor.");
    }

    public void feeRecorded(Map<String, String> before, Payment payment) {
        updated(before, payment, "Taxa real do pagamento registrada.");
    }

    private void updated(Map<String, String> before, Payment payment, String reason) {
        Map<String, AuditChange> changes = AuditChange.between(before, snapshot(payment));
        if (!changes.isEmpty()) {
            audit.record(AuditAction.UPDATE, PAYMENTS, payment.id(), changes, reason);
        }
    }
}
