package com.cursocron.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PunctualStudyAndHistoryIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shouldRecordPunctualStudyIsolatingPrincipalKpisAndPreserveSnapshotsInFilteredHistory() throws Exception {
        // 1. Create a plan with 2 PRINCIPAL topics and 1 BAIXO_RISCO topic
        String createPlanPayload = """
                {
                  "title": "SEFAZ — Auditor Fiscal",
                  "targetExam": "FCC",
                  "topics": [
                    {
                      "block": "PRINCIPAL",
                      "subject": "Direito Tributário",
                      "title": "ICMS e Substituição Tributária",
                      "priority": "ALTA",
                      "displayOrder": 0,
                      "recommendedAction": "Resolver 40 questões FCC + legislação estadual",
                      "questionGoal": 100
                    },
                    {
                      "block": "PRINCIPAL",
                      "subject": "Contabilidade Avançada",
                      "title": "Consolidação de Balanços",
                      "priority": "MEDIA",
                      "displayOrder": 1,
                      "recommendedAction": "Praticar 30 questões comentadas",
                      "questionGoal": 100
                    },
                    {
                      "block": "BAIXO_RISCO",
                      "subject": "Atualidades Fiscais",
                      "title": "Reforma Tributária — Notas Técnicas",
                      "priority": "BAIXA",
                      "displayOrder": 0,
                      "recommendedAction": "Consulta pontual em PDF resumo",
                      "questionGoal": 50
                    }
                  ]
                }
                """;

        MvcResult planResult = mockMvc.perform(post("/api/v1/plans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPlanPayload))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode planJson = objectMapper.readTree(planResult.getResponse().getContentAsString());
        UUID planId = UUID.fromString(planJson.get("id").asText());
        UUID principalTopic1 = UUID.fromString(planJson.get("principalTopics").get(0).get("id").asText());
        UUID principalTopic2 = UUID.fromString(planJson.get("principalTopics").get(1).get("id").asText());
        UUID lowRiskTopic = UUID.fromString(planJson.get("lowRiskTopics").get(0).get("id").asText());

        // 2. Create an active cyclic schedule with the 2 PRINCIPAL topics
        LocalDate startDate = LocalDate.of(2026, 12, 14);
        String createSchedulePayload = """
                {
                  "planId": "%s",
                  "name": "Turno Noite — 80/20",
                  "startDate": "%s",
                  "endDate": "%s",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "MONDAY", "slots": [
                      { "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%4$s" },
                      { "startTime": "20:15", "endTime": "21:15", "crossesMidnight": false, "topicId": "%5$s" }
                    ]},
                    { "dayOfWeek": "TUESDAY", "slots": [
                      { "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%4$s" },
                      { "startTime": "20:15", "endTime": "21:15", "crossesMidnight": false, "topicId": "%5$s" }
                    ]},
                    { "dayOfWeek": "WEDNESDAY", "slots": [
                      { "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%4$s" },
                      { "startTime": "20:15", "endTime": "21:15", "crossesMidnight": false, "topicId": "%5$s" }
                    ]},
                    { "dayOfWeek": "THURSDAY", "slots": [
                      { "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%4$s" },
                      { "startTime": "20:15", "endTime": "21:15", "crossesMidnight": false, "topicId": "%5$s" }
                    ]},
                    { "dayOfWeek": "FRIDAY", "slots": [
                      { "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%4$s" },
                      { "startTime": "20:15", "endTime": "21:15", "crossesMidnight": false, "topicId": "%5$s" }
                    ]}
                  ]
                }
                """.formatted(planId, startDate, startDate.plusDays(14), principalTopic1, principalTopic2);

        MvcResult scheduleResult = mockMvc.perform(post("/api/v1/schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createSchedulePayload))
                .andExpect(status().isCreated())
                .andReturn();

        UUID scheduleId = UUID.fromString(
                objectMapper.readTree(scheduleResult.getResponse().getContentAsString()).get("id").asText()
        );

        // Fetch projected sessions for startDate
        MvcResult sessionsResult = mockMvc.perform(get("/api/v1/sessions")
                        .param("from", startDate.toString())
                        .param("to", startDate.plusDays(3).toString())
                        .param("scheduleId", scheduleId.toString()))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode sessionsJson = objectMapper.readTree(sessionsResult.getResponse().getContentAsString());
        assertThat(sessionsJson.size()).isGreaterThanOrEqualTo(2);
        UUID firstSessionId = UUID.fromString(sessionsJson.get(0).get("id").asText());
        UUID secondSessionId = UUID.fromString(sessionsJson.get(1).get("id").asText());

        // 3. Complete first scheduled session (PRINCIPAL topic 1: 40 done / 32 correct -> 80.0%)
        String completeSessionPayload = """
                {
                  "actualStartAt": "2026-12-14T19:00:00-03:00",
                  "actualEndAt": "2026-12-14T20:00:00-03:00",
                  "questionsDone": 40,
                  "questionsCorrect": 32,
                  "resultingTopicStatus": "EM_ANDAMENTO"
                }
                """;
        mockMvc.perform(post("/api/v1/sessions/{sessionId}/complete", firstSessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeSessionPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principalKpis.metaTotalQuestoes", is(200)))
                .andExpect(jsonPath("$.principalKpis.questoesRealizadas", is(40)))
                .andExpect(jsonPath("$.principalKpis.progressoGeralPercent", is(20.0)))
                .andExpect(jsonPath("$.principalKpis.mediaAcertosPercent", is(80.0)));

        // 4. Mark second scheduled session as NAO_CONCLUIDO with KEEP_AS_IS
        String missPayload = """
                {
                  "strategy": "KEEP_AS_IS",
                  "referenceDate": "2026-12-14"
                }
                """;
        mockMvc.perform(post("/api/v1/sessions/{sessionId}/miss", secondSessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(missPayload))
                .andExpect(status().isOk());

        // 5. Record punctual study on BAIXO_RISCO topic (20 done / 10 correct -> 50.0%)
        //    Verify PRINCIPAL KPIs are 100% UNCHANGED while CONSOLIDADO reflects 60 done / 42 correct -> 70.0%
        String punctualPayload = """
                {
                  "actualStartAt": "2026-12-15T12:15:00-03:00",
                  "actualEndAt": "2026-12-15T12:45:00-03:00",
                  "questionsDone": 20,
                  "questionsCorrect": 10,
                  "resultingTopicStatus": "EM_ANDAMENTO"
                }
                """;

        MvcResult punctualResult = mockMvc.perform(post("/api/v1/topics/{topicId}/punctual-check-ins", lowRiskTopic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(punctualPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.executionLog.id", notNullValue()))
                .andExpect(jsonPath("$.executionLog.planId", is(planId.toString())))
                .andExpect(jsonPath("$.executionLog.scheduleId", nullValue()))
                .andExpect(jsonPath("$.executionLog.scheduleName", nullValue()))
                .andExpect(jsonPath("$.executionLog.scheduledSessionId", nullValue()))
                .andExpect(jsonPath("$.executionLog.topicId", is(lowRiskTopic.toString())))
                .andExpect(jsonPath("$.executionLog.topicSubject", is("Atualidades Fiscais")))
                .andExpect(jsonPath("$.executionLog.topicTitle", is("Reforma Tributária — Notas Técnicas")))
                .andExpect(jsonPath("$.executionLog.topicBlock", is("BAIXO_RISCO")))
                .andExpect(jsonPath("$.executionLog.executionSource", is("PUNCTUAL_STUDY")))
                .andExpect(jsonPath("$.executionLog.plannedStartAt", nullValue()))
                .andExpect(jsonPath("$.executionLog.plannedEndAt", nullValue()))
                .andExpect(jsonPath("$.executionLog.actualStartAt", notNullValue()))
                .andExpect(jsonPath("$.executionLog.actualEndAt", notNullValue()))
                .andExpect(jsonPath("$.executionLog.outcome", is("CONCLUIDO")))
                .andExpect(jsonPath("$.executionLog.questionsDone", is(20)))
                .andExpect(jsonPath("$.executionLog.questionsCorrect", is(10)))
                .andExpect(jsonPath("$.executionLog.rescheduleStrategy", nullValue()))
                .andExpect(jsonPath("$.executionLog.resultingTopicStatus", is("EM_ANDAMENTO")))
                .andExpect(jsonPath("$.updatedTopic.status", is("EM_ANDAMENTO")))
                .andExpect(jsonPath("$.updatedTopic.questionsDone", is(20)))
                .andExpect(jsonPath("$.updatedTopic.questionsCorrect", is(10)))
                .andExpect(jsonPath("$.updatedTopic.accuracyPercent", is(50.0)))
                .andExpect(jsonPath("$.updatedTopic.hasExecutionHistory", is(true)))
                // Strict PRINCIPAL isolation: untouched by BAIXO_RISCO punctual study
                .andExpect(jsonPath("$.principalKpis.scope", is("PRINCIPAL")))
                .andExpect(jsonPath("$.principalKpis.metaTotalQuestoes", is(200)))
                .andExpect(jsonPath("$.principalKpis.questoesRealizadas", is(40)))
                .andExpect(jsonPath("$.principalKpis.progressoGeralPercent", is(20.0)))
                .andExpect(jsonPath("$.principalKpis.mediaAcertosPercent", is(80.0)))
                // CONSOLIDADO includes BAIXO_RISCO (meta=250, done=60, progress=60/250=24.0%, acc=42/60=70.0%)
                .andExpect(jsonPath("$.consolidatedKpis.scope", is("CONSOLIDADO")))
                .andExpect(jsonPath("$.consolidatedKpis.metaTotalQuestoes", is(250)))
                .andExpect(jsonPath("$.consolidatedKpis.questoesRealizadas", is(60)))
                .andExpect(jsonPath("$.consolidatedKpis.progressoGeralPercent", is(24.0)))
                .andExpect(jsonPath("$.consolidatedKpis.mediaAcertosPercent", is(70.0)))
                .andReturn();

        String punctualLogId = objectMapper
                .readTree(punctualResult.getResponse().getContentAsString())
                .get("executionLog")
                .get("id")
                .asText();

        // 6. Record a 0-question theory punctual study on the same BAIXO_RISCO topic (marks DOMINADO)
        String theoryPunctualPayload = """
                {
                  "actualStartAt": "2026-12-15T13:00:00-03:00",
                  "actualEndAt": "2026-12-15T13:20:00-03:00",
                  "questionsDone": 0,
                  "questionsCorrect": 0,
                  "resultingTopicStatus": "DOMINADO"
                }
                """;
        mockMvc.perform(post("/api/v1/topics/{topicId}/punctual-check-ins", lowRiskTopic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(theoryPunctualPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.updatedTopic.status", is("DOMINADO")))
                .andExpect(jsonPath("$.updatedTopic.questionsDone", is(20)))
                .andExpect(jsonPath("$.updatedTopic.accuracyPercent", is(50.0)))
                .andExpect(jsonPath("$.principalKpis.questoesRealizadas", is(40)))
                .andExpect(jsonPath("$.consolidatedKpis.questoesRealizadas", is(60)));

        // 7. Rename and archive the BAIXO_RISCO topic; verify historical snapshots remain immutable!
        String renameLowRiskPayload = """
                {
                  "block": "BAIXO_RISCO",
                  "subject": "Matéria Renomeada Pós-Estudo",
                  "title": "Título Renomeado Pós-Estudo",
                  "priority": "BAIXA",
                  "displayOrder": 0,
                  "recommendedAction": "Atualizada",
                  "questionGoal": 50,
                  "status": "DOMINADO"
                }
                """;
        mockMvc.perform(put("/api/v1/topics/{topicId}", lowRiskTopic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(renameLowRiskPayload))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/topics/{topicId}/archive", lowRiskTopic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "archived": true }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archived", is(true)));

        // 8. Query full history (4 entries total: 2 punctual + 1 missed + 1 completed scheduled)
        mockMvc.perform(get("/api/v1/plans/{planId}/history", planId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(30)))
                .andExpect(jsonPath("$.totalElements", is(4)))
                .andExpect(jsonPath("$.totalPages", is(1)))
                .andExpect(jsonPath("$.items", hasSize(4)));

        // 9. Filter history by archived/renamed topicId -> snapshots MUST still show original subject & title
        mockMvc.perform(get("/api/v1/plans/{planId}/history", planId)
                        .param("topicId", lowRiskTopic.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements", is(2)))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].topicSubject", is("Atualidades Fiscais")))
                .andExpect(jsonPath("$.items[0].topicTitle", is("Reforma Tributária — Notas Técnicas")))
                .andExpect(jsonPath("$.items[0].topicBlock", is("BAIXO_RISCO")))
                .andExpect(jsonPath("$.items[0].executionSource", is("PUNCTUAL_STUDY")))
                .andExpect(jsonPath("$.items[1].id", is(punctualLogId)))
                .andExpect(jsonPath("$.items[1].topicSubject", is("Atualidades Fiscais")))
                .andExpect(jsonPath("$.items[1].topicTitle", is("Reforma Tributária — Notas Técnicas")));

        // 10. Filter history by scheduleId -> returns only the 2 scheduled entries (excludes punctual)
        mockMvc.perform(get("/api/v1/plans/{planId}/history", planId)
                        .param("scheduleId", scheduleId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements", is(2)))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].scheduleId", is(scheduleId.toString())))
                .andExpect(jsonPath("$.items[1].scheduleId", is(scheduleId.toString())));

        // 11. Filter history by outcome=NAO_CONCLUIDO -> returns only the missed session with KEEP_AS_IS
        mockMvc.perform(get("/api/v1/plans/{planId}/history", planId)
                        .param("outcome", "NAO_CONCLUIDO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements", is(1)))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].outcome", is("NAO_CONCLUIDO")))
                .andExpect(jsonPath("$.items[0].rescheduleStrategy", is("KEEP_AS_IS")))
                .andExpect(jsonPath("$.items[0].questionsDone", is(0)))
                .andExpect(jsonPath("$.items[0].questionsCorrect", is(0)));

        // 12. Filter history by outcome=CONCLUIDO + pagination (size=2 -> 2 pages of 2 + 1)
        mockMvc.perform(get("/api/v1/plans/{planId}/history", planId)
                        .param("outcome", "CONCLUIDO")
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(2)))
                .andExpect(jsonPath("$.totalElements", is(3)))
                .andExpect(jsonPath("$.totalPages", is(2)))
                .andExpect(jsonPath("$.items", hasSize(2)));

        mockMvc.perform(get("/api/v1/plans/{planId}/history", planId)
                        .param("outcome", "CONCLUIDO")
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page", is(1)))
                .andExpect(jsonPath("$.size", is(2)))
                .andExpect(jsonPath("$.totalElements", is(3)))
                .andExpect(jsonPath("$.totalPages", is(2)))
                .andExpect(jsonPath("$.items", hasSize(1)));
    }

    @Test
    void shouldRejectInvalidPunctualCheckInPayloadsAndUnknownResources() throws Exception {
        String createPlanPayload = """
                {
                  "title": "Plano Validação Pontual",
                  "targetExam": "CEBRASPE",
                  "topics": [
                    {
                      "block": "BAIXO_RISCO",
                      "subject": "Ética",
                      "title": "Código de Ética",
                      "priority": "BAIXA",
                      "displayOrder": 0,
                      "recommendedAction": "Leitura rápida",
                      "questionGoal": 20
                    }
                  ]
                }
                """;

        MvcResult planResult = mockMvc.perform(post("/api/v1/plans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPlanPayload))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode planJson = objectMapper.readTree(planResult.getResponse().getContentAsString());
        UUID planId = UUID.fromString(planJson.get("id").asText());
        UUID topicId = UUID.fromString(planJson.get("lowRiskTopics").get(0).get("id").asText());

        // actualEndAt <= actualStartAt -> 400
        mockMvc.perform(post("/api/v1/topics/{topicId}/punctual-check-ins", topicId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actualStartAt": "2026-12-15T14:00:00-03:00",
                                  "actualEndAt": "2026-12-15T14:00:00-03:00",
                                  "questionsDone": 10,
                                  "questionsCorrect": 8,
                                  "resultingTopicStatus": "EM_ANDAMENTO"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field", is("actualEndAt")));

        // questionsCorrect > questionsDone -> 400
        mockMvc.perform(post("/api/v1/topics/{topicId}/punctual-check-ins", topicId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actualStartAt": "2026-12-15T14:00:00-03:00",
                                  "actualEndAt": "2026-12-15T14:30:00-03:00",
                                  "questionsDone": 10,
                                  "questionsCorrect": 12,
                                  "resultingTopicStatus": "EM_ANDAMENTO"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field", is("questionsCorrect")));

        // resultingTopicStatus = NAO_INICIADO -> 400
        mockMvc.perform(post("/api/v1/topics/{topicId}/punctual-check-ins", topicId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actualStartAt": "2026-12-15T14:00:00-03:00",
                                  "actualEndAt": "2026-12-15T14:30:00-03:00",
                                  "questionsDone": 10,
                                  "questionsCorrect": 8,
                                  "resultingTopicStatus": "NAO_INICIADO"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field", is("resultingTopicStatus")));

        // Unknown topicId -> 404
        mockMvc.perform(post("/api/v1/topics/{topicId}/punctual-check-ins", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actualStartAt": "2026-12-15T14:00:00-03:00",
                                  "actualEndAt": "2026-12-15T14:30:00-03:00",
                                  "questionsDone": 5,
                                  "questionsCorrect": 4,
                                  "resultingTopicStatus": "EM_ANDAMENTO"
                                }
                                """))
                .andExpect(status().isNotFound());

        // Unknown planId on history -> 404
        mockMvc.perform(get("/api/v1/plans/{planId}/history", UUID.randomUUID()))
                .andExpect(status().isNotFound());

        // Invalid pagination params -> 400
        mockMvc.perform(get("/api/v1/plans/{planId}/history", planId)
                        .param("page", "-1"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/plans/{planId}/history", planId)
                        .param("size", "101"))
                .andExpect(status().isBadRequest());
    }
}
