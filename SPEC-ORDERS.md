# SPEC — Ateliê Digital | Módulo Orders

**Versão:** 1.1 · **Data:** 26/11/2026 · **Destino:** agente de implementação

## 1. Missão e regras de execução

Implementar o checkout multi-loja do monólito modular Spring Boot, incluindo PIX AbacatePay v2 com split, subcontas, reservas de estoque, frete Melhor Envio, expiração via RabbitMQ, reconciliação via Quartz e testes automatizados. Trabalhar sobre o código existente, não reconstruir a aplicação.

Antes de alterar código, inspecionar `AGENTS.md`, README, build Maven/Gradle, configuração, migrations, segurança, exceptions, módulos accounts/products/orders, testes, convenções e `git status`, `git log`. Identificar contratos já existentes e reutilizá-los. Registrar no relatório final divergências entre esta spec e o repositório. Preservar alterações preexistentes do usuário e de outros integrantes. Não criar stubs de domínio duplicados para contornar integrações ausentes. Se faltar contrato indispensável, registrar o bloqueio e implementar somente partes independentes.

**Obrigatório:** código funcional, mudanças incrementais, testes, commits locais coerentes; **proibido:** git push, force push, reset destrutivo, alterar histórico, publicar credenciais, modificar Outbox em desenvolvimento por outro integrante, inventar contratos de APIs ou executar pagamentos/saques reais durante testes. Não criar commit inicial contendo alterações alheias. Não mudar branch sem necessidade ou autorização; trabalhar na branch atual, informando seu nome. Não atualizar dependências não relacionadas.

### 1.1. TDD obrigatório — test first

Após a inspeção inicial, executar a suíte existente para estabelecer a baseline e registrar falhas preexistentes. Para **cada comportamento novo ou corrigido**, escrever primeiro um teste automatizado útil, antes da implementação de produção correspondente. Contratos mínimos, interfaces, assinaturas e fixtures necessários para compilar o teste podem ser criados antes do RED; não implementar regras de negócio nessa preparação.

Ciclo obrigatório por incremento:

1. **RED:** definir o comportamento observável, escrever o teste e executá-lo. Confirmar que falha pela ausência ou incorreção do comportamento esperado, não por infraestrutura quebrada, configuração inválida ou fixture incorreta. Para regressões, reproduzir o defeito antes de corrigi-lo.
2. **GREEN:** implementar somente o necessário para satisfazer o teste, sem atalhos que violem invariantes. Executar novamente os testes pertinentes.
3. **REFACTOR:** melhorar nomes, responsabilidades, duplicação e estrutura sem alterar comportamento; executar novamente os testes.
4. Repetir para os demais cenários, incluindo erros e bordas, antes de considerar a funcionalidade concluída. Registrar evidência RED/GREEN e comando executado por incremento no relatório final ou corpo do commit.

Não escrever a implementação inteira para depois criar testes. Não modificar expectativas apenas para acomodar código incorreto, enfraquecer assertions, desabilitar testes ou simular resultados. Se um teste novo já passar, verificar se o comportamento já existe e registrar como proteção de regressão; não introduzir falha artificial. Mudanças puramente documentais e configuração sem comportamento novo não exigem RED artificial, mas devem ser validadas quando aplicável.

## 2. Escopo e invariantes

- Cliente autenticado envia identificadores de produtos/SKUs e quantidades positivas; backend consulta preço, disponibilidade, loja e dimensões. Não confiar em totais do cliente.
- Um checkout possui entre 1 e 10 lojas distintas, uma Order por loja e um Shipment lógico por Order. Um PIX cobre todas as orders e todos os fretes.
- Uma Account proprietária pode possuir no máximo uma Store; cada Store deve ter uma única subconta ativa para vender. Subcontas e saques pertencem ao módulo accounts.
- Reserva por OrderItem no módulo products; SKU quando houver variação, produto caso contrário. Falha de qualquer item invalida o checkout inteiro.
- Comissão fixa de 5% somente sobre produtos; taxa de recebimento PIX suportada pelo Ateliê dentro da comissão; frete integral retido pelo Ateliê para contratar etiquetas; taxa de saque suportada pela loja.
- PIX único ativo por checkout; histórico de tentativas preservado. Checkout cancelado nunca reaberto: nova compra exige novo checkout. Nenhuma nova tentativa enquanto houver possibilidade de liquidação da anterior.
- Validade de 15 minutos a partir da criação efetiva do PIX, considerando o prazo retornado pelo gateway. Cancelamento manual permitido, mas estoque só é liberado quando pagamento não puder mais ser liquidado.
- Conta Melhor Envio centralizada; cotação anterior ao checkout; loja solicita etiqueta após pagamento, durante preparação. Sem reembolso automático, cartão, boleto, retirada presencial, devoluções, frontend ou implementação de Outbox nesta entrega.

## 3. Fronteiras e estrutura

Manter organização por funcionalidade e padrões de camadas existentes. Sugestão de nomes, adaptável ao repositório:

```text
orders/
  controllers/  CheckoutController, OrderController, PaymentController,
                ShipmentController, WebhookController
  dtos/         checkout/, order/, payment/, shipment/
  entities/     Checkout, Order, OrderItem, Payment, PaymentSplit,
                Shipment, WebhookEvent (e ShipmentLabel se necessário)
  enums/        CheckoutStatus, OrderStatus, PaymentStatus, ShipmentStatus
  integrations/ abacatepay/, melhorenvio/
  jobs/         PaymentReconciliationJob
  messaging/    publishers/, consumers/
  repositories/
  services/     CheckoutService, OrderService, PaymentService, ShipmentService
accounts/
  entities/     SubAccount, Withdrawal
  services/     SubAccountService, WithdrawalService
  repositories/, controllers/, dtos/
products/
  entities/     StockReserve
  services/     StockReserveService
  repositories/, enums/
```

