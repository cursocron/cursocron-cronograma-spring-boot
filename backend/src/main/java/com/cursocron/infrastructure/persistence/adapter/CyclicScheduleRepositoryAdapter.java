package com.cursocron.infrastructure.persistence.adapter;

import com.cursocron.application.port.CyclicScheduleRepositoryPort;
import com.cursocron.domain.model.CyclicSchedule;
import com.cursocron.domain.model.ScheduleStatus;
import com.cursocron.infrastructure.persistence.entity.CyclicScheduleJpaEntity;
import com.cursocron.infrastructure.persistence.entity.ScheduleCalendarExceptionJpaEntity;
import com.cursocron.infrastructure.persistence.entity.ScheduleDaySlotJpaEntity;
import com.cursocron.infrastructure.persistence.mapper.CyclicSchedulePersistenceMapper;
import com.cursocron.infrastructure.persistence.repository.CyclicScheduleSpringDataRepository;
import com.cursocron.infrastructure.persistence.repository.ScheduleCalendarExceptionSpringDataRepository;
import com.cursocron.infrastructure.persistence.repository.ScheduleDaySlotSpringDataRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
public class CyclicScheduleRepositoryAdapter implements CyclicScheduleRepositoryPort {

    private final CyclicScheduleSpringDataRepository scheduleRepository;
    private final ScheduleDaySlotSpringDataRepository daySlotRepository;
    private final ScheduleCalendarExceptionSpringDataRepository exceptionRepository;
    private final CyclicSchedulePersistenceMapper mapper;
    private final JdbcTemplate jdbcTemplate;

    public CyclicScheduleRepositoryAdapter(
            CyclicScheduleSpringDataRepository scheduleRepository,
            ScheduleDaySlotSpringDataRepository daySlotRepository,
            ScheduleCalendarExceptionSpringDataRepository exceptionRepository,
            CyclicSchedulePersistenceMapper mapper,
            JdbcTemplate jdbcTemplate
    ) {
        this.scheduleRepository = scheduleRepository;
        this.daySlotRepository = daySlotRepository;
        this.exceptionRepository = exceptionRepository;
        this.mapper = mapper;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public CyclicSchedule save(CyclicSchedule schedule) {
        CyclicScheduleJpaEntity saved = scheduleRepository.saveAndFlush(mapper.toEntity(schedule));

        // Replace child rows with explicit flush between delete and insert to avoid UNIQUE violations
        daySlotRepository.deleteByScheduleId(saved.getId());
        daySlotRepository.flush();
        List<ScheduleDaySlotJpaEntity> savedDaySlots = daySlotRepository.saveAllAndFlush(
                mapper.toDaySlotEntities(schedule)
        );

        exceptionRepository.deleteByScheduleId(saved.getId());
        exceptionRepository.flush();
        List<ScheduleCalendarExceptionJpaEntity> savedExceptions = exceptionRepository.saveAllAndFlush(
                mapper.toCalendarExceptionEntities(schedule)
        );

        return mapper.toDomain(saved, savedDaySlots, savedExceptions);
    }

    @Override
    public Optional<CyclicSchedule> findById(UUID scheduleId) {
        return scheduleRepository.findById(scheduleId)
                .map(entity -> mapper.toDomain(
                        entity,
                        daySlotRepository.findByScheduleIdOrderByDayOfWeekAscPositionAsc(scheduleId),
                        exceptionRepository.findByScheduleIdOrderByExceptionDateAsc(scheduleId)
                ));
    }

    @Override
    public Optional<CyclicSchedule> findByIdAndOwnerUserId(UUID scheduleId, UUID ownerUserId) {
        return scheduleRepository.findByIdAndOwnerUserId(scheduleId, ownerUserId)
                .map(entity -> mapper.toDomain(
                        entity,
                        daySlotRepository.findByScheduleIdOrderByDayOfWeekAscPositionAsc(scheduleId),
                        exceptionRepository.findByScheduleIdOrderByExceptionDateAsc(scheduleId)
                ));
    }

    @Override
    public List<CyclicSchedule> findAllByOwnerUserId(UUID ownerUserId, UUID planId, ScheduleStatus status) {
        return scheduleRepository.findAllByOwnerUserId(ownerUserId, planId, status).stream()
                .map(entity -> mapper.toDomain(
                        entity,
                        daySlotRepository.findByScheduleIdOrderByDayOfWeekAscPositionAsc(entity.getId()),
                        exceptionRepository.findByScheduleIdOrderByExceptionDateAsc(entity.getId())
                ))
                .toList();
    }

    @Override
    public List<CyclicSchedule> findAllActiveByOwnerUserId(UUID ownerUserId) {
        return scheduleRepository.findAllActiveByOwnerUserId(ownerUserId).stream()
                .map(entity -> mapper.toDomain(
                        entity,
                        daySlotRepository.findByScheduleIdOrderByDayOfWeekAscPositionAsc(entity.getId()),
                        exceptionRepository.findByScheduleIdOrderByExceptionDateAsc(entity.getId())
                ))
                .toList();
    }

    @Override
    public List<CyclicSchedule> findAll(UUID planId, ScheduleStatus status) {
        List<CyclicScheduleJpaEntity> entities;
        if (planId != null && status != null) {
            entities = scheduleRepository.findByPlanIdAndStatusOrderByCreatedAtDesc(planId, status);
        } else if (planId != null) {
            entities = scheduleRepository.findByPlanIdOrderByCreatedAtDesc(planId);
        } else if (status != null) {
            entities = scheduleRepository.findByStatusOrderByCreatedAtDesc(status);
        } else {
            entities = scheduleRepository.findAllByOrderByCreatedAtDesc();
        }
        return hydrateAll(entities);
    }

    @Override
    public List<CyclicSchedule> findActiveByPlanId(UUID planId) {
        return findAll(planId, ScheduleStatus.ATIVO);
    }

    @Override
    public List<CyclicSchedule> findAllActive() {
        return findAll(null, ScheduleStatus.ATIVO);
    }

    @Override
    public boolean hasExecutionHistory(UUID scheduleId) {
        Boolean exists = jdbcTemplate.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM study_execution_logs WHERE schedule_id = ?)",
                Boolean.class,
                scheduleId
        );
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public void deleteById(UUID scheduleId) {
        scheduleRepository.deleteById(scheduleId);
        scheduleRepository.flush();
    }

    private List<CyclicSchedule> hydrateAll(List<CyclicScheduleJpaEntity> entities) {
        if (entities.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = entities.stream().map(CyclicScheduleJpaEntity::getId).toList();

        Map<UUID, List<ScheduleDaySlotJpaEntity>> slotsBySchedule = daySlotRepository
                .findByScheduleIdInOrderByDayOfWeekAscPositionAsc(ids)
                .stream()
                .collect(Collectors.groupingBy(ScheduleDaySlotJpaEntity::getScheduleId));

        Map<UUID, List<ScheduleCalendarExceptionJpaEntity>> exceptionsBySchedule = exceptionRepository
                .findByScheduleIdInOrderByExceptionDateAsc(ids)
                .stream()
                .collect(Collectors.groupingBy(ScheduleCalendarExceptionJpaEntity::getScheduleId));

        return entities.stream()
                .map(entity -> mapper.toDomain(
                        entity,
                        slotsBySchedule.getOrDefault(entity.getId(), List.of()),
                        exceptionsBySchedule.getOrDefault(entity.getId(), List.of())
                ))
                .toList();
    }
}
