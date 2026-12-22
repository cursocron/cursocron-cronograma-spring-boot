package com.cursocron.application.port;

import com.cursocron.domain.model.PlanStatus;
import com.cursocron.domain.model.StudyPlan;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StudyPlanRepositoryPort {

    StudyPlan save(StudyPlan plan);

    Optional<StudyPlan> findById(UUID planId);

    Optional<StudyPlan> findByIdAndOwnerUserId(UUID planId, UUID ownerUserId);

    List<StudyPlan> findAllOrderByCreatedAtDesc();

    List<StudyPlan> findByOwnerUserIdOrderByCreatedAtDesc(UUID ownerUserId);

    List<StudyPlan> findByStatusOrderByCreatedAtDesc(PlanStatus status);

    List<StudyPlan> findByOwnerUserIdAndStatusOrderByCreatedAtDesc(UUID ownerUserId, PlanStatus status);

    boolean existsById(UUID planId);

    boolean existsByIdAndOwnerUserId(UUID planId, UUID ownerUserId);

    boolean hasExecutionHistory(UUID planId);

    void deleteById(UUID planId);
}

