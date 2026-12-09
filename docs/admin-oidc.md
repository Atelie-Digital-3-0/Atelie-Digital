# Acesso administrativo pelo Keycloak

Os painéis `/audit/` e `/grafana/` usam o cliente OIDC público `atelie-web`, com
Authorization Code + PKCE. Somente usuários com a role de realm `ADMIN` entram.
O Audit verifica a assinatura, emissor, cliente, validade e role dos tokens antes
de criar uma sessão de uma hora. O Grafana usa mapeamento estrito de roles e não
oferece login local ou anônimo. O Basic Auth do Nginx foi removido.

## Ambiente local

Use `http://localhost/audit/` e `http://localhost/grafana/`. O navegador é
redirecionado para `http://localhost:8180`, a porta de desenvolvimento do
Keycloak. Mantenha este ambiente restrito ao computador local, pois o login
trafega por HTTP.

Suba `Atelie-Digital` antes de `../observability` para criar a rede
`atelie_default`. O Grafana se conecta às redes do aplicativo e de
observabilidade. Por isso, o login continua funcionando se Nginx ou Keycloak
forem recriados com o Compose principal.

Para métricas e traces do aplicativo, continue usando o overlay:

```bash
docker compose -f compose.yaml -f compose.observability.yaml up -d --no-deps nginx keycloak atelie-core
```

O Audit recebe `KEYCLOAK_PUBLIC_URL=http://localhost:8180`,
`KEYCLOAK_INTERNAL_URL=http://keycloak:8080` e
`AUDIT_PUBLIC_URL=http://localhost`. O Grafana recebe a mesma URL pública e
usa a URL interna para trocar o código por tokens. Ambos usam o realm `atelie`.

## Preparação para produção

Quando houver HTTPS no proxy, publique o Keycloak na porta padrão 443, no
mesmo domínio do aplicativo. Defina as seguintes URLs públicas, sem `:8180`:

No `compose.prod.yaml`, basta definir `DOMAIN=ateliedigital.dev.br`: as URLs do
Keycloak e do backend saem dele. Os demais componentes são configurados à parte.

| Componente | Variável | Exemplo |
| --- | --- | --- |
| Front, no build | `VITE_KEYCLOAK_URL` | `https://ateliedigital.dev.br` |
| Audit | `KEYCLOAK_PUBLIC_URL` | `https://ateliedigital.dev.br` |
| Audit | `AUDIT_PUBLIC_URL` | `https://ateliedigital.dev.br` |
| Audit | `SESSION_COOKIE_SECURE` | `true` |
| Grafana | `KEYCLOAK_PUBLIC_URL` | `https://ateliedigital.dev.br` |
| Grafana | `GRAFANA_ROOT_URL` | `https://ateliedigital.dev.br/grafana/` |

O proxy encaminha `/realms/`, `/resources/` e `/js/` ao Keycloak pela rede
interna. A porta 8180 do Compose de produção está vinculada apenas a
`127.0.0.1`; não deve ser publicada na internet. As URLs de retorno
`/audit/oidc/callback` e `/grafana/login/generic_oauth` já são aceitas pelo
cliente `atelie-web` quando `ATELIE_WEB_ORIGIN` é o domínio público.

Não configure essas URLs HTTPS antes de instalar TLS: o emissor indicado no
token deve ser exatamente o mesmo que os serviços validam.
