# Contrato de integração Orders ↔ Products

O módulo Products implementará `ProductCatalog` e `StockReservations` definidos em `br.com.ateliedigital.orders.products`. As implementações definitivas devem ser beans Spring e fornecer snapshots independentes das entidades JPA de Products.

`ProductCatalog.find(productId, skuId)` devolve preço atual em centavos, loja, nome, estado, disponibilidade e medidas em gramas e milímetros. SKU nulo representa produto sem variação. SKU desconhecido ou pertencente a outro produto deve gerar erro. Orders valida estado, preço e frete novamente antes de persistir o checkout.

`StockReservations.reserve(checkoutId, items)` deve ser atômico com a transação local de criação do checkout, mesmo em concorrência. Itens repetidos devem ter quantidades agregadas com verificação de overflow. `confirm(checkoutId)` finaliza uma reserva sem novo débito. `release(checkoutId)` devolve o estoque uma única vez. Repetições equivalentes são idempotentes e transições conflitantes geram erro. A implementação definitiva deve persistir o histórico e provar essas garantias em PostgreSQL.

`InMemoryProductsAdapter` é ativado exclusivamente pelos perfis Spring `dev` e `test`. Os UUIDs fixos `PRODUCT_A`, `PRODUCT_B`, `SKU_B` e `PRODUCT_INACTIVE` existem para cenários locais. O adapter usa sincronização em memória e perde todo o estado quando a aplicação reinicia. Seus testes não comprovam as garantias transacionais da implementação definitiva.

Na ausência de implementação real em produção, os fluxos que exigem Products devem falhar durante a criação do bean dependente ou rejeitar a operação, sem utilizar dados simulados.
