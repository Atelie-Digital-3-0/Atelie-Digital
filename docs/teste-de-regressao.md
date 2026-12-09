# Teste de regressão: ajuste da quantidade ao limite no carrinho

Este documento registra o teste de regressão da 2ª entrega (requisito 2.4). Fizemos uma alteração real numa regra de negócio, rodamos a suíte inteira sem mexer nos testes e contamos quantos casos falharam. Depois classificamos as falhas, corrigimos o que era defeito, atualizamos os testes e rodamos de novo até a suíte passar.

Todos os números abaixo vêm de execuções reais feitas em 2026-12-08, na branch `test/regressao-limite-quantidade-carrinho`. As evidências estão em [`evidencias/regressao/`](evidencias/regressao/).

## 1. Alteração feita e motivo

### 1.1 Regra antiga

`POST /api/carts/items` soma a quantidade pedida com a que já está no carrinho. Se a soma passasse do estoque ou de `atelie.cart.max-quantity-per-item` (99), a requisição era **recusada** com `409` e nada mudava. Exemplo: estoque 5, carrinho com 3, pedido de 3 dá `409 Insufficient stock: only 5 units available`.

### 1.2 Regra nova

Se a soma passar do menor limite (estoque ou máximo por item), a quantidade é **ajustada a esse limite** e a resposta é `201` com a quantidade final. O `409` só acontece quando o item já está no limite e não cabe nenhuma unidade a mais. A mensagem do `409` indica o limite que impede a adição: o estoque, quando é menor que o máximo por item; senão, o máximo por item (no empate, vale o máximo por item).

| Estoque | No carrinho | Pedido | Antes | Depois |
|---|---|---|---|---|
| 5 | 3 | 3 | `409` | `201`, quantidade 5 |
| 2 | 0 | 3 | `409` | `201`, quantidade 2 |
| 2 | 2 | 1 | `409` | `409` (estoque) |
| 500 | 98 | 5 | `409` | `201`, quantidade 99 |
| 500 | 99 | 1 | `409` | `409` (limite por item) |

O `PATCH /api/carts/items/{id}` (que define a quantidade final) **não mudou**: quantidade acima do limite continua dando `409`, porque ali o cliente pediu um valor exato.

### 1.3 Por que esta alteração

- **Plausível:** é um comportamento comum em lojas virtuais. Quem clica em "adicionar" de novo num produto com pouco estoque recebe o que há, em vez de um erro.
- **Pequena e de baixo risco:** a mudança fica num só método (`CartService.addItem`) e não altera contratos de API nem o formato dos dados no Redis.
- **Módulo bem coberto:** na linha de base, o pacote `cart/service` tinha 100% de instruções e 100% de ramos no JaCoCo, e o carrinho é o módulo com teste de mutação (PIT). Assim, a regressão deveria ser detectada pelos testes, que é o que este exercício quer medir.

Arquivo alterado: `src/main/java/br/com/ateliedigital/cart/service/CartService.java` (commit `8fd0b61`). A documentação da regra em [`carrinho.md`](carrinho.md) foi atualizada.

## 2. Como rodamos

```bash
cd Atelie-Digital
export MINIO_ACCESS_KEY=ci-minio-access MINIO_SECRET_KEY=ci-minio-secret \
  ABACATEPAY_TOKEN=ci-abacatepay-token \
  ABACATEPAY_WEBHOOK_SECRET=ci-abacatepay-webhook-secret-0123456789 \
  ABACATEPAY_WEBHOOK_SIGNING_KEY=ci-abacatepay-webhook-signing-key \
  MELHORENVIO_BASE_URL=https://sandbox.melhorenvio.com.br/api/v2/me \
  MELHORENVIO_TOKEN=dev-token MELHORENVIO_USER_AGENT="Atelie CI (ci@example.test)"
./mvnw -B -q clean verify
```

Usamos sempre `clean verify`: sem o `clean`, um arquivo antigo em `target/classes` (uma migration renomeada) derrubava o Flyway. Os resultados foram lidos de `target/surefire-reports/TEST-*.xml` e de `target/site/jacoco/jacoco.xml`, não só do código de saída do Maven.

**Linha de base.** A linha de base veio da branch `test/infra-redis-testcontainers` (commit `f061c1c`), e não da `develop` (`e9a8757`). Na `develop`, 141 testes de integração davam erro porque um `RedisMessageListenerContainer` novo exigia um Redis que as bases de teste não subiam; a branch `test/infra-redis-testcontainers` corrige isso só nos arquivos de teste.

