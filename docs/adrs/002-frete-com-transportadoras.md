# ADR 002: Cotação do frete por transportadoras

* **Status:** Aceito
* **Data:** 2026-11-15
* **Decisores:** Arôldo Carlos
* **Escopo / Módulo:** Orders

---

## 1. Contexto

* **Problema ou necessidade:** Enviar os pedidos para os clientes por meio de diferentes opções logísticas.
* **Restrições e premissas:**
    * Dependência do funcionamento do gateway de cotação de frete, o Melhor Envio.
    * Um mesmo checkout pode reunir produtos de várias lojas, cada uma com o seu próprio endereço de origem.
    * O cálculo depende do CEP da loja, do CEP do cliente e das dimensões, do peso, do preço e da quantidade de cada produto.
* **Alternativas avaliadas:**
    * **Opção A (Envio apenas via Correios):** Mais código delegado ao nosso próprio sistema e o artesão fazendo todo o processo de envio para que os Correios realizem a entrega.
    * **Opção B (Integrar diversas transportadoras pelo Melhor Envio):** Retornar no nosso sistema diversas possibilidades de envio, com mais opções de frete por meio de transportadoras diferentes.

## 2. Decisão

* **Solução escolhida:** Decidimos adotar a Opção B, integrando o Melhor Envio para retornar o cálculo de frete das diferentes transportadoras.
* **Justificativa:** Com uma única integração, o cliente compara opções de preço e prazo de várias transportadoras, sem que o Ateliê Digital precise integrar cada uma delas nem calcular o frete no próprio sistema.

### 2.1 Aplicação no Ateliê Digital

* O módulo Orders acessa o provedor pela interface `ShippingGateway`, implementada por `MelhorEnvioShippingGateway`, que chama o endpoint `/shipment/calculate`.
* O cliente autenticado solicita a cotação em `POST /api/orders/checkouts/quotes`, informando os itens e o endereço de entrega.
* É feita **uma cotação por loja**, usando o endereço da loja como origem. Se alguma loja não tiver opção de envio disponível, a cotação inteira falha.
* Os dados dos produtos vêm do catálogo no servidor. O preço do produto é enviado como valor do seguro.
* Cada opção retornada é salva em `orders.shipping_quotes`, com o preço, os endereços de origem e destino e a resposta do provedor. O valor e o prazo usados são os campos `custom_price` e `custom_delivery_time`; serviços sem `custom_price` são ignorados.
* A cotação **vale por 5 minutos**. No checkout, o cliente escolhe uma opção por loja, e o sistema confere se ela ainda é válida e se o cliente, a loja, o endereço, os itens e o serviço são os mesmos. O valor do frete nunca é informado pelo cliente.
* O frete compõe o total pago, mas não entra na base da comissão nem no repasse à loja: o valor fica retido na conta do Ateliê Digital.
* A configuração usa as variáveis `MELHORENVIO_BASE_URL`, `MELHORENVIO_TOKEN` e `MELHORENVIO_USER_AGENT`. Por padrão, a URL aponta para o ambiente *sandbox*.

## 3. Consequências

### Positivas (Benefícios)
* Mais opções de frete, preço e prazo para o cliente, por meio de transportadoras diferentes;
* Uma única integração para consultar várias transportadoras;
* Cotações salvas no servidor impedem a alteração do valor do frete e preservam o histórico do que foi cotado;
* A interface `ShippingGateway` isola o provedor, o que facilita os testes e uma eventual troca.

### Negativas e Trade-offs (Custos e Riscos)
* Dependência de um serviço externo: se o Melhor Envio estiver indisponível, não é possível cotar o frete e, portanto, iniciar um novo checkout;
* É feita uma chamada ao provedor para cada loja, em sequência, o que aumenta o tempo de resposta em compras com várias lojas;
* A validade curta pode obrigar o cliente a cotar novamente se demorar a concluir a compra;
* A compra de etiquetas, a impressão e o rastreio ainda não foram implementados;
* Os dados salvos na cotação não são suficientes para contratar o envio: faltam dados fiscais, documentos e contatos completos, além da garantia de todos os volumes.

### Mitigações e Próximos Passos
* Os testes `MelhorEnvioShippingGatewayTest`, `ShippingQuoteJpaTest` e `ShippingQuoteFlowJpaTest` são voltados à integração e ao fluxo de cotação;
* Antes de expor a compra de etiquetas, capturar e validar os dados exigidos pelo Melhor Envio e salvar os identificadores de carrinho por volume;
* Tratar o tempo esgotado na compra consultando o pedido remoto, sem repetir a requisição às cegas, e suspender a compra automática se o custo for maior que o cotado;
* Implementar o rastreio e a impressão das etiquetas;
* Configurar a conta central do Melhor Envio com carteira e credenciais próprias antes de comprar etiquetas em produção.
