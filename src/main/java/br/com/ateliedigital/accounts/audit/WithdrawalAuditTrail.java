package br.com.ateliedigital.accounts.audit;

import br.com.ateliedigital.accounts.model.Withdrawal;
import br.com.ateliedigital.audit.AuditAction;
import br.com.ateliedigital.audit.AuditChange;
import br.com.ateliedigital.audit.AuditManagement;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * O que o módulo accounts audita nos saques: a reserva do saque e as mudanças de status, do identificador no
 * provedor, da taxa e do valor líquido. Valores em centavos. Antes de mudar o saque, tire um retrato com
 * {@code snapshot}; depois, informe o retrato ao registrar a mudança. Mudança que não altera esses campos, como
 * a repetição de um evento do provedor, não gera log. Os eventos de webhook ({@code withdrawal_events}) não são
 * auditados: já são a evidência imutável do provedor.
 */
@Component
public class WithdrawalAuditTrail {
    private static final String WITHDRAWALS = "withdrawals";

    private final AuditManagement audit;

    public WithdrawalAuditTrail(AuditManagement audit) {
        this.audit = audit;
    }

    public Map<String, String> snapshot(Withdrawal withdrawal) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("status", Objects.toString(withdrawal.status(), null));
        fields.put("provider_external_id", withdrawal.providerExternalId());
        fields.put("fee", Objects.toString(withdrawal.fee(), null));
        fields.put("net_amount", Objects.toString(withdrawal.netAmount(), null));
        return fields;
    }

    public void requested(Withdrawal withdrawal) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("sub_account_id", Objects.toString(withdrawal.subAccountId(), null));
        values.put("external_id", withdrawal.externalId());
        values.put("amount", String.valueOf(withdrawal.amount()));
        values.put("status", Objects.toString(withdrawal.status(), null));
        audit.record(AuditAction.INSERT, WITHDRAWALS, withdrawal.id(), AuditChange.created(values),
                "Solicitação de saque; saldo reservado.");
    }

    public void providerResponded(Map<String, String> before, Withdrawal withdrawal) {
        updated(before, withdrawal, "Resposta do provedor à solicitação de saque.");
    }

    public void outcomeUnknown(Map<String, String> before, Withdrawal withdrawal) {
        updated(before, withdrawal, "Resultado do saque desconhecido; aguardando confirmação do provedor.");
    }

    public void providerEventApplied(Map<String, String> before, Withdrawal withdrawal) {
        updated(before, withdrawal, "Situação do saque confirmada pelo evento do provedor.");
    }

    private void updated(Map<String, String> before, Withdrawal withdrawal, String reason) {
        Map<String, AuditChange> changes = AuditChange.between(before, snapshot(withdrawal));
        if (!changes.isEmpty()) {
            audit.record(AuditAction.UPDATE, WITHDRAWALS, withdrawal.id(), changes, reason);
        }
    }
}
