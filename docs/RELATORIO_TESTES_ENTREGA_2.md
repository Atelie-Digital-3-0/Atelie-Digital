# Relatório de Testes — 2ª Entrega (Ateliê Digital, `atelie-core`)

Documento consolidado da 2ª entrega de testes, conforme `../teste-de-carga/teste-soft-req.md`: teste de mutação com escore, teste de regressão depois de uma alteração de funcionalidade, plano e relatórios de teste.

- **Branch de entrega:** `test/entrega-2-qualidade`. Ela junta, com `git merge --no-ff`, as branches `test/infra-redis-testcontainers`, `test/regressao-limite-quantidade-carrinho`, `test/mutacao-produto` e `test/cobertura-minima`, todas criadas a partir da `develop` (`e9a8757`).
- **Execução oficial:** 09/12/2026 00:58 (BRT), commit `8e16da0`.
- **Documentos detalhados:** [`plano-de-teste.md`](plano-de-teste.md), [`teste-de-regressao.md`](teste-de-regressao.md), [`testes-mutacao-produto.md`](testes-mutacao-produto.md), [`testes-unitarios-carrinho.md`](testes-unitarios-carrinho.md) e a lista completa de casos em [`casos-de-teste.csv`](casos-de-teste.csv).

Todos os números deste relatório vêm de execuções reais. As evidências estão em [`evidencias/`](evidencias/).

---

## 1. Plano de Teste

### 1.1 Ferramentas utilizadas

| Ferramenta | Uso |
|---|---|
| JUnit 5 (Jupiter) | Execução dos testes; `@ParameterizedTest` com `@CsvSource`/`@ValueSource`/`@MethodSource` para partições e valores-limite; `@Nested` para agrupar regras |
| Mockito | Dublês de repositórios, portas e clientes; `verify` de interações; `ArgumentCaptor` para conferir objetos montados |
| AssertJ | Asserções fluentes sobre valores, coleções (`extracting`/`tuple`) e exceções |
| Spring MockMvc | Testes de API: *standalone* com o `GlobalExceptionHandler` real e `@WebMvcTest` com a cadeia de segurança real |
| `spring-security-test` | `jwt()` e papéis para verificar 401/403 nos endpoints protegidos |
| `MockRestServiceServer` | Clientes HTTP externos (AbacatePay, Keycloak, ViaCEP, Melhor Envio) sem rede: sucesso, 4xx, 5xx e resposta malformada |
| Testcontainers | Postgres 16, Redis 7.4 e MinIO reais nos testes de integração, com Flyway aplicando as migrations |
| JaCoCo 0.8.14 | Cobertura de instruções e ramos (`report`) e cobertura mínima obrigatória (`check`, na fase `verify`) |
| PIT (pitest-maven) + `pitest-junit5-plugin` | Teste de mutação dos módulos `cart` e `product`, com operadores `STRONGER` e `mutationThreshold` |
| Maven Wrapper + Surefire | Build e execução (`./mvnw -B clean verify`); relatórios XML em `target/surefire-reports/` |
| GitHub Actions | CI em todo PR para `develop`/`main` (seção 7) |
| k6 + InfluxDB/Grafana | Teste de carga (entrega anterior, em `../teste-de-carga/`) |

### 1.2 Tipos/níveis de teste aplicados

| Nível | Classes / escopo | Dependências | Casos (execução final) |
|---|---|---|---|
| Unitário | `*Test` de serviços, regras, mapeadores, adaptadores, clientes HTTP (`MockRestServiceServer`), jobs, publicadores, configuração de segurança e logs | Nenhuma: sem Docker, `Clock` e IDs fixos | 738 |
| API (MockMvc) | `*ControllerTest`, `OrdersApiSecurityTest`, `SecurityFilterChainTest`, `ProductControllerRoutesTest`, `PaymentStatusEventsTest` (SSE) | Nenhuma: serviços mockados e `GlobalExceptionHandler`/segurança reais | 282 |
| Integração | `*IntegrationTest`, `*JpaTest`, `OrdersPersistenceTest`, `AtelieDigitalApplicationTests` | Docker (Testcontainers: Postgres, Redis, MinIO; RabbitMQ onde aplicável) | 162 |
| Mutação | PIT sobre `br.com.ateliedigital.cart.*` e `br.com.ateliedigital.product.*`, usando só os testes unitários e de API desses módulos | Nenhuma (testes de integração excluídos do PIT) | 692 mutantes |
| Regressão | Suíte completa reexecutada depois de uma alteração intencional de regra (seção 4) | As mesmas da suíte | 717 → 730 (rodada da frente A) |
| Carga | Cenários k6 contra a API (entrega anterior) | Ambiente completo via Docker Compose | ver `../teste-de-carga/relatorios/` |

