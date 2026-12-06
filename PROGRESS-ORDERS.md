# Progresso do módulo Orders

Fonte principal de requisitos: `SPEC-ORDERS.md`. O código e os testes prevalecem sobre este registro.

## Concluído e validado

- Histórico de Checkout e Payment, constraints e migration V7, com testes de persistência.
- Cálculo de comissão e split por loja, normalização de itens e regras básicas de ciclo de vida de Checkout e Payment.
- Hash canônico de composição de itens e endereço para vincular cotações sem depender da opção de frete selecionada.
- Cotações de frete persistidas com migration V10, vinculadas a cliente, loja, endereço, composição, serviço e prazo; seleção desatualizada é rejeitada pelo domínio.
- Adaptador de criação PIX AbacatePay v2, com testes de contrato HTTP local. O uso comercial depende de validação da conta.
- Grafo JPA de Order, OrderItem, Shipment e PaymentSplit, com migration V8 e teste PostgreSQL. Transições básicas de Order e Shipment cobertas por testes de unidade.
- Contratos `ProductCatalog` e `StockReservations` ligados ao módulo Product real por um adapter PostgreSQL transacional; o antigo adapter em memória foi removido de produção.
- Repositórios Spring Data de Order, Payment e Shipment com consultas por checkout validadas em PostgreSQL.
- `CheckoutCatalogService` agrupa produtos por loja, consulta preço e disponibilidade atuais e rejeita SKU inválido, produto inativo e dados logísticos inconsistentes.
- `ShippingGateway` e `MelhorEnvioShippingGateway` cotam produtos por origem/destino, convertem unidades e usam `custom_price`, com snapshot do retorno da transportadora.
- `SubAccountGateway` e adapter HTTP AbacatePay v2 para criar e consultar subcontas. As respostas são validadas por ambiente, documento, ID externo e saldos.
- Entidade `SubAccount` e migration V9 com vínculo único por Store, correlação única, ID remoto único e estado local de provisionamento.
- `StorePaymentAccounts` expõe somente o ID remoto de subcontas ACTIVE e impede split para lojas sem subconta válida.
- T1 do checkout persiste Checkout, Payment CREATING, uma Order e Shipment por loja, OrderItems e PaymentSplits com snapshots financeiros; valida cotação persistida, subconta ativa e reserva de estoque. Replay sequencial e concorrente pela mesma chave reutiliza o mesmo checkout; falha de constraint compensa a reserva do adapter temporário.
- T2 do checkout chama PaymentGateway fora da transação local, valida o PIX e persiste ID, código, prazo e estado PENDING. Replay não faz nova chamada. Rejeição definitiva cancela grafo e libera reserva; retorno ambíguo mantém estoque e exige reconciliação.
- `CheckoutOperations` liga T1/T2, verifica titularidade do endereço via contrato de accounts e consulta checkout/pagamento por cliente. `CheckoutApiController` expõe POST e GET autenticados, com 201/200/202 conforme criação/replay/estado incerto. Beans são habilitados somente com `atelie.orders.enabled=true` e exigem credenciais, tarifa PIX configurada e adapter real de products em produção.
- Cotação de frete por loja usa os endereços cadastrados do cliente e da Store, consulta Melhor Envio fora de transação longa, persiste opções vinculadas ao hash de composição e devolve IDs para seleção no checkout. `POST /api/orders/checkouts/quotes` exige cliente autenticado. O hash da composição funciona antes de haver seleção de frete.
- Consulta PIX corrigida conforme a documentação oficial: `GET /transparents/check?id=...` devolve ID, status e validade, em contrato `PaymentGateway.Observation` distinto da resposta completa de criação.
- `PaymentSettlementService` consulta o estado remoto fora da transação, depois bloqueia Checkout e reconcilia Payment, Orders e reserva. `PAID` confirma uma vez; `EXPIRED` remoto cancela e libera; `PENDING` mesmo após prazo local mantém reserva. Pagamento tardio após cancelamento preserva o fato financeiro e sinaliza reconciliação manual, sem reativar estoque/pedidos. Tarifa efetiva ausente permanece nula.
- Webhook `transparent.completed` verifica secret em tempo constante e HMAC-SHA256 do corpo bruto, versão, ambiente, método PIX, ID e valor. Migration V11 persiste somente ID, hash e referência da cobrança, com unicidade no PostgreSQL. Duplicatas processadas não repetem efeitos. O endpoint público é limitado à rota do webhook e só fica ativo com a configuração explícita de orders. A tarifa efetiva do webhook é persistida após conciliação remota; divergência acima da estimada marca o Checkout para análise.
- Cancelamento manual autenticado bloqueia Checkout, registra CANCEL_REQUESTED e consulta o PIX remoto fora da transação. Reserva permanece enquanto o provedor retornar PENDING, e só é liberada em estado remoto terminal. Repetição é idempotente; cliente de outro checkout recebe 404 e checkout pago gera conflito 409. Endpoint `POST /api/orders/checkouts/{id}/cancel` retorna 202 quando ainda aguarda confirmação.
- Webhooks que chegam antes da resposta PIX permanecem pendentes; `recoverPending(limit)` relê cobranças ligadas posteriormente e concilia sem armazenar payload pessoal. Migration V12 adiciona valor/tarifa minimizados à evidência para recuperar o histórico financeiro. O agendamento Quartz dessa rotina ainda falta.
- Após T2, a expiração PIX é publicada fora da transação em mensagem JSON persistente com TTL até o prazo efetivo; publisher confirms e `mandatory` detectam falha/rota ausente. Exchanges e filas duráveis com DLX levam a mensagem à fila de processamento. Falha na publicação preserva PIX PENDING e replay não cria cobrança nova; Quartz ainda deve recuperar pelo banco.
- Consumidor RabbitMQ usa ack manual após conciliação bem-sucedida ou republicação confirmada. Entrega prematura é adiada até o prazo original; PENDING tem retries controlados de 30s, 2min e 5min; tentativas esgotadas e mensagens inválidas vão para DLQ sem requeue infinito. Conciliação e locks no banco tornam entregas duplicadas idempotentes.
- Quartz executa a cada 60 segundos uma varredura limitada de pagamentos vencidos ou de criação incerta e recupera webhooks pendentes. O estado remoto é consultado fora da transação; a liquidação bloqueia Checkout no PostgreSQL. Isso recupera pagamentos cujo evento de expiração não foi publicado, sem agendar a mesma expiração no Quartz.
- `SubAccountService` verifica a titularidade da Store pelo contrato `StoreOwnership`, usa nome/CPF da Account autenticada, grava REQUESTED antes do HTTP, vincula a resposta validada e não repete criação em replays ou resultado incerto. POST/GET autenticados em `/api/accounts/stores/{storeId}/subaccount`; beans habilitados apenas por `atelie.accounts.subaccounts.enabled=true` e credenciais próprias. Um resultado remoto incerto fica UNKNOWN para análise; ainda falta reconciliação com listagem por `externalId`.
- Saques de subconta: contrato oficial `POST /v2/sub-accounts/withdraw`, mínimo 100 centavos, destino fixo no CPF/CNPJ da subconta, `platformFee` descontada do valor e `externalId` idempotente para mesmo valor. Gateway HTTP valida ID, correlação, ambiente, valor e tarifa. Migration V13 e entidade Withdrawal persistem valor bruto, tarifa, líquido e estados. Serviço autentica proprietário, confere documento e saldo remoto, reserva solicitações pendentes sob lock de subconta e emite POST após commit. Replay local e timeout não geram novo saque. POST/GET autenticados em `/api/accounts/stores/{storeId}/withdrawals`. A listagem de saques da conta central exclui saques de subcontas; UNKNOWN continua reservado para revisão, sem repetição automática.
- Reconciliação de subcontas UNKNOWN usa `GET /v2/sub-accounts/list?externalId=...`, paginação e validação de correlação, CPF, ambiente e ID remoto antes de ativar sob lock. Job Quartz separado no módulo accounts executa varredura limitada a cada 60 segundos.
- Leitura de pedidos em `GET /api/orders` e `GET /api/orders/{id}` usa consultas filtradas no banco pelo cliente autenticado ou pela Store do vendedor; DTO omite comissão, dados de outras lojas e dados pessoais. Página limitada a 100 registros. `OrderReadServiceTest` teve RED por serviço ausente e GREEN após implementação; `OrderGraphJpaTest` validou filtros em PostgreSQL real.
- Saques de subcontas agora recebem `transfer.completed` e `transfer.failed` no endpoint `/api/accounts/webhooks/abacatepay/withdrawals`, com secret e HMAC sobre bytes brutos, deduplicação por ID, ambiente, método PIX, valor e correlação. V14 guarda evidência financeira mínima, e um job Quartz recupera eventos ainda não processados. O `externalId` remoto é derivado por SHA-256 de Store e Idempotency-Key; a mesma chave pode ser usada em lojas distintas sem colisão. Histórico de saques é paginado. RED/GREEN de `WithdrawalWebhookTest`; `WithdrawalEventJpaTest` e `WithdrawalEndpointSecurityTest` passaram. Suíte completa com perfil `test`: 366 testes, zero falhas e erros.
- Consulta de Shipment em `GET /api/orders/{id}/shipment` exige visibilidade do pedido antes de ler o frete e retorna somente estado e valores. RED/GREEN de `ShipmentViewServiceTest`, mais regressão JPA. Contratação, impressão e rastreio continuam pendentes. `docs/orders-implementation-review.md` registra operação local, requisitos de produção, bloqueios logísticos e auditoria individual A01–A23.
- O serviço de saques passou a respeitar localmente o intervalo de 30 segundos por subconta documentado pelo provedor; RED/GREEN de `WithdrawalServiceTest`. A suíte completa após esse ajuste passou com 368 testes, zero falhas e erros. `WithdrawalConcurrencyJpaTest` confirmou no PostgreSQL real que duas solicitações concorrentes para a mesma subconta resultam em um único POST financeiro.
- A reconciliação de subcontas UNKNOWN agora confere explicitamente o ambiente retornado pelo gateway antes de vincular a Store. `SubAccountReconciliationTest` teve RED de compilação pela nova exigência de ambiente e GREEN após injetar a configuração; o adapter HTTP também rejeita respostas de ambiente divergente.
- Suíte completa após a proteção de ambiente e o teste de concorrência: `./mvnw test -q -Dspring.profiles.active=test`, 370 testes, zero falhas, zero erros e zero ignorados.
- `RabbitPaymentExpirationConsumerIntegrationTest` usa RabbitMQ real via Testcontainers: confirmação remove a mensagem após ack, mensagem inválida recebe nack e chega à DLQ, e uma entrega sem ack é redeliverada após fechar o canal. O teste passou isoladamente; ainda faltam concorrência multi-instância e fluxo completo PostgreSQL + broker + HTTP.
- Suíte completa após o teste de RabbitMQ real: `./mvnw test -q -Dspring.profiles.active=test`, 371 testes, zero falhas, zero erros e zero ignorados.
- Revisão arquitetural final registrada em `docs/orders-implementation-review.md`: separação dos serviços e transações verificada; riscos abertos de paginação/backoff de reconciliação, timeouts HTTP configuráveis, ausência de fluxo integrado único e dependências de Products/Outbox/logística fiscal descritos sem declarar prontidão de produção.

