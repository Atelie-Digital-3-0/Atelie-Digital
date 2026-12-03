package br.com.ateliedigital.security;

import br.com.ateliedigital.observability.TraceIdResponseFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

@Configuration
@EnableMethodSecurity
public class SecurityConfiguration {
    /**
     * Actuator (health/info/prometheus) sem token somente quando a requisicao chega pela porta de gestao
     * (management.server.port, 8081), que fica apenas na rede interna (spec de observabilidade, secao 1 e 7):
     * o Prometheus raspa /actuator/prometheus e o healthcheck do container consulta /actuator/health/readiness.
     * Se a gestao estiver na mesma porta da API, os endpoints ficam bloqueados.
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityFilterChain actuatorSecurityFilterChain(HttpSecurity http,
            @Value("${management.server.port:-1}") int managementPort,
            @Value("${server.port:8080}") int serverPort) throws Exception {
        boolean isolatedManagementPort = managementPort > 0 && managementPort != serverPort;
        return http
                .securityMatcher(EndpointRequest.toAnyEndpoint())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(request -> isolatedManagementPort && request.getLocalPort() == managementPort)
                        .permitAll()
                        .anyRequest().denyAll())
                .build();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        // Vitrine publica apenas para leitura: cadastrar/alterar lojas e produtos exige token
                        // (o dono da loja e identificado pelo JWT e recebe o papel ARTISAN no cadastro da loja).
                        .requestMatchers(HttpMethod.GET, "/api/home/**", "/api/products/**", "/api/stores/**", "/api/reviews/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/products/me/favorites").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/accounts").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/orders/webhooks/abacatepay").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/accounts/webhooks/abacatepay/withdrawals").permitAll()
                        .requestMatchers("/api/audit/**", "/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(keycloakJwtConverter())))
                .build();
    }

    /**
     * CORS para o client publico atelie-web (SPA), que chama a API com o Bearer token do Keycloak.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${atelie.security.cors.allowed-origins:}") List<String> allowedOrigins) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins.stream().filter(origin -> !origin.isBlank()).toList());
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        // traceparent/tracestate/baggage: o atelie-web (Grafana Faro) propaga o trace do navegador para a API.
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key",
                "traceparent", "tracestate", "baggage"));
        configuration.setExposedHeaders(List.of("Location", TraceIdResponseFilter.HEADER));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    @Bean
    Converter<Jwt, ? extends AbstractAuthenticationToken> keycloakJwtConverter() {
        return jwt -> new JwtAuthenticationToken(jwt, extractAuthorities(jwt));
    }

    private Collection<GrantedAuthority> extractAuthorities(Jwt jwt) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        Object realmAccess = jwt.getClaims().get("realm_access");
        if (realmAccess instanceof Map<?, ?> realm && realm.get("roles") instanceof Collection<?> roles) {
            roles.stream().filter(String.class::isInstance).map(String.class::cast)
                    .map(role -> new SimpleGrantedAuthority("ROLE_" + role)).forEach(authorities::add);
        }
        Object resourceAccess = jwt.getClaims().get("resource_access");
        if (resourceAccess instanceof Map<?, ?> clients) {
            clients.values().stream()
                    .filter(client -> client instanceof Map<?, ?> map && map.get("roles") instanceof Collection<?>)
                    .flatMap(client -> ((Collection<?>) ((Map<?, ?>) client).get("roles")).stream())
                    .filter(String.class::isInstance).map(String.class::cast)
                    .map(role -> new SimpleGrantedAuthority("ROLE_" + role)).forEach(authorities::add);
        }
        return authorities;
    }
}
