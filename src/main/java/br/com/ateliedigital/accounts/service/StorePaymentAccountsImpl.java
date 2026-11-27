package br.com.ateliedigital.accounts.service;

import br.com.ateliedigital.accounts.repository.SubAccountRepository;
import br.com.ateliedigital.accounts.model.SubAccount;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class StorePaymentAccountsImpl implements StorePaymentAccounts {
    private final SubAccountRepository repository;

    public StorePaymentAccountsImpl(SubAccountRepository repository) {
        this.repository = java.util.Objects.requireNonNull(repository);
    }

    @Override
    public String activeProviderId(UUID storeId) {
        if (storeId == null) throw new IllegalArgumentException("Store required");
        var account = repository.findByStoreId(storeId)
                .orElseThrow(() -> new IllegalStateException("Store has no payment subaccount"));
        if (account.status() != SubAccount.Status.ACTIVE || account.providerExternalId() == null) {
            throw new IllegalStateException("Store payment subaccount is not active");
        }
        return account.providerExternalId();
    }
}
