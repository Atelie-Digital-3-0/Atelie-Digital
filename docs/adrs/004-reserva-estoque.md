# ADR 04: Reserva de Estoque

- **Status:** Aceito
- **Data:** 2026-11-27
- **Decisores:** Arôldo Carlos
- **Escopo / Módulo:** Pedidos, em integração com Produtos

## 1. Contexto

Dois clientes podem tentar comprar a última unidade de uma variação ao mesmo tempo. A disponibilidade exibida no catálogo ou no carrinho pode mudar antes da criação do pedido. Por isso, uma consulta prévia ao estoque não basta para decidir qual compra será atendida.

- **Problema ou necessidade:** Impedir que checkouts concorrentes consumam a mesma unidade e garantir que uma reserva seja confirmada ou devolvida uma única vez.
- **Restrições e premissas:** Pedidos e Produtos usam o mesmo PostgreSQL. O módulo Produtos é responsável pelo estoque; Pedidos acessa essa responsabilidade pela interface `StockReservations`. A cobrança PIX ocorre fora da transação do banco e pode permanecer pendente ou exigir reconciliação.
- **Alternativas avaliadas:**
    - **Validar apenas o saldo antes de criar o pedido:** Simples, mas duas requisições poderiam ler a mesma unidade disponível e concluir a compra.
    - **Manter a reserva em memória ou no Redis:** Evitaria parte da disputa entre requisições, mas exigiria sincronizar esse estado com o estoque e com a transação do checkout.
    - **Persistir a reserva no PostgreSQL com bloqueio da variação:** Mantém a decisão de estoque junto dos dados transacionais do projeto e funciona entre instâncias da aplicação.

## 2. Decisão

**Decidimos reservar o estoque no PostgreSQL durante a transação de criação do checkout.** O módulo Pedidos chama `StockReservations.reserve(checkoutId, items)`, implementado pelo módulo Produtos. A reserva agrupa quantidades repetidas, bloqueia as variações com `SELECT ... FOR UPDATE`, verifica o saldo e o reduz na mesma transação em que o checkout e seus pedidos são persistidos. Se a transação falhar, a baixa é revertida.

O módulo Produtos registra a reserva e seus itens em `product.stock_reservations` e `product.stock_reservation_items`. O `checkoutId` identifica a operação: uma repetição equivalente da reserva é idempotente; uma tentativa conflitante é rejeitada.

Após a criação do PIX, o estoque continua reservado enquanto o pagamento estiver pendente ou seu resultado for incerto. Quando o pagamento é confirmado, Pedidos chama `confirm(checkoutId)`, que finaliza a reserva sem nova baixa. Diante de rejeição definitiva, expiração ou cancelamento **confirmado pelo provedor**, Pedidos chama `release(checkoutId)`, que devolve o saldo uma única vez.

Essa escolha usa a divisão de responsabilidades já estabelecida em orders-products-integration.md (docs/orders-products-integration.md): Pedidos coordena o checkout e o pagamento; Produtos controla o saldo e o ciclo de vida da reserva.

## 3. Consequências

### Positivas

- Duas compras concorrentes não conseguem consumir a última unidade da mesma variação.
- A reserva e a criação do checkout participam da mesma transação local.
- O estado persistido permite confirmar ou liberar a reserva de forma idempotente, inclusive após reinício da aplicação.
- Pedidos não precisa alterar diretamente as tabelas de estoque de Produtos.

### Negativas e trade-offs

- O bloqueio da variação pode aumentar a espera em produtos muito disputados.
- Uma cobrança PIX pendente ou de resultado incerto mantém unidades indisponíveis até a reconciliação.
- O fluxo exige tratamento explícito das transições entre reserva, confirmação e liberação.

### Mitigações e próximos passos

- Manter as chamadas HTTP ao provedor de pagamento fora das transações que bloqueiam registros no banco.
- Usar a reconciliação de pagamentos para resolver cobranças pendentes e liberar estoque somente quando houver confirmação de um estado terminal.
- Preservar testes de concorrência no PostgreSQL real: o teste atual verifica que, para uma única unidade, apenas uma de duas reservas simultâneas é aceita.
- Acrescentar um teste integrado de rollback completo para checkout com itens de múltiplas lojas, lacuna registrada na revisão de implementação (docs/orders-implementation-review.md).