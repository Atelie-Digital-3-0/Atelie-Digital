# Integração do `atelie-core` com o `atelie-observability`

Implementação do contrato em [observability-agent-spec.md](./observability-agent-spec.md). Este guia mostra como
ligar o ambiente e o que cada sinal emite.

## Como rodar

| Cenário | Comando |
|---|---|
| Só a infra, sem observabilidade (igual a antes) | `docker compose up -d` |
| Infra com métricas (Postgres, Redis, RabbitMQ, Keycloak e MinIO raspados) | `docker compose -f compose.yaml -f compose.observability.yaml up -d` |
| Infra + `atelie-core` em container (traces, logs, métricas e profiling) | `docker compose -f compose.yaml -f compose.observability.yaml --profile app up -d --build` |
| Produção (infra) | `docker compose -f compose.prod.yaml -f compose.prod.observability.yaml --env-file .env up -d` |

Pré-requisito: a stack do repositório `Atelie-Digital-observability` precisa estar no ar, porque ela cria a rede
externa `atelie-observability-net`.

**Pela IDE:** exporte `OTEL_EXPORTER_OTLP_ENDPOINT=http://127.0.0.1:4317`, `OTEL_EXPORTER_OTLP_PROTOCOL=grpc` e
`OTEL_METRICS_EXPORTER=none` no shell ou na run configuration. O `.env` é lido como propriedades do Spring, não como
variáveis de ambiente, então não serve para isso. Traces e logs chegam ao collector. As métricas não: o Prometheus
só encontra o serviço pelo DNS `atelie-core` dentro da rede Docker.

Sem `OTEL_EXPORTER_OTLP_ENDPOINT`, nada é exportado. Os testes também desligam a exportação explicitamente em
`src/test/resources/application.properties`.

## Sinais

| Sinal | Como sai | Onde |
|---|---|---|
| Traces | OTLP gRPC (`OTEL_EXPORTER_OTLP_*`), amostragem de 100% na app; o collector faz o tail sampling | Tempo |
| Logs | Appender OTLP (`logback-spring.xml`) com `TraceId`/`SpanId` nativos, além de JSON no stdout do container (`AtelieJsonLogFormatter`, com `trace_id`, `span_id`, `actor_id`) | Loki |
| Métricas | Scrape de `:8081/actuator/prometheus` (OTLP de métricas desligado) | Prometheus |
| Profiling | Agente Java do Pyroscope na imagem, ligado com `PYROSCOPE_ENABLED=true` | Pyroscope |
| Health | `:8081/actuator/health/{liveness,readiness,dependencies}` | Blackbox / Prometheus |

A porta `8081` (Actuator) nunca é publicada no host nem no proxy.

## Correlação

- Toda resposta HTTP traz o header `X-Trace-Id`, inclusive em erros. O CORS aceita `traceparent`, `tracestate` e
  `baggage` e expõe `X-Trace-Id`.
- `actor_id` = `sub` do JWT (UUID do Keycloak), `anonymous` em requisição sem token e `system` em tarefas de fundo.
  Ele vai para o MDC e para os atributos do span; nunca vai para labels de métricas.
- Outbox: o contexto W3C é gravado em `integration.outbox_event.trace_context` (migration `V20`) e restaurado como
  span `CONSUMER` no `OutboxEventProcessor`. A publicação no RabbitMQ (`AuditLogPublishHandler`) leva
  `traceparent`/`tracestate` nos headers AMQP pela observação do `RabbitTemplate`; o payload `AuditLogPayload` não
  muda.
- RabbitMQ: o template e o listener têm observação ligada, incluindo o template manual de
  `PaymentExpirationRabbitConfiguration`.
- HTTP de saída: todos os `RestClient` (AbacatePay, Melhor Envio, Keycloak, ViaCEP) usam o `RestClient.Builder` do
  Spring Boot, que traz spans, propagação e os timeouts de `spring.http.clients`.

## Métricas `atelie.*` já emitidas

| Métrica | Labels |
|---|---|
| `atelie.outbox.backlog` (gauge) | `event_type`, `status` |
| `atelie.outbox.oldest_pending.age` (gauge, segundos) | `event_type` |
| `atelie.outbox.processed` (counter) | `event_type`, `outcome` (`success`, `retry`, `dead`) |
| `atelie.job.execution` (timer, Quartz) | `job`, `outcome` (`success`, `error`) |
| `atelie.external.call` (timer) | `provider`, `operation` (método HTTP), `outcome` |
| `cache.*` (Caffeine `account-completion`) | `cache` |

Todas as séries recebem as labels `service_name`, `service_namespace`, `service_version`, `service_instance_id` e
`deployment_environment_name`.

**Ainda não implementadas** (plano §4.2): `atelie.checkout.*`, `atelie.payment.*`, `atelie.webhook.received`,
`atelie.withdrawal.requested`, `atelie.subaccount.provisioning`, `atelie.job.items.recovered`,
`atelie.cart.watch.retries`, `atelie.stock.reservation` e `atelie.audit.cleanup.purged`. Elas exigem
instrumentação dentro dos serviços de domínio; os painéis que dependem delas ficam vazios até lá.
