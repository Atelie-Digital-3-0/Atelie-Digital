# Plano de teste do Ateliê Digital (atelie-core)

> Relatório consolidado da 2ª entrega, com os números oficiais: [`RELATORIO_TESTES_ENTREGA_2.md`](RELATORIO_TESTES_ENTREGA_2.md). Lista completa de casos: [`casos-de-teste.csv`](casos-de-teste.csv).

Este documento consolida o **Plano de Teste** do back-end `atelie-core` (Spring Boot 4, Spring Modulith). Ele reúne ferramentas, níveis e tipos de teste, técnicas e critérios de cada nível, seleção dos dados, o critério de cobertura mínima e onde ele é aplicado, como rodar os testes e os resultados da última execução.

Os detalhes de cada frente estão em documentos próprios:

| Documento | Conteúdo |
|---|---|
| [`testes-unitarios-carrinho.md`](testes-unitarios-carrinho.md) | Testes unitários e de mutação do módulo `cart` (modelo de documento seguido aqui). |
| [`testes-mutacao-produto.md`](testes-mutacao-produto.md) | Teste de mutação (PIT) ampliado para `cart` + `product`: escores, mutantes sobreviventes e `mutationThreshold`. |
| [`teste-de-regressao.md`](teste-de-regressao.md) | Alteração de regra do carrinho e regressão: quantos casos falharam e a porcentagem, classificação e correções. |
| [`../../teste-de-carga/relatorios/`](../../teste-de-carga/relatorios/) | Relatórios do teste de carga (k6): resumo, incidentes e comparativo 1 x N instâncias. A pasta `teste-de-carga` fica ao lado do repositório, fora dele. |

**Fora de escopo:** `review-service` (Python), `front` e testes de sistema/E2E (Selenium, Cypress, Playwright) não fazem parte desta entrega.

## 1. Ferramentas

| Ferramenta | Uso |
|---|---|
| JUnit 6 (Jupiter) | Execução dos testes; `@Nested` agrupa por rota/operação e `@ParameterizedTest` (`@CsvSource`, `@ValueSource`, `@EnumSource`, `@MethodSource`) monta as tabelas de valores-limite e de decisão. |
| Mockito | Dublês de serviços, repositórios, `RestClient`, `RabbitTemplate`, `StringRedisTemplate`, `JdbcClient` e `MinioClient`. |
| AssertJ | Asserções. |
| Spring MockMvc (standalone) | Camada HTTP sem contexto Spring, com o `GlobalExceptionHandler` real e o mesmo `SNAKE_CASE` do `application.yml`. |
| `@WebMvcTest` + `spring-security-test` | Camada HTTP com a cadeia de segurança real (`SecurityConfiguration`), `jwt()` para papéis e `JwtDecoder` mockado para Bearer tokens reais. Sem banco e sem Docker. |
| `MockRestServiceServer` | Respostas HTTP simuladas de serviços externos (Keycloak, ViaCEP, AbacatePay, Melhor Envio, catálogo, IA). |
| Testcontainers | PostgreSQL, Redis, MinIO e RabbitMQ reais nos testes de integração. |
| JaCoCo 0.8.14 | Cobertura de instruções e ramos; `jacoco:check` no `verify` aplica a cobertura mínima. |
| PIT (pitest) | Teste de mutação de `cart` e `product` (ver `testes-mutacao-produto.md`). |
| k6 + Prometheus/Grafana | Teste de carga (pasta `teste-de-carga`, fora do repositório). |
| GitHub Actions | `.github/workflows/ci.yml`: roda `verify` (testes + `jacoco:check`), PIT e publica os relatórios em todo PR para `develop`/`main`. |

## 2. Níveis e tipos de teste

