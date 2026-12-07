package br.com.ateliedigital.observability;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;

class ActorContextFilterTest {
    @Test
    void actorIsTheJwtSubjectNeverTheEmail() {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none")
                .subject("550e8400-e29b-41d4-a716-446655440000")
                .claim("email", "cliente@example.com").build();

        assertThat(ActorContextFilter.actorId(new JwtAuthenticationToken(jwt)))
                .isEqualTo("550e8400-e29b-41d4-a716-446655440000");
    }

    @Test
    void anonymousWithoutJwt() {
        assertThat(ActorContextFilter.actorId(null)).isEqualTo("anonymous");
        assertThat(ActorContextFilter.actorId(new UsernamePasswordAuthenticationToken("user@example.com", "x")))
                .isEqualTo("anonymous");
    }
}
