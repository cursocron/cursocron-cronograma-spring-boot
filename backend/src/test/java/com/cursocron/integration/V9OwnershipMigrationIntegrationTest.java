package com.cursocron.integration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class V9OwnershipMigrationIntegrationTest {

    @Test
    @DisplayName("US3: Migração V9 atribui planos legados ao proprietário designado e preserva todos os registros filhos")
    void shouldBackfillLegacyPlansAndPreserveAllChildRecords() {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName("cursocron_v9_migration_test")
                .withUsername("cursocron")
                .withPassword("cursocron")) {

            postgres.start();

            DriverManagerDataSource dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(),
                    postgres.getUsername(),
                    postgres.getPassword()
            );
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);

            Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .target(MigrationVersion.fromVersion("8"))
                    .load()
                    .migrate();

            Timestamp tsNow = Timestamp.from(Instant.parse("2026-12-15T12:00:00Z"));
            Timestamp tsEnd = Timestamp.from(Instant.parse("2026-12-15T13:00:00Z"));
            UUID ownerId = UUID.randomUUID();
            UUID planId = UUID.randomUUID();
            UUID topicId = UUID.randomUUID();
            UUID scheduleId = UUID.randomUUID();
            UUID sessionId = UUID.randomUUID();

            jdbc.update(
                    "INSERT INTO app_users (id, email, name, password_hash, enabled, created_at, updated_at) VALUES (?, ?, ?, ?, true, ?, ?)",
                    ownerId, "legado@cursocron.com", "Usuário Legado", "$2a$10$hash", tsNow, tsNow
            );
            jdbc.update(
                    "INSERT INTO study_plans (id, title, target_exam, status, origin, created_at, updated_at) VALUES (?, ?, ?, 'ATIVO', 'MANUAL', ?, ?)",
                    planId, "Plano Legado", "CEBRASPE", tsNow, tsNow
            );
            jdbc.update(
                    """
                    INSERT INTO study_topics (
                        id, plan_id, block, subject, title, priority, display_order,
                        recommended_action, question_goal, status, archived, created_at, updated_at
                    ) VALUES (?, ?, 'PRINCIPAL', 'Direito', 'Tópico Legado', 'ALTA', 0, 'Questões', 100, 'EM_ANDAMENTO', false, ?, ?)
                    """,
                    topicId, planId, tsNow, tsNow
            );
            jdbc.update(
                    """
                    INSERT INTO cyclic_schedules (
                        id, plan_id, name, start_date, end_date, timezone, status, created_at, updated_at
                    ) VALUES (?, ?, 'Ciclo Legado', ?, ?, 'America/Sao_Paulo', 'ATIVO', ?, ?)
                    """,
                    scheduleId, planId, Date.valueOf(LocalDate.of(2026, 12, 1)), Date.valueOf(LocalDate.of(2026, 12, 31)),
                    tsNow, tsNow
            );
            jdbc.update(
                    """
                    INSERT INTO scheduled_sessions (
                        id, plan_id, schedule_id, topic_id, scheduled_date, planned_start_at, planned_end_at,
                        slot_index, cycle_round, cycle_position, status, created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, 0, 1, 0, 'CONCLUIDO', ?, ?)
                    """,
                    sessionId, planId, scheduleId, topicId, Date.valueOf(LocalDate.of(2026, 12, 1)),
                    tsNow, tsEnd, tsNow, tsNow
            );

            Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .target(MigrationVersion.fromVersion("9"))
                    .placeholders(Map.of("legacy-owner-user-id", ownerId.toString()))
                    .load()
                    .migrate();

            UUID migratedOwner = jdbc.queryForObject(
                    "SELECT owner_user_id FROM study_plans WHERE id = ?",
                    UUID.class,
                    planId
            );
            assertThat(migratedOwner).isEqualTo(ownerId);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM study_plans", Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM study_topics WHERE id = ?", Integer.class, topicId)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cyclic_schedules WHERE id = ?", Integer.class, scheduleId)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scheduled_sessions WHERE id = ?", Integer.class, sessionId)).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("US3: Migração V9 falha explicitamente quando existem planos legados sem proprietário configurado")
    void shouldFailWhenLegacyPlansExistWithoutOwnerPlaceholder() {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName("cursocron_v9_fail_test")
                .withUsername("cursocron")
                .withPassword("cursocron")) {

            postgres.start();

            DriverManagerDataSource dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(),
                    postgres.getUsername(),
                    postgres.getPassword()
            );
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);

            Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .target(MigrationVersion.fromVersion("8"))
                    .load()
                    .migrate();

            Timestamp tsNow = Timestamp.from(Instant.parse("2026-12-15T12:00:00Z"));
            Timestamp tsEnd = Timestamp.from(Instant.parse("2026-12-15T13:00:00Z"));
            jdbc.update(
                    "INSERT INTO study_plans (id, title, target_exam, status, origin, created_at, updated_at) VALUES (?, ?, ?, 'ATIVO', 'MANUAL', ?, ?)",
                    UUID.randomUUID(), "Plano Sem Dono", "FGV", tsNow, tsNow
            );

            Flyway flywayV9 = Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .target(MigrationVersion.fromVersion("9"))
                    .placeholders(Map.of("legacy-owner-user-id", ""))
                    .load();

            assertThatThrownBy(flywayV9::migrate)
                    .isInstanceOf(FlywayException.class);
        }
    }
}
