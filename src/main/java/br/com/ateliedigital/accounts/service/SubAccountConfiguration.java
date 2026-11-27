package br.com.ateliedigital.accounts.service;

import br.com.ateliedigital.accounts.integration.abacatepay.AbacatePaySubAccountGateway;
import br.com.ateliedigital.accounts.integration.abacatepay.SubAccountGateway;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.accounts.repository.SubAccountRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import java.time.Clock;

@Configuration
@ConditionalOnProperty(prefix = "atelie.accounts.subaccounts", name = "enabled", havingValue = "true")
public class SubAccountConfiguration {
    @Bean SubAccountGateway subAccountGateway(@Value("${atelie.accounts.abacatepay.base-url}") String baseUrl,
                                              @Value("${atelie.accounts.abacatepay.token}") String token,
                                              @Value("${atelie.accounts.abacatepay.development:false}") boolean development) {
        if (baseUrl.isBlank() || token.isBlank()) throw new IllegalStateException("AbacatePay subaccount credentials required");
        return new AbacatePaySubAccountGateway(RestClient.builder().baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + token).build(), development);
    }
    @Bean SubAccountService subAccountService(StoreOwnership ownership, AccountRepository owners,
                                              SubAccountRepository accounts, SubAccountGateway gateway,
                                              PlatformTransactionManager manager) {
        return new SubAccountServiceImpl(ownership, owners, accounts, gateway,
                new TransactionTemplate(manager), Clock.systemUTC());
    }
}
