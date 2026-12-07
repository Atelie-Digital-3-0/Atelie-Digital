package br.com.ateliedigital.accounts;

import br.com.ateliedigital.accounts.controller.WithdrawalController;
import br.com.ateliedigital.accounts.controller.WithdrawalWebhookController;
import br.com.ateliedigital.accounts.model.Withdrawal;
import br.com.ateliedigital.accounts.service.WithdrawalService;
import br.com.ateliedigital.accounts.service.WithdrawalWebhookIngestion;
import br.com.ateliedigital.security.SecurityConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.time.Instant;
import java.util.UUID;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {WithdrawalController.class, WithdrawalWebhookController.class})
@Import(SecurityConfiguration.class)
@TestPropertySource(properties = "atelie.accounts.subaccounts.enabled=true")
class WithdrawalEndpointSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean WithdrawalService withdrawals;
    @MockitoBean WithdrawalWebhookIngestion ingestion;
    @MockitoBean br.com.ateliedigital.accounts.security.AccountCompletionInterceptor accountCompletion;

    @org.junit.jupiter.api.BeforeEach void allowCompletedAccounts() throws Exception {
        when(accountCompletion.preHandle(any(), any(), any())).thenReturn(true);
    }

    @Test void clientCannotRequestWithdrawalsAndArtisanUsesJwtIdentity() throws Exception {
        var store = UUID.randomUUID(); var owner = UUID.randomUUID();
        var path = "/api/accounts/stores/" + store + "/withdrawals";
        mvc.perform(post(path).with(jwt().jwt(j -> j.subject(owner.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_CLIENT")))
                .header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":7000}"))
                .andExpect(status().isForbidden());
        var view = new WithdrawalService.View(UUID.randomUUID(), 7000, 80L, 6920L,
                Withdrawal.Status.COMPLETED, Instant.now());
        when(withdrawals.request(store, owner, "key", 7000)).thenReturn(view);
        mvc.perform(post(path).with(jwt().jwt(j -> j.subject(owner.toString()).claim("auth_time", Instant.now().getEpochSecond()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ARTISAN")))
                .header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":7000}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amount").value(7000));
        verify(withdrawals).request(store, owner, "key", 7000);
    }

    @Test void staleAuthenticationCannotRequestWithdrawal() throws Exception {
        var store = UUID.randomUUID(); var owner = UUID.randomUUID();
        mvc.perform(post("/api/accounts/stores/" + store + "/withdrawals")
                .with(jwt().jwt(j -> j.subject(owner.toString()).claim("auth_time", Instant.now().minusSeconds(300).getEpochSecond()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ARTISAN")))
                .header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":7000}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(withdrawals);
    }

    @Test void webhookRequiresValidAuthenticationInIngestion() throws Exception {
        doThrow(new SecurityException("invalid")).when(ingestion).receive(any(), any(), any());
        mvc.perform(post("/api/accounts/webhooks/abacatepay/withdrawals")
                .header("X-Webhook-Secret", "bad").header("X-Webhook-Signature", "bad")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }
}