A classificação de nível de cada caso está em [`casos-de-teste.csv`](casos-de-teste.csv).

**Fora desta entrega:** teste de sistema/E2E (Selenium, Cypress ou Playwright), o front-end (`front/`) e o `review-service` (Python).

### 1.3 Técnicas de teste e critérios de cada técnica

| Técnica | Nível | Critério adotado | Exemplos |
|---|---|---|---|
| **Partição em classes de equivalência** | Unitário, API | Ao menos um caso por classe válida e por classe inválida de cada entrada (ex.: produto existente/inexistente; dono/não dono da loja; status de pedido por classe; resposta externa 2xx/4xx/5xx/malformada) | `ProductServiceRulesTest`, `ViaCepClientTest`, `KeycloakAdminClientTest`, `OrderReadControllerTest` |
| **Análise de valor-limite** | Unitário, API, integração | Para cada limite L, testar L−1, L e L+1 (e 0, 1 e máximo quando aplicável) | Quantidade no carrinho 98/99/100 e estoque 4/5/6 (`CartServiceTest`); nota da avaliação 0/1/5/6 e comentário com 500/501 caracteres (`ReviewControllerTest`); `Integer.MAX_VALUE` (`hugeQuantityDoesNotOverflow`); valor de saque mínimo (`WithdrawalControllerTest`) |
| **Tabela de decisão** | Unitário, API | Uma linha por combinação relevante de condições, cada uma virando um caso | Papel × rota × autenticação (`OrdersApiSecurityTest`, `SecurityFilterChainTest`); estado da reserva × ação (`ProductOrdersAdapterTest`); estoque × limite por item × quantidade atual (`CartServiceTest.rejectionMessageNamesTheBindingLimit`) |
| **Caixa-branca (cobertura de instruções e ramos)** | Todos | `jacoco:check`: ≥ 85% de instruções e ≥ 65% de ramos no total e ≥ 50% de instruções em cada pacote. Ramos não cobertos no relatório viram casos novos | Seção 1.6 |
| **Teste de mutação** | Unitário, API (`cart`, `product`) | Cada mutante sobrevivente é morto com um teste novo ou justificado como equivalente/inalcançável; `mutationThreshold` = 93% | Seção 3 |
| **Teste de regressão** | Suíte completa | Toda a suíte é reexecutada depois da alteração; cada falha é classificada como (a) teste a atualizar ou (b) defeito introduzido | Seção 4 |

### 1.4 Processo de seleção dos dados de teste

1. **Pela regra de negócio:** a partir de `docs/carrinho.md`, dos DTOs (Bean Validation) e das regras dos serviços, levantar entradas e limites (quantidade máxima 99, estoque, nota 1–5, 500 caracteres, máximo de itens distintos e de imagens).
2. **Uma partição por classe:** escolher um representante para cada classe válida e inválida e acrescentar os valores-limite de cada fronteira (L−1, L, L+1).
3. **Dados determinísticos:** UUIDs fixos (constantes nas classes de teste), `Clock.fixed` (ex.: `2026-11-20T12:00:00Z`), preços com `BigDecimal` em escala 2 e *fixtures* (`StoreFixture`, `TestUser`, `Payloads`). Nenhum teste depende de data, rede ou ordem de execução.
4. **Dados guiados por mutação:** para cada mutante sobrevivente do PIT, criar o dado mínimo que diferencia o código original do mutado (ex.: lista vazia × com um item, igualdade exata no limite).
5. **Integrações externas:** respostas gravadas no `MockRestServiceServer` cobrindo sucesso, 4xx, 5xx, corpo vazio e JSON malformado. Nos testes de integração, banco real (Testcontainers) com as migrations do Flyway.

### 1.5 Casos de teste

Os casos abaixo são os mais representativos de cada módulo. A lista completa, com **1182 casos** extraídos dos relatórios do Surefire da execução final, está em [`casos-de-teste.csv`](casos-de-teste.csv). Ela tem as mesmas colunas e mais a origem `classe#método`.