## Em andamento

- `CheckoutController`, `CheckoutService`, `OrderService`, `PaymentService` e `ShipmentService` são esqueletos preexistentes de outro trabalho e permanecem intactos. O fluxo funcional usa `CheckoutApiController` e serviços próprios.

## Pendente

- UNKNOWN sem webhook permanece reservado para análise operacional. Os endpoints de consulta de saques da conta central documentadamente excluem subcontas; nenhuma repetição automática do POST foi adicionada.
- Integração definitiva com products e reserva transacional persistente, sob responsabilidade do módulo products.
- Contratação de etiquetas e rastreamento no Melhor Envio.
- O carrinho do Melhor Envio exige documentos/contatos, dados fiscais e volumes que os snapshots atuais não preservam integralmente; a compra não foi exposta para evitar request incompleto ou duplicidade financeira. A especificação de múltiplos volumes e a política de divergência estão registradas em `docs/orders-implementation-review.md`.
- Fluxo HTTP integrado com provedores simulados, teste de ack/nack no RabbitMQ real e segurança das rotas adicionais.
- Documentação operacional e verificação final dos critérios A01–A23.

## Decisões e dependências

- Branch atual: `feature/orders`. Não houve push nesta retomada.
- O módulo products ainda não existe no repositório. O trabalho de orders prossegue em incrementos independentes.
- O adapter em memória usa três produtos determinísticos de duas lojas, inclusive SKU e produto inativo. A concorrência é protegida por sincronização local. Ele não substitui a reserva transacional em PostgreSQL. Contratos para a implementação definitiva estão em `docs/orders-products-integration.md`.
- A documentação oficial do Melhor Envio exige cotação por origem/destino e produtos ou volumes. O carrinho usa a cotação anterior e pode exigir uma etiqueta por volume em algumas transportadoras.
- A cotação HTTP usa `POST /api/v2/me/shipment/calculate`, converte milímetros/gramas/centavos em centímetros/quilogramas/reais e usa `custom_price`. A autenticação e o User-Agent são configurados no `RestClient` injetado.
- A integração de criação PIX já usa o contrato v2 documentado. Cancelamento, busca por correlação, habilitação de split e tarifas contratuais ainda exigem validação antes das operações correspondentes.
- A API de subcontas AbacatePay é idempotente por CPF/CNPJ, mas uma subconta existente pode retornar outro `externalId`; o adapter rejeita esse conflito para evitar vincular a subconta a outra Store. A habilitação comercial da conta ainda precisa ser verificada.
- Nenhum arquivo do módulo Outbox foi alterado.
- Fontes oficiais verificadas nesta retomada: https://docs.abacatepay.com/pages/sub-accounts/withdraw , https://docs.abacatepay.com/pages/sub-accounts/list , https://docs.abacatepay.com/pages/dinheiro/subcontas-e-split . Saques de subcontas só existem em produção; a suíte usa HTTP simulado, sem operação financeira real.
- Arquivos staged e unstaged anteriores à retomada foram identificados. Esqueletos de serviços, controllers e repositórios continuam como trabalho preexistente em aberto.

