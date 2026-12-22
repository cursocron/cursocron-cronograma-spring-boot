package com.cursocron.infrastructure.config.security;

import com.cursocron.application.port.CurrentUserIdProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class AuthenticatedUserIdProvider implements CurrentUserIdProvider {

    @Override
    public UUID getCurrentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new IllegalStateException("Usuário autenticado não encontrado no contexto de segurança.");
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof AuthenticatedUserPrincipal userPrincipal) {
            return userPrincipal.getUserid();
        }
        throw new IllegalStateException("Principal autenticado inválido no contexto de segurança.");
    }
}
