# ADR 001: Mudança do gateway de pagamento para o Abacate Pay

* **Status:** Aceito
* **Data:** 2026-11-04
* **Decisores:** Arôldo Carlos e Renata Ferreira
* **Escopo / Módulo:** Orders

---

## 1. Contexto

* **Problema ou necessidade:** O prazo para finalização do desenvolvimento contemplava a priore três semanas. Somado a isso, o gateway escolhido, Mercado Pago, apresenta documentação incompleta, dificultando o acesso a todos os dados necessários para implementação de todos os requisitos necessários para utilizar o split de pagamentos entre as lojas. 
* **Restrições e premissas:** Curva de aprendizado da equipe e prazo de entrega curto.
* **Alternativas avaliadas:**
    * **Opção A (Manter o Mercado Pago):** Utilizar o integrador Mercado Pago com a API Orders com split manual feito pelos gestores do Ateliê Digital. 
    * **Opção B (Trocar o gateway para o Abacate Pay):** O Abacate Pay mostrou a princípio ter uma documentação completa e bem definida para a integração com a API de pagamento, sendo o split de pagamento feito de forma simples através da criação de subcontas.

## 2. Decisão

* **Solução escolhida:** Decidimos adotar o Abacate Pay depois de um estudo da documentação técnica feito pelo gerente de infraestrutura. 
* **Justificativa:** A opção atendeu melhor ao contexto pois permitiu estabelecermos uma arquitetura para as transações financeiras dos usuários com o split de pagamento automático através de subcontas criadas para cada artesão. 

## 3. Consequências

### Positivas (Benefícios)
* Split de pagamento automático entre as lojas que tiveram produtos vendidos dentro do pedido do cliente;
* Retenção da taxa da loja na conta do Ateliê Digital;
* Facilidade de desenvolvimento.

### Negativas e Trade-offs (Custos e Riscos)
* Taxa financeira por transação recebida pelo Abacate Pay alta, sendo R$2,50 por pedido;
* É uma plataforma desconhecida por usuário comuns, trazendo mais desconfiança para eles.

### Mitigações e Próximos Passos
* Implantar o ambiente de produção de pagamentos permitindo pagamentos reais;
* Criar testes de E2E automatizados para validar os fluxos críticos.