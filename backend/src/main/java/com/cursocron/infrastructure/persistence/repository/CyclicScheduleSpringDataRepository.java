package com.cursocron.infrastructure.persistence.repository;

import com.cursocron.domain.model.ScheduleStatus;
import com.cursocron.infrastructure.persistence.entity.CyclicScheduleJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CyclicScheduleSpringDataRepository extends JpaRepository<CyclicScheduleJpaEntity, UUID> {

    @Query("SELECT s FROM CyclicScheduleJpaEntity s JOIN StudyPlanJpaEntity p ON p.id = s.planId WHERE s.id = :scheduleId AND p.ownerUserId = :ownerUserId")
    Optional<CyclicScheduleJpaEntity> findByIdAndOwnerUserId(@Param("scheduleId") UUID scheduleId, @Param("ownerUserId") UUID ownerUserId);

    @Query("SELECT s FROM CyclicScheduleJpaEntity s JOIN StudyPlanJpaEntity p ON p.id = s.planId WHERE p.ownerUserId = :ownerUserId AND (:planId IS NULL OR s.planId = :planId) AND (:status IS NULL OR s.status = :status) ORDER BY s.createdAt DESC")
    List<CyclicScheduleJpaEntity> findAllByOwnerUserId(@Param("ownerUserId") UUID ownerUserId, @Param("planId") UUID planId, @Param("status") ScheduleStatus status);

    @Query("SELECT s FROM CyclicScheduleJpaEntity s JOIN StudyPlanJpaEntity p ON p.id = s.planId WHERE p.ownerUserId = :ownerUserId AND s.status = com.cursocron.domain.model.ScheduleStatus.ATIVO ORDER BY s.createdAt DESC")
    List<CyclicScheduleJpaEntity> findAllActiveByOwnerUserId(@Param("ownerUserId") UUID ownerUserId);

    List<CyclicScheduleJpaEntity> findAllByOrderByCreatedAtDesc();

    List<CyclicScheduleJpaEntity> findByPlanIdOrderByCreatedAtDesc(UUID planId);

    List<CyclicScheduleJpaEntity> findByStatusOrderByCreatedAtDesc(ScheduleStatus status);

    List<CyclicScheduleJpaEntity> findByPlanIdAndStatusOrderByCreatedAtDesc(UUID planId, ScheduleStatus status);
}