CheckoutService orquestra, não concentra regras internas. Controllers cuidam de HTTP, DTOs e autorização de entrada; services aplicam regras; repositories persistem; integrações encapsulam autenticação, serialização, timeouts e mapeamento de erros. Expor operações de módulos por serviços/interfaces públicos, não acessar repositories alheios. Reutilizar cliente AbacatePay em accounts e orders por contrato compartilhado ou adaptadores conforme estrutura atual, sem dependência circular. Não impor Clean Architecture completa, Spring Modulith, microserviços ou abstrações genéricas sem necessidade.

### 3.1. Interfaces e inversão de dependências — obrigatórias

Utilizar interfaces Java para os contratos públicos dos serviços de aplicação e para dependências externas substituíveis. A decisão de adotar interfaces para todos os serviços públicos envolvidos neste escopo é uma convenção deste projeto, não uma exigência do Spring. Usar injeção por construtor e depender do contrato, não da implementação concreta. Reutilizar interfaces existentes compatíveis; não duplicar contratos.

| Contrato sugerido | Implementação sugerida | Responsabilidade |
|---|---|---|
| CheckoutService | CheckoutServiceImpl | Orquestrar checkout e cancelamento |
| OrderService | OrderServiceImpl | Consultar e transicionar pedidos |
| PaymentService | PaymentServiceImpl | Ciclo de vida do pagamento |
| ShipmentService | ShipmentServiceImpl | Cotação, etiquetas e rastreamento |
| StockReserveService (products) | StockReserveServiceImpl | Reservar, confirmar e liberar estoque |
| SubAccountService (accounts) | SubAccountServiceImpl | Provisionar e consultar subcontas |
| WithdrawalService (accounts) | WithdrawalServiceImpl | Solicitar e reconciliar saques |
| PaymentGateway | AbacatePayPaymentGateway | Criar e consultar PIX; cancelar somente se suportado |
| SubAccountGateway / WithdrawalGateway | Adaptadores AbacatePay | Operações externas de accounts |
| ShippingGateway | MelhorEnvioShippingGateway | Cotação, contratação e rastreamento |
| PaymentEventPublisher | RabbitMqPaymentEventPublisher | Publicar eventos e solicitações de expiração |

Nomes são sugestões e devem seguir as convenções existentes. Interfaces públicas ficam no módulo proprietário do contrato; implementações podem ficar em `services/impl/` ou junto à interface conforme padrão do repositório. Contratos de gateway ficam junto às integrações ou em pacote próprio do módulo consumidor; evitar ciclos entre accounts e orders. Controllers, jobs, consumers e serviços consumidores recebem interfaces por construtor. Implementações Spring são beans (`@Service`/`@Component`), com limites transacionais efetivos nas implementações; evitar self-invocation que contorne proxies transacionais. Repositories Spring Data já são interfaces: não criar wrappers sem necessidade.

Contratos devem expressar operações de domínio e DTOs próprios, sem propagar DTOs HTTP do fornecedor, entidades JPA de outros módulos ou detalhes de RabbitMQ para consumidores de negócio. Separar interfaces por responsabilidade; evitar interfaces genéricas CRUD artificiais, duplicação de código e abstrações para entities, DTOs, enums, controllers ou funções puras sem necessidade. Não criar interfaces apenas para aumentar a contagem de arquivos. Testar as implementações reais dos serviços com colaboradores simulados, nunca a própria interface mockada como unidade sob teste.

## 4. Modelo de dados

Campos abaixo são mínimos conceituais, não código JPA obrigatório. Usar UUID onde compatível, `long` para centavos, `Instant` UTC para datas, enums persistidos como strings, constraints e migrations pelo mecanismo já adotado. Sem cascade remove em históricos financeiros; evitar serializar entities diretamente.

| Entidade | Campos e restrições principais |
|---|---|
| Checkout | id (o checkoutGroupId), customerId, status, productsAmount, shippingAmount, totalAmount, commissionAmount, idempotencyKey, requestHash, createdAt, updatedAt, cancelRequestedAt, version; unique(customerId,idempotencyKey) |
| Order | id, checkout FK, storeId, customerId se necessário, status, productsAmount, shippingAmount, totalAmount, commissionAmount, deliveryAddressSnapshot, originSnapshot, timestamps; unique(checkout,storeId) |
| OrderItem | id, order FK, productId, skuId opcional, productNameSnapshot, skuSnapshot, unitPriceInCents, quantity, subtotal, dados logísticos necessários |
| Payment | id, checkout FK, attemptNumber, providerExternalId único quando preenchido, correlationId único, status, amount, expectedFee, actualFee nullable, paidAt, expiresAt, PIX copia e cola e QR quando necessário, providerStatus, timestamps, nextReconcileAt, lastErrorCode, version; unique(checkout,attemptNumber) |
| PaymentSplit | id, payment FK, storeId, subAccountExternalId snapshot, productsAmount, commissionAmount, transferAmount; unique(payment,storeId) |
| Shipment | id, order FK unique, status, quote/service/transportadora snapshot, quotedAmount, actualAmount nullable, origem/destino e volumes, trackingCode quando único, timestamps |
| ShipmentLabel (se múltiplos volumes exigirem etiquetas) | shipment FK, providerLabelId único, status, trackingCode, custo, referências de carrinho/compra |
| SubAccount (accounts) | id, storeId unique, providerExternalId unique, status local/remoto, timestamps, correlationId |
| Withdrawal (accounts) | id, subAccount FK, requestId/idempotencyKey, providerExternalId unique quando presente, amount, fee, netAmount, status, timestamps, correlationId |
| StockReserve (products) | id, checkoutId, orderItemId unique, productId/skuId, quantity, status, createdAt, confirmedAt/releasedAt; índice checkoutId/status |
| WebhookEvent | provider, eventId ou chave determinística conforme contrato, payload protegido/minimizado, receivedAt, processingStatus, attempts, nextRetryAt, lastErrorCode; unique(provider,dedupKey) |

