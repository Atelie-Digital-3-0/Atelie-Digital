package br.com.ateliedigital.accounts.service;

import br.com.ateliedigital.accounts.audit.SubAccountAuditTrail;
import br.com.ateliedigital.accounts.integration.abacatepay.SubAccountGateway;
import br.com.ateliedigital.accounts.model.SubAccount;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.accounts.repository.SubAccountRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;
import java.util.UUID;

public class SubAccountServiceImpl implements SubAccountService {
    private final StoreOwnership ownership;
    private final AccountRepository owners;
    private final SubAccountRepository accounts;
    private final SubAccountGateway gateway;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final SubAccountAuditTrail auditTrail;
    public SubAccountServiceImpl(StoreOwnership ownership, AccountRepository owners,
                                 SubAccountRepository accounts, SubAccountGateway gateway,
                                 TransactionTemplate transactions, Clock clock, SubAccountAuditTrail auditTrail) {
        this.ownership = ownership;
        this.owners = owners;
        this.accounts = accounts;
        this.gateway = gateway;
        this.transactions = transactions;
        this.clock = clock;
        this.auditTrail = auditTrail;
    }
    @Override public View provision(UUID storeId, UUID ownerId) {
        requireOwner(storeId, ownerId);
        var existing = transactions.execute(tx -> accounts.findByStoreId(storeId).orElse(null));
        if (existing != null) return view(existing);
        var owner = owners.findByKeycloakId(ownerId).orElseThrow(() ->
                new br.com.ateliedigital.exceptions.ResourceNotFoundException("Account not found"));
        String name = (owner.getFirstName() + " " + owner.getLastName()).trim();
        String taxId = owner.getCpf();
        if (name.isBlank() || taxId == null || !taxId.matches("[0-9]{11}")) {
            throw new IllegalStateException("Owner identity is incomplete");
        }
        var candidate = new SubAccount(storeId, UUID.randomUUID(), clock.instant());
        try {
            transactions.executeWithoutResult(tx -> {
                accounts.saveAndFlush(candidate);
                auditTrail.requested(candidate);
            });
        } catch (DataIntegrityViolationException conflict) {
            // The unique store key belongs to a concurrent request. Never create twice remotely.
            return get(storeId, ownerId);
        }
        try {
            var remote = gateway.create(new SubAccountGateway.CreateSubAccount(name, taxId, storeId.toString()));
            if (remote == null || !remote.externalId().equals(storeId.toString())
                    || !remote.taxId().replaceAll("\\D", "").equals(taxId)) {
                throw new IllegalStateException("Subaccount owner mismatch");
            }
            transactions.executeWithoutResult(tx -> {
                var account = accounts.findByStoreId(storeId).orElse(candidate);
                var before = auditTrail.snapshot(account);
                account.activate(remote.providerId());
                auditTrail.activated(before, account);
            });
        } catch (RuntimeException uncertain) {
            transactions.executeWithoutResult(tx -> {
                var account = accounts.findByStoreId(storeId).orElse(candidate);
                var before = auditTrail.snapshot(account);
                account.markUnknown();
                auditTrail.creationUnknown(before, account);
            });
        }
        return get(storeId, ownerId);
    }
    @Override public View get(UUID storeId, UUID ownerId) {
        requireOwner(storeId, ownerId);
        return transactions.execute(tx -> view(accounts.findByStoreId(storeId).orElseThrow(() ->
                new br.com.ateliedigital.exceptions.ResourceNotFoundException("Subaccount not found"))));
    }
    private void requireOwner(UUID storeId, UUID ownerId) {
        if (storeId == null || ownerId == null) throw new IllegalArgumentException("Store and owner required");
        ownership.requireOwner(storeId, ownerId);
    }
    private static View view(SubAccount account) {
        return new View(account.storeId(), account.status(), account.providerExternalId());
    }
}