**Como contamos os casos.** Contamos os elementos `<testcase>` dos XML do surefire, que é o mesmo total que o Maven mostra no console (`Tests run: 717`). O atributo `tests` do XML dá 710 nessa mesma rodada, porque o surefire conta a menos os testes `@Nested` com `@DisplayName` em `CartControllerTest` (28 casos, atributo 22) e `CartRequestsValidationTest` (30 casos, atributo 29). Nenhum dos 7 casos dessa diferença falhou, então a conclusão não muda: 6 de 710 dá 0,85%.

## 3. Resultados

### 3.1 Antes e depois

| Rodada | Commit | Código de produção | Testes | Casos | Falhas | Erros | % que falhou | JaCoCo (instr. / ramos) |
|---|---|---|---|---|---|---|---|---|
| 0. Linha de base | `f061c1c` | original | originais | 717 | 0 | 0 | 0,00% | 83,6% / 60,8% |
| 1. Regressão | `8fd0b61` | **regra nova** | originais | 717 | **6** | 0 | **0,84%** | não gerado (o `verify` parou nas falhas) |
| 2. Final | `f844544` | regra nova + correção do estouro | atualizados + novos | 730 | 0 | 0 | 0,00% | 83,7% / 60,9% |

O pacote `cart/service` ficou com 100% de instruções e 100% de ramos na rodada final, como na linha de base.

### 3.2 Quantos casos falharam

**Na rodada de regressão, 6 dos 717 casos falharam: 0,84% da suíte.** Nenhum deu erro de execução: todos foram falhas de asserção.

| Módulo | Casos | Falharam | % do módulo |
|---|---|---|---|
| accounts | 224 | 0 | 0,00% |
| **cart** | **149** | **6** | **4,03%** |
| orders | 107 | 0 | 0,00% |
| product | 101 | 0 | 0,00% |
| store | 58 | 0 | 0,00% |
| storage | 43 | 0 | 0,00% |
| outbox | 14 | 0 | 0,00% |
| review | 14 | 0 | 0,00% |
| observability | 5 | 0 | 0,00% |
| security | 1 | 0 | 0,00% |
| `AtelieDigitalApplicationTests` | 1 | 0 | 0,00% |
| **Total** | **717** | **6** | **0,84%** |

Por classe de teste do carrinho: `CartServiceTest` teve 5 de 41 casos falhando (12,2%) e `CartApiIntegrationTest` teve 1 de 7 (14,3%). As outras 9 classes do carrinho passaram. As falhas ficaram todas no módulo alterado: nenhum outro módulo depende da regra de adição ao carrinho.

### 3.3 Lista e classificação das falhas

Classificação: **(a)** o teste precisa ser atualizado porque a regra mudou; **(b)** defeito real introduzido pela alteração.

| # | Teste | Motivo da falha | Classe |
|---|---|---|---|
| 1 | `CartServiceTest > addItem > quantityPerItemLimitBoundaries [3]` (carrinho 0 + pedido 11, máx. 10) | Esperava `VioletedRule`; agora ajusta para 10. | (a) |
| 2 | `CartServiceTest > addItem > quantityPerItemLimitBoundaries [5]` (carrinho 9 + pedido 2) | Esperava `VioletedRule`; agora ajusta para 10. | (a) |
| 3 | `CartServiceTest > addItem > stockBoundaries [2]` (estoque 5, pedido 6) | Esperava `VioletedRule`; agora ajusta para 5. | (a) |
| 4 | `CartServiceTest > addItem > stockBoundaries [4]` (estoque 5, carrinho 3 + pedido 3) | Esperava `VioletedRule`; agora ajusta para 5. | (a) |
| 5 | `CartServiceTest > addItem > perItemLimitIsCheckedBeforeStock` (estoque 5, pedido 11) | Esperava a mensagem do limite por item; agora ajusta para 5. A ordem das checagens deixou de existir: o limite efetivo é o menor dos dois. | (a) |
| 6 | `CartApiIntegrationTest > addValidatesProductIntegrity` | `Status expected:<409> but was:<201>` ao pedir 3 com estoque 2. | (a) |

