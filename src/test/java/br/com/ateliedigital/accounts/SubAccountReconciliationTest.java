package br.com.ateliedigital.accounts;

import br.com.ateliedigital.accounts.integration.abacatepay.SubAccountGateway;
import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.model.SubAccount;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.accounts.repository.SubAccountRepository;
import br.com.ateliedigital.accounts.service.SubAccountReconciliationServiceImpl;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SubAccountReconciliationTest {
    @Test void recoversOnlyExactOwnerAndCorrelation() {
        var store = UUID.randomUUID(); var ownerId = UUID.randomUUID();
        var account = new SubAccount(store, UUID.randomUUID(), Instant.now()); account.markUnknown();
        var ownership = mock(StoreOwnership.class);
        when(ownership.ownerId(store)).thenReturn(ownerId);
        var owners = mock(AccountRepository.class);
        var owner = new Account(); owner.setCpf("11144477735");
        when(owners.findByKeycloakId(ownerId)).thenReturn(Optional.of(owner));
        var accounts = mock(SubAccountRepository.class);
        when(accounts.findTop50ByStatusOrderByCreatedAtAsc(SubAccount.Status.UNKNOWN)).thenReturn(List.of(account));
        when(accounts.lockByStoreId(store)).thenReturn(Optional.of(account));
        var gateway = mock(SubAccountGateway.class);
        when(gateway.findByExternalId(store.toString())).thenReturn(Optional.of(new SubAccountGateway.SubAccount(
                "sacc_123", "11144477735", store.toString(), 0, 0, true)));
        var tx = mock(TransactionTemplate.class);
        doAnswer(call -> { ((java.util.function.Consumer<TransactionStatus>) call.getArgument(0))
                .accept(mock(TransactionStatus.class)); return null; }).when(tx).executeWithoutResult(any());
        var service = new SubAccountReconciliationServiceImpl(ownership, owners, accounts, gateway, tx, true,
                mock(br.com.ateliedigital.accounts.audit.SubAccountAuditTrail.class));
        assertEquals(1, service.reconcile(10));
        assertEquals(SubAccount.Status.ACTIVE, account.status());
        assertEquals("sacc_123", account.providerExternalId());
    }

    @Test void doesNotLinkAProductionSubaccountInDevelopmentEnvironment() {
        var store = UUID.randomUUID(); var ownerId = UUID.randomUUID();
        var account = new SubAccount(store, UUID.randomUUID(), Instant.now()); account.markUnknown();
        var ownership = mock(StoreOwnership.class);
        when(ownership.ownerId(store)).thenReturn(ownerId);
        var owners = mock(AccountRepository.class);
        var owner = new Account(); owner.setCpf("11144477735");
        when(owners.findByKeycloakId(ownerId)).thenReturn(Optional.of(owner));
        var accounts = mock(SubAccountRepository.class);
        when(accounts.findTop50ByStatusOrderByCreatedAtAsc(SubAccount.Status.UNKNOWN)).thenReturn(List.of(account));
        var gateway = mock(SubAccountGateway.class);
        when(gateway.findByExternalId(store.toString())).thenReturn(Optional.of(new SubAccountGateway.SubAccount(
                "sacc_123", "11144477735", store.toString(), 0, 0, false)));
        var service = new SubAccountReconciliationServiceImpl(ownership, owners, accounts, gateway,
                mock(TransactionTemplate.class), true,
                mock(br.com.ateliedigital.accounts.audit.SubAccountAuditTrail.class));
        assertEquals(0, service.reconcile(10));
        assertEquals(SubAccount.Status.UNKNOWN, account.status());
        verify(accounts, never()).lockByStoreId(any());
    }
}
