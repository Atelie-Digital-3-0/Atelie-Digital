/**
 * Integracao do atelie-core com o servico central {@code atelie-observability}: correlacao HTTP
 * ({@code X-Trace-Id}, {@code actor_id}), logs JSON/OTLP e metricas tecnicas comuns ({@code atelie.job.*},
 * {@code atelie.external.call}). Contrato: {@code docs/observability-agent-spec.md}.
 */
package br.com.ateliedigital.observability;