`Checkout` 1:N `Order`; `Checkout` 1:N `Payment`; `Payment` 1:N `PaymentSplit`; `Order` 1:N `OrderItem`; `Order` 1:1 `Shipment`. Remover FK direta Order→Payment se existente, mediante migration segura. Não manter checkoutGroupId redundante se a FK já representa o agrupamento. FKs dentro de orders obrigatórias; relações entre módulos devem seguir convenções atuais sem expor repositories. Indexar checkout, status + prazo de reconciliação, customer e store; garantir no máximo uma tentativa ativa por checkout sob lock/constraint (índice parcial PostgreSQL se adequado). Dados legados não podem ser descartados; se backfill for ambíguo, relatar e não executar migration destrutiva.

## 5. Dinheiro e split

Por loja i: `subtotal_i = soma(preço_unitário * quantidade)`, `commission_i = roundHalfUp(subtotal_i * 0.05)`, `transfer_i = subtotal_i - commission_i`. Usar aritmética inteira segura ou BigDecimal com arredondamento HALF_UP para centavos; evitar float/double, overflow e valores negativos. Comissão calculada por loja; somar valores já arredondados, não recalcular sobre o agregado.

`products = Σ subtotal_i`; `shipping = Σ freight_i`; `grossCommission = Σ commission_i`; `total = products + shipping`; `netCommission = grossCommission - actualPixFee`. Split de cada subconta é `transfer_i`, nunca inclui frete. Saldo bruto residual do marketplace = frete + comissão; taxa PIX sai desse residual, mas não reduz o repasse das lojas.

Exemplo: lojas A R$100 e B R$200, frete R$30, PIX R$330, repasses R$95 e R$190, comissão R$15, taxa ilustrativa R$0,80, comissão líquida R$14,20. R$30 são verba de logística, não receita de comissão.

Valor mínimo de produtos: rejeitar checkout se soma das comissões arredondadas for menor que a taxa PIX esperada aplicável ao contrato. Com taxa de R$0,80, referência nominal de subtotal R$16,00; validar também a soma real por loja para evitar discrepâncias de arredondamento. A taxa deve ser configurável/obtida por contrato validado, não confundida com comissão fixa; verificar mínimos do provedor. Se a taxa efetiva exceder a estimada, registrar divergência para conciliação, nunca alterar retroativamente repasses. Persistir valores cotados e efetivos; não assumir que tarifa pública vale para a conta contratada.

## 6. Fluxo de cotação e checkout

1. Endpoint de cotação recebe itens e endereço do cliente. Consultar catálogo, origem de cada loja, dimensões/peso/valor, agrupar por loja e chamar Melhor Envio fora de transação longa. Retornar opções por loja e referências de cotação verificáveis pelo servidor.
2. Checkout recebe itens, endereço e uma opção por loja, com Idempotency-Key. Validar titularidade do endereço, existência e estado das lojas/subcontas, limite de lojas, quantidades e cotações; revalidar preço/frete no backend. Cotação vinculada à composição, origem/destino e validade; se alterada, devolver conflito e solicitar nova seleção. Não cobrar diferença silenciosamente.
3. Em transação local T1: obter lock do checkout/idempotência conforme estratégia; revalidar catálogo e consistência; criar Checkout, Orders, OrderItems, Shipments, Payment em CREATING e splits planejados; reservar todos os itens atomicamente. Falha em qualquer reserva → rollback integral. Persistir correlação externa antes de chamar o gateway.
4. Fora da transação: criar PIX com o total e splits, prazo solicitado de 900 segundos. Não expor QR até persistir resposta consistente.
5. T2: registrar identificador remoto, QR, prazo efetivo e status; não sobrescrever estado avançado por webhook concorrente. Após commit, publicar mensagem de expiração. Se publicação falhar, Quartz deve recuperar pelo banco.
6. Responder com checkoutId, orders resumidas, totais, status, paymentId e dados PIX disponíveis. Retornar 201 quando criado, 200 em replay concluído, 202 quando criação está em andamento/incerta. Falha definitivamente sem cobrança: cancelar checkout/orders, marcar tentativa FAILED, liberar todas reservas em transação única. Timeout/5xx ambíguo: manter reservas e marcar RECONCILIATION_REQUIRED ou CREATION_UNKNOWN, sem gerar novo PIX às cegas.

Idempotência: chave por cliente + hash canônico dos dados de negócio. Mesma chave e mesmo hash retorna o recurso existente; mesma chave e payload diferente retorna 409. Normalizar itens repetidos e ordenar para hash estável, com soma segura. Não depender de cache em memória. Operações concorrentes devem produzir um único checkout; usar constraint, tratamento de conflito e nova leitura em transação válida. Não reutilizar chave para checkout cancelado. Garantir também idempotência em cancelamento, saque, compra de etiqueta, mensagens e webhooks.

## 7. StockReserve

API interna proposta: `reserve(checkoutId, items)`, `confirm(checkoutId)`, `release(checkoutId)`. Reserva decrementa imediatamente estoque disponível, em mesma transação local do checkout. Usar update condicional (`available >= quantity`) com verificação de linhas afetadas ou locks pessimistas em registros de estoque; não usar leitura seguida de escrita desprotegida. Ordenar chaves de estoque para reduzir deadlocks e tratar retry transacional limitado. Testar com PostgreSQL real. Não permitir estoque negativo.