| Nível / tipo | Escopo e classes representativas | Dependências |
|---|---|---|
| **Unitário** | Serviços, mapeadores, entidades, validação de DTOs, clientes HTTP, jobs, handlers de eventos. Ex.: `CartServiceTest`, `ProductServiceTest`, `OrderReadServiceImplTest`, `PaymentStatusEventsTest`, `KeycloakAdminClientTest`, `ViaCepClientTest`, `AbacatePaySubAccountGatewayRulesTest`, `RabbitPaymentExpirationPublisherUnitTest`, `AuditCleanupTest`, `MinioHealthIndicatorTest`, `StoreCreatedHandlerTest`, `SecurityConfigurationTest`. | Nenhuma: sem Docker, rede ou contexto Spring. |
| **API (camada HTTP)** | Rotas, status HTTP, corpo JSON em `snake_case`, validação (400), mapeamento de exceções e autorização (401/403). Standalone: `CartControllerTest`, `OrderReadControllerTest`, `FavoriteControllerTest`, `ReviewControllerTest`, `WithdrawalControllerTest`, `ProductControllerTest`. Com a cadeia de segurança real (`@WebMvcTest`): `OrdersApiSecurityTest`, `SecurityFilterChainTest`, `WithdrawalEndpointSecurityTest`. | Nenhuma além do Spring MVC de teste. |
| **Integração** | Contexto Spring completo ou fatias JPA com banco e brokers reais: `*IntegrationTest`, `*JpaTest`, `RabbitPaymentExpirationPublisherTest`, `AtelieDigitalApplicationTests`. | Docker (Testcontainers). |
| **Mutação** | PIT sobre `cart` e `product`, só com os testes unitários. | Nenhuma. |
| **Regressão** | Suíte completa reexecutada após uma alteração de regra de negócio. | Docker. |
| **Carga** | k6 contra o ambiente completo (1 e 3 réplicas). | Ambiente implantado. |

## 3. Técnicas e critérios por nível

| Técnica | Onde é usada | Critério de suficiência |
|---|---|---|
| **Partição em classes de equivalência** | Todos os níveis: corpo válido x malformado x campo ausente; recurso próprio x de outro usuário x inexistente; resposta externa de sucesso x 4xx x 5xx x timeout x JSON malformado; status terminal x não terminal. | Pelo menos um caso por classe válida e um por classe inválida de cada entrada. |
| **Análise de valores-limite** | Nota da avaliação (0, 1, 5, 6), comentário (500 x 501 caracteres), tamanho de página (0, 1, 100, 101), CPF/CNPJ (10, 11, 13, 14, 15 dígitos), TTL da expiração (passado, 0, 1, 2 ms), tentativas (0..4) e atraso (1 ms a 5 min), `auth_time` do saque (2 min e 30 s de tolerância), valor mínimo do saque (99 x 100), chave da NF-e (43, 44 e 45 caracteres). | O limite, o valor imediatamente abaixo e o imediatamente acima. |
| **Tabela de decisão** | Autenticação x papel x rota (401/403/2xx); status do pagamento x criado -> 201/202/200; estado do saque -> 202/200; taxa do pedido (sem pagamento, taxa real ausente/presente); confirmação do broker (ack, nack, devolvida, falha, interrupção); `realm_access`/`resource_access` do JWT. | Uma coluna (caso) por combinação de condições que muda a saída. |
| **Caixa-branca por cobertura** | Todo o código de produção, medido pelo JaCoCo. | Cobertura mínima da seção 5, aplicada pelo build. |
| **Mutação** | `cart` e `product` (PIT, operadores `STRONGER`). | Escore acima do `mutationThreshold` do `pom.xml` (ver `testes-mutacao-produto.md`). |

As asserções verificam efeitos (corpo da resposta, argumentos capturados com `ArgumentCaptor`, interações com `verify`/`verifyNoInteractions`), não apenas a ausência de exceção.

## 4. Seleção dos dados de teste

- **Determinísticos:** UUIDs fixos (`00000000-0000-0000-0000-0000000000d1` etc.), instantes fixos (`2026-11-20T12:00:00Z`) e `Clock.fixed` onde o código recebe um `Clock` (ex.: `RabbitPaymentExpirationPublisher`, carrinho).
- **Onde o código usa `Instant.now()` diretamente** (`AuditCleanupService`, `WithdrawalController`) não foi alterado código de produção: o teste mede o intervalo [antes, depois] da chamada ou usa folga de alguns segundos nos limites.
- **Derivados das regras:** os limites vêm das anotações de validação e das constantes do código (`@Min(1)`, `@Max(5)`, `@Size(max = 500)`, `@Pattern("[0-9]{44}")`, `@Min(100)`, `pageSize` 1..100, `attempt` 1..3, atraso até 5 min).
- **Realistas:** CEPs, CPF/CNPJ com e sem máscara, nomes e valores em centavos plausíveis, JSON no formato da API externa documentada.
- **Integração:** dados criados por teste com identificadores aleatórios (`TestUser.random()`) para isolar os casos no mesmo banco.

