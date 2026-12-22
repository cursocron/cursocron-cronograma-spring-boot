package com.cursocron.application.port;

import com.cursocron.domain.model.ScheduledSession;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ScheduledSessionRepositoryPort {

    ScheduledSession save(ScheduledSession session);

    List<ScheduledSession> saveAll(List<ScheduledSession> sessions);

    Optional<ScheduledSession> findById(UUID sessionId);

    Optional<ScheduledSession> findByIdAndOwnerUserId(UUID sessionId, UUID ownerUserId);

    List<ScheduledSession> findByScheduleId(UUID scheduleId);

    List<ScheduledSession> findByDateRange(
            LocalDate from,
            LocalDate to,
            UUID planId,
            UUID scheduleId
    );

    List<ScheduledSession> findByDateRangeAndOwnerUserId(
            UUID ownerUserId,
            LocalDate from,
            LocalDate to,
            UUID planId,
            UUID scheduleId
    );

    List<ScheduledSession> findOverlappingWindow(
            UUID ownerUserId,
            OffsetDateTime windowStart,
            OffsetDateTime windowEnd
    );

    List<ScheduledSession> findPendingBeforeDateByScheduleIds(
            Collection<UUID> scheduleIds,
            LocalDate referenceDate
    );

    Optional<ScheduledSession> findFirstPendingAfterDateByScheduleIds(
            Collection<UUID> scheduleIds,
            LocalDate referenceDate
    );

    Optional<LocalDate> findMaxScheduledDateByScheduleId(UUID scheduleId);

    void deletePendingByScheduleIdFromDate(UUID scheduleId, LocalDate fromDate);

    void deletePendingByScheduleIdAfterDate(UUID scheduleId, LocalDate maxDateInclusive);

    void deletePendingByScheduleIdAndIds(UUID scheduleId, Collection<UUID> sessionIds);

    void deleteByScheduleId(UUID scheduleId);

    void deleteById(UUID sessionId);
}

