package br.com.ateliedigital.audit.model;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Autor da operação: o {@code sub} do JWT ou {@code system} (requisição anônima ou processamento interno). */
public final class CurrentActor {
    public static final String SYSTEM = "system";

    private CurrentActor() { }

    public static String id() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication instanceof JwtAuthenticationToken jwt ? jwt.getName() : SYSTEM;
    }
}