## 5. Critério de cobertura mínima e onde é aplicado

O `jacoco-maven-plugin` tem uma execução `check` na fase `verify`. Assim, `./mvnw verify` (local e no CI) **falha** se a cobertura ficar abaixo do mínimo:

| Regra | Contador | Mínimo |
|---|---|---|
| `BUNDLE` (projeto inteiro) | Instruções | **0,85** |
| `BUNDLE` (projeto inteiro) | Ramos | **0,65** |
| `PACKAGE` (cada pacote) | Instruções | **0,50** |

Os limites ficam nas propriedades `jacoco.minimum.bundle.instruction`, `jacoco.minimum.bundle.branch` e `jacoco.minimum.package.instruction` do `pom.xml`. Pacotes sem instruções (só interfaces de repositório) não entram na regra de pacote.

**Exclusões** (valem para o relatório e para o check):

| Classe excluída | Justificativa |
|---|---|
| `br.com.ateliedigital.AtelieDigitalApplication` | Classe `main`: só chama `SpringApplication.run`. O método `main` nunca roda nos testes (o contexto é criado pelo Spring Test), então ela ficava com 37,5% e derrubava a regra de pacote sem ter lógica a testar. |

Não foi excluído mais nada. DTOs/records e `@Configuration` já são exercitados pelos testes e não impedem os limites; mapeadores do MapStruct (`*MapperImpl`) e pacotes de configuração com lógica (`security`, `storage.config`, `audit.cleanup`) foram **testados** em vez de excluídos.

O teste de mutação tem o seu próprio limite, o `mutationThreshold` do PIT (ver `testes-mutacao-produto.md`).

**Prova de que o check falha abaixo do limite** (execuções reais de 08/12/2026, limite elevado por `-D`, sem alterar o `pom.xml`):

1. Suíte completa com o limite de ramos elevado para 0,70 (`./mvnw -B clean verify -Djacoco.minimum.bundle.branch=0.70`): os 1039 testes da época passaram e o build falhou no `jacoco:check`:

   ```text
   [INFO] Tests run: 1039, Failures: 0, Errors: 0, Skipped: 0
   [INFO] --- jacoco:0.8.14:check (check) @ atelie-digital ---
   [WARNING] Rule violated for bundle atelie-digital: branches covered ratio is 0.66, but expected minimum is 0.70
   [ERROR] BUILD FAILURE
   [ERROR] Failed to execute goal org.jacoco:jacoco-maven-plugin:0.8.14:check (check) on project atelie-digital: Coverage checks have not been met. See log for details.
   ```

2. Só o check, sobre o mesmo `jacoco.exec`, com os dois limites do `BUNDLE` elevados (`./mvnw -B jacoco:check@check -Djacoco.minimum.bundle.branch=0.70 -Djacoco.minimum.bundle.instruction=0.95`):

   ```text
   [WARNING] Rule violated for bundle atelie-digital: instructions covered ratio is 0.90, but expected minimum is 0.95
   [WARNING] Rule violated for bundle atelie-digital: branches covered ratio is 0.66, but expected minimum is 0.70
   [ERROR] BUILD FAILURE
   ```

3. Regra de pacote elevada para 0,75 (`./mvnw -B jacoco:check@check -Djacoco.minimum.package.instruction=0.75`), que aponta o pacote mais fraco:

   ```text
   [WARNING] Rule violated for package br.com.ateliedigital.product.service: instructions covered ratio is 0.66, but expected minimum is 0.75
   [ERROR] BUILD FAILURE
   ```

Com os limites do `pom.xml` o mesmo comando termina com `[INFO] All coverage checks have been met.` e `BUILD SUCCESS`.

## 6. Lacunas de API cobertas nesta entrega

Antes desta entrega, nenhum teste fazia requisições HTTP para `/api/orders/**`: `CheckoutApiControllerTest` e `AbacatePayWebhookControllerTest` chamavam os métodos do controller diretamente, e favoritos e avaliações eram exercitados só pelo `FavoriteAndReviewIntegrationTest` (Docker). Os testes abaixo usam requisições HTTP reais no MockMvc.