Resultado: **6 falhas do tipo (a) e 0 do tipo (b)**. Os casos-limite que continuaram válidos (pedido exatamente no limite, soma exatamente no limite, item já no limite, estoque zerado, limite de itens distintos) passaram sem mudança, o que mostra que a alteração não quebrou o resto da regra.

A suíte pegou a mudança nos dois níveis: no unitário (5 casos de valor-limite) e no de integração (o fluxo HTTP real com Redis e Postgres).

## 4. Correções

### 4.1 Testes atualizados (tipo a)

- `CartServiceTest.quantityPerItemLimitBoundaries`: a tabela passou a ter a **quantidade esperada** em vez de "aceito/recusado". Foi incluído o caso `limite - 1`.
- `CartServiceTest.stockBoundaries`: mesma troca, com os casos novos "estoque - 1 no carrinho" (cabe a última unidade), "item com todo o estoque" (recusa) e "estoque caiu abaixo do que está no carrinho" (recusa).
- `CartServiceTest.perItemLimitIsCheckedBeforeStock` virou `quantityIsAdjustedToTheSmallerLimit`: quando os dois limites estouram, a quantidade é o menor deles.
- `CartApiIntegrationTest.addValidatesProductIntegrity`: o pedido acima do estoque agora dá `201` com a quantidade ajustada, o pedido seguinte dá `409`, e o carrinho termina com 1 item de quantidade 2.

### 4.2 Testes novos (regra nova e valores-limite)

| Teste | Casos | O que verifica |
|---|---|---|
| `CartServiceTest.rejectionMessageNamesTheBindingLimit` | 4 | Item já no limite: mensagem do estoque quando estoque < máx.; do limite por item quando estoque = máx. (empate), máx. + 1 e folgado. |
| `CartServiceTest.adjustedQuantityIsSavedWithRefreshedSnapshot` | 1 | O que é gravado no Redis: quantidade ajustada, preço renovado e `added_at` mantido. |
| `CartServiceTest.hugeQuantityDoesNotOverflow` | 3 | Pedido de `Integer.MAX_VALUE` com 0, 1 e 9 no carrinho resulta em 10, sem estouro de inteiro. |
| `CartApiIntegrationTest.addAdjustsToPerItemLimit` | 1 | Pela API, com o limite real de 99: 98 + 5 dá 99 e o pedido seguinte dá `409 Quantity per item cannot exceed 99`. |

Com as linhas novas das tabelas parametrizadas, o `CartServiceTest` foi de 41 para 53 casos e o `CartApiIntegrationTest` de 7 para 8. A suíte foi de 717 para 730 casos.

### 4.3 Defeito encontrado (incidente INC-01)

O teste novo `hugeQuantityDoesNotOverflow` falhou contra a primeira versão da alteração (`8fd0b61`): com 1 e 9 unidades no carrinho, um pedido de `Integer.MAX_VALUE` resultou em quantidade **-2147483648** e **-2147483640** (evidência em `rodada-1b-estouro-de-inteiro.txt`). A soma `carrinho + pedido` estourava o `int` antes da comparação com o limite.

O defeito **não foi introduzido pela alteração**: o código original fazia a mesma soma e só recusava quando ela passava do limite, então um número negativo passava pelas duas checagens e era gravado. O `@Positive` do `AddCartItemRequest` não tem teto, então o caso é alcançável pela API. Nenhum teste da linha de base cobria esse caso, por isso ele não apareceu como falha na rodada 1. Corrigimos no commit `d0d6f81`: a quantidade pedida é comparada com o que ainda cabe (`limite - carrinho`), sem somar antes.

### 4.4 Teste de mutação do carrinho

Rodamos o PIT do carrinho (`./mvnw -B -q test-compile org.pitest:pitest-maven:mutationCoverage`) na versão final: **131 mutantes, 128 mortos e 1 por timeout, 2 sobreviventes: escore de 98,5%**. Um dos sobreviventes está na linha nova (`>=` trocado por `>` em `request.quantity() >= limit - currentQuantity`). Ele é **equivalente**: quando o pedido é exatamente o que falta, os dois ramos dão o mesmo valor (`limite` e `carrinho + pedido`). O outro sobrevivente (`CartMapper.subtotal`) não tem relação com esta alteração. Na entrega consolidada ele foi morto por um teste novo (`CartMapperTest.missingProductPriceYieldsZeroSubtotal`), e o `cart` fechou com 99,2% ([`RELATORIO_TESTES_ENTREGA_2.md`](RELATORIO_TESTES_ENTREGA_2.md)).