| ID | Módulo | Funcionalidade | Nível | Técnica | Dados de entrada | Resultado esperado | Status |
|---|---|---|---|---|---|---|---|
| CT-0476 | cart | Adicionar item (`CartService.addItem`) | Unitário | Valores-limite | Estoque 5; quantidades no carrinho e pedidas em torno do limite (4/5/6) | Quantidade ajustada ao estoque; 409 quando o item já está no limite | Passou |
| CT-0463 | cart | Adicionar item: estouro de `int` | Unitário | Valores-limite | Item já no carrinho + `quantity` perto de `Integer.MAX_VALUE` | Quantidade ajustada ao limite, nunca negativa (bug INC-01) | Passou |
| CT-0407 | cart | `POST /api/carts/items` acima de 99 | Integração | Valores-limite | Postgres + Redis reais; pedido acima do limite por item | 201 com quantidade 99 | Passou |
| CT-0917 | product | Criar produto sem imagens | Unitário | Partição em classes de equivalência | Requisição válida com 2 variações e sem imagens, loja do próprio usuário | Produto criado com as 2 variações (SKU nulo preservado); posse da loja validada; nenhum upload | Passou |
| CT-0874 | product | Snapshot do produto para `orders` | Unitário | Partição em classes de equivalência | Variação com medidas nulas | Medidas viram zero no snapshot | Passou |
| CT-0836 | product | `POST /api/reviews/{productId}` | API | Valores-limite | Nota 0 e 6 | 400 com a mensagem de validação | Passou |
| CT-0798 | product | `DELETE /api/favorites/{productId}` | API | Partição em classes de equivalência | ID que não é UUID | 400 | Passou |
| CT-0617 | orders | `GET /api/orders` (cliente) | API | Partição em classes de equivalência | Usuário autenticado sem conta | 404 | Passou |
| CT-0650 | orders | `POST /api/orders/checkouts` | API | Tabela de decisão | Sem cabeçalho `Idempotency-Key` | 400 (antes era 500: bug C-01) | Passou |
| CT-0688 | orders | Webhook AbacatePay | API | Tabela de decisão | Sem `X-Webhook-Signature` | 400 (antes era 500: bug C-01) | Passou |
| CT-0533 | orders | Cancelamento manual de Pix | Integração | Tabela de decisão | Pagamento pendente; o provedor ainda não confirmou | Cancela só com finalidade remota; operação idempotente | Passou |
| CT-1046 | security | Área administrativa | API | Tabela de decisão | Requisição anônima a `/api/admin/**` | 401 | Passou |
| CT-1062 | security | CORS do `atelie-web` | API | Partição em classes de equivalência | `Origin: http://localhost:5173`, requisição real | 200 com `Access-Control-Allow-Origin` da origem e `X-Trace-Id` exposto | Passou |
| CT-0201 | accounts | Keycloak: revogar papel de artesão | Unitário | Partição em classes de equivalência | Resposta 200 sem corpo | Nenhuma exceção; requisição esperada feita (`server.verify()`) | Passou |
| CT-0255 | accounts | ViaCEP: consulta de CEP | Unitário | Partição em classes de equivalência | Resposta 200 com corpo vazio | `found = false`, sem propagar exceção | Passou |
| CT-0094 | accounts | AbacatePay: subconta | Unitário | Partição em classes de equivalência | Campo obrigatório em branco na resposta | Exceção `Missing subaccount field` | Passou |
| CT-0334 | audit | Limpeza de auditoria | Unitário | Valores-limite | Eventos entregues antes e depois da retenção | Só os anteriores à retenção são apagados | Passou |
| CT-1132 | store | Evento `STORE_CREATED` | Unitário | Partição em classes de equivalência | Payload do outbox | Papel de artesão concedido ao dono | Passou |
| CT-1065 | storage | Saúde do MinIO | Unitário | Partição em classes de equivalência | Bucket inexistente | Status `DOWN` com `bucket` e `reason = bucket not found` | Passou |
| CT-0419 | cart | Montagem da resposta do carrinho | Unitário | Mutação (caso criado para matar mutante) | Produto sem preço e item gravado sem preço | Subtotal `0.00`, status `PRICE_CHANGED`, sem erro | Passou |

### 1.6 Critério de cobertura mínima e onde é aplicado

| Critério | Valor | Onde é aplicado | Efeito |
|---|---|---|---|
| Cobertura de instruções, total (BUNDLE) | ≥ 0,85 | `jacoco-maven-plugin`, execução `check` na fase `verify` (`pom.xml`, propriedade `jacoco.minimum.bundle.instruction`) | `./mvnw verify` falha |
| Cobertura de ramos, total (BUNDLE) | ≥ 0,65 | Idem (`jacoco.minimum.bundle.branch`) | `./mvnw verify` falha |
| Cobertura de instruções por pacote (PACKAGE) | ≥ 0,50 | Idem (`jacoco.minimum.package.instruction`) | `./mvnw verify` falha |
| Escore de mutação (`cart` + `product`) | ≥ 93% | `pitest-maven`, `<mutationThreshold>93</mutationThreshold>` | O goal `mutationCoverage` falha |