Estados `RESERVED → CONFIRMED` ou `RESERVED → RELEASED`. Confirmação não decrementa novamente; liberação incrementa exatamente uma vez. Fazer transição condicional e ajuste de estoque na mesma transação. Histórico permanece no banco. Operações em estado terminal são idempotentes quando equivalentes; conflitos seguem reconciliação. Não liberar estoque apenas por relógio local ou falha de rede. Alteração de catálogo não invalida snapshots históricos.

## 8. Estados e invariantes de transição

Nomes locais sugeridos; adaptar aos enums existentes e seu padrão de rótulos, sem confundir estado remoto e local.

| Agregado | Transições principais |
|---|---|
| Checkout | CREATING → PENDING_PAYMENT → PAID; PENDING_PAYMENT → CANCEL_REQUESTED → CANCELLED; CREATING/PENDING_PAYMENT → CANCELLED após falha definitiva/expiração; estado incerto sinalizado para reconciliação |
| Payment | CREATING → PENDING → PAID / EXPIRED / CANCELLED; CREATING → FAILED somente se não criado; CREATING → CREATION_UNKNOWN em resultado ambíguo; conflitos registrados separadamente para reconciliação |
| Order | PENDING → PAID → PROCESSING → SHIPPED → DELIVERED; PENDING → CANCELLED quando não houver cobrança liquidável |
| Shipment | PENDING → LABEL_REQUESTED → LABEL_PURCHASED → LABEL_GENERATED → SHIPPED → DELIVERED; estados incertos/falhas recuperáveis sem duplicar compra; CANCELLED antes de contratação conforme regras |
| Withdrawal | REQUESTED → PROCESSING → COMPLETED / FAILED; UNKNOWN em resposta ambígua |

Estados terminais não podem regredir por mensagens atrasadas. Confirmação de pagamento altera Checkout, Payment, todas Orders e StockReserve atomicamente. Cancelamento definitivo altera Checkout, Payment, Orders, Shipments ainda não contratados e libera reservas atomicamente. Payment EXPIRED resulta em Orders CANCELLED. Se cancelamento solicitado mas pagamento confirmado antes da perda de validade, pagamento vence e pedidos seguem normalmente; informar cliente. Se pagamento confirmado depois de cancelamento definitivo local, preservar fato financeiro, registrar incidente/reconciliação manual, não reativar pedidos nem reduzir estoque automaticamente; reembolso fora do escopo.

## 9. AbacatePay v2

Base oficial `https://api.abacatepay.com/v2`, autenticação conforme documentação, credenciais em ambiente/config segura. Referências oficiais confirmam PIX transparente, splits, até dez subcontas, criação e saque; validar habilitação comercial na conta. Verificar contratos exatos no início da implementação e registrar endpoints, DTOs, campos obrigatórios, unidade de expiração, limites, estados e códigos de erro em documentação do repositório. Não usar API v1 nem inferir campos.

Operações necessárias: criação PIX transparente (`POST /v2/transparents/create`, `expiresIn` em segundos), consulta de estado PIX, criação de subconta (`POST /v2/sub-accounts/create`), consulta/saldo de subconta, saque (`POST /v2/sub-accounts/withdraw`), consulta/reconciliação de saques, webhooks. Verificar disponibilidade de cancelamento remoto e de idempotência/correlação pesquisável antes de implementar. Confirmar semântica do split, destino do residual, quem suporta taxa PIX e taxa de saque, mínimos e precisão dos valores. Se o contrato não permitir o modelo financeiro decidido, registrar bloqueio explícito; não simular sucesso.

Retries: GET/consultas com backoff e jitter, timeout explícito; POST de criação/cobrança/saque somente repetir quando o contrato garantir idempotência ou houver prova de não execução. Persistir correlação e tentativas; se não houver busca por correlação nem confirmação de ausência, manter estado incerto e encaminhar para análise operacional. Um 404 isolado ou timeout não prova ausência de cobrança em todos os contextos. Não usar dados de produção em testes.

## 10. Subcontas e saques (accounts)

Criar subconta para Store autorizada, com dados de titular exigidos pela API, proteção de CPF/CNPJ e chave externa. Criar estado local de provisionamento antes do HTTP, sem duplicar subcontas em retry. Loja só pode vender quando subconta está ativa e apta a receber. Respeitar regra de uma loja por proprietário com constraint/validação conforme domínio existente. Não chamar orders para criar subconta.

Loja inicia saque autenticado pelo Ateliê; validar propriedade, estado, saldo disponível e limites oficiais. Persistir solicitação idempotente e serializar solicitações concorrentes para evitar extrapolar saldo (considerar saques pendentes locais e saldo remoto). Gateway envia ao titular autorizado, não aceitar chave arbitrária de terceiro. Taxa suportada pela loja: informar valor bruto, taxa e líquido conforme contrato; não descontar duas vezes se o gateway já cobrar da subconta. Se tarifa não puder ser determinada previamente, não prometer valor líquido exato; registrar valor efetivo. Processar confirmação/falha por webhook ou consulta documentada, reconciliar estados desconhecidos. Sem saque automático por venda. Sem endpoints públicos de saldo global do marketplace.

## 11. Webhooks e consistência

