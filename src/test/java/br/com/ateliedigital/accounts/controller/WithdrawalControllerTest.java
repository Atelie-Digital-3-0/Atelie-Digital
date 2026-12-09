package br.com.ateliedigital.accounts.controller;

import br.com.ateliedigital.accounts.model.Withdrawal;
import br.com.ateliedigital.accounts.service.WithdrawalService;
import br.com.ateliedigital.exceptions.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Testes unitarios da API de saques ({@code /api/accounts/stores/{storeId}/withdrawals}): MockMvc standalone,
 * servico mockado e {@link GlobalExceptionHandler} real. O papel ARTISAN (403 para CLIENT) esta coberto em
 * {@code WithdrawalEndpointSecurityTest}.
 * <p>
 * Tecnicas: <b>valores-limite</b> da autenticacao recente exigida para sacar ({@code auth_time} ha menos de 2 min,
 * tolerancia de 30 s para relogio adiantado) e do valor minimo (99 x 100 centavos), e <b>tabela de decisao</b> do
 * status HTTP pelo estado do saque (REQUESTED/PROCESSING/UNKNOWN -> 202; COMPLETED/FAILED -> 200).
 * O controller usa {@code Instant.now()}; os limites sao testados com folga de alguns segundos para nao depender
 * do tempo de execucao.
 */
class WithdrawalControllerTest {
    private static final UUID STORE = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000c002");
    private static final UUID WITHDRAWAL = UUID.fromString("00000000-0000-0000-0000-0000000000a7");
    private static final Instant CREATED = Instant.parse("2026-11-20T12:00:00Z");
    private static final String PATH = "/api/accounts/stores/{storeId}/withdrawals";

    private WithdrawalService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(WithdrawalService.class);
        mvc = MockMvcBuilders.standaloneSetup(new WithdrawalController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder()
                        .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build()))
                .build();
    }

    private static JwtAuthenticationToken artisan(Instant authTime) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("sub", OWNER.toString());
        if (authTime != null) claims.put("auth_time", authTime.getEpochSecond());
        Jwt jwt = new Jwt("token", Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600),
                Map.of("alg", "none"), claims);
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_ARTISAN")));
    }

    private MockHttpServletRequestBuilder withdraw(JwtAuthenticationToken token, String body) {
        return post(PATH, STORE).principal(token).header("Idempotency-Key", "saque-1")
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static WithdrawalService.View view(Withdrawal.Status status) {
        return new WithdrawalService.View(WITHDRAWAL, 7000, 80L, 6920L, status, CREATED);
    }

    @ParameterizedTest(name = "saque {0} -> HTTP {1}")
    @CsvSource({"REQUESTED,202", "PROCESSING,202", "UNKNOWN,202", "COMPLETED,200", "FAILED,200"})
    void statusByWithdrawalState(Withdrawal.Status state, int httpStatus) throws Exception {
        when(service.request(STORE, OWNER, "saque-1", 7000)).thenReturn(view(state));

        mvc.perform(withdraw(artisan(Instant.now().minusSeconds(10)), "{\"amount\":7000}"))
                .andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.status").value(state.name()))
                .andExpect(jsonPath("$.net_amount").value(6920));
    }

    @ParameterizedTest(name = "autenticado ha {0} s -> aceito")
    @ValueSource(longs = {0, 60, 110, -25})
    void recentAuthenticationAccepted(long secondsAgo) throws Exception {
        when(service.request(STORE, OWNER, "saque-1", 100)).thenReturn(view(Withdrawal.Status.REQUESTED));

        mvc.perform(withdraw(artisan(Instant.now().minusSeconds(secondsAgo)), "{\"amount\":100}"))
                .andExpect(status().isAccepted());
    }

    @ParameterizedTest(name = "autenticado ha {0} s -> 403")
    @ValueSource(longs = {125, 3600, -45})
    void staleOrFutureAuthenticationDenied(long secondsAgo) throws Exception {
        mvc.perform(withdraw(artisan(Instant.now().minusSeconds(secondsAgo)), "{\"amount\":7000}"))
                .andExpect(status().isForbidden());
        verify(service, never()).request(any(), any(), anyString(), anyLong());
    }

    @Test
    @DisplayName("token sem auth_time -> 403")
    void missingAuthTime() throws Exception {
        mvc.perform(withdraw(artisan(null), "{\"amount\":7000}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Access denied"));
        verify(service, never()).request(any(), any(), anyString(), anyLong());
    }

    @Test
    @DisplayName("valor abaixo do minimo (99 centavos) -> 400")
    void amountBelowMinimum() throws Exception {
        mvc.perform(withdraw(artisan(Instant.now()), "{\"amount\":99}"))
                .andExpect(status().isBadRequest());
        verify(service, never()).request(any(), any(), anyString(), anyLong());
    }

    @Test
    @DisplayName("historico paginado da propria loja")
    void list() throws Exception {
        when(service.list(eq(STORE), eq(OWNER), any()))
                .thenReturn(new PageImpl<>(List.of(view(Withdrawal.Status.COMPLETED)), PageRequest.of(0, 20), 1));

        mvc.perform(get(PATH, STORE).principal(artisan(Instant.now())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].fee").value(80));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(service).list(eq(STORE), eq(OWNER), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
    }

    @Test
    @DisplayName("saldo da propria loja")
    void balance() throws Exception {
        when(service.balance(STORE, OWNER)).thenReturn(new WithdrawalService.Balance(7000, 150, 500, true));

        mvc.perform(get(PATH + "/balance", STORE).principal(artisan(Instant.now())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(7000))
                .andExpect(jsonPath("$.blocked").value(150))
                .andExpect(jsonPath("$.reserved").value(500))
                .andExpect(jsonPath("$.development").value(true));
    }
}
