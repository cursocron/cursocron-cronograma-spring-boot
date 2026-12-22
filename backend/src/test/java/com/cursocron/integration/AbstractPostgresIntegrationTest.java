package com.cursocron.integration;

import com.cursocron.infrastructure.config.security.AuthenticatedUserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AbstractPostgresIntegrationTest.TestAuthConfig.class)
public abstract class AbstractPostgresIntegrationTest {

    protected static final UUID DEFAULT_TEST_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000099");

    @TestConfiguration
    static class TestAuthConfig {
        @Bean
        MockMvcBuilderCustomizer defaultAuthenticatedUserCustomizer() {
            AuthenticatedUserPrincipal principal = new AuthenticatedUserPrincipal(
                    DEFAULT_TEST_USER_ID,
                    "test-default@cursocron.com",
                    "$2a$10$hash",
                    true
            );
            return builder -> builder.defaultRequest(
                    MockMvcRequestBuilders.get("/")
                            .with(SecurityMockMvcRequestPostProcessors.user(principal))
            );
        }
    }

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("cursocron_test")
            .withUsername("cursocron")
            .withPassword("cursocron");

    static {
        POSTGRES.start();
    }

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanDatabaseStateBetweenTests() {
        jdbcTemplate.execute("""
                TRUNCATE TABLE
                    study_execution_logs,
                    scheduled_sessions,
                    schedule_calendar_exceptions,
                    schedule_day_slots,
                    cyclic_schedules,
                    study_topics,
                    study_plans
                RESTART IDENTITY CASCADE
                """);
        Timestamp now = Timestamp.from(Instant.now());
        jdbcTemplate.update(
                """
                INSERT INTO app_users (id, email, name, password_hash, enabled, created_at, updated_at)
                VALUES (?, ?, ?, ?, true, ?, ?)
                ON CONFLICT (id) DO NOTHING
                """,
                DEFAULT_TEST_USER_ID, "test-default@cursocron.com", "Test Default", "$2a$10$hash", now, now
        );
    }
}

