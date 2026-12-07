package br.com.ateliedigital.accounts;

import br.com.ateliedigital.accounts.integration.abacatepay.SubAccountGateway;
import br.com.ateliedigital.accounts.integration.abacatepay.WithdrawalGateway;
import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.model.SubAccount;
import br.com.ateliedigital.accounts.model.Withdrawal;
import br.com.ateliedigital.accounts.repository.*;
import br.com.ateliedigital.accounts.service.WithdrawalServiceImpl;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WithdrawalServiceTest {
    private final UUID store = UUID.randomUUID(), ownerId = UUID.randomUUID(), accountId = UUID.randomUUID();
    private final StoreOwnership ownership = mock(StoreOwnership.class);
    private final AccountRepository owners = mock(AccountRepository.class);
    private final SubAccountRepository accounts = mock(SubAccountRepository.class);
    private final WithdrawalRepository withdrawals = mock(WithdrawalRepository.class);
    private final SubAccountGateway subaccounts = mock(SubAccountGateway.class);
    private final WithdrawalGateway gateway = mock(WithdrawalGateway.class);
    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private final WithdrawalServiceImpl service = new WithdrawalServiceImpl(ownership, owners, accounts, withdrawals,
            subaccounts, gateway, transactions, Clock.fixed(Instant.parse("2026-11-27T12:00:00Z"), ZoneOffset.UTC),
            mock(br.com.ateliedigital.accounts.audit.WithdrawalAuditTrail.class));
    private final java.util.Map<String, Withdrawal> saved = new java.util.concurrent.ConcurrentHashMap<>();

    WithdrawalServiceTest() {
        when(transactions.execute(any())).thenAnswer(call -> ((TransactionCallback<?>) call.getArgument(0))
                .doInTransaction(mock(TransactionStatus.class)));
        doAnswer(call -> { ((java.util.function.Consumer<TransactionStatus>) call.getArgument(0))
                .accept(mock(TransactionStatus.class)); return null; }).when(transactions).executeWithoutResult(any());
        var owner = new Account(); owner.setCpf("11144477735");
        when(owners.findByKeycloakId(ownerId)).thenReturn(Optional.of(owner));
        var account = mock(SubAccount.class);
        when(account.id()).thenReturn(accountId);
        when(account.status()).thenReturn(SubAccount.Status.ACTIVE);
        when(account.providerExternalId()).thenReturn("sacc_123");
        when(accounts.findByStoreId(store)).thenReturn(Optional.of(account));
        when(accounts.lockByStoreId(store)).thenReturn(Optional.of(account));
        when(subaccounts.get("sacc_123")).thenReturn(new SubAccountGateway.SubAccount("sacc_123", "11144477735",
                store.toString(), 1000, 0, true));
        when(withdrawals.findByExternalId(anyString())).thenAnswer(call -> Optional.ofNullable(saved.get(call.getArgument(0))));
        when(withdrawals.saveAndFlush(any())).thenAnswer(call -> {
            Withdrawal withdrawal = call.getArgument(0);
            saved.put(withdrawal.externalId(), withdrawal);
            return withdrawal;
        });
    }

    @Test void oneRequestAndReplayProduceOneFinancialPost() {
        when(gateway.withdraw(any())).thenAnswer(call -> {
            var request = call.getArgument(0, WithdrawalGateway.Request.class);
            return new WithdrawalGateway.Result("tran_123", "sacc_123", request.externalId(),
                    700, 80, 620, "COMPLETE", true);
        });
        assertEquals(Withdrawal.Status.COMPLETED, service.request(store, ownerId, "wd-1", 700).status());
        assertEquals(Withdrawal.Status.COMPLETED, service.request(store, ownerId, "wd-1", 700).status());
        var request = org.mockito.ArgumentCaptor.forClass(WithdrawalGateway.Request.class);
        verify(gateway, times(1)).withdraw(request.capture());
        assertEquals("sacc_123", request.getValue().subAccountId());
        assertEquals(700, request.getValue().amount());
        assertTrue(request.getValue().externalId().startsWith("wd_"));
        assertThrows(RuntimeException.class, () -> service.request(store, ownerId, "wd-1", 800));
        verify(ownership, times(3)).requireOwner(store, ownerId);
    }

    @Test void timeoutIsUnknownAndNeverAutomaticallyResubmitted() {
        when(gateway.withdraw(any())).thenThrow(new IllegalStateException("timeout"));
        assertEquals(Withdrawal.Status.UNKNOWN, service.request(store, ownerId, "wd-1", 700).status());
        assertEquals(Withdrawal.Status.UNKNOWN, service.request(store, ownerId, "wd-1", 700).status());
        verify(gateway, times(1)).withdraw(any());
    }

    @Test void pendingLocalBalancePreventsOverdraw() {
        when(withdrawals.reservedAmount(accountId)).thenReturn(500L);
        assertThrows(RuntimeException.class, () -> service.request(store, ownerId, "wd-1", 700));
        verifyNoInteractions(gateway);
    }

    @Test void balanceDeductsPendingLocalWithdrawals() {
        when(withdrawals.reservedAmount(accountId)).thenReturn(250L);
        var result = service.balance(store, ownerId);
        assertEquals(750, result.available());
        assertEquals(250, result.reserved());
        assertTrue(result.development());
        verify(ownership).requireOwner(store, ownerId);
    }

    @Test void providerThirtySecondIntervalIsEnforcedBeforePost() {
        var prior = new Withdrawal(accountId, "prior", 100, Instant.parse("2026-11-27T11:59:50Z"));
        when(withdrawals.findTopBySubAccountIdOrderByCreatedAtDesc(accountId)).thenReturn(Optional.of(prior));
        assertThrows(RuntimeException.class, () -> service.request(store, ownerId, "wd-1", 700));
        verifyNoInteractions(gateway);
    }

    @Test void identicalClientKeyOnDifferentStoresGetsDifferentRemoteCorrelation() {
        var secondStore = UUID.randomUUID(); var secondAccountId = UUID.randomUUID();
        var second = mock(SubAccount.class);
        when(second.id()).thenReturn(secondAccountId);
        when(second.status()).thenReturn(SubAccount.Status.ACTIVE);
        when(second.providerExternalId()).thenReturn("sacc_456");
        when(accounts.findByStoreId(secondStore)).thenReturn(Optional.of(second));
        when(accounts.lockByStoreId(secondStore)).thenReturn(Optional.of(second));
        when(subaccounts.get("sacc_456")).thenReturn(new SubAccountGateway.SubAccount("sacc_456", "11144477735",
                secondStore.toString(), 1000, 0, true));
        when(gateway.withdraw(any())).thenAnswer(call -> {
            var request = call.getArgument(0, WithdrawalGateway.Request.class);
            return new WithdrawalGateway.Result("tran_" + request.subAccountId(), request.subAccountId(),
                    request.externalId(), request.amount(), 80, request.amount() - 80, "COMPLETE", true);
        });
        service.request(store, ownerId, "shared-key", 700);
        service.request(secondStore, ownerId, "shared-key", 700);
        var requests = org.mockito.ArgumentCaptor.forClass(WithdrawalGateway.Request.class);
        verify(gateway, times(2)).withdraw(requests.capture());
        assertNotEquals(requests.getAllValues().get(0).externalId(), requests.getAllValues().get(1).externalId());
    }
}