- **Exclusão:** só `br/com/ateliedigital/AtelieDigitalApplication.class`, a classe `main`, que apenas chama `SpringApplication.run`. Nenhum DTO, mapeador ou configuração foi excluído; os pacotes de configuração com lógica (`storage.config`, `store.event`) foram testados.
- **Prova de que o check bloqueia:** com `-Djacoco.minimum.bundle.branch=0.70` o build falha com `Rule violated for bundle atelie-digital: branches covered ratio is 0.66, but expected minimum is 0.70`. Registro em [`evidencias/cobertura/jacoco-check.txt`](evidencias/cobertura/jacoco-check.txt).
- **Prova de que o `mutationThreshold` bloqueia:** com 99, o PIT falhou com `Mutation score of 97 is below threshold of 99` (frente B, em [`testes-mutacao-produto.md`](testes-mutacao-produto.md)).

---

## 2. Evidências de execução

### 2.1 Comandos, data e commit

```bash
cd Atelie-Digital
export MINIO_ACCESS_KEY=ci-minio-access MINIO_SECRET_KEY=ci-minio-secret \
  ABACATEPAY_TOKEN=ci-abacatepay-token \
  ABACATEPAY_WEBHOOK_SECRET=ci-abacatepay-webhook-secret-0123456789 \
  ABACATEPAY_WEBHOOK_SIGNING_KEY=ci-abacatepay-webhook-signing-key \
  MELHORENVIO_BASE_URL=https://sandbox.melhorenvio.com.br/api/v2/me \
  MELHORENVIO_TOKEN=dev-token MELHORENVIO_USER_AGENT="Atelie CI (ci@example.test)"
./mvnw -B clean verify                                             # suíte completa + JaCoCo report + jacoco:check
./mvnw -B test-compile org.pitest:pitest-maven:mutationCoverage    # PIT cart + product
```

| Item | Valor |
|---|---|
| Data/hora | 2026-12-09 00:58:35 -0300 |
| Branch | `test/entrega-2-qualidade` |
| Commit (`git rev-parse --short HEAD`) | `8e16da0` (merge das três frentes em `ec27f02` + teste que matou o sobrevivente de `CartMapper.subtotal`; depois dele só entraram documentos e evidências) |
| Ambiente | Linux, Docker 28.4.0, Java 25.0.1 local (o projeto compila com `java.version` 21, como no CI) |
| Duração | `clean verify`: 1 min 45 s; PIT: 1 min 40 s |
| Resultado | `BUILD SUCCESS` nos dois comandos; `All coverage checks have been met.` |

### 2.2 Totais da suíte

| Testes | Falhas | Erros | Ignorados | Taxa de sucesso |
|---|---|---|---|---|
| **1182** | **0** | **0** | **0** | **100%** |

Distribuição por módulo: accounts 332, product 257, orders 241, cart 163, store 70, storage 48, security 30, review 14, outbox 14, observability 8, audit 4, aplicação 1.

O total conta os `<testcase>` dos XML do Surefire, que é o mesmo número que o Maven mostra no console (`Tests run: 1182`). O atributo `tests` dos XML conta menos em classes `@Nested` com `@DisplayName` (incidente INC-03).

### 2.3 Cobertura JaCoCo (total e por módulo)

| Módulo | Instruções antes | Instruções depois | Ramos antes | Ramos depois |
|---|---|---|---|---|
| accounts | 81,3% | 91,8% | 58,4% | 69,0% |
| audit | 89,1% | 92,6% | 75,0% | 91,7% |
| cart | 99,7% | 100,0% | 98,1% | 100,0% |
| config | 100,0% | 100,0% | — | — |
| exceptions | 82,8% | 87,6% | 77,8% | 77,8% |
| observability | 69,5% | 95,7% | 63,3% | 66,7% |
| orders | 83,9% | 90,7% | 58,8% | 64,5% |
| outbox | 96,4% | 96,4% | 86,7% | 86,7% |
| product | 82,9% | 99,4% | 57,6% | 99,1% |
| review | 98,9% | 98,9% | 77,8% | 77,8% |
| security | 62,9% | 97,1% | 15,0% | 70,0% |
| storage | 83,7% | 88,8% | 68,5% | 70,4% |
| store | 81,9% | 89,4% | 65,3% | 71,8% |
| (raiz: classe `main`) | 37,5% | excluída | — | — |
| **TOTAL** | **83,6%** | **93,0%** | **60,8%** | **72,5%** |

A coluna "antes" é a linha de base (`test/infra-redis-testcontainers`, `f061c1c`, 717 testes). Antes havia 5 pacotes abaixo de 50% de instruções; agora não há nenhum. O menor é `orders.config`, com 76,8%.