## Testes e TDD

- Retomada de 27/11: RED de `WithdrawalContractTest`, `WithdrawalTest`, `SubAccountLookupTest` e `SubAccountReconciliationTest` por contratos/classes ausentes; GREEN após implementação. `WithdrawalServiceTest` cobre replay, timeout e reserva local. `WithdrawalJpaTest` passou com PostgreSQL real e V13. Suíte completa com `-Dspring.profiles.active=test`: 359 testes, zero falhas e zero erros. A primeira execução encontrou conexão RabbitMQ antes do startup completo; o teste passou após aguardar o log do broker. Execução sem perfil falha na configuração preexistente que habilita Orders sem `StockReservations` de produção.
- Após leitura de pedidos, suíte completa com `-Dspring.profiles.active=test`: 361 testes, zero falhas e zero erros. Consultas JPA por cliente e Store foram validadas em PostgreSQL.

- Baseline: `./mvnw test -q` passou com o estado inicial, incluindo a migration V8 e `OrderGraphJpaTest`.
- RED: `./mvnw test -q -Dtest=OrderLifecycleTest` falhou em 2 testes pela ausência das transições de Order.
- GREEN: `./mvnw test -q -Dtest=OrderLifecycleTest,OrderGraphJpaTest,PaymentTest` passou.
- RED: `./mvnw test -q -Dtest=ShipmentLifecycleTest` falhou em 2 testes pela ausência das transições de Shipment.
- GREEN: `./mvnw test -q -Dtest=ShipmentLifecycleTest,OrderGraphJpaTest` passou.
- Validação final desta retomada: `./mvnw test -q` passou (exit 0) após os dois incrementos.
- RED do adapter: `./mvnw test -q -Dtest=InMemoryProductsAdapterTest` falhou nos três cenários iniciais por ausência de comportamento. Novo cenário de produto inativo falhou porque o produto não existia.
- GREEN do adapter: `./mvnw test -q -Dtest=InMemoryProductsAdapterTest` passou nos quatro cenários.
- RED dos repositórios: `./mvnw test -q -Dtest=OrderGraphJpaTest` falhou porque a consulta de pedidos retornava lista vazia.
- GREEN dos repositórios: o mesmo comando passou com as consultas Spring Data reais.
- RED do catálogo: `./mvnw test -q -Dtest=CheckoutCatalogServiceTest` falhou em 3 cenários pela ausência da resolução.
- GREEN do catálogo: o mesmo comando passou com a resolução implementada.
- Suíte completa após o serviço de catálogo: `./mvnw test -q` passou (exit 0), com 308 testes, zero falhas e zero erros em 34 arquivos de relatório.
- RED do frete: `./mvnw test -q -Dtest=MelhorEnvioShippingGatewayTest` falhou em dois cenários pela ausência da cotação.
- GREEN do frete: o mesmo comando passou com o adapter HTTP implementado.
- RED das subcontas: `./mvnw test -q -Dtest=AbacatePaySubAccountGatewayTest` falhou nos três cenários pela ausência do gateway.
- GREEN das subcontas: o mesmo comando passou com criação, consulta e validação locais.
- RED da persistência: `./mvnw test -q -Dtest=SubAccountJpaTest` falhou porque SubAccount ainda não era entidade JPA.
- GREEN da persistência: o mesmo comando passou com a migration V9 e unicidade validada no PostgreSQL.
- RED da elegibilidade: `./mvnw test -q -Dtest=StorePaymentAccountsTest` falhou em 2 cenários pela ausência da regra.
- GREEN da elegibilidade: `./mvnw test -q -Dtest=StorePaymentAccountsTest,SubAccountJpaTest` passou.
- Suíte completa após a elegibilidade: `./mvnw test -q` passou (exit 0), com 316 testes, zero falhas e zero erros.
- RED do hash de composição: `./mvnw test -q -Dtest=CheckoutRequestTest` falhou ao comparar quantidades e endereços distintos.
- GREEN do hash de composição: o mesmo comando passou após a implementação.
- RED da cotação persistida: `./mvnw test -q -Dtest=ShippingQuoteJpaTest` falhou porque a cotação não era entidade JPA.
- GREEN da cotação persistida: o mesmo comando passou com a migration V10 e validação de identidade e prazo.
- Suíte completa após a migration V9: `./mvnw test -q` passou (exit 0), com 314 testes, zero falhas e zero erros.
- Suíte completa após a cotação HTTP: `./mvnw test -q` passou (exit 0), com 310 testes, zero falhas e zero erros.
- Um teste adicional de proteção para resposta PIX tardia após falha definitiva já passava com a implementação existente. Foi mantido como regressão, sem alegar RED.
- RED T1: `./mvnw test -q -Dtest=CheckoutDraftServiceJpaTest` falhou com `UnsupportedOperationException` do serviço ainda sem implementação.
- GREEN T1: o mesmo comando passou com duas lojas, um pagamento, splits e reserva única.
- RED da concorrência: o mesmo comando falhou com violação de `uk_checkout_customer_key` na segunda transação.
- GREEN da concorrência: o mesmo comando passou após compensar a reserva perdedora e reler o checkout vencedor em nova transação; 2 testes, zero falhas e erros.
- RED T2: `./mvnw test -q -Dtest=CheckoutPixServiceJpaTest` falhou nos três cenários por `UnsupportedOperationException` do serviço ainda sem implementação.
- GREEN T2: o mesmo comando passou após a implementação (3 testes, zero falhas e erros). Repetido nesta retomada: `exit 0`; relatório Surefire confirma 3/0/0.
- Regressão T1/T2: `./mvnw test -q -Dtest=CheckoutPixServiceJpaTest,CheckoutDraftServiceJpaTest` passou (exit 0).
- RED da orquestração pública: `./mvnw test -q -Dtest=CheckoutOperationsTest` falhou por serviço sem implementação.
- GREEN da orquestração pública: o mesmo comando passou após validar endereço antes de T1/T2.
- RED do controller: `./mvnw test -q -Dtest=CheckoutApiControllerTest` falhou por endpoint ainda sem implementação.
- GREEN do controller: `./mvnw test -q -Dtest=CheckoutOperationsTest,CheckoutApiControllerTest` passou.
- Suíte completa após o checkout HTTP: `./mvnw test -q` passou (exit 0), 326 testes, zero falhas e erros em 43 relatórios.
- RED do hash pré-cotação: `./mvnw test -q -Dtest=CheckoutRequestTest` falhou porque seleção vazia invalidava a composição.
- GREEN do hash pré-cotação: o mesmo comando passou após separar validação de composição e checkout.
- RED da cotação: `./mvnw test -q -Dtest=ShippingQuoteFlowJpaTest` falhou por serviço ainda sem implementação (após completar assinatura mínima de endereço).
- GREEN da cotação e seleção: `./mvnw test -q -Dtest=ShippingQuoteFlowJpaTest,CheckoutRequestTest` passou.
- RED do endpoint de cotação: `./mvnw test -q -Dtest=CheckoutApiControllerTest` falhou por endpoint sem implementação.
- GREEN do endpoint e fluxo: `./mvnw test -q -Dtest=CheckoutApiControllerTest,ShippingQuoteFlowJpaTest,CheckoutRequestTest` passou.
- Suíte completa após cotação: `./mvnw test -q` passou (exit 0), 327 testes, zero falhas e erros em 44 relatórios.
- RED da consulta PIX: `./mvnw test -q -Dtest=AbacatePayGatewayTest` falhou porque o adapter chamava `/transparents/get` e esperava campos ausentes na resposta oficial de `/transparents/check`.
- GREEN da consulta PIX: o mesmo comando passou após corrigir a rota e separar o DTO de observação.
- RED da tarifa ausente: `./mvnw test -q -Dtest=PaymentTest` falhou com NPE ao confirmar sem tarifa efetiva (após assinatura mínima de leitura); GREEN após aceitar tarifa nula sem substituir valor conhecido.
- RED da conciliação: `./mvnw test -q -Dtest=CheckoutPixServiceJpaTest` falhou por serviço ainda sem implementação. Primeira execução após implementar revelou acesso a proxy JPA destacado; corrigido com snapshot de IDs em T1 de leitura.
- GREEN da conciliação: `./mvnw test -q -Dtest=CheckoutPixServiceJpaTest,PaymentTest` passou, incluindo pagamento tardio como proteção de regressão.
- Suíte completa após conciliação: `./mvnw test -q` passou (exit 0), 330 testes, zero falhas e erros em 44 relatórios.
- RED da ingestão: `./mvnw test -q -Dtest=PaymentWebhookIngestionTest` falhou por serviço sem implementação; primeira execução após implementar revelou fixture que simulava `save`, não `saveAndFlush`. Fixture corrigida e GREEN do mesmo comando.
- `WebhookEventJpaTest` passou com PostgreSQL e verificou constraint de evento duplicado. Foi adicionado após a migration como teste de regressão; não há RED artificial alegado para a constraint.
- RED da rota: `./mvnw test -q -Dtest=AbacatePayWebhookControllerTest` falhou por rota sem implementação; GREEN após delegar corpo bruto e traduzir autenticação inválida em 401.
- RED da tarifa efetiva: `./mvnw test -q -Dtest=CheckoutPixServiceJpaTest` falhou por método ainda não implementado; GREEN do mesmo comando após persistir tarifa e sinalizar divergência.
- RED da integração da tarifa no webhook: `./mvnw test -q -Dtest=PaymentWebhookIngestionTest` falhou por ausência de chamada de registro; GREEN após ligar à conciliação.
- Suíte completa após webhook: `./mvnw test -q` passou (exit 0), 335 testes, zero falhas e erros em 47 relatórios.
- RED do cancelamento: `./mvnw test -q -Dtest=CheckoutPixServiceJpaTest` falhou por serviço ainda sem implementação; GREEN após fluxo com pagamento PENDING/EXPIRED e reserva mantida/liberada.
- RED da rota de cancelamento: `./mvnw test -q -Dtest=CheckoutApiControllerTest` falhou por endpoint ainda sem implementação; GREEN após retorno HTTP 202/200.
- RED do checkout pago: `./mvnw test -q -Dtest=CheckoutPixServiceJpaTest` falhou porque `IllegalStateException` resultaria em 500; GREEN após traduzir para `RuleConflit` (409 no handler global).
- Suíte completa após cancelamento: `./mvnw test -q` passou (exit 0), 336 testes, zero falhas e erros em 47 relatórios.
- RED da recuperação de webhook: `./mvnw test -q -Dtest=PaymentWebhookIngestionTest` falhou por rotina ainda sem implementação.
- GREEN da recuperação: `./mvnw test -q -Dtest=PaymentWebhookIngestionTest,WebhookEventJpaTest` passou com migration V12 no PostgreSQL.
- Suíte completa após recuperação: `./mvnw test -q` passou (exit 0), 337 testes, zero falhas e erros em 47 relatórios.
- RED da publicação pós T2: `./mvnw test -q -Dtest=CheckoutPixServiceJpaTest` falhou porque o publisher não era chamado; teste adicional de falha de broker exigiu preservar o pagamento.
- GREEN da publicação pós T2: o mesmo comando passou após publicar fora da transação e preservar o estado no erro.
- RED do adapter RabbitMQ: `./mvnw test -q -Dtest=RabbitPaymentExpirationPublisherTest` falhou por publisher ainda sem implementação, com RabbitMQ Testcontainers real.
- GREEN do adapter: o mesmo comando passou após publicação persistente, confirm e dead lettering. O teste passou a verificar `receivedDeliveryMode`, propriedade usada por mensagens recebidas do broker; não foi removida a verificação de persistência.
- Suíte completa após publisher RabbitMQ: `./mvnw test -q` passou (exit 0), 339 testes, zero falhas e erros em 48 relatórios.
- RED do consumidor: `./mvnw test -q -Dtest=PaymentExpirationConsumerTest` falhou por serviço ainda sem implementação.
- GREEN do consumidor e adapter: `./mvnw test -q -Dtest=PaymentExpirationConsumerTest,RabbitPaymentExpirationPublisherTest` passou, incluindo RabbitMQ real. Teste adicional de mensagem inválida passou como proteção de regressão; sem RED artificial.
- Suíte completa após consumidor RabbitMQ: `./mvnw test -q` passou (exit 0), 343 testes, zero falhas e erros em 49 relatórios.
- RED do sweep Quartz: `./mvnw test -q -Dtest=PaymentReconciliationSweepTest` falhou por implementação ainda ausente; GREEN após consultar os candidatos e recuperar webhooks independentemente.
- RED do job Quartz: `./mvnw test -q -Dtest=PaymentReconciliationJobTest` falhou por `UnsupportedOperationException` do job. A primeira execução após implementar revelou fixture incompleta de `JobExecutionContext`; a fixture foi corrigida. GREEN: `./mvnw test -q -Dtest=PaymentReconciliationJobTest,PaymentReconciliationSweepTest,CheckoutPixServiceJpaTest` passou (exit 0).
- Suíte completa após Quartz: `./mvnw test -q` passou (exit 0), 345 testes, zero falhas e erros em 51 relatórios.
- RED do provisionamento: `./mvnw test -q -Dtest=SubAccountServiceTest` falhou nos três testes por serviço ainda não implementado. Primeira execução após implementar expôs fixture que não executava `executeWithoutResult`; corrigida. GREEN: mesmo comando passou com criação, replay, negação de titularidade e proteção contra timeout remoto.
- RED dos endpoints de subconta: `./mvnw test -q -Dtest=SubAccountControllerTest` falhou por controller ainda não implementado; GREEN: `./mvnw test -q -Dtest=SubAccountControllerTest,SubAccountServiceTest` passou.
- Suíte completa após provisionamento: `./mvnw test -q` passou (exit 0), 350 testes, zero falhas e erros em 53 relatórios.

