package com.cursocron.infrastructure.persistence.repository;

import com.cursocron.domain.model.PlanStatus;
import com.cursocron.infrastructure.persistence.entity.StudyPlanJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StudyPlanSpringDataRepository extends JpaRepository<StudyPlanJpaEntity, UUID> {

    Optional<StudyPlanJpaEntity> findByIdAndOwnerUserId(UUID id, UUID ownerUserId);

    List<StudyPlanJpaEntity> findAllByOrderByCreatedAtDesc();

    List<StudyPlanJpaEntity> findByOwnerUserIdOrderByCreatedAtDesc(UUID ownerUserId);

    List<StudyPlanJpaEntity> findByStatusOrderByCreatedAtDesc(PlanStatus status);

    List<StudyPlanJpaEntity> findByOwnerUserIdAndStatusOrderByCreatedAtDesc(UUID ownerUserId, PlanStatus status);

    boolean existsByIdAndOwnerUserId(UUID id, UUID ownerUserId);
}