### 2.4 Escore de mutação por módulo (execução final)

| Módulo | Mutantes gerados | Mortos | Sobreviventes | Sem cobertura | Escore | Test strength |
|---|---|---|---|---|---|---|
| `cart` | 131 | 130 (129 + 1 por timeout) | 1 | 0 | **99,2%** | 99,2% |
| `product` | 561 | 550 | 9 | 2 | **98,0%** | 98,4% |
| **Total** | **692** | **680** | **10** | **2** | **98,3%** | **98,6%** |

Cobertura de linhas das classes mutadas: 1067/1069 (99%).

### 2.5 Relatórios e evidências

| Artefato | Caminho gerado pelo build | Cópia resumida no repositório |
|---|---|---|
| Surefire | `target/surefire-reports/` | [`evidencias/final/surefire-final.txt`](evidencias/final/surefire-final.txt) (por classe) |
| JaCoCo | `target/site/jacoco/` (`index.html`, `jacoco.xml`, `jacoco.csv`) | [`evidencias/final/jacoco-final.csv`](evidencias/final/jacoco-final.csv), [`evidencias/final/cobertura-por-modulo.md`](evidencias/final/cobertura-por-modulo.md) |
| PIT | `target/pit-reports/` (`index.html`, `mutations.xml`) | [`evidencias/final/pit-final.txt`](evidencias/final/pit-final.txt), [`evidencias/final/pit-mutations.xml`](evidencias/final/pit-mutations.xml) |
| Linha de base e frentes | — | [`evidencias/regressao/`](evidencias/regressao/), [`evidencias/mutacao/`](evidencias/mutacao/), [`evidencias/cobertura/`](evidencias/cobertura/) |

---

## 3. Teste de mutação

Ferramenta: PIT com operadores `STRONGER`, 4 threads, saída HTML+XML. Escopo `targetClasses`/`targetTests` = `cart.*` + `product.*`. Ficam fora os testes que precisam de Docker (`*IntegrationTest`, `*JpaTest`, `product.integration.*`, `product.testsupport.*`). Nenhuma classe de produção foi excluída. Detalhes em [`testes-mutacao-produto.md`](testes-mutacao-produto.md).

| Módulo | Antes | Depois da frente B | Final (entrega consolidada) |
|---|---|---|---|
| `product` | 36,2% (561 mutantes: 203 mortos, 87 sobreviventes, 271 sem cobertura; test strength 70,0%) | 96,4% (541 mortos, 9 sobreviventes, 11 sem cobertura) | **98,0%** (550 mortos, 9 sobreviventes, 2 sem cobertura) |
| `cart` | 99,2% (120 mutantes, 1 sobrevivente) | 99,2% | **99,2%** (131 mutantes, 1 sobrevivente) |

- **`product`:** 113 casos unitários novos (`ProductServiceRulesTest`, `ProductOrdersAdapterTest`, `ProductMappersTest`, `ProductControllerRoutesTest`, `ProductAuditTrailTest`, `ReviewServiceTest` ampliado e outros) levaram o escore de 36,2% para 96,4%. Os testes de API `FavoriteControllerTest` e `ReviewControllerTest`, da frente C, cobriram mais 9 mutantes e o escore chegou a 98,0%.
- **`cart`:** a alteração da frente A criou 11 mutantes novos (de 120 para 131), e um deles é equivalente (abaixo). O sobrevivente da linha de base (`CartMapper.subtotal:51`, ramo `unitPrice == null`) **não era equivalente**: na revisão final foi morto com o teste `missingProductPriceYieldsZeroSubtotal` (commit `8e16da0`). O escore final é 99,2%, com 100% de instruções e de ramos no JaCoCo do módulo.

**Mutantes que ficaram, com justificativa:**

| Classe:linha | Mutação | Situação | Justificativa |
|---|---|---|---|
| `CartService.addItem:110` | `>=` → `>` | Equivalente | Quando o pedido é exatamente o que falta, os dois ramos dão o mesmo valor (`limite` = `atual + pedido`) |
| `ProductController.uploadImage:261` | retorno → `null` | Equivalente | Devolver `null` também resulta em 200 sem corpo |
| `ProductOrdersAdapter.release:122` | igualdade → `false` | Equivalente | A chamada seguinte lança a mesma exceção com a mesma mensagem |
| `ProductOrdersAdapter.reservationState:161` | igualdade → `true` | Equivalente | Todos os chamadores passam `lock = true` |
| `ReviewService.listReviews:110` | igualdade → `false` | Equivalente | A média de uma lista vazia já dá 0.0 |
| `ProductService.replaceImagesIfProvided:416` | igualdade → `false` | Equivalente | Uma lista vazia sai mais adiante sem efeito |
| `ProductService.validateSku:757` | igualdade → `true` | Equivalente | O único chamador já garante SKU não nulo |
| `ProductService.normalizeImageDisplayOrders:886`, `indexEquals:897` (×2) | igualdade → `true`/`false` | Equivalentes | Só regravam o mesmo valor de ordem |
| `ProductService.createProduct:195`, `deleteVariation:524` | retorno do `orElseThrow` → `null` | Sem cobertura, inalcançáveis | Regras verificadas antes garantem que esses pontos nunca são atingidos |

