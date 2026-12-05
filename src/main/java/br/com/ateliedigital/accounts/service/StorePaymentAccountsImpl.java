package br.com.ateliedigital.accounts.service;

import br.com.ateliedigital.accounts.repository.SubAccountRepository;
import br.com.ateliedigital.accounts.model.SubAccount;
import br.com.ateliedigital.exceptions.RuleConflit;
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
                .orElseThrow(() -> new RuleConflit(
                        "Store payment account must be linked before checkout"));
        if (account.status() != SubAccount.Status.ACTIVE || account.providerExternalId() == null) {
            throw new RuleConflit(
                    "Store payment account is not active; current status: " + account.status());
        }
        return account.providerExternalId();
    }
}
