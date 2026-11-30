package br.com.ateliedigital.support;

import br.com.ateliedigital.product.ProductManagement;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Base dos testes de integracao do carrinho: Postgres (contas) e Redis (carrinhos) reais. A API do modulo product
 * ({@link ProductManagement}) e mockada para controlar preco, estoque e disponibilidade das variacoes.
 */
public abstract class RedisIntegrationTest extends PostgresIntegrationTest {

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", RedisContainerSupport::host);
        registry.add("spring.data.redis.port", RedisContainerSupport::port);
        registry.add("spring.data.redis.password", () -> "");
    }

    @MockitoBean protected ProductManagement productManagement;
}
