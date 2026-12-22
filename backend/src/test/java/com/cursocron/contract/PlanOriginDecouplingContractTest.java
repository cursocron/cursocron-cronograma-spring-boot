package com.cursocron.contract;

import com.cursocron.application.port.CyclicScheduleRepositoryPort;
import com.cursocron.application.port.ScheduledSessionRepositoryPort;
import com.cursocron.application.port.StudyExecutionLogRepositoryPort;
import com.cursocron.application.port.StudyPlanRepositoryPort;
import com.cursocron.application.port.StudyTopicRepositoryPort;
import com.cursocron.application.usecase.CyclicScheduleManagementService;
import com.cursocron.application.usecase.CyclicScheduleManagementService.CreateScheduleCommand;
import com.cursocron.application.usecase.CyclicScheduleManagementService.DaySlotInput;
import com.cursocron.application.usecase.CyclicScheduleManagementService.ScheduleDetailView;
import com.cursocron.application.usecase.CyclicScheduleManagementService.ScheduledSessionView;
import com.cursocron.application.usecase.CyclicScheduleManagementService.WeekDaySlotsInput;
import com.cursocron.application.usecase.DefaultPlanIngestionService;
import com.cursocron.application.usecase.PlanKpiQueryService;
import com.cursocron.application.usecase.SessionExecutionService;
import com.cursocron.application.usecase.SessionExecutionService.CheckInResultView;
import com.cursocron.application.usecase.SessionExecutionService.CompleteSessionCommand;
import com.cursocron.application.usecase.SessionExecutionService.MissSessionCommand;
import com.cursocron.application.usecase.SessionExecutionService.MissSessionResultView;
import com.cursocron.application.usecase.SessionExecutionService.ReopenSessionResultView;
import com.cursocron.application.usecase.StudyPlanManagementService;
import com.cursocron.application.usecase.TodayDashboardService;
import com.cursocron.application.usecase.TodayDashboardService.TodayDashboardView;
import com.cursocron.domain.exception.DomainValidationException;
import com.cursocron.domain.ingestion.PlanIngestionService;
import com.cursocron.domain.ingestion.StudyPlanDraft;
import com.cursocron.domain.ingestion.StudyTopicDraft;
import com.cursocron.domain.kpi.DefaultParetoKpiCalculator;
import com.cursocron.domain.kpi.ParetoKpiCalculator;
import com.cursocron.domain.kpi.ParetoKpiSnapshot;
import com.cursocron.domain.model.CyclicSchedule;
import com.cursocron.domain.model.ExecutionOutcome;
import com.cursocron.domain.model.ExecutionSource;
import com.cursocron.domain.model.KpiScope;
import com.cursocron.domain.model.ParetoBlock;
import com.cursocron.domain.model.PlanOrigin;
import com.cursocron.domain.model.PlanStatus;
import com.cursocron.domain.model.RescheduleStrategy;
import com.cursocron.domain.model.ScheduleStatus;
import com.cursocron.domain.model.ScheduledSession;
import com.cursocron.domain.model.SessionStatus;
import com.cursocron.domain.model.StudyExecutionLog;
import com.cursocron.domain.model.StudyPlan;
import com.cursocron.domain.model.StudyTopic;
import com.cursocron.domain.model.TopicPriority;
import com.cursocron.domain.model.TopicStatus;
import com.cursocron.domain.schedule.CyclicScheduleEngine;
import com.cursocron.domain.schedule.DefaultCyclicScheduleEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlanOriginDecouplingContractTest {

    private InMemoryPlanRepository planRepository;
    private InMemoryTopicRepository topicRepository;
    private InMemoryScheduleRepository scheduleRepository;
    private InMemorySessionRepository sessionRepository;
    private InMemoryExecutionLogRepository executionLogRepository;
    private PlanIngestionService ingestionService;
    private CyclicScheduleManagementService scheduleManagementService;
    private TodayDashboardService todayDashboardService;
    private SessionExecutionService sessionExecutionService;

    @BeforeEach
    void setUp() {
        planRepository = new InMemoryPlanRepository();
        topicRepository = new InMemoryTopicRepository();
        scheduleRepository = new InMemoryScheduleRepository();
        sessionRepository = new InMemorySessionRepository(planRepository);
        executionLogRepository = new InMemoryExecutionLogRepository();

        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC);
        CyclicScheduleEngine scheduleEngine = new DefaultCyclicScheduleEngine(fixedClock);
        ParetoKpiCalculator kpiCalculator = new DefaultParetoKpiCalculator();

        ingestionService = new DefaultPlanIngestionService(
                planRepository,
                topicRepository,
                () -> UUID.fromString("00000000-0000-0000-0000-000000000001"),
                fixedClock
        );
        PlanKpiQueryService planKpiQueryService = new PlanKpiQueryService(
                planRepository,
                topicRepository,
                executionLogRepository,
                kpiCalculator
        );
        StudyPlanManagementService planManagementService = new StudyPlanManagementService(
                planRepository,
                topicRepository,
                executionLogRepository,
                planKpiQueryService,
                fixedClock
        );
        scheduleManagementService = new CyclicScheduleManagementService(
                planRepository,
                topicRepository,
                scheduleRepository,
                sessionRepository,
                executionLogRepository,
                planKpiQueryService,
                scheduleEngine,
                fixedClock
        );
        todayDashboardService = new TodayDashboardService(
                planRepository,
                scheduleRepository,
                sessionRepository,
                scheduleEngine,
                planKpiQueryService,
                planManagementService,
                scheduleManagementService,
                fixedClock
        );
        sessionExecutionService = new SessionExecutionService(
                sessionRepository,
                scheduleRepository,
                topicRepository,
                executionLogRepository,
                planKpiQueryService,
                scheduleManagementService,
                scheduleEngine,
                fixedClock
        );
    }

    @Test
    void shouldIngestManualAndAiGeneratedPlansIdenticallyThroughCanonicalContract() {
        List<StudyTopicDraft> canonicalTopics = List.of(
                new StudyTopicDraft(
                        ParetoBlock.PRINCIPAL,
                        "Direito Administrativo",
                        "Atos Administrativos",
                        TopicPriority.ALTA,
                        0,
                        "Resolver 30 questões da banca e revisar súmulas",
                        150
                ),
                new StudyTopicDraft(
                        ParetoBlock.BAIXO_RISCO,
                        "Atualidades",
                        "Tópicos Recentes de Economia",
                        TopicPriority.BAIXA,
                        0,
                        "Consulta pontual de resumos mensais",
                        20
                )
        );

        StudyPlan manualPlan = ingestionService.ingest(new StudyPlanDraft(
                "Concurso Banco do Brasil",
                "Cesgranrio",
                PlanOrigin.MANUAL,
                canonicalTopics
        ));

        StudyPlan aiPlan = ingestionService.ingest(new StudyPlanDraft(
                "Concurso Banco do Brasil",
                "Cesgranrio",
                PlanOrigin.AI_GENERATED,
                canonicalTopics
        ));

        assertThat(manualPlan.origin()).isEqualTo(PlanOrigin.MANUAL);
        assertThat(aiPlan.origin()).isEqualTo(PlanOrigin.AI_GENERATED);

        for (StudyPlan ingested : List.of(manualPlan, aiPlan)) {
            assertThat(ingested.id()).isNotNull();
            assertThat(ingested.status()).isEqualTo(PlanStatus.ATIVO);
            assertThat(ingested.title()).isEqualTo("Concurso Banco do Brasil");
            assertThat(ingested.targetExam()).isEqualTo("Cesgranrio");
            assertThat(ingested.topics()).hasSize(2);

            assertThat(ingested.topics())
                    .allSatisfy(topic -> {
                        assertThat(topic.id()).isNotNull();
                        assertThat(topic.planId()).isEqualTo(ingested.id());
                        assertThat(topic.status()).isEqualTo(TopicStatus.NAO_INICIADO);
                        assertThat(topic.archived()).isFalse();
                    });

            assertThat(ingested.topics())
                    .extracting(StudyTopic::block)
                    .containsExactly(ParetoBlock.PRINCIPAL, ParetoBlock.BAIXO_RISCO);

            assertThat(planRepository.findById(ingested.id())).isPresent();
            assertThat(topicRepository.findByPlanId(ingested.id())).hasSize(2);
        }
    }

    @Test
    void shouldExecuteFullDailyWorkflowFromAiGeneratedPlanWithoutManualUiOrApi() {
        // SC-006: Ingest AI_GENERATED plan strictly through PlanIngestionService (bypassing manual REST/UI)
        StudyPlan aiPlan = ingestionService.ingest(new StudyPlanDraft(
                "Plano Gerado por IA — Auditor TCU",
                "Cebraspe",
                PlanOrigin.AI_GENERATED,
                List.of(
                        new StudyTopicDraft(
                                ParetoBlock.PRINCIPAL,
                                "Auditoria Governamental",
                                "Planejamento e Riscos de Auditoria",
                                TopicPriority.ALTA,
                                0,
                                "Resolver 40 itens Cebraspe + caderno de erros",
                                100
                        ),
                        new StudyTopicDraft(
                                ParetoBlock.PRINCIPAL,
                                "Controle Externo",
                                "Tomada de Contas Especial",
                                TopicPriority.ALTA,
                                1,
                                "Revisar regimento + 30 itens",
                                100
                        ),
                        new StudyTopicDraft(
                                ParetoBlock.BAIXO_RISCO,
                                "Economia Brasileira",
                                "Política Cambial Histórica",
                                TopicPriority.BAIXA,
                                0,
                                "Consulta pontual se sobrar tempo",
                                50
                        )
                )
        ));

        assertThat(aiPlan.origin()).isEqualTo(PlanOrigin.AI_GENERATED);

        List<StudyTopic> principalTopics = aiPlan.topics().stream()
                .filter(t -> t.block() == ParetoBlock.PRINCIPAL)
                .toList();
        UUID topic1Id = principalTopics.get(0).id();
        UUID topic2Id = principalTopics.get(1).id();

        // 2. Project cyclic schedule starting Monday 2026-12-14 .. 2026-12-28 (clock fixed on Tuesday 2026-12-15)
        DaySlotInput slotTopic1 = new DaySlotInput(LocalTime.of(19, 0), LocalTime.of(20, 30), false, topic1Id);
        DaySlotInput slotTopic2 = new DaySlotInput(LocalTime.of(19, 0), LocalTime.of(20, 30), false, topic2Id);
        ScheduleDetailView createdSchedule = scheduleManagementService.createSchedule(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                new CreateScheduleCommand(
                aiPlan.id(),
                "Turno Noturno — Núcleo 80/20",
                LocalDate.of(2026, 12, 14),
                LocalDate.of(2026, 12, 28),
                "America/Sao_Paulo",
                List.of(
                        new WeekDaySlotsInput(DayOfWeek.MONDAY, List.of(slotTopic1)),
                        new WeekDaySlotsInput(DayOfWeek.TUESDAY, List.of(slotTopic2)),
                        new WeekDaySlotsInput(DayOfWeek.WEDNESDAY, List.of(slotTopic1)),
                        new WeekDaySlotsInput(DayOfWeek.THURSDAY, List.of(slotTopic2)),
                        new WeekDaySlotsInput(DayOfWeek.FRIDAY, List.of(slotTopic2))
                ),
                List.of()
        ));
        UUID scheduleId = createdSchedule.schedule().id();

        // 3. Query TodayDashboardService on Tuesday 2026-12-15
        LocalDate referenceDate = LocalDate.of(2026, 12, 15);
        TodayDashboardView initialDashboard = todayDashboardService.getTodayDashboard(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                aiPlan.id(),
                scheduleId,
                KpiScope.PRINCIPAL,
                referenceDate,
                "America/Sao_Paulo"
        );

        assertThat(initialDashboard.activePlan()).isNotNull();
        assertThat(initialDashboard.activePlan().plan().origin()).isEqualTo(PlanOrigin.AI_GENERATED);
        assertThat(initialDashboard.kpis().scope()).isEqualTo(KpiScope.PRINCIPAL);
        assertThat(initialDashboard.kpis().metaTotalQuestoes()).isEqualTo(200);
        assertThat(initialDashboard.kpis().questoesRealizadas()).isZero();
        assertThat(initialDashboard.kpis().progressoGeralPercent()).isEqualByComparingTo("0.0");
        assertThat(initialDashboard.kpis().hasAnsweredQuestions()).isFalse();
        assertThat(initialDashboard.overdueSessions()).hasSize(1);
        assertThat(initialDashboard.todaySessions()).hasSize(1);

        ScheduledSessionView todaySession = initialDashboard.todaySessions().getFirst();
        assertThat(todaySession.session().topicId()).isEqualTo(topic2Id);
        assertThat(todaySession.session().status()).isEqualTo(SessionStatus.PENDENTE);

        // 4. Execute daily check-in (CONCLUIDO) via SessionExecutionService
        CheckInResultView checkInResult = sessionExecutionService.completeSession(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                todaySession.session().id(),
                new CompleteSessionCommand(
                        todaySession.session().plannedStartAt(),
                        todaySession.session().plannedEndAt(),
                        40,
                        34,
                        TopicStatus.EM_ANDAMENTO
                )
        );

        // 5. Validate immutable execution log, topic transition, and deterministic ParetoKpiSnapshots
        StudyExecutionLog log = checkInResult.executionLog();
        assertThat(log.executionSource()).isEqualTo(ExecutionSource.SCHEDULED_SESSION);
        assertThat(log.outcome()).isEqualTo(ExecutionOutcome.CONCLUIDO);
        assertThat(log.scheduleNameSnapshot()).isEqualTo("Turno Noturno — Núcleo 80/20");
        assertThat(log.topicSubjectSnapshot()).isEqualTo("Controle Externo");
        assertThat(log.topicTitleSnapshot()).isEqualTo("Tomada de Contas Especial");
        assertThat(log.topicBlockSnapshot()).isEqualTo(ParetoBlock.PRINCIPAL);
        assertThat(log.questionsDone()).isEqualTo(40);
        assertThat(log.questionsCorrect()).isEqualTo(34);

        assertThat(checkInResult.updatedTopic().topic().status()).isEqualTo(TopicStatus.EM_ANDAMENTO);
        assertThat(checkInResult.updatedTopic().questionsDone()).isEqualTo(40);
        assertThat(checkInResult.updatedTopic().questionsCorrect()).isEqualTo(34);
        assertThat(checkInResult.updatedTopic().accuracyPercent()).isEqualByComparingTo("85.0");

        ParetoKpiSnapshot principalKpis = checkInResult.principalKpis();
        assertThat(principalKpis.planId()).isEqualTo(aiPlan.id());
        assertThat(principalKpis.scope()).isEqualTo(KpiScope.PRINCIPAL);
        assertThat(principalKpis.metaTotalQuestoes()).isEqualTo(200);
        assertThat(principalKpis.questoesRealizadas()).isEqualTo(40);
        assertThat(principalKpis.progressoGeralPercent()).isEqualByComparingTo(new BigDecimal("20.0"));
        assertThat(principalKpis.mediaAcertosPercent()).isEqualByComparingTo(new BigDecimal("85.0"));
        assertThat(principalKpis.hasAnsweredQuestions()).isTrue();

        ParetoKpiSnapshot consolidatedKpis = checkInResult.consolidatedKpis();
        assertThat(consolidatedKpis.scope()).isEqualTo(KpiScope.CONSOLIDADO);
        assertThat(consolidatedKpis.metaTotalQuestoes()).isEqualTo(250);
        assertThat(consolidatedKpis.questoesRealizadas()).isEqualTo(40);
        assertThat(consolidatedKpis.progressoGeralPercent()).isEqualByComparingTo(new BigDecimal("16.0"));
        assertThat(consolidatedKpis.mediaAcertosPercent()).isEqualByComparingTo(new BigDecimal("85.0"));

        // 6. Query TodayDashboardService again and verify updated KPIs and session state
        TodayDashboardView updatedDashboard = todayDashboardService.getTodayDashboard(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                aiPlan.id(),
                scheduleId,
                KpiScope.PRINCIPAL,
                referenceDate,
                "America/Sao_Paulo"
        );
        assertThat(updatedDashboard.kpis()).isEqualTo(principalKpis);
        assertThat(updatedDashboard.todaySessions()).hasSize(1);
        assertThat(updatedDashboard.todaySessions().getFirst().session().status()).isEqualTo(SessionStatus.CONCLUIDO);
        assertThat(updatedDashboard.todaySessions().getFirst().recentExecutions()).hasSize(1);

        // 7. Complete overdue session marking topic1 as DOMINADO -> future PENDENTE sessions drop topic1
        ScheduledSessionView overdueSession = updatedDashboard.overdueSessions().getFirst();
        CheckInResultView dominatedCheckIn = sessionExecutionService.completeSession(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                overdueSession.session().id(),
                new CompleteSessionCommand(
                        overdueSession.session().plannedStartAt(),
                        overdueSession.session().plannedEndAt(),
                        10,
                        9,
                        TopicStatus.DOMINADO
                )
        );
        assertThat(dominatedCheckIn.updatedTopic().topic().status()).isEqualTo(TopicStatus.DOMINADO);
        assertThat(dominatedCheckIn.principalKpis().questoesRealizadas()).isEqualTo(50);
        assertThat(dominatedCheckIn.principalKpis().progressoGeralPercent()).isEqualByComparingTo("25.0");
        assertThat(dominatedCheckIn.principalKpis().mediaAcertosPercent()).isEqualByComparingTo("86.0");

        List<ScheduledSession> remainingPending = sessionRepository.findByScheduleId(scheduleId).stream()
                .filter(s -> s.status() == SessionStatus.PENDENTE)
                .toList();
        assertThat(remainingPending).isNotEmpty();
        assertThat(remainingPending)
                .extracting(ScheduledSession::topicId)
                .containsOnly(topic2Id);
    }

    @Test
    void shouldRemoveOnlyTheCustomRescheduledCopyWhenReopeningMissedSession() {
        UUID ownerUserId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        LocalDate today = LocalDate.of(2026, 12, 15);
        LocalDate tomorrow = today.plusDays(1);
        StudyPlan plan = ingestionService.ingest(new StudyPlanDraft(
                "Plano de teste",
                "FCC",
                PlanOrigin.MANUAL,
                List.of(new StudyTopicDraft(
                        ParetoBlock.PRINCIPAL,
                        "Português",
                        "Crase",
                        TopicPriority.ALTA,
                        0,
                        "Revisar crase",
                        60
                ))
        ));
        UUID topicId = plan.topics().getFirst().id();
        DaySlotInput slot = new DaySlotInput(LocalTime.of(9, 0), LocalTime.of(10, 0), false, topicId);
        ScheduleDetailView schedule = scheduleManagementService.createSchedule(
                ownerUserId,
                new CreateScheduleCommand(
                        plan.id(),
                        "Cronograma de teste",
                        today,
                        tomorrow,
                        "America/Sao_Paulo",
                        List.of(
                                new WeekDaySlotsInput(DayOfWeek.TUESDAY, List.of(slot)),
                                new WeekDaySlotsInput(DayOfWeek.WEDNESDAY, List.of(slot))
                        ),
                        List.of()
                )
        );
        UUID scheduleId = schedule.schedule().id();
        List<ScheduledSession> projectedSessions = sessionRepository.findByScheduleId(scheduleId);
        ScheduledSession original = projectedSessions.stream()
                .filter(session -> session.scheduledDate().equals(today))
                .findFirst()
                .orElseThrow();
        ScheduledSession regularTomorrowSession = projectedSessions.stream()
                .filter(session -> session.scheduledDate().equals(tomorrow))
                .findFirst()
                .orElseThrow();
        OffsetDateTime customStart = OffsetDateTime.of(tomorrow, LocalTime.of(19, 0), ZoneOffset.ofHours(-3));
        OffsetDateTime customEnd = OffsetDateTime.of(tomorrow, LocalTime.of(20, 0), ZoneOffset.ofHours(-3));

        MissSessionResultView missed = sessionExecutionService.missSession(
                ownerUserId,
                original.id(),
                new MissSessionCommand(
                        RescheduleStrategy.MOVE_NEXT_DAY_CUSTOM_TIME,
                        today,
                        customStart,
                        customEnd
                )
        );
        UUID movedCopyId = missed.executionLog().id();
        assertThat(sessionRepository.findById(movedCopyId)).isPresent();

        ReopenSessionResultView reopened = sessionExecutionService.reopenSession(ownerUserId, original.id(), today);

        assertThat(reopened.session().session().status()).isEqualTo(SessionStatus.PENDENTE);
        assertThat(sessionRepository.findById(movedCopyId)).isEmpty();
        assertThat(sessionRepository.findById(regularTomorrowSession.id())).isPresent();
        assertThat(executionLogRepository.existsByScheduledSessionId(original.id())).isFalse();
    }

    @Test
    void shouldAllowEmptyTopicsListWhenCreatingManualPlan() {
        StudyPlan plan = ingestionService.ingest(new StudyPlanDraft(
                "Plano Inicial Vazio",
                "FCC",
                PlanOrigin.MANUAL,
                List.of()
        ));

        assertThat(plan.id()).isNotNull();
        assertThat(plan.status()).isEqualTo(PlanStatus.ATIVO);
        assertThat(plan.topics()).isEmpty();
    }

    @Test
    void shouldEnforceCanonicalDraftInvariants() {
        assertThatThrownBy(() -> new StudyPlanDraft(" ", "Cesgranrio", PlanOrigin.MANUAL, List.of()))
                .isInstanceOf(DomainValidationException.class);

        assertThatThrownBy(() -> new StudyPlanDraft("Plano", "", PlanOrigin.AI_GENERATED, List.of()))
                .isInstanceOf(DomainValidationException.class);

        assertThatThrownBy(() -> new StudyPlanDraft("Plano", "Cesgranrio", null, List.of()))
                .isInstanceOf(DomainValidationException.class);

        assertThatThrownBy(() -> new StudyTopicDraft(
                null, "Português", "Crase", TopicPriority.ALTA, 0, "Fazer questões", 50
        )).isInstanceOf(DomainValidationException.class);

        assertThatThrownBy(() -> new StudyTopicDraft(
                ParetoBlock.PRINCIPAL, "Português", "Crase", TopicPriority.ALTA, -1, "Fazer questões", 50
        )).isInstanceOf(DomainValidationException.class);

        assertThatThrownBy(() -> new StudyTopicDraft(
                ParetoBlock.PRINCIPAL, "Português", "Crase", TopicPriority.ALTA, 0, "Fazer questões", -5
        )).isInstanceOf(DomainValidationException.class);

        assertThatThrownBy(() -> new StudyTopicDraft(
                ParetoBlock.PRINCIPAL, "Português", "Crase", TopicPriority.ALTA, 0, "   ", 50
        )).isInstanceOf(DomainValidationException.class);
    }

    private static final class InMemoryPlanRepository implements StudyPlanRepositoryPort {
        private final Map<UUID, StudyPlan> store = new HashMap<>();

        @Override
        public StudyPlan save(StudyPlan plan) {
            store.put(plan.id(), plan);
            return plan;
        }

        @Override
        public Optional<StudyPlan> findById(UUID planId) {
            return Optional.ofNullable(store.get(planId));
        }

        @Override
        public Optional<StudyPlan> findByIdAndOwnerUserId(UUID planId, UUID ownerUserId) {
            return Optional.ofNullable(store.get(planId))
                    .filter(p -> p.ownerUserId().equals(ownerUserId));
        }

        @Override
        public List<StudyPlan> findByOwnerUserIdOrderByCreatedAtDesc(UUID ownerUserId) {
            return store.values().stream().filter(p -> p.ownerUserId().equals(ownerUserId)).toList();
        }

        @Override
        public List<StudyPlan> findByOwnerUserIdAndStatusOrderByCreatedAtDesc(UUID ownerUserId, PlanStatus status) {
            return store.values().stream()
                    .filter(p -> p.ownerUserId().equals(ownerUserId) && p.status() == status)
                    .toList();
        }

        @Override
        public boolean existsByIdAndOwnerUserId(UUID planId, UUID ownerUserId) {
            return findByIdAndOwnerUserId(planId, ownerUserId).isPresent();
        }

        @Override
        public List<StudyPlan> findAllOrderByCreatedAtDesc() {
            return store.values().stream()
                    .sorted(Comparator.comparing(StudyPlan::createdAt).reversed())
                    .toList();
        }

        @Override
        public List<StudyPlan> findByStatusOrderByCreatedAtDesc(PlanStatus status) {
            return store.values().stream()
                    .filter(p -> p.status() == status)
                    .sorted(Comparator.comparing(StudyPlan::createdAt).reversed())
                    .toList();
        }

        @Override
        public boolean existsById(UUID planId) {
            return store.containsKey(planId);
        }

        @Override
        public boolean hasExecutionHistory(UUID planId) {
            return false;
        }

        @Override
        public void deleteById(UUID planId) {
            store.remove(planId);
        }
    }

    private static final class InMemoryTopicRepository implements StudyTopicRepositoryPort {
        private final Map<UUID, StudyTopic> store = new HashMap<>();

        @Override
        public StudyTopic save(StudyTopic topic) {
            store.put(topic.id(), topic);
            return topic;
        }

        @Override
        public List<StudyTopic> saveAll(List<StudyTopic> topics) {
            List<StudyTopic> saved = new ArrayList<>();
            for (StudyTopic topic : topics) {
                store.put(topic.id(), topic);
                saved.add(topic);
            }
            return saved;
        }

        @Override
        public Optional<StudyTopic> findById(UUID topicId) {
            return Optional.ofNullable(store.get(topicId));
        }

        @Override
        public Optional<StudyTopic> findByIdAndOwnerUserId(UUID topicId, UUID ownerUserId) {
            return findById(topicId);
        }

        @Override
        public List<StudyTopic> findByPlanIdAndOwnerUserId(UUID planId, UUID ownerUserId) {
            return findByPlanId(planId);
        }

        @Override
        public List<StudyTopic> findByPlanId(UUID planId) {
            return store.values().stream()
                    .filter(t -> t.planId().equals(planId))
                    .sorted(Comparator.comparingInt(StudyTopic::displayOrder).thenComparing(StudyTopic::createdAt))
                    .toList();
        }

        @Override
        public List<StudyTopic> findByPlanIdAndBlock(UUID planId, ParetoBlock block) {
            return store.values().stream()
                    .filter(t -> t.planId().equals(planId) && t.block() == block)
                    .sorted(Comparator.comparingInt(StudyTopic::displayOrder).thenComparing(StudyTopic::createdAt))
                    .toList();
        }

        @Override
        public int findMaxDisplayOrder(UUID planId, ParetoBlock block) {
            return findByPlanIdAndBlock(planId, block).stream()
                    .mapToInt(StudyTopic::displayOrder)
                    .max()
                    .orElse(-1);
        }

        @Override
        public boolean hasExecutionHistory(UUID topicId) {
            return false;
        }

        @Override
        public Map<UUID, TopicExecutionSummary> findExecutionSummariesByPlanId(UUID planId) {
            return Map.of();
        }

        @Override
        public TopicExecutionSummary findExecutionSummaryByTopicId(UUID topicId) {
            return TopicExecutionSummary.empty(topicId);
        }

        @Override
        public void deleteById(UUID topicId) {
            store.remove(topicId);
        }
    }

    private static final class InMemoryScheduleRepository implements CyclicScheduleRepositoryPort {
        private final Map<UUID, CyclicSchedule> store = new HashMap<>();

        @Override
        public CyclicSchedule save(CyclicSchedule schedule) {
            store.put(schedule.id(), schedule);
            return schedule;
        }

        @Override
        public Optional<CyclicSchedule> findById(UUID scheduleId) {
            return Optional.ofNullable(store.get(scheduleId));
        }

        @Override
        public Optional<CyclicSchedule> findByIdAndOwnerUserId(UUID scheduleId, UUID ownerUserId) {
            return findById(scheduleId);
        }

        @Override
        public List<CyclicSchedule> findAllByOwnerUserId(UUID ownerUserId, UUID planId, ScheduleStatus status) {
            return findAll(planId, status);
        }

        @Override
        public List<CyclicSchedule> findAllActiveByOwnerUserId(UUID ownerUserId) {
            return findAllActive();
        }

        @Override
        public List<CyclicSchedule> findAll(UUID planId, ScheduleStatus status) {
            return store.values().stream()
                    .filter(s -> planId == null || s.planId().equals(planId))
                    .filter(s -> status == null || s.status() == status)
                    .sorted(Comparator.comparing(CyclicSchedule::createdAt))
                    .toList();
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
            return false;
        }

        @Override
        public void deleteById(UUID scheduleId) {
            store.remove(scheduleId);
        }
    }

    private static final class InMemorySessionRepository implements ScheduledSessionRepositoryPort {
        private final Map<UUID, ScheduledSession> store = new HashMap<>();
        private final InMemoryPlanRepository planRepository;

        private InMemorySessionRepository(InMemoryPlanRepository planRepository) {
            this.planRepository = planRepository;
        }

        @Override
        public ScheduledSession save(ScheduledSession session) {
            store.put(session.id(), session);
            return session;
        }

        @Override
        public List<ScheduledSession> saveAll(List<ScheduledSession> sessions) {
            List<ScheduledSession> saved = new ArrayList<>();
            for (ScheduledSession s : sessions) {
                store.put(s.id(), s);
                saved.add(s);
            }
            return saved;
        }

        @Override
        public Optional<ScheduledSession> findById(UUID sessionId) {
            return Optional.ofNullable(store.get(sessionId));
        }

        @Override
        public Optional<ScheduledSession> findByIdAndOwnerUserId(UUID sessionId, UUID ownerUserId) {
            return findById(sessionId)
                    .filter(session -> planRepository.findByIdAndOwnerUserId(session.planId(), ownerUserId).isPresent());
        }

        @Override
        public List<ScheduledSession> findByDateRangeAndOwnerUserId(
                UUID ownerUserId, LocalDate from, LocalDate to, UUID planId, UUID scheduleId
        ) {
            return findByDateRange(from, to, planId, scheduleId).stream()
                    .filter(session -> planRepository.findByIdAndOwnerUserId(session.planId(), ownerUserId).isPresent())
                    .toList();
        }

        @Override
        public List<ScheduledSession> findByScheduleId(UUID scheduleId) {
            return store.values().stream()
                    .filter(s -> s.scheduleId().equals(scheduleId))
                    .sorted(Comparator.comparing(ScheduledSession::scheduledDate)
                            .thenComparingInt(ScheduledSession::slotIndex)
                            .thenComparing(ScheduledSession::plannedStartAt))
                    .toList();
        }

        @Override
        public List<ScheduledSession> findByDateRange(LocalDate from, LocalDate to, UUID planId, UUID scheduleId) {
            return store.values().stream()
                    .filter(s -> !s.scheduledDate().isBefore(from) && !s.scheduledDate().isAfter(to))
                    .filter(s -> planId == null || s.planId().equals(planId))
                    .filter(s -> scheduleId == null || s.scheduleId().equals(scheduleId))
                    .sorted(Comparator.comparing(ScheduledSession::plannedStartAt)
                            .thenComparingInt(ScheduledSession::slotIndex)
                            .thenComparing(ScheduledSession::id))
                    .toList();
        }

        @Override
        public List<ScheduledSession> findOverlappingWindow(
                UUID ownerUserId,
                OffsetDateTime windowStart,
                OffsetDateTime windowEnd
        ) {
            return store.values().stream()
                    .filter(s -> s.plannedStartAt().isBefore(windowEnd) && s.plannedEndAt().isAfter(windowStart))
                    .filter(s -> planRepository.findByIdAndOwnerUserId(s.planId(), ownerUserId).isPresent())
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
            return store.values().stream()
                    .filter(s -> scheduleIds.contains(s.scheduleId()))
                    .filter(s -> s.status() == SessionStatus.PENDENTE)
                    .filter(s -> s.scheduledDate().isBefore(referenceDate))
                    .sorted(Comparator.comparing(ScheduledSession::scheduledDate)
                            .thenComparing(ScheduledSession::plannedStartAt)
                            .thenComparingInt(ScheduledSession::slotIndex))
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
            return store.values().stream()
                    .filter(s -> scheduleIds.contains(s.scheduleId()))
                    .filter(s -> s.status() == SessionStatus.PENDENTE)
                    .filter(s -> s.scheduledDate().isAfter(referenceDate))
                    .min(Comparator.comparing(ScheduledSession::plannedStartAt)
                            .thenComparingInt(ScheduledSession::slotIndex));
        }

        @Override
        public Optional<LocalDate> findMaxScheduledDateByScheduleId(UUID scheduleId) {
            return store.values().stream()
                    .filter(s -> s.scheduleId().equals(scheduleId))
                    .map(ScheduledSession::scheduledDate)
                    .max(Comparator.naturalOrder());
        }

        @Override
        public void deletePendingByScheduleIdFromDate(UUID scheduleId, LocalDate fromDate) {
            store.values().removeIf(s -> s.scheduleId().equals(scheduleId)
                    && s.status() == SessionStatus.PENDENTE
                    && !s.scheduledDate().isBefore(fromDate));
        }

        @Override
        public void deletePendingByScheduleIdAfterDate(UUID scheduleId, LocalDate maxDateInclusive) {
            store.values().removeIf(s -> s.scheduleId().equals(scheduleId)
                    && s.status() == SessionStatus.PENDENTE
                    && s.scheduledDate().isAfter(maxDateInclusive));
        }

        @Override
        public void deletePendingByScheduleIdAndIds(UUID scheduleId, Collection<UUID> sessionIds) {
            if (sessionIds == null || sessionIds.isEmpty()) {
                return;
            }
            store.values().removeIf(s -> s.scheduleId().equals(scheduleId)
                    && s.status() == SessionStatus.PENDENTE
                    && sessionIds.contains(s.id()));
        }

        @Override
        public void deleteByScheduleId(UUID scheduleId) {
            store.values().removeIf(s -> s.scheduleId().equals(scheduleId));
        }

        @Override
        public void deleteById(UUID sessionId) {
            store.remove(sessionId);
        }
    }

    private static final class InMemoryExecutionLogRepository implements StudyExecutionLogRepositoryPort {
        @Override
        public List<StudyExecutionLog> findRecentByTopicIdAndOwnerUserId(UUID topicId, UUID ownerUserId, int limit) {
            return findRecentByTopicId(topicId, limit);
        }
        private final List<StudyExecutionLog> logs = new ArrayList<>();

        @Override
        public StudyExecutionLog append(StudyExecutionLog log) {
            logs.add(log);
            return log;
        }

        @Override
        public Map<UUID, TopicQuestionAggregate> aggregateByPlanId(UUID planId) {
            Map<UUID, List<StudyExecutionLog>> byTopic = new HashMap<>();
            for (StudyExecutionLog log : logs) {
                if (log.planId().equals(planId)) {
                    byTopic.computeIfAbsent(log.topicId(), ignored -> new ArrayList<>()).add(log);
                }
            }
            Map<UUID, TopicQuestionAggregate> result = new HashMap<>();
            for (Map.Entry<UUID, List<StudyExecutionLog>> entry : byTopic.entrySet()) {
                result.put(entry.getKey(), aggregateList(entry.getKey(), entry.getValue()));
            }
            return result;
        }

        @Override
        public TopicQuestionAggregate aggregateByTopicId(UUID topicId) {
            List<StudyExecutionLog> matching = logs.stream()
                    .filter(l -> l.topicId().equals(topicId))
                    .toList();
            return aggregateList(topicId, matching);
        }

        private TopicQuestionAggregate aggregateList(UUID topicId, List<StudyExecutionLog> list) {
            if (list.isEmpty()) {
                return TopicQuestionAggregate.empty(topicId);
            }
            int done = 0;
            int correct = 0;
            for (StudyExecutionLog log : list) {
                if (log.outcome() == ExecutionOutcome.CONCLUIDO) {
                    done += log.questionsDone();
                    correct += log.questionsCorrect();
                }
            }
            return new TopicQuestionAggregate(topicId, done, correct, list.size());
        }

        @Override
        public List<StudyExecutionLog> findRecentByTopicId(UUID topicId, int limit) {
            return logs.stream()
                    .filter(l -> l.topicId().equals(topicId))
                    .sorted(Comparator.comparing(StudyExecutionLog::recordedAt).reversed()
                            .thenComparing(StudyExecutionLog::id, Comparator.reverseOrder()))
                    .limit(limit)
                    .toList();
        }

        @Override
        public Map<UUID, List<StudyExecutionLog>> findRecentByTopicIds(Set<UUID> topicIds, int limitPerTopic) {
            Map<UUID, List<StudyExecutionLog>> grouped = new LinkedHashMap<>();
            for (UUID topicId : topicIds) {
                List<StudyExecutionLog> recent = findRecentByTopicId(topicId, limitPerTopic);
                if (!recent.isEmpty()) {
                    grouped.put(topicId, recent);
                }
            }
            return grouped;
        }

        @Override
        public boolean existsByPlanId(UUID planId) {
            return logs.stream().anyMatch(l -> l.planId().equals(planId));
        }

        @Override
        public boolean existsByTopicId(UUID topicId) {
            return logs.stream().anyMatch(l -> l.topicId().equals(topicId));
        }

        @Override
        public boolean existsByScheduleId(UUID scheduleId) {
            return logs.stream().anyMatch(l -> scheduleId.equals(l.scheduleId()));
        }

        @Override
        public boolean existsByScheduledSessionId(UUID scheduledSessionId) {
            return logs.stream().anyMatch(l -> scheduledSessionId.equals(l.scheduledSessionId()));
        }

        @Override
        public Optional<StudyExecutionLog> findByScheduledSessionId(UUID scheduledSessionId) {
            return logs.stream()
                    .filter(log -> scheduledSessionId.equals(log.scheduledSessionId()))
                    .findFirst();
        }

        @Override
        public void deleteByScheduledSessionId(UUID scheduledSessionId) {
            logs.removeIf(l -> scheduledSessionId.equals(l.scheduledSessionId()));
        }

        @Override
        public ExecutionLogPage findByPlanIdFiltered(
                UUID planId,
                UUID topicId,
                UUID scheduleId,
                ExecutionOutcome outcome,
                int page,
                int size
        ) {
            List<StudyExecutionLog> filtered = logs.stream()
                    .filter(l -> l.planId().equals(planId))
                    .filter(l -> topicId == null || l.topicId().equals(topicId))
                    .filter(l -> scheduleId == null || scheduleId.equals(l.scheduleId()))
                    .filter(l -> outcome == null || l.outcome() == outcome)
                    .sorted(Comparator.comparing(StudyExecutionLog::recordedAt).reversed())
                    .toList();
            int safePage = Math.max(0, page);
            int safeSize = Math.max(1, size);
            int from = Math.min(safePage * safeSize, filtered.size());
            int to = Math.min(from + safeSize, filtered.size());
            int totalPages = filtered.isEmpty() ? 0 : (int) Math.ceil((double) filtered.size() / safeSize);
            return new ExecutionLogPage(filtered.subList(from, to), safePage, safeSize, filtered.size(), totalPages);
        }
    }
}
