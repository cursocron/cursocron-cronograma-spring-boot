package com.cursocron.domain.schedule;

import com.cursocron.domain.exception.DomainValidationException;
import com.cursocron.domain.exception.HistoricalDataProtectedException;
import com.cursocron.domain.exception.ResourceNotFoundException;
import com.cursocron.domain.model.CyclicSchedule;
import com.cursocron.domain.model.DaySlot;
import com.cursocron.domain.model.ExecutionOutcome;
import com.cursocron.domain.model.ExecutionSource;
import com.cursocron.domain.model.RescheduleStrategy;
import com.cursocron.domain.model.ScheduleStatus;
import com.cursocron.domain.model.ScheduledSession;
import com.cursocron.domain.model.SessionStatus;
import com.cursocron.domain.model.StudyExecutionLog;
import com.cursocron.domain.model.StudyTopic;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

public class DefaultCyclicScheduleEngine implements CyclicScheduleEngine {

    private record DateSlotKey(LocalDate date, int slotIndex) {}

    private static final Comparator<ScheduledSession> CHRONOLOGICAL_SESSION_ORDER = Comparator
            .comparing(ScheduledSession::scheduledDate)
            .thenComparingInt(ScheduledSession::slotIndex)
            .thenComparing(ScheduledSession::plannedStartAt)
            .thenComparing(ScheduledSession::id);

    private static final Comparator<ScheduledSession> CONFLICT_ORDER = Comparator
            .comparing(ScheduledSession::plannedStartAt)
            .thenComparing(ScheduledSession::plannedEndAt)
            .thenComparing(ScheduledSession::id);

    private final Clock clock;

    public DefaultCyclicScheduleEngine() {
        this(Clock.systemUTC());
    }

