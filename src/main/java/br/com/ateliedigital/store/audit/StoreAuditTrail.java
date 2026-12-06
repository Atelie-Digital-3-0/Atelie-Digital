package br.com.ateliedigital.store.audit;

import br.com.ateliedigital.audit.AuditAction;
import br.com.ateliedigital.audit.AuditChange;
import br.com.ateliedigital.audit.AuditManagement;
import br.com.ateliedigital.store.model.AddressModel;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * O que o módulo store audita: a atualização do endereço da loja. Antes de alterar a entidade, tire um retrato com
 * {@code snapshot}; depois, informe o retrato ao registrar a atualização. Atualização sem mudança não gera log.
 */
@Component
public class StoreAuditTrail {
    private static final String STORE_ADDRESSES = "store_addresses";

    private final AuditManagement audit;

    public StoreAuditTrail(AuditManagement audit) {
        this.audit = audit;
    }

    public Map<String, String> snapshot(AddressModel address) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("zip_code", address.getZipCode());
        fields.put("street", address.getStreet());
        fields.put("number", address.getNumber());
        fields.put("complement", address.getComplement());
        fields.put("neighborhood", address.getNeighborhood());
        fields.put("city", address.getCity());
        fields.put("state", address.getState());
        return fields;
    }

    public void addressUpdated(Map<String, String> before, AddressModel address) {
        Map<String, AuditChange> changes = AuditChange.between(before, snapshot(address));
        if (!changes.isEmpty()) {
            audit.record(AuditAction.UPDATE, STORE_ADDRESSES, address.getId(), changes,
                    "Atualização de registro em " + STORE_ADDRESSES + ".");
        }
    }
}
