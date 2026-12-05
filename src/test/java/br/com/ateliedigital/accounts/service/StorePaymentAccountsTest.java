package br.com.ateliedigital.accounts.service;

import br.com.ateliedigital.accounts.model.SubAccount;
import br.com.ateliedigital.accounts.repository.SubAccountRepository;
import br.com.ateliedigital.exceptions.RuleConflit;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StorePaymentAccountsTest {
    private final SubAccountRepository repository = mock(SubAccountRepository.class);
    private final StorePaymentAccounts service = new StorePaymentAccountsImpl(repository);

    @Test void onlyActiveSubAccountCanReceiveStoreSplit() {
        var storeId = UUID.randomUUID();
        var account = new SubAccount(storeId, UUID.randomUUID(), Instant.now());
        when(repository.findByStoreId(storeId)).thenReturn(Optional.of(account));
        assertThrows(RuleConflit.class, () -> service.activeProviderId(storeId));
        account.activate("sacc_active");
        assertEquals("sacc_active", service.activeProviderId(storeId));
    }

    @Test void missingSubAccountCannotReceiveStoreSplit() {
        var storeId = UUID.randomUUID();
        when(repository.findByStoreId(storeId)).thenReturn(Optional.empty());
        assertThrows(RuleConflit.class, () -> service.activeProviderId(storeId));
    }
}
