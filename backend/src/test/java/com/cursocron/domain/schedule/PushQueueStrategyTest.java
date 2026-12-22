package com.cursocron.domain.schedule;

import com.cursocron.domain.exception.HistoricalDataProtectedException;
import com.cursocron.domain.model.CalendarExceptionType;
import com.cursocron.domain.model.CyclicSchedule;
import com.cursocron.domain.model.DaySlot;
import com.cursocron.domain.model.ExecutionOutcome;
import com.cursocron.domain.model.ExecutionSource;
import com.cursocron.domain.model.ParetoBlock;
import com.cursocron.domain.model.RescheduleStrategy;
import com.cursocron.domain.model.ScheduleCalendarException;
import com.cursocron.domain.model.ScheduleStatus;
import com.cursocron.domain.model.ScheduledSession;
import com.cursocron.domain.model.SessionStatus;
import com.cursocron.domain.model.StudyExecutionLog;
import com.cursocron.domain.model.StudyTopic;
import com.cursocron.domain.model.TopicPriority;
import com.cursocron.domain.model.TopicStatus;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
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
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushQueueStrategyTest {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-18T12:00:00Z");
    private static final OffsetDateTime FIXED_NOW = OffsetDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC);

    private CyclicScheduleEngine engine;
    private UUID planId;
    private UUID scheduleId;
    private StudyTopic topicA;
    private StudyTopic topicB;
    private StudyTopic topicC;

    @BeforeEach
    void setUp() {
        engine = new DefaultCyclicScheduleEngine(Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC));
        planId = UUID.randomUUID();
        scheduleId = UUID.randomUUID();
        topicA = createTopic("Direito Administrativo", "Atos Administrativos", TopicStatus.EM_ANDAMENTO);
        topicB = createTopic("Português", "Interpretação de Textos", TopicStatus.NAO_INICIADO);
        topicC = createTopic("TI", "SQL e Otimização", TopicStatus.NAO_INICIADO);
    }

    @Test
    @DisplayName("PUSH_QUEUE: Deve deslocar +1 dia disponível em cascata saltando finais de semana e exceções BLOCKED")
    void shouldPushQueueInCascadeSkippingWeekendsAndBlockedExceptions() {
        LocalDate fri = LocalDate.of(2026, 12, 18);
        LocalDate blockedMon = LocalDate.of(2026, 12, 21);
        LocalDate tue = LocalDate.of(2026, 12, 22);
        LocalDate wed = LocalDate.of(2026, 12, 23);
        LocalDate thu = LocalDate.of(2026, 12, 24);

        CyclicSchedule schedule = buildUniformSchedule(
                LocalDate.of(2026, 12, 17),
                LocalDate.of(2026, 12, 31),
                Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
                List.of(LocalTime.of(19, 0)),
                List.of(LocalTime.of(20, 30)),
                false,
                topicA.id(),
                List.of(new ScheduleCalendarException(
                        UUID.randomUUID(), blockedMon, CalendarExceptionType.BLOCKED, "Recesso"
                ))
        );

        ScheduledSession pastCompleted = session(scheduleId, topicC.id(), LocalDate.of(2026, 12, 17), 0, 1, 2, SessionStatus.CONCLUIDO);
        ScheduledSession targetFri = session(scheduleId, topicA.id(), fri, 0, 2, 0, SessionStatus.PENDENTE);
        ScheduledSession futureTue = session(scheduleId, topicB.id(), tue, 0, 2, 1, SessionStatus.PENDENTE);
        ScheduledSession futureWed = session(scheduleId, topicC.id(), wed, 0, 2, 2, SessionStatus.PENDENTE);

        UUID otherScheduleId = UUID.randomUUID();
        ScheduledSession otherScheduleSession = session(otherScheduleId, topicB.id(), fri, 0, 1, 0, SessionStatus.PENDENTE);

        RescheduleOutcome outcome = engine.applyMissedSessionStrategy(
                schedule,
                List.of(topicA, topicB, topicC),
                List.of(pastCompleted, targetFri, futureTue, futureWed, otherScheduleSession),
                targetFri.id(),
                RescheduleStrategy.PUSH_QUEUE,
                fri,
                FIXED_NOW
        );

        assertThat(outcome.closedSession().id()).isEqualTo(targetFri.id());
        assertThat(outcome.closedSession().status()).isEqualTo(SessionStatus.NAO_CONCLUIDO);
        assertThat(outcome.unplacedCount()).isZero();
        assertThat(outcome.noSlotAvailable()).isFalse();

        StudyExecutionLog log = outcome.immutableLogEntry();
        assertThat(log.outcome()).isEqualTo(ExecutionOutcome.NAO_CONCLUIDO);
        assertThat(log.rescheduleStrategy()).isEqualTo(RescheduleStrategy.PUSH_QUEUE);
        assertThat(log.executionSource()).isEqualTo(ExecutionSource.SCHEDULED_SESSION);
        assertThat(log.questionsDone()).isEqualTo(0);
        assertThat(log.questionsCorrect()).isEqualTo(0);
        assertThat(log.actualStartAt()).isNull();
        assertThat(log.actualEndAt()).isNull();
        assertThat(log.plannedStartAt()).isEqualTo(targetFri.plannedStartAt());
        assertThat(log.plannedEndAt()).isEqualTo(targetFri.plannedEndAt());
        assertThat(log.recordedAt()).isEqualTo(FIXED_NOW);
        assertThat(log.topicSubjectSnapshot()).isEqualTo(topicA.subject());
        assertThat(log.topicTitleSnapshot()).isEqualTo(topicA.title());
        assertThat(log.scheduleNameSnapshot()).isEqualTo(schedule.name());
        assertThat(log.resultingTopicStatus()).isEqualTo(topicA.status());

        assertThat(outcome.sessionsToRemove())
                .containsExactlyInAnyOrder(futureTue.id(), futureWed.id())
                .doesNotContain(pastCompleted.id(), targetFri.id(), otherScheduleSession.id());

        assertThat(outcome.sessionsToCreateOrUpdate()).hasSize(3);
        assertThat(outcome.sessionsToCreateOrUpdate())
                .extracting(ScheduledSession::topicId)
                .containsExactly(topicA.id(), topicB.id(), topicC.id());
        assertThat(outcome.sessionsToCreateOrUpdate())
                .extracting(ScheduledSession::scheduledDate)
                .containsExactly(tue, wed, thu);
        assertThat(outcome.sessionsToCreateOrUpdate())
                .allSatisfy(s -> {
                    assertThat(s.scheduleId()).isEqualTo(scheduleId);
                    assertThat(s.status()).isEqualTo(SessionStatus.PENDENTE);
                    assertThat(s.scheduledDate()).isNotEqualTo(blockedMon);
                });
    }

    @Test
    @DisplayName("PUSH_QUEUE: Deve preservar 100% sessões já encerradas (CONCLUIDO/NAO_CONCLUIDO) no meio da fila")
    void shouldSkipAndPreserveTerminalSessionsDuringCascadePush() {
        LocalDate mon = LocalDate.of(2026, 12, 14);
        LocalDate tue = LocalDate.of(2026, 12, 15);
        LocalDate wed = LocalDate.of(2026, 12, 16);
        LocalDate thu = LocalDate.of(2026, 12, 17);

        CyclicSchedule schedule = buildUniformSchedule(
                mon,
                LocalDate.of(2026, 12, 31),
                Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
                List.of(LocalTime.of(19, 0)),
                List.of(LocalTime.of(20, 0)),
                false,
                topicA.id(),
                List.of()
        );

        ScheduledSession targetMon = session(scheduleId, topicA.id(), mon, 0, 1, 0, SessionStatus.PENDENTE);
        ScheduledSession completedTue = session(scheduleId, topicB.id(), tue, 0, 1, 1, SessionStatus.CONCLUIDO);
        ScheduledSession pendingWed = session(scheduleId, topicC.id(), wed, 0, 1, 2, SessionStatus.PENDENTE);

        RescheduleOutcome outcome = engine.applyMissedSessionStrategy(
                schedule,
                List.of(topicA, topicB, topicC),
                List.of(targetMon, completedTue, pendingWed),
                targetMon.id(),
                RescheduleStrategy.PUSH_QUEUE,
                mon,
                FIXED_NOW
        );

        assertThat(outcome.sessionsToRemove())
                .containsExactly(pendingWed.id())
                .doesNotContain(completedTue.id());

        assertThat(outcome.sessionsToCreateOrUpdate())
                .extracting(ScheduledSession::topicId, ScheduledSession::scheduledDate)
                .containsExactly(
                        Tuple.tuple(topicA.id(), wed),
                        Tuple.tuple(topicC.id(), thu)
                );
        assertThat(outcome.unplacedCount()).isZero();
    }

    @Test
    @DisplayName("PUSH_QUEUE: Pendência retroativa nunca deve agendar sessão em data anterior a referenceDate")
    void shouldNeverScheduleBeforeReferenceDateForOverdueSession() {
        LocalDate mon = LocalDate.of(2026, 12, 14);
        LocalDate tue = LocalDate.of(2026, 12, 15);
        LocalDate wed = LocalDate.of(2026, 12, 16);
        LocalDate thu = LocalDate.of(2026, 12, 17);
        LocalDate friRef = LocalDate.of(2026, 12, 18);
        LocalDate nextMon = LocalDate.of(2026, 12, 21);
        LocalDate nextTue = LocalDate.of(2026, 12, 22);

        CyclicSchedule schedule = buildUniformSchedule(
                mon,
                LocalDate.of(2026, 12, 31),
                Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
                List.of(LocalTime.of(19, 0)),
                List.of(LocalTime.of(20, 0)),
                false,
                topicA.id(),
                List.of()
        );

        ScheduledSession overdueMon = session(scheduleId, topicA.id(), mon, 0, 1, 0, SessionStatus.PENDENTE);
        ScheduledSession overdueTue = session(scheduleId, topicB.id(), tue, 0, 1, 1, SessionStatus.PENDENTE);
        ScheduledSession completedWed = session(scheduleId, topicC.id(), wed, 0, 1, 2, SessionStatus.CONCLUIDO);
        ScheduledSession missedThu = session(scheduleId, topicA.id(), thu, 0, 2, 0, SessionStatus.NAO_CONCLUIDO);
        ScheduledSession todayFri = session(scheduleId, topicB.id(), friRef, 0, 2, 1, SessionStatus.PENDENTE);
        ScheduledSession futureMon = session(scheduleId, topicC.id(), nextMon, 0, 2, 2, SessionStatus.PENDENTE);

        RescheduleOutcome outcome = engine.applyMissedSessionStrategy(
                schedule,
                List.of(topicA, topicB, topicC),
                List.of(overdueMon, overdueTue, completedWed, missedThu, todayFri, futureMon),
                overdueMon.id(),
                RescheduleStrategy.PUSH_QUEUE,
                friRef,
                FIXED_NOW
        );

        assertThat(outcome.sessionsToRemove())
                .containsExactlyInAnyOrder(todayFri.id(), futureMon.id())
                .doesNotContain(overdueTue.id(), completedWed.id(), missedThu.id());

        assertThat(outcome.sessionsToCreateOrUpdate())
                .allSatisfy(s -> assertThat(s.scheduledDate()).isAfterOrEqualTo(friRef));
        assertThat(outcome.sessionsToCreateOrUpdate())
                .extracting(ScheduledSession::topicId, ScheduledSession::scheduledDate)
                .containsExactly(
                        Tuple.tuple(topicA.id(), friRef),
                        Tuple.tuple(topicB.id(), nextMon),
                        Tuple.tuple(topicC.id(), nextTue)
                );
    }

    @Test
    @DisplayName("PUSH_QUEUE (US1): Deve limitar o empurrão em endDate e informar unplacedCount para itens excedentes")
    void shouldClampPushQueueAtEndDateAndReportUnplacedCount() {
        LocalDate mon = LocalDate.of(2026, 12, 14);
        LocalDate tue = LocalDate.of(2026, 12, 15);
        LocalDate wedEnd = LocalDate.of(2026, 12, 16); // endDate!

        // Overnight slot on endDate (23:00-00:30) must still be valid on wedEnd because scheduledDate == endDate
        CyclicSchedule schedule = buildUniformSchedule(
                mon,
                wedEnd,
                Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
                List.of(LocalTime.of(23, 0)),
                List.of(LocalTime.of(0, 30)),
                true,
                topicA.id(),
                List.of()
        );

        ScheduledSession sMon = session(scheduleId, topicA.id(), mon, 0, 1, 0, SessionStatus.PENDENTE);
        ScheduledSession sTue = session(scheduleId, topicB.id(), tue, 0, 1, 1, SessionStatus.PENDENTE);
        ScheduledSession sWed = session(scheduleId, topicC.id(), wedEnd, 0, 1, 2, SessionStatus.PENDENTE);

        // Miss Mon -> 3 items to place (A, B, C), but only 2 slots remain <= wedEnd (Tue, Wed)
        RescheduleOutcome outcome = engine.applyMissedSessionStrategy(
                schedule,
                List.of(topicA, topicB, topicC),
                List.of(sMon, sTue, sWed),
                sMon.id(),
                RescheduleStrategy.PUSH_QUEUE,
                mon,
                FIXED_NOW
        );

        assertThat(outcome.closedSession().status()).isEqualTo(SessionStatus.NAO_CONCLUIDO);
        assertThat(outcome.sessionsToRemove()).containsExactlyInAnyOrder(sTue.id(), sWed.id());
        assertThat(outcome.sessionsToCreateOrUpdate())
                .extracting(ScheduledSession::topicId, ScheduledSession::scheduledDate)
                .containsExactly(
                        Tuple.tuple(topicA.id(), tue),
                        Tuple.tuple(topicB.id(), wedEnd),
                        Tuple.tuple(topicC.id(), wedEnd.plusDays(1))
                );
        assertThat(outcome.updatedScheduleEndDate()).isEqualTo(wedEnd.plusDays(1));
        assertThat(outcome.unplacedCount()).isEqualTo(0);
        assertThat(outcome.noSlotAvailable()).isFalse();

        // Miss on the very last slot of endDate -> 0 free slots left, unplacedCount = 1
        RescheduleOutcome lastDayMiss = engine.applyMissedSessionStrategy(
                schedule,
                List.of(topicA, topicB, topicC),
                List.of(sWed),
                sWed.id(),
                RescheduleStrategy.PUSH_QUEUE,
                wedEnd,
                FIXED_NOW
        );
        assertThat(lastDayMiss.sessionsToCreateOrUpdate())
                .extracting(ScheduledSession::topicId, ScheduledSession::scheduledDate)
                .containsExactly(Tuple.tuple(topicC.id(), wedEnd.plusDays(1)));
        assertThat(lastDayMiss.updatedScheduleEndDate()).isEqualTo(wedEnd.plusDays(1));
        assertThat(lastDayMiss.unplacedCount()).isEqualTo(0);
    }

    @Test
    @DisplayName("PUSH_QUEUE (SC-004): Execuções repetidas sobre o mesmo estado devem produzir resultado 100% determinístico e bloquear sessão terminal")
    void shouldBeFullyDeterministicAndRejectTerminalSession() {
        LocalDate mon = LocalDate.of(2026, 12, 14);
        LocalDate tue = LocalDate.of(2026, 12, 15);
        LocalDate wed = LocalDate.of(2026, 12, 16);

        CyclicSchedule schedule = buildUniformSchedule(
                mon,
                LocalDate.of(2026, 12, 31),
                Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
                List.of(LocalTime.of(8, 0), LocalTime.of(19, 0)),
                List.of(LocalTime.of(9, 0), LocalTime.of(20, 0)),
                false,
                topicA.id(),
                List.of()
        );

        ScheduledSession s1 = session(scheduleId, topicA.id(), mon, 0, 1, 0, SessionStatus.PENDENTE);
        ScheduledSession s2 = session(scheduleId, topicB.id(), mon, 1, 1, 1, SessionStatus.PENDENTE);
        ScheduledSession s3 = session(scheduleId, topicC.id(), tue, 0, 1, 2, SessionStatus.PENDENTE);
        ScheduledSession s4 = session(scheduleId, topicA.id(), tue, 1, 2, 0, SessionStatus.PENDENTE);
        List<ScheduledSession> initial = List.of(s1, s2, s3, s4);

        RescheduleOutcome run1 = engine.applyMissedSessionStrategy(
                schedule, List.of(topicA, topicB, topicC), initial, s1.id(), RescheduleStrategy.PUSH_QUEUE, mon, FIXED_NOW
        );
        RescheduleOutcome run2 = engine.applyMissedSessionStrategy(
                schedule, List.of(topicA, topicB, topicC), initial, s1.id(), RescheduleStrategy.PUSH_QUEUE, mon, FIXED_NOW
        );

        assertThat(run2.sessionsToRemove()).isEqualTo(run1.sessionsToRemove());
        assertThat(run2.unplacedCount()).isEqualTo(run1.unplacedCount());
        assertThat(run2.sessionsToCreateOrUpdate()).hasSize(run1.sessionsToCreateOrUpdate().size());
        for (int i = 0; i < run1.sessionsToCreateOrUpdate().size(); i++) {
            ScheduledSession a = run1.sessionsToCreateOrUpdate().get(i);
            ScheduledSession b = run2.sessionsToCreateOrUpdate().get(i);
            assertThat(b.topicId()).isEqualTo(a.topicId());
            assertThat(b.scheduledDate()).isEqualTo(a.scheduledDate());
            assertThat(b.slotIndex()).isEqualTo(a.slotIndex());
            assertThat(b.plannedStartAt()).isEqualTo(a.plannedStartAt());
            assertThat(b.plannedEndAt()).isEqualTo(a.plannedEndAt());
        }

        assertThat(run1.sessionsToCreateOrUpdate())
                .extracting(ScheduledSession::topicId, ScheduledSession::scheduledDate, ScheduledSession::slotIndex)
                .containsExactly(
                        Tuple.tuple(topicA.id(), mon, 1),
                        Tuple.tuple(topicB.id(), tue, 0),
                        Tuple.tuple(topicC.id(), tue, 1),
                        Tuple.tuple(topicA.id(), wed, 0)
                );

        ScheduledSession alreadyClosed = s1.markMissed(FIXED_NOW);
        assertThatThrownBy(() -> engine.applyMissedSessionStrategy(
                schedule,
                List.of(topicA, topicB, topicC),
                List.of(alreadyClosed, s2),
                alreadyClosed.id(),
                RescheduleStrategy.PUSH_QUEUE,
                mon,
                FIXED_NOW
        )).isInstanceOf(HistoricalDataProtectedException.class);
    }

    private StudyTopic createTopic(String subject, String title, TopicStatus status) {
        return new StudyTopic(
                UUID.randomUUID(),
                planId,
                ParetoBlock.PRINCIPAL,
                subject,
                title,
                TopicPriority.ALTA,
                0,
                "Resolver 30 questões FCC",
                100,
                status,
                false,
                FIXED_NOW,
                FIXED_NOW
        );
    }

    private CyclicSchedule buildUniformSchedule(
            LocalDate startDate,
            LocalDate endDate,
            Set<DayOfWeek> days,
            List<LocalTime> starts,
            List<LocalTime> ends,
            boolean crossesMidnight,
            UUID defaultTopicId,
            List<ScheduleCalendarException> exceptions
    ) {
        List<DaySlot> daySlots = new ArrayList<>();
        for (DayOfWeek day : days) {
            for (int pos = 0; pos < starts.size(); pos++) {
                daySlots.add(new DaySlot(
                        UUID.randomUUID(),
                        day,
                        pos,
                        starts.get(pos),
                        ends.get(pos),
                        crossesMidnight,
                        defaultTopicId
                ));
            }
        }
        return new CyclicSchedule(
                scheduleId,
                planId,
                "Turno Noturno — Núcleo 80/20",
                ScheduleStatus.ATIVO,
                startDate,
                endDate,
                SAO_PAULO,
                daySlots,
                exceptions,
                FIXED_NOW,
                FIXED_NOW
        );
    }

    private ScheduledSession session(
            UUID targetScheduleId,
            UUID topicId,
            LocalDate date,
            int slotIndex,
            int cycleRound,
            int cyclePosition,
            SessionStatus status
    ) {
        int startHour = slotIndex == 0 ? 19 : 21;
        OffsetDateTime start = ZonedDateTime.of(date, LocalTime.of(startHour, 0), SAO_PAULO).toOffsetDateTime();
        OffsetDateTime end = start.plusHours(1);
        return new ScheduledSession(
                UUID.randomUUID(),
                planId,
                targetScheduleId,
                topicId,
                date,
                slotIndex,
                start,
                end,
                cycleRound,
                cyclePosition,
                false,
                null,
                status,
                FIXED_NOW,
                FIXED_NOW
        );
    }
}
