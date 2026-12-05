# ADR 003: Interceptador para bloquear usuários sem cadastro completo

* **Status:** Aceito
* **Data:** 2026-11-19
* **Decisores:** Renata Ferreira
* **Escopo / Módulo:** Accounts / Autenticação

---

## 1. Contexto

* **Problema ou necessidade:** Quem se cadastra pela tela do Keycloak ou entra com o Google já recebe um token válido, mas ainda não possui conta no banco local (`accounts.accounts`). Sem um bloqueio, esse usuário conseguiria chamar rotas protegidas da API sem ter informado os dados necessários, como o CPF. Era preciso impedir esse acesso e indicar ao front-end que o usuário deve completar o cadastro.
* **Restrições e premissas:**
    * A autenticação é delegada ao Keycloak e a API atua como *resource server* OAuth2/JWT. A conta local é ligada ao usuário pelo `sub` do token (`keycloak_id`).
    * O cadastro feito por `POST /api/accounts` já cria a conta local. Os demais caminhos só a criam em `PUT /api/accounts/me/complete`.
    * A verificação roda nas requisições autenticadas, portanto não deve gerar uma consulta ao banco a cada chamada.
    * As rotas públicas e as necessárias para completar o cadastro precisam continuar acessíveis.
* **Alternativas avaliadas:**
    * **Opção A (Verificação em cada controller ou service):** Cada funcionalidade confere se a conta existe. É explícita, mas repete código em vários módulos e uma rota nova pode ficar desprotegida por esquecimento.
    * **Opção B (Resolver no Keycloak):** Exigir os dados no cadastro do Keycloak ou marcar no token que o cadastro foi concluído. Evita a consulta na API, mas aumenta a configuração do realm e exige manter o Keycloak sincronizado com o banco local.
    * **Opção C (Interceptador central na API):** Um único `HandlerInterceptor` do Spring MVC verifica a conta local antes de a requisição chegar ao controller.

## 2. Decisão

* **Solução escolhida:** Decidimos adotar um interceptador central, o `AccountCompletionInterceptor` (pacote `accounts/security`), registrado em `/api/**` pela classe `AccountCompletionConfiguration`.

### 2.1 Critério de cadastro completo

O cadastro é considerado completo quando existe uma linha em `accounts.accounts` com o `keycloak_id` igual ao `sub` do token (`AccountRepository.existsByKeycloakId`). O interceptador não valida campo a campo e não exige que a conta tenha endereço.

### 2.2 Resposta ao usuário bloqueado

A API responde **`403 Forbidden`**, no formato `ApiError`, com `"message": "ACCOUNT_INCOMPLETE"`. Esse valor é um contrato estável com o front-end, que deve direcionar o usuário ao formulário de `PUT /api/accounts/me/complete`. Se o `sub` do token não for um UUID, a resposta é `401`.

### 2.3 Requisições liberadas

| Requisição | Motivo |
|---|---|
| Sem token JWT | O controle de acesso anônimo é responsabilidade da `SecurityConfiguration`. |
| Usuários `ADMIN` | Não possuem conta de cliente. |
| Método `OPTIONS` | Requisições de *preflight* do CORS. |
| `GET /api/accounts/me` | O front consulta a situação da conta (`404` quando ainda não existe). |
| `PUT /api/accounts/me/complete` | É a própria rota que completa o cadastro. |
| `GET /api/accounts/me/addresses/cep/*` | A consulta de CEP preenche o formulário de cadastro. |
| `POST /api/accounts` | Cadastro público. |
| `GET /api/home/**`, `/api/products/**`, `/api/stores/**`, `/api/reviews/**` | Vitrine pública para leitura. |
| `POST /api/products/me/favorites` | Rota pública na `SecurityConfiguration`. |

As exceções são definidas por **método e caminho** na lista `EXEMPT_ROUTES`. Assim, liberar `GET /api/accounts/me` não libera o `PATCH` no mesmo caminho.

### 2.4 Cache das contas existentes

* Contas confirmadas ficam em um cache local em memória (Caffeine), por instância da aplicação.
* **Somente a existência é armazenada, nunca a ausência.** Assim, o usuário é liberado já na requisição seguinte à conclusão do cadastro.
* A configuração fica em `application.yml`, no prefixo `atelie.account-completion`:

| Propriedade | Padrão | Descrição |
|---|---|---|
| `cache-ttl` | `5m` | Tempo, contado a partir da escrita, em que a conta confirmada dispensa nova consulta. |
| `cache-max-size` | `10000` | Número máximo de contas em cache. O valor `0` desativa o cache. |

* O cache publica métricas com o nome `account-completion`, usadas para acompanhar a taxa de acerto (*hit ratio*).

### 2.5 Justificativa

O interceptador concentra a regra em um único ponto, e toda rota nova em `/api/**` já nasce protegida, a menos que seja incluída nas exceções. Ele é executado depois do Spring Security, quando o usuário e seus papéis já estão disponíveis, e o erro segue o mesmo formato dos demais erros da API. A solução não depende de mudanças no Keycloak, e o cache reduz o custo da verificação.

## 3. Consequências

### Positivas (Benefícios)
* Usuários vindos do Keycloak ou do Google não usam as rotas protegidas sem ter uma conta local;
* Regra centralizada, sem repetição de código nos outros módulos;
* Código de erro único e previsível para o front-end;
* Menos consultas ao banco para contas já confirmadas.

### Negativas e Trade-offs (Custos e Riscos)
* A lista `EXEMPT_ROUTES` precisa ser mantida manualmente alinhada à `SecurityConfiguration`;
* Os curingas das rotas públicas também liberam rotas `GET` que exigem autenticação sob o mesmo prefixo, como `GET /api/stores/me`. Nelas, a proteção depende apenas das regras da própria rota;
* Há uma consulta ao banco em cada requisição verificada enquanto a conta não estiver em cache;
* Como o cache é local, uma conta removida do banco continua sendo aceita até o fim do TTL, e cada instância mantém o seu próprio cache;
* O critério baseado na existência da conta não detecta uma conta que exista com dados faltantes.

### Mitigações e Próximos Passos
* Os testes unitários em `AccountCompletionInterceptorTest` cobrem o bloqueio, as principais exceções, o acesso de administradores e anônimos e o comportamento do cache;
* Ao tornar uma rota pública na `SecurityConfiguration`, atualizar também a lista `EXEMPT_ROUTES`;
* Avaliar a substituição dos curingas por rotas mais específicas;
* Caso a remoção de contas seja implementada, invalidar a entrada correspondente no cache.