| Classe de teste (casos) | Tipo | Endpoints cobertos | Cenários |
|---|---|---|---|
| `orders.controllers.OrderReadControllerTest` (27 casos) | API standalone | `GET /api/orders`, `/customer`, `/{id}`, `/customer/{id}`, `/{id}/shipment`, `/customer/{id}/shipment`, `/customer/{id}/addresses`, `/customer/purchases`, `/customer/purchases/{id}`, `/artisans`, `/artisans/{id}`, `/artisans/{id}/delivery-address`, `/artisans/{id}/addresses`, `/artisans/{id}/items`, `/artisans/{id}/shipment`; `POST /artisans/{id}/drop-off` | sucesso, página vazia, paginação padrão (20) e informada, filtro de status, status inválido (400), id não UUID (400), pedido de outro cliente/loja (404), conta inexistente (404), `sub` não UUID (401), drop-off em conflito (409), JSON em `snake_case`. |
| `orders.controllers.OrdersApiSecurityTest` (48 casos) | `@WebMvcTest` + segurança real | As rotas acima, `POST/GET /api/orders/checkouts`, `/{id}`, `/{id}/payment`, `/quotes`, `/{id}/cancel`, `POST /api/orders/webhooks/abacatepay`, `GET/POST /api/orders/artisans/{id}/label`, `/label/print`, `/label/reconcile`, `POST /artisans/{id}/sandbox-label` | sem token 401; papel errado 403 (CLIENT nas rotas de vendedor e ARTISAN nas de cliente); token sem papéis 403; checkout 201/202/200 conforme o pagamento; corpo malformado 400; sem `Idempotency-Key` 400; cancelamento 202/200/409; webhook público com segredo no cabeçalho ou na query, 401 e 400; etiqueta com chave da NF-e e inscrição estadual inválidas 400. |
| `product.unit.controller.FavoriteControllerTest` (15 casos) | API standalone (unitário, usado pelo PIT) | `POST/DELETE /api/favorites/{productId}`, `GET /api/favorites` e `/api/favorites/` | 201, 204, 200, lista vazia, duplicidade 409, produto inexistente 404, id inválido 400, conta inexistente 404, `sub` inválido 401, erro inesperado 500 com mensagem genérica. |
| `product.unit.controller.ReviewControllerTest` (26 casos) | API standalone (unitário, usado pelo PIT) | `POST/GET/PATCH/DELETE /api/reviews/{productId}` | nota 1/3/5 (201) e 0/-1/6/ausente (400), comentário 500 x 501 caracteres, corpo malformado, sem compra (403), duplicidade (409), produto/avaliação inexistente (404), PATCH parcial (só comentário / só nota), nota nula (400), DELETE 204. |
| `accounts.controller.WithdrawalControllerTest` (16 casos) | API standalone | `POST/GET /api/accounts/stores/{storeId}/withdrawals`, `GET .../balance` | autenticação recente (limites de 2 min e 30 s), sem `auth_time` 403, valor 99 (400), 202 x 200 por estado do saque, histórico paginado, saldo. |
| `security.SecurityFilterChainTest` (19 casos) | `@WebMvcTest` + segurança real | `GET /api/reviews/{id}`, `GET /api/products/{id}/reviews/summary` (`ReviewSummaryController`), `/api/favorites/**`, `/api/admin/**`, `/api/audit/**`, preflight `OPTIONS` | rotas públicas x autenticadas, 401 com `WWW-Authenticate`, Bearer inválido, papéis do Keycloak convertidos pelo conversor da aplicação (realm e client), CORS permitido/negado e cabeçalhos expostos, resumo por IA 200/404/502. |
| `orders.services.PaymentStatusEventsTest` (16 casos) | API standalone assíncrona (SSE) | `GET /api/orders/checkouts/{id}/events` | status terminal fecha o stream, PENDING espera a notificação, mensagem vinda do Redis, checkout de outro cliente 404, mensagens inválidas ignoradas, falha do Redis não propaga. |

Testes unitários dos pacotes com cobertura baixa ou zero (seção C.2):

