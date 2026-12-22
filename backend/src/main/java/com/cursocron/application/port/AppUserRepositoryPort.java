package com.cursocron.application.port;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import com.cursocron.infrastructure.persistence.entity.AppUserEntity;

public interface AppUserRepositoryPort {
    boolean existsByEmail(String normalizedEmail);
    Optional<AppUserEntity> findByEmail(String normalizedEmail);
    UUID saveNewUser(
            String name, 
            String normalizedEmail, 
            String passwordHash, 
            boolean enabled, 
            OffsetDateTime now);
}