## Commits desta retomada

- `2758caa` `feat(orders): persist order graph and enforce order transitions`.
- `dac960f` `feat(orders): enforce shipment lifecycle transitions`.
- `c3ed694` `feat(orders): define products integration contracts and development adapter`.
- `66d55bf` `feat(orders): query order graph through Spring Data repositories`.
- `12af199` `feat(orders): resolve checkout items from product catalog`.
- `02614ff` `feat(orders): quote shipping through Melhor Envio`.
- `a1dadee` `feat(accounts): add AbacatePay subaccount gateway`.
- `0716418` `feat(accounts): persist store payment subaccounts`.
- `c8f0a6f` `feat(accounts): require active subaccount for store splits`.
- `79eb073` `feat(orders): fingerprint checkout composition for shipping quotes`.
- `d105a75` `feat(orders): persist shipping quote identity and expiry`.
- `2eebfdb` `feat(orders): persist idempotent multi-store checkout draft`.
- `d87cea4` `feat(orders): create PIX outside checkout transaction`.
- `e1898c4` `feat(orders): expose authenticated checkout creation and payment query`.
- `eb0c028` `feat(orders): persist multi-store shipping quotes for checkout`.
- `0e1edcb` `fix(orders): query PIX using documented status endpoint`.
- `28a5073` `feat(orders): reconcile PIX settlement and stock lifecycle`.
- `ab453ad` `feat(orders): ingest authenticated PIX webhooks and persist events`.
- `afea43f` `feat(orders): request idempotent manual checkout cancellation`.
- `f0f6dda` `feat(orders): recover early PIX webhooks with financial evidence`.
- `a6f2a2e` `feat(orders): publish durable PIX expiration messages`.
- `d15524b` `feat(orders): consume PIX expiration with controlled retries`.
- `fbacdc4` `feat(orders): reconcile payments and webhooks periodically`.

## Próximo incremento

- Concluir reconciliação de subcontas incertas, saques, etiquetas e rastreamento. Validar consumo RabbitMQ real com ack/nack em Testcontainers e fluxo HTTP integrado.