## 5. Resultado final

`./mvnw -B -q clean verify` na rodada 2: **730 casos, 0 falhas, 0 erros, 0 ignorados**. JaCoCo total de 83,7% de instruções e 60,9% de ramos, com `cart/service` em 100% / 100%. PIT do carrinho com escore de 98,5%.

## 6. Relatório de incidentes

| ID | Severidade | Descrição | Causa | Correção | Status |
|---|---|---|---|---|---|
| INC-01 | Média | Com uma variante já no carrinho, `POST /api/carts/items` com `quantity` perto de `Integer.MAX_VALUE` gravava quantidade negativa (ex.: -2147483648). | Soma `int` sem proteção contra estouro em `CartService.addItem`; o DTO só exige `@Positive`, sem teto. Já existia antes da alteração e não era coberto por teste. | Commit `d0d6f81`: compara o pedido com o que ainda cabe até o limite, sem somar antes. Testes `hugeQuantityDoesNotOverflow` (unitário, 3 casos). | Corrigido e verificado (rodada 2). |
| INC-02 | Baixa (esperado) | 6 casos falharam na rodada de regressão (seção 3.3). | Mudança intencional da regra; os testes descreviam a regra antiga. | Testes atualizados (seção 4.1). | Fechado. |
| INC-03 | Baixa (ambiente) | O atributo `tests` dos XML do surefire soma 710 enquanto há 717 `<testcase>` (e o Maven informa 717). | Contagem do surefire com classes `@Nested` + `@DisplayName` em `CartControllerTest` e `CartRequestsValidationTest`. | Nenhuma no código; os totais deste documento contam os `<testcase>`. | Registrado. |

## 7. Relatório de resumo de teste (esta rodada)

| Item | Valor |
|---|---|
| Objeto do teste | Regra de adição ao carrinho (`CartService.addItem`, `POST /api/carts/items`) e regressão do sistema inteiro |
| Período | 2026-12-08 |
| Ambiente | Java 25, Maven Wrapper, Docker 28.4.0 com Testcontainers (Postgres e Redis), variáveis do CI |
| Branch | `test/regressao-limite-quantidade-carrinho`, a partir de `test/infra-redis-testcontainers` (`f061c1c`) |
| Rodadas | 0 (linha de base), 1 (regressão), 1b (teste do estouro contra `8fd0b61`), 2 (final) |
| Casos executados | 717 na linha de base e na regressão; 730 no final |
| Falhas na regressão | **6 de 717 (0,84%)**; no módulo `cart`, 6 de 149 (4,03%) |
| Classificação | 6 do tipo (a), 0 do tipo (b) |
| Defeitos encontrados | 1 (INC-01, anterior à alteração, corrigido) |
| Testes criados ou atualizados | 4 métodos atualizados ou substituídos, 4 métodos novos (13 casos a mais) |
| Resultado final | 730 casos, 0 falhas, 0 erros; JaCoCo 83,7% / 60,9%; PIT do carrinho 98,5% |
| Critério de saída | Suíte verde com a regra nova coberta por valores-limite: **atingido** |

## 8. Lições aprendidas

- **Testes de valor-limite detectam mudança de regra com precisão.** As 5 falhas unitárias foram exatamente as linhas "limite + 1" das tabelas, e as linhas "no limite" continuaram passando. Isso mostrou o que mudou sem precisar ler o código.
- **Um teste de integração por regra basta para pegar a mudança no nível HTTP.** Ele falhou junto com os unitários e confirmou que a mudança chega à API.
- **Regressão verde não prova ausência de defeito.** O estouro de inteiro já existia e passava na linha de base; só apareceu quando escrevemos os testes da regra nova pensando nos extremos do tipo `int`. Vale incluir o valor máximo do tipo na seleção de valores-limite.
- **A porcentagem baixa (0,84%) reflete o isolamento do módulo.** Todas as falhas ficaram no `cart`. Os módulos `orders` e `product` não dependem da regra de adição ao carrinho, e a arquitetura em módulos (Spring Modulith) ajudou a conter o impacto.
- **Ler os XML, não só o código de saída.** O `verify` com falhas não gera o relatório do JaCoCo, e o total de casos difere entre o atributo `tests` e os `<testcase>`; foi preciso conferir na fonte.
