package com.cursocron.infrastructure.persistence.adapter;

import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;

import com.cursocron.application.exception.EmailAlreadyRegisteredException;
import com.cursocron.application.port.AppUserRepositoryPort;
import com.cursocron.infrastructure.persistence.entity.AppUserEntity;
import com.cursocron.infrastructure.persistence.repository.AppUserJpaRepository;

import lombok.AllArgsConstructor;

@Repository
@AllArgsConstructor
public class AppUserRepositoryAdapter implements AppUserRepositoryPort {

    private final AppUserJpaRepository jpaRepository;

    @Override
    public boolean existsByEmail(String normalizedEmail) {
        return jpaRepository.existsByEmailIgnoreCase(normalizeEmail(normalizedEmail));
    }

    @Override
    public UUID saveNewUser(
            String name,
            String normalizedEmail,
            String passwordHash,
            boolean enabled,
            OffsetDateTime now
    ) {
        AppUserEntity user = new AppUserEntity(
                UUID.randomUUID(),
                normalizeEmail(normalizedEmail),
                name,
                passwordHash,
                enabled,
                now,
                now
        );

        try {
            return jpaRepository.saveAndFlush(user).getId();
        } catch (DataIntegrityViolationException exception) {
            if (isEmailUniqueViolation(exception)) {
                throw new EmailAlreadyRegisteredException();
            }
            throw exception;
        }
    }

    private String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private boolean isEmailUniqueViolation(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && "uk_app_users_email".equals(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Optional<AppUserEntity> findByEmail(String normalizedEmail) {
        return jpaRepository.findByEmailIgnoreCase(normalizedEmail);
    }
}
