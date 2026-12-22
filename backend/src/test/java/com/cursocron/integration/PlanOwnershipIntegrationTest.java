package com.cursocron.integration;

import com.cursocron.infrastructure.config.security.AuthenticatedUserPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class PlanOwnershipIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("cursocron_plan_ownership_test")
            .withUsername("cursocron")
            .withPassword("cursocron");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("US1: Planos, KPIs, histórico e /today são isolados por conta autenticada e ignoram owner adulterado no payload")
    void shouldIsolatePlansKpisHistoryAndTodayByAuthenticatedUser() throws Exception {
        RequestPostProcessor userA = createAuthenticatedUser("usera-" + UUID.randomUUID() + "@cursocron.com", "User A");
        RequestPostProcessor userB = createAuthenticatedUser("userb-" + UUID.randomUUID() + "@cursocron.com", "User B");

        String fakeOwnerId = UUID.randomUUID().toString();
        String createPayloadA = """
                {
                  "title": "Plano Conta A",
                  "targetExam": "TCU",
                  "ownerUserId": "%s",
                  "topics": [
                    {
                      "block": "PRINCIPAL",
                      "subject": "Direito",
                      "title": "Tópico A1",
                      "priority": "ALTA",
                      "recommendedAction": "Questões",
                      "questionGoal": 50
                    }
                  ]
                }
                """.formatted(fakeOwnerId);

        MvcResult createResultA = mockMvc.perform(post("/api/v1/plans")
                        .with(userA)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayloadA))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Plano Conta A"))
                .andReturn();

        String bodyA = createResultA.getResponse().getContentAsString();
        assertThat(bodyA).doesNotContain("ownerUserId");
        assertThat(bodyA).doesNotContain("owner_user_id");
        assertThat(bodyA).doesNotContain(fakeOwnerId);

        String planIdA = extractJsonField(bodyA, "\"id\":\"");

        String createPayloadB = """
                {
                  "title": "Plano Conta B",
                  "targetExam": "CGU",
                  "topics": []
                }
                """;
        MvcResult createResultB = mockMvc.perform(post("/api/v1/plans")
                        .with(userB)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayloadB))
                .andExpect(status().isCreated())
                .andReturn();
        String planIdB = extractJsonField(createResultB.getResponse().getContentAsString(), "\"id\":\"");

        mockMvc.perform(get("/api/v1/plans").with(userA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(planIdA));

        mockMvc.perform(get("/api/v1/plans").with(userB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(planIdB));

        mockMvc.perform(get("/api/v1/plans/{id}", planIdA).with(userA))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/plans/{id}", planIdA).with(userB))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/plans/{id}/kpis", planIdA).with(userB))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/plans/{id}/history", planIdA).with(userB))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/today").with(userB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activePlan.id").value(planIdB));

        mockMvc.perform(get("/api/v1/today").param("planId", planIdA).with(userB))
                .andExpect(status().isNotFound());
    }

    private RequestPostProcessor createAuthenticatedUser(String email, String name) {
        UUID userId = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbcTemplate.update(
                "INSERT INTO app_users (id, email, name, password_hash, enabled, created_at, updated_at) VALUES (?, ?, ?, ?, true, ?, ?)",
                userId, email, name, "$2a$10$hash", now, now
        );
        return user(new AuthenticatedUserPrincipal(userId, email, "$2a$10$hash", true));
    }

    private String extractJsonField(String json, String prefix) {
        int start = json.indexOf(prefix) + prefix.length();
        int end = json.indexOf("\"", start);
        return json.substring(start, end);
    }
}
