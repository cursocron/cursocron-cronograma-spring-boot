package com.cursocron.application.usecase;

import com.cursocron.application.port.CyclicScheduleRepositoryPort;
import com.cursocron.application.port.ScheduledSessionRepositoryPort;
import com.cursocron.application.port.StudyExecutionLogRepositoryPort;
import com.cursocron.application.port.StudyExecutionLogRepositoryPort.TopicQuestionAggregate;
import com.cursocron.application.port.StudyPlanRepositoryPort;
import com.cursocron.application.port.StudyTopicRepositoryPort;
import com.cursocron.domain.exception.DomainValidationException;
import com.cursocron.domain.exception.HistoricalDataProtectedException;
import com.cursocron.domain.exception.ResourceNotFoundException;
import com.cursocron.domain.model.CalendarExceptionType;
import com.cursocron.domain.model.CyclicSchedule;
import com.cursocron.domain.model.DaySlot;
import com.cursocron.domain.model.ScheduleCalendarException;
import com.cursocron.domain.model.ScheduleStatus;
import com.cursocron.domain.model.ScheduledSession;
import com.cursocron.domain.model.StudyExecutionLog;
import com.cursocron.domain.model.StudyPlan;
import com.cursocron.domain.model.StudyTopic;
import com.cursocron.domain.schedule.CyclicScheduleEngine;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class CyclicScheduleManagementService {

    public static final String WARNING_END_DATE_IN_PAST = "END_DATE_IN_PAST";

    private static final long MAX_SESSION_QUERY_DAYS = 366;
    private static final int DEFAULT_RECENT_EXECUTIONS_LIMIT = 3;

    public record DaySlotInput(
            LocalTime startTime,
            LocalTime endTime,
            boolean crossesMidnight,
            UUID topicId
    ) {}

    public record WeekDaySlotsInput(
            DayOfWeek dayOfWeek,
            List<DaySlotInput> slots
    ) {}

    public record CalendarExceptionInput(
            LocalDate exceptionDate,
            CalendarExceptionType exceptionType,
            String reason,
            DayOfWeek sourceDayOfWeek
    ) {}

    public record CreateScheduleCommand(
            UUID planId,
            String name,
            LocalDate startDate,
            LocalDate endDate,
            String timezone,
            List<WeekDaySlotsInput> weekDays,
            List<CalendarExceptionInput> calendarExceptions
    ) {}

    public record UpdateScheduleCommand(
            String name,
            LocalDate startDate,
            LocalDate endDate,
            String timezone,
            List<WeekDaySlotsInput> weekDays,
            List<CalendarExceptionInput> calendarExceptions,
            LocalDate referenceDate
    ) {}

    public record ScheduleSummaryView(
            CyclicSchedule schedule,
            String planTitle,
            int weeklySlotsCount,
            List<String> warnings
    ) {}

    public record DaySlotDetailView(
            int position,
            LocalTime startTime,
            LocalTime endTime,
            boolean crossesMidnight,
            StudyTopic topic,
            boolean eligibleForProjection
    ) {}

    public record WeekDaySlotsDetailView(
            DayOfWeek dayOfWeek,
            List<DaySlotDetailView> slots
    ) {}

    public record ScheduleDetailView(
            CyclicSchedule schedule,
            String planTitle,
            int weeklySlotsCount,
            List<WeekDaySlotsDetailView> weekDays,
            List<String> warnings
    ) {}

    public record ScheduledSessionView(
            ScheduledSession session,
            String scheduleName,
            StudyTopic topic,
            int topicQuestionsDone,
            int topicQuestionsCorrect,
            BigDecimal topicAccuracyPercent,
            boolean hasTimeConflict,
            List<UUID> conflictingSessionIds,
            List<StudyExecutionLog> recentExecutions
    ) {}

    private record SemanticSlot(
            DayOfWeek dayOfWeek,
            int position,
            LocalTime startTime,
            LocalTime endTime,
            boolean crossesMidnight,
            UUID topicId
    ) {}

    private record SemanticException(
            LocalDate exceptionDate,
            CalendarExceptionType exceptionType,
            DayOfWeek sourceDayOfWeek
    ) {}

    private final StudyPlanRepositoryPort planRepository;
    private final StudyTopicRepositoryPort topicRepository;
    private final CyclicScheduleRepositoryPort scheduleRepository;
    private final ScheduledSessionRepositoryPort sessionRepository;
    private final StudyExecutionLogRepositoryPort executionLogRepository;
    private final PlanKpiQueryService planKpiQueryService;
    private final CyclicScheduleEngine scheduleEngine;
    private final Clock clock;

    public CyclicScheduleManagementService(
            StudyPlanRepositoryPort planRepository,
            StudyTopicRepositoryPort topicRepository,
            CyclicScheduleRepositoryPort scheduleRepository,
            ScheduledSessionRepositoryPort sessionRepository,
            StudyExecutionLogRepositoryPort executionLogRepository,
            PlanKpiQueryService planKpiQueryService,
            CyclicScheduleEngine scheduleEngine,
            Clock clock
    ) {
        this.planRepository = planRepository;
        this.topicRepository = topicRepository;
        this.scheduleRepository = scheduleRepository;
        this.sessionRepository = sessionRepository;
        this.executionLogRepository = executionLogRepository;
        this.planKpiQueryService = planKpiQueryService;
        this.scheduleEngine = scheduleEngine;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ScheduleSummaryView> listSchedules(UUID ownerUserId, UUID planId, ScheduleStatus status) {
        List<CyclicSchedule> schedules = scheduleRepository.findAllByOwnerUserId(ownerUserId, planId, status);
        if (schedules.isEmpty()) {
            return List.of();
        }

        Map<UUID, StudyPlan> plansById = new HashMap<>();
        List<ScheduleSummaryView> result = new ArrayList<>(schedules.size());
        for (CyclicSchedule schedule : schedules) {
            StudyPlan plan = plansById.computeIfAbsent(
                    schedule.planId(),
                    id -> planRepository.findById(id).orElse(null)
            );
            result.add(toSummaryView(schedule, plan != null ? plan.title() : "", null));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public ScheduleDetailView getScheduleDetail(UUID ownerUserId, UUID scheduleId) {
        CyclicSchedule schedule = scheduleRepository.findByIdAndOwnerUserId(scheduleId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Cronograma cíclico não encontrado: " + scheduleId));
        return buildDetailView(schedule, null);
    }

    @Transactional
    public ScheduleDetailView createSchedule(UUID ownerUserId, CreateScheduleCommand cmd) {
        StudyPlan plan = planRepository.findByIdAndOwnerUserId(cmd.planId(), ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Plano de estudos não encontrado: " + cmd.planId()));

        ZoneId zoneId = parseZoneId(cmd.timezone());
        List<StudyTopic> planTopics = topicRepository.findByPlanId(plan.id());
        Map<UUID, StudyTopic> topicMap = planTopics.stream()
                .collect(Collectors.toMap(StudyTopic::id, Function.identity()));

        List<DaySlot> daySlots = buildDaySlots(cmd.weekDays(), topicMap, plan.id(), true);
        List<ScheduleCalendarException> exceptions = buildCalendarExceptions(cmd.calendarExceptions());

        OffsetDateTime now = OffsetDateTime.now(clock);
        CyclicSchedule schedule = new CyclicSchedule(
                UUID.randomUUID(),
                plan.id(),
                cmd.name(),
                ScheduleStatus.ATIVO,
                cmd.startDate(),
                cmd.endDate(),
                zoneId,
                daySlots,
                exceptions,
                now,
                now
        );

        CyclicSchedule saved = scheduleRepository.save(schedule);

        List<ScheduledSession> projected = scheduleEngine.projectFutureSessions(
                saved,
                planTopics,
                List.of(),
                saved.startDate(),
                saved.endDate()
        );
        if (!projected.isEmpty()) {
            sessionRepository.saveAll(projected);
        }

        return buildDetailView(saved, plan.title(), topicMap, null);
    }

    @Transactional
    public ScheduleDetailView updateSchedule(UUID ownerUserId, UUID scheduleId, UpdateScheduleCommand cmd) {
        CyclicSchedule existing = scheduleRepository.findByIdAndOwnerUserId(scheduleId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Cronograma cíclico não encontrado: " + scheduleId));

        StudyPlan plan = planRepository.findById(existing.planId())
                .orElseThrow(() -> new ResourceNotFoundException("Plano de estudos não encontrado: " + existing.planId()));

        ZoneId zoneId = parseZoneId(cmd.timezone());
        List<StudyTopic> planTopics = topicRepository.findByPlanId(existing.planId());
        Map<UUID, StudyTopic> topicMap = planTopics.stream()
                .collect(Collectors.toMap(StudyTopic::id, Function.identity()));

        boolean requireEligible = existing.status() == ScheduleStatus.ATIVO;
        List<DaySlot> daySlots = buildDaySlots(cmd.weekDays(), topicMap, existing.planId(), requireEligible);
        List<ScheduleCalendarException> exceptions = buildCalendarExceptions(cmd.calendarExceptions());

        OffsetDateTime now = OffsetDateTime.now(clock);
        CyclicSchedule updated = new CyclicSchedule(
                existing.id(),
                existing.planId(),
                cmd.name(),
                existing.status(),
                cmd.startDate(),
                cmd.endDate(),
                zoneId,
                daySlots,
                exceptions,
                existing.createdAt(),
                now
        );

        CyclicSchedule saved = scheduleRepository.save(updated);

        if (saved.status() == ScheduleStatus.ATIVO) {
            LocalDate anchorDate = resolveAnchorDate(saved, cmd.referenceDate());
            if (isOnlyEndDateDiff(existing, saved)) {
                applyEndDateOnlyDiff(existing, saved, planTopics, anchorDate);
            } else {
                reprojectFromAnchor(saved, planTopics, anchorDate);
            }
        } else {
            sessionRepository.deletePendingByScheduleIdAfterDate(saved.id(), saved.endDate());
        }

        return buildDetailView(saved, plan.title(), topicMap, cmd.referenceDate());
    }

    @Transactional
    public ScheduleSummaryView updateScheduleStatus(
            UUID ownerUserId,
            UUID scheduleId,
            ScheduleStatus newStatus,
            LocalDate referenceDate
    ) {
        if (newStatus == null) {
            throw new DomainValidationException("status", "Status do cronograma é obrigatório.");
        }

        CyclicSchedule existing = scheduleRepository.findByIdAndOwnerUserId(scheduleId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Cronograma cíclico não encontrado: " + scheduleId));

        List<StudyTopic> planTopics = topicRepository.findByPlanId(existing.planId());
        if (newStatus == ScheduleStatus.ATIVO && existing.status() != ScheduleStatus.ATIVO) {
            Map<UUID, StudyTopic> topicMap = planTopics.stream()
                    .collect(Collectors.toMap(StudyTopic::id, Function.identity()));
            boolean hasEligible = existing.daySlots().stream()
                    .map(slot -> topicMap.get(slot.topicId()))
                    .anyMatch(topic -> topic != null && topic.isEligibleForCycleProjection());
            if (!hasEligible) {
                throw new DomainValidationException(
                        "weekDays",
                        "O cronograma ativo precisa conter ao menos um slot com tópico elegível (não arquivado e não dominado)."
                );
            }
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        CyclicSchedule updated = new CyclicSchedule(
                existing.id(),
                existing.planId(),
                existing.name(),
                newStatus,
                existing.startDate(),
                existing.endDate(),
                existing.timezone(),
                existing.daySlots(),
                existing.calendarExceptions(),
                existing.createdAt(),
                now
        );

        CyclicSchedule saved = scheduleRepository.save(updated);
        LocalDate anchorDate = resolveAnchorDate(saved, referenceDate);

        if (newStatus == ScheduleStatus.ARQUIVADO) {
            sessionRepository.deletePendingByScheduleIdFromDate(saved.id(), anchorDate);
            sessionRepository.deletePendingByScheduleIdAfterDate(saved.id(), saved.endDate());
        } else if (newStatus == ScheduleStatus.ATIVO && existing.status() != ScheduleStatus.ATIVO) {
            reprojectFromAnchor(saved, planTopics, anchorDate);
        }

        StudyPlan plan = planRepository.findById(saved.planId()).orElse(null);
        return toSummaryView(saved, plan != null ? plan.title() : "", referenceDate);
    }

    @Transactional
    public void deleteSchedule(UUID ownerUserId, UUID scheduleId) {
        if (scheduleRepository.findByIdAndOwnerUserId(scheduleId, ownerUserId).isEmpty()) {
            throw new ResourceNotFoundException("Cronograma cíclico não encontrado: " + scheduleId);
        }
        if (executionLogRepository.existsByScheduleId(scheduleId)) {
            throw new HistoricalDataProtectedException(
                    "Não é possível excluir este cronograma porque já existem execuções registradas no histórico imutável. "
                            + "Arquive o cronograma para cancelar apenas sessões futuras preservando o histórico."
            );
        }
        sessionRepository.deleteByScheduleId(scheduleId);
        scheduleRepository.deleteById(scheduleId);
    }

    @Transactional(readOnly = true)
    public List<ScheduledSessionView> listSessions(
            UUID ownerUserId,
            LocalDate from,
            LocalDate to,
            UUID planId,
            UUID scheduleId,
            boolean includePausedSchedules
    ) {
        if (from == null || to == null) {
            throw new DomainValidationException("from", "Parâmetros 'from' e 'to' são obrigatórios.");
        }
        if (to.isBefore(from)) {
            throw new DomainValidationException("to", "A data 'to' deve ser maior ou igual à data 'from'.");
        }
        if (ChronoUnit.DAYS.between(from, to) > MAX_SESSION_QUERY_DAYS) {
            throw new DomainValidationException(
                    "to",
                    "O intervalo máximo de consulta no calendário é de " + MAX_SESSION_QUERY_DAYS + " dias."
            );
        }

        List<ScheduledSession> rawSessions = sessionRepository.findByDateRangeAndOwnerUserId(ownerUserId, from, to, planId, scheduleId);
        if (rawSessions.isEmpty()) {
            return List.of();
        }

        Map<UUID, CyclicSchedule> schedulesById = new HashMap<>();
        for (CyclicSchedule s : scheduleRepository.findAllByOwnerUserId(ownerUserId, null, null)) {
            schedulesById.put(s.id(), s);
        }

        List<ScheduledSession> visibleSessions = rawSessions.stream()
                .filter(session -> {
                    CyclicSchedule schedule = schedulesById.get(session.scheduleId());
                    if (schedule == null) {
                        return false;
                    }
                    if (session.isTerminal()) {
                        return true;
                    }
                    if (session.scheduledDate().isAfter(schedule.endDate())) {
                        return false;
                    }
                    if (schedule.status() == ScheduleStatus.ATIVO) {
                        return true;
                    }
                    return includePausedSchedules && schedule.status() == ScheduleStatus.PAUSADO;
                })
                .toList();

        if (visibleSessions.isEmpty()) {
            return List.of();
        }

        OffsetDateTime minStart = visibleSessions.stream()
                .map(ScheduledSession::plannedStartAt)
                .min(Comparator.naturalOrder())
                .orElseThrow();
        OffsetDateTime maxEnd = visibleSessions.stream()
                .map(ScheduledSession::plannedEndAt)
                .max(Comparator.naturalOrder())
                .orElseThrow();

        Map<UUID, ScheduledSession> conflictCandidates = new HashMap<>();
        for (ScheduledSession s : visibleSessions) {
            conflictCandidates.put(s.id(), s);
        }
        for (ScheduledSession overlapping : sessionRepository.findOverlappingWindow(ownerUserId, minStart, maxEnd)) {
            CyclicSchedule sch = schedulesById.get(overlapping.scheduleId());
            if (sch != null && (sch.status() == ScheduleStatus.ATIVO
                    || overlapping.isTerminal()
                    || (includePausedSchedules && sch.status() == ScheduleStatus.PAUSADO))) {
                conflictCandidates.putIfAbsent(overlapping.id(), overlapping);
            }
        }

        Map<UUID, List<UUID>> conflictsBySessionId =
                scheduleEngine.detectTimeConflicts(new ArrayList<>(conflictCandidates.values()));

        return enrichSessions(visibleSessions, schedulesById, conflictsBySessionId);
    }

    @Transactional
    public ScheduledSessionView updateSessionPeriod(
            UUID ownerUserId,
            UUID sessionId,
            OffsetDateTime plannedStartAt,
            OffsetDateTime plannedEndAt
    ) {
        ScheduledSession existing = sessionRepository.findByIdAndOwnerUserId(sessionId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Sessão agendada não encontrada: " + sessionId));

        if (existing.isTerminal()) {
            throw new HistoricalDataProtectedException(
                    "Sessões já encerradas (CONCLUIDO ou NAO_CONCLUIDO) são imutáveis e não podem ter período editado."
            );
        }
        if (plannedStartAt == null) {
            throw new DomainValidationException("plannedStartAt", "Data/hora de início prevista é obrigatória.");
        }
        if (plannedEndAt == null) {
            throw new DomainValidationException("plannedEndAt", "Data/hora de fim prevista é obrigatória.");
        }
        if (!plannedEndAt.isAfter(plannedStartAt)) {
            throw new DomainValidationException(
                    "plannedEndAt",
                    "Data/hora de fim prevista deve ser posterior ao início previsto."
            );
        }

        CyclicSchedule schedule = scheduleRepository.findById(existing.scheduleId())
                .orElseThrow(() -> new ResourceNotFoundException("Cronograma cíclico não encontrado: " + existing.scheduleId()));

        LocalDate newScheduledDate = plannedStartAt.atZoneSameInstant(schedule.timezone()).toLocalDate();
        if (newScheduledDate.isAfter(schedule.endDate())) {
            throw new DomainValidationException(
                    "plannedStartAt",
                    "Não é permitido mover uma sessão pendente para depois da data fim do cronograma (" + schedule.endDate() + ")."
            );
        }

        ScheduledSession updated = existing.withPeriod(
                newScheduledDate,
                plannedStartAt,
                plannedEndAt,
                OffsetDateTime.now(clock)
        );

        ScheduledSession saved = sessionRepository.save(updated);

        Map<UUID, CyclicSchedule> schedulesById = new HashMap<>();
        for (CyclicSchedule s : scheduleRepository.findAllByOwnerUserId(ownerUserId, null, null)) {
            schedulesById.put(s.id(), s);
        }

        List<ScheduledSession> overlapping = sessionRepository.findOverlappingWindow(ownerUserId, plannedStartAt, plannedEndAt)
                .stream()
                .filter(s -> {
                    if (s.id().equals(saved.id())) {
                        return true;
                    }
                    CyclicSchedule sch = schedulesById.get(s.scheduleId());
                    return sch != null && (sch.status() == ScheduleStatus.ATIVO || s.isTerminal());
                })
                .toList();

        Map<UUID, List<UUID>> conflictsBySessionId = scheduleEngine.detectTimeConflicts(overlapping);
        return enrichSessions(List.of(saved), schedulesById, conflictsBySessionId).getFirst();
    }

    /**
     * Hook invoked when a topic transitions to/from DOMINADO or archived changes.
     * Re-projects only future PENDENTE sessions of ATIVO schedules that reference this topic.
     */
    @Transactional
    public void reprojectActiveSchedulesForTopic(UUID planId, UUID topicId) {
        List<CyclicSchedule> activeSchedules = scheduleRepository.findActiveByPlanId(planId);
        if (activeSchedules.isEmpty()) {
            return;
        }

        List<StudyTopic> planTopics = topicRepository.findByPlanId(planId);
        for (CyclicSchedule schedule : activeSchedules) {
            boolean referencesTopic = schedule.daySlots().stream()
                    .anyMatch(slot -> slot.topicId().equals(topicId));
            if (!referencesTopic) {
                continue;
            }
            LocalDate anchorDate = resolveAnchorDate(schedule, null);
            reprojectFromAnchor(schedule, planTopics, anchorDate);
        }
    }

    private void applyEndDateOnlyDiff(
            CyclicSchedule previous,
            CyclicSchedule current,
            List<StudyTopic> planTopics,
            LocalDate anchorDate
    ) {
        if (current.endDate().isBefore(previous.endDate())) {
            // Shortened endDate: delete ONLY PENDENTE sessions strictly after new endDate
            sessionRepository.deletePendingByScheduleIdAfterDate(current.id(), current.endDate());
            return;
        }
        if (current.endDate().isAfter(previous.endDate())) {
            // Extended endDate: project ONLY (oldEndDate, newEndDate] (clamped by anchorDate)
            LocalDate extendStart = previous.endDate().plusDays(1);
            if (extendStart.isBefore(anchorDate)) {
                extendStart = anchorDate;
            }
            if (!extendStart.isAfter(current.endDate())) {
                List<ScheduledSession> existingSessions = sessionRepository.findByScheduleId(current.id());
                List<ScheduledSession> newlyProjected = scheduleEngine.projectFutureSessions(
                        current,
                        planTopics,
                        existingSessions,
                        extendStart,
                        current.endDate()
                );
                if (!newlyProjected.isEmpty()) {
                    sessionRepository.saveAll(newlyProjected);
                }
            }
            return;
        }
        // Same endDate (e.g., only schedule name changed): ensure no stale PENDENTE > endDate
        sessionRepository.deletePendingByScheduleIdAfterDate(current.id(), current.endDate());
    }

    private boolean isOnlyEndDateDiff(CyclicSchedule previous, CyclicSchedule current) {
        if (!Objects.equals(previous.startDate(), current.startDate())) {
            return false;
        }
        if (!Objects.equals(previous.timezone(), current.timezone())) {
            return false;
        }
        List<SemanticSlot> prevSlots = previous.daySlots().stream()
                .map(s -> new SemanticSlot(
                        s.dayOfWeek(), s.position(), s.startTime(), s.endTime(), s.crossesMidnight(), s.topicId()
                ))
                .toList();
        List<SemanticSlot> currSlots = current.daySlots().stream()
                .map(s -> new SemanticSlot(
                        s.dayOfWeek(), s.position(), s.startTime(), s.endTime(), s.crossesMidnight(), s.topicId()
                ))
                .toList();
        if (!prevSlots.equals(currSlots)) {
            return false;
        }

        List<SemanticException> prevEx = previous.calendarExceptions().stream()
                .sorted(Comparator.comparing(ScheduleCalendarException::exceptionDate))
                .map(e -> new SemanticException(e.exceptionDate(), e.exceptionType(), e.sourceDayOfWeek()))
                .toList();
        List<SemanticException> currEx = current.calendarExceptions().stream()
                .sorted(Comparator.comparing(ScheduleCalendarException::exceptionDate))
                .map(e -> new SemanticException(e.exceptionDate(), e.exceptionType(), e.sourceDayOfWeek()))
                .toList();
        return prevEx.equals(currEx);
    }

    private void reprojectFromAnchor(
            CyclicSchedule schedule,
            List<StudyTopic> planTopics,
            LocalDate anchorDate
    ) {
        sessionRepository.deletePendingByScheduleIdFromDate(schedule.id(), anchorDate);
        sessionRepository.deletePendingByScheduleIdAfterDate(schedule.id(), schedule.endDate());

        if (anchorDate.isAfter(schedule.endDate())) {
            return;
        }

        List<ScheduledSession> remainingSessions = sessionRepository.findByScheduleId(schedule.id());
        List<ScheduledSession> newlyProjected = scheduleEngine.projectFutureSessions(
                schedule,
                planTopics,
                remainingSessions,
                anchorDate,
                schedule.endDate()
        );
        if (!newlyProjected.isEmpty()) {
            sessionRepository.saveAll(newlyProjected);
        }
    }

    private LocalDate resolveEffectiveReferenceDate(CyclicSchedule schedule, LocalDate referenceDate) {
        return referenceDate != null
                ? referenceDate
                : LocalDate.now(clock.withZone(schedule.timezone()));
    }

    private LocalDate resolveAnchorDate(CyclicSchedule schedule, LocalDate referenceDate) {
        LocalDate candidate = resolveEffectiveReferenceDate(schedule, referenceDate);
        return candidate.isBefore(schedule.startDate()) ? schedule.startDate() : candidate;
    }

    private List<String> computeWarnings(CyclicSchedule schedule, LocalDate referenceDate) {
        LocalDate effectiveRef = resolveEffectiveReferenceDate(schedule, referenceDate);
        if (schedule.endDate().isBefore(effectiveRef)) {
            return List.of(WARNING_END_DATE_IN_PAST);
        }
        return List.of();
    }

    private ZoneId parseZoneId(String timezone) {
        if (timezone == null || timezone.trim().isEmpty()) {
            throw new DomainValidationException("timezone", "Fuso horário IANA é obrigatório.");
        }
        try {
            return ZoneId.of(timezone.trim());
        } catch (DateTimeException ex) {
            throw new DomainValidationException("timezone", "Fuso horário IANA inválido: " + timezone);
        }
    }

    private List<DaySlot> buildDaySlots(
            List<WeekDaySlotsInput> weekDays,
            Map<UUID, StudyTopic> topicMap,
            UUID planId,
            boolean requireAtLeastOneEligible
    ) {
        if (weekDays == null || weekDays.isEmpty()) {
            if (requireAtLeastOneEligible) {
                throw new DomainValidationException(
                        "weekDays",
                        "Configure ao menos um dia da semana com ao menos um slot."
                );
            }
            return List.of();
        }

        Set<DayOfWeek> seenDays = EnumSet.noneOf(DayOfWeek.class);
        List<DaySlot> allSlots = new ArrayList<>();
        int eligibleCount = 0;

        for (int d = 0; d < weekDays.size(); d++) {
            WeekDaySlotsInput dayInput = weekDays.get(d);
            if (dayInput == null || dayInput.dayOfWeek() == null) {
                throw new DomainValidationException(
                        "weekDays[" + d + "].dayOfWeek",
                        "Dia da semana (dayOfWeek) é obrigatório."
                );
            }
            if (!seenDays.add(dayInput.dayOfWeek())) {
                throw new DomainValidationException(
                        "weekDays",
                        "O dia da semana " + dayInput.dayOfWeek() + " não pode aparecer mais de uma vez em weekDays."
                );
            }

            List<DaySlotInput> rawSlots = dayInput.slots() == null ? List.of() : dayInput.slots();
            if (rawSlots.size() > CyclicSchedule.MAX_SLOTS_PER_DAY) {
                throw new DomainValidationException(
                        "weekDays[" + d + "].slots",
                        "Cada dia da semana pode ter no máximo " + CyclicSchedule.MAX_SLOTS_PER_DAY + " slots."
                );
            }

            List<DaySlot> dayBuilt = new ArrayList<>(rawSlots.size());
            for (int i = 0; i < rawSlots.size(); i++) {
                DaySlotInput slotIn = rawSlots.get(i);
                if (slotIn == null) {
                    throw new DomainValidationException(
                            "weekDays[" + d + "].slots[" + i + "]",
                            "Slot não pode ser nulo."
                    );
                }
                if (slotIn.startTime() == null) {
                    throw new DomainValidationException(
                            "weekDays[" + d + "].slots[" + i + "].startTime",
                            "Hora de início é obrigatória."
                    );
                }
                if (slotIn.endTime() == null) {
                    throw new DomainValidationException(
                            "weekDays[" + d + "].slots[" + i + "].endTime",
                            "Hora de fim é obrigatória."
                    );
                }
                if (!slotIn.crossesMidnight() && !slotIn.endTime().isAfter(slotIn.startTime())) {
                    throw new DomainValidationException(
                            "weekDays[" + d + "].slots[" + i + "].endTime",
                            "Hora de fim deve ser posterior à hora de início quando não cruza meia-noite."
                    );
                }
                if (slotIn.crossesMidnight() && slotIn.endTime().equals(slotIn.startTime())) {
                    throw new DomainValidationException(
                            "weekDays[" + d + "].slots[" + i + "].endTime",
                            "Hora de fim não pode ser igual à hora de início."
                    );
                }

                StudyTopic topic = topicMap.get(slotIn.topicId());
                if (topic == null) {
                    throw new DomainValidationException(
                            "weekDays[" + d + "].slots[" + i + "].topicId",
                            "Tópico " + slotIn.topicId() + " não pertence ao plano " + planId + "."
                    );
                }
                if (topic.isEligibleForCycleProjection()) {
                    eligibleCount++;
                }

                DaySlot built = new DaySlot(
                        UUID.randomUUID(),
                        dayInput.dayOfWeek(),
                        i,
                        slotIn.startTime(),
                        slotIn.endTime(),
                        slotIn.crossesMidnight(),
                        slotIn.topicId()
                );

                for (DaySlot previous : dayBuilt) {
                    if (previous.overlapsSameDay(built)) {
                        throw new DomainValidationException(
                                "weekDays[" + d + "].slots[" + i + "]",
                                "O slot " + (i + 1) + " sobrepõe o horário do slot " + (previous.position() + 1) + "."
                        );
                    }
                }
                dayBuilt.add(built);
            }
            allSlots.addAll(dayBuilt);
        }

        if (requireAtLeastOneEligible) {
            if (allSlots.isEmpty()) {
                throw new DomainValidationException(
                        "weekDays",
                        "Ao menos um dia da semana precisa ter ao menos um slot configurado."
                );
            }
            if (eligibleCount == 0) {
                throw new DomainValidationException(
                        "weekDays",
                        "O cronograma ativo precisa conter ao menos um slot com tópico elegível (não arquivado e não dominado)."
                );
            }
        }

        return allSlots;
    }

    private List<ScheduleCalendarException> buildCalendarExceptions(List<CalendarExceptionInput> inputs) {
        if (inputs == null || inputs.isEmpty()) {
            return List.of();
        }
        return inputs.stream()
                .map(in -> new ScheduleCalendarException(
                        UUID.randomUUID(),
                        in.exceptionDate(),
                        in.exceptionType(),
                        in.reason(),
                        in.sourceDayOfWeek()
                ))
                .sorted(Comparator.comparing(ScheduleCalendarException::exceptionDate))
                .toList();
    }

    private ScheduleSummaryView toSummaryView(
            CyclicSchedule schedule,
            String planTitle,
            LocalDate referenceDate
    ) {
        return new ScheduleSummaryView(
                schedule,
                planTitle,
                schedule.daySlots().size(),
                computeWarnings(schedule, referenceDate)
        );
    }

    private ScheduleDetailView buildDetailView(CyclicSchedule schedule, LocalDate referenceDate) {
        StudyPlan plan = planRepository.findById(schedule.planId()).orElse(null);
        Map<UUID, StudyTopic> topicMap = topicRepository.findByPlanId(schedule.planId()).stream()
                .collect(Collectors.toMap(StudyTopic::id, Function.identity()));
        return buildDetailView(schedule, plan != null ? plan.title() : "", topicMap, referenceDate);
    }

    private ScheduleDetailView buildDetailView(
            CyclicSchedule schedule,
            String planTitle,
            Map<UUID, StudyTopic> topicMap,
            LocalDate referenceDate
    ) {
        Map<DayOfWeek, List<DaySlotDetailView>> grouped = new EnumMap<>(DayOfWeek.class);
        for (DaySlot slot : schedule.daySlots()) {
            StudyTopic topic = topicMap.get(slot.topicId());
            if (topic == null) {
                continue;
            }
            grouped.computeIfAbsent(slot.dayOfWeek(), ignored -> new ArrayList<>())
                    .add(new DaySlotDetailView(
                            slot.position(),
                            slot.startTime(),
                            slot.endTime(),
                            slot.crossesMidnight(),
                            topic,
                            topic.isEligibleForCycleProjection()
                    ));
        }

        List<WeekDaySlotsDetailView> weekDays = new ArrayList<>();
        for (DayOfWeek day : DayOfWeek.values()) {
            List<DaySlotDetailView> dayList = grouped.get(day);
            if (dayList != null && !dayList.isEmpty()) {
                dayList.sort(Comparator.comparingInt(DaySlotDetailView::position));
                weekDays.add(new WeekDaySlotsDetailView(day, List.copyOf(dayList)));
            }
        }

        return new ScheduleDetailView(
                schedule,
                planTitle,
                schedule.daySlots().size(),
                List.copyOf(weekDays),
                computeWarnings(schedule, referenceDate)
        );
    }

    List<ScheduledSessionView> enrichSessionsWithConflicts(UUID ownerUserId, List<ScheduledSession> sessions) {
        if (sessions == null || sessions.isEmpty()) {
            return List.of();
        }
        Map<UUID, CyclicSchedule> schedulesById = new HashMap<>();
        for (CyclicSchedule s : scheduleRepository.findAllByOwnerUserId(ownerUserId, null, null)) {
            schedulesById.put(s.id(), s);
        }

        OffsetDateTime minStart = sessions.stream()
                .map(ScheduledSession::plannedStartAt)
                .min(Comparator.naturalOrder())
                .orElseThrow();
        OffsetDateTime maxEnd = sessions.stream()
                .map(ScheduledSession::plannedEndAt)
                .max(Comparator.naturalOrder())
                .orElseThrow();

        Map<UUID, ScheduledSession> conflictCandidates = new HashMap<>();
        for (ScheduledSession s : sessions) {
            conflictCandidates.put(s.id(), s);
        }
        for (ScheduledSession overlapping : sessionRepository.findOverlappingWindow(ownerUserId, minStart, maxEnd)) {
            CyclicSchedule sch = schedulesById.get(overlapping.scheduleId());
            if (sch != null && (sch.status() == ScheduleStatus.ATIVO || overlapping.isTerminal())) {
                conflictCandidates.putIfAbsent(overlapping.id(), overlapping);
            }
        }

        Map<UUID, List<UUID>> conflictsBySessionId =
                scheduleEngine.detectTimeConflicts(new ArrayList<>(conflictCandidates.values()));
        return enrichSessions(sessions, schedulesById, conflictsBySessionId);
    }

    List<ScheduledSessionView> enrichSessions(
            List<ScheduledSession> sessions,
            Map<UUID, CyclicSchedule> schedulesById,
            Map<UUID, List<UUID>> conflictsBySessionId
    ) {
        if (sessions == null || sessions.isEmpty()) {
            return List.of();
        }
        Set<UUID> planIds = new HashSet<>();
        Set<UUID> topicIds = new HashSet<>();
        for (ScheduledSession s : sessions) {
            planIds.add(s.planId());
            topicIds.add(s.topicId());
        }

        Map<UUID, StudyTopic> topicsById = new HashMap<>();
        Map<UUID, TopicQuestionAggregate> aggregatesByTopicId = new HashMap<>();
        for (UUID planId : planIds) {
            for (StudyTopic topic : topicRepository.findByPlanId(planId)) {
                topicsById.put(topic.id(), topic);
            }
            aggregatesByTopicId.putAll(executionLogRepository.aggregateByPlanId(planId));
        }
        Map<UUID, List<StudyExecutionLog>> recentExecutionsByTopicId =
                executionLogRepository.findRecentByTopicIds(topicIds, DEFAULT_RECENT_EXECUTIONS_LIMIT);

        List<ScheduledSessionView> views = new ArrayList<>(sessions.size());
        for (ScheduledSession session : sessions) {
            StudyTopic topic = topicsById.get(session.topicId());
            if (topic == null) {
                continue;
            }
            CyclicSchedule schedule = schedulesById.get(session.scheduleId());
            String scheduleName = schedule != null ? schedule.name() : "";
            TopicQuestionAggregate agg = aggregatesByTopicId.getOrDefault(
                    topic.id(),
                    TopicQuestionAggregate.empty(topic.id())
            );
            List<UUID> conflicting = conflictsBySessionId.getOrDefault(session.id(), List.of());
            List<StudyExecutionLog> recent = recentExecutionsByTopicId.getOrDefault(topic.id(), List.of());

            views.add(new ScheduledSessionView(
                    session,
                    scheduleName,
                    topic,
                    agg.questionsDone(),
                    agg.questionsCorrect(),
                    planKpiQueryService.calculateTopicAccuracy(agg.questionsDone(), agg.questionsCorrect()),
                    !conflicting.isEmpty(),
                    conflicting,
                    recent
            ));
        }
        return views;
    }
}
