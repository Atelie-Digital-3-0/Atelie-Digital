# Teste de mutação do módulo de produto (`product`)

Este documento é a parte do **Plano de Teste** referente ao teste de mutação do módulo de produto (requisito 2.3 da 2ª entrega). Ele segue o formato de [`testes-unitarios-carrinho.md`](testes-unitarios-carrinho.md): ferramentas, operadores de mutação, escopo e exclusões, técnicas e critérios, seleção dos dados, resultados antes e depois, mutantes sobreviventes justificados e lições aprendidas.

O objetivo foi medir o **escore de mutação do módulo `product`**, levá-lo a pelo menos 80% sem deixar o do `cart` cair abaixo de 95%, e proteger o resultado com um limite mínimo no build.

## 1. Ferramentas

| Ferramenta | Uso |
|---|---|
| PIT (pitest-maven 1.30.2 + pitest-junit5-plugin 1.2.3) | Gera os mutantes, roda os testes contra cada um e calcula o escore. |
| JUnit 6 (Jupiter) | Execução dos testes. Usa `@Nested` para agrupar por operação. |
| Mockito | Dublês dos repositórios, do `StoreManagement`, do storage (MinIO), do outbox e da auditoria. |
| AssertJ | Asserções. |
| Spring MockMvc (standalone) | Rotas do `ProductController` sem subir o contexto Spring. |
| MapStruct (implementações geradas reais) | Os mapeadores não são mockados: os testes usam `ProductMapperImpl` e `ProductVariationMapperImpl`. |
| JaCoCo | Cobertura de instruções, ramos e linhas da suíte completa. |
| GitHub Actions | O step `Mutation testing (cart + product)` roda o PIT em todo PR e publica `target/pit-reports/`. |

## 2. Configuração do PIT

| Item | Valor | Motivo |
|---|---|---|
| `targetClasses` | `br.com.ateliedigital.cart.*`, `br.com.ateliedigital.product.*` | O `cart` já era medido; o `product` entra nesta entrega. |
| `targetTests` | os mesmos dois pacotes | Só os testes dos dois módulos são executados contra os mutantes. |
| `excludedTestClasses` | `*IntegrationTest`, `*JpaTest`, `br.com.ateliedigital.product.integration.*`, `br.com.ateliedigital.product.testsupport.*` | Esses testes precisam de Docker (Testcontainers com Postgres, MinIO ou Redis) ou são apoio a eles. O PIT roda só com testes unitários, sem Docker. |
| Classes de produção excluídas | nenhuma | Não foi preciso excluir DTOs, entidades ou mapeadores. As classes sem lógica geram poucos mutantes, e os mapeadores do MapStruct ganharam testes próprios. |
| `mutators` | `STRONGER` | Mantido o mesmo conjunto usado no `cart`. |
| `outputFormats` / `timestampedReports` | HTML + XML / `false` | Relatório fixo em `target/pit-reports/index.html` e `mutations.xml`. |
| `threads` | 4 | A execução com 4 threads leva cerca de 90 s (`test-compile` + PIT), contra 59 s do `cart` sozinho com 1 thread. Não foi preciso usar `withHistory`. |
| `mutationThreshold` | **93** | O escore medido de `cart` + `product` juntos é 96,9%. O limite fica 3 p.p. abaixo, arredondado para baixo, para barrar regressão sem quebrar por oscilação. |

O `mutationThreshold` do PIT vale para o escore **total** da execução, ou seja, `cart` + `product` juntos. Para conferir que o limite está ativo, rodamos com o valor temporário de 99. O build falhou com `Mutation score of 97 is below threshold of 99`.

Comando (o mesmo do CI):

```bash
./mvnw -B test-compile org.pitest:pitest-maven:mutationCoverage
```

### 2.1 Operadores de mutação (`STRONGER`)

Operadores que geraram mutantes na execução final. A contagem soma `cart` e `product`, 681 mutantes no total.