Endpoint AbacatePay recebe corpo bruto, valida secret e assinatura conforme documentação oficial (HMAC quando aplicável, comparação constante, sem reserializar corpo). Validar ambiente, tipo, identificador, valor, moeda e associação à cobrança. Não confiar em confirmação do cliente. Deduplicar por ID oficial ou chave estável documentada; se evento sem ID, usar estratégia por tipo/recurso/transição e hash quando adequado. Persistir evento aceito antes de responder 2xx; processamento síncrono transacional curto ou assíncrono recuperável via Quartz, nunca confirmar recebimento antes de persistência. Eventos duplicados recebem sucesso sem repetir efeitos. Se webhook chega antes de resposta de criação, armazenar e reconciliar por correlação/ID remoto; não descartar.

Webhook, consumidor de expiração, cancelamento e Quartz devem chamar a mesma lógica de transições. Buscar estado local, consultar remoto fora de transação se necessário, depois obter lock de Checkout e Payment em ordem consistente e revalidar versão/estado. Não aplicar observação remota obsoleta sobre estado PAID. Confirmar apenas evidência autenticada e consistente. Registrar eventos inválidos sem guardar segredos; limitar tamanho de payload, evitar log de CPF/QR/credenciais, proteger dados de auditoria e definir retenção conforme política existente. Persistir eventos de saque com roteamento para accounts.

## 12. RabbitMQ: expiração e retry

Usar Spring AMQP, infraestrutura RabbitMQ existente ou adicionar configuração local/Compose sem romper serviços. Publicar após commit de PIX criado. Mensagem versionada: `eventId`, `paymentId`, `checkoutId`, `expiresAt`, `attempt`, `schemaVersion`; sem dados pessoais. Exchange e filas sugeridos: `orders.payment.delay` (fila sem consumidor com TTL/DLX), `orders.payment.expiration` (consumidor), filas de retry e DLQ distintas. Calcular atraso a partir de expiresAt e instante atual, nunca reiniciar 15 minutos a cada retry. TTL não é timer exato; considerar bloqueio por mensagens anteriores com TTL diferente e usar filas de atraso fixo/buckets ou reconciliação para compensar. Se mensagem chegar cedo, reagendar sem liberar estoque.

Filas/exchanges duráveis, mensagens persistentes, publisher confirms + mandatory/returns, ack manual somente após commit ou republicação de retry confirmada. Preferir quorum queues com dead-lettering at-least-once quando versão/topologia suportar; não presumir garantia exactly-once. Retry limitado (proposta inicial: 30s, 2min, 5min), depois DLQ e alerta, sem loop imediato. Quartz continuará verificando estados pendentes por política controlada. Configurar prefetch, concorrência e timeouts razoáveis.

Consumidor: ler banco primeiro; se terminal, ack sem efeito (exceto incidentes tratados por reconciliação); checar prazo; consultar gateway; PAID → confirmar; EXPIRED/cancelado irrevogável → cancelar e liberar; PENDING → manter reserva e reagendar; indisponível → retry. Revalidar estado sob lock antes de atualizar. Não fazer HTTP durante lock/transação. Cancelamento manual segue mesma regra: tentar cancelamento remoto se documentado, caso contrário registrar CANCEL_REQUESTED e esperar expiração confirmada. Informar cliente de que pagamento ainda pode ser concluído.

## 13. Quartz: reconciliação

Quartz executa job periódico, não um job por pagamento. RAMJobStore aceitável nesta fase; job recriado no startup. Proposta inicial de intervalo 60s configurável. Buscar por páginas e índices pagamentos pendentes vencidos, criações incertas, publicações perdidas, webhooks não processados e saques/etiquetas incertos por serviços responsáveis. Processar em lotes limitados, respeitar nextReconcileAt e backoff; registrar métricas e alertas para estados sem resolução. Evitar locks longos: selecionar/reivindicar tarefas com lease persistido ou estratégia equivalente e revalidar por transição atômica. `@DisallowConcurrentExecution` isoladamente não coordena RAMJobStore entre instâncias. Múltiplas instâncias podem executar; garantir segurança no banco e evitar chamadas externas duplicadas de escrita. Não introduzir scheduler persistente sem necessidade.

Sem Outbox: existe janela entre commit e publicação. Recuperar pelo prazo persistido no PostgreSQL e reconciliação; aceitar duplicatas e atrasos, não perda silenciosa. Preparar publisher desacoplado para futura integração, sem implementar tabela Outbox paralela. Se RabbitMQ reiniciar, persistência e topologia durável ajudam; se mensagens se perderem, banco + Quartz são fallback. Nenhuma garantia de processamento exatamente aos 15 minutos.

## 14. Melhor Envio

Conta central do Ateliê, credencial/token e escopos mínimos conforme contrato. Ambiente sandbox separado; User-Agent obrigatório conforme documentação. Implementar cotação por loja, seleção e snapshot de preço, prazo, transportadora, serviço, volumes, remetente/destinatário e dados fiscais exigidos. Conferir requisitos de declaração de conteúdo eletrônica (DCe), notas e dados de produtos aplicáveis, sem fabricar documentos.

Shipment lógico único por Order; se transportadora exigir várias etiquetas por volume, representar etiquetas filhas ou rejeitar modalidade não suportada explicitamente antes da cobrança (preferência: suportar filhas). Na preparação, proprietário da loja solicita contratação: validar order PAID/PROCESSING, titularidade e ausência de compra anterior; persistir intenção; inserir frete no carrinho, comprar, gerar e disponibilizar impressão conforme etapas oficiais. Persistir IDs após cada etapa. Não repetir compra cega após timeout; consultar IDs/estado e reconciliar. Se preço real diferir do cotado, registrar divergência; se maior, bloquear contratação automática até análise autorizada, sem cobrar cliente de novo; se menor, registrar diferença sem tratar como comissão automaticamente. Saldo insuficiente ou falha operacional mantém order paga e estoque confirmado, com retry/ação operacional. Não liberar estoque por falha de etiqueta.

