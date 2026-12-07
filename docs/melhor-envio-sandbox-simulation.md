# Simulação de entrega no sandbox

Esta opção altera apenas os estados locais de pedidos e envios. Ela não compra nem gera uma etiqueta real no Melhor Envio.

Para ativar em um ambiente de teste, configure `MELHORENVIO_BASE_URL=https://sandbox.melhorenvio.com.br/api/v2/me` e `MELHORENVIO_SANDBOX_SIMULATION_ENABLED=true`. A aplicação recusa iniciar a simulação se a URL não apontar para o sandbox. O padrão é desativado.

Se o token configurado foi emitido no ambiente principal da Melhor Envio, defina também `MELHORENVIO_QUOTE_BASE_URL=https://melhorenvio.com.br/api/v2/me`. Essa URL é usada apenas para calcular fretes; a simulação de etiquetas continua no sandbox. Para cotar no sandbox, use um token emitido no sandbox e deixe `MELHORENVIO_QUOTE_BASE_URL` vazio.

Depois que um pedido estiver **PAID**, o artesão pode gerar uma etiqueta de teste com `POST /api/orders/artisans/{id}/sandbox-label`. O endpoint exige a sessão do dono da loja. A partir de **LABEL_GENERATED**, o worker muda o envio para **SHIPPED** após `MELHORENVIO_SANDBOX_POST_DELAY` (padrão `PT2M`) e para **DELIVERED** após `MELHORENVIO_SANDBOX_DELIVERY_DELAY` (padrão `PT5M` após o envio). A verificação roda a cada `MELHORENVIO_SANDBOX_POLL_MS` (padrão 30000 ms).

Os estados do pedido acompanham os estados do envio. A simulação pode ser usada para testar avaliações após a entrega.