| Operador | O que altera | Mutantes | Exemplo no `product` |
|---|---|---|---|
| `RemoveConditional_EQUAL_IF` / `_EQUAL_ELSE` | troca uma comparação de igualdade (`==`, `!=`, `equals`, nulo) por `true` ou `false` | 164 + 164 | `if (accountId != null && favoriteRepository != null)` |
| `RemoveConditional_ORDER_IF` / `_ORDER_ELSE` | troca uma comparação de ordem (`<`, `>`…) por `true` ou `false` | 17 + 17 | `activeVariations.size() <= 1` |
| `ConditionalsBoundary` | `<` ↔ `<=`, `>` ↔ `>=` | 17 | `selectedImages.size() > MAX_IMAGES_PER_VARIATION` |
| `VoidMethodCall` | remove chamada sem retorno | 135 | `storeManagement.validateActiveStore(...)`, `variation.setProduct(...)` |
| `NullReturnVals` | troca o retorno por `null` | 104 | `ProductImageMapper.toResponse` |
| `EmptyObjectReturnVals` | troca o retorno por vazio (`""`, lista ou mapa vazio, `Optional.empty`) | 24 | `ProductAuditTrail.snapshot` → mapa vazio |
| `BooleanTrueReturnVals` / `BooleanFalseReturnVals` | troca o retorno booleano | 18 + 11 | `isStoreActive`, `indexEquals`, filtros em lambdas |
| `Math` | troca a operação aritmética (`+` ↔ `-`, `*` ↔ `/`) | 7 | `existingImages.size() + index` (ordem de exibição) |
| `PrimitiveReturns` | troca o retorno numérico por 0 | 2 | `cents`, `scaledInt` |
| `Increments` | troca `++` por `--` | 1 | laço do `reserve` (`locked.get(index++)`) |

## 3. Escopo dos testes

Os testes novos são todos unitários: não usam Docker, rede nem contexto Spring, e usam IDs fixos (`new UUID(0, n)`).

| Classe de teste | Casos | Classe testada | Como isola |
|---|---|---|---|
| `product.unit.service.ProductServiceRulesTest` (nova) | 54 | `ProductService` | Os repositórios são mocks que se comportam como **repositório em memória**: ids sequenciais, consultas `findActive*` que respeitam a exclusão lógica e `save` que grava no mapa. Os mapeadores e o `ProductImageMapper` são reais. O storage mockado devolve a chave `prefixo/arquivo`. |
| `product.unit.orders.ProductOrdersAdapterTest` (nova) | 22 | `ProductOrdersAdapter` | Um `JdbcTemplate` roteirizado (subclasse) responde cada consulta pelo trecho de SQL e registra os `update`. O `ResultSet` é um mock que lê de um `Map`. |
| `product.unit.mapper.ProductMappersTest` (nova) | 15 | `ProductMapperImpl`, `ProductVariationMapperImpl`, `ProductMapper.linkVariations`, `ProductImageMapper` | Implementações geradas pelo MapStruct, sem Spring. |
| `product.unit.audit.ProductAuditTrailTest` (nova) | 7 | `ProductAuditTrail` | `AuditManagement` mockado, com `ArgumentCaptor` dos `AuditChange`. |
| `product.unit.controller.ProductControllerRoutesTest` (nova) | 9 | `ProductController` | MockMvc standalone com `ProductService` e `AccountManagement` mockados. |
| `product.unit.service.ReviewServiceTest` (ampliada) | +5 (14 → 19) | `ReviewService` | Mesmos mocks da classe existente. |
| `product.unit.review.NoOpPurchaseValidationAdapterTest` (nova) | 1 | `NoOpPurchaseValidationAdapter` | Sem dependências. |
| **Total** | **113** | | |

O comportamento com banco real (locks `for update`, SQL do Postgres, MinIO) continua coberto pelos testes de integração existentes (`ProductOrdersAdapterJpaTest`, `StockAuditIntegrationTest`, `ProductImageStorageIntegrationTest`, `FavoriteAndReviewIntegrationTest`), que rodam no `./mvnw verify`, mas ficam fora do PIT.

## 4. Técnicas, critérios e seleção dos dados

### 4.1 Particionamento em classes de equivalência

**Critério:** cada entrada tem ao menos um caso por classe válida e inválida.

