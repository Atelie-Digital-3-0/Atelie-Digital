package br.com.ateliedigital.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Testes unitarios (sem contexto Spring) das regras com logica de {@link SecurityConfiguration}: a conversao dos
 * papeis do JWT do Keycloak em authorities e a configuracao de CORS.
 * <p>
 * Tecnica: <b>tabela de decisao</b> sobre os claims {@code realm_access}/{@code resource_access} (presente x
 * ausente, tipo certo x tipo errado, papeis validos x nao-texto) e <b>classes de equivalencia</b> das origens de CORS.
 */
class SecurityConfigurationTest {
    private static final Instant ISSUED = Instant.parse("2026-11-20T12:00:00Z");
    private final SecurityConfiguration configuration = new SecurityConfiguration();

    @Nested
    @DisplayName("Conversao de papeis do JWT (keycloakJwtConverter)")
    class JwtRoles {
        @Test
        @DisplayName("papeis do realm viram ROLE_<papel> e o nome e o sub")
        void realmRoles() {
            JwtAuthenticationToken token = convert(Map.of("realm_access", Map.of("roles", List.of("CLIENT", "ARTISAN"))));

            assertThat(authorities(token)).containsExactly("ROLE_CLIENT", "ROLE_ARTISAN");
            assertThat(token.getName()).isEqualTo("user-1");
        }

        @Test
        @DisplayName("papeis de todos os clients em resource_access sao somados aos do realm")
        void realmAndResourceRoles() {
            JwtAuthenticationToken token = convert(Map.of(
                    "realm_access", Map.of("roles", List.of("CLIENT")),
                    "resource_access", Map.of(
                            "atelie-web", Map.of("roles", List.of("ADMIN")),
                            "account", Map.of("roles", List.of("manage-account")))));

            assertThat(authorities(token)).containsExactlyInAnyOrder("ROLE_CLIENT", "ROLE_ADMIN", "ROLE_manage-account");
        }

        @Test
        @DisplayName("sem claims de papeis -> nenhuma authority")
        void noRoleClaims() {
            assertThat(authorities(convert(Map.of()))).isEmpty();
        }

        @Test
        @DisplayName("realm_access sem a lista roles, ou com roles que nao e colecao -> ignorado")
        void realmAccessWithoutRolesCollection() {
            assertThat(authorities(convert(Map.of("realm_access", Map.of("other", List.of("ADMIN")))))).isEmpty();
            assertThat(authorities(convert(Map.of("realm_access", Map.of("roles", "ADMIN"))))).isEmpty();
            assertThat(authorities(convert(Map.of("realm_access", "ADMIN")))).isEmpty();
        }

        @Test
        @DisplayName("resource_access que nao e mapa, client sem roles ou roles que nao e colecao -> ignorados")
        void malformedResourceAccess() {
            assertThat(authorities(convert(Map.of("resource_access", "ADMIN")))).isEmpty();
            Map<String, Object> clients = new HashMap<>();
            clients.put("sem-roles", Map.of("scopes", List.of("x")));
            clients.put("roles-texto", Map.of("roles", "ADMIN"));
            clients.put("nao-e-mapa", "ADMIN");
            clients.put("valido", Map.of("roles", List.of("ARTISAN")));
            assertThat(authorities(convert(Map.of("resource_access", clients)))).containsExactly("ROLE_ARTISAN");
        }

        @Test
        @DisplayName("papeis que nao sao texto sao descartados")
        void nonStringRolesAreDropped() {
            JwtAuthenticationToken token = convert(Map.of(
                    "realm_access", Map.of("roles", List.of("CLIENT", 42, true)),
                    "resource_access", Map.of("atelie-web", Map.of("roles", List.of(7, "ADMIN")))));

            assertThat(authorities(token)).containsExactlyInAnyOrder("ROLE_CLIENT", "ROLE_ADMIN");
        }

        private JwtAuthenticationToken convert(Map<String, Object> claims) {
            Map<String, Object> all = new HashMap<>(claims);
            all.put("sub", "user-1");
            Jwt jwt = new Jwt("token", ISSUED, ISSUED.plusSeconds(60), Map.of("alg", "none"), all);
            AbstractAuthenticationToken token = configuration.keycloakJwtConverter().convert(jwt);
            assertThat(token).isInstanceOf(JwtAuthenticationToken.class);
            return (JwtAuthenticationToken) token;
        }

        private List<String> authorities(JwtAuthenticationToken token) {
            return token.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        }
    }

    @Nested
    @DisplayName("CORS (corsConfigurationSource)")
    class Cors {
        @Test
        @DisplayName("origens em branco sao descartadas e as demais aceitas")
        void blankOriginsAreFiltered() {
            CorsConfiguration cors = corsFor(List.of("http://localhost:5173", " ", "", "https://atelie.dev"), "/api/products");

            assertThat(cors.getAllowedOrigins()).containsExactly("http://localhost:5173", "https://atelie.dev");
            assertThat(cors.checkOrigin("https://atelie.dev")).isEqualTo("https://atelie.dev");
            assertThat(cors.checkOrigin("https://malicioso.example")).isNull();
        }

        @Test
        @DisplayName("sem origens configuradas nenhuma origem e aceita")
        void noOrigins() {
            CorsConfiguration cors = corsFor(List.of(), "/api/products");

            assertThat(cors.getAllowedOrigins()).isEmpty();
            assertThat(cors.checkOrigin("http://localhost:5173")).isNull();
        }

        @Test
        @DisplayName("metodos, cabecalhos permitidos e expostos")
        void methodsAndHeaders() {
            CorsConfiguration cors = corsFor(List.of("http://localhost:5173"), "/api/orders");

            assertThat(cors.getAllowedMethods()).containsExactly("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
            assertThat(cors.checkHeaders(List.of("Idempotency-Key", "Content-Type"))).hasSize(2);
            assertThat(cors.checkHeaders(List.of("X-Custom"))).isNull();
            assertThat(cors.getExposedHeaders()).containsExactly("Location", "X-Trace-Id");
        }

        @Test
        @DisplayName("CORS so vale para /api/**")
        void onlyApiPaths() {
            CorsConfigurationSource source = configuration.corsConfigurationSource(List.of("http://localhost:5173"));
            MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", "/swagger-ui/index.html");
            request.setServletPath("/swagger-ui/index.html");

            assertThat(source.getCorsConfiguration(request)).isNull();
        }

        private CorsConfiguration corsFor(List<String> origins, String path) {
            MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", path);
            request.setServletPath(path);
            return configuration.corsConfigurationSource(origins).getCorsConfiguration(request);
        }
    }
}
