package com.cursocron.application.usecase;

import com.cursocron.application.port.CyclicScheduleRepositoryPort;
import com.cursocron.application.port.ScheduledSessionRepositoryPort;
import com.cursocron.application.port.StudyExecutionLogRepositoryPort;
import com.cursocron.application.port.StudyExecutionLogRepositoryPort.TopicQuestionAggregate;
import com.cursocron.application.port.StudyTopicRepositoryPort;
import com.cursocron.application.usecase.CyclicScheduleManagementService.ScheduledSessionView;
import com.cursocron.application.usecase.StudyPlanManagementService.TopicWithMetricsView;
import com.cursocron.domain.exception.DomainValidationException;
import com.cursocron.domain.exception.HistoricalDataProtectedException;
import com.cursocron.domain.exception.ResourceNotFoundException;
import com.cursocron.domain.kpi.ParetoKpiSnapshot;
import com.cursocron.domain.model.CyclicSchedule;
import com.cursocron.domain.model.ExecutionOutcome;
import com.cursocron.domain.model.ExecutionSource;
import com.cursocron.domain.model.KpiScope;
import com.cursocron.domain.model.RescheduleStrategy;
import com.cursocron.domain.model.ScheduledSession;
import com.cursocron.domain.model.SessionStatus;
import com.cursocron.domain.model.StudyExecutionLog;
import com.cursocron.domain.model.StudyTopic;
import com.cursocron.domain.model.TopicStatus;
import com.cursocron.domain.schedule.CyclicScheduleEngine;
import com.cursocron.domain.schedule.RescheduleOutcome;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
public class SessionExecutionService {

    public record CompleteSessionCommand(
            OffsetDateTime actualStartAt,
            OffsetDateTime actualEndAt,
            int questionsDone,
            int questionsCorrect,
            TopicStatus resultingTopicStatus
    ) {}

    public record PunctualCheckInCommand(
            OffsetDateTime actualStartAt,
            OffsetDateTime actualEndAt,
            int questionsDone,
            int questionsCorrect,
            TopicStatus resultingTopicStatus
    ) {}

    public record CheckInResultView(
            StudyExecutionLog executionLog,
            TopicWithMetricsView updatedTopic,
            ParetoKpiSnapshot principalKpis,
            ParetoKpiSnapshot consolidatedKpis
    ) {}

    public record MissSessionCommand(
            RescheduleStrategy strategy,
            LocalDate referenceDate,
            OffsetDateTime plannedStartAt,
            OffsetDateTime plannedEndAt
    ) {
        public MissSessionCommand(RescheduleStrategy strategy, LocalDate referenceDate) {
            this(strategy, referenceDate, null, null);
        }
    }

    public record MissSessionResultView(
            StudyExecutionLog executionLog,
            RescheduleStrategy strategyApplied,
            UUID affectedScheduleId,
            List<ScheduledSessionView> rescheduledSessions,
            int unplacedCount,
            boolean noSlotAvailable
    ) {}

    public record ReopenSessionResultView(
            ScheduledSessionView session,
            TopicWithMetricsView updatedTopic,
            ParetoKpiSnapshot principalKpis,
            ParetoKpiSnapshot consolidatedKpis
    ) {}

    private final ScheduledSessionRepositoryPort sessionRepository;
    private final CyclicScheduleRepositoryPort scheduleRepository;
    private final StudyTopicRepositoryPort topicRepository;
    private final StudyExecutionLogRepositoryPort executionLogRepository;
    private final PlanKpiQueryService planKpiQueryService;
    private final CyclicScheduleManagementService scheduleManagementService;
    private final CyclicScheduleEngine scheduleEngine;
    private final Clock clock;

    public SessionExecutionService(
            ScheduledSessionRepositoryPort sessionRepository,
            CyclicScheduleRepositoryPort scheduleRepository,
            StudyTopicRepositoryPort topicRepository,
            StudyExecutionLogRepositoryPort executionLogRepository,
            PlanKpiQueryService planKpiQueryService,
            CyclicScheduleManagementService scheduleManagementService,
            CyclicScheduleEngine scheduleEngine,
            Clock clock
    ) {
        this.sessionRepository = sessionRepository;
        this.scheduleRepository = scheduleRepository;
        this.topicRepository = topicRepository;
        this.executionLogRepository = executionLogRepository;
        this.planKpiQueryService = planKpiQueryService;
        this.scheduleManagementService = scheduleManagementService;
        this.scheduleEngine = scheduleEngine;
        this.clock = clock;
    }

