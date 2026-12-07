package br.com.ateliedigital.accounts.service;

import br.com.ateliedigital.accounts.audit.WithdrawalAuditTrail;
import br.com.ateliedigital.accounts.integration.abacatepay.SubAccountGateway;
import br.com.ateliedigital.accounts.integration.abacatepay.WithdrawalGateway;
import br.com.ateliedigital.accounts.model.SubAccount;
import br.com.ateliedigital.accounts.model.Withdrawal;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.accounts.repository.SubAccountRepository;
import br.com.ateliedigital.accounts.repository.WithdrawalRepository;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.UUID;

/** Reserves locally under a database lock, then performs the financial POST after commit. */
public class WithdrawalServiceImpl implements WithdrawalService {
    private final StoreOwnership ownership;
    private final AccountRepository owners;
    private final SubAccountRepository accounts;
    private final WithdrawalRepository withdrawals;
    private final SubAccountGateway subAccountGateway;
    private final WithdrawalGateway gateway;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final WithdrawalAuditTrail auditTrail;

    public WithdrawalServiceImpl(StoreOwnership ownership, AccountRepository owners, SubAccountRepository accounts,
                                 WithdrawalRepository withdrawals, SubAccountGateway subAccountGateway,
                                 WithdrawalGateway gateway, TransactionTemplate transactions, Clock clock,
                                 WithdrawalAuditTrail auditTrail) {
        this.ownership = ownership;
        this.owners = owners;
        this.accounts = accounts;
        this.withdrawals = withdrawals;
        this.subAccountGateway = subAccountGateway;
        this.gateway = gateway;
        this.transactions = transactions;
        this.clock = clock;
        this.auditTrail = auditTrail;
    }

    @Override public View request(UUID storeId, UUID ownerId, String key, long amount) {
        ownership.requireOwner(storeId, ownerId);
        if (key == null || key.isBlank() || key.length() > 100 || amount < 100)
            throw new IllegalArgumentException("Invalid withdrawal key or amount");
        String externalId = correlation(storeId, key);
        var local = withdrawals.findByExternalId(externalId).orElse(null);
        if (local != null) return replay(storeId, local, amount);
        var owner = owners.findByKeycloakId(ownerId).orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        String taxId = owner.getCpf();
        if (taxId == null || !taxId.matches("[0-9]{11}")) throw new RuleConflit("Owner identity incomplete");
        var account = accounts.findByStoreId(storeId).orElseThrow(() -> new ResourceNotFoundException("Subaccount not found"));
        if (account.status() != SubAccount.Status.ACTIVE) throw new RuleConflit("Subaccount is not active");
        var remote = subAccountGateway.get(account.providerExternalId());
        if (!account.providerExternalId().equals(remote.providerId()) || !storeId.toString().equals(remote.externalId())
                || !taxId.equals(remote.taxId().replaceAll("\\D", ""))) {
            throw new RuleConflit("Subaccount owner mismatch");
        }
        var draft = transactions.execute(tx -> {
            var locked = accounts.lockByStoreId(storeId).orElseThrow(() -> new ResourceNotFoundException("Subaccount not found"));
            var duplicate = withdrawals.findByExternalId(externalId).orElse(null);
            if (duplicate != null) return new Draft(duplicate, false);
            if (locked.status() != SubAccount.Status.ACTIVE || !locked.id().equals(account.id()))
                throw new RuleConflit("Subaccount changed");
            var mostRecent = withdrawals.findTopBySubAccountIdOrderByCreatedAtDesc(locked.id());
            if (mostRecent.isPresent() && clock.instant().isBefore(mostRecent.get().createdAt().plusSeconds(30)))
                throw new RuleConflit("Wait 30 seconds between subaccount withdrawals");
            long reserved = withdrawals.reservedAmount(locked.id());
            if (amount > remote.availableBalance() || reserved > remote.availableBalance() - amount)
                throw new RuleConflit("Insufficient available balance");
            var created = withdrawals.saveAndFlush(new Withdrawal(locked.id(), externalId, amount, clock.instant()));
            auditTrail.requested(created);
            return new Draft(created, true);
        });
        if (!draft.created()) return replay(storeId, draft.withdrawal(), amount);
        try {
            var result = gateway.withdraw(new WithdrawalGateway.Request(account.providerExternalId(), amount, externalId));
            if (!account.providerExternalId().equals(result.subAccountId()) || !externalId.equals(result.externalId())
                    || result.amount() != amount || result.netAmount() != amount - result.fee())
                throw new IllegalStateException("Withdrawal result mismatch");
            transactions.executeWithoutResult(tx -> {
                var withdrawal = withdrawals.findByExternalId(externalId).orElseThrow();
                var before = auditTrail.snapshot(withdrawal);
                withdrawal.apply(result.providerId(), result.fee(), result.status());
                auditTrail.providerResponded(before, withdrawal);
            });
        } catch (RuntimeException uncertain) {
            // A transport failure can occur after the provider executed the Pix. Never submit again automatically.
            transactions.executeWithoutResult(tx -> {
                var withdrawal = withdrawals.findByExternalId(externalId).orElseThrow();
                var before = auditTrail.snapshot(withdrawal);
                withdrawal.markUnknown();
                auditTrail.outcomeUnknown(before, withdrawal);
            });
        }
        return view(withdrawals.findByExternalId(externalId).orElseThrow());
    }

    @Override public Page<View> list(UUID storeId, UUID ownerId, Pageable pageable) {
        ownership.requireOwner(storeId, ownerId);
        if (pageable == null || pageable.getPageSize() < 1 || pageable.getPageSize() > 100)
            throw new IllegalArgumentException("Invalid page size");
        var account = accounts.findByStoreId(storeId).orElseThrow(() -> new ResourceNotFoundException("Subaccount not found"));
        return withdrawals.findBySubAccountIdOrderByCreatedAtDesc(account.id(), pageable).map(WithdrawalServiceImpl::view);
    }
    @Override public Balance balance(UUID storeId, UUID ownerId) {
        ownership.requireOwner(storeId, ownerId);
        var account = accounts.findByStoreId(storeId).orElseThrow(() -> new ResourceNotFoundException("Subaccount not found"));
        if (account.status() != SubAccount.Status.ACTIVE) throw new RuleConflit("Subaccount is not active");
        var remote = subAccountGateway.get(account.providerExternalId());
        if (!account.providerExternalId().equals(remote.providerId())
                || !storeId.toString().equals(remote.externalId())) {
            throw new RuleConflit("Subaccount owner mismatch");
        }
        long reserved = withdrawals.reservedAmount(account.id());
        return new Balance(Math.max(0, remote.availableBalance() - reserved), remote.blockedBalance(), reserved,
                remote.development());
    }
    private View replay(UUID storeId, Withdrawal withdrawal, long amount) {
        var account = accounts.findByStoreId(storeId).orElseThrow(() -> new ResourceNotFoundException("Subaccount not found"));
        if (!withdrawal.subAccountId().equals(account.id()) || withdrawal.amount() != amount)
            throw new RuleConflit("Withdrawal idempotency key conflicts with an existing request");
        return view(withdrawal);
    }
    private static View view(Withdrawal withdrawal) {
        return new View(withdrawal.id(), withdrawal.amount(), withdrawal.fee(), withdrawal.netAmount(),
                withdrawal.status(), withdrawal.createdAt());
    }
    private static String correlation(UUID storeId, String key) {
        try {
            byte[] input = (storeId + ":" + key).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return "wd_" + java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(input));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
    private record Draft(Withdrawal withdrawal, boolean created) {}
}