---

## 4. Alteração de funcionalidade e teste de regressão

Detalhes em [`teste-de-regressao.md`](teste-de-regressao.md); evidências em [`evidencias/regressao/`](evidencias/regressao/).

- **Alteração (commit `8fd0b61`, `feat(cart)`):** em `POST /api/carts/items`, quando a soma do que já está no carrinho com o pedido passa do estoque ou do máximo por item (99), a quantidade agora é **ajustada ao menor desses limites** e a resposta é `201`. Antes a requisição era recusada com `409`. O `409` agora só sai quando o item já está no limite, e a mensagem diz qual limite impediu a adição. O `PATCH` não mudou.
- **Motivo da escolha:** é comportamento comum de loja (o carrinho aceita até onde dá), fica num método só (`CartService.addItem`) e o pacote `cart/service` tinha 100% de instruções e de ramos cobertos. Isso torna a regressão um medidor confiável.
- **Comando:** `./mvnw -B clean verify` com o código de produção alterado e **os testes intactos**.

**Resultado da regressão: 6 de 717 casos de teste falharam (0,84%), 0 erros.**

| Módulo | Casos | Falharam | % |
|---|---|---|---|
| cart | 149 | 6 | 4,03% |
| demais módulos | 568 | 0 | 0% |
| **Total** | **717** | **6** | **0,84%** |

**Classificação das falhas:**
- **(a) Teste a atualizar porque a regra mudou: 6.**
  - `CartServiceTest > addItem > quantityPerItemLimitBoundaries[3]` e `[5]`
  - `CartServiceTest > addItem > stockBoundaries[2]` e `[4]`
  - `CartServiceTest > addItem > perItemLimitIsCheckedBeforeStock`
  - `CartApiIntegrationTest.addValidatesProductIntegrity` (esperava 409, recebeu 201)
- **(b) Defeito introduzido pela alteração: 0.**

**Correções:**
- Os 6 testes foram atualizados para a regra nova.
- Foram acrescentados testes da regra nova, inclusive de valores-limite: `rejectionMessageNamesTheBindingLimit` (4), `adjustedQuantityIsSavedWithRefreshedSnapshot`, `hugeQuantityDoesNotOverflow` (3), `addAdjustsToPerItemLimit` (integração) e casos-limite a mais nas tabelas de quantidade e estoque.
- Um teste novo revelou um **bug real que já existia** (INC-01: estouro de `int`), corrigido no commit `d0d6f81`.

**Resultado depois da correção:** 730 casos, **0 falhas, 0 erros** (100%). `cart/service` ficou com 100% de instruções e de ramos.

---

## 5. Relatório de incidentes

