package com.cursocron.integration;

import com.cursocron.application.port.ScheduledSessionRepositoryPort;
import com.cursocron.application.usecase.CyclicScheduleManagementService;
import com.cursocron.domain.model.ScheduledSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ScheduledSessionOwnershipIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private ScheduledSessionRepositoryPort sessionRepository;

    @Autowired
    private CyclicScheduleManagementService scheduleManagementService;

    @Test
    void overlappingWindowIncludesOnlySessionsOwnedByRequestedUser() {
        UUID ownerA = UUID.randomUUID();
        UUID ownerB = UUID.randomUUID();
        UUID planA = createPlan(ownerA);
        UUID planB = createPlan(ownerB);
        UUID topicA = createTopic(planA);
        UUID topicB = createTopic(planB);
        UUID scheduleA = createSchedule(planA, topicA);
        UUID scheduleB = createSchedule(planB, topicB);
        UUID sessionA = createSession(planA, scheduleA, topicA);
        UUID sessionB = createSession(planB, scheduleB, topicB);
        OffsetDateTime windowStart = OffsetDateTime.parse("2026-12-23T10:00:00Z");
        OffsetDateTime windowEnd = windowStart.plusHours(1);

        assertThat(sessionRepository.findOverlappingWindow(ownerA, windowStart, windowEnd))
                .extracting(ScheduledSession::id)
                .containsExactly(sessionA);
        assertThat(sessionRepository.findOverlappingWindow(ownerB, windowStart, windowEnd))
                .extracting(ScheduledSession::id)
                .containsExactly(sessionB);
        assertThat(sessionRepository.findOverlappingWindow(UUID.randomUUID(), windowStart, windowEnd))
                .isEmpty();

        var ownerSessions = scheduleManagementService.listSessions(
                ownerA,
                LocalDate.of(2026, 12, 23),
                LocalDate.of(2026, 12, 23),
                null,
                null,
                false
        );
        assertThat(ownerSessions).hasSize(1);
        assertThat(ownerSessions.getFirst().conflictingSessionIds()).isEmpty();
    }

    private UUID createPlan(UUID ownerUserId) {
        UUID id = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbcTemplate.update(
                """
                INSERT INTO app_users (id, email, name, password_hash, enabled, created_at, updated_at)
                VALUES (?, ?, ?, ?, TRUE, ?, ?)
                """,
                ownerUserId,
                ownerUserId + "@ownership-test.local",
                "Owner",
                "test-hash",
                now,
                now
        );
        jdbcTemplate.update(
                """
                INSERT INTO study_plans (id, title, target_exam, status, origin, created_at, updated_at, owner_user_id)
                VALUES (?, ?, ?, 'ATIVO', 'MANUAL', ?, ?, ?)
                """,
                id,
                "Plan " + id,
                "Exam",
                now,
                now,
                ownerUserId
        );
        return id;
    }

    private UUID createTopic(UUID planId) {
        UUID id = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbcTemplate.update(
                """
                INSERT INTO study_topics (
                    id, plan_id, block, subject, title, priority, display_order, recommended_action,
                    question_goal, status, archived, created_at, updated_at
                )
                VALUES (?, ?, 'PRINCIPAL', 'Subject', 'Topic', 'ALTA', 0, 'Practice', 10,
                        'NAO_INICIADO', FALSE, ?, ?)
                """,
                id,
                planId,
                now,
                now
        );
        return id;
    }

    private UUID createSchedule(UUID planId, UUID topicId) {
        UUID id = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbcTemplate.update(
                """
                INSERT INTO cyclic_schedules (
                    id, plan_id, name, status, start_date, end_date, timezone, created_at, updated_at
                )
                VALUES (?, ?, ?, 'ATIVO', '2026-12-01', '2027-01-01', 'UTC', ?, ?)
                """,
                id,
                planId,
                "Schedule " + id,
                now,
                now
        );
        jdbcTemplate.update(
                """
                INSERT INTO schedule_day_slots (
                    id, schedule_id, day_of_week, position, start_time, end_time, topic_id
                )
                VALUES (?, ?, 3, 0, '10:00:00', '11:00:00', ?)
                """,
                UUID.randomUUID(),
                id,
                topicId
        );
        return id;
    }

    private UUID createSession(UUID planId, UUID scheduleId, UUID topicId) {
        UUID id = UUID.randomUUID();
        OffsetDateTime start = OffsetDateTime.parse("2026-12-23T10:15:00Z");
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbcTemplate.update(
                """
                INSERT INTO scheduled_sessions (
                    id, plan_id, schedule_id, topic_id, scheduled_date, slot_index,
                    planned_start_at, planned_end_at, cycle_round, cycle_position,
                    is_reabsorbed, reabsorbed_order, status, created_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, 0, ?, ?, 1, 0, FALSE, NULL, 'PENDENTE', ?, ?)
                """,
                id,
                planId,
                scheduleId,
                topicId,
                LocalDate.of(2026, 12, 23),
                start,
                start.plusMinutes(45),
                now,
                now
        );
        return id;
    }
}
