package com.cursocron.infrastructure.persistence.adapter;

import com.cursocron.application.port.StudyPlanRepositoryPort;
import com.cursocron.domain.model.PlanStatus;
import com.cursocron.domain.model.StudyPlan;
import com.cursocron.infrastructure.persistence.entity.StudyPlanJpaEntity;
import com.cursocron.infrastructure.persistence.mapper.StudyPlanPersistenceMapper;
import com.cursocron.infrastructure.persistence.repository.StudyPlanSpringDataRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class StudyPlanRepositoryAdapter implements StudyPlanRepositoryPort {

    private final StudyPlanSpringDataRepository jpaRepository;
    private final StudyPlanPersistenceMapper mapper;
    private final JdbcTemplate jdbcTemplate;

    public StudyPlanRepositoryAdapter(
            StudyPlanSpringDataRepository jpaRepository,
            StudyPlanPersistenceMapper mapper,
            JdbcTemplate jdbcTemplate
    ) {
        this.jpaRepository = jpaRepository;
        this.mapper = mapper;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public StudyPlan save(StudyPlan plan) {
        StudyPlanJpaEntity saved = jpaRepository.saveAndFlush(mapper.toEntity(plan));
        return mapper.toDomain(saved, plan.topics());
    }

    @Override
    public Optional<StudyPlan> findById(UUID planId) {
        return jpaRepository.findById(planId).map(mapper::toDomain);
    }

    @Override
    public Optional<StudyPlan> findByIdAndOwnerUserId(UUID planId, UUID ownerUserId) {
        return jpaRepository.findByIdAndOwnerUserId(planId, ownerUserId).map(mapper::toDomain);
    }

    @Override
    public List<StudyPlan> findAllOrderByCreatedAtDesc() {
        return jpaRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<StudyPlan> findByOwnerUserIdOrderByCreatedAtDesc(UUID ownerUserId) {
        return jpaRepository.findByOwnerUserIdOrderByCreatedAtDesc(ownerUserId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<StudyPlan> findByStatusOrderByCreatedAtDesc(PlanStatus status) {
        return jpaRepository.findByStatusOrderByCreatedAtDesc(status).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<StudyPlan> findByOwnerUserIdAndStatusOrderByCreatedAtDesc(UUID ownerUserId, PlanStatus status) {
        return jpaRepository.findByOwnerUserIdAndStatusOrderByCreatedAtDesc(ownerUserId, status).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public boolean existsById(UUID planId) {
        return jpaRepository.existsById(planId);
    }

    @Override
    public boolean existsByIdAndOwnerUserId(UUID planId, UUID ownerUserId) {
        return jpaRepository.existsByIdAndOwnerUserId(planId, ownerUserId);
    }

    @Override
    public boolean hasExecutionHistory(UUID planId) {
        Boolean exists = jdbcTemplate.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM study_execution_logs WHERE plan_id = ?)",
                Boolean.class,
                planId
        );
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public void deleteById(UUID planId) {
        jpaRepository.deleteById(planId);
        jpaRepository.flush();
    }
}