| Classe de teste (casos) | Pacote alvo | O que verifica |
|---|---|---|
| `security.SecurityConfigurationTest` (10 casos) | `security` | Conversão de `realm_access`/`resource_access` em `ROLE_*` (claims ausentes, tipos errados, papéis não texto) e CORS (origens em branco, só `/api/**`, métodos e cabeçalhos). |
| `accounts.integration.keycloak.KeycloakAdminClientTest` (25 casos) | `accounts.integration.keycloak` | Token `client_credentials`, criação (Location, 409, 400, 500, id inválido), e-mail, remoção, e-mail de cadastro, grant/revoke do papel ARTISAN, timeout e JSON malformado (`MockRestServiceServer`). |
| `accounts.integration.viacep.ViaCepClientTest` (15 casos) | `accounts.integration.viacep` | Encontrado, `erro=true`, corpo vazio, 4xx, 5xx, timeout, JSON malformado e CEP inválido sem chamada externa. |
| `accounts.integration.abacatepay.AbacatePaySubAccountGatewayRulesTest` (52 casos) | `accounts.integration.abacatepay` | CPF/CNPJ, 4xx definitivo x 408/409/429/5xx incerto, timeout, envelope e saldo inválidos, identidade divergente, paginação por `externalId`. |
| `audit.cleanup.AuditCleanupTest` (4 casos) | `audit.cleanup` | Filtro do DELETE (tipo, `PROCESSED`, `processed_at`) e limite por retenção (0 s, 1 h, 7 d); job delega à limpeza. |
| `storage.config.MinioHealthIndicatorTest` (5 casos) | `storage.config` | UP, bucket ausente, erro sem vazar a mensagem, criação do `MinioClient`. |
| `store.unit.event.StoreCreatedHandlerTest` (5 casos) | `store.event` | Payload em `snake_case` (ida e volta pela outbox) concede ARTISAN; payload incompleto é rejeitado. |
| `store.unit.service.StoreOwnershipAndOriginTest` (7 casos) | `store.service` | Posse da loja (403/404) e origem do frete (CEP, snapshot JSON, loja removida). |
| `orders.messaging.RabbitPaymentExpirationPublisherUnitTest` (23 casos) | `orders.messaging` | TTL com `Clock` fixo, limites de tentativa e atraso, nack, mensagem devolvida, falha e interrupção da confirmação. |
| `orders.PaymentReconciliationJobTest` (+1 caso) | `orders.jobs` | Job do Quartz sem o sweep falha em vez de ignorar. |
| `orders.services.OrderReadServiceImplTest` (19 casos) | `orders.services` | Rateio da taxa da AbacatePay, pagamento mais recente, limites da página, snapshots de endereço. |
| `observability.AtelieJsonLogFormatterTest` (3 casos) | `observability` | Log JSON com instante e MDC fixos, valores padrão e campos opcionais. |
| `product.unit.port.PurchaseValidationToggleTest` (2 casos) | `product.review.port` | Adaptador sem validação de compra e a condição que o ativa. |

`storage.config` e `store.event` tinham lógica (indicador de saúde com três saídas; validação do payload), por isso foram testados em vez de excluídos.

## 7. Defeitos e observações encontrados pelos novos testes

| ID | Severidade | Descrição | Causa | Reprodução | Correção | Status |
|---|---|---|---|---|---|---|
| C-01 | Média | `POST /api/orders/checkouts` sem o cabeçalho `Idempotency-Key` e `POST /api/orders/webhooks/abacatepay` sem `X-Webhook-Signature` respondiam **500** em vez de 400. | `MissingRequestHeaderException` não estava na lista do handler de 400 do `GlobalExceptionHandler` e caía no handler genérico de `Exception`. | `OrdersApiSecurityTest.Checkout.missingIdempotencyKey` e `Webhook.missingSignature` (falhavam com `Status expected:<400> but was:<500>`). | Commit `fix(exceptions)`: `MissingRequestHeaderException` adicionada ao handler de 400. | Corrigido |
| C-02 | Baixa | `KeycloakAdminClient.createUser` lança `NullPointerException` se o Keycloak responder 201 sem o cabeçalho `Location`. | `response.getHeaders().getLocation()` não é verificado. | Não acontece com o Keycloak real (sempre envia `Location`). | Não alterado (fora do comportamento documentado do Keycloak); registrado como risco. | Aberto (risco) |
| C-03 | Baixa (testabilidade) | `AuditCleanupService` e `WithdrawalController` usam `Instant.now()` e não um `Clock` injetável. | Projeto. | — | Testes medem o intervalo da chamada; sugerido injetar `Clock` numa próxima alteração. | Aberto (melhoria) |
| C-04 | Baixa (teste) | A cadeia do Actuator (`actuatorSecurityFilterChain`, porta de gestão 8081) não é exercitada pelo `@WebMvcTest`, que não registra endpoints do Actuator. | Limitação do teste de fatia. | — | Fica coberta só pelas regras gerais; ramo da porta isolada continua sem teste. | Aberto |

