package br.com.ateliedigital.support;

import br.com.ateliedigital.accounts.integration.keycloak.KeycloakAdminClient;
import br.com.ateliedigital.accounts.integration.viacep.ViaCepClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Base dos testes de integracao: sobe a aplicacao contra um Postgres real (Testcontainers) com as migrations do Flyway.
 * <p>
 * O container e compartilhado por todas as classes de teste (singleton) e, como a configuracao do contexto e a mesma,
 * o contexto do Spring tambem e reaproveitado entre elas. Keycloak e ViaCEP sao mockados.
 * Um Redis real (Testcontainers) tambem e registrado, pois o contexto assina um canal Redis na subida.
 * O envio de auditoria ao RabbitMQ fica desligado, salvo nos testes que sobem um broker. A limpeza periodica tambem
 * fica desligada, para nao apagar eventos durante as verificacoes; os testes dela chamam o servico diretamente.
 */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class PostgresIntegrationTest {
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:16"));

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("atelie.audit.cleanup.enabled", () -> "false");
        // O listener de status de pagamento (OrdersCheckoutConfiguration) assina um canal Redis na subida do contexto:
        // sem um Redis real o contexto nao sobe. Usa o mesmo container singleton dos testes do carrinho.
        registry.add("spring.data.redis.host", RedisContainerSupport::host);
        registry.add("spring.data.redis.port", RedisContainerSupport::port);
        registry.add("spring.data.redis.password", () -> "");
    }

    @MockitoBean protected KeycloakAdminClient keycloak;
    @MockitoBean protected ViaCepClient viaCepClient;

    @Autowired protected MockMvc mockMvc;

    /** Conclui o cadastro do usuario ({@code PUT /api/accounts/me/complete}), criando a conta local a partir do token. */
    protected ResultActions completeRegistration(TestUser user, String addressJson) throws Exception {
        return mockMvc.perform(put("/api/accounts/me/complete")
                .with(user.client())
                .contentType(MediaType.APPLICATION_JSON)
                .content(Payloads.completeAccount(user, addressJson)));
    }
}
