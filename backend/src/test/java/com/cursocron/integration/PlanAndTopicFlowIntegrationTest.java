package com.cursocron.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PlanAndTopicFlowIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shouldManagePlansAndTopicsWithParetoSeparationReorderingAndHistoricalProtection() throws Exception {
        // 1. Create plan with origin=MANUAL and initial topics in both Pareto blocks
        String createPlanPayload = """
                {
                  "title": "Banco do Brasil — Agente de TI",
                  "targetExam": "Cesgranrio",
                  "topics": [
                    {
                      "block": "PRINCIPAL",
                      "subject": "Engenharia de Software",
                      "title": "APIs REST e Microsserviços",
                      "priority": "ALTA",
                      "displayOrder": 0,
                      "recommendedAction": "Resolver 30 questões Cesgranrio + revisar erros",
                      "questionGoal": 100
                    },
                    {
                      "block": "BAIXO_RISCO",
                      "subject": "Atualidades",
                      "title": "Mercado Financeiro Digital",
                      "priority": "BAIXA",
                      "displayOrder": 0,
                      "recommendedAction": "Leitura rápida de resumo",
                      "questionGoal": 30
                    }
                  ]
                }
                """;

        MvcResult createResult = mockMvc.perform(post("/api/v1/plans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPlanPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.origin", is("MANUAL")))
                .andExpect(jsonPath("$.status", is("ATIVO")))
                .andExpect(jsonPath("$.principalTopics", hasSize(1)))
                .andExpect(jsonPath("$.lowRiskTopics", hasSize(1)))
                .andExpect(jsonPath("$.kpis.scope", is("PRINCIPAL")))
                .andExpect(jsonPath("$.kpis.metaTotalQuestoes", is(100)))
                .andExpect(jsonPath("$.kpis.questoesRealizadas", is(0)))
                .andExpect(jsonPath("$.kpis.progressoGeralPercent", is(0.0)))
                .andExpect(jsonPath("$.kpis.mediaAcertosPercent", is(0.0)))
                .andExpect(jsonPath("$.kpis.hasAnsweredQuestions", is(false)))
                .andReturn();

        JsonNode createdPlan = objectMapper.readTree(createResult.getResponse().getContentAsString());
        String planId = createdPlan.get("id").asText();
        String firstPrincipalTopicId = createdPlan.get("principalTopics").get(0).get("id").asText();
        String lowRiskTopicId = createdPlan.get("lowRiskTopics").get(0).get("id").asText();

        // 2. Add a second PRINCIPAL topic via POST /plans/{planId}/topics
        String createTopicPayload = """
                {
                  "block": "PRINCIPAL",
                  "subject": "Banco de Dados",
                  "title": "Modelagem Relacional e SQL",
                  "priority": "ALTA",
                  "recommendedAction": "Fazer caderno de SQL avançado",
                  "questionGoal": 80
                }
                """;

        MvcResult secondTopicResult = mockMvc.perform(post("/api/v1/plans/{planId}/topics", planId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createTopicPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is("NAO_INICIADO")))
                .andExpect(jsonPath("$.block", is("PRINCIPAL")))
                .andExpect(jsonPath("$.archived", is(false)))
                .andReturn();

        String secondPrincipalTopicId = objectMapper.readTree(secondTopicResult.getResponse().getContentAsString())
                .get("id").asText();

        // 3. Reorder topics within PRINCIPAL block
        String reorderPayload = """
                {
                  "block": "PRINCIPAL",
                  "orderedTopicIds": ["%s", "%s"]
                }
                """.formatted(secondPrincipalTopicId, firstPrincipalTopicId);

        mockMvc.perform(patch("/api/v1/plans/{planId}/topics/reorder", planId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reorderPayload))
                .andExpect(status().isNoContent());

        // Verify new order in GET /plans/{planId} and CONSOLIDADO scope
        mockMvc.perform(get("/api/v1/plans/{planId}", planId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principalTopics[0].id", is(secondPrincipalTopicId)))
                .andExpect(jsonPath("$.principalTopics[0].displayOrder", is(0)))
                .andExpect(jsonPath("$.principalTopics[1].id", is(firstPrincipalTopicId)))
                .andExpect(jsonPath("$.principalTopics[1].displayOrder", is(1)))
                .andExpect(jsonPath("$.kpis.scope", is("PRINCIPAL")))
                .andExpect(jsonPath("$.kpis.metaTotalQuestoes", is(180)));

        mockMvc.perform(get("/api/v1/plans/{planId}", planId).param("scope", "CONSOLIDADO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.scope", is("CONSOLIDADO")))
                .andExpect(jsonPath("$.kpis.metaTotalQuestoes", is(210)));

        // 4. Reject cross-block reorder with 400
        String crossBlockReorder = """
                {
                  "block": "PRINCIPAL",
                  "orderedTopicIds": ["%s", "%s"]
                }
                """.formatted(firstPrincipalTopicId, lowRiskTopicId);

        mockMvc.perform(patch("/api/v1/plans/{planId}/topics/reorder", planId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(crossBlockReorder))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        // 5. Update topic metadata & status
        String updateTopicPayload = """
                {
                  "block": "PRINCIPAL",
                  "subject": "Banco de Dados",
                  "title": "Modelagem Relacional, Índices e SQL",
                  "priority": "ALTA",
                  "displayOrder": 0,
                  "recommendedAction": "Fazer 40 questões comentadas",
                  "questionGoal": 90,
                  "status": "EM_ANDAMENTO"
                }
                """;

        mockMvc.perform(put("/api/v1/topics/{topicId}", secondPrincipalTopicId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateTopicPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title", is("Modelagem Relacional, Índices e SQL")))
                .andExpect(jsonPath("$.questionGoal", is(90)))
                .andExpect(jsonPath("$.status", is("EM_ANDAMENTO")));

        // 6. Delete topic without execution history -> 204
        mockMvc.perform(delete("/api/v1/topics/{topicId}", lowRiskTopicId))
                .andExpect(status().isNoContent());

        // 7. Insert immutable execution log for firstPrincipalTopicId -> DELETE topic & plan must return 409 Conflict
        Timestamp now = Timestamp.from(Instant.now());
        Timestamp start = Timestamp.from(Instant.now().minusSeconds(3600));
        Timestamp end = Timestamp.from(Instant.now().minusSeconds(1800));
        jdbcTemplate.update(
                """
                INSERT INTO study_execution_logs (
                    id, plan_id, schedule_id, scheduled_session_id, topic_id,
                    topic_subject_snapshot, topic_title_snapshot, topic_block_snapshot, schedule_name_snapshot,
                    execution_source, planned_start_at, planned_end_at, actual_start_at, actual_end_at,
                    recorded_at, outcome, questions_done, questions_correct, reschedule_strategy, resulting_topic_status
                ) VALUES (?, ?, NULL, NULL, ?,
                          'Engenharia de Software', 'APIs REST e Microsserviços', 'PRINCIPAL', NULL,
                          'PUNCTUAL_STUDY', NULL, NULL, ?, ?,
                          ?, 'CONCLUIDO', 25, 20, NULL, 'EM_ANDAMENTO')
                """,
                UUID.randomUUID(), UUID.fromString(planId), UUID.fromString(firstPrincipalTopicId), start, end, now
        );

        mockMvc.perform(delete("/api/v1/topics/{topicId}", firstPrincipalTopicId))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code", is("HISTORICAL_DATA_PROTECTED")));

        mockMvc.perform(delete("/api/v1/plans/{planId}", planId))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code", is("HISTORICAL_DATA_PROTECTED")));

        // 8. Archive topic with history -> 200 and hidden by default, shown when includeArchivedTopics=true
        mockMvc.perform(patch("/api/v1/topics/{topicId}/archive", firstPrincipalTopicId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"archived\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archived", is(true)))
                .andExpect(jsonPath("$.hasExecutionHistory", is(true)))
                .andExpect(jsonPath("$.questionsDone", is(25)))
                .andExpect(jsonPath("$.questionsCorrect", is(20)))
                .andExpect(jsonPath("$.accuracyPercent", is(80.0)));

        mockMvc.perform(get("/api/v1/plans/{planId}", planId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principalTopics", hasSize(1)))
                .andExpect(jsonPath("$.kpis.questoesRealizadas", is(25)))
                .andExpect(jsonPath("$.kpis.mediaAcertosPercent", is(80.0)));

        mockMvc.perform(get("/api/v1/plans/{planId}", planId).param("includeArchivedTopics", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principalTopics", hasSize(2)));

        // 9. Update plan metadata and archive plan
        mockMvc.perform(put("/api/v1/plans/{planId}", planId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Banco do Brasil — TI Atualizado",
                                  "targetExam": "Fundação Cesgranrio"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title", is("Banco do Brasil — TI Atualizado")))
                .andExpect(jsonPath("$.origin", is("MANUAL")));

        mockMvc.perform(patch("/api/v1/plans/{planId}/status", planId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"ARQUIVADO\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ARQUIVADO")));

        MvcResult listArchived = mockMvc.perform(get("/api/v1/plans").param("status", "ARQUIVADO"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(listArchived.getResponse().getContentAsString()).contains(planId);

        // 10. Create and delete a plan without history -> 204
        MvcResult disposableResult = mockMvc.perform(post("/api/v1/plans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Plano Temporário",
                                  "targetExam": "FGV"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        String disposablePlanId = objectMapper.readTree(disposableResult.getResponse().getContentAsString())
                .get("id").asText();

        mockMvc.perform(delete("/api/v1/plans/{planId}", disposablePlanId))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/plans/{planId}", disposablePlanId))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
}