## 8. Como rodar

O `.env` local tem credenciais vazias que derrubam o contexto Spring. Exporte as mesmas variáveis do CI antes do Maven (o Docker precisa estar ativo para os testes de integração):

```bash
export MINIO_ACCESS_KEY=ci-minio-access MINIO_SECRET_KEY=ci-minio-secret \
  ABACATEPAY_TOKEN=ci-abacatepay-token \
  ABACATEPAY_WEBHOOK_SECRET=ci-abacatepay-webhook-secret-0123456789 \
  ABACATEPAY_WEBHOOK_SIGNING_KEY=ci-abacatepay-webhook-signing-key \
  MELHORENVIO_BASE_URL=https://sandbox.melhorenvio.com.br/api/v2/me \
  MELHORENVIO_TOKEN=dev-token MELHORENVIO_USER_AGENT="Atelie CI (ci@example.test)"

./mvnw -B clean verify                                                   # testes + JaCoCo + jacoco:check
./mvnw -B test -Dtest='*ControllerTest,*SecurityTest'                    # só testes de API (sem Docker)
./mvnw -B jacoco:check@check                                             # reaplica o check sobre o último jacoco.exec
./mvnw -B jacoco:check@check -Djacoco.minimum.bundle.branch=0.70         # demonstra a falha abaixo do limite
./mvnw -B test-compile org.pitest:pitest-maven:mutationCoverage          # PIT (cart + product)
```

Use sempre `clean`: um arquivo obsoleto em `target/classes` já derrubou o Flyway. Relatórios: `target/surefire-reports/`, `target/site/jacoco/index.html` e `target/pit-reports/index.html`.

## 9. Resultados finais

Números da última execução desta frente (`./mvnw -B clean verify`, 08/12/2026 23:22 (BRT), 1 min 48 s, commit `e0c77de`, branch `test/cobertura-minima`). A coluna **Entrega consolidada** traz os números oficiais da execução final na branch `test/entrega-2-qualidade` (commit `8e16da0`, 09/12/2026 00:58 BRT; `clean verify` em 1 min 45 s e PIT em 1 min 40 s), que junta as frentes A, B e C. Consolidado em [`RELATORIO_TESTES_ENTREGA_2.md`](RELATORIO_TESTES_ENTREGA_2.md).

| Indicador | Linha de base (`test/infra-redis-testcontainers`, f061c1c) | Esta frente (`test/cobertura-minima`) | Entrega consolidada |
|---|---|---|---|
| Casos de teste executados | 717 | 1055 (+338) | **1182** (+465) |
| Falhas / erros / ignorados | 0 / 0 / 0 | 0 / 0 / 0 | **0 / 0 / 0** |
| Taxa de sucesso | 100% | 100% | **100%** |
| Cobertura de instruções (total) | 83,6% | 90,5% | **93,0%** |
| Cobertura de ramos (total) | 60,8% | 67,0% | **72,5%** |
| Pacotes abaixo de 50% de instruções | 5 (`(raiz)`, `accounts.integration.keycloak`, `accounts.integration.viacep`, `orders.controllers`, `product.review.port`) | 0 | **0** (menor: `orders.config`, 76,8%) |
| `jacoco:check` (0,85 / 0,65 / 0,50) | não existia | passa | **passa** ("All coverage checks have been met.") |
| Escore de mutação `cart` | 99,2% (120 mutantes, frente B) | não medido nesta frente | **99,2%** (131 mutantes: 130 mortos, 1 sobrevivente equivalente, 0 sem cobertura) |
| Escore de mutação `product` | 36,2% (frente B) | não medido nesta frente | **98,0%** (561 mutantes: 550 mortos, 9 sobreviventes, 2 sem cobertura) |
| Regressão (frente A) | — | — | **6 de 717 casos falharam (0,84%)**; após a atualização, 730 casos e 0 falhas |

A linha de base é a da branch `test/infra-redis-testcontainers`, que corrige a `develop` (nela, 141 testes de integração davam erro por falta de Redis). Os números citados em versões anteriores do plano (702 testes, 85%/62%) são de uma execução mais antiga.