| ID | Data | Severidade | Módulo | Descrição | Causa | Correção | Status |
|---|---|---|---|---|---|---|---|
| AMB-01 | 08/12/2026 | Alta (bloqueante) | build | `./mvnw verify` na `develop` derrubava o contexto Spring de 148 testes com `Found more than one migration with version 23` | Arquivo obsoleto em `target/classes` (`product/V23__create_review_summaries.sql`, renomeado para `V27` no código-fonte), mantido por builds incrementais | Executar sempre com `clean`; registrado no plano e no README | Resolvido (procedimento) |
| AMB-02 | 08/12/2026 | Alta (bloqueante) | testes / orders | Depois do `clean`, 141 testes de integração (30 classes) davam erro com `Unable to connect to Redis` (`localhost:6380`) | O commit `c7cc6ce` adicionou um `RedisMessageListenerContainer` (status de pagamento) que se conecta na subida do contexto, mas `PostgresIntegrationTest` e `TestcontainersConfiguration` só subiam Postgres. O `.env` local apontava para uma porta sem Redis | Commit `f061c1c` (`test(infra)`): Redis via Testcontainers nas duas bases de integração, só em arquivos de teste | Corrigido |
| AMB-03 | 08/12/2026 | Média | ambiente | O `.env` local tem credenciais vazias (MinIO, AbacatePay, Melhor Envio) que derrubam o contexto Spring | O `application.yml` importa `optional:file:.env`; propriedades sem valor padrão | Exportar as mesmas variáveis fictícias do CI antes do Maven (seção 2.1) | Contornado |
| INC-01 | 08/12/2026 | Média | cart | `POST /api/carts/items` com `quantity` perto de `Integer.MAX_VALUE`, com o item já no carrinho, gravava quantidade negativa (-2147483648) | Soma `int` sem proteção contra estouro em `CartService.addItem`; o DTO só exige `@Positive`. Já existia na `develop` | Commit `d0d6f81`: compara o pedido com o que ainda cabe, sem somar; teste `hugeQuantityDoesNotOverflow` | Corrigido |
| INC-02 | 08/12/2026 | Baixa (esperado) | cart | 6 de 717 casos falharam na rodada de regressão | Mudança intencional da regra; os testes descreviam a regra antiga | Testes atualizados | Fechado |
| INC-03 | 08/12/2026 | Baixa | build | O atributo `tests` dos XML do Surefire somava 710, enquanto há 717 `<testcase>` (o Maven informa 717) | Classes `@Nested` com `@DisplayName` são contadas no XML de forma diferente | Os totais contam os `<testcase>` | Registrado |
| C-01 | 08/12/2026 | Média | exceptions / orders | `POST /api/orders/checkouts` sem `Idempotency-Key` e o webhook AbacatePay sem `X-Webhook-Signature` respondiam **500** em vez de 400 | `MissingRequestHeaderException` caía no handler genérico | Commit `09cd0f8`: exceção incluída no handler de 400; testes `missingIdempotencyKey` e `missingSignature` | Corrigido |
| C-02 | 08/12/2026 | Baixa | accounts | `KeycloakAdminClient.createUser` lança NPE se o Keycloak responder 201 sem cabeçalho `Location` | O cabeçalho não é verificado | Não alterado: o Keycloak real sempre envia `Location`. Comportamento coberto por teste | Aberto (risco) |
| C-03 | 08/12/2026 | Baixa | audit / accounts | `AuditCleanupService` e `WithdrawalController` usam `Instant.now()`, sem `Clock` injetável | Projeto | Testes verificam faixas de valores; sugerido injetar `Clock` | Aberto (melhoria) |
| C-04 | 08/12/2026 | Baixa | security | A cadeia de segurança do Actuator (porta 8081) não tem teste | O `@WebMvcTest` não registra os endpoints do Actuator | Exige teste de integração dedicado | Aberto |
| PIT-01 | 08/12/2026 | Baixa | build | O primeiro agente da frente B foi interrompido com o `pom.xml` alterado e sem commit | Interrupção da sessão | O trabalho foi retomado a partir do diff, revisado e aproveitado; commits frequentes desde então | Fechado |

Os incidentes do teste de carga (entrega anterior) estão em [`../../teste-de-carga/relatorios/ultimo/RELATORIO_INCIDENTES.md`](../../teste-de-carga/relatorios/ultimo/RELATORIO_INCIDENTES.md). As execuções datadas ficam em `../../teste-de-carga/relatorios/entrega2-1v3-20261208*`.

---

## 6. Relatório de resumo de teste

**Escopo testado:** backend `atelie-core`, módulos accounts, audit, cart, config, exceptions, observability, orders, outbox, product, review, security, storage e store, nos níveis unitário, API, integração, mutação (`cart`, `product`) e regressão. Teste de carga na entrega anterior.

**Não testado nesta entrega:**
- E2E/sistema (Selenium, Cypress ou Playwright), front-end e `review-service` (Python).
- A cadeia do Actuator (C-04).
- Mutação dos módulos fora de `cart` e `product`: eles são controlados só pela cobertura JaCoCo.

**Resultados consolidados** (execução oficial `8e16da0`):

| Indicador | Linha de base (`f061c1c`) | Final (`8e16da0`) |
|---|---|---|
| Casos de teste | 717 | **1182** (+465) |
| Falhas / erros / ignorados | 0 / 0 / 0 | **0 / 0 / 0** |
| Taxa de sucesso / falha | 100% / 0% | **100% / 0%** |
| Cobertura de instruções (total) | 83,6% | **93,0%** |
| Cobertura de ramos (total) | 60,8% | **72,5%** |
| Pacotes abaixo de 50% de instruções | 5 | **0** |
| `jacoco:check` (85/65/50) | não existia | **passa** |
| Escore de mutação `product` | 36,2% | **98,0%** |
| Escore de mutação `cart` | 99,2% | **99,2%** |
| `mutationThreshold` | não existia | **93%, passa** |
| Regressão | — | 6 de 717 falharam (0,84%); 0 depois da correção |
| Bugs reais encontrados | — | 2 corrigidos (INC-01, C-01); 1 risco aberto (C-02) |

