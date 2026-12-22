package com.cursocron.infrastructure.persistence.adapter;

import com.cursocron.application.port.ScheduledSessionRepositoryPort;
import com.cursocron.domain.model.ScheduledSession;
import com.cursocron.domain.model.SessionStatus;
import com.cursocron.infrastructure.persistence.entity.ScheduledSessionJpaEntity;
import com.cursocron.infrastructure.persistence.mapper.ScheduledSessionPersistenceMapper;
import com.cursocron.infrastructure.persistence.repository.ScheduledSessionSpringDataRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ScheduledSessionRepositoryAdapter implements ScheduledSessionRepositoryPort {

    private final ScheduledSessionSpringDataRepository jpaRepository;
    private final ScheduledSessionPersistenceMapper mapper;

    public ScheduledSessionRepositoryAdapter(
            ScheduledSessionSpringDataRepository jpaRepository,
            ScheduledSessionPersistenceMapper mapper
    ) {
        this.jpaRepository = jpaRepository;
        this.mapper = mapper;
    }

    @Override
    public ScheduledSession save(ScheduledSession session) {
        ScheduledSessionJpaEntity saved = jpaRepository.saveAndFlush(mapper.toEntity(session));
        return mapper.toDomain(saved);
    }

    @Override
    public List<ScheduledSession> saveAll(List<ScheduledSession> sessions) {
        if (sessions == null || sessions.isEmpty()) {
            return List.of();
        }
        List<ScheduledSessionJpaEntity> entities = sessions.stream()
                .map(mapper::toEntity)
                .toList();
        return jpaRepository.saveAllAndFlush(entities).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public Optional<ScheduledSession> findById(UUID sessionId) {
        return jpaRepository.findById(sessionId).map(mapper::toDomain);
    }

    @Override
    public Optional<ScheduledSession> findByIdAndOwnerUserId(UUID sessionId, UUID ownerUserId) {
        return jpaRepository.findByIdAndOwnerUserId(sessionId, ownerUserId).map(mapper::toDomain);
    }

    @Override
    public List<ScheduledSession> findByScheduleId(UUID scheduleId) {
        return jpaRepository
                .findByScheduleIdOrderByScheduledDateAscSlotIndexAscPlannedStartAtAsc(scheduleId)
                .stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<ScheduledSession> findByDateRangeAndOwnerUserId(
            UUID ownerUserId,
            LocalDate from,
            LocalDate to,
            UUID planId,
            UUID scheduleId
    ) {
        return jpaRepository.findByDateRangeAndOwnerUserId(ownerUserId, from, to, planId, scheduleId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<ScheduledSession> findByDateRange(
            LocalDate from,
            LocalDate to,
            UUID planId,
            UUID scheduleId
    ) {
        List<ScheduledSessionJpaEntity> entities;
        if (planId != null && scheduleId != null) {
            entities = jpaRepository
                    .findByPlanIdAndScheduleIdAndScheduledDateBetweenOrderByPlannedStartAtAscSlotIndexAscIdAsc(
                            planId, scheduleId, from, to
                    );
        } else if (planId != null) {
            entities = jpaRepository
                    .findByPlanIdAndScheduledDateBetweenOrderByPlannedStartAtAscSlotIndexAscIdAsc(
                            planId, from, to
                    );
        } else if (scheduleId != null) {
            entities = jpaRepository
                    .findByScheduleIdAndScheduledDateBetweenOrderByPlannedStartAtAscSlotIndexAscIdAsc(
                            scheduleId, from, to
                    );
        } else {
            entities = jpaRepository
                    .findByScheduledDateBetweenOrderByPlannedStartAtAscSlotIndexAscIdAsc(from, to);
        }
        return entities.stream().map(mapper::toDomain).toList();
    }

    @Override
    public List<ScheduledSession> findOverlappingWindow(
            UUID ownerUserId,
            OffsetDateTime windowStart,
            OffsetDateTime windowEnd
    ) {
        return jpaRepository.findOverlappingWindow(ownerUserId, windowStart, windowEnd).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<ScheduledSession> findPendingBeforeDateByScheduleIds(
            Collection<UUID> scheduleIds,
            LocalDate referenceDate
    ) {
        if (scheduleIds == null || scheduleIds.isEmpty()) {
            return List.of();
        }
        return jpaRepository
                .findByScheduleIdInAndStatusAndScheduledDateLessThanOrderByScheduledDateAscPlannedStartAtAscSlotIndexAscIdAsc(
                        scheduleIds,
                        SessionStatus.PENDENTE,
                        referenceDate
                )
                .stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public Optional<ScheduledSession> findFirstPendingAfterDateByScheduleIds(
            Collection<UUID> scheduleIds,
            LocalDate referenceDate
    ) {
        if (scheduleIds == null || scheduleIds.isEmpty()) {
            return Optional.empty();
        }
        return jpaRepository
                .findFirstByScheduleIdInAndStatusAndScheduledDateGreaterThanOrderByPlannedStartAtAscSlotIndexAscIdAsc(
                        scheduleIds,
                        SessionStatus.PENDENTE,
                        referenceDate
                )
                .map(mapper::toDomain);
    }

    @Override
    public Optional<LocalDate> findMaxScheduledDateByScheduleId(UUID scheduleId) {
        return jpaRepository.findMaxScheduledDateByScheduleId(scheduleId);
    }

    @Override
    public void deletePendingByScheduleIdFromDate(UUID scheduleId, LocalDate fromDate) {
        jpaRepository.deleteByScheduleIdAndStatusAndScheduledDateGreaterThanEqual(
                scheduleId,
                SessionStatus.PENDENTE,
                fromDate
        );
    }

    @Override
    public void deletePendingByScheduleIdAfterDate(UUID scheduleId, LocalDate maxDateInclusive) {
        jpaRepository.deleteByScheduleIdAndStatusAndScheduledDateGreaterThan(
                scheduleId,
                SessionStatus.PENDENTE,
                maxDateInclusive
        );
    }

    @Override
    public void deletePendingByScheduleIdAndIds(UUID scheduleId, Collection<UUID> sessionIds) {
        if (sessionIds == null || sessionIds.isEmpty()) {
            return;
        }
        jpaRepository.deleteByScheduleIdAndStatusAndIdIn(
                scheduleId,
                SessionStatus.PENDENTE,
                sessionIds
        );
    }

    @Override
    public void deleteByScheduleId(UUID scheduleId) {
        jpaRepository.deleteByScheduleId(scheduleId);
    }

    @Override
    public void deleteById(UUID sessionId) {
        jpaRepository.deleteById(sessionId);
    }
}

