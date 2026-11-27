# Orders: execução local, produção e revisão de critérios

Estado revisado em 27/11/2026 na branch `feature/orders`. A suíte completa com perfil `test` passou com 371 testes, zero falhas, zero erros e zero ignorados. `PROGRESS-ORDERS.md` registra os incrementos e a evidência RED/GREEN. Este documento distingue código existente de cobertura ainda necessária.

## Executar localmente

1. Inicie PostgreSQL, Keycloak e MinIO com `docker compose up -d`. O Compose atual não inclui RabbitMQ; disponibilize um broker AMQP local em `localhost:5672` ou configure `RABBITMQ_HOST`, `RABBITMQ_PORT`, usuário, senha e vhost.
2. Configure `.env` ou variáveis de ambiente para PostgreSQL, Keycloak, MinIO e RabbitMQ conforme `application.yml`. Para testes de checkout em `dev`, use somente chave AbacatePay de teste e token Melhor Envio Sandbox. Configure `ABACATEPAY_TOKEN`, `ABACATEPAY_BASE_URL`, `ABACATEPAY_WEBHOOK_SECRET`, `ABACATEPAY_WEBHOOK_SIGNING_KEY`, `MELHORENVIO_TOKEN`, `MELHORENVIO_BASE_URL`, `MELHORENVIO_USER_AGENT` e `EXPECTED_PIX_FEE_CENTS`.
3. Execute `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`. O adapter temporário de Products só existe em `dev` e `test`. Os UUIDs locais estão em `InMemoryProductsAdapter`; a reserva se perde ao reiniciar.
4. O cliente autenticado chama `POST /api/orders/checkouts/quotes` com itens e `addressId`, escolhe uma cotação de cada Store e chama `POST /api/orders/checkouts` com `Idempotency-Key`. `GET /api/orders/checkouts/{id}` mostra o estado e o PIX; `POST /api/orders/checkouts/{id}/cancel` solicita cancelamento. O webhook PIX e a consulta remota são responsáveis pela confirmação; a resposta do cliente não confirma pagamento.
5. Execute a suíte com `./mvnw test -q -Dspring.profiles.active=test`. Esse perfil habilita apenas o adapter temporário de Products e usa Testcontainers para testes que exigem PostgreSQL e RabbitMQ. O comando sem perfil falha no estado atual de `application.yml`: Orders é habilitado sem um bean de produção para `StockReservations`. A alteração do arquivo é preexistente e foi preservada.

