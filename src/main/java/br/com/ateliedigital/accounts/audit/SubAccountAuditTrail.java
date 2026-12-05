package br.com.ateliedigital.accounts.audit;

import br.com.ateliedigital.accounts.model.SubAccount;
import br.com.ateliedigital.audit.AuditAction;
import br.com.ateliedigital.audit.AuditChange;
import br.com.ateliedigital.audit.AuditManagement;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * O que o módulo accounts audita na subconta de pagamento da loja: a criação da solicitação e as mudanças de status e
 * do identificador no provedor. Antes de mudar a subconta, tire um retrato com {@code snapshot}; depois, informe o
 * retrato ao registrar a mudança. Mudança que não altera esses campos não gera log.
 */
@Component
public class SubAccountAuditTrail {
    private static final String SUB_ACCOUNTS = "sub_accounts";

    private final AuditManagement audit;

    public SubAccountAuditTrail(AuditManagement audit) {
        this.audit = audit;
    }

    public Map<String, String> snapshot(SubAccount account) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("status", Objects.toString(account.status(), null));
        fields.put("provider_external_id", account.providerExternalId());
        return fields;
    }

    public void requested(SubAccount account) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("store_id", Objects.toString(account.storeId(), null));
        values.put("correlation_id", Objects.toString(account.correlationId(), null));
        values.putAll(snapshot(account));
        audit.record(AuditAction.INSERT, SUB_ACCOUNTS, account.id(), AuditChange.created(values),
                "Solicitação da subconta de pagamento da loja.");
    }

    public void activated(Map<String, String> before, SubAccount account) {
        updated(before, account, "Subconta ativada pelo provedor.");
    }

    public void creationUnknown(Map<String, String> before, SubAccount account) {
        updated(before, account, "Resultado da criação da subconta desconhecido; aguardando conciliação.");
    }

    public void creationRejected(Map<String, String> before, SubAccount account) {
        updated(before, account, "Criação da subconta rejeitada definitivamente pelo provedor.");
    }

    public void retried(Map<String, String> before, SubAccount account) {
        updated(before, account, "Nova tentativa de criação após rejeição definitiva.");
    }

    public void recovered(Map<String, String> before, SubAccount account) {
        updated(before, account, "Subconta localizada no provedor pela conciliação.");
    }

    private void updated(Map<String, String> before, SubAccount account, String reason) {
        Map<String, AuditChange> changes = AuditChange.between(before, snapshot(account));
        if (!changes.isEmpty()) {
            audit.record(AuditAction.UPDATE, SUB_ACCOUNTS, account.id(), changes, reason);
        }
    }
}