| Entrada | Classes válidas | Classes inválidas | Onde |
|---|---|---|---|
| Lista de imagens no cadastro | `null`; vazia; com `imageIndexes`; sem `imageIndexes` (vai para a principal) | índices sem arquivos | `ProductServiceRulesTest.CreateProduct` |
| `imageIndexes` de uma variação | `null`; `[]`; lista de índices válidos | índice negativo, fora do array, repetido, arquivo sem dono | idem |
| SKU | novo; igual ao atual (update); `null`; em branco | já cadastrado (inclusive excluído) | `CreateProduct`, `UpdateVariation`, `AddVariation` |
| `primary` na atualização | `true` (troca a principal); `null` (mantém); `false` em variação comum | `false` na única principal | `UpdateVariation` |
| Arquivos de troca de imagem | `null`; só vazios ou nulos (nada muda); válidos misturados com vazios | mais de 6 | `UpdateVariation.ReplaceImages` |
| Chave do objeto no storage | preenchida (vai para o outbox) | `null` ou em branco (não gera evento) | `ReplaceImages`, `DeleteVariation` |
| Conta para `is_favorite` | anônimo (`null`); autenticado com conta; autenticado sem conta concluída; serviço/controller sem repositório de favoritos | — | `GetProductById`, `SearchAndFavorites`, `ProductControllerRoutesTest` |
| Status da reserva de estoque | inexistente, `RESERVED`, `CONFIRMED`, `RELEASED` | — | `ProductOrdersAdapterTest` (`reserve`, `confirm`, `release`) |
| Item de reserva | completo, com quantidade ≥ 1 | item `null`, sem produto, sem variação, quantidade ≤ 0 | `ProductOrdersAdapterTest.Reserve` |
| Autor da avaliação | com foto; sem foto; desconhecido | — | `ReviewServiceTest` |

### 4.2 Análise de valor-limite

**Critério:** testar o valor no limite e logo depois dele.

| Regra | Valores testados |
|---|---|
| Máximo de 6 imagens por variação (troca) | 6 (aceito) e 7 (recusado, sem apagar as atuais) |
| Variações ativas para excluir uma | 1 (recusado) e 2 (aceito) |
| Índice da imagem | -1 e `tamanho` (inválidos); `tamanho - 1` (válido) |
| Preço máximo na busca | `0` (aceito) e `-0.01` (recusado) |
| Estoque × quantidade na reserva | estoque = quantidade (aceito); estoque = quantidade - 1 (recusado) |
| Quantidade do item reservado | 0 e -1 (inválidos); 1 (válido); `Integer.MAX_VALUE + 1` na soma (estouro, `ArithmeticException`) |
| Conversão de unidades do snapshot | `0.3505 kg` → 351 g e `10.05 cm` → 101 mm (arredondamento HALF_UP); `15.04 cm` → 150 mm; preço `10.005` (fração de centavo, recusado) |
| Escala do preço auditado | `10` × `10.00` (iguais, sem log); `10.005` → `10.01` |
| Ordem de exibição | duas imagens existentes (0, 1) → as novas recebem 2 e 3; ordem `null` é renumerada |

### 4.3 Tabela de decisão

Validação de `imageIndexes` no cadastro (`ProductServiceRulesTest.CreateProduct.invalidImageAssignments`). Em todos os casos inválidos, nada é salvo e nada é enviado ao storage:

| Há arquivos? | Índice dentro do array? | Índice repetido? | Todo arquivo tem dono? | Resultado |
|---|---|---|---|---|
| não | — | — | — | recusa: índices sem arquivos |
| sim | não (-1 ou `tamanho`) | — | — | recusa: índice fora do array |
| sim | sim | sim | — | recusa: imagem atribuída a duas variações |
| sim | sim | não | não | recusa: arquivo sem variação |
| sim | sim | não | sim | aceita e distribui na ordem pedida |

Nome exibido da variação na avaliação (`ReviewServiceTest.shouldBuildVariantNameIgnoringBlankAttributesAndFallingBackToSku`):

| Cor preenchida | Tamanho preenchido | SKU preenchido | Nome |
|---|---|---|---|
| não (em branco) | sim | — | tamanho (`G`) |
| sim | não (vazio) | — | cor (`Azul`) |
| sim | sim | — | `Azul / M` (caso já existente) |
| não | não | sim | SKU |
| não | não | não (nulo ou em branco) | `Padrão` |

Reserva de estoque (`ProductOrdersAdapterTest`): estado atual × itens iguais/diferentes → idempotente (`RESERVED` com os mesmos itens), conflito (`RESERVED` com itens diferentes ou `CONFIRMED`) ou reserva nova (sem estado).

### 4.4 Cobertura (caixa-branca) e mutação

**Critério:** cada mutante sobrevivente ou sem cobertura da linha de base foi analisado. Ele ganhou um caso que verifica o **efeito** (resposta, entidade gravada, arquivo enviado, evento do outbox, interação com `verify`/`ArgumentCaptor`) ou foi classificado como equivalente ou inalcançável (seção 6). Asserções que só verificam a ausência de exceção não matam mutantes, por isso os casos conferem o estado depois da chamada.

### 4.5 Seleção dos dados