    public DefaultCyclicScheduleEngine(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public List<ScheduledSession> projectFutureSessions(
            CyclicSchedule schedule,
            List<StudyTopic> planTopics,
            List<ScheduledSession> existingSessions,
            LocalDate anchorDate,
            LocalDate horizonEndDate
    ) {
        if (schedule == null) {
            throw new DomainValidationException("schedule", "Cronograma cíclico é obrigatório para projeção.");
        }
        if (anchorDate == null) {
            throw new DomainValidationException("anchorDate", "Data âncora de projeção é obrigatória.");
        }
        if (horizonEndDate == null) {
            throw new DomainValidationException("horizonEndDate", "Data limite de horizonte é obrigatória.");
        }
        if (horizonEndDate.isBefore(anchorDate)) {
            throw new DomainValidationException(
                    "horizonEndDate",
                    "Data limite de horizonte não pode ser anterior à data âncora."
            );
        }

        if (schedule.status() != ScheduleStatus.ATIVO) {
            return List.of();
        }

        LocalDate effectiveAnchor = anchorDate.isBefore(schedule.startDate())
                ? schedule.startDate()
                : anchorDate;
        LocalDate effectiveEnd = horizonEndDate.isAfter(schedule.endDate())
                ? schedule.endDate()
                : horizonEndDate;

        if (effectiveEnd.isBefore(effectiveAnchor)) {
            return List.of();
        }

        Map<UUID, StudyTopic> topicById = (planTopics == null ? List.<StudyTopic>of() : planTopics).stream()
                .collect(Collectors.toMap(StudyTopic::id, Function.identity(), (a, b) -> a));

        List<ScheduledSession> scheduleExisting = (existingSessions == null ? List.<ScheduledSession>of() : existingSessions)
                .stream()
                .filter(s -> s.scheduleId().equals(schedule.id()))
                .toList();

        // Preserved sessions:
        // 1. ALL terminal sessions (CONCLUIDO | NAO_CONCLUIDO) regardless of date (immutable history)
        // 2. All PENDENTE sessions strictly before effectiveAnchor
        List<ScheduledSession> preservedSessions = scheduleExisting.stream()
                .filter(s -> s.isTerminal() || s.scheduledDate().isBefore(effectiveAnchor))
                .sorted(CHRONOLOGICAL_SESSION_ORDER)
                .toList();

        Set<DateSlotKey> occupiedSlots = new HashSet<>();
        for (ScheduledSession preserved : preservedSessions) {
            occupiedSlots.add(new DateSlotKey(preserved.scheduledDate(), preserved.slotIndex()));
        }

        List<AvailableSlotTimeline.SlotOccurrence> timeline =
                AvailableSlotTimeline.generate(schedule, effectiveAnchor, effectiveEnd);

        if (timeline.isEmpty()) {
            return List.of();
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        List<ScheduledSession> projected = new ArrayList<>();

        for (AvailableSlotTimeline.SlotOccurrence occ : timeline) {
            DateSlotKey key = new DateSlotKey(occ.scheduledDate(), occ.slotIndex());
            if (occupiedSlots.contains(key)) {
                continue;
            }

            DaySlot daySlot = occ.daySlot();
            StudyTopic topic = topicById.get(daySlot.topicId());
            if (topic == null || !topic.isEligibleForCycleProjection()) {
                continue;
            }

            int cycleRound = schedule.cycleRoundForDate(occ.scheduledDate());
            int cyclePosition = schedule.weeklyOrdinalOf(daySlot);

            projected.add(new ScheduledSession(
                    UUID.randomUUID(),
                    schedule.planId(),
                    schedule.id(),
                    daySlot.topicId(),
                    occ.scheduledDate(),
                    occ.slotIndex(),
                    occ.plannedStartAt(),
                    occ.plannedEndAt(),
                    cycleRound,
                    cyclePosition,
                    false,
                    null,
                    SessionStatus.PENDENTE,
                    now,
                    now
            ));
        }

        return List.copyOf(projected);
    }

    @Override
    public RescheduleOutcome applyMissedSessionStrategy(
            CyclicSchedule schedule,
            List<StudyTopic> planTopics,
            List<ScheduledSession> scheduleSessions,
            UUID targetSessionId,
            RescheduleStrategy strategy,
            LocalDate referenceDate,
            OffsetDateTime now,
            OffsetDateTime customPlannedStartAt,
            OffsetDateTime customPlannedEndAt
    ) {
        if (schedule == null) {
            throw new DomainValidationException("schedule", "Cronograma cíclico é obrigatório para reagendamento.");
        }
        if (targetSessionId == null) {
            throw new DomainValidationException("targetSessionId", "Identificador da sessão alvo é obrigatório.");
        }
        if (strategy == null) {
            throw new DomainValidationException("strategy", "Estratégia de reagendamento é obrigatória.");
        }
        if (referenceDate == null) {
            throw new DomainValidationException("referenceDate", "Data de referência é obrigatória.");
        }
        if (now == null) {
            throw new DomainValidationException("now", "Timestamp atual (now) é obrigatório.");
        }

        List<ScheduledSession> sameScheduleSessions =
                (scheduleSessions == null ? List.<ScheduledSession>of() : scheduleSessions).stream()
                        .filter(Objects::nonNull)
                        .filter(s -> s.scheduleId().equals(schedule.id()))
                        .sorted(CHRONOLOGICAL_SESSION_ORDER)
                        .toList();

        ScheduledSession targetSession = sameScheduleSessions.stream()
                .filter(s -> s.id().equals(targetSessionId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Sessão agendada não encontrada no cronograma: " + targetSessionId
                ));

        if (targetSession.isTerminal()) {
            throw new HistoricalDataProtectedException(
                    "Sessão já encerrada (" + targetSession.status() + ") não pode ser marcada como não concluída novamente."
            );
        }

        Map<UUID, StudyTopic> topicById = (planTopics == null ? List.<StudyTopic>of() : planTopics).stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(StudyTopic::id, Function.identity(), (a, b) -> a));

        StudyTopic targetTopic = topicById.get(targetSession.topicId());
        if (targetTopic == null) {
            throw new ResourceNotFoundException(
                    "Tópico da sessão não encontrado: " + targetSession.topicId()
            );
        }

        ScheduledSession closedSession = targetSession.markMissed(now);
        StudyExecutionLog immutableLogEntry = new StudyExecutionLog(
                UUID.randomUUID(),
                closedSession.planId(),
                closedSession.scheduleId(),
                closedSession.id(),
                targetTopic.id(),
                targetTopic.subject(),
                targetTopic.title(),
                targetTopic.block(),
                schedule.name(),
                ExecutionSource.SCHEDULED_SESSION,
                closedSession.plannedStartAt(),
                closedSession.plannedEndAt(),
                null,
                null,
                now,
                ExecutionOutcome.NAO_CONCLUIDO,
                0,
                0,
                strategy,
                targetTopic.status()
        );

        return switch (strategy) {
            case KEEP_AS_IS -> new RescheduleOutcome(
                    closedSession,
                    immutableLogEntry,
                    List.of(),
                    List.of(),
                    0,
                    false
            );
            case PUSH_QUEUE -> applyPushQueue(
                    schedule,
                    sameScheduleSessions,
                    targetSession,
                    closedSession,
                    targetTopic,
                    immutableLogEntry,
                    referenceDate,
                    now
            );
            case REABSORB_CIRCULAR -> applyReabsorbCircular(
                    schedule,
                    sameScheduleSessions,
                    targetSession,
                    closedSession,
                    targetTopic,
                    immutableLogEntry,
                    referenceDate,
                    now
            );
            case MOVE_NEXT_DAY_CUSTOM_TIME -> applyMoveNextDayCustomTime(
                    schedule,
                    sameScheduleSessions,
                    targetSession,
                    closedSession,
                    immutableLogEntry,
                    customPlannedStartAt,
                    customPlannedEndAt,
                    now
            );
        };
    }

    private RescheduleOutcome applyMoveNextDayCustomTime(
            CyclicSchedule schedule,
            List<ScheduledSession> sameScheduleSessions,
            ScheduledSession targetSession,
            ScheduledSession closedSession,
            StudyExecutionLog immutableLogEntry,
            OffsetDateTime customPlannedStartAt,
            OffsetDateTime customPlannedEndAt,
            OffsetDateTime now
    ) {
        if (customPlannedStartAt == null || customPlannedEndAt == null) {
            throw new DomainValidationException(
                    "plannedStartAt",
                    "Horário de início e fim são obrigatórios para reagendar no próximo dia."
            );
        }
        if (!customPlannedEndAt.isAfter(customPlannedStartAt)) {
            throw new DomainValidationException(
                    "plannedEndAt",
                    "O horário de fim deve ser posterior ao horário de início."
            );
        }

        LocalDate targetDate = customPlannedStartAt.toLocalDate();
        int nextSlotIndex = sameScheduleSessions.stream()
                .filter(s -> s.scheduledDate().equals(targetDate))
                .mapToInt(ScheduledSession::slotIndex)
                .max()
                .orElse(-1) + 1;

        // The shared ID lets reopening the original session identify this generated copy.
        UUID rescheduledSessionId = immutableLogEntry.id();
        ScheduledSession newSession = new ScheduledSession(
                rescheduledSessionId,
                schedule.planId(),
                schedule.id(),
                targetSession.topicId(),
                targetDate,
                nextSlotIndex,
                customPlannedStartAt,
                customPlannedEndAt,
                targetSession.cycleRound(),
                targetSession.cyclePosition(),
                false,
                null,
                SessionStatus.PENDENTE,
                now,
                now
        );

        return new RescheduleOutcome(
                closedSession,
                immutableLogEntry,
                List.of(),
                List.of(newSession),
                0,
                false,
                null
        );
    }

    private RescheduleOutcome applyPushQueue(
            CyclicSchedule schedule,
            List<ScheduledSession> sameScheduleSessions,
            ScheduledSession targetSession,
            ScheduledSession closedSession,
            StudyTopic targetTopic,
            StudyExecutionLog immutableLogEntry,
            LocalDate referenceDate,
            OffsetDateTime now
    ) {
        boolean targetIsOverdue = targetSession.scheduledDate().isBefore(referenceDate);

        List<ScheduledSession> futurePendingToShift = sameScheduleSessions.stream()
                .filter(s -> !s.id().equals(targetSession.id()))
                .filter(s -> s.status() == SessionStatus.PENDENTE)
                .filter(s -> targetIsOverdue
                        ? !s.scheduledDate().isBefore(referenceDate)
                        : isStrictlyAfterSession(s, targetSession))
                .toList();

        Set<UUID> removedIds = futurePendingToShift.stream()
                .map(ScheduledSession::id)
                .collect(Collectors.toSet());

        Set<DateSlotKey> occupiedSlots = new HashSet<>();
        occupiedSlots.add(new DateSlotKey(closedSession.scheduledDate(), closedSession.slotIndex()));
        for (ScheduledSession s : sameScheduleSessions) {
            if (!s.id().equals(targetSession.id()) && !removedIds.contains(s.id())) {
                occupiedSlots.add(new DateSlotKey(s.scheduledDate(), s.slotIndex()));
            }
        }

        List<ScheduledSession> itemsToPlace = new ArrayList<>();
        if (targetTopic.isEligibleForCycleProjection()) {
            itemsToPlace.add(targetSession);
        }
        itemsToPlace.addAll(futurePendingToShift);

        List<UUID> sessionsToRemove = futurePendingToShift.stream()
                .map(ScheduledSession::id)
                .toList();

        if (itemsToPlace.isEmpty()) {
            return new RescheduleOutcome(closedSession, immutableLogEntry, sessionsToRemove, List.of(), 0, false);
        }

        LocalDate searchStart = targetIsOverdue ? referenceDate : targetSession.scheduledDate();
        List<AvailableSlotTimeline.SlotOccurrence> allCandidates =
                AvailableSlotTimeline.generateUnclamped(schedule, searchStart, schedule.endDate().plusYears(1));

        List<AvailableSlotTimeline.SlotOccurrence> chosenSlots = new ArrayList<>(itemsToPlace.size());
        Set<DateSlotKey> usedSlots = new HashSet<>(occupiedSlots);

        for (ScheduledSession source : itemsToPlace) {
            boolean sourceOverdue = source.scheduledDate().isBefore(referenceDate);
            AvailableSlotTimeline.SlotOccurrence chosen = null;
            for (AvailableSlotTimeline.SlotOccurrence candidate : allCandidates) {
                if (candidate.scheduledDate().isBefore(referenceDate)) {
                    continue;
                }
                if (!sourceOverdue && !isStrictlyAfterSlot(
                        candidate.scheduledDate(), candidate.slotIndex(),
                        source.scheduledDate(), source.slotIndex()
                )) {
                    continue;
                }
                DateSlotKey key = new DateSlotKey(candidate.scheduledDate(), candidate.slotIndex());
                if (usedSlots.contains(key)) {
                    continue;
                }
                chosen = candidate;
                usedSlots.add(key);
                break;
            }
            if (chosen == null) {
                break;
            }
            chosenSlots.add(chosen);
        }

        int placedCount = chosenSlots.size();
        int unplacedCount = itemsToPlace.size() - placedCount;

        List<ScheduledSession> created = new ArrayList<>(placedCount);
        for (int i = 0; i < placedCount; i++) {
            ScheduledSession source = itemsToPlace.get(i);
            AvailableSlotTimeline.SlotOccurrence slot = chosenSlots.get(i);
            created.add(new ScheduledSession(
                    UUID.randomUUID(),
                    schedule.planId(),
                    schedule.id(),
                    source.topicId(),
                    slot.scheduledDate(),
                    slot.slotIndex(),
                    slot.plannedStartAt(),
                    slot.plannedEndAt(),
                    source.cycleRound(),
                    source.cyclePosition(),
                    source.isReabsorbed(),
                    source.reabsorbedOrder(),
                    SessionStatus.PENDENTE,
                    now,
                    now
            ));
        }

        LocalDate updatedEndDate = null;
        if (placedCount > 0) {
            LocalDate lastPlacedDate = chosenSlots.get(placedCount - 1).scheduledDate();
            if (lastPlacedDate.isAfter(schedule.endDate())) {
                updatedEndDate = lastPlacedDate;
            }
        }

        return new RescheduleOutcome(
                closedSession,
                immutableLogEntry,
                sessionsToRemove,
                created,
                unplacedCount,
                false,
                updatedEndDate
        );
    }

    private RescheduleOutcome applyReabsorbCircular(
            CyclicSchedule schedule,
            List<ScheduledSession> sameScheduleSessions,
            ScheduledSession targetSession,
            ScheduledSession closedSession,
            StudyTopic targetTopic,
            StudyExecutionLog immutableLogEntry,
            LocalDate referenceDate,
            OffsetDateTime now
    ) {
        if (!targetTopic.isEligibleForCycleProjection()) {
            return new RescheduleOutcome(closedSession, immutableLogEntry, List.of(), List.of(), 0, false);
        }

        boolean targetIsOverdue = targetSession.scheduledDate().isBefore(referenceDate);
        LocalDate searchStart = targetIsOverdue ? referenceDate : targetSession.scheduledDate();
        LocalDate strictlyAfterDate = targetIsOverdue ? null : targetSession.scheduledDate();
        int strictlyAfterSlotIndex = targetIsOverdue ? -1 : targetSession.slotIndex();

        Set<DateSlotKey> allExistingOccupied = new HashSet<>();
        allExistingOccupied.add(new DateSlotKey(closedSession.scheduledDate(), closedSession.slotIndex()));
        for (ScheduledSession s : sameScheduleSessions) {
            allExistingOccupied.add(new DateSlotKey(s.scheduledDate(), s.slotIndex()));
        }

        List<AvailableSlotTimeline.SlotOccurrence> freeSlots = collectNextFreeSlotsUpToEndDate(
                schedule,
                searchStart,
                referenceDate,
                strictlyAfterDate,
                strictlyAfterSlotIndex,
                allExistingOccupied,
                1
        );

        if (freeSlots.isEmpty()) {
            // No free model slot available up to schedule.endDate() -> behave as KEEP_AS_IS with noSlotAvailable = true
            return new RescheduleOutcome(
                    closedSession,
                    immutableLogEntry,
                    List.of(),
                    List.of(),
                    0,
                    true
            );
        }

        AvailableSlotTimeline.SlotOccurrence freeSlot = freeSlots.getFirst();
        int targetRound = schedule.cycleRoundForDate(freeSlot.scheduledDate());
        int maxReabsorbedOrder = sameScheduleSessions.stream()
                .filter(s -> s.reabsorbedOrder() != null)
                .mapToInt(ScheduledSession::reabsorbedOrder)
                .max()
                .orElse(0);
        int nextReabsorbedOrder = maxReabsorbedOrder + 1;

        ScheduledSession reabsorbedSession = new ScheduledSession(
                UUID.randomUUID(),
                schedule.planId(),
                schedule.id(),
                targetSession.topicId(),
                freeSlot.scheduledDate(),
                freeSlot.slotIndex(),
                freeSlot.plannedStartAt(),
                freeSlot.plannedEndAt(),
                targetRound,
                targetSession.cyclePosition(),
                true,
                nextReabsorbedOrder,
                SessionStatus.PENDENTE,
                now,
                now
        );

        return new RescheduleOutcome(
                closedSession,
                immutableLogEntry,
                List.of(),
                List.of(reabsorbedSession),
                0,
                false
        );
    }

    private List<AvailableSlotTimeline.SlotOccurrence> collectNextFreeSlotsUpToEndDate(
            CyclicSchedule schedule,
            LocalDate startDate,
            LocalDate minDate,
            LocalDate strictlyAfterDate,
            int strictlyAfterSlotIndex,
            Set<DateSlotKey> occupiedSlots,
            int maxCount
    ) {
        if (maxCount <= 0) {
            return List.of();
        }

        LocalDate cursor = startDate.isBefore(minDate) ? minDate : startDate;
        if (cursor.isBefore(schedule.startDate())) {
            cursor = schedule.startDate();
        }
        if (cursor.isAfter(schedule.endDate())) {
            return List.of();
        }

        List<AvailableSlotTimeline.SlotOccurrence> candidates =
                AvailableSlotTimeline.generate(schedule, cursor, schedule.endDate());
        if (candidates.isEmpty()) {
            return List.of();
        }

        List<AvailableSlotTimeline.SlotOccurrence> collected = new ArrayList<>(Math.min(maxCount, candidates.size()));
        for (AvailableSlotTimeline.SlotOccurrence slot : candidates) {
            if (slot.scheduledDate().isBefore(minDate)) {
                continue;
            }
            if (strictlyAfterDate != null && !isStrictlyAfterSlot(
                    slot.scheduledDate(), slot.slotIndex(),
                    strictlyAfterDate, strictlyAfterSlotIndex
            )) {
                continue;
            }
            if (occupiedSlots.contains(new DateSlotKey(slot.scheduledDate(), slot.slotIndex()))) {
                continue;
            }
            collected.add(slot);
            if (collected.size() == maxCount) {
                break;
            }
        }

        return List.copyOf(collected);
    }

    private static boolean isStrictlyAfterSession(ScheduledSession candidate, ScheduledSession reference) {
        if (candidate.scheduledDate().isAfter(reference.scheduledDate())) {
            return true;
        }
        if (candidate.scheduledDate().isBefore(reference.scheduledDate())) {
            return false;
        }
        if (candidate.slotIndex() != reference.slotIndex()) {
            return candidate.slotIndex() > reference.slotIndex();
        }
        return candidate.plannedStartAt().isAfter(reference.plannedStartAt());
    }

    private static boolean isStrictlyAfterSlot(
            LocalDate date,
            int slotIndex,
            LocalDate refDate,
            int refSlotIndex
    ) {
        if (date.isAfter(refDate)) {
            return true;
        }
        if (date.isBefore(refDate)) {
            return false;
        }
        return slotIndex > refSlotIndex;
    }

    @Override
    public Map<UUID, List<UUID>> detectTimeConflicts(List<ScheduledSession> sessions) {
        if (sessions == null || sessions.size() < 2) {
            return Map.of();
        }

        List<ScheduledSession> sorted = sessions.stream()
                .filter(Objects::nonNull)
                .sorted(CONFLICT_ORDER)
                .toList();

        Map<UUID, List<UUID>> conflicts = new HashMap<>();

        for (int i = 0; i < sorted.size(); i++) {
            ScheduledSession first = sorted.get(i);
            for (int j = i + 1; j < sorted.size(); j++) {
                ScheduledSession second = sorted.get(j);
                if (first.id().equals(second.id())) {
                    continue;
                }
                if (!second.plannedStartAt().isBefore(first.plannedEndAt())) {
                    break;
                }
                if (first.plannedStartAt().isBefore(second.plannedEndAt())) {
                    conflicts.computeIfAbsent(first.id(), k -> new ArrayList<>()).add(second.id());
                    conflicts.computeIfAbsent(second.id(), k -> new ArrayList<>()).add(first.id());
                }
            }
        }

        if (conflicts.isEmpty()) {
            return Map.of();
        }

        Map<UUID, List<UUID>> immutableResult = new LinkedHashMap<>();
        for (ScheduledSession session : sorted) {
            List<UUID> ids = conflicts.get(session.id());
            if (ids != null && !ids.isEmpty()) {
                immutableResult.put(session.id(), List.copyOf(ids));
            }
        }
        return Map.copyOf(immutableResult);
    }
}
