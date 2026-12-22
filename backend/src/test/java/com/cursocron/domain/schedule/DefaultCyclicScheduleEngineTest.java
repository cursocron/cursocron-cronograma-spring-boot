package com.cursocron.domain.schedule;

import com.cursocron.domain.model.*;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DefaultCyclicScheduleEngineTest {

    private final DefaultCyclicScheduleEngine engine = new DefaultCyclicScheduleEngine();

    @Test
    void moveNextDayCustomTime_preservesCustomTimeAndIncrementsSlotIndex() {
        UUID planId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        UUID topicId = UUID.randomUUID();
        LocalDate today = LocalDate.of(2026, 12, 16);
        LocalDate tomorrow = today.plusDays(1);
        OffsetDateTime now = OffsetDateTime.of(today, LocalTime.of(10, 0), ZoneOffset.ofHours(-3));

        StudyTopic topic = new StudyTopic(
                topicId,
                planId,
                ParetoBlock.PRINCIPAL,
                "Direito Constitucional",
                "Controle de Constitucionalidade",
                TopicPriority.ALTA,
                1,
                "Resolver questões",
                20,
                TopicStatus.EM_ANDAMENTO,
                false,
                now,
                now
        );

        CyclicSchedule schedule = new CyclicSchedule(
                scheduleId,
                planId,
                "Cronograma Teste",
                ScheduleStatus.ATIVO,
                today,
                today.plusDays(7),
                ZoneId.of("America/Sao_Paulo"),
                List.of(
                        new DaySlot(UUID.randomUUID(), DayOfWeek.WEDNESDAY, 0, LocalTime.of(8, 0), LocalTime.of(9, 0), false, topicId)
                ),
                List.of(),
                now,
                now
        );

        ScheduledSession targetSession = new ScheduledSession(
                UUID.randomUUID(),
                planId,
                scheduleId,
                topicId,
                today,
                0,
                OffsetDateTime.of(today, LocalTime.of(8, 0), ZoneOffset.ofHours(-3)),
                OffsetDateTime.of(today, LocalTime.of(9, 0), ZoneOffset.ofHours(-3)),
                1,
                0,
                false,
                null,
                SessionStatus.PENDENTE,
                now,
                now
        );

        ScheduledSession existingTomorrowSession = new ScheduledSession(
                UUID.randomUUID(),
                planId,
                scheduleId,
                topicId,
                tomorrow,
                2,
                OffsetDateTime.of(tomorrow, LocalTime.of(14, 0), ZoneOffset.ofHours(-3)),
                OffsetDateTime.of(tomorrow, LocalTime.of(15, 0), ZoneOffset.ofHours(-3)),
                1,
                1,
                false,
                null,
                SessionStatus.PENDENTE,
                now,
                now
        );

        OffsetDateTime customStart = OffsetDateTime.of(tomorrow, LocalTime.of(19, 0), ZoneOffset.ofHours(-3));
        OffsetDateTime customEnd = OffsetDateTime.of(tomorrow, LocalTime.of(20, 30), ZoneOffset.ofHours(-3));

        RescheduleOutcome outcome = engine.applyMissedSessionStrategy(
                schedule,
                List.of(topic),
                List.of(targetSession, existingTomorrowSession),
                targetSession.id(),
                RescheduleStrategy.MOVE_NEXT_DAY_CUSTOM_TIME,
                today,
                now,
                customStart,
                customEnd
        );

        assertEquals(SessionStatus.NAO_CONCLUIDO, outcome.closedSession().status());
        assertTrue(outcome.sessionsToRemove().isEmpty());
        assertEquals(1, outcome.sessionsToCreateOrUpdate().size());

        ScheduledSession created = outcome.sessionsToCreateOrUpdate().get(0);
        assertEquals(tomorrow, created.scheduledDate());
        assertEquals(3, created.slotIndex());
        assertEquals(customStart, created.plannedStartAt());
        assertEquals(customEnd, created.plannedEndAt());
        assertEquals(SessionStatus.PENDENTE, created.status());
        assertEquals(outcome.immutableLogEntry().id(), created.id());
    }

    @Test
    void pushQueue_extendsEndDateWhenScheduleIsFull() {
        UUID planId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        UUID topicId = UUID.randomUUID();
        LocalDate start = LocalDate.of(2026, 12, 16); // Wednesday
        LocalDate end = LocalDate.of(2026, 12, 17);   // Thursday
        OffsetDateTime now = OffsetDateTime.of(start, LocalTime.of(10, 0), ZoneOffset.ofHours(-3));

        StudyTopic topic = new StudyTopic(
                topicId,
                planId,
                ParetoBlock.PRINCIPAL,
                "Português",
                "Crase",
                TopicPriority.MEDIA,
                1,
                "Leitura + questões",
                15,
                TopicStatus.EM_ANDAMENTO,
                false,
                now,
                now
        );

        CyclicSchedule schedule = new CyclicSchedule(
                scheduleId,
                planId,
                "Cronograma Cheio",
                ScheduleStatus.ATIVO,
                start,
                end,
                ZoneId.of("America/Sao_Paulo"),
                List.of(
                        new DaySlot(UUID.randomUUID(), DayOfWeek.WEDNESDAY, 0, LocalTime.of(8, 0), LocalTime.of(9, 0), false, topicId),
                        new DaySlot(UUID.randomUUID(), DayOfWeek.THURSDAY, 0, LocalTime.of(8, 0), LocalTime.of(9, 0), false, topicId),
                        new DaySlot(UUID.randomUUID(), DayOfWeek.FRIDAY, 0, LocalTime.of(8, 0), LocalTime.of(9, 0), false, topicId)
                ),
                List.of(),
                now,
                now
        );

        ScheduledSession wedSession = new ScheduledSession(
                UUID.randomUUID(),
                planId,
                scheduleId,
                topicId,
                start,
                0,
                OffsetDateTime.of(start, LocalTime.of(8, 0), ZoneOffset.ofHours(-3)),
                OffsetDateTime.of(start, LocalTime.of(9, 0), ZoneOffset.ofHours(-3)),
                1,
                0,
                false,
                null,
                SessionStatus.PENDENTE,
                now,
                now
        );

        ScheduledSession thuSession = new ScheduledSession(
                UUID.randomUUID(),
                planId,
                scheduleId,
                topicId,
                end,
                0,
                OffsetDateTime.of(end, LocalTime.of(8, 0), ZoneOffset.ofHours(-3)),
                OffsetDateTime.of(end, LocalTime.of(9, 0), ZoneOffset.ofHours(-3)),
                1,
                1,
                false,
                null,
                SessionStatus.PENDENTE,
                now,
                now
        );

        RescheduleOutcome outcome = engine.applyMissedSessionStrategy(
                schedule,
                List.of(topic),
                List.of(wedSession, thuSession),
                wedSession.id(),
                RescheduleStrategy.PUSH_QUEUE,
                start,
                now
        );

        assertEquals(0, outcome.unplacedCount());
        assertFalse(outcome.noSlotAvailable());
        assertEquals(LocalDate.of(2026, 12, 18), outcome.updatedScheduleEndDate());
        assertEquals(2, outcome.sessionsToCreateOrUpdate().size());
        assertEquals(LocalDate.of(2026, 12, 17), outcome.sessionsToCreateOrUpdate().get(0).scheduledDate());
        assertEquals(LocalDate.of(2026, 12, 18), outcome.sessionsToCreateOrUpdate().get(1).scheduledDate());
    }
}
