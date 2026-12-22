package com.cursocron.application.usecase;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cursocron.application.exception.EmailAlreadyRegisteredException;
import com.cursocron.application.exception.InvalidCredentialsException;
import com.cursocron.application.port.AppUserRepositoryPort;
import com.cursocron.domain.exception.DomainValidationException;
import com.cursocron.infrastructure.persistence.entity.AppUserEntity;
import com.cursocron.interfaces.rest.dto.LoginUserRequest;
import com.cursocron.interfaces.rest.dto.LoginUserResponse;
import com.cursocron.interfaces.rest.dto.RegisterUserRequest;
import com.cursocron.interfaces.rest.dto.RegisterUserResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.AllArgsConstructor;

@AllArgsConstructor
@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final AppUserRepositoryPort userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();

    @Transactional
    public RegisterUserResponse register(RegisterUserRequest request) {
        String normalizedName = request.name().strip();
        String normalizedEmail = request.email().strip().toLowerCase(Locale.ROOT);

        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new DomainValidationException(
                    "password",
                    "A senha não pode exceder 72 bytes.");
        }

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new EmailAlreadyRegisteredException();
        }

        String passwordHash = passwordEncoder.encode(request.password());
        OffsetDateTime now = OffsetDateTime.now(clock);

        UUID id = userRepository.saveNewUser(
                normalizedName,
                normalizedEmail,
                passwordHash,
                true,
                now);

        return new RegisterUserResponse(id, normalizedName, normalizedEmail);
    }

    @Transactional
    public LoginUserResponse login(LoginUserRequest request, HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        String normalizedEmail = request.email().strip().toLowerCase(Locale.ROOT);

        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new InvalidCredentialsException();
        }

        Authentication authResult;

        try {
            Authentication authRequest = UsernamePasswordAuthenticationToken.unauthenticated(normalizedEmail,
                    request.password());
            authResult = authenticationManager.authenticate(authRequest);
        } catch (RuntimeException e) {
            throw new InvalidCredentialsException();
        }

        SecurityContextHolderStrategy strategy = SecurityContextHolder.getContextHolderStrategy();
        SecurityContext context = strategy.createEmptyContext();
        context.setAuthentication(authResult);
        strategy.setContext(context);
        securityContextRepository.saveContext(context, httpRequest, httpResponse);

        AppUserEntity user = userRepository.findByEmail(normalizedEmail).orElseThrow(InvalidCredentialsException::new);

        return toLoginUserResponse(user, authResult.getAuthorities());
    }

    @Transactional(readOnly = true)
    public LoginUserResponse currentUser(String email, Collection<? extends GrantedAuthority> authorities) {
        AppUserEntity user = userRepository.findByEmail(email).orElseThrow(InvalidCredentialsException::new);
        return toLoginUserResponse(user, authorities);
    }

    private LoginUserResponse toLoginUserResponse(
            AppUserEntity user,
            Collection<? extends GrantedAuthority> authorities) {
        List<String> roles = authorities.stream()
                .map(GrantedAuthority::getAuthority)
                .distinct()
                .toList();
        return new LoginUserResponse(user.getId(), user.getName(), user.getEmail(), roles);
    }
}
