package br.com.ateliedigital.accounts.service;

import br.com.ateliedigital.accounts.audit.SubAccountAuditTrail;
import br.com.ateliedigital.accounts.audit.WithdrawalAuditTrail;
import br.com.ateliedigital.accounts.integration.abacatepay.AbacatePaySubAccountGateway;
import br.com.ateliedigital.accounts.integration.abacatepay.SubAccountGateway;
import br.com.ateliedigital.accounts.integration.abacatepay.AbacatePayWithdrawalGateway;
import br.com.ateliedigital.accounts.integration.abacatepay.WithdrawalGateway;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.accounts.repository.SubAccountRepository;
import br.com.ateliedigital.accounts.repository.WithdrawalRepository;
import br.com.ateliedigital.accounts.repository.WithdrawalEventRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import java.time.Clock;
import org.quartz.*;

@Configuration
@ConditionalOnProperty(prefix = "atelie.accounts.subaccounts", name = "enabled", havingValue = "true")
public class SubAccountConfiguration {
    @Bean SubAccountGateway subAccountGateway(@Value("${atelie.integrations.abacatepay.base-url}") String baseUrl,
                                              @Value("${atelie.integrations.abacatepay.token}") String token,
                                              @Value("${atelie.integrations.abacatepay.development:false}") boolean development,
                                              RestClient.Builder restClientBuilder) {
        if (baseUrl.isBlank() || token.isBlank()) throw new IllegalStateException("AbacatePay subaccount credentials required");
        // Builder do Spring Boot: spans/metricas de cliente HTTP, propagacao W3C e timeouts de spring.http.clients.
        return new AbacatePaySubAccountGateway(restClientBuilder.clone().baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + token).build(), development);
    }
    @Bean SubAccountService subAccountService(StoreOwnership ownership, AccountRepository owners,
                                              SubAccountRepository accounts, SubAccountGateway gateway,
                                              PlatformTransactionManager manager, SubAccountAuditTrail auditTrail) {
        return new SubAccountServiceImpl(ownership, owners, accounts, gateway,
                new TransactionTemplate(manager), Clock.systemUTC(), auditTrail);
    }
    @Bean WithdrawalGateway withdrawalGateway(@Value("${atelie.integrations.abacatepay.base-url}") String baseUrl,
                                              @Value("${atelie.integrations.abacatepay.token}") String token,
                                              @Value("${atelie.integrations.abacatepay.development:false}") boolean development,
                                              RestClient.Builder restClientBuilder) {
        if (baseUrl.isBlank() || token.isBlank()) throw new IllegalStateException("AbacatePay withdrawal credentials required");
        return new AbacatePayWithdrawalGateway(restClientBuilder.clone().baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + token).build(), development);
    }
    @Bean WithdrawalService withdrawalService(StoreOwnership ownership, AccountRepository owners,
                                              SubAccountRepository accounts, WithdrawalRepository withdrawals,
                                              SubAccountGateway subAccountGateway, WithdrawalGateway withdrawalGateway,
                                              PlatformTransactionManager manager, WithdrawalAuditTrail auditTrail) {
        return new WithdrawalServiceImpl(ownership, owners, accounts, withdrawals, subAccountGateway,
                withdrawalGateway, new TransactionTemplate(manager), Clock.systemUTC(), auditTrail);
    }
    @Bean SubAccountReconciliationService subAccountReconciliationService(StoreOwnership ownership,
            AccountRepository owners, SubAccountRepository accounts, SubAccountGateway gateway,
            PlatformTransactionManager manager,
            @Value("${atelie.integrations.abacatepay.development:false}") boolean development,
            SubAccountAuditTrail auditTrail) {
        return new SubAccountReconciliationServiceImpl(ownership, owners, accounts, gateway,
                new TransactionTemplate(manager), development, auditTrail);
    }
    @Bean JobDetail subAccountReconciliationJobDetail(SubAccountReconciliationService reconciliation) {
        var detail = JobBuilder.newJob(SubAccountReconciliationJob.class)
                .withIdentity("accounts-subaccount-reconciliation").storeDurably().build();
        detail.getJobDataMap().put("reconciliation", reconciliation);
        return detail;
    }
    @Bean Trigger subAccountReconciliationTrigger(JobDetail subAccountReconciliationJobDetail) {
        return TriggerBuilder.newTrigger().forJob(subAccountReconciliationJobDetail)
                .withIdentity("accounts-subaccount-reconciliation-trigger")
                .withSchedule(SimpleScheduleBuilder.simpleSchedule().withIntervalInSeconds(60).repeatForever())
                .build();
    }
    @Bean WithdrawalWebhookIngestion withdrawalWebhookIngestion(WithdrawalRepository withdrawals,
            WithdrawalEventRepository events, PlatformTransactionManager manager,
            tools.jackson.databind.ObjectMapper mapper,
            @Value("${atelie.integrations.abacatepay.webhook-secret}") String secret,
            @Value("${atelie.integrations.abacatepay.webhook-signing-key}") String signingKey,
            @Value("${atelie.integrations.abacatepay.development:false}") boolean development,
            WithdrawalAuditTrail auditTrail) {
        return new WithdrawalWebhookIngestionImpl(withdrawals, events, new TransactionTemplate(manager),
                mapper, secret, signingKey, development, auditTrail);
    }
    @Bean JobDetail withdrawalEventReconciliationJobDetail(WithdrawalWebhookIngestion ingestion) {
        var detail = JobBuilder.newJob(WithdrawalEventReconciliationJob.class)
                .withIdentity("accounts-withdrawal-event-recovery").storeDurably().build();
        detail.getJobDataMap().put("ingestion", ingestion);
        return detail;
    }
    @Bean Trigger withdrawalEventReconciliationTrigger(JobDetail withdrawalEventReconciliationJobDetail) {
        return TriggerBuilder.newTrigger().forJob(withdrawalEventReconciliationJobDetail)
                .withIdentity("accounts-withdrawal-event-recovery-trigger")
                .withSchedule(SimpleScheduleBuilder.simpleSchedule().withIntervalInSeconds(60).repeatForever())
                .build();
    }
}