    @Transactional
    public CheckInResultView completeSession(UUID ownerUserId, UUID sessionId, CompleteSessionCommand cmd) {
        if (cmd == null) {
            throw new DomainValidationException("request", "Dados do check-in são obrigatórios.");
        }

        ScheduledSession existingSession = sessionRepository.findByIdAndOwnerUserId(sessionId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Sessão agendada não encontrada: " + sessionId));

        if (existingSession.isTerminal() || executionLogRepository.existsByScheduledSessionId(sessionId)) {
            throw new HistoricalDataProtectedException(
                    "Sessão já encerrada (" + existingSession.status() + ") não pode ser concluída novamente."
            );
        }

        validateCompleteCommand(cmd);

        StudyTopic existingTopic = topicRepository.findById(existingSession.topicId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Tópico da sessão não encontrado: " + existingSession.topicId()
                ));

        CyclicSchedule schedule = scheduleRepository.findById(existingSession.scheduleId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Cronograma cíclico da sessão não encontrado: " + existingSession.scheduleId()
                ));

        OffsetDateTime now = OffsetDateTime.now(clock);

        // 1. Mark session as CONCLUIDO (terminal immutable state)
        ScheduledSession completedSession = existingSession.markCompleted(now);
        sessionRepository.save(completedSession);

        // 2. Append immutable execution log with topic & schedule snapshots
        StudyExecutionLog executionLog = new StudyExecutionLog(
                UUID.randomUUID(),
                completedSession.planId(),
                completedSession.scheduleId(),
                completedSession.id(),
                existingTopic.id(),
                existingTopic.subject(),
                existingTopic.title(),
                existingTopic.block(),
                schedule.name(),
                ExecutionSource.SCHEDULED_SESSION,
                completedSession.plannedStartAt(),
                completedSession.plannedEndAt(),
                cmd.actualStartAt(),
                cmd.actualEndAt(),
                now,
                ExecutionOutcome.CONCLUIDO,
                cmd.questionsDone(),
                cmd.questionsCorrect(),
                null,
                cmd.resultingTopicStatus()
        );
        StudyExecutionLog savedLog = executionLogRepository.append(executionLog);

        // 3. Update topic status (including NAO_INICIADO -> EM_ANDAMENTO or -> DOMINADO)
        boolean wasEligible = existingTopic.isEligibleForCycleProjection();
        StudyTopic updatedTopic = existingTopic.status() != cmd.resultingTopicStatus()
                ? topicRepository.save(existingTopic.withStatus(cmd.resultingTopicStatus(), now))
                : existingTopic;

        // 4. Reproject active schedules if topic eligibility changed (e.g. became DOMINADO -> FR-008)
        if (wasEligible != updatedTopic.isEligibleForCycleProjection()) {
            scheduleManagementService.reprojectActiveSchedulesForTopic(
                    updatedTopic.planId(),
                    updatedTopic.id()
            );
        }

        // 5. Derive updated topic metrics & deterministic KPIs (PRINCIPAL + CONSOLIDADO)
        TopicQuestionAggregate topicAggregate = executionLogRepository.aggregateByTopicId(updatedTopic.id());
        int topicDone = topicAggregate.questionsDone();
        int topicCorrect = topicAggregate.questionsCorrect();
        TopicWithMetricsView updatedTopicView = new TopicWithMetricsView(
                updatedTopic,
                topicDone,
                topicCorrect,
                planKpiQueryService.calculateTopicAccuracy(topicDone, topicCorrect),
                topicDone > 0,
                topicAggregate.hasExecutionHistory()
        );

