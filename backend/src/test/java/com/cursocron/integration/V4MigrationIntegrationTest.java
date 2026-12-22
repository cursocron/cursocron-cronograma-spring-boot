package com.cursocron.integration;

import com.cursocron.domain.model.CalendarExceptionType;
import com.cursocron.domain.model.CyclicSchedule;
import com.cursocron.domain.model.DaySlot;
import com.cursocron.domain.model.ScheduleCalendarException;
import com.cursocron.domain.model.ScheduleStatus;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class V4MigrationIntegrationTest {

    @Test
    @DisplayName("SC-005 (US4): Migração Flyway V3 -> V4 converte cronogramas legados (end_date <= +1 ano, DISTINCT ON PENDENTE + fallback cycle_slots[k mod n], limpeza PENDENTE > end_date e 100% imutabilidade de encerradas e logs)")
    void shouldMigrateV3SchedulesToV4PreservingClosedHistoryAndClampingEndDate() {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName("cursocron_v4_migration_test")
                .withUsername("cursocron")
                .withPassword("cursocron")) {

            postgres.start();

            DriverManagerDataSource dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(),
                    postgres.getUsername(),
                    postgres.getPassword()
            );
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);

            // 1. Migrate strictly up to V3 (legacy 001 schema)
            Flyway flywayToV3 = Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .target(MigrationVersion.fromVersion("3"))
                    .load();
            flywayToV3.migrate();

            Timestamp tsNow = Timestamp.from(Instant.parse("2026-12-15T12:00:00Z"));
            UUID planId = UUID.randomUUID();
            UUID topicA = UUID.randomUUID();
            UUID topicB = UUID.randomUUID();
            UUID topicC = UUID.randomUUID();

            jdbc.update(
                    "INSERT INTO study_plans (id, title, target_exam, status, origin, created_at, updated_at) VALUES (?, ?, ?, 'ATIVO', 'MANUAL', ?, ?)",
                    planId, "Plano Legado 001", "CEBRASPE", tsNow, tsNow
            );
            for (Map.Entry<UUID, String> entry : List.of(
                    Map.entry(topicA, "Tópico A"),
                    Map.entry(topicB, "Tópico B"),
                    Map.entry(topicC, "Tópico C")
            )) {
                jdbc.update(
                        """
                        INSERT INTO study_topics (
                            id, plan_id, block, subject, title, priority, display_order,
                            recommended_action, question_goal, status, archived, created_at, updated_at
                        ) VALUES (?, ?, 'PRINCIPAL', 'Direito', ?, 'ALTA', 0, 'Questões', 100, 'EM_ANDAMENTO', false, ?, ?)
                        """,
                        entry.getKey(), planId, entry.getValue(), tsNow, tsNow
                );
            }

            // Use CURRENT_DATE from Postgres so DISTINCT ON ABS(scheduled_date - CURRENT_DATE) is 100% deterministic
            LocalDate dbToday = jdbc.queryForObject("SELECT CURRENT_DATE", LocalDate.class);
            assertThat(dbToday).isNotNull();
            LocalDate baseMonday = dbToday;
            while (baseMonday.getDayOfWeek() != DayOfWeek.MONDAY) {
                baseMonday = baseMonday.minusDays(1);
            }
            LocalDate nextMonday = baseMonday.plusDays(7);
            LocalDate wednesday = baseMonday.plusDays(2);
            LocalDate farBeyondOneYear = baseMonday.plusYears(1).plusMonths(4); // +16 months lazy-projected bug!

            // --- Schedule 1: Active schedule impacted by infinite lazy-projection bug (MAX(scheduled_date) > start_date + 1 year) ---
            // available_days_mask = Mon(1) | Wed(4) | Fri(16) = 21; 1 slot window (19:00-20:30); cycle [A, B, C]
            UUID activeScheduleId = UUID.randomUUID();
            jdbc.update(
                    """
                    INSERT INTO cyclic_schedules (
                        id, plan_id, name, status, start_date, timezone,
                        available_days_mask, slots_per_day, projection_horizon_days, created_at, updated_at
                    ) VALUES (?, ?, 'Cronograma Ativo Legado', 'ATIVO', ?, 'America/Sao_Paulo', 21, 1, 28, ?, ?)
                    """,
                    activeScheduleId, planId, Date.valueOf(baseMonday), tsNow, tsNow
            );
            jdbc.update(
                    "INSERT INTO schedule_slot_windows (id, schedule_id, slot_index, start_time, end_time, crosses_midnight) VALUES (?, ?, 0, ?, ?, false)",
                    UUID.randomUUID(), activeScheduleId, Time.valueOf("19:00:00"), Time.valueOf("20:30:00")
            );
            jdbc.update("INSERT INTO schedule_cycle_slots (id, schedule_id, topic_id, slot_order) VALUES (?, ?, ?, 0)", UUID.randomUUID(), activeScheduleId, topicA);
            jdbc.update("INSERT INTO schedule_cycle_slots (id, schedule_id, topic_id, slot_order) VALUES (?, ?, ?, 1)", UUID.randomUUID(), activeScheduleId, topicB);
            jdbc.update("INSERT INTO schedule_cycle_slots (id, schedule_id, topic_id, slot_order) VALUES (?, ?, ?, 2)", UUID.randomUUID(), activeScheduleId, topicC);

            // Legacy AVAILABLE exception on Saturday (unconfigured weekday in mask 21) -> V4 must backfill source_day_of_week = 1 (Monday)
            LocalDate extraSaturday = baseMonday.plusDays(5);
            jdbc.update(
                    "INSERT INTO schedule_calendar_exceptions (id, schedule_id, exception_date, exception_type, reason) VALUES (?, ?, ?, 'AVAILABLE', 'Sábado legado')",
                    UUID.randomUUID(), activeScheduleId, Date.valueOf(extraSaturday)
            );

            // Closed historical sessions (1 CONCLUIDO on baseMonday, 1 NAO_CONCLUIDO) + execution logs
            UUID completedSessionId = UUID.randomUUID();
            UUID missedSessionId = UUID.randomUUID();
            Timestamp sStart = Timestamp.from(Instant.parse("2026-12-14T22:00:00Z"));
            Timestamp sEnd = Timestamp.from(Instant.parse("2026-12-14T23:30:00Z"));

            jdbc.update(
                    """
                    INSERT INTO scheduled_sessions (
                        id, plan_id, schedule_id, topic_id, scheduled_date, slot_index,
                        planned_start_at, planned_end_at, cycle_round, cycle_position,
                        is_reabsorbed, reabsorbed_order, status, created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, 0, ?, ?, 1, 0, false, NULL, 'CONCLUIDO', ?, ?)
                    """,
                    completedSessionId, planId, activeScheduleId, topicA, Date.valueOf(baseMonday), sStart, sEnd, tsNow, tsNow
            );
            jdbc.update(
                    """
                    INSERT INTO scheduled_sessions (
                        id, plan_id, schedule_id, topic_id, scheduled_date, slot_index,
                        planned_start_at, planned_end_at, cycle_round, cycle_position,
                        is_reabsorbed, reabsorbed_order, status, created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, 0, ?, ?, 1, 1, false, NULL, 'NAO_CONCLUIDO', ?, ?)
                    """,
                    missedSessionId, planId, activeScheduleId, topicB, Date.valueOf(baseMonday.plusDays(1)), sStart, sEnd, tsNow, tsNow
            );

            UUID completedLogId = UUID.randomUUID();
            UUID missedLogId = UUID.randomUUID();
            jdbc.update(
                    """
                    INSERT INTO study_execution_logs (
                        id, plan_id, schedule_id, scheduled_session_id, topic_id,
                        topic_subject_snapshot, topic_title_snapshot, topic_block_snapshot, schedule_name_snapshot,
                        execution_source, planned_start_at, planned_end_at, actual_start_at, actual_end_at,
                        recorded_at, outcome, questions_done, questions_correct, reschedule_strategy, resulting_topic_status
                    ) VALUES (?, ?, ?, ?, ?, 'Direito', 'Tópico A', 'PRINCIPAL', 'Cronograma Ativo Legado',
                              'SCHEDULED_SESSION', ?, ?, ?, ?, ?, 'CONCLUIDO', 30, 27, NULL, 'EM_ANDAMENTO')
                    """,
                    completedLogId, planId, activeScheduleId, completedSessionId, topicA, sStart, sEnd, sStart, sEnd, tsNow
            );
            jdbc.update(
                    """
                    INSERT INTO study_execution_logs (
                        id, plan_id, schedule_id, scheduled_session_id, topic_id,
                        topic_subject_snapshot, topic_title_snapshot, topic_block_snapshot, schedule_name_snapshot,
                        execution_source, planned_start_at, planned_end_at, actual_start_at, actual_end_at,
                        recorded_at, outcome, questions_done, questions_correct, reschedule_strategy, resulting_topic_status
                    ) VALUES (?, ?, ?, ?, ?, 'Direito', 'Tópico B', 'PRINCIPAL', 'Cronograma Ativo Legado',
                              'SCHEDULED_SESSION', ?, ?, NULL, NULL, ?, 'NAO_CONCLUIDO', 0, 0, 'KEEP_AS_IS', 'EM_ANDAMENTO')
                    """,
                    missedLogId, planId, activeScheduleId, missedSessionId, topicB, sStart, sEnd, tsNow
            );

            // Pending sessions:
            // - nextMonday (Monday ISODOW=1, slot 0) has topicC (nearest PENDENTE for Monday -> Monday must get topicC, NOT fallback topicA!)
            // - wednesday (Wednesday ISODOW=3, slot 0) has topicB (nearest PENDENTE for Wednesday -> Wednesday gets topicB)
            // - Friday has NO pending session -> Friday must use cycle_slots[k mod n] fallback (k=2 -> topicC)!
            // - farBeyondOneYear (+16 months PENDENTE) -> causes end_date clamp to baseMonday + 1 year AND must be DELETED by V4!
            UUID nextMonPendingId = UUID.randomUUID();
            UUID wedPendingId = UUID.randomUUID();
            UUID farPendingId = UUID.randomUUID();
            jdbc.update(
                    """
                    INSERT INTO scheduled_sessions (
                        id, plan_id, schedule_id, topic_id, scheduled_date, slot_index,
                        planned_start_at, planned_end_at, cycle_round, cycle_position,
                        is_reabsorbed, reabsorbed_order, status, created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, 0, ?, ?, 2, 2, false, NULL, 'PENDENTE', ?, ?)
                    """,
                    nextMonPendingId, planId, activeScheduleId, topicC, Date.valueOf(nextMonday), sStart, sEnd, tsNow, tsNow
            );
            jdbc.update(
                    """
                    INSERT INTO scheduled_sessions (
                        id, plan_id, schedule_id, topic_id, scheduled_date, slot_index,
                        planned_start_at, planned_end_at, cycle_round, cycle_position,
                        is_reabsorbed, reabsorbed_order, status, created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, 0, ?, ?, 1, 1, false, NULL, 'PENDENTE', ?, ?)
                    """,
                    wedPendingId, planId, activeScheduleId, topicB, Date.valueOf(wednesday), sStart, sEnd, tsNow, tsNow
            );
            jdbc.update(
                    """
                    INSERT INTO scheduled_sessions (
                        id, plan_id, schedule_id, topic_id, scheduled_date, slot_index,
                        planned_start_at, planned_end_at, cycle_round, cycle_position,
                        is_reabsorbed, reabsorbed_order, status, created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, 0, ?, ?, 40, 0, false, NULL, 'PENDENTE', ?, ?)
                    """,
                    farPendingId, planId, activeScheduleId, topicA, Date.valueOf(farBeyondOneYear), sStart, sEnd, tsNow, tsNow
            );

            // --- Schedule 2: Paused schedule with ZERO pending sessions -> must use cycle_slots[k mod n] fallback and start_date + horizon ---
            // available_days_mask = Tue(2) | Thu(8) = 10; 2 windows/day (08:00-09:00, 19:00-20:00); cycle [A, B]; horizon = 14
            UUID pausedScheduleId = UUID.randomUUID();
            jdbc.update(
                    """
                    INSERT INTO cyclic_schedules (
                        id, plan_id, name, status, start_date, timezone,
                        available_days_mask, slots_per_day, projection_horizon_days, created_at, updated_at
                    ) VALUES (?, ?, 'Cronograma Pausado Sem Sessões', 'PAUSADO', ?, 'America/Sao_Paulo', 10, 2, 14, ?, ?)
                    """,
                    pausedScheduleId, planId, Date.valueOf(baseMonday), tsNow, tsNow
            );
            jdbc.update(
                    "INSERT INTO schedule_slot_windows (id, schedule_id, slot_index, start_time, end_time, crosses_midnight) VALUES (?, ?, 0, ?, ?, false)",
                    UUID.randomUUID(), pausedScheduleId, Time.valueOf("08:00:00"), Time.valueOf("09:00:00")
            );
            jdbc.update(
                    "INSERT INTO schedule_slot_windows (id, schedule_id, slot_index, start_time, end_time, crosses_midnight) VALUES (?, ?, 1, ?, ?, false)",
                    UUID.randomUUID(), pausedScheduleId, Time.valueOf("19:00:00"), Time.valueOf("20:00:00")
            );
            jdbc.update("INSERT INTO schedule_cycle_slots (id, schedule_id, topic_id, slot_order) VALUES (?, ?, ?, 0)", UUID.randomUUID(), pausedScheduleId, topicA);
            jdbc.update("INSERT INTO schedule_cycle_slots (id, schedule_id, topic_id, slot_order) VALUES (?, ?, ?, 1)", UUID.randomUUID(), pausedScheduleId, topicB);

            // Snapshot closed sessions and execution logs BEFORE running V4
            List<Map<String, Object>> closedSessionsBefore = jdbc.queryForList(
                    "SELECT * FROM scheduled_sessions WHERE status IN ('CONCLUIDO', 'NAO_CONCLUIDO') ORDER BY id"
            );
            List<Map<String, Object>> logsBefore = jdbc.queryForList(
                    "SELECT * FROM study_execution_logs ORDER BY id"
            );

            // 2. Run Flyway V4 migration!
            Flyway flywayToV4 = Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .target(MigrationVersion.fromVersion("8"))
                    .load();
            flywayToV4.migrate();

            // 3. Verify end_date clamping on Schedule 1 (baseMonday + 1 year) and horizon default on Schedule 2 (baseMonday + 14 days)
            LocalDate activeEndDate = jdbc.queryForObject(
                    "SELECT end_date FROM cyclic_schedules WHERE id = ?",
                    LocalDate.class,
                    activeScheduleId
            );
            LocalDate pausedEndDate = jdbc.queryForObject(
                    "SELECT end_date FROM cyclic_schedules WHERE id = ?",
                    LocalDate.class,
                    pausedScheduleId
            );
            assertThat(activeEndDate).isEqualTo(baseMonday.plusYears(1));
            assertThat(pausedEndDate).isEqualTo(baseMonday.plusDays(14));

            // 4. Verify DISTINCT ON nearest PENDENTE + fallback on Schedule 1 (Mon=topicC, Wed=topicB, Fri=topicC)
            List<Map<String, Object>> activeSlots = jdbc.queryForList(
                    "SELECT day_of_week, position, topic_id FROM schedule_day_slots WHERE schedule_id = ? ORDER BY day_of_week, position",
                    activeScheduleId
            );
            assertThat(activeSlots).hasSize(3);
            assertThat(((Number) activeSlots.get(0).get("day_of_week")).intValue()).isEqualTo(1); // Monday
            assertThat(activeSlots.get(0).get("topic_id")).isEqualTo(topicC);
            assertThat(((Number) activeSlots.get(1).get("day_of_week")).intValue()).isEqualTo(3); // Wednesday
            assertThat(activeSlots.get(1).get("topic_id")).isEqualTo(topicB);
            assertThat(((Number) activeSlots.get(2).get("day_of_week")).intValue()).isEqualTo(5); // Friday (fallback k=2 -> 2 mod 3 = topicC)
            assertThat(activeSlots.get(2).get("topic_id")).isEqualTo(topicC);

            // 5. Verify cycle_slots[k mod n] fallback on Schedule 2 (Tue pos 0=A, Tue pos 1=B, Thu pos 0=A, Thu pos 1=B)
            List<Map<String, Object>> pausedSlots = jdbc.queryForList(
                    "SELECT day_of_week, position, topic_id FROM schedule_day_slots WHERE schedule_id = ? ORDER BY day_of_week, position",
                    pausedScheduleId
            );
            assertThat(pausedSlots).hasSize(4);
            assertThat(pausedSlots.get(0).get("topic_id")).isEqualTo(topicA);
            assertThat(pausedSlots.get(1).get("topic_id")).isEqualTo(topicB);
            assertThat(pausedSlots.get(2).get("topic_id")).isEqualTo(topicA);
            assertThat(pausedSlots.get(3).get("topic_id")).isEqualTo(topicB);

            // 6. Verify source_day_of_week backfilled on legacy AVAILABLE Saturday exception (= 1, Monday)
            Integer backfilledSourceDow = jdbc.queryForObject(
                    "SELECT source_day_of_week FROM schedule_calendar_exceptions WHERE schedule_id = ?",
                    Integer.class,
                    activeScheduleId
            );
            assertThat(backfilledSourceDow).isEqualTo(1);

            // 7. Verify PENDENTE > end_date was deleted while PENDENTE <= end_date remained
            Integer farPendingExists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM scheduled_sessions WHERE id = ?",
                    Integer.class,
                    farPendingId
            );
            Integer validPendingCount = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM scheduled_sessions WHERE schedule_id = ? AND status = 'PENDENTE'",
                    Integer.class,
                    activeScheduleId
            );
            assertThat(farPendingExists).isZero();
            assertThat(validPendingCount).isEqualTo(2);

            // 8. Verify 100% byte-identical immutability of CONCLUIDO / NAO_CONCLUIDO sessions and study_execution_logs (SC-005)
            List<Map<String, Object>> closedSessionsAfter = jdbc.queryForList(
                    "SELECT * FROM scheduled_sessions WHERE status IN ('CONCLUIDO', 'NAO_CONCLUIDO') ORDER BY id"
            );
            List<Map<String, Object>> logsAfter = jdbc.queryForList(
                    "SELECT * FROM study_execution_logs ORDER BY id"
            );
            assertThat(closedSessionsAfter).isEqualTo(closedSessionsBefore);
            assertThat(logsAfter).isEqualTo(logsBefore);

            // 9. Verify migrated rows pass domain aggregate hydration cleanly without validation errors
            List<DaySlot> hydratedDaySlots = jdbc.query(
                    "SELECT id, day_of_week, position, start_time, end_time, crosses_midnight, topic_id FROM schedule_day_slots WHERE schedule_id = ?",
                    (rs, rowNum) -> new DaySlot(
                            rs.getObject("id", UUID.class),
                            DayOfWeek.of(rs.getShort("day_of_week")),
                            rs.getInt("position"),
                            rs.getTime("start_time").toLocalTime(),
                            rs.getTime("end_time").toLocalTime(),
                            rs.getBoolean("crosses_midnight"),
                            rs.getObject("topic_id", UUID.class)
                    ),
                    activeScheduleId
            );
            List<ScheduleCalendarException> hydratedExceptions = jdbc.query(
                    "SELECT id, exception_date, exception_type, reason, source_day_of_week FROM schedule_calendar_exceptions WHERE schedule_id = ?",
                    (rs, rowNum) -> new ScheduleCalendarException(
                            rs.getObject("id", UUID.class),
                            rs.getDate("exception_date").toLocalDate(),
                            CalendarExceptionType.valueOf(rs.getString("exception_type")),
                            rs.getString("reason"),
                            rs.getObject("source_day_of_week") != null ? DayOfWeek.of(rs.getShort("source_day_of_week")) : null
                    ),
                    activeScheduleId
            );
            OffsetDateTime now = OffsetDateTime.of(2026, 12, 15, 12, 0, 0, 0, ZoneOffset.UTC);
            CyclicSchedule hydratedDomain = new CyclicSchedule(
                    activeScheduleId,
                    planId,
                    "Cronograma Ativo Legado",
                    ScheduleStatus.ATIVO,
                    baseMonday,
                    activeEndDate,
                    ZoneId.of("America/Sao_Paulo"),
                    hydratedDaySlots,
                    hydratedExceptions,
                    now,
                    now
            );
            assertThat(hydratedDomain.isActiveOn(extraSaturday)).isTrue();
            assertThat(hydratedDomain.slotsForDayOfWeek(DayOfWeek.MONDAY).getFirst().startTime())
                    .isEqualTo(LocalTime.of(19, 0));
        }
    }
}