Acompanhar rastreio por consulta ou webhook autenticado conforme suporte; mapear eventos sem regressão, atualizar Shipment e Order para SHIPPED/DELIVERED. Com múltiplas etiquetas, entregar Order somente quando todos os volumes forem entregues. URLs de impressão restritas a proprietários/administradores; não expor token do marketplace. Não comprar etiqueta antes da confirmação do PIX.

## 15. Contratos REST internos (propostos)

Adaptar prefixos e convenções de DTOs/erros do projeto. Estes endpoints são do Ateliê, não endpoints dos provedores.

| Método / rota | Acesso e objetivo |
|---|---|
| POST /api/orders/shipping/quotes | cliente: opções por loja para itens e endereço |
| POST /api/orders/checkouts | cliente: cria checkout; Idempotency-Key obrigatório |
| GET /api/orders/checkouts/{id} | cliente dono: estado, pedidos e totais |
| POST /api/orders/checkouts/{id}/cancel | cliente dono: solicita cancelamento idempotente |
| GET /api/orders/checkouts/{id}/payment | cliente dono: estado do pagamento e PIX válido |
| GET /api/orders | cliente ou vendedor: apenas pedidos autorizados, paginado |
| GET /api/orders/{id} | cliente dono ou vendedor da loja |
| POST /api/orders/{id}/shipment/label | vendedor dono: solicita etiqueta idempotente |
| GET /api/orders/{id}/shipment | cliente/vendedor autorizado: rastreio e estado; etiqueta somente vendedor/admin |
| POST /api/orders/webhooks/abacatepay | provedor: autenticação por assinatura/secret |
| POST /api/orders/webhooks/melhorenvio | provedor: se suporte e configuração confirmados |
| POST /api/accounts/stores/{id}/subaccount | proprietário/admin conforme política existente |
| GET /api/accounts/stores/{id}/subaccount | proprietário: status/saldo autorizado |
| POST /api/accounts/stores/{id}/withdrawals | proprietário: saque, Idempotency-Key obrigatório |
| GET /api/accounts/stores/{id}/withdrawals | proprietário: histórico paginado |

Exemplo de requisição local (IDs ilustrativos):

```json
{
  "items": [{"productId":"uuid-produto","skuId":null,"quantity":2}],
  "addressId":"uuid-endereco",
  "shippingSelections":[{"storeId":"uuid-loja","quoteId":"referencia-cotacao","serviceId":"servico"}]
}
```

Resposta conceitual: checkoutId, status, orders [{id, storeId, status, productsAmountInCents, shippingAmountInCents}], totalAmountInCents, payment {id,status,expiresAt,brCode,brCodeBase64}. Não expor detalhes financeiros internos, credenciais ou informações de outros vendedores ao cliente. Vendedor não visualiza pedidos de outras lojas nem dados globais do checkout. Padronizar 400/422 para entrada inválida conforme projeto, 401/403 para autenticação/autorização, 404 para recurso ausente/não visível conforme política, 409 para estoque/conflito/cotação desatualizada/idempotência; 202 para operação incerta/em processamento; 503 para dependência indisponível quando nenhuma operação foi iniciada. OpenAPI com exemplos, erros e estados.

## 16. Segurança, configuração e observabilidade

Reutilizar Spring Security e identidade autenticada; nunca aceitar customerId/store owner como prova de identidade. Autorização por recurso contra IDOR; validar entradas com Bean Validation, limites de itens/quantidade/payload, proteção contra abuso de saque e webhook. Segredos somente variáveis de ambiente/secret store, placeholders em exemplo de configuração. Configuração sugerida: AbacatePay URL/token/secret/chave de verificação conforme docs/taxa esperada; Melhor Envio URL/token/User-Agent; RabbitMQ host/credenciais/topologia; Quartz intervalo; timeouts e retries. Comissão fixa em regra de domínio (5%); validade PIX 900s. Nunca versionar dados reais.

Logs estruturados com checkoutId/paymentId/eventId e códigos de erro; mascarar dados sensíveis. Métricas: pagamentos pendentes vencidos, criação incerta, atraso de expiração, reservas antigas, falhas de webhook, retries/DLQ, divergências financeiras e logísticas. Usar Actuator existente; não expor endpoints administrativos publicamente. Migrations reversíveis quando viável, nunca apagar histórico; documentar execução local, configuração sandbox, operação e recuperação de DLQ/estados incertos.

## 17. Testes e critérios de aceitação

JUnit + Mockito para unidade, Testcontainers PostgreSQL e RabbitMQ para integração; usar mock HTTP (WireMock ou equivalente compatível), sem serviços reais na suíte padrão. Usar Clock injetável, TTL curto apenas em testes, polling com timeout em vez de sleeps longos. Testes sandbox opcionais e explícitos, sem operações reais de produção.

