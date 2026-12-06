package br.com.ateliedigital.review.integration.ia;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Configuracao da atelie-ia-api (prefixo {@code atelie.ia}).
 *
 * @param baseUrl        URL base da API de IA, incluindo o prefixo (ex.: {@code http://localhost:8002/api/v1})
 * @param connectTimeout tempo maximo para abrir a conexao
 * @param readTimeout    tempo maximo de espera pela resposta; maior que o padrao da aplicacao porque a IA chama
 *                       o catalogo e um LLM (OpenRouter) antes de responder
 * @param summaryTtl     tempo de validade do resumo salvo em banco antes de ser regerado
 */
@ConfigurationProperties(prefix = "atelie.ia")
public record IaApiProperties(@DefaultValue("http://localhost:8002/api/v1") String baseUrl,
                              @DefaultValue("2s") Duration connectTimeout,
                              @DefaultValue("60s") Duration readTimeout,
                              @DefaultValue("24h") Duration summaryTtl) { }