Os 338 casos novos desta frente: 7 classes de API (167 casos), 12 classes unitárias novas para os pacotes da seção C.2 e para `orders`, `store`, `observability` e `product` (170 casos) e 1 caso novo no `PaymentReconciliationJobTest`. Nenhum deles depende de Docker.

### 9.1 Cobertura por módulo

| Módulo | Instruções antes | Instruções depois (frente C) | Ramos antes | Ramos depois (frente C) |
|---|---|---|---|---|
| `(raiz)` | 37,5% | excluído | — | excluído |
| `accounts` | 81,3% | 91,8% | 58,4% | 69,0% |
| `audit` | 89,1% | 92,6% | 75,0% | 91,7% |
| `cart` | 99,7% | 99,7% | 98,1% | 98,1% |
| `config` | 100,0% | 100,0% | — | — |
| `exceptions` | 82,8% | 87,6% | 77,8% | 77,8% |
| `observability` | 69,5% | 95,7% | 63,3% | 66,7% |
| `orders` | 83,9% | 90,7% | 58,8% | 64,5% |
| `outbox` | 96,4% | 96,4% | 86,7% | 86,7% |
| `product` | 82,9% | 83,0% | 57,6% | 57,6% |
| `review` | 98,9% | 98,9% | 77,8% | 77,8% |
| `security` | 62,9% | 97,1% | 15,0% | 70,0% |
| `storage` | 83,7% | 88,8% | 68,5% | 70,4% |
| `store` | 81,9% | 89,4% | 65,3% | 71,8% |

O módulo `(raiz)` contém só `AtelieDigitalApplication`, excluída do relatório e do check (seção 5).

Na entrega consolidada (frentes A + B + C), os módulos que mudaram em relação à coluna "depois" acima são `product` (99,4% de instruções / 99,1% de ramos, pelos testes da frente B) e `cart` (100% / 100%); o total fica em 93,0% / 72,5%. Tabela completa em [`evidencias/final/cobertura-por-modulo.md`](evidencias/final/cobertura-por-modulo.md).

### 9.2 Pacotes da seção C.2 e pacotes que estavam abaixo de 50%

| Pacote | Instruções antes | Instruções depois | Ramos antes | Ramos depois |
|---|---|---|---|---|
| `br.com.ateliedigital` (raiz, só a classe `main`) | 37,5% | excluído | — | excluído |
| `accounts.controller` | 85,4% | 92,0% | 58,3% | 100,0% |
| `accounts.integration.abacatepay` | 83,1% | 97,1% | 48,6% | 81,0% |
| `accounts.integration.keycloak` | 6,5% | 100,0% | 0,0% | 100,0% |
| `accounts.integration.viacep` | 10,3% | 100,0% | 0,0% | 100,0% |
| `audit.cleanup` | 74,5% | 100,0% | 0,0% | 100,0% |
| `observability` | 69,5% | 95,7% | 63,3% | 66,7% |
| `orders.controllers` | 48,1% | 100,0% | 66,7% | 100,0% |
| `orders.jobs` | 91,5% | 100,0% | 50,0% | 100,0% |
| `orders.messaging` | 82,5% | 98,1% | 40,4% | 89,4% |
| `orders.services` | 80,6% | 88,2% | 56,4% | 62,9% |
| `product.review.port` | 0,0% | 100,0% | — | — |
| `security` | 62,9% | 97,1% | 15,0% | 70,0% |
| `storage.config` | 51,1% | 100,0% | 0,0% | 100,0% |
| `store.event` | 61,4% | 100,0% | 0,0% | 100,0% |
| `store.service` | 71,1% | 85,0% | 67,1% | 72,9% |

A tabela completa por pacote está no relatório do JaCoCo (`target/site/jacoco/index.html`). Cópias das evidências desta frente: [`evidencias/cobertura/jacoco-linha-de-base.csv`](evidencias/cobertura/jacoco-linha-de-base.csv) e [`evidencias/cobertura/jacoco-final.csv`](evidencias/cobertura/jacoco-final.csv) (cobertura por classe antes e depois) e [`evidencias/cobertura/jacoco-check.txt`](evidencias/cobertura/jacoco-check.txt) (saídas do `jacoco:check` passando e falhando).