        ParetoKpiSnapshot principalKpis =
                planKpiQueryService.calculatePlanKpis(ownerUserId, completedSession.planId(), KpiScope.PRINCIPAL);
        ParetoKpiSnapshot consolidatedKpis =
                planKpiQueryService.calculatePlanKpis(ownerUserId, completedSession.planId(), KpiScope.CONSOLIDADO);

        return new CheckInResultView(savedLog, updatedTopicView, principalKpis, consolidatedKpis);
    }

    @Transactional
    public MissSessionResultView missSession(UUID ownerUserId, UUID sessionId, MissSessionCommand cmd) {
        if (cmd == null || cmd.strategy() == null) {
            throw new DomainValidationException(
                    "strategy",
                    "Estratégia de reagendamento é obrigatória (PUSH_QUEUE, REABSORB_CIRCULAR ou KEEP_AS_IS)."
            );
        }

        ScheduledSession existingSession = sessionRepository.findByIdAndOwnerUserId(sessionId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Sessão agendada não encontrada: " + sessionId));

        if (existingSession.isTerminal() || executionLogRepository.existsByScheduledSessionId(sessionId)) {
            throw new HistoricalDataProtectedException(
                    "Sessão já encerrada (" + existingSession.status() + ") não pode ser marcada como não concluída novamente."
            );
        }

        CyclicSchedule schedule = scheduleRepository.findById(existingSession.scheduleId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Cronograma cíclico da sessão não encontrado: " + existingSession.scheduleId()
                ));

        List<StudyTopic> planTopics = topicRepository.findByPlanId(existingSession.planId());
        List<ScheduledSession> scheduleSessions = sessionRepository.findByScheduleId(schedule.id());

        LocalDate effectiveReferenceDate = cmd.referenceDate() != null
                ? cmd.referenceDate()
                : LocalDate.now(clock.withZone(schedule.timezone()));
        OffsetDateTime now = OffsetDateTime.now(clock);

        RescheduleOutcome outcome = scheduleEngine.applyMissedSessionStrategy(
                schedule,
                planTopics,
                scheduleSessions,
                sessionId,
                cmd.strategy(),
                effectiveReferenceDate,
                now,
                cmd.plannedStartAt(),
                cmd.plannedEndAt()
        );

        // 1. Update target session to NAO_CONCLUIDO (immutable terminal state)
        sessionRepository.save(outcome.closedSession());

        // 2. Append immutable execution log entry
        StudyExecutionLog savedLog = executionLogRepository.append(outcome.immutableLogEntry());

        // 3. Replace ONLY future PENDENTE sessions of the affected schedule (never touches history or other schedules)
        if (!outcome.sessionsToRemove().isEmpty()) {
            sessionRepository.deletePendingByScheduleIdAndIds(schedule.id(), outcome.sessionsToRemove());
        }
        if (!outcome.sessionsToCreateOrUpdate().isEmpty()) {
            sessionRepository.saveAll(outcome.sessionsToCreateOrUpdate());
        }
        if (outcome.updatedScheduleEndDate() != null) {
            CyclicSchedule updatedSchedule = new CyclicSchedule(
                    schedule.id(),
                    schedule.planId(),
                    schedule.name(),
                    schedule.status(),
                    schedule.startDate(),
                    outcome.updatedScheduleEndDate(),
                    schedule.timezone(),
                    schedule.daySlots(),
                    schedule.calendarExceptions(),
                    schedule.createdAt(),
                    now
            );
            scheduleRepository.save(updatedSchedule);
        }

        // 4. Reload remaining PENDENTE sessions of the affected schedule in chronological order
        List<ScheduledSession> remainingPending = sessionRepository.findByScheduleId(schedule.id()).stream()
                .filter(s -> s.status() == SessionStatus.PENDENTE)
                .sorted(Comparator.comparing(ScheduledSession::plannedStartAt)
                        .thenComparingInt(ScheduledSession::slotIndex)
                        .thenComparing(ScheduledSession::id))
                .toList();

        List<ScheduledSessionView> enrichedPending =
                scheduleManagementService.enrichSessionsWithConflicts(ownerUserId, remainingPending);

        return new MissSessionResultView(
                savedLog,
                cmd.strategy(),
                schedule.id(),
                enrichedPending,
                outcome.unplacedCount(),
                outcome.noSlotAvailable()
        );
    }

    public ScheduledSessionView updateSessionTime(
            UUID ownerUserId,
            UUID sessionId,
            OffsetDateTime plannedStartAt,
            OffsetDateTime plannedEndAt
    ) {
        if (plannedStartAt == null || plannedEndAt == null) {
            throw new DomainValidationException(
                    "plannedStartAt",
                    "Horário de início e fim são obrigatórios."
            );
        }
        if (!plannedEndAt.isAfter(plannedStartAt)) {
            throw new DomainValidationException(
                    "plannedEndAt",
                    "O horário de fim deve ser posterior ao horário de início."
            );
        }

        ScheduledSession existing = sessionRepository.findByIdAndOwnerUserId(sessionId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Sessão agendada não encontrada: " + sessionId));

        if (existing.status() != SessionStatus.PENDENTE) {
            throw new HistoricalDataProtectedException(
                    "Apenas sessões com status PENDENTE podem ter o horário alterado."
            );
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        ScheduledSession updated = existing.withPeriod(plannedStartAt.toLocalDate(), plannedStartAt, plannedEndAt, now);
        ScheduledSession saved = sessionRepository.save(updated);

        return scheduleManagementService.enrichSessionsWithConflicts(ownerUserId, List.of(saved)).get(0);
    }

    @Transactional
    public ReopenSessionResultView reopenSession(UUID ownerUserId, UUID sessionId, LocalDate referenceDate) {
        ScheduledSession existingSession = sessionRepository.findByIdAndOwnerUserId(sessionId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Sessão agendada não encontrada: " + sessionId));

        if (!existingSession.isTerminal()) {
            throw new DomainValidationException(
                    "status",
                    "Apenas sessões encerradas (CONCLUIDO ou NAO_CONCLUIDO) podem ser reabertas."
            );
        }

        CyclicSchedule schedule = scheduleRepository.findById(existingSession.scheduleId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Cronograma cíclico da sessão não encontrado: " + existingSession.scheduleId()
                ));

        LocalDate effectiveReferenceDate = referenceDate != null
                ? referenceDate
                : LocalDate.now(clock.withZone(schedule.timezone()));

        if (existingSession.scheduledDate().isAfter(effectiveReferenceDate)) {
            throw new HistoricalDataProtectedException(
                    "Sessões futuras não podem ter o status alterado."
            );
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        ScheduledSession reopened = existingSession.reopen(now);
        ScheduledSession saved = sessionRepository.save(reopened);

        if (existingSession.status() == SessionStatus.NAO_CONCLUIDO) {
            removeCustomRescheduledSession(schedule.id(), sessionId);
        }

        // Remove execution log linked to this session so topic metrics & KPIs are recalculated cleanly
        executionLogRepository.deleteByScheduledSessionId(sessionId);

        StudyTopic topic = topicRepository.findById(saved.topicId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Tópico da sessão não encontrado: " + saved.topicId()
                ));

        TopicQuestionAggregate topicAggregate = executionLogRepository.aggregateByTopicId(topic.id());
        int topicDone = topicAggregate.questionsDone();
        int topicCorrect = topicAggregate.questionsCorrect();
        TopicWithMetricsView updatedTopicView = new TopicWithMetricsView(
                topic,
                topicDone,
                topicCorrect,
                planKpiQueryService.calculateTopicAccuracy(topicDone, topicCorrect),
                topicDone > 0,
                topicAggregate.hasExecutionHistory()
        );

        ParetoKpiSnapshot principalKpis =
                planKpiQueryService.calculatePlanKpis(ownerUserId, saved.planId(), KpiScope.PRINCIPAL);
        ParetoKpiSnapshot consolidatedKpis =
                planKpiQueryService.calculatePlanKpis(ownerUserId, saved.planId(), KpiScope.CONSOLIDADO);

        ScheduledSessionView sessionView =
                scheduleManagementService.enrichSessionsWithConflicts(ownerUserId, List.of(saved)).get(0);

        return new ReopenSessionResultView(sessionView, updatedTopicView, principalKpis, consolidatedKpis);
    }

    private void removeCustomRescheduledSession(UUID scheduleId, UUID originalSessionId) {
        executionLogRepository.findByScheduledSessionId(originalSessionId)
                .filter(log -> log.rescheduleStrategy() == RescheduleStrategy.MOVE_NEXT_DAY_CUSTOM_TIME)
                .map(StudyExecutionLog::id)
                .filter(copySessionId -> !copySessionId.equals(originalSessionId))
                .ifPresent(copySessionId -> sessionRepository.deletePendingByScheduleIdAndIds(
                        scheduleId,
                        List.of(copySessionId)
                ));
    }

    @Transactional
    public ScheduledSessionView createSession(
            UUID ownerUserId,
            UUID scheduleId,
            UUID topicId,
            OffsetDateTime plannedStartAt,
            OffsetDateTime plannedEndAt
    ) {
        if (plannedStartAt == null || plannedEndAt == null) {
            throw new DomainValidationException(
                    "plannedStartAt",
                    "Horário de início e fim são obrigatórios."
            );
        }
        if (!plannedEndAt.isAfter(plannedStartAt)) {
            throw new DomainValidationException(
                    "plannedEndAt",
                    "O horário de fim deve ser posterior ao horário de início."
            );
        }

        CyclicSchedule schedule = scheduleRepository.findByIdAndOwnerUserId(scheduleId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Cronograma cíclico não encontrado: " + scheduleId));
        StudyTopic topic = topicRepository.findByIdAndOwnerUserId(topicId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Tópico não encontrado: " + topicId));

        LocalDate scheduledDate = plannedStartAt.toLocalDate();
        int nextSlotIndex = (int) sessionRepository.findByScheduleId(scheduleId).stream()
                .filter(s -> s.scheduledDate().equals(scheduledDate))
                .count();

        OffsetDateTime now = OffsetDateTime.now(clock);
        ScheduledSession newSession = new ScheduledSession(
                UUID.randomUUID(),
                schedule.planId(),
                schedule.id(),
                topic.id(),
                scheduledDate,
                nextSlotIndex,
                plannedStartAt,
                plannedEndAt,
                1,
                0,
                false,
                null,
                SessionStatus.PENDENTE,
                now,
                now
        );
        ScheduledSession saved = sessionRepository.save(newSession);
        return scheduleManagementService.enrichSessionsWithConflicts(ownerUserId, List.of(saved)).get(0);
    }

    @Transactional
    public void deleteSession(UUID ownerUserId, UUID sessionId) {
        sessionRepository.findByIdAndOwnerUserId(sessionId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Sessão agendada não encontrada: " + sessionId));
        executionLogRepository.deleteByScheduledSessionId(sessionId);
        sessionRepository.deleteById(sessionId);
    }

    @Transactional
    public CheckInResultView recordPunctualStudy(UUID ownerUserId, UUID topicId, PunctualCheckInCommand cmd) {
        if (cmd == null) {
            throw new DomainValidationException("request", "Dados da consulta pontual são obrigatórios.");
        }

        validateCheckInFields(
                cmd.actualStartAt(),
                cmd.actualEndAt(),
                cmd.questionsDone(),
                cmd.questionsCorrect(),
                cmd.resultingTopicStatus()
        );

        StudyTopic existingTopic = topicRepository.findByIdAndOwnerUserId(topicId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Tópico não encontrado: " + topicId));

        OffsetDateTime now = OffsetDateTime.now(clock);

        // 1. Append immutable execution log with PUNCTUAL_STUDY source and topic snapshots
        StudyExecutionLog executionLog = new StudyExecutionLog(
                UUID.randomUUID(),
                existingTopic.planId(),
                null,
                null,
                existingTopic.id(),
                existingTopic.subject(),
                existingTopic.title(),
                existingTopic.block(),
                null,
                ExecutionSource.PUNCTUAL_STUDY,
                null,
                null,
                cmd.actualStartAt(),
                cmd.actualEndAt(),
                now,
                ExecutionOutcome.CONCLUIDO,
                cmd.questionsDone(),
                cmd.questionsCorrect(),
                null,
                cmd.resultingTopicStatus()
        );
        StudyExecutionLog savedLog = executionLogRepository.append(executionLog);

        // 2. Update topic status (e.g., NAO_INICIADO -> EM_ANDAMENTO or -> DOMINADO)
        boolean wasEligible = existingTopic.isEligibleForCycleProjection();
        StudyTopic updatedTopic = existingTopic.status() != cmd.resultingTopicStatus()
                ? topicRepository.save(existingTopic.withStatus(cmd.resultingTopicStatus(), now))
                : existingTopic;

        // 3. Reproject active schedules if topic eligibility changed (e.g. became DOMINADO -> FR-008)
        if (wasEligible != updatedTopic.isEligibleForCycleProjection()) {
            scheduleManagementService.reprojectActiveSchedulesForTopic(
                    updatedTopic.planId(),
                    updatedTopic.id()
            );
        }

        // 4. Derive updated topic metrics & deterministic KPIs (PRINCIPAL isolated vs. CONSOLIDADO)
        TopicQuestionAggregate topicAggregate = executionLogRepository.aggregateByTopicId(updatedTopic.id());
        int topicDone = topicAggregate.questionsDone();
        int topicCorrect = topicAggregate.questionsCorrect();
        TopicWithMetricsView updatedTopicView = new TopicWithMetricsView(
                updatedTopic,
                topicDone,
                topicCorrect,
                planKpiQueryService.calculateTopicAccuracy(topicDone, topicCorrect),
                topicDone > 0,
                topicAggregate.hasExecutionHistory()
        );

        ParetoKpiSnapshot principalKpis =
                planKpiQueryService.calculatePlanKpis(ownerUserId, updatedTopic.planId(), KpiScope.PRINCIPAL);
        ParetoKpiSnapshot consolidatedKpis =
                planKpiQueryService.calculatePlanKpis(ownerUserId, updatedTopic.planId(), KpiScope.CONSOLIDADO);

        return new CheckInResultView(savedLog, updatedTopicView, principalKpis, consolidatedKpis);
    }

    private void validateCompleteCommand(CompleteSessionCommand cmd) {
        validateCheckInFields(
                cmd.actualStartAt(),
                cmd.actualEndAt(),
                cmd.questionsDone(),
                cmd.questionsCorrect(),
                cmd.resultingTopicStatus()
        );
    }

    private void validateCheckInFields(
            OffsetDateTime actualStartAt,
            OffsetDateTime actualEndAt,
            int questionsDone,
            int questionsCorrect,
            TopicStatus resultingTopicStatus
    ) {
        if (actualStartAt == null) {
            throw new DomainValidationException(
                    "actualStartAt",
                    "Data/hora efetiva de início é obrigatória."
            );
        }
        if (actualEndAt == null) {
            throw new DomainValidationException(
                    "actualEndAt",
                    "Data/hora efetiva de fim é obrigatória."
            );
        }
        if (!actualEndAt.isAfter(actualStartAt)) {
            throw new DomainValidationException(
                    "actualEndAt",
                    "Data/hora efetiva de fim deve ser posterior à data/hora efetiva de início."
            );
        }
        if (questionsDone < 0) {
            throw new DomainValidationException(
                    "questionsDone",
                    "Questões realizadas deve ser maior ou igual a zero."
            );
        }
        if (questionsCorrect < 0) {
            throw new DomainValidationException(
                    "questionsCorrect",
                    "Quantidade de acertos deve ser maior ou igual a zero."
            );
        }
        if (questionsCorrect > questionsDone) {
            throw new DomainValidationException(
                    "questionsCorrect",
                    "Quantidade de acertos não pode exceder questões realizadas."
            );
        }
        if (resultingTopicStatus == null
                || (resultingTopicStatus != TopicStatus.EM_ANDAMENTO
                && resultingTopicStatus != TopicStatus.DOMINADO)) {
            throw new DomainValidationException(
                    "resultingTopicStatus",
                    "Status resultante do tópico no check-in concluído deve ser EM_ANDAMENTO ou DOMINADO."
            );
        }
    }
}