| ID | Cenário / resultado obrigatório |
|---|---|
| A01 | Duas lojas → um Checkout, duas Orders, um PIX e splits corretos, um Shipment por Order |
| A02 | Mais de dez lojas, subconta inativa, entrada inválida ou comissão insuficiente → rejeição sem efeitos |
| A03 | Preço do cliente adulterado → backend usa catálogo; cotação divergente → novo aceite |
| A04 | Item indisponível em checkout multi-loja → rollback de todos os itens/pedidos |
| A05 | Duas compras concorrentes da última unidade → uma reserva, estoque nunca negativo |
| A06 | Mesma chave de idempotência em paralelo → único checkout e única criação PIX; payload diferente → 409 |
| A07 | Webhook válido confirma Payment, Orders, Checkout e reservas atomicamente; duplicatas sem efeitos adicionais |
| A08 | Webhook inválido ou valor divergente → nenhuma confirmação indevida |
| A09 | Expiração confirmada → Payment EXPIRED, Orders CANCELLED, reservas liberadas uma vez |
| A10 | Gateway PENDING/timeout no vencimento → reserva mantida, retry limitado |
| A11 | Job e webhook concorrentes/duplicados → transição consistente, sem estoque duplicado |
| A12 | Pagamento antes do prazo com webhook atrasado → consulta remota confirma venda |
| A13 | Pagamento tardio após cancelamento definitivo → incidente, sem reativação automática |
| A14 | Falha definitiva na criação PIX → liberação; timeout ambíguo → conciliação, sem novo PIX cego |
| A15 | Reinício aplicação, mensagem perdida ou broker indisponível após commit → Quartz recupera |
| A16 | Cancelamento manual pendente sem API de cancelamento → reserva mantida até expiração confirmada |
| A17 | Subconta duplicada e saques concorrentes/idempotentes → sem duplicidade, taxa atribuída à loja |
| A18 | Cotação por loja e frete retido no marketplace; etiqueta somente após pagamento por vendedor autorizado |
| A19 | Timeout de compra de etiqueta → reconciliação sem compra duplicada; falha de logística não cancela venda |
| A20 | Usuário de outra loja/cliente não acessa recursos alheios; snapshots permanecem após alteração de catálogo |
| A21 | Arredondamento por loja, valores mínimos, overflow, frete não comissionado e divergência de tarifa |
| A22 | Webhook antes da persistência do ID remoto, evento fora de ordem e recuperação de evento persistido |
| A23 | Retry/DLQ, ack após commit, redelivery e processamento multi-instância |

### 17.1. Estratégia test-first e qualidade da suíte

Os critérios A01–A23 são requisitos mínimos, não uma lista exaustiva. Derivar testes antes de cada etapa do plano. Usar JUnit (incluindo testes parametrizados), Mockito para colaboradores, mock HTTP para contratos externos e Testcontainers para comportamento real do PostgreSQL/RabbitMQ. Preferir testes de comportamento observável, Arrange–Act–Assert, fixtures pequenas e nomes que indiquem condição e resultado. Não testar getters/setters triviais nem detalhes internos sem valor de regressão; não perseguir percentual de cobertura arbitrário. Validar efeitos persistidos e ausência de efeitos indevidos, não apenas status HTTP ou chamadas de mocks.

| Área | Casos adicionais obrigatórios quando aplicáveis |
|---|---|
| Checkout | Lista vazia, quantidade zero/negativa, SKU inexistente, itens duplicados (normalizar ou rejeitar explicitamente), exatamente 10 e 11 lojas, chave repetida com payload diferente, acesso não autorizado, rollback integral |
| Dinheiro | Limite mínimo exato e um centavo abaixo, arredondamento de meio centavo por loja, soma dos splits, overflow, tarifa superior à comissão estimada, frete excluído da comissão |
| Estoque | Quantidade igual ao estoque, insuficiência de uma unidade, SKU independente, reserva duplicada, confirmação/liberação repetida e corrida entre elas; validar saldo e registros reais |
| PIX e subcontas | Falhas definitivas e ambíguas, timeout, respostas inválidas, divergência de valor, loja sem subconta ativa, resposta duplicada; não repetir operação financeira sem garantia |
| Webhooks | Autenticação inválida conforme contrato, payload malformado, evento duplicado e fora de ordem, evento desconhecido, corrida com cancelamento/expiração |
| Expiração | Instante imediatamente anterior, igual e posterior ao prazo; estado remoto PENDING, PAID, EXPIRED, indisponibilidade, retry esgotado, mensagem duplicada, reinício e falha de publicação |
| Saque | Valor inválido, saldo insuficiente, tarifa, autorização, concorrência e timeout ambíguo |
| Frete | Cotação vencida ou alterada, modalidade inválida, endereço/volume inválido, etiqueta antes do pagamento, tentativa de outra loja, timeout e duplicidade de compra |

Testes de unidade devem exercitar regras reais sem subir contexto Spring quando desnecessário. Testes de integração devem validar migrations, constraints, transações, locks, rollback, concorrência com transações/conexões independentes, e entrega/redelivery de mensagens usando infraestrutura real em containers. Usar barreiras/latches e timeouts para concorrência; não depender de sleeps arbitrários. Verificar contratos HTTP com fixtures derivadas da documentação oficial, erros, timeouts e autenticação; mocks não provam funcionamento real no fornecedor. Testes de controllers devem cobrir validação e segurança quando aplicável. Não substituir PostgreSQL por H2 em testes que dependam de semântica PostgreSQL.

Cada teste deve ser determinístico, isolado, repetível e independente de serviços de produção. Testes de erro devem verificar que não houve efeitos colaterais indevidos (estoque, pagamento, mensagem, registro financeiro). Se infraestrutura de testes estiver indisponível, registrar bloqueio e não declarar GREEN para testes não executados.

Rodar build e suíte relevante antes de cada commit. Rodar suíte completa ao final (`./mvnw verify` se Maven wrapper existente, ou comando do projeto). Não declarar testes aprovados se não foram executados. Se Docker/Testcontainers indisponível, registrar comando, erro e cobertura faltante, sem desativar testes para simular sucesso.

## 18. Plano de implementação e commits locais

