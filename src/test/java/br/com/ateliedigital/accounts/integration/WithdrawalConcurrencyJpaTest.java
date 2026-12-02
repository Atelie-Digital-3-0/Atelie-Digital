package br.com.ateliedigital.accounts.integration;

import br.com.ateliedigital.accounts.integration.abacatepay.SubAccountGateway;
import br.com.ateliedigital.accounts.integration.abacatepay.WithdrawalGateway;
import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.model.SubAccount;
import br.com.ateliedigital.accounts.model.Withdrawal;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.accounts.repository.SubAccountRepository;
import br.com.ateliedigital.accounts.repository.WithdrawalRepository;
import br.com.ateliedigital.accounts.service.WithdrawalServiceImpl;
import br.com.ateliedigital.exceptions.RuleConflit;
import br.com.ateliedigital.store.service.StoreOwnership;
import br.com.ateliedigital.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class WithdrawalConcurrencyJpaTest extends PostgresIntegrationTest {
    @Autowired SubAccountRepository subAccounts;
    @Autowired WithdrawalRepository withdrawals;
    @Autowired PlatformTransactionManager manager;
    @Autowired br.com.ateliedigital.accounts.audit.WithdrawalAuditTrail auditTrail;

    @Test void concurrentRequestsForOneSubaccountProduceOneProviderPost() throws Exception {
        UUID storeId = UUID.randomUUID(), ownerId = UUID.randomUUID();
        SubAccount account = new SubAccount(storeId, UUID.randomUUID(), Instant.now().minusSeconds(60));
        account.activate("sacc_" + UUID.randomUUID());
        new TransactionTemplate(manager).executeWithoutResult(tx -> subAccounts.saveAndFlush(account));

        var ownership = mock(StoreOwnership.class);
        var owners = mock(AccountRepository.class);
        var remoteAccounts = mock(SubAccountGateway.class);
        var gateway = mock(WithdrawalGateway.class);
        var owner = new Account();
        owner.setCpf("11144477735");
        when(owners.findByKeycloakId(ownerId)).thenReturn(Optional.of(owner));
        when(remoteAccounts.get(account.providerExternalId())).thenReturn(new SubAccountGateway.SubAccount(
                account.providerExternalId(), owner.getCpf(), storeId.toString(), 1000, 0, true));

        var providerEntered = new CountDownLatch(1);
        var releaseProvider = new CountDownLatch(1);
        var posts = new AtomicInteger();
        when(gateway.withdraw(any())).thenAnswer(invocation -> {
            posts.incrementAndGet();
            providerEntered.countDown();
            assertTrue(releaseProvider.await(10, TimeUnit.SECONDS));
            var request = invocation.getArgument(0, WithdrawalGateway.Request.class);
            return new WithdrawalGateway.Result("tran_" + UUID.randomUUID(), request.subAccountId(),
                    request.externalId(), request.amount(), 80, request.amount() - 80, "COMPLETE", true);
        });
        var service = new WithdrawalServiceImpl(ownership, owners, subAccounts, withdrawals, remoteAccounts,
                gateway, new TransactionTemplate(manager), Clock.systemUTC(), auditTrail);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> service.request(storeId, ownerId, "first", 700));
            assertTrue(providerEntered.await(10, TimeUnit.SECONDS));
            var second = pool.submit(() -> service.request(storeId, ownerId, "second", 700));
            var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> second.get(10, TimeUnit.SECONDS));
            assertInstanceOf(RuleConflit.class, failure.getCause());
            releaseProvider.countDown();
            assertEquals(Withdrawal.Status.COMPLETED, first.get(10, TimeUnit.SECONDS).status());
        } finally {
            releaseProvider.countDown();
        }
        assertEquals(1, posts.get());
        assertEquals(1, withdrawals.findBySubAccountIdOrderByCreatedAtDesc(account.id(),
                org.springframework.data.domain.PageRequest.of(0, 10)).getTotalElements());
    }
}
