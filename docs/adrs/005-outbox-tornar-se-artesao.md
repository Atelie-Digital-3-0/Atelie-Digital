# ADR 0001: Transactional Outbox para entrega confiável de eventos

* **Status:** Aceito
* **Data:** 2026-11-15
* **Decisores:** Equipe de Arquitetura e Desenvolvimento do Ateliê Digital
* **Escopo / Módulo:** Arquitetura Geral, Mensageria e Integrações Assíncronas

---

## 1. Contexto

* **Problema ou necessidade:** O Ateliê Digital precisa persistir alterações locais e publicar eventos assíncronos sem perder eventos por falhas entre o banco de dados, o RabbitMQ, o Keycloak e o MinIO. É necessário garantir retentativas, rastrear o estado de cada evento e evitar a perda silenciosa de integrações como auditoria, concessão do papel de artesão e exclusão de arquivos.
* **Restrições e premissas:**
    * Aplicação Spring Boot com PostgreSQL como fonte principal de persistência.
    * Arquitetura modular em execução como um único processo.
    * Integrações externas podem ficar temporariamente indisponíveis.
    * Dependências do ambiente acadêmico devem manter uma curva de operação simples.
    * O sistema precisa limitar processamento concorrente e lidar com falhas sem polling manual ou infraestrutura adicional.
* **Alternativas avaliadas:**
    * **Opção A — Publicação direta após o commit:** Publicar mensagens diretamente ao finalizar a operação. Foi descartada porque falhas na publicação podem criar inconsistência entre a transação confirmada e a entrega da mensagem.
    * **Opção B — Jobs ou reconciliação consultando o estado do negócio:** Consultar periodicamente tabelas de lojas, produtos ou auditoria para descobrir integrações pendentes. Foi considerada, mas tornaria cada domínio responsável por seu próprio mecanismo e dificultaria padronização e rastreabilidade.
    * **Opção C — Transactional Outbox:** Persistir o evento na mesma transação que gera o estado de negócio e processá-lo posteriormente por um worker padronizado.

## 2. Decisão

Decidimos adotar o padrão **Transactional Outbox** no schema `integration.outbox_event`.

O `OutboxManagement` persiste eventos em uma transação obrigatória, com payload JSONB, tipo agregado, identificador do agregado e contexto W3C separado do payload. Os eventos possuem estados `PENDING`, `PROCESSING`, `PROCESSED` e `DEAD`.

O `OutboxEventProcessor` reivindica até 20 eventos a cada 5 segundos. Cada evento usa lock otimista com `locked_until`, consulta com `FOR UPDATE SKIP LOCKED` e backoff exponencial de 30 segundos até 3600 segundos. Handlers específicos processam tipos como `STORE_CREATED`, `STORAGE_OBJECT_DELETION_REQUESTED` e `AUDIT_LOG_REGISTER`.

Também são utilizados:
* Retentativas configuráveis por handler.
* Métricas de backlog, idade dos eventos pendentes e resultado do processamento.
* Propagação W3C por `trace_context`.
* Publicação da auditoria no RabbitMQ somente após confirmação do broker.
* Limpeza posterior dos eventos de auditoria já processados.

* **Solução escolhida:** Transactional Outbox com worker agendado, persistência em PostgreSQL, handlers específicos, locks de processamento, backoff exponencial e métricas de observabilidade.
* **Justificativa:** A Outbox mantém atomicidade entre o banco de dados e o registro do evento, permitindo recuperação após indisponibilidade temporária sem alterar os payloads de negócio. Ela oferece um mecanismo único para diversos módulos, controle explícito de tentativas e observabilidade centralizada.

## 3. Consequências

### Positivas (Benefícios)

* Evita perder eventos quando PostgreSQL, RabbitMQ, Keycloak ou MinIO estiverem temporariamente indisponíveis.
* Mantém o estado persistido e fornece estados claros de processamento e falha.
* Permite retry padronizado e backoff sem acoplar a lógica de domínio ao mensageiro.
* Facilita testes de falha e observabilidade por tipo de evento.
* Preserva os contratos existentes separando `trace_context` do JSON de negócio.
* Permite rastrear o processamento assíncrono por spans e métricas.

### Negativas e Trade-offs (Custos e Riscos)

* Introduz consistência eventual entre a operação principal e a integração assíncrona.
* Exige manutenção da tabela, retenção de registros e limpeza dos eventos processados.
* Eventos podem ser entregues mais de uma vez; handlers devem tolerar duplicidade.
* Aumento da complexidade operacional em relação à publicação direta.
* O polling pode atrasar eventos em cargas altas ou falhas prolongadas.

### Mitigações e Próximos Passos

* Padronizar contratos dos eventos e validá-los em testes de integração.
* Garantir idempotência nos handlers externos.
* Criar alertas para backlog antigo e eventos em estado `DEAD`.
* Configurar limites de retenção e monitorar o crescimento da tabela.
* Avaliar uso de publisher confirmado e dead-letter queue para eventos sem entrega.
* Adicionar testes que verifiquem reserva, retry, retry infinito, backoff e propagação de trace.