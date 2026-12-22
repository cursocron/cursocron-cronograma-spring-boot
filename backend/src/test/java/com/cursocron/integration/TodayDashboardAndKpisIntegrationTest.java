package com.cursocron.integration;

import com.cursocron.application.port.StudyExecutionLogRepositoryPort;
import com.cursocron.domain.model.ExecutionOutcome;
import com.cursocron.domain.model.ExecutionSource;
import com.cursocron.domain.model.ParetoBlock;
import com.cursocron.domain.model.StudyExecutionLog;
import com.cursocron.domain.model.TopicStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TodayDashboardAndKpisIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StudyExecutionLogRepositoryPort executionLogRepository;

    @Test
    void shouldCalculateDeterministicKpisWithScopeIsolationAndCapAndServeTodayDashboard() throws Exception {
        // 1. Create a plan with 2 PRINCIPAL topics and 1 BAIXO_RISCO topic
        String createPlanPayload = """
                {
                  "title": "Receita Federal — Auditor Fiscal",
                  "targetExam": "FGV",
                  "topics": [
                    {
                      "block": "PRINCIPAL",
                      "subject": "Direito Tributário",
                      "title": "Sistema Tributário Nacional",
                      "priority": "ALTA",
                      "displayOrder": 0,
                      "recommendedAction": "Resolver 30 questões FGV + lei seca",
                      "questionGoal": 100
                    },
                    {
                      "block": "PRINCIPAL",
                      "subject": "Contabilidade Geral",
                      "title": "CPC 00 e Demonstrações Contábeis",
                      "priority": "ALTA",
                      "displayOrder": 1,
                      "recommendedAction": "Praticar lançamentos e 20 questões",
                      "questionGoal": 100
                    },
                    {
                      "block": "BAIXO_RISCO",
                      "subject": "Comércio Internacional",
                      "title": "Incoterms e Regimes Aduaneiros",
                      "priority": "BAIXA",
                      "displayOrder": 0,
                      "recommendedAction": "Consulta pontual de tabela resumo",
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
        UUID topicPrincipal1 = UUID.fromString(planJson.get("principalTopics").get(0).get("id").asText());
        UUID topicPrincipal2 = UUID.fromString(planJson.get("principalTopics").get(1).get("id").asText());
        UUID topicLowRisk = UUID.fromString(planJson.get("lowRiskTopics").get(0).get("id").asText());

        // 2. Verify GET /plans/{planId}/kpis before any execution -> safe zeros
        mockMvc.perform(get("/api/v1/plans/{planId}/kpis", planId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planId", is(planId.toString())))
                .andExpect(jsonPath("$.scope", is("PRINCIPAL")))
                .andExpect(jsonPath("$.metaTotalQuestoes", is(200)))
                .andExpect(jsonPath("$.questoesRealizadas", is(0)))
                .andExpect(jsonPath("$.progressoGeralPercent", is(0.0)))
                .andExpect(jsonPath("$.mediaAcertosPercent", is(0.0)))
                .andExpect(jsonPath("$.hasAnsweredQuestions", is(false)));

        // 3. Append immutable execution logs via repository port:
        //    - topicPrincipal1: 2 logs totaling 120 done / 96 correct (exceeds its 100 goal -> capped at 100 for progress)
        //    - topicLowRisk: 1 punctual log with 40 done / 36 correct (isolated from PRINCIPAL, visible in CONSOLIDADO)
        OffsetDateTime t1Start = OffsetDateTime.of(2026, 12, 10, 19, 0, 0, 0, ZoneOffset.ofHours(-3));
        OffsetDateTime t1End = t1Start.plusHours(1);
        executionLogRepository.append(new StudyExecutionLog(
                UUID.randomUUID(),
                planId,
                null,
                null,
                topicPrincipal1,
                "Direito Tributário",
                "Sistema Tributário Nacional",
                ParetoBlock.PRINCIPAL,
                null,
                ExecutionSource.PUNCTUAL_STUDY,
                null,
                null,
                t1Start,
                t1End,
                t1End,
                ExecutionOutcome.CONCLUIDO,
                50,
                40,
                null,
                TopicStatus.EM_ANDAMENTO
        ));

        OffsetDateTime t2Start = OffsetDateTime.of(2026, 12, 11, 19, 0, 0, 0, ZoneOffset.ofHours(-3));
        OffsetDateTime t2End = t2Start.plusHours(1);
        executionLogRepository.append(new StudyExecutionLog(
                UUID.randomUUID(),
                planId,
                null,
                null,
                topicPrincipal1,
                "Direito Tributário",
                "Sistema Tributário Nacional",
                ParetoBlock.PRINCIPAL,
                null,
                ExecutionSource.PUNCTUAL_STUDY,
                null,
                null,
                t2Start,
                t2End,
                t2End,
                ExecutionOutcome.CONCLUIDO,
                70,
                56,
                null,
                TopicStatus.EM_ANDAMENTO
        ));

        OffsetDateTime t3Start = OffsetDateTime.of(2026, 12, 12, 10, 0, 0, 0, ZoneOffset.ofHours(-3));
        OffsetDateTime t3End = t3Start.plusMinutes(45);
        executionLogRepository.append(new StudyExecutionLog(
                UUID.randomUUID(),
                planId,
                null,
                null,
                topicLowRisk,
                "Comércio Internacional",
                "Incoterms e Regimes Aduaneiros",
                ParetoBlock.BAIXO_RISCO,
                null,
                ExecutionSource.PUNCTUAL_STUDY,
                null,
                null,
                t3Start,
                t3End,
                t3End,
                ExecutionOutcome.CONCLUIDO,
                40,
                36,
                null,
                TopicStatus.EM_ANDAMENTO
        ));

        // 4. Verify PRINCIPAL KPIs (default):
        //    metaTotal = 200, done = 120, cappedProgress = (min(120,100) + 0)/200 = 50.0%, accuracy = 96/120 = 80.0%
        mockMvc.perform(get("/api/v1/plans/{planId}/kpis", planId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope", is("PRINCIPAL")))
                .andExpect(jsonPath("$.metaTotalQuestoes", is(200)))
                .andExpect(jsonPath("$.questoesRealizadas", is(120)))
                .andExpect(jsonPath("$.progressoGeralPercent", is(50.0)))
                .andExpect(jsonPath("$.mediaAcertosPercent", is(80.0)))
                .andExpect(jsonPath("$.hasAnsweredQuestions", is(true)));

        // 5. Verify CONSOLIDADO KPIs:
        //    metaTotal = 250, done = 160, cappedProgress = (100 + 0 + 40)/250 = 56.0%, accuracy = (96 + 36)/160 = 82.5%
        mockMvc.perform(get("/api/v1/plans/{planId}/kpis", planId).param("scope", "CONSOLIDADO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope", is("CONSOLIDADO")))
                .andExpect(jsonPath("$.metaTotalQuestoes", is(250)))
                .andExpect(jsonPath("$.questoesRealizadas", is(160)))
                .andExpect(jsonPath("$.progressoGeralPercent", is(56.0)))
                .andExpect(jsonPath("$.mediaAcertosPercent", is(82.5)))
                .andExpect(jsonPath("$.hasAnsweredQuestions", is(true)));

        // Verify GET /plans/{planId} also reflects derived KPIs and per-topic metrics
        mockMvc.perform(get("/api/v1/plans/{planId}", planId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.questoesRealizadas", is(120)))
                .andExpect(jsonPath("$.kpis.progressoGeralPercent", is(50.0)))
                .andExpect(jsonPath("$.principalTopics[0].questionsDone", is(120)))
                .andExpect(jsonPath("$.principalTopics[0].questionsCorrect", is(96)))
                .andExpect(jsonPath("$.principalTopics[0].accuracyPercent", is(80.0)))
                .andExpect(jsonPath("$.principalTopics[0].hasExecutionHistory", is(true)));

        // 6. Create 2 active schedules starting 2026-12-14 (Monday), MON-FRI, with overlapping time window:
        //    Schedule A: 08:00-09:30 (topic1) and 19:00-20:30 (topic2)
        //    Schedule B: 19:30-21:00 (overlaps with Schedule A's 19:00-20:30 slot!)
        String scheduleAPayload = """
                {
                  "planId": "%s",
                  "name": "Turno Principal — Manhã e Noite",
                  "startDate": "2026-12-14",
                  "endDate": "2026-12-28",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "MONDAY", "slots": [
                      { "startTime": "08:00", "endTime": "09:30", "crossesMidnight": false, "topicId": "%1$s_T1" },
                      { "startTime": "19:00", "endTime": "20:30", "crossesMidnight": false, "topicId": "%1$s_T2" }
                    ]},
                    { "dayOfWeek": "TUESDAY", "slots": [
                      { "startTime": "08:00", "endTime": "09:30", "crossesMidnight": false, "topicId": "%1$s_T1" },
                      { "startTime": "19:00", "endTime": "20:30", "crossesMidnight": false, "topicId": "%1$s_T2" }
                    ]},
                    { "dayOfWeek": "WEDNESDAY", "slots": [
                      { "startTime": "08:00", "endTime": "09:30", "crossesMidnight": false, "topicId": "%1$s_T1" },
                      { "startTime": "19:00", "endTime": "20:30", "crossesMidnight": false, "topicId": "%1$s_T2" }
                    ]},
                    { "dayOfWeek": "THURSDAY", "slots": [
                      { "startTime": "08:00", "endTime": "09:30", "crossesMidnight": false, "topicId": "%1$s_T1" },
                      { "startTime": "19:00", "endTime": "20:30", "crossesMidnight": false, "topicId": "%1$s_T2" }
                    ]},
                    { "dayOfWeek": "FRIDAY", "slots": [
                      { "startTime": "08:00", "endTime": "09:30", "crossesMidnight": false, "topicId": "%1$s_T1" },
                      { "startTime": "19:00", "endTime": "20:30", "crossesMidnight": false, "topicId": "%1$s_T2" }
                    ]}
                  ]
                }
                """.formatted(planId)
                .replace(planId + "_T1", topicPrincipal1.toString())
                .replace(planId + "_T2", topicPrincipal2.toString());

        MvcResult schAResult = mockMvc.perform(post("/api/v1/schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(scheduleAPayload))
                .andExpect(status().isCreated())
                .andReturn();
        String scheduleAId = objectMapper.readTree(schAResult.getResponse().getContentAsString())
                .get("id").asText();

        String scheduleBPayload = """
                {
                  "planId": "%s",
                  "name": "Reforço Noturno",
                  "startDate": "2026-12-14",
                  "endDate": "2026-12-28",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "MONDAY", "slots": [{ "startTime": "19:30", "endTime": "21:00", "crossesMidnight": false, "topicId": "%2$s" }] },
                    { "dayOfWeek": "TUESDAY", "slots": [{ "startTime": "19:30", "endTime": "21:00", "crossesMidnight": false, "topicId": "%2$s" }] },
                    { "dayOfWeek": "WEDNESDAY", "slots": [{ "startTime": "19:30", "endTime": "21:00", "crossesMidnight": false, "topicId": "%2$s" }] },
                    { "dayOfWeek": "THURSDAY", "slots": [{ "startTime": "19:30", "endTime": "21:00", "crossesMidnight": false, "topicId": "%2$s" }] },
                    { "dayOfWeek": "FRIDAY", "slots": [{ "startTime": "19:30", "endTime": "21:00", "crossesMidnight": false, "topicId": "%2$s" }] }
                  ]
                }
                """.formatted(planId, topicPrincipal2);

        MvcResult schBResult = mockMvc.perform(post("/api/v1/schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(scheduleBPayload))
                .andExpect(status().isCreated())
                .andReturn();
        String scheduleBId = objectMapper.readTree(schBResult.getResponse().getContentAsString())
                .get("id").asText();

        // 7. Query GET /api/v1/today on Tuesday 2026-12-15:
        //    - Active plan & KPIs in PRINCIPAL
        //    - 3 todaySessions in chronological order: 08:00 (A), 19:00 (A, conflict), 19:30 (B, conflict)
        //    - 3 overdueSessions from Monday 2026-12-14 in chronological order
        //    - recentExecutions populated on topicPrincipal1 (2 logs, newest first: 70 done then 50 done)
        MvcResult todayResult = mockMvc.perform(get("/api/v1/today")
                        .param("planId", planId.toString())
                        .param("referenceDate", "2026-12-15")
                        .param("timezone", "America/Sao_Paulo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.referenceDate", is("2026-12-15")))
                .andExpect(jsonPath("$.timezone", is("America/Sao_Paulo")))
                .andExpect(jsonPath("$.activePlan.id", is(planId.toString())))
                .andExpect(jsonPath("$.kpis.scope", is("PRINCIPAL")))
                .andExpect(jsonPath("$.kpis.questoesRealizadas", is(120)))
                .andExpect(jsonPath("$.kpis.progressoGeralPercent", is(50.0)))
                .andExpect(jsonPath("$.activeSchedules", hasSize(greaterThanOrEqualTo(2))))
                .andExpect(jsonPath("$.overdueSessions", hasSize(greaterThanOrEqualTo(3))))
                .andExpect(jsonPath("$.todaySessions", hasSize(3)))
                .andExpect(jsonPath("$.nextUpcomingSession", notNullValue()))
                .andReturn();

        JsonNode todayJson = objectMapper.readTree(todayResult.getResponse().getContentAsString());
        JsonNode todaySessions = todayJson.get("todaySessions");

        // Verify chronological ordering by plannedStartAt
        OffsetDateTime firstStart = OffsetDateTime.parse(todaySessions.get(0).get("plannedStartAt").asText());
        OffsetDateTime secondStart = OffsetDateTime.parse(todaySessions.get(1).get("plannedStartAt").asText());
        OffsetDateTime thirdStart = OffsetDateTime.parse(todaySessions.get(2).get("plannedStartAt").asText());
        assertThat(firstStart).isBefore(secondStart);
        assertThat(secondStart).isBefore(thirdStart);

        // Verify time conflict flags: 08:00 has no conflict, 19:00 and 19:30 conflict with each other
        assertThat(todaySessions.get(0).get("hasTimeConflict").asBoolean()).isFalse();
        assertThat(todaySessions.get(1).get("hasTimeConflict").asBoolean()).isTrue();
        assertThat(todaySessions.get(2).get("hasTimeConflict").asBoolean()).isTrue();
        assertThat(todaySessions.get(1).get("conflictingSessionIds").toString())
                .contains(todaySessions.get(2).get("id").asText());

        // Verify recentExecutions populated on topicPrincipal1's session (08:00 slot)
        assertThat(todaySessions.get(0).get("topicId").asText()).isEqualTo(topicPrincipal1.toString());
        JsonNode recentExecs = todaySessions.get(0).get("recentExecutions");
        assertThat(recentExecs.size()).isEqualTo(2);
        assertThat(recentExecs.get(0).get("questionsDone").asInt()).isEqualTo(70);
        assertThat(recentExecs.get(1).get("questionsDone").asInt()).isEqualTo(50);

        // 8. Query GET /api/v1/today filtered by scheduleId = scheduleBId & scope = CONSOLIDADO
        mockMvc.perform(get("/api/v1/today")
                        .param("planId", planId.toString())
                        .param("scheduleId", scheduleBId)
                        .param("scope", "CONSOLIDADO")
                        .param("referenceDate", "2026-12-15")
                        .param("timezone", "America/Sao_Paulo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.scope", is("CONSOLIDADO")))
                .andExpect(jsonPath("$.kpis.questoesRealizadas", is(160)))
                .andExpect(jsonPath("$.todaySessions", hasSize(1)))
                .andExpect(jsonPath("$.todaySessions[0].scheduleId", is(scheduleBId)))
                .andExpect(jsonPath("$.overdueSessions", hasSize(1)))
                .andExpect(jsonPath("$.overdueSessions[0].scheduledDate", is("2026-12-14")));

        // 9. Query GET /api/v1/today on a Day Off (Sunday 2026-12-20) -> todaySessions empty, nextUpcomingSession on Monday 2026-12-21
        mockMvc.perform(get("/api/v1/today")
                        .param("planId", planId.toString())
                        .param("scheduleId", scheduleAId)
                        .param("referenceDate", "2026-12-20")
                        .param("timezone", "America/Sao_Paulo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.todaySessions", hasSize(0)))
                .andExpect(jsonPath("$.nextUpcomingSession", notNullValue()))
                .andExpect(jsonPath("$.nextUpcomingSession.scheduledDate", is("2026-12-21")))
                .andExpect(jsonPath("$.nextUpcomingSession.scheduleId", is(scheduleAId)));

        // 10. Validation & 404 checks
        mockMvc.perform(get("/api/v1/plans/{planId}/kpis", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        mockMvc.perform(get("/api/v1/today").param("timezone", "Invalid/Timezone"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void shouldCompleteSessionWithQuestionsTheoryDominatedReprojectionAndValidationGuards() throws Exception {
        // 1. Create plan with 2 PRINCIPAL topics and 1 BAIXO_RISCO topic
        String createPlanPayload = """
                {
                  "title": "TRF — Analista Judiciário",
                  "targetExam": "FCC",
                  "topics": [
                    {
                      "block": "PRINCIPAL",
                      "subject": "Direito Constitucional",
                      "title": "Direitos e Garantias Fundamentais",
                      "priority": "ALTA",
                      "displayOrder": 0,
                      "recommendedAction": "Resolver 30 questões FCC + jurisprudência STF",
                      "questionGoal": 100
                    },
                    {
                      "block": "PRINCIPAL",
                      "subject": "Direito Administrativo",
                      "title": "Licitações e Contratos (Lei 14.133)",
                      "priority": "ALTA",
                      "displayOrder": 1,
                      "recommendedAction": "Ler artigos-chave + 20 questões",
                      "questionGoal": 100
                    },
                    {
                      "block": "BAIXO_RISCO",
                      "subject": "Regimento Interno",
                      "title": "Sessões Administrativas",
                      "priority": "BAIXA",
                      "displayOrder": 0,
                      "recommendedAction": "Consulta pontual de revisão",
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
        UUID topic1Id = UUID.fromString(planJson.get("principalTopics").get(0).get("id").asText());
        UUID topic2Id = UUID.fromString(planJson.get("principalTopics").get(1).get("id").asText());

        // Use a future Monday so reprojection anchor covers all projected sessions deterministically
        LocalDate baseMonday = LocalDate.now().plusDays(7);
        while (baseMonday.getDayOfWeek() != DayOfWeek.MONDAY) {
            baseMonday = baseMonday.plusDays(1);
        }

        // 2. Create active cyclic schedule with fixed weekly slots Mon-Fri 19:00-20:30
        String schedulePayload = """
                {
                  "planId": "%s",
                  "name": "Ciclo Noturno Check-in",
                  "startDate": "%s",
                  "endDate": "%s",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "MONDAY", "slots": [{ "startTime": "19:00", "endTime": "20:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "TUESDAY", "slots": [{ "startTime": "19:00", "endTime": "20:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "WEDNESDAY", "slots": [{ "startTime": "19:00", "endTime": "20:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "THURSDAY", "slots": [{ "startTime": "19:00", "endTime": "20:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "FRIDAY", "slots": [{ "startTime": "19:00", "endTime": "20:30", "crossesMidnight": false, "topicId": "%s" }] }
                  ]
                }
                """.formatted(planId, baseMonday, baseMonday.plusDays(13), topic1Id, topic2Id, topic1Id, topic2Id, topic1Id);

        MvcResult scheduleResult = mockMvc.perform(post("/api/v1/schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(schedulePayload))
                .andExpect(status().isCreated())
                .andReturn();
        UUID scheduleId = UUID.fromString(
                objectMapper.readTree(scheduleResult.getResponse().getContentAsString()).get("id").asText()
        );

        // 3. List projected sessions: Mon=topic1 (s0), Tue=topic2 (s1), Wed=topic1 (s2)
        MvcResult sessionsResult = mockMvc.perform(get("/api/v1/sessions")
                        .param("from", baseMonday.toString())
                        .param("to", baseMonday.plusDays(13).toString())
                        .param("scheduleId", scheduleId.toString()))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode sessionsJson = objectMapper.readTree(sessionsResult.getResponse().getContentAsString());
        assertThat(sessionsJson.size()).isGreaterThanOrEqualTo(6);

        JsonNode s0 = sessionsJson.get(0);
        JsonNode s1 = sessionsJson.get(1);
        JsonNode s2 = sessionsJson.get(2);
        assertThat(s0.get("topicId").asText()).isEqualTo(topic1Id.toString());
        assertThat(s1.get("topicId").asText()).isEqualTo(topic2Id.toString());
        assertThat(s2.get("topicId").asText()).isEqualTo(topic1Id.toString());

        UUID s0Id = UUID.fromString(s0.get("id").asText());
        UUID s1Id = UUID.fromString(s1.get("id").asText());
        UUID s2Id = UUID.fromString(s2.get("id").asText());

        // 4. Validation 400 checks: questionsCorrect > questionsDone, actualEndAt <= actualStartAt, invalid status
        String invalidCorrectExceedsDone = """
                {
                  "actualStartAt": "%s",
                  "actualEndAt": "%s",
                  "questionsDone": 20,
                  "questionsCorrect": 25,
                  "resultingTopicStatus": "EM_ANDAMENTO"
                }
                """.formatted(s0.get("plannedStartAt").asText(), s0.get("plannedEndAt").asText());

        mockMvc.perform(post("/api/v1/sessions/{sessionId}/complete", s0Id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidCorrectExceedsDone))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        String invalidEndNotAfterStart = """
                {
                  "actualStartAt": "%s",
                  "actualEndAt": "%s",
                  "questionsDone": 10,
                  "questionsCorrect": 8,
                  "resultingTopicStatus": "EM_ANDAMENTO"
                }
                """.formatted(s0.get("plannedStartAt").asText(), s0.get("plannedStartAt").asText());

        mockMvc.perform(post("/api/v1/sessions/{sessionId}/complete", s0Id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidEndNotAfterStart))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        String invalidStatusNaoIniciado = """
                {
                  "actualStartAt": "%s",
                  "actualEndAt": "%s",
                  "questionsDone": 10,
                  "questionsCorrect": 8,
                  "resultingTopicStatus": "NAO_INICIADO"
                }
                """.formatted(s0.get("plannedStartAt").asText(), s0.get("plannedEndAt").asText());

        mockMvc.perform(post("/api/v1/sessions/{sessionId}/complete", s0Id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidStatusNaoIniciado))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        // 5. Complete s0 with 30 questions / 24 correct -> NAO_INICIADO -> EM_ANDAMENTO
        String completeS0Payload = """
                {
                  "actualStartAt": "%s",
                  "actualEndAt": "%s",
                  "questionsDone": 30,
                  "questionsCorrect": 24,
                  "resultingTopicStatus": "EM_ANDAMENTO"
                }
                """.formatted(s0.get("plannedStartAt").asText(), s0.get("plannedEndAt").asText());

        mockMvc.perform(post("/api/v1/sessions/{sessionId}/complete", s0Id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeS0Payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executionLog.planId", is(planId.toString())))
                .andExpect(jsonPath("$.executionLog.scheduleId", is(scheduleId.toString())))
                .andExpect(jsonPath("$.executionLog.scheduleName", is("Ciclo Noturno Check-in")))
                .andExpect(jsonPath("$.executionLog.scheduledSessionId", is(s0Id.toString())))
                .andExpect(jsonPath("$.executionLog.topicId", is(topic1Id.toString())))
                .andExpect(jsonPath("$.executionLog.topicSubject", is("Direito Constitucional")))
                .andExpect(jsonPath("$.executionLog.topicTitle", is("Direitos e Garantias Fundamentais")))
                .andExpect(jsonPath("$.executionLog.topicBlock", is("PRINCIPAL")))
                .andExpect(jsonPath("$.executionLog.executionSource", is("SCHEDULED_SESSION")))
                .andExpect(jsonPath("$.executionLog.outcome", is("CONCLUIDO")))
                .andExpect(jsonPath("$.executionLog.questionsDone", is(30)))
                .andExpect(jsonPath("$.executionLog.questionsCorrect", is(24)))
                .andExpect(jsonPath("$.executionLog.rescheduleStrategy", nullValue()))
                .andExpect(jsonPath("$.executionLog.resultingTopicStatus", is("EM_ANDAMENTO")))
                .andExpect(jsonPath("$.updatedTopic.id", is(topic1Id.toString())))
                .andExpect(jsonPath("$.updatedTopic.status", is("EM_ANDAMENTO")))
                .andExpect(jsonPath("$.updatedTopic.questionsDone", is(30)))
                .andExpect(jsonPath("$.updatedTopic.questionsCorrect", is(24)))
                .andExpect(jsonPath("$.updatedTopic.accuracyPercent", is(80.0)))
                .andExpect(jsonPath("$.updatedTopic.hasAnsweredQuestions", is(true)))
                .andExpect(jsonPath("$.updatedTopic.hasExecutionHistory", is(true)))
                .andExpect(jsonPath("$.principalKpis.scope", is("PRINCIPAL")))
                .andExpect(jsonPath("$.principalKpis.metaTotalQuestoes", is(200)))
                .andExpect(jsonPath("$.principalKpis.questoesRealizadas", is(30)))
                .andExpect(jsonPath("$.principalKpis.progressoGeralPercent", is(15.0)))
                .andExpect(jsonPath("$.principalKpis.mediaAcertosPercent", is(80.0)))
                .andExpect(jsonPath("$.principalKpis.hasAnsweredQuestions", is(true)))
                .andExpect(jsonPath("$.consolidatedKpis.scope", is("CONSOLIDADO")))
                .andExpect(jsonPath("$.consolidatedKpis.metaTotalQuestoes", is(250)))
                .andExpect(jsonPath("$.consolidatedKpis.questoesRealizadas", is(30)))
                .andExpect(jsonPath("$.consolidatedKpis.progressoGeralPercent", is(12.0)))
                .andExpect(jsonPath("$.consolidatedKpis.mediaAcertosPercent", is(80.0)));

        // 6. Attempt to complete s0 again -> 409 Conflict
        mockMvc.perform(post("/api/v1/sessions/{sessionId}/complete", s0Id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeS0Payload))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code", is("HISTORICAL_DATA_PROTECTED")));

        // 7. Complete s1 (topic2) with 0 questions / 0 correct (theory/review) -> no division by zero
        String completeS1TheoryPayload = """
                {
                  "actualStartAt": "%s",
                  "actualEndAt": "%s",
                  "questionsDone": 0,
                  "questionsCorrect": 0,
                  "resultingTopicStatus": "EM_ANDAMENTO"
                }
                """.formatted(s1.get("plannedStartAt").asText(), s1.get("plannedEndAt").asText());

        mockMvc.perform(post("/api/v1/sessions/{sessionId}/complete", s1Id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeS1TheoryPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executionLog.questionsDone", is(0)))
                .andExpect(jsonPath("$.executionLog.questionsCorrect", is(0)))
                .andExpect(jsonPath("$.updatedTopic.status", is("EM_ANDAMENTO")))
                .andExpect(jsonPath("$.updatedTopic.questionsDone", is(0)))
                .andExpect(jsonPath("$.updatedTopic.accuracyPercent", is(0.0)))
                .andExpect(jsonPath("$.updatedTopic.hasAnsweredQuestions", is(false)))
                .andExpect(jsonPath("$.updatedTopic.hasExecutionHistory", is(true)))
                .andExpect(jsonPath("$.principalKpis.questoesRealizadas", is(30)))
                .andExpect(jsonPath("$.principalKpis.mediaAcertosPercent", is(80.0)));

        // 8. Complete s2 (topic1) with 0 questions / 0 correct AND status = DOMINADO
        //    -> preserves previous 80.0% accuracy on topic1 and removes topic1 from future PENDENTE projections
        String completeS2DominatedPayload = """
                {
                  "actualStartAt": "%s",
                  "actualEndAt": "%s",
                  "questionsDone": 0,
                  "questionsCorrect": 0,
                  "resultingTopicStatus": "DOMINADO"
                }
                """.formatted(s2.get("plannedStartAt").asText(), s2.get("plannedEndAt").asText());

        mockMvc.perform(post("/api/v1/sessions/{sessionId}/complete", s2Id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeS2DominatedPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updatedTopic.id", is(topic1Id.toString())))
                .andExpect(jsonPath("$.updatedTopic.status", is("DOMINADO")))
                .andExpect(jsonPath("$.updatedTopic.questionsDone", is(30)))
                .andExpect(jsonPath("$.updatedTopic.questionsCorrect", is(24)))
                .andExpect(jsonPath("$.updatedTopic.accuracyPercent", is(80.0)));

        // Verify reprojection: completed sessions stay CONCLUIDO, all future PENDENTE sessions exclude topic1
        MvcResult afterDominatedResult = mockMvc.perform(get("/api/v1/sessions")
                        .param("from", baseMonday.toString())
                        .param("to", baseMonday.plusDays(13).toString())
                        .param("scheduleId", scheduleId.toString()))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode afterDominated = objectMapper.readTree(afterDominatedResult.getResponse().getContentAsString());
        int completedCount = 0;
        int pendingCount = 0;
        for (JsonNode sessionNode : afterDominated) {
            String status = sessionNode.get("status").asText();
            String tId = sessionNode.get("topicId").asText();
            if ("CONCLUIDO".equals(status)) {
                completedCount++;
            } else if ("PENDENTE".equals(status)) {
                pendingCount++;
                assertThat(tId)
                        .as("Tópico DOMINADO não pode aparecer em projeções futuras PENDENTE")
                        .isEqualTo(topic2Id.toString());
            }
        }
        assertThat(completedCount).isEqualTo(3);
        assertThat(pendingCount).isGreaterThan(0);

        // 9. Verify GET /api/v1/today on baseMonday reflects completed session and updated KPIs
        mockMvc.perform(get("/api/v1/today")
                        .param("planId", planId.toString())
                        .param("scheduleId", scheduleId.toString())
                        .param("referenceDate", baseMonday.toString())
                        .param("timezone", "America/Sao_Paulo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.questoesRealizadas", is(30)))
                .andExpect(jsonPath("$.kpis.progressoGeralPercent", is(15.0)))
                .andExpect(jsonPath("$.kpis.mediaAcertosPercent", is(80.0)))
                .andExpect(jsonPath("$.todaySessions[0].id", is(s0Id.toString())))
                .andExpect(jsonPath("$.todaySessions[0].status", is("CONCLUIDO")));

        // 10. Verify 404 Not Found for non-existent session
        mockMvc.perform(post("/api/v1/sessions/{sessionId}/complete", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeS0Payload))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
}