**Comparação com a `develop` do início da tarefa:** na `develop` (`e9a8757`) a suíte **não passava**. Foram 141 erros em 717 casos (19,7%), por falta de Redis nos testes de integração (AMB-02). O valor citado no enunciado (702 testes, 85%/62%) vinha de uma execução mais antiga.

**Riscos remanescentes:**
- C-02, C-03 e C-04.
- A cobertura de ramos em `orders` (64,5%), `observability` (66,7%) e `storage` (70,4%) ainda é a mais baixa do sistema.
- A ausência de E2E deixa a integração front ↔ API coberta só por testes de contrato via MockMvc.
- O `.env` local diverge das variáveis do CI (AMB-03).

**Parecer final:** a entrega atende aos critérios definidos. A suíte passa 100%, a cobertura mínima é aplicada automaticamente e foi superada (93,0% / 72,5%), o escore de mutação ficou acima de 95% nos dois módulos e a regressão foi executada, medida e documentada. Os testes novos revelaram e corrigiram 2 bugs reais (INC-01, C-01). Recomenda-se integrar `test/entrega-2-qualidade` à `develop` via PR, com o CI.

---

## 7. Integração com CI/CD

O workflow `.github/workflows/ci.yml` roda em todo PR para `develop` e `main`, em `ubuntu-24.04` com JDK 21 (Temurin) e variáveis fictícias de credenciais:

1. **`Build, run tests and check coverage`:** `./mvnw -B verify`. Roda todos os testes (unitários, API e integração com Testcontainers, usando o Docker do runner), gera o JaCoCo e aplica o **`jacoco:check`** (85% de instruções e 65% de ramos no total, 50% de instruções por pacote). O PR falha se a cobertura cair.
2. **`Upload coverage report`:** publica `target/site/jacoco/` como artefato `coverage-report`.
3. **`Mutation testing (cart + product)`:** `./mvnw -B test-compile org.pitest:pitest-maven:mutationCoverage` com `mutationThreshold` 93. O PR falha se o escore cair.
4. **`Upload mutation report`:** publica `target/pit-reports/` como `mutation-report`.
5. **`Upload test reports`:** publica `target/surefire-reports/` como `test-reports`.

Os uploads usam `if: always()`, então os relatórios ficam disponíveis mesmo quando um passo falha.

---

## 8. Problemas encontrados, correções e lições aprendidas

**Problemas e correções:**
- A `develop` não estava verde localmente nem estaria no CI: a falta do Redis (AMB-02) só aparece com Docker ativo e build limpo. Foi corrigida só no código de teste, sem mexer em produção.
- Um arquivo obsoleto em `target/` (AMB-01) mascarou o problema real na primeira execução. Desde então todas as execuções usam `clean`.
- Dois bugs de produção foram revelados pelos testes novos e corrigidos com testes que os reproduzem: estouro de `int` no carrinho (INC-01) e 500 em vez de 400 sem cabeçalho obrigatório (C-01).
- Os escores de mutação "antes" são baixos onde só havia testes de integração: o `product` tinha 271 mutantes sem cobertura unitária. Testes unitários específicos resolveram.

**Lições aprendidas:**
1. **Um build verde precisa ser reproduzível:** use `clean` e as mesmas variáveis do CI. Um `.env` local divergente ou um `target/` obsoleto produzem falhas (ou sucessos) falsos.
2. **A regressão foi um bom medidor porque o módulo era bem coberto:** 100% de ramos em `cart/service` fez a mudança de regra quebrar exatamente os testes que a descreviam (6), sem falsos positivos em outros módulos.
3. **Valores-limite encontram bugs que os casos típicos não pegam:** o estouro de `int` só apareceu com `Integer.MAX_VALUE`.
4. **Mutação mede a qualidade das asserções, não só a execução:** o `product` tinha 83% de instruções cobertas, mas só 36% de escore de mutação.
5. **Testes de API com a cadeia real (handler de exceções e segurança) revelam contratos HTTP errados** que o teste de serviço não vê (C-01).
6. **Cobertura mínima obrigatória no build** evita que a cobertura se perca nas próximas entregas. Os limites ficam em propriedades e podem ser ajustados com justificativa.
7. **Commits pequenos e frequentes por frente** permitiram retomar o trabalho interrompido (PIT-01) e juntar as frentes sem conflito.
