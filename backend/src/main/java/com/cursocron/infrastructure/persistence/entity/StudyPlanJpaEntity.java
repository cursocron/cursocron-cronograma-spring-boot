package com.cursocron.infrastructure.persistence.entity;

import com.cursocron.domain.model.PlanOrigin;
import com.cursocron.domain.model.PlanStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "study_plans")
public class StudyPlanJpaEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private UUID ownerUserId;

    @Column(name = "title", nullable = false, length = 160)
    private String title;

    @Column(name = "target_exam", nullable = false, length = 160)
    private String targetExam;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PlanStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "origin", nullable = false, length = 20, updatable = false)
    private PlanOrigin origin;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected StudyPlanJpaEntity() {
    }

    public StudyPlanJpaEntity(
            UUID id,
            UUID ownerUserId,
            String title,
            String targetExam,
            PlanStatus status,
            PlanOrigin origin,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
        this.id = id;
        this.ownerUserId = ownerUserId;
        this.title = title;
        this.targetExam = targetExam;
        this.status = status;
        this.origin = origin;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOwnerUserId() {
        return ownerUserId;
    }

    public String getTitle() {
        return title;
    }

    public String getTargetExam() {
        return targetExam;
    }

    public PlanStatus getStatus() {
        return status;
    }

    public PlanOrigin getOrigin() {
        return origin;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}

