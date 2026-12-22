package com.cursocron.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.cursocron.application.exception.InvalidCredentialsException;
import com.cursocron.application.port.AppUserRepositoryPort;
import com.cursocron.infrastructure.persistence.entity.AppUserEntity;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private AppUserRepositoryPort userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private java.time.Clock clock;

    @InjectMocks
    private AuthService authService;

    @Test
    void currentUser_returnsUserDetailsAndAuthoritiesFromTheSession() {
        UUID id = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.parse("2026-12-22T11:00:00-03:00");
        AppUserEntity user = new AppUserEntity(
                id,
                "ana@example.com",
                "Ana",
                "password-hash",
                true,
                now,
                now);
        when(userRepository.findByEmail("ana@example.com")).thenReturn(Optional.of(user));

        var response = authService.currentUser(
                "ana@example.com",
                List.of(new SimpleGrantedAuthority("ROLE_USER")));

        assertEquals(id, response.id());
        assertEquals("Ana", response.name());
        assertEquals("ana@example.com", response.email());
        assertEquals(List.of("ROLE_USER"), response.roles());
    }

    @Test
    void currentUser_rejectsASessionWhoseUserNoLongerExists() {
        when(userRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());

        assertThrows(
                InvalidCredentialsException.class,
                () -> authService.currentUser(
                        "missing@example.com",
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
