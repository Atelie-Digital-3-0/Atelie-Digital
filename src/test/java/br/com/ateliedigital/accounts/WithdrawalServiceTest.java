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
            subaccounts, gateway, transactions, Clock.fixed(Instant.parse("2026-11-27T12:00:00Z"), ZoneOffset.UTC));
    private final AtomicReference<Withdrawal> saved = new AtomicReference<>();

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
        when(withdrawals.findByExternalId("wd-1")).thenAnswer(call -> Optional.ofNullable(saved.get()));
        when(withdrawals.saveAndFlush(any())).thenAnswer(call -> { saved.set(call.getArgument(0)); return saved.get(); });
    }

    @Test void oneRequestAndReplayProduceOneFinancialPost() {
        when(gateway.withdraw(any())).thenReturn(new WithdrawalGateway.Result("tran_123", "sacc_123", "wd-1",
                700, 80, 620, "COMPLETE", true));
        assertEquals(Withdrawal.Status.COMPLETED, service.request(store, ownerId, "wd-1", 700).status());
        assertEquals(Withdrawal.Status.COMPLETED, service.request(store, ownerId, "wd-1", 700).status());
        verify(gateway, times(1)).withdraw(new WithdrawalGateway.Request("sacc_123", 700, "wd-1"));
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
}
