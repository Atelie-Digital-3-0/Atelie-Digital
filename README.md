# 🎨 Microsserviço do Core - Ateliê Digital

O Ateliê Digital é um sistema web que funciona como um marketplace exclusivo para produtos artesanais. O objetivo da plataforma é conectar diretamente os artesãos independentes aos consumidores, oferecendo ferramentas para que os vendedores gerenciem seus negócios e os clientes encontrem produtos com facilidade e segurança.

Neste repositório encontra-se o microsserviço do back-end central (core) do **Ateliê Digital**. Nele ficam as regras de negócio de contas, lojas, catálogo, carrinho, checkout com pagamento dividido entre lojas, pedidos, saques e geração dos logs para auditoria.

O projeto é um **monolito modular** em Spring Boot, estruturado com Spring Modulith. Os módulos conversam entre si por APIs públicas em processo, sem HTTP. Cada módulo é dono do próprio schema no PostgreSQL.

## 📑 Sumário

- [O que o core faz](#-o-que-o-core-faz)
- [Tecnologias](#-stack)
- [Arquitetura](#%EF%B8%8F-arquitetura)
- [Como rodar localmente](#-como-rodar-localmente)
- [Configuração](#%EF%B8%8F-configuração)
- [API](#-api)
- [Testes](#-testes)
- [Observabilidade](#-observabilidade)
- [Deploy](#-deploy)
- [Documentação](#-documentação)

## 🧩 O que o core faz

| Módulo | Responsabilidade |
|---|---|
| `accounts` | Perfil de negócio da conta, endereços com consulta de CEP (ViaCEP), subcontas de recebimento das lojas e saques. Credenciais e papéis ficam no Keycloak. |
| `store` | Cadastro e gestão das lojas dos artesãos (com armazenamento no MinIO) e categorias. |
| `product` | Catálogo (produtos, variações, imagens), busca, favoritos, avaliações e reserva de estoque. |
| `cart` | Carrinho de cada usuário, guardado no Redis e validado contra o catálogo. |
| `orders` | Checkout multi-loja, pagamento via PIX no AbacatePay com split entre lojas, cotação de frete no Melhor Envio, expiração de pagamentos pelo RabbitMQ e reconciliação periódica pelo Quartz. |
| `audit` e `outbox` | Trilha de auditoria das operações sensíveis e entrega confiável de eventos, pelo padrão Transactional Outbox. |
| `storage` | Upload e remoção de arquivos no MinIO (limite de 5 MB por arquivo). |
| `security` e `observability` | Resource server OAuth2/JWT, CORS, traces, logs estruturados e métricas. |

## 🧰 Tecnologias

- **Java 21** e **Spring Boot 4.1** (Web MVC, Data JPA, Security, Validation, Actuator)
- **Spring Modulith** para a modularização
- **PostgreSQL 16**, com migrações **Flyway** (um schema por módulo; o Hibernate roda com `ddl-auto: validate`)
- **Keycloak 26** para identidade (OAuth2/OIDC, login com Google, papéis `CLIENT`, `ARTISAN` e `ADMIN`)
- **Redis 7** para os carrinhos
- **RabbitMQ 4** para mensageria (expiração de pagamentos e eventos de auditoria)
- **Quartz** para a reconciliação de pagamentos
- **MinIO** (compatível com S3) para imagens
- **AbacatePay** (pagamento PIX e saques), **Melhor Envio** (frete) e **ViaCEP** (CEP)
- **SMTP Gmail** e **MailPit** para envio de e-mail em produção e em desenvolvimento
- **OpenTelemetry**, **Micrometer/Prometheus**, **Loki** e **Pyroscope** para observabilidade
- **MapStruct**, **Lombok** e **springdoc-openapi** (Swagger UI)
- **JUnit 5**, **Testcontainers**, **JaCoCo** e **PIT** (teste de mutação)

## 🏗️ Arquitetura

```
src/main/java/br/com/ateliedigital/
├── accounts/        # contas, endereços, subcontas e saques
├── store/           # lojas e categorias
├── product/         # catálogo, favoritos, avaliações e estoque
├── cart/            # carrinho (Redis)
├── orders/          # checkout, pagamento, frete, jobs e mensageria
├── audit/           # modelo e publicação da trilha de auditoria
├── outbox/          # Transactional Outbox (worker e retentativas)
├── storage/         # integração com o MinIO
├── security/        # SecurityConfiguration (JWT, rotas públicas, CORS)
├── observability/   # filtros, métricas, log JSON e traces
├── config/          # OpenAPI
└── exceptions/      # tratamento global de erros (ApiError)
```

Pontos centrais:

- **Autenticação:** a API valida o JWT emitido pelo Keycloak (realm `atelie`). O dono dos dados é sempre o `sub` do token, e o cliente nunca informa o ID da conta. Quem se cadastra pelo Keycloak ou pelo Google, mas ainda não tem conta local, recebe `403 ACCOUNT_INCOMPLETE` até completar o cadastro.
- **Eventos confiáveis:** alterações locais e eventos assíncronos (auditoria, concessão do papel de artesão, exclusão de arquivos) passam pela outbox, para que nada se perca entre o banco, o RabbitMQ, o Keycloak e o MinIO.
- **Estoque:** o checkout reserva as unidades com bloqueio no banco. A reserva é confirmada ou devolvida uma única vez.
- **Pagamentos:** o PIX é gerado com split entre as lojas. O webhook do AbacatePay, a expiração via RabbitMQ e o job de reconciliação mantêm o estado do pedido consistente.

Algumas decisões importantes de arquitetura estão registradas em [`docs/adrs`](docs/adrs).

## 🚀 Como rodar localmente

### 📋 Pré-requisitos

- JDK 21
- Docker e Docker Compose (também usados pelos testes de integração)
- Não precisa instalar o Maven, porque o projeto usa o Maven Wrapper (`mvnw`)

### 👣 Passo a passo

1. Crie o arquivo de ambiente a partir do modelo:

   ```bash
   cp .env.example .env
   ```

   O `.env` não é versionado. Ajuste os valores se precisar. 

2. Suba primeiro a infraestrutura compartilhada, a partir do repositório `infra`:

   ```bash
   cd ../infra
   cp .env.example .env   # somente na primeira configuração
   docker compose --env-file .env -f compose.yml up -d postgres redis rabbitmq keycloak-db keycloak mailpit minio minio-init rabbitmq-auth-init
   ```

   Configure também `audit/.env` e `observability/.env` conforme os exemplos se for iniciar esses serviços. O Keycloak importa o realm de desenvolvimento e usa o tema próprio do Ateliê.

3. Volte ao repositório Core e inicie a aplicação e o Nginx:

   ```bash
   cd ../Atelie-Digital
   ./mvnw spring-boot:run        # Windows: mvnw.cmd spring-boot:run
   ```

   Para executar Core e Nginx em containers, use `docker compose --env-file .env -f compose.yml up -d --build`. Ao rodar fora do Docker, a aplicação lê o `.env` automaticamente e sobe em `http://localhost:8080`; as migrações Flyway rodam na inicialização. As redes Docker externas precisam existir, então a infraestrutura deve ser iniciada antes.

   Se os logs do Core mostrarem `password authentication failed for user "atelie"` com um volume PostgreSQL existente, aplique a sincronização segura descrita em [`../infra/README.md`](../infra/README.md). Não apague o volume para corrigir credenciais.

### 🔌 Serviços locais

| Serviço | Endereço |
|---|---|
| API | http://localhost:8080 |
| Swagger UI | http://localhost:8080/swagger-ui/index.html |
| Keycloak | http://localhost:8180 (admin: `KEYCLOAK_ADMIN` / `KEYCLOAK_ADMIN_PASSWORD`) |
| Mailpit (e-mails do Keycloak no ambiente de desenvolvimento) | http://localhost:8025 |
| RabbitMQ (painel) | http://localhost:15672 |
| MinIO (API) | http://localhost:9000 |
| MinIO (console) | porta `MINIO_CONSOLE_PORT` (9002 no `.env.example`; sem a variável, 9001) |

As portas seguem as variáveis do `.env`.

### 🐳 Imagem Docker

```bash
docker build -t atelie-core .
```

A imagem expõe a porta `8080` (API) e a `8081` (Actuator e Prometheus, só para a rede interna).

## ⚙️ Configuração das variáveis de ambiente

Toda a configuração vem de variáveis de ambiente, com defaults de desenvolvimento em `src/main/resources/application.yml`. O `.env.example` documenta cada uma. Os grupos principais:

| Grupo | Variáveis |
|---|---|
| Banco | `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` |
| Redis | `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` |
| Keycloak | `KEYCLOAK_BASE_URL`, `KEYCLOAK_REALM`, `KEYCLOAK_ISSUER_URI`, `KEYCLOAK_AUDIENCE`, `KEYCLOAK_ROLES_CLIENT_ID`, `KEYCLOAK_ROLES_CLIENT_SECRET` |
| CORS | `CORS_ALLOWED_ORIGINS` |
| MinIO | `MINIO_ENDPOINT_URL`, `MINIO_PUBLIC_URL`, `MINIO_ACCESS_KEY`, `MINIO_SECRET_KEY`, `MINIO_BUCKET` |
| SMTP | `SMTP_HOST`, `SMTP_PORT`, `SMTP_FROM`, `SMTP_USERNAME`, `SMTP_PASSWORD` |
| RabbitMQ | `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`, `RABBITMQ_VHOST` |
| Pagamento | `ABACATEPAY_TOKEN`, `ABACATEPAY_WEBHOOK_SECRET`, `ABACATEPAY_WEBHOOK_SIGNING_KEY`, `EXPECTED_PIX_FEE_CENTS` |
| Frete | `MELHORENVIO_BASE_URL`, `MELHORENVIO_TOKEN`, `MELHORENVIO_USER_AGENT` |
| Auditoria | `AUDIT_PUBLISH_ENABLED`, `AUDIT_CLEANUP_ENABLED`, `AUDIT_CLEANUP_INTERVAL_MS`, `AUDIT_CLEANUP_RETENTION` |
| Observabilidade | `DEPLOYMENT_ENVIRONMENT`, `MANAGEMENT_PORT`, `OTEL_EXPORTER_OTLP_ENDPOINT`, `PYROSCOPE_ENABLED` |

## 🌐 API

A documentação interativa (OpenAPI) fica no Swagger UI. As rotas principais:

| Prefixo | Assunto | Acesso |
|---|---|---|
| `/api/accounts` | Cadastro, conta (`/me`), endereços e CEP, subconta e saques das lojas | Cadastro é público; o restante exige token |
| `/api/stores` | Lojas e categorias | `GET` público; criar loja exige login (quem cria vira `ARTISAN`); editar e remover exige `ARTISAN` |
| `/api/products`, `/api/stores/{id}/products` | Catálogo e busca | `GET` público |
| `/api/favorites`, `/api/reviews` | Favoritos e avaliações | `GET` das avaliações é público |
| `/api/carts` | Carrinho | `CLIENT` e `ARTISAN` |
| `/api/orders/checkouts` | Cotação de frete, checkout, pagamento PIX e cancelamento | Autenticado |
| `/api/orders` | Pedidos do cliente e das lojas do artesão (`/artisans`) | Autenticado |
| `/api/orders/webhooks/abacatepay`, `/api/accounts/webhooks/abacatepay/withdrawals` | Webhooks do AbacatePay | Públicos; validados por assinatura |
| `/api/audit`, `/api/admin` | Administração e auditoria | `ADMIN` |

Os dados trafegam em JSON com campos em `snake_case`. A pasta [`postman/`](postman) traz coleções prontas para testes de integração da API.

## 🧪 Testes

```bash
./mvnw verify
```

Roda os testes unitários, de API e de integração. **O Docker precisa estar ativo**, porque os testes de integração usam Testcontainers (PostgreSQL e Redis). Use `./mvnw clean verify` depois de trocar de branch: um arquivo obsoleto em `target/classes` pode derrubar o Flyway. O relatório de cobertura do JaCoCo sai em `target/site/jacoco/`, e o build **falha** se a cobertura ficar abaixo do mínimo (`jacoco:check`: 85% de instruções e 65% de ramos no total, 50% de instruções por pacote).

Teste de mutação dos módulos `cart` e `product` (PIT, operadores `STRONGER`):

```bash
./mvnw test-compile org.pitest:pitest-maven:mutationCoverage
```

Usa só os testes unitários (não precisa de Docker): `*IntegrationTest`, `*JpaTest` e os pacotes de teste `product.integration` e `product.testsupport` ficam de fora. O build falha se o escore ficar abaixo de 93% (`mutationThreshold` no `pom.xml`). O relatório sai em `target/pit-reports/`, e o plano e os resultados estão em [`docs/testes-mutacao-produto.md`](docs/testes-mutacao-produto.md).

Os testes em `src/test/java` seguem a divisão por módulo do código.

Documentação de testes:

- [`docs/RELATORIO_TESTES_ENTREGA_2.md`](docs/RELATORIO_TESTES_ENTREGA_2.md): relatório consolidado da 2ª entrega (plano, evidências, mutação, regressão, incidentes e resumo)
- [`docs/plano-de-teste.md`](docs/plano-de-teste.md): plano de teste do sistema
- [`docs/teste-de-regressao.md`](docs/teste-de-regressao.md): alteração de regra do carrinho e regressão
- [`docs/testes-mutacao-produto.md`](docs/testes-mutacao-produto.md) e [`docs/testes-unitarios-carrinho.md`](docs/testes-unitarios-carrinho.md): testes unitários e de mutação
- [`docs/casos-de-teste.csv`](docs/casos-de-teste.csv): lista completa de casos de teste

### 🔁 Integração contínua

O workflow [`.github/workflows/ci.yml`](.github/workflows/ci.yml) roda a cada pull request para `develop` e `main`. Ele executa `./mvnw verify` com variáveis fictícias, o teste de mutação e publica os relatórios de cobertura, mutação e testes.

## 📊 Observabilidade

O core segue o contrato do repositório `Atelie-Digital-observability`: traces e logs via OTLP, métricas por scrape do Prometheus e profiling contínuo opcional (Pyroscope).

- Os logs em produção saem em JSON estruturado, com `trace_id` e `span_id`.
- O Actuator fica numa **porta de gestão isolada** (`MANAGEMENT_PORT`, padrão 8081), que nunca deve ser publicada. Expõe `/actuator/health/*` e `/actuator/prometheus`.
- Sem `OTEL_EXPORTER_OTLP_ENDPOINT`, nada é exportado, que é o comportamento padrão de testes e IDE.

Para subir a infraestrutura conectada à stack de observabilidade, que precisa estar no ar antes porque cria a rede `atelie-observability-net`:

```bash
docker compose -f compose.yaml -f compose.observability.yaml up -d
```

Os detalhes estão em [`docs/observability-integration.md`](docs/observability-integration.md).

## 📦 Deploy

A produção usa `compose.prod.yaml`, com o Keycloak em modo `start`, o realm de produção (`realm-atelie-prod.json`, SMTP real) e um PostgreSQL dedicado para o Keycloak. As variáveis obrigatórias fazem o compose abortar se estiverem vazias.

```bash
docker compose -f compose.prod.yaml --env-file .env up -d
# com observabilidade:
docker compose -f compose.prod.yaml -f compose.prod.observability.yaml --env-file .env up -d
```

O Nginx (`infra/nginx`) faz o proxy da API, do Keycloak e do front-end.

## 📚 Documentação

| Documento | Conteúdo |
|---|---|
| [`docs/adrs`](docs/adrs) | Decisões de arquitetura: gateway de pagamento, frete, interceptador de conta incompleta, reserva de estoque e Transactional Outbox |