- IDs fixos e legíveis (`new UUID(0, 0x91)` para o produto, `0xA1` para o artesão); os ids criados pelo "repositório em memória" seguem uma sequência a partir de `0x1000`.
- Nomes de arquivos `img0.png`, `img1.png`… para que a ordem dos envios apareça nas chaves conferidas.
- Para matar mutantes de "chamada removida" que o mapper mascararia, o `save` do produto devolve **outra instância** (como um `merge` do JPA). Assim, só o `variation.setProduct(savedProduct)` do serviço faz a asserção passar.
- Os valores de conversão (`0.3505`, `10.05`, `15.04`) foram escolhidos para cair em empates e quase empates do arredondamento.

## 5. Resultados

Execução local em 08/12/2026, JDK 25, branch `test/mutacao-produto`. Os resumos estão em [`evidencias/mutacao/`](evidencias/mutacao/):

- `pit-cart-antes.txt`: PIT com a configuração original, só `cart`, na base `f061c1c`.
- `pit-produto-antes.txt`: configuração nova (`cart` + `product`), ainda sem os testes novos (commit `65b4646`).
- `pit-produto-depois.txt`: configuração final, com o limite ativo.

### 5.1 Escore por módulo

| Módulo | Momento | Gerados | Mortos | Sobreviventes | Sem cobertura | **Escore** | Test strength | Cobertura de linhas (PIT) |
|---|---|---|---|---|---|---|---|---|
| `product` | antes | 561 | 203 | 87 | 271 | **36,2%** | 70,0% | 482/887 (54,3%) |
| `product` | depois | 561 | 541 | 9 | 11 | **96,4%** | 98,4% | 860/887 (97,0%) |
| `cart` | antes (config. original) | 120 | 119 (1 por *timeout*) | 1 | 0 | **99,2%** | 99,2% | 176/176 (100%) |
| `cart` | depois | 120 | 119 (1 por *timeout*) | 1 | 0 | **99,2%** | 99,2% | 176/176 (100%) |
| **Total** | depois | 681 | 660 | 10 | 11 | **96,9%** | 98,5% | — |

Escore = mortos ÷ gerados. *Test strength* = mortos ÷ (gerados − sem cobertura). O `cart` não mudou: o único sobrevivente dele (`CartMapper.subtotal`, linha 51) já existia na linha de base.

> **Resultado consolidado (branch `test/entrega-2-qualidade`, commit `8e16da0`, 09/12/2026).** Depois da junção com as frentes A e C, o PIT dá **`product` 98,0%** (561 gerados, 550 mortos, 9 sobreviventes equivalentes, 2 sem cobertura inalcançáveis) e **`cart` 99,2%** (131 gerados, 130 mortos, 1 sobrevivente equivalente). Os 9 mutantes sem cobertura de `FavoriteController` e `ReviewController` foram mortos pelos testes de API da frente C. O sobrevivente `CartMapper.subtotal:51` não era equivalente (ramo `unitPrice == null`) e foi morto pelo teste `CartMapperTest.missingProductPriceYieldsZeroSubtotal`. Os 11 mutantes novos do `cart` vêm da alteração da frente A; um deles é equivalente. Evidência: [`evidencias/final/pit-final.txt`](evidencias/final/pit-final.txt). Relatório consolidado: [`RELATORIO_TESTES_ENTREGA_2.md`](RELATORIO_TESTES_ENTREGA_2.md).

### 5.2 Antes e depois por classe do `product`

| Classe | Gerados | Antes: mortos / sobrev. / sem cob. | Antes | Depois: mortos / sobrev. / sem cob. | Depois |
|---|---|---|---|---|---|
| `service.ProductService` | 258 | 105 / 51 / 102 | 40,7% | 251 / 5 / 2 | **97,3%** |
| `integration.orders.ProductOrdersAdapter` | 85 | 0 / 0 / 85 | 0,0% | 83 / 2 / 0 | **97,6%** |
| `review.service.ReviewService` | 59 | 44 / 8 / 7 | 74,6% | 58 / 1 / 0 | **98,3%** |
| `mapper.ProductVariationMapperImpl` | 50 | 8 / 16 / 26 | 16,0% | 50 / 0 / 0 | **100%** |
| `controller.ProductController` | 28 | 12 / 5 / 11 | 42,9% | 27 / 1 / 0 | **96,4%** |
| `mapper.ProductMapperImpl` | 23 | 4 / 4 / 15 | 17,4% | 23 / 0 / 0 | **100%** |
| `ProductManagement` | 14 | 14 / 0 / 0 | 100% | 14 / 0 / 0 | 100% |
| `audit.ProductAuditTrail` | 11 | 0 / 0 / 11 | 0,0% | 11 / 0 / 0 | **100%** |
| `favorite.service.FavoriteService` | 10 | 10 / 0 / 0 | 100% | 10 / 0 / 0 | 100% |
| `review.dto.ReviewRequests` | 6 | 6 / 0 / 0 | 100% | 6 / 0 / 0 | 100% |
| `review.controller.ReviewController` | 5 | 0 / 0 / 5 | 0,0% | 0 / 0 / 5 | 0,0% |
| `favorite.controller.FavoriteController` | 4 | 0 / 0 / 4 | 0,0% | 0 / 0 / 4 | 0,0% |
| `mapper.ProductMapper` (`linkVariations`) | 4 | 0 / 3 / 1 | 0,0% | 4 / 0 / 0 | **100%** |
| `mapper.ProductImageMapper` | 3 | 0 / 0 / 3 | 0,0% | 3 / 0 / 0 | **100%** |
| `review.port.NoOpPurchaseValidationAdapter` | 1 | 0 / 0 / 1 | 0,0% | 1 / 0 / 0 | **100%** |
| **Total `product`** | **561** | **203 / 87 / 271** | **36,2%** | **541 / 9 / 11** | **96,4%** |

### 5.3 Suíte completa e cobertura (JaCoCo)

`./mvnw -B -q clean verify` (Docker ativo):

| Métrica | Antes (`f061c1c`) | Depois |
|---|---|---|
| Casos de teste | 717, 0 falhas | **830**, 0 falhas, 0 erros (+113) |
| JaCoCo total: instruções / ramos | 83,6% / 60,8% | **86,1% / 66,3%** |
| JaCoCo `product`: instruções / ramos | 83,4% / 58,4% | **99,3% / 99,1%** |
| `product.service`: instruções / ramos | 66,8% / 45,2% | **99,4% / 98,8%** |
| `product.mapper`: instruções / ramos | 83,8% / 54,3% | **100% / 100%** |
| `product.integration.orders`: instruções / ramos | 93,7% / 69,4% | **99,9% / 98,6%** |
| `product.review.service`: instruções / ramos | 95,5% / 79,4% | **100% / 100%** |
| `product.controller`: instruções / ramos | 80,3% / 87,5% | **100% / 100%** |
| `product.audit`: instruções / ramos | 97,8% / 66,7% | **100% / 100%** |

Os números "antes" do JaCoCo vêm de um `clean verify` no commit `f061c1c`, rodado em uma *worktree* separada. O JaCoCo mede a suíte inteira, incluindo os testes de integração. Por isso, a cobertura dele no `product` antes da mudança (83%) é bem maior que a cobertura de linhas do PIT (54%), que usa só os testes unitários.

## 6. Mutantes que ficaram

### 6.1 Sobreviventes equivalentes (9)

Nenhum muda o comportamento observável. Por isso, nenhum teste consegue matá-los.

| # | Local | Mutação | Por que é equivalente |
|---|---|---|---|
| 1 | `ProductController.uploadImage`, linha 261 | devolve `null` em vez de `ResponseEntity.ok().build()` | Para um retorno `ResponseEntity<Void>` nulo, o Spring MVC marca a requisição como tratada e responde 200 sem corpo, igual ao original. |
| 2 | `ProductOrdersAdapter.release`, linha 122 | remove `if (checkoutId == null) throw` | A chamada seguinte, `reservationState(null, …)`, lança a mesma `IllegalArgumentException("Checkout is required")`. |
| 3 | `ProductOrdersAdapter.reservationState`, linha 161 | `lock` sempre `true` | Todos os chamadores passam `lock = true`. O ramo sem `for update` não é usado (o caso `false` foi morto pela asserção do SQL). |
| 4 | `ReviewService.listReviews`, linha 110 | `total == 0` sempre falso | Com lista vazia, `average()` vira `orElse(0.0)` e o arredondamento devolve o mesmo `0.0`. |
| 5 | `ProductService.replaceImagesIfProvided`, linha 416 | remove o teste `isEmpty()` da lista | Uma lista vazia passa pelo filtro, fica vazia e sai no `return` da linha 423, sem nenhum efeito. |
| 6 | `ProductService.validateSku(sku, id)`, linha 757 | `sku != null` sempre verdadeiro | O único chamador (`updateVariation`) só chama com `request.sku() != null`. |
| 7 | `ProductService.normalizeImageDisplayOrders`, linha 886 | sempre regrava a ordem | Grava o mesmo valor que a imagem já tinha. |
| 8–9 | `ProductService.indexEquals`, linha 897 (2 mutantes) | o método passa a devolver sempre `false` | Mesmo efeito do item 7: a ordem é regravada com o valor que já tinha. |

### 6.2 Sem cobertura (11)

| Local | Mutantes | Justificativa |
|---|---|---|
| `FavoriteController` e `ReviewController` | 4 + 5 | Esses controllers só são exercitados pelo `FavoriteAndReviewIntegrationTest`, que precisa de Docker e fica fora do PIT. Os testes de controller deles (MockMvc) são escopo da frente de testes de API (`FavoriteControllerTest`, `ReviewControllerTest`) e não foram duplicados aqui. Como `targetTests` inclui `br.com.ateliedigital.product.*`, o PIT passa a usá-los assim que existirem. |
| `ProductService.createProduct`, linha 195 (`orElseThrow` da variação principal) | 1 | Inalcançável: `validatePrimaryVariation` já garante exatamente uma variação principal antes desse ponto. |
| `ProductService.deleteVariation`, linha 524 (`orElseThrow` da próxima principal) | 1 | Inalcançável: a regra "pelo menos duas variações ativas", checada antes, garante que existe outra candidata. |

Sem contar os 9 equivalentes, os 2 inalcançáveis e os 9 dos controllers de outra frente, o `product` mata **541 de 541** mutantes (100%).

## 7. Relatório de resultados parciais

### Problemas encontrados e correções

| Problema | Correção |
|---|---|
| Ao ampliar o PIT para o `product`, o escore inicial foi de 36,2%. Metade dos mutantes (271) não tinha nenhum teste unitário passando pela linha: o `ProductOrdersAdapter` e a `ProductAuditTrail` só eram exercitados por testes de integração. | Criados testes unitários para os dois, sem banco: `JdbcTemplate` roteirizado e `AuditManagement` mockado. |
| 51 mutantes sobreviviam no `ProductService` apesar de 1.113 linhas de teste. Os testes existentes mockavam os mapeadores e verificavam pouco o efeito: a distribuição de imagens por `imageIndexes`, a ordem de exibição, a limpeza no storage, o `storeId` do produto criado e o vínculo variação → produto salvo não eram conferidos. | `ProductServiceRulesTest` com "repositório em memória" e mapeadores reais. As asserções olham as entidades gravadas, as chaves enviadas ao storage e os eventos do outbox. |
| Os mapeadores do MapStruct (`*MapperImpl`) tinham 16–17% de escore: o comportamento de PATCH (nulo preserva o valor atual) não era testado campo a campo. | `ProductMappersTest` cobre todos os campos, nulos, requisição nula e o `@AfterMapping`. |
| Mutantes que removiam a checagem de dono no upload legado e na exclusão em lote sobreviviam, porque o método interno também checa o dono. | Testes que verificam que nada é consultado antes da checagem (`verifyNoInteractions`). |
| `PageImpl` sem `Pageable` não serializa com o Jackson 3 no MockMvc standalone (erro 500). | Os testes usam `PageImpl` com `PageRequest`. |

**Nenhum defeito foi encontrado no código de produção do `product`.** Os dois `orElseThrow` inalcançáveis não são defeito: são proteções redundantes.

### Lições aprendidas

- Cobertura de linha alta não garante testes fortes. O `ProductService` tinha 68% de linhas cobertas (JaCoCo, com integração) e só 40,7% de escore de mutação. Os mutantes de "chamada removida" (`setStoreId`, `setProduct`, `validateActiveStore`) mostraram efeitos que nenhum teste conferia.
- Mockar o mapeador esconde mutantes. Quando o mapper devolve um objeto pronto, o serviço pode deixar de chamar setters sem que o teste perceba. Usar o MapStruct real e um `save` que devolve outra instância tornou esses efeitos visíveis.
- Um mock com comportamento de repositório em memória (`thenAnswer` sobre um `Map`) deixa os testes curtos e verifica o estado final, em vez de uma sequência de `verify`.
- Para código JDBC, uma subclasse roteirizada do `JdbcTemplate` permite testar a lógica (validação, agregação, idempotência, conversão de unidades) sem banco. O SQL e os locks continuam nos testes de integração.
- Analisar cada sobrevivente ajuda a revisar o código: várias checagens (`sku != null`, `lock`, `total == 0`) são redundantes. Elas não são bugs, mas mostram onde o código pode ser simplificado.
