package br.com.ateliedigital.accounts.service;

import br.com.ateliedigital.accounts.audit.SubAccountAuditTrail;
import br.com.ateliedigital.accounts.integration.abacatepay.SubAccountGateway;
import br.com.ateliedigital.accounts.model.SubAccount;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.accounts.repository.SubAccountRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.springframework.transaction.support.TransactionTemplate;

/** Recovers uncertain provisioning by documented externalId search, without creating remotely. */
public class SubAccountReconciliationServiceImpl implements SubAccountReconciliationService {
    private final StoreOwnership ownership;
    private final AccountRepository owners;
    private final SubAccountRepository accounts;
    private final SubAccountGateway gateway;
    private final TransactionTemplate transactions;
    private final boolean development;
    private final SubAccountAuditTrail auditTrail;
    public SubAccountReconciliationServiceImpl(StoreOwnership ownership, AccountRepository owners,
                                               SubAccountRepository accounts, SubAccountGateway gateway,
                                               TransactionTemplate transactions, boolean development,
                                               SubAccountAuditTrail auditTrail) {
        this.ownership = ownership;
        this.owners = owners;
        this.accounts = accounts;
        this.gateway = gateway;
        this.transactions = transactions;
        this.development = development;
        this.auditTrail = auditTrail;
    }
    @Override public int reconcile(int limit) {
        if (limit < 1 || limit > 50) throw new IllegalArgumentException("Invalid reconciliation batch size");
        int recovered = 0;
        for (var local : accounts.findTop50ByStatusOrderByCreatedAtAsc(SubAccount.Status.UNKNOWN).stream().limit(limit).toList()) {
            try {
                var ownerId = ownership.ownerId(local.storeId());
                var owner = owners.findByKeycloakId(ownerId).orElseThrow();
                var remote = gateway.findByExternalId(local.storeId().toString()).orElse(null);
                if (remote == null || remote.development() != development || owner.getCpf() == null
                        || !owner.getCpf().equals(remote.taxId().replaceAll("\\D", ""))
                        || !local.storeId().toString().equals(remote.externalId())) continue;
                transactions.executeWithoutResult(tx -> {
                    var locked = accounts.lockByStoreId(local.storeId()).orElseThrow();
                    if (locked.status() == SubAccount.Status.UNKNOWN && locked.providerExternalId() == null
                            && java.util.Objects.equals(locked.id(), local.id())) {
                        var before = auditTrail.snapshot(locked);
                        locked.activate(remote.providerId());
                        auditTrail.recovered(before, locked);
                    }
                });
                recovered++;
            } catch (RuntimeException invalidOrUnavailable) {
                // Keep UNKNOWN for the next read-only scan or operational review.
            }
        }
        return recovered;
    }
}
