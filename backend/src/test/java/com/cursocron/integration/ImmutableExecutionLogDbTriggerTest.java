package com.cursocron.integration;

import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataAccessException;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImmutableExecutionLogDbTriggerTest extends AbstractPostgresIntegrationTest {

    @Test
    void shouldApplyFlywayMigrationsAndBlockUpdateAndDeleteOnExecutionLogs() {
        Integer appliedMigrations = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = true",
                Integer.class
        );
        assertThat(appliedMigrations).isGreaterThanOrEqualTo(3);

        UUID ownerId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID topicId = UUID.randomUUID();
        UUID logId = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        Timestamp start = Timestamp.from(Instant.now().minusSeconds(3600));
        Timestamp end = Timestamp.from(Instant.now().minusSeconds(1800));

        jdbcTemplate.update(
                """
                INSERT INTO app_users (id, email, name, password_hash, enabled, created_at, updated_at)
                VALUES (?, ?, ?, ?, true, ?, ?)
                """,
                ownerId, "trigger-" + ownerId + "@cursocron.com", "Trigger User", "$2a$10$hash", now, now
        );

        jdbcTemplate.update(
                """
                INSERT INTO study_plans (id, owner_user_id, title, target_exam, status, origin, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'ATIVO', 'MANUAL', ?, ?)
                """,
                planId, ownerId, "Plano Trigger Test", "Banca Teste", now, now
        );

        jdbcTemplate.update(
                """
                INSERT INTO study_topics (
                    id, plan_id, block, subject, title, priority, display_order,
                    recommended_action, question_goal, status, archived, created_at, updated_at
                ) VALUES (?, ?, 'PRINCIPAL', 'Direito Administrativo', 'Atos Administrativos',
                          'ALTA', 0, 'Resolver questões da banca', 100, 'NAO_INICIADO', false, ?, ?)
                """,
                topicId, planId, now, now
        );

        jdbcTemplate.update(
                """
                INSERT INTO study_execution_logs (
                    id, plan_id, schedule_id, scheduled_session_id, topic_id,
                    topic_subject_snapshot, topic_title_snapshot, topic_block_snapshot, schedule_name_snapshot,
                    execution_source, planned_start_at, planned_end_at, actual_start_at, actual_end_at,
                    recorded_at, outcome, questions_done, questions_correct, reschedule_strategy, resulting_topic_status
                ) VALUES (?, ?, NULL, NULL, ?,
                          'Direito Administrativo', 'Atos Administrativos', 'PRINCIPAL', NULL,
                          'PUNCTUAL_STUDY', NULL, NULL, ?, ?,
                          ?, 'CONCLUIDO', 20, 16, NULL, 'EM_ANDAMENTO')
                """,
                logId, planId, topicId, start, end, now
        );

        assertThatThrownBy(() ->
                jdbcTemplate.update(
                        "UPDATE study_execution_logs SET questions_done = 99 WHERE id = ?",
                        logId
                )
        )
                .isInstanceOf(DataAccessException.class)
                .hasRootCauseInstanceOf(PSQLException.class)
                .satisfies(ex -> {
                    Throwable root = ex;
                    while (root.getCause() != null) {
                        root = root.getCause();
                    }
                    PSQLException psqlEx = (PSQLException) root;
                    // PostgreSQL SQLState 23001 = restrict_violation
                    assertThat(psqlEx.getSQLState()).isEqualTo("23001");
                });

        int deletedRows = jdbcTemplate.update(
                "DELETE FROM study_execution_logs WHERE id = ?",
                logId
        );
        assertThat(deletedRows).isEqualTo(1);
    }
}

