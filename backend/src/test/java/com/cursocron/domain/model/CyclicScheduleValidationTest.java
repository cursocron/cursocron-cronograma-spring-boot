package com.cursocron.domain.model;

import com.cursocron.application.port.CyclicScheduleRepositoryPort;
import com.cursocron.application.port.ScheduledSessionRepositoryPort;
import com.cursocron.application.port.StudyExecutionLogRepositoryPort;
import com.cursocron.application.port.StudyPlanRepositoryPort;
import com.cursocron.application.port.StudyTopicRepositoryPort;
import com.cursocron.application.usecase.CyclicScheduleManagementService;
import com.cursocron.application.usecase.CyclicScheduleManagementService.CreateScheduleCommand;
import com.cursocron.application.usecase.CyclicScheduleManagementService.DaySlotInput;
import com.cursocron.application.usecase.CyclicScheduleManagementService.WeekDaySlotsInput;
import com.cursocron.application.usecase.PlanKpiQueryService;
import com.cursocron.domain.exception.DomainValidationException;
import com.cursocron.domain.kpi.DefaultParetoKpiCalculator;
import com.cursocron.domain.schedule.DefaultCyclicScheduleEngine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CyclicScheduleValidationTest {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 15, 12, 0, 0, 0, ZoneOffset.UTC);

    @Test
    @DisplayName("US1: Deve rejeitar endDate nula")
    void shouldRejectNullEndDate() {
        assertThatThrownBy(() -> buildSchedule(LocalDate.of(2026, 12, 15), null))
                .isInstanceOf(DomainValidationException.class)
                .satisfies(ex -> {
                    DomainValidationException dve = (DomainValidationException) ex;
                    assertThat(dve.getFieldErrors()).extracting(DomainValidationException.FieldErrorDetail::field)
                            .contains("endDate");
                });
    }

    @Test
    @DisplayName("US1: Deve rejeitar endDate anterior a startDate")
    void shouldRejectEndDateBeforeStartDate() {
        assertThatThrownBy(() -> buildSchedule(
                LocalDate.of(2026, 12, 15),
                LocalDate.of(2026, 12, 14)
        ))
                .isInstanceOf(DomainValidationException.class)
                .satisfies(ex -> {
                    DomainValidationException dve = (DomainValidationException) ex;
                    assertThat(dve.getFieldErrors()).extracting(DomainValidationException.FieldErrorDetail::field)
                            .contains("endDate");
                });
    }

    @Test
    @DisplayName("US1: Deve aceitar endDate igual a startDate (cronograma de um único dia)")
    void shouldAllowEndDateEqualToStartDate() {
        LocalDate singleDay = LocalDate.of(2026, 12, 14); // Monday
        CyclicSchedule schedule = buildSchedule(singleDay, singleDay);

        assertThat(schedule.startDate()).isEqualTo(singleDay);
        assertThat(schedule.endDate()).isEqualTo(singleDay);
        assertThat(schedule.isActiveOn(singleDay)).isTrue();
        assertThat(schedule.isActiveOn(singleDay.plusDays(1))).isFalse();
    }

    @Test
    @DisplayName("US1: Deve aceitar endDate exatamente 1 ano após startDate e rejeitar acima de 1 ano")
    void shouldEnforceOneYearMaximumSpanOnEndDate() {
        LocalDate start = LocalDate.of(2026, 12, 15);
        LocalDate maxAllowed = start.plusYears(1); // 2027-12-15

        CyclicSchedule valid = buildSchedule(start, maxAllowed);
        assertThat(valid.endDate()).isEqualTo(maxAllowed);

        assertThatThrownBy(() -> buildSchedule(start, maxAllowed.plusDays(1)))
                .isInstanceOf(DomainValidationException.class)
                .satisfies(ex -> {
                    DomainValidationException dve = (DomainValidationException) ex;
                    assertThat(dve.getFieldErrors()).extracting(DomainValidationException.FieldErrorDetail::field)
                            .contains("endDate");
                });
    }

    @Test
    @DisplayName("US2: Deve validar limites de horário de DaySlot (endTime > startTime salvo crossesMidnight, e endTime != startTime)")
    void shouldValidateDaySlotTimeBoundsAndCrossesMidnight() {
        UUID topicId = UUID.randomUUID();

        // endTime < startTime without crossesMidnight -> rejected
        assertThatThrownBy(() -> new DaySlot(
                UUID.randomUUID(), DayOfWeek.MONDAY, 0, LocalTime.of(20, 0), LocalTime.of(19, 0), false, topicId
        )).isInstanceOf(DomainValidationException.class);

        // endTime == startTime without crossesMidnight -> rejected
        assertThatThrownBy(() -> new DaySlot(
                UUID.randomUUID(), DayOfWeek.MONDAY, 0, LocalTime.of(19, 0), LocalTime.of(19, 0), false, topicId
        )).isInstanceOf(DomainValidationException.class);

        // endTime == startTime WITH crossesMidnight -> rejected
        assertThatThrownBy(() -> new DaySlot(
                UUID.randomUUID(), DayOfWeek.MONDAY, 0, LocalTime.of(23, 0), LocalTime.of(23, 0), true, topicId
        )).isInstanceOf(DomainValidationException.class);

        // endTime < startTime WITH crossesMidnight (23:00 -> 00:45) -> accepted
        DaySlot overnight = new DaySlot(
                UUID.randomUUID(), DayOfWeek.MONDAY, 0, LocalTime.of(23, 0), LocalTime.of(0, 45), true, topicId
        );
        assertThat(overnight.crossesMidnight()).isTrue();
    }

    @Test
    @DisplayName("US2: Deve impedir slots sobrepostos no mesmo dia (incluindo virada de meia-noite) e permitir horários adjacentes ou em dias distintos")
    void shouldDetectSameDayOverlapsIncludingAcrossMidnightAndAllowAdjacentOrDifferentDays() {
        UUID topicA = UUID.randomUUID();
        UUID topicB = UUID.randomUUID();

        // Overlapping on Monday (19:00-20:30 vs 20:00-21:00) -> rejected
        DaySlot mon1 = new DaySlot(UUID.randomUUID(), DayOfWeek.MONDAY, 0, LocalTime.of(19, 0), LocalTime.of(20, 30), false, topicA);
        DaySlot mon2Overlap = new DaySlot(UUID.randomUUID(), DayOfWeek.MONDAY, 1, LocalTime.of(20, 0), LocalTime.of(21, 0), false, topicB);
        assertThatThrownBy(() -> buildScheduleWithSlots(List.of(mon1, mon2Overlap), List.of()))
                .isInstanceOf(DomainValidationException.class);

        // Overlapping across midnight on Monday (22:00-23:30 vs 23:00-00:30+1d) -> rejected
        DaySlot monNight1 = new DaySlot(UUID.randomUUID(), DayOfWeek.MONDAY, 0, LocalTime.of(22, 0), LocalTime.of(23, 30), false, topicA);
        DaySlot monNight2 = new DaySlot(UUID.randomUUID(), DayOfWeek.MONDAY, 1, LocalTime.of(23, 0), LocalTime.of(0, 30), true, topicB);
        assertThatThrownBy(() -> buildScheduleWithSlots(List.of(monNight1, monNight2), List.of()))
                .isInstanceOf(DomainValidationException.class);

        // Adjacent touching boundary (19:00-20:00 and 20:00-21:00) + early morning vs late overnight + same time on Tuesday -> accepted
        DaySlot monEarly = new DaySlot(UUID.randomUUID(), DayOfWeek.MONDAY, 0, LocalTime.of(0, 30), LocalTime.of(1, 30), false, topicA);
        DaySlot monAdj1 = new DaySlot(UUID.randomUUID(), DayOfWeek.MONDAY, 1, LocalTime.of(19, 0), LocalTime.of(20, 0), false, topicA);
        DaySlot monAdj2 = new DaySlot(UUID.randomUUID(), DayOfWeek.MONDAY, 2, LocalTime.of(20, 0), LocalTime.of(21, 0), false, topicB);
        DaySlot monLateOvernight = new DaySlot(UUID.randomUUID(), DayOfWeek.MONDAY, 3, LocalTime.of(23, 0), LocalTime.of(1, 0), true, topicB);
        DaySlot tueSameWindow = new DaySlot(UUID.randomUUID(), DayOfWeek.TUESDAY, 0, LocalTime.of(19, 0), LocalTime.of(20, 0), false, topicA);

        CyclicSchedule valid = buildScheduleWithSlots(
                List.of(monEarly, monAdj1, monAdj2, monLateOvernight, tueSameWindow),
                List.of()
        );
        assertThat(valid.daySlots()).hasSize(5);
    }

    @Test
    @DisplayName("US2/US3: Deve validar limite de 12 slots/dia, sourceDayOfWeek obrigatório em exceções AVAILABLE e vínculo/elegibilidade do tópico no plano")
    void shouldValidatePerDayCapSourceDayOfWeekAndTopicPlanMembershipAndEligibility() {
        UUID planId = UUID.randomUUID();
        UUID otherPlanId = UUID.randomUUID();

        // 1. > 12 slots on Monday -> rejected
        List<DaySlot> thirteenSlots = new ArrayList<>();
        for (int i = 0; i < 13; i++) {
            thirteenSlots.add(new DaySlot(
                    UUID.randomUUID(),
                    DayOfWeek.MONDAY,
                    i,
                    LocalTime.of(i, 0),
                    LocalTime.of(i, 30),
                    false,
                    UUID.randomUUID()
            ));
        }
        assertThatThrownBy(() -> buildScheduleWithSlots(thirteenSlots, List.of()))
                .isInstanceOf(DomainValidationException.class);

        // 2. AVAILABLE exception on Sunday (empty day) without sourceDayOfWeek -> rejected; with empty Tuesday -> rejected; with Monday -> accepted
        DaySlot mondaySlot = new DaySlot(
                UUID.randomUUID(), DayOfWeek.MONDAY, 0, LocalTime.of(19, 0), LocalTime.of(20, 0), false, UUID.randomUUID()
        );
        assertThatThrownBy(() -> buildScheduleWithSlots(
                List.of(mondaySlot),
                List.of(new ScheduleCalendarException(UUID.randomUUID(), LocalDate.of(2026, 12, 20), CalendarExceptionType.AVAILABLE, "Extra", null))
        )).isInstanceOf(DomainValidationException.class);

        assertThatThrownBy(() -> buildScheduleWithSlots(
                List.of(mondaySlot),
                List.of(new ScheduleCalendarException(UUID.randomUUID(), LocalDate.of(2026, 12, 20), CalendarExceptionType.AVAILABLE, "Extra", DayOfWeek.TUESDAY))
        )).isInstanceOf(DomainValidationException.class);

        CyclicSchedule withValidSourceDay = buildScheduleWithSlots(
                List.of(mondaySlot),
                List.of(new ScheduleCalendarException(UUID.randomUUID(), LocalDate.of(2026, 12, 20), CalendarExceptionType.AVAILABLE, "Extra", DayOfWeek.MONDAY))
        );
        assertThat(withValidSourceDay.slotsFor(LocalDate.of(2026, 12, 20))).hasSize(1);

        // 3. Service validation: topic not belonging to plan & active schedule with only DOMINADO topics -> rejected
        StudyPlan plan = new StudyPlan(planId, UUID.randomUUID(), "Plano 80/20", "FCC", PlanStatus.ATIVO, PlanOrigin.MANUAL, NOW, NOW, List.of());
        StudyTopic dominatedTopic = new StudyTopic(
                UUID.randomUUID(), planId, ParetoBlock.PRINCIPAL, "Direito", "Dominado",
                TopicPriority.ALTA, 0, "Revisão", 50, TopicStatus.DOMINADO, false, NOW, NOW
        );
        StudyTopic foreignTopic = new StudyTopic(
                UUID.randomUUID(), otherPlanId, ParetoBlock.PRINCIPAL, "TI", "Externo",
                TopicPriority.ALTA, 0, "Questões", 50, TopicStatus.NAO_INICIADO, false, NOW, NOW
        );

        CyclicScheduleManagementService service = buildMinimalService(plan, List.of(dominatedTopic));

        // Foreign topic rejected
        assertThatThrownBy(() -> service.createSchedule(plan.ownerUserId(), new CreateScheduleCommand(
                planId,
                "Cronograma Inválido",
                LocalDate.of(2026, 12, 15),
                LocalDate.of(2026, 12, 31),
                "America/Sao_Paulo",
                List.of(new WeekDaySlotsInput(
                        DayOfWeek.MONDAY,
                        List.of(new DaySlotInput(LocalTime.of(19, 0), LocalTime.of(20, 0), false, foreignTopic.id()))
                )),
                List.of()
        ))).isInstanceOf(DomainValidationException.class);

        // Only DOMINADO topics on active schedule rejected
        assertThatThrownBy(() -> service.createSchedule(plan.ownerUserId(), new CreateScheduleCommand(
                planId,
                "Cronograma Só Dominados",
                LocalDate.of(2026, 12, 15),
                LocalDate.of(2026, 12, 31),
                "America/Sao_Paulo",
                List.of(new WeekDaySlotsInput(
                        DayOfWeek.MONDAY,
                        List.of(new DaySlotInput(LocalTime.of(19, 0), LocalTime.of(20, 0), false, dominatedTopic.id()))
                )),
                List.of()
        ))).isInstanceOf(DomainValidationException.class);
    }

    private CyclicSchedule buildSchedule(LocalDate startDate, LocalDate endDate) {
        DaySlot mondaySlot = new DaySlot(
                UUID.randomUUID(),
                DayOfWeek.MONDAY,
                0,
                LocalTime.of(19, 0),
                LocalTime.of(20, 30),
                false,
                UUID.randomUUID()
        );
        return new CyclicSchedule(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Cronograma Teste",
                ScheduleStatus.ATIVO,
                startDate,
                endDate,
                SAO_PAULO,
                List.of(mondaySlot),
                List.of(),
                NOW,
                NOW
        );
    }

    private CyclicSchedule buildScheduleWithSlots(
            List<DaySlot> slots,
            List<ScheduleCalendarException> exceptions
    ) {
        return new CyclicSchedule(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Cronograma Teste",
                ScheduleStatus.ATIVO,
                LocalDate.of(2026, 12, 14),
                LocalDate.of(2026, 12, 31),
                SAO_PAULO,
                slots,
                exceptions,
                NOW,
                NOW
        );
    }

    private CyclicScheduleManagementService buildMinimalService(StudyPlan plan, List<StudyTopic> planTopics) {
        StudyPlanRepositoryPort planRepo = new StudyPlanRepositoryPort() {
            @Override public StudyPlan save(StudyPlan p) { return p; }
            @Override public Optional<StudyPlan> findById(UUID id) { return id.equals(plan.id()) ? Optional.of(plan) : Optional.empty(); }
            @Override public Optional<StudyPlan> findByIdAndOwnerUserId(UUID id, UUID ownerId) { return id.equals(plan.id()) && ownerId.equals(plan.ownerUserId()) ? Optional.of(plan) : Optional.empty(); }
            @Override public List<StudyPlan> findAllOrderByCreatedAtDesc() { return List.of(plan); }
            @Override public List<StudyPlan> findByOwnerUserIdOrderByCreatedAtDesc(UUID ownerId) { return List.of(plan); }
            @Override public List<StudyPlan> findByStatusOrderByCreatedAtDesc(PlanStatus s) { return List.of(plan); }
            @Override public List<StudyPlan> findByOwnerUserIdAndStatusOrderByCreatedAtDesc(UUID ownerId, PlanStatus s) { return List.of(plan); }
            @Override public boolean existsById(UUID id) { return id.equals(plan.id()); }
            @Override public boolean existsByIdAndOwnerUserId(UUID id, UUID ownerId) { return id.equals(plan.id()) && ownerId.equals(plan.ownerUserId()); }
            @Override public boolean hasExecutionHistory(UUID id) { return false; }
            @Override public void deleteById(UUID id) {}
        };
        StudyTopicRepositoryPort topicRepo = new StudyTopicRepositoryPort() {
            @Override public StudyTopic save(StudyTopic t) { return t; }
            @Override public List<StudyTopic> saveAll(List<StudyTopic> t) { return t; }
            @Override public Optional<StudyTopic> findById(UUID id) { return planTopics.stream().filter(t -> t.id().equals(id)).findFirst(); }
            @Override public Optional<StudyTopic> findByIdAndOwnerUserId(UUID id, UUID ownerId) { return findById(id); }
            @Override public List<StudyTopic> findByPlanId(UUID id) { return id.equals(plan.id()) ? planTopics : List.of(); }
            @Override public List<StudyTopic> findByPlanIdAndOwnerUserId(UUID id, UUID ownerId) { return findByPlanId(id); }
            @Override public List<StudyTopic> findByPlanIdAndBlock(UUID id, ParetoBlock b) { return List.of(); }
            @Override public int findMaxDisplayOrder(UUID id, ParetoBlock b) { return 0; }
            @Override public boolean hasExecutionHistory(UUID id) { return false; }
            @Override public Map<UUID, TopicExecutionSummary> findExecutionSummariesByPlanId(UUID id) { return Map.of(); }
            @Override public TopicExecutionSummary findExecutionSummaryByTopicId(UUID id) { return TopicExecutionSummary.empty(id); }
            @Override public void deleteById(UUID id) {}
        };
        CyclicScheduleRepositoryPort scheduleRepo = new CyclicScheduleRepositoryPort() {
            @Override public CyclicSchedule save(CyclicSchedule s) { return s; }
            @Override public Optional<CyclicSchedule> findById(UUID id) { return Optional.empty(); }
            @Override public Optional<CyclicSchedule> findByIdAndOwnerUserId(UUID id, UUID ownerId) { return Optional.empty(); }
            @Override public List<CyclicSchedule> findAll(UUID p, ScheduleStatus st) { return List.of(); }
            @Override public List<CyclicSchedule> findAllByOwnerUserId(UUID o, UUID p, ScheduleStatus st) { return List.of(); }
            @Override public List<CyclicSchedule> findActiveByPlanId(UUID p) { return List.of(); }
            @Override public List<CyclicSchedule> findAllActive() { return List.of(); }
            @Override public List<CyclicSchedule> findAllActiveByOwnerUserId(UUID o) { return List.of(); }
            @Override public boolean hasExecutionHistory(UUID id) { return false; }
            @Override public void deleteById(UUID id) {}
        };
        ScheduledSessionRepositoryPort sessionRepo = new ScheduledSessionRepositoryPort() {
            @Override public ScheduledSession save(ScheduledSession s) { return s; }
            @Override public List<ScheduledSession> saveAll(List<ScheduledSession> s) { return s; }
            @Override public Optional<ScheduledSession> findById(UUID id) { return Optional.empty(); }
            @Override public Optional<ScheduledSession> findByIdAndOwnerUserId(UUID id, UUID o) { return Optional.empty(); }
            @Override public List<ScheduledSession> findByScheduleId(UUID id) { return List.of(); }
            @Override public List<ScheduledSession> findByDateRange(LocalDate f, LocalDate t, UUID p, UUID s) { return List.of(); }
            @Override public List<ScheduledSession> findByDateRangeAndOwnerUserId(UUID o, LocalDate f, LocalDate t, UUID p, UUID s) { return List.of(); }
            @Override public List<ScheduledSession> findOverlappingWindow(UUID ownerUserId, OffsetDateTime ws, OffsetDateTime we) { return List.of(); }
            @Override public List<ScheduledSession> findPendingBeforeDateByScheduleIds(Collection<UUID> ids, LocalDate r) { return List.of(); }
            @Override public Optional<ScheduledSession> findFirstPendingAfterDateByScheduleIds(Collection<UUID> ids, LocalDate r) { return Optional.empty(); }
            @Override public Optional<LocalDate> findMaxScheduledDateByScheduleId(UUID id) { return Optional.empty(); }
            @Override public void deletePendingByScheduleIdFromDate(UUID id, LocalDate f) {}
            @Override public void deletePendingByScheduleIdAfterDate(UUID id, LocalDate m) {}
            @Override public void deletePendingByScheduleIdAndIds(UUID id, Collection<UUID> ids) {}
            @Override public void deleteByScheduleId(UUID id) {}
            @Override public void deleteById(UUID id) {}
        };
        StudyExecutionLogRepositoryPort logRepo = new StudyExecutionLogRepositoryPort() {
            @Override public StudyExecutionLog append(StudyExecutionLog l) { return l; }
            @Override public Map<UUID, TopicQuestionAggregate> aggregateByPlanId(UUID id) { return Map.of(); }
            @Override public TopicQuestionAggregate aggregateByTopicId(UUID id) { return TopicQuestionAggregate.empty(id); }
            @Override public List<StudyExecutionLog> findRecentByTopicId(UUID id, int limit) { return List.of(); }
            @Override public List<StudyExecutionLog> findRecentByTopicIdAndOwnerUserId(UUID id, UUID o, int limit) { return List.of(); }
            @Override public Map<UUID, List<StudyExecutionLog>> findRecentByTopicIds(Set<UUID> ids, int limit) { return Map.of(); }
            @Override public boolean existsByPlanId(UUID id) { return false; }
            @Override public boolean existsByTopicId(UUID id) { return false; }
            @Override public boolean existsByScheduleId(UUID id) { return false; }
            @Override public boolean existsByScheduledSessionId(UUID id) { return false; }
            @Override public Optional<StudyExecutionLog> findByScheduledSessionId(UUID id) { return Optional.empty(); }
            @Override public void deleteByScheduledSessionId(UUID id) {}
            @Override public ExecutionLogPage findByPlanIdFiltered(UUID p, UUID t, UUID s, ExecutionOutcome o, int pg, int sz) {
                return new ExecutionLogPage(List.of(), 0, sz, 0, 0);
            }
        };
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC);
        PlanKpiQueryService kpiService = new PlanKpiQueryService(planRepo, topicRepo, logRepo, new DefaultParetoKpiCalculator());
        return new CyclicScheduleManagementService(
                planRepo, topicRepo, scheduleRepo, sessionRepo, logRepo, kpiService,
                new DefaultCyclicScheduleEngine(fixedClock), fixedClock
        );
    }
}
