package com.cursocron.domain.model;

import com.cursocron.domain.exception.DomainValidationException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record StudyPlan(
        UUID id,
        UUID ownerUserId,
        String title,
        String targetExam,
        PlanStatus status,
        PlanOrigin origin,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        List<StudyTopic> topics
) {

    public StudyPlan {
        if (id == null) {
            throw new DomainValidationException("id", "Identificador do plano é obrigatório.");
        }
        if (ownerUserId == null) {
            throw new DomainValidationException("ownerUserId", "Proprietário do plano é obrigatório.");
        }
        if (title == null || title.trim().isEmpty()) {
            throw new DomainValidationException("title", "Título do plano é obrigatório.");
        }
        title = title.trim();
        if (title.length() > 160) {
            throw new DomainValidationException("title", "Título do plano deve ter no máximo 160 caracteres.");
        }
        if (targetExam == null || targetExam.trim().isEmpty()) {
            throw new DomainValidationException("targetExam", "Concurso ou banca alvo é obrigatório.");
        }
        targetExam = targetExam.trim();
        if (targetExam.length() > 160) {
            throw new DomainValidationException("targetExam", "Concurso ou banca alvo deve ter no máximo 160 caracteres.");
        }
        if (status == null) {
            throw new DomainValidationException("status", "Status do plano é obrigatório.");
        }
        if (origin == null) {
            throw new DomainValidationException("origin", "Origem do plano é obrigatória.");
        }
        if (createdAt == null) {
            throw new DomainValidationException("createdAt", "Data de criação é obrigatória.");
        }
        if (updatedAt == null) {
            throw new DomainValidationException("updatedAt", "Data de atualização é obrigatória.");
        }
        topics = topics == null ? List.of() : List.copyOf(topics);
    }

    public static StudyPlan create(
            UUID ownerUserId,
            String title,
            String targetExam,
            PlanOrigin origin,
            OffsetDateTime now
    ) {
        Objects.requireNonNull(now, "now must not be null");
        return new StudyPlan(
                UUID.randomUUID(),
                ownerUserId,
                title,
                targetExam,
                PlanStatus.ATIVO,
                origin,
                now,
                now,
                List.of()
        );
    }

    public StudyPlan withMetadata(String newTitle, String newTargetExam, OffsetDateTime now) {
        Objects.requireNonNull(now, "now must not be null");
        return new StudyPlan(
                this.id,
                this.ownerUserId,
                newTitle,
                newTargetExam,
                this.status,
                this.origin,
                this.createdAt,
                now,
                this.topics
        );
    }

    public StudyPlan withStatus(PlanStatus newStatus, OffsetDateTime now) {
        Objects.requireNonNull(now, "now must not be null");
        return new StudyPlan(
                this.id,
                this.ownerUserId,
                this.title,
                this.targetExam,
                newStatus,
                this.origin,
                this.createdAt,
                now,
                this.topics
        );
    }

    public StudyPlan withTopics(List<StudyTopic> newTopics) {
        return new StudyPlan(
                this.id,
                this.ownerUserId,
                this.title,
                this.targetExam,
                this.status,
                this.origin,
                this.createdAt,
                this.updatedAt,
                newTopics
        );
    }
}

