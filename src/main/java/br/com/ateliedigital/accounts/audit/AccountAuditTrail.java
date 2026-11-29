package br.com.ateliedigital.accounts.audit;

import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.model.Address;
import br.com.ateliedigital.audit.AuditAction;
import br.com.ateliedigital.audit.AuditChange;
import br.com.ateliedigital.audit.AuditManagement;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * O que o módulo accounts audita. Antes de alterar uma entidade, tire um retrato com {@code snapshot};
 * depois, informe o retrato ao registrar a atualização. Atualização sem mudança não gera log.
 * Inclusão e exclusão levam todos os valores preenchidos do registro, além do identificador do dono.
 */
@Component
public class AccountAuditTrail {
    private static final String ACCOUNTS = "accounts";
    private static final String ADDRESSES = "addresses";

    private final AuditManagement audit;

    public AccountAuditTrail(AuditManagement audit) {
        this.audit = audit;
    }

    public Map<String, String> snapshot(Account account) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("first_name", account.getFirstName());
        fields.put("last_name", account.getLastName());
        fields.put("cellphone", account.getCellphone());
        fields.put("date_of_birth", Objects.toString(account.getDateOfBirth(), null));
        fields.put("cpf", account.getCpf());
        fields.put("email", account.getEmail());
        fields.put("bio", account.getBio());
        return fields;
    }

    public Map<String, String> snapshot(Address address) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("zip_code", address.getZipCode());
        fields.put("street", address.getStreet());
        fields.put("number", address.getNumber());
        fields.put("complement", address.getComplement());
        fields.put("neighborhood", address.getNeighborhood());
        fields.put("city", address.getCity());
        fields.put("state", address.getState());
        fields.put("is_main", String.valueOf(address.isMain()));
        return fields;
    }

    public void accountCreated(Account account) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("keycloak_id", Objects.toString(account.getKeycloakId(), null));
        values.putAll(snapshot(account));
        created(ACCOUNTS, account.getId(), AuditChange.created(maskCpf(values)));
    }

    public void accountUpdated(Map<String, String> before, Account account) {
        // Compara os valores completos e so depois mascara: CPFs diferentes podem ter a mesma mascara.
        updated(ACCOUNTS, account.getId(), AuditChange.between(before, snapshot(account)));
    }

    public void artisanRoleGranted(UUID accountId) {
        audit.record(AuditAction.UPDATE, ACCOUNTS, accountId,
                Map.of("role", new AuditChange(null, "ARTISAN")), "Concessão do papel ARTISAN.");
    }

    public void addressCreated(Address address) {
        created(ADDRESSES, address.getId(), AuditChange.created(allValues(address)));
    }

    public void addressUpdated(Map<String, String> before, Address address) {
        updated(ADDRESSES, address.getId(), AuditChange.between(before, snapshot(address)));
    }

    public void addressDeleted(Address address) {
        audit.record(AuditAction.DELETE, ADDRESSES, address.getId(), AuditChange.deleted(allValues(address)),
                "Exclusão de registro em " + ADDRESSES + ".");
    }

    private Map<String, String> allValues(Address address) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("account_id", Objects.toString(address.getAccount().getId(), null));
        values.putAll(snapshot(address));
        return values;
    }

    /** O CPF e mascarado antes de montar o log; valor ausente continua ausente. */
    private static Map<String, String> maskCpf(Map<String, String> values) {
        values.computeIfPresent("cpf", (field, cpf) -> CpfMask.mask(cpf));
        return values;
    }

    private void created(String resource, UUID id, Map<String, AuditChange> changes) {
        audit.record(AuditAction.INSERT, resource, id, changes, "Criação de registro em " + resource + ".");
    }

    private void updated(String resource, UUID id, Map<String, AuditChange> changes) {
        if (!changes.isEmpty()) {
            Map<String, AuditChange> masked = new LinkedHashMap<>(changes);
            masked.computeIfPresent("cpf", (field, change) ->
                    new AuditChange(CpfMask.mask(change.oldValue()), CpfMask.mask(change.newValue())));
            audit.record(AuditAction.UPDATE, resource, id, masked, "Atualização de registro em " + resource + ".");
        }
    }
}
