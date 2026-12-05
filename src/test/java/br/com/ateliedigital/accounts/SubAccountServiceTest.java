package br.com.ateliedigital.accounts;

import br.com.ateliedigital.accounts.integration.abacatepay.SubAccountGateway;
import br.com.ateliedigital.accounts.integration.abacatepay.SubAccountGatewayException;
import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.model.SubAccount;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.accounts.repository.SubAccountRepository;
import br.com.ateliedigital.accounts.service.SubAccountServiceImpl;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SubAccountServiceTest {
    private final UUID storeId = UUID.randomUUID();
    private final UUID ownerId = UUID.randomUUID();
    private final StoreOwnership ownership = mock(StoreOwnership.class);
    private final AccountRepository owners = mock(AccountRepository.class);
    private final SubAccountRepository accounts = mock(SubAccountRepository.class);
    private final SubAccountGateway gateway = mock(SubAccountGateway.class);
    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private final SubAccountServiceImpl service = new SubAccountServiceImpl(ownership, owners, accounts,
            gateway, transactions, Clock.fixed(Instant.parse("2026-11-27T12:00:00Z"), ZoneOffset.UTC),
            mock(br.com.ateliedigital.accounts.audit.SubAccountAuditTrail.class));

    SubAccountServiceTest() {
        when(transactions.execute(any())).thenAnswer(invocation ->
                ((TransactionCallback<?>) invocation.getArgument(0)).doInTransaction(mock(TransactionStatus.class)));
        doAnswer(invocation -> {
            ((java.util.function.Consumer<TransactionStatus>) invocation.getArgument(0))
                    .accept(mock(TransactionStatus.class));
            return null;
        }).when(transactions).executeWithoutResult(any());
    }

    @Test void provisionsOwnedStoreOnceAndReplaysWithoutRemoteWrite() {
        var owner = owner();
        when(owners.findByKeycloakId(ownerId)).thenReturn(Optional.of(owner));
        var persisted = new AtomicReference<SubAccount>();
        when(accounts.findByStoreId(storeId)).thenAnswer(ignored -> Optional.ofNullable(persisted.get()));
        when(accounts.saveAndFlush(any(SubAccount.class))).thenAnswer(invocation -> {
            var account = invocation.getArgument(0, SubAccount.class);
            persisted.set(account);
            return account;
        });
        when(gateway.create(any())).thenReturn(new SubAccountGateway.SubAccount("sacc_123", owner.getCpf(),
                storeId.toString(), 0, 0, true));
        var result = service.provision(storeId, ownerId);
        assertEquals(SubAccount.Status.ACTIVE, result.status());
        assertEquals("sacc_123", result.providerId());
        assertEquals(result, service.provision(storeId, ownerId));
        verify(gateway).create(new SubAccountGateway.CreateSubAccount("Ana Silva", owner.getCpf(), storeId.toString()));
        verify(accounts).saveAndFlush(any(SubAccount.class));
    }

    @Test void uncertainAttemptNeverRepeatsExternalCreate() {
        var existing = new SubAccount(storeId, UUID.randomUUID(), Instant.now());
        when(accounts.findByStoreId(storeId)).thenReturn(Optional.of(existing));
        assertEquals(SubAccount.Status.REQUESTED, service.provision(storeId, ownerId).status());
        verifyNoInteractions(gateway, owners);
    }

    @Test void remoteTimeoutRemainsUnknownAndNeverTriggersBlindRetry() {
        var persisted = new AtomicReference<SubAccount>();
        when(accounts.findByStoreId(storeId)).thenAnswer(ignored -> Optional.ofNullable(persisted.get()));
        when(accounts.saveAndFlush(any(SubAccount.class))).thenAnswer(invocation -> {
            var account = invocation.getArgument(0, SubAccount.class);
            persisted.set(account);
            return account;
        });
        when(owners.findByKeycloakId(ownerId)).thenReturn(Optional.of(owner()));
        when(gateway.create(any())).thenThrow(new IllegalStateException("timeout"));
        assertEquals(SubAccount.Status.UNKNOWN, service.provision(storeId, ownerId).status());
        assertEquals(SubAccount.Status.UNKNOWN, service.provision(storeId, ownerId).status());
        verify(gateway, times(1)).create(any());
    }

    @Test void definitiveRejectionCanBeRetriedAfterProviderFeatureIsEnabled() {
        var persisted = new AtomicReference<SubAccount>();
        when(accounts.findByStoreId(storeId)).thenAnswer(ignored -> Optional.ofNullable(persisted.get()));
        when(accounts.lockByStoreId(storeId)).thenAnswer(ignored -> Optional.ofNullable(persisted.get()));
        when(accounts.saveAndFlush(any(SubAccount.class))).thenAnswer(invocation -> {
            var account = invocation.getArgument(0, SubAccount.class);
            persisted.set(account);
            return account;
        });
        var owner = owner();
        when(owners.findByKeycloakId(ownerId)).thenReturn(Optional.of(owner));
        when(gateway.create(any()))
                .thenThrow(new SubAccountGatewayException(SubAccountGatewayException.Outcome.REJECTED,
                        "feature disabled", null))
                .thenReturn(new SubAccountGateway.SubAccount("sacc_enabled", owner.getCpf(),
                        storeId.toString(), 0, 0, true));

        assertEquals(SubAccount.Status.FAILED, service.provision(storeId, ownerId).status());
        var retried = service.provision(storeId, ownerId);
        assertEquals(SubAccount.Status.ACTIVE, retried.status());
        assertEquals("sacc_enabled", retried.providerId());
        verify(gateway, times(2)).create(any());
    }

    @Test void ownershipIsCheckedBeforeExposingAccountOrCallingGateway() {
        doThrow(new org.springframework.security.access.AccessDeniedException("not owner"))
                .when(ownership).requireOwner(storeId, ownerId);
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> service.provision(storeId, ownerId));
        verifyNoInteractions(accounts, owners, gateway);
    }

    private Account owner() {
        var owner = new Account();
        owner.setFirstName("Ana"); owner.setLastName("Silva"); owner.setCpf("11144477735");
        return owner;
    }
}
