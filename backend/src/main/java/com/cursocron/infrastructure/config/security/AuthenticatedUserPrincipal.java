package com.cursocron.infrastructure.config.security;

import java.io.Serial;
import java.util.Collection;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

public final class AuthenticatedUserPrincipal implements UserDetails {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final Set<GrantedAuthority> DEFAULT_AUTHORITIES = Set.of(new SimpleGrantedAuthority("ROLE_USER"));

    private final UUID userId;
    private final String email;
    private final String passwordHash;
    private final boolean enabled;

    public AuthenticatedUserPrincipal(UUID userId, String email, String passwordHash, boolean enabled) {
        this.userId = userId;
        this.email = email;
        this.passwordHash = passwordHash;
        this.enabled = enabled;
    }

    public UUID getUserid() {
        return userId;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return DEFAULT_AUTHORITIES;
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    // Flags abaixo ficam fixas em true no MVP enquanto não há expiração/bloqueio no banco.
    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        // Reflete a coluna enabled de app_users; contas desabilitadas são bloqueadas no login.
        return enabled;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o)
            return true;
        if (!(o instanceof AuthenticatedUserPrincipal that))
            return false;
        // Identidade baseada no userId evita quebrar comparações se e-mail ou hash mudarem.
        return Objects.equals(userId, that.userId);
    }

    @Override
    public int hashCode() {
        // Mantém consistência com equals usando apenas o identificador único.
        return Objects.hash(userId);
    }
}
