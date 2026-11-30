# Contrato de integração Orders ↔ Products

O módulo Product é o dono de `ProductCatalog`, `ProductSnapshot` e `StockReservations`, expostos por `br.com.ateliedigital.product.api` e implementados por `ProductOrdersAdapter`. Orders apenas consome essa API; não mantém modelo ou reserva de produto próprios. O bean fornece snapshots independentes das entidades JPA de Product.

`ProductCatalog.find(productId, skuId)` devolve preço atual em centavos, loja, nome, estado, disponibilidade e medidas em gramas e milímetros. Em Products, o `skuId` de Orders corresponde ao UUID de `ProductVariationModel`; quando ele é nulo, o adapter resolve a variação principal. UUID desconhecido ou pertencente a outro produto gera erro. Orders valida estado, preço e dimensões novamente antes de persistir o checkout.

`StockReservations.reserve(checkoutId, items)` participa da transação local de criação do checkout, agrega itens repetidos e bloqueia as variações com `FOR UPDATE` antes de baixar o estoque. `confirm(checkoutId)` finaliza a reserva sem novo débito. `release(checkoutId)` devolve o estoque uma única vez. Repetições equivalentes são idempotentes e transições conflitantes geram erro. O estado fica persistido em `product.stock_reservations` e `product.stock_reservation_items`.

Não há adapter simulado em `src/main`: desenvolvimento, teste integrado e produção usam o catálogo e o estoque PostgreSQL reais. Testes unitários isolados podem usar fixtures mantidas exclusivamente em `src/test`.
