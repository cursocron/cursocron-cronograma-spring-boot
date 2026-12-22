package com.cursocron.infrastructure.persistence.mapper;

import com.cursocron.domain.model.StudyPlan;
import com.cursocron.domain.model.StudyTopic;
import com.cursocron.infrastructure.persistence.entity.StudyPlanJpaEntity;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class StudyPlanPersistenceMapper {

    public StudyPlanJpaEntity toEntity(StudyPlan plan) {
        return new StudyPlanJpaEntity(
                plan.id(),
                plan.ownerUserId(),
                plan.title(),
                plan.targetExam(),
                plan.status(),
                plan.origin(),
                plan.createdAt(),
                plan.updatedAt()
        );
    }

    public StudyPlan toDomain(StudyPlanJpaEntity entity) {
        return toDomain(entity, List.of());
    }

    public StudyPlan toDomain(StudyPlanJpaEntity entity, List<StudyTopic> topics) {
        return new StudyPlan(
                entity.getId(),
                entity.getOwnerUserId(),
                entity.getTitle(),
                entity.getTargetExam(),
                entity.getStatus(),
                entity.getOrigin(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                topics
        );
    }
}