Saques de subcontas não são simuláveis no modo de teste da AbacatePay. Os testes usam HTTP local simulado e não fazem transferência financeira. Para habilitar accounts em uma implantação, forneça `atelie.accounts.subaccounts.enabled=true`, `atelie.accounts.abacatepay.base-url`, `.token`, `.development`, `.webhook-secret` e `.webhook-signing-key`. A chave da API precisa de `SUB_ACCOUNT:CREATE`, `SUB_ACCOUNT:READ` e `SUB_ACCOUNT:WITHDRAW`. O secret tem pelo menos 32 caracteres; a chave de assinatura segue a [documentação oficial](https://docs.abacatepay.com/pages/notificacoes/seguranca). Em produção, confirme a liberação comercial de subcontas e split com o provedor.

## Operação e reconciliação

- Quartz revisita pagamentos vencidos/incertos e webhooks PIX pendentes. A ausência de publicação RabbitMQ após o commit é recuperada pelo banco. Mensagens inválidas ou retries esgotados chegam à DLQ; inspecione-as antes de qualquer reenvio manual.
- Quartz pesquisa subcontas `UNKNOWN` por `externalId`, valida CPF, Store e ambiente e ativa somente o vínculo exato. Falta de resultado não autoriza nova criação automática.
- Saques `UNKNOWN` mantêm o valor reservado localmente. A [API de listagem de saques da conta central](https://docs.abacatepay.com/pages/dinheiro/subcontas-e-split) exclui saques de subcontas. O webhook assinado `transfer.completed` ou `transfer.failed` concilia o fato; eventos recebidos antes do processamento local são persistidos e revisitados. Se o webhook nunca chegar, a operação exige conferência operacional no provedor; não repetir o POST automaticamente.
- A tarifa do saque é a `platformFee` real e já está incluída no valor debitado. O líquido é `amount - platformFee`. O destino é fixado pelo provedor ao CPF/CNPJ da subconta. O `externalId` remoto é derivado de Store e chave local por SHA-256.

## Melhor Envio: impedimentos para contratar etiquetas

Foram confirmados os endpoints oficiais `POST /api/v2/me/cart`, `POST /api/v2/me/shipment/checkout`, `POST /api/v2/me/shipment/generate`, `POST /api/v2/me/shipment/print`, `GET /api/v2/me/orders/{id}` e `POST /api/v2/me/shipment/tracking`. O [contrato de inserção no carrinho](https://docs.melhorenvio.com.br/reference/inserir-fretes-no-carrinho) exige `from`, `to`, `products` e `volumes`; remessas comerciais exigem chave de nota fiscal e inscrição estadual. A cotação persistida hoje contém endereço resumido e JSON de cotação, mas não guarda os dados fiscais, documentos e contatos completos necessários nem assegura todos os volumes. Nenhuma rota de compra deve ser exposta antes de capturar e validar esses dados e de persistir IDs de carrinho por volume. Correios, J&T e Loggi exigem uma requisição de carrinho por volume quando a cotação tem vários pacotes. A compra não possui garantia documentada de idempotência por correlação local; timeout após checkout deve ser reconciliado por ID remoto, sem novo POST cego. A divergência de custo maior que a cotação deve suspender compra automática.

`GET /api/orders/{id}/shipment` já devolve estado e valores para cliente ou vendedor autorizado, mas ainda não há rastreio nem impressão. Não configurar token do Melhor Envio como habilitação para compras até concluir esse fluxo.

## Critérios A01–A23

| ID | Estado | Evidência e limite |
|---|---|---|
| A01 | Parcial | T1/JPA cria duas Orders, um Checkout, Payment e Shipments; falta fluxo HTTP ponta a ponta. |
| A02 | Parcial | Limite de 10, entradas e comissão testados; subconta inativa bloqueada; falta cenário integrado sem efeitos. |
| A03 | Parcial | Catálogo servidor e cotação persistida testados; novo aceite HTTP para divergência ainda não foi exercitado. |
| A04 | Parcial | Reserva atômica no adapter temporário; falta teste multiloja de rollback no PostgreSQL com Products definitivo. |
| A05 | Parcial | Concorrência testada no adapter em memória; Products definitivo ainda não existe. |
| A06 | Parcial | T1 simultâneo gera um Checkout e compensa reserva perdedora; criação PIX concorrente ponta a ponta ainda não testada. |
| A07 | Parcial | Webhook válido, liquidação e duplicata testados; falta fluxo HTTP integrado com broker real. |
| A08 | Atendido no escopo atual | Secret, HMAC, ambiente, método e valor inválidos impedem confirmação nos testes. |
| A09 | Atendido no escopo atual | Expiração remota cancela pedidos e libera reserva uma vez. |
| A10 | Atendido no escopo atual | PENDING/timeout preserva reserva e retry limitado. |
| A11 | Parcial | Locks e transições idempotentes existem; corrida real webhook × Quartz não foi testada. |
| A12 | Atendido no escopo atual | Reconciliação consulta o estado remoto e confirma pagamento antes de expirar. |
| A13 | Atendido no escopo atual | Pagamento tardio fica registrado sem reabrir pedido cancelado. |
| A14 | Atendido no escopo atual | Rejeição definitiva libera estoque; timeout conserva reserva e evita novo PIX. |
| A15 | Parcial | Falha de publisher e varredura Quartz testadas; reinício com estado de Products em memória não prova recuperação total. |
| A16 | Atendido no escopo atual | Cancelamento pendente conserva reserva até estado remoto final. |
| A17 | Parcial | Subconta única, saque com chave local/remota, lock, webhook e duas solicitações concorrentes verificadas no PostgreSQL real; falta exercitar conciliação financeira em fluxo HTTP integrado. |
| A18 | Parcial | Cotação por loja e frete retido; contratação pós-pagamento ainda ausente. |
| A19 | Pendente | Compra, timeout e deduplicação de etiquetas ainda não implementados. |
| A20 | Parcial | Leitura de pedidos filtrada e snapshots persistidos; autorização de etiqueta ainda ausente. |
| A21 | Atendido no escopo atual | Arredondamento, mínimo, overflow, frete e divergência de tarifa cobertos por testes. |
| A22 | Atendido no escopo atual | Webhook PIX precoce, fora de ordem e recuperação persistida cobertos. |
| A23 | Parcial | Publisher e ack/nack/redelivery do consumer verificados em RabbitMQ real; faltam fluxo completo com PostgreSQL e múltiplas instâncias. |

## Arquitetura e dependências pendentes

O checkout funcional usa `CheckoutApiController`, `CheckoutOperationsImpl`, `CheckoutDraftServiceImpl`, `CheckoutPixServiceImpl` e `PaymentSettlementServiceImpl`. `CheckoutController`, `CheckoutService`, `OrderService`, `PaymentService` e `ShipmentService` staged são esqueletos preexistentes sem comportamento. A organização recomendada é manter controllers HTTP nomeados por capacidade e interfaces estreitas de aplicação; após autorização do autor desses esqueletos, removê-los ou transformá-los em fachadas delegadoras, sem criar uma segunda implementação de checkout. Eles não foram alterados nem incluídos nos commits desta retomada.

As chamadas HTTP de PIX, saldo e saque ocorrem fora das transações locais. Locks PostgreSQL protegem Checkout, subconta e saque; constraints únicas protegem IDs externos. Os jobs Quartz são separados por pagamento, provisionamento e eventos de saque. A conta central Melhor Envio só pode comprar com carteira e credenciais próprias. Products deve substituir `InMemoryProductsAdapter` por `ProductCatalog` e `StockReservations` persistentes e transacionais, conforme `docs/orders-products-integration.md`. A janela commit/publicação deve ser integrada ao Outbox existente por seu responsável; nenhum arquivo do Outbox foi alterado aqui.

### Riscos remanescentes encontrados na revisão

- `SubAccountReconciliationServiceImpl` seleciona sempre os primeiros 50 registros UNKNOWN. Se os primeiros não forem resolvidos, registros posteriores podem ficar sem revisão. `WithdrawalWebhookIngestionImpl.recoverPending` também consulta a primeira página de eventos não processados. Antes de operação em escala, persistir `nextReconcileAt` e backoff por item ou adotar cursor durável equivalente, além de métricas e alerta para estados antigos.
- Os `RestClient` de AbacatePay e Melhor Envio são criados sem timeouts de conexão e leitura configuráveis. A política de timeout deve ser explícita antes de ativar operações financeiras e de compra em produção; um timeout de POST deve continuar em estado indeterminado, sem repetição automática.
- A reconciliação de saques depende dos eventos assinados `transfer.completed` e `transfer.failed`. Sem evento e sem consulta oficial de saque de subconta, UNKNOWN requer inspeção operacional. A reserva local permanece ativa para impedir uso duplo do saldo.
- Os testes PostgreSQL e RabbitMQ reais cobrem componentes críticos, inclusive locks de saque, ack, nack e redelivery. Ainda não há cenário único que una checkout HTTP multiloja, webhook, banco e broker, nem prova de execução simultânea em múltiplas instâncias.
- Os esqueletos staged de terceiros continuam fora dos commits. A solução funcional já usa interfaces de aplicação por capacidade; a remoção ou adaptação dos esqueletos precisa ser coordenada com seus autores para evitar duplicidade futura.