Commits pequenos, semanticamente coesos, com código, migrations e testes da mesma mudança. Seguir Conventional Commits se compatível com histórico do projeto; exemplos em inglês para uniformidade, adaptar idioma existente. Não juntar toda implementação em um commit nem fragmentar artificialmente classes dependentes. Cada commit funcional deve compilar e passar os testes pertinentes; não fazer commit de implementação não validada como concluída. O ciclo RED/GREEN/REFACTOR ocorre antes do commit coeso; não é necessário criar commits separados com testes deliberadamente falhando. Registrar no corpo do commit ou relatório a evidência de execução RED e GREEN. Antes de commit: revisar `git diff`, `git diff --check`, executar testes e stage explícito apenas de arquivos próprios; revisar `git diff --cached`. Nunca usar `git add .` indiscriminadamente. Se arquivo contiver mudanças alheias, stage seletivo ou deixar alteração não relacionada intacta. Não sobrescrever trabalho de colegas.

| Etapa | Commit sugerido | Entrega |
|---|---|---|
| 1 | `feat(orders): model checkout and payment history` | Modelo, estados, constraints, migration, testes de persistência |
| 2 | `feat(accounts): support store payment subaccounts` | Provisionamento, validações, integração e testes |
| 3 | `feat(products): implement transactional stock reservations` | Reserva/confirm/release e concorrência |
| 4 | `feat(orders): calculate marketplace commissions and splits` | Valores, mínimo, arredondamento, testes |
| 5 | `feat(orders): integrate shipping quotes with Melhor Envio` | Cotação, seleção, snapshots |
| 6 | `feat(orders): implement idempotent multi-store PIX checkout` | Orquestração, gateway v2, falhas ambíguas |
| 7 | `feat(orders): process payment webhooks and state transitions` | Deduplicação, confirmação, cancelamento e endpoints |
| 8 | `feat(orders): schedule payment expiration with RabbitMQ` | Publisher, consumer, TTL/DLX, retry |
| 9 | `feat(orders): reconcile payment inconsistencies with Quartz` | Recuperação, concorrência e webhooks pendentes |
| 10 | `feat(accounts): implement idempotent subaccount withdrawals` | Saque, tarifa, confirmação/reconciliação |
| 11 | `feat(orders): purchase shipping labels and track shipments` | Etiquetas, rastreio e tratamento de falhas |
| 12 | `test(orders): cover checkout concurrency and recovery flows` | Testes cross-module adicionais escritos antes das correções correspondentes; não postergar testes obrigatórios das etapas anteriores |
| 13 | `docs(orders): document marketplace setup and operations` | OpenAPI, sandbox, configuração, runbook |

Sequência sugerida, não rígida: ajustar dependências para manter cada commit funcional, combinar etapas inseparáveis ou dividir mudanças grandes. Correções descobertas posteriormente podem receber commits `fix(scope): ...` sem reescrever histórico. Se bloqueio impede etapa, avançar apenas em partes independentes e reportar. **Não executar `git push` em nenhuma hipótese.** Usuário revisará e publicará manualmente.

## 19. Definição de pronto e relatório final

Entrega pronta quando o ciclo TDD foi seguido, os contratos por interfaces foram respeitados, os critérios A01–A23 e os casos adicionais da seção 17.1 aplicáveis passam, integrações usam contratos confirmados, migrations e documentação estão presentes, não há segredos ou regressões conhecidas, e commits locais registram progresso. Não chamar integração de pronta quando contrato essencial estiver pendente ou apenas mockado. Informar: branch, resumo por módulo, decisões técnicas tomadas, migrations, endpoints, variáveis novas, comandos e resultados de testes, evidências RED/GREEN por incremento, contratos por interfaces criados/reutilizados, limitações e bloqueios, lista de hashes e mensagens (`git log` dos commits produzidos), estado final de `git status`, mudanças preexistentes preservadas. Confirmar explicitamente que nenhum push foi realizado. Reportar falhas sem mascará-las.

## 20. Referências e pontos de validação obrigatória

Fontes consultadas em 26/11/2026:

- AbacatePay: [PIX transparente](https://www.abacatepay.com/api-pix), [split/subcontas](https://www.abacatepay.com/split-de-pagamento), [marketplaces e limite de subcontas](https://www.abacatepay.com/blog/gateway-de-pagamento-para-marketplace), [webhooks](https://www.abacatepay.com/api/webhooks), [tarifa pública](https://www.abacatepay.com/), [documentação](https://docs.abacatepay.com/).
- Melhor Envio: [conceitos](https://docs.melhorenvio.com.br/docs/conceitos-gerais-do-melhor-envio), [carrinho e dados de produtos/DCe](https://docs.melhorenvio.com.br/reference/inserir-fretes-no-carrinho), [compra e volumes](https://docs.melhorenvio.com.br/docs/compra-de-fretes), [webhooks](https://docs.melhorenvio.com.br/docs/webhooks).
- RabbitMQ: [TTL](https://www.rabbitmq.com/docs/ttl), [DLX](https://www.rabbitmq.com/docs/dlx), [confirms e acknowledgements](https://www.rabbitmq.com/docs/confirms), [quorum queues](https://www.rabbitmq.com/docs/quorum-queues).
- [Quartz](https://www.quartz-scheduler.org/documentation/), [Spring Boot](https://docs.spring.io/spring-boot/), [Testcontainers Java](https://java.testcontainers.org/), [Conventional Commits](https://www.conventionalcommits.org/).

**Ainda não validados integralmente:** contrato de cancelamento antecipado do PIX, idempotência e busca por correlação no provedor, tarifas e semântica exatas de saque, autorização comercial e saldo para split, escopos/logística fiscal da conta Melhor Envio, versões do projeto e estrutura real do repositório. Verificar no código e documentação oficial antes de implementar. As rotas internas, nomes dos estados, intervalo de Quartz, retry, arredondamento e política de divergência de frete são decisões técnicas propostas nesta spec; adaptar somente com justificativa documentada, preservando invariantes. Se uma API não oferecer garantia exigida, falhar de forma segura e relatar, em vez de inventar endpoint ou liberar estoque indevidamente.
