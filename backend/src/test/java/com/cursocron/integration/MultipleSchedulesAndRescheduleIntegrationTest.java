package com.cursocron.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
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

class MultipleSchedulesAndRescheduleIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("US2: Deve gerir múltiplos cronogramas simultâneos, virada de meia-noite, limite rígido em endDate, edição de período com conflito, proteção 409 e impacto automático de DOMINADO")
    void shouldManageMultipleCyclicSchedulesPeriodConflictsEndDateLimitAndDominatedReprojection() throws Exception {
        // 1. Create a plan with 3 PRINCIPAL topics and 1 BAIXO_RISCO topic
        String createPlanPayload = """
                {
                  "title": "Tribunal Federal — Analista TI",
                  "targetExam": "FCC",
                  "topics": [
                    {
                      "block": "PRINCIPAL",
                      "subject": "Engenharia de Software",
                      "title": "Arquitetura e APIs REST",
                      "priority": "ALTA",
                      "displayOrder": 0,
                      "recommendedAction": "30 questões FCC + resumo de erros",
                      "questionGoal": 120
                    },
                    {
                      "block": "PRINCIPAL",
                      "subject": "Banco de Dados",
                      "title": "SQL Avançado e Índices",
                      "priority": "ALTA",
                      "displayOrder": 1,
                      "recommendedAction": "25 questões SQL + consultas práticas",
                      "questionGoal": 100
                    },
                    {
                      "block": "PRINCIPAL",
                      "subject": "Segurança",
                      "title": "OWASP Top 10",
                      "priority": "MEDIA",
                      "displayOrder": 2,
                      "recommendedAction": "20 questões + checklist",
                      "questionGoal": 80
                    },
                    {
                      "block": "BAIXO_RISCO",
                      "subject": "Atualidades",
                      "title": "Governança Digital",
                      "priority": "BAIXA",
                      "displayOrder": 0,
                      "recommendedAction": "Consulta pontual",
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

        JsonNode planNode = objectMapper.readTree(planResult.getResponse().getContentAsString());
        String planId = planNode.get("id").asText();
        String topicAId = planNode.get("principalTopics").get(0).get("id").asText();
        String topicBId = planNode.get("principalTopics").get(1).get("id").asText();
        String topicCId = planNode.get("principalTopics").get(2).get("id").asText();

        // Use a future Monday anchor so all projected dates are >= LocalDate.now()
        LocalDate baseMonday = LocalDate.now().plusDays(14);
        while (baseMonday.getDayOfWeek().getValue() != 1) {
            baseMonday = baseMonday.plusDays(1);
        }
        LocalDate blockedWednesday = baseMonday.plusDays(2);

        // 2. Create Schedule 1 ("Turno Manhã") with endDate = baseMonday + 13 days and BLOCKED Wednesday
        LocalDate endDate = baseMonday.plusDays(13);
        String morningSchedulePayload = """
                {
                  "planId": "%s",
                  "name": "Turno Manhã — Núcleo 80/20",
                  "startDate": "%s",
                  "endDate": "%s",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "MONDAY", "slots": [{ "startTime": "07:00", "endTime": "08:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "TUESDAY", "slots": [{ "startTime": "07:00", "endTime": "08:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "WEDNESDAY", "slots": [{ "startTime": "07:00", "endTime": "08:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "THURSDAY", "slots": [{ "startTime": "07:00", "endTime": "08:30", "crossesMidnight": false, "topicId": "%4$s" }] },
                    { "dayOfWeek": "FRIDAY", "slots": [{ "startTime": "07:00", "endTime": "08:30", "crossesMidnight": false, "topicId": "%5$s" }] }
                  ],
                  "calendarExceptions": [
                    { "exceptionDate": "%s", "exceptionType": "BLOCKED", "reason": "Consulta médica" }
                  ]
                }
                """.formatted(planId, baseMonday, endDate, topicAId, topicBId, topicCId, blockedWednesday);

        MvcResult morningRes = mockMvc.perform(post("/api/v1/schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(morningSchedulePayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name", is("Turno Manhã — Núcleo 80/20")))
                .andExpect(jsonPath("$.status", is("ATIVO")))
                .andExpect(jsonPath("$.endDate", is(endDate.toString())))
                .andExpect(jsonPath("$.weeklySlotsCount", is(5)))
                .andExpect(jsonPath("$.weekDays", hasSize(5)))
                .andExpect(jsonPath("$.calendarExceptions", hasSize(1)))
                .andReturn();

        String morningScheduleId = objectMapper.readTree(morningRes.getResponse().getContentAsString())
                .get("id").asText();

        // 3. Create Schedule 2 ("Turno Madrugada") simultaneously on same plan with crossesMidnight = true (23:00-00:30)
        String nightSchedulePayload = """
                {
                  "planId": "%s",
                  "name": "Turno Noite — Revisão Cruzando Meia-Noite",
                  "startDate": "%s",
                  "endDate": "%s",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "MONDAY", "slots": [{ "startTime": "23:00", "endTime": "00:30", "crossesMidnight": true, "topicId": "%s" }] },
                    { "dayOfWeek": "WEDNESDAY", "slots": [{ "startTime": "23:00", "endTime": "00:30", "crossesMidnight": true, "topicId": "%s" }] },
                    { "dayOfWeek": "FRIDAY", "slots": [{ "startTime": "23:00", "endTime": "00:30", "crossesMidnight": true, "topicId": "%4$s" }] }
                  ]
                }
                """.formatted(planId, baseMonday, endDate, topicBId, topicCId);

        MvcResult nightRes = mockMvc.perform(post("/api/v1/schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(nightSchedulePayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.weekDays[0].slots[0].crossesMidnight", is(true)))
                .andReturn();

        String nightScheduleId = objectMapper.readTree(nightRes.getResponse().getContentAsString())
                .get("id").asText();

        // 4. GET /schedules lists both simultaneous schedules
        mockMvc.perform(get("/api/v1/schedules").param("planId", planId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        // 5. GET /sessions for first week verifies BLOCKED exception on morning & crossesMidnight on night
        MvcResult firstWeekRes = mockMvc.perform(get("/api/v1/sessions")
                        .param("from", baseMonday.toString())
                        .param("to", baseMonday.plusDays(6).toString())
                        .param("planId", planId))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode firstWeekSessions = objectMapper.readTree(firstWeekRes.getResponse().getContentAsString());
        List<JsonNode> morningFirstWeek = new ArrayList<>();
        List<JsonNode> nightFirstWeek = new ArrayList<>();
        for (JsonNode s : firstWeekSessions) {
            if (morningScheduleId.equals(s.get("scheduleId").asText())) {
                morningFirstWeek.add(s);
            } else if (nightScheduleId.equals(s.get("scheduleId").asText())) {
                nightFirstWeek.add(s);
            }
        }
        // Morning has Mon, Tue, Thu, Fri (Wed is BLOCKED) -> 4 sessions
        assertThat(morningFirstWeek).hasSize(4);
        assertThat(morningFirstWeek)
                .noneMatch(s -> blockedWednesday.toString().equals(s.get("scheduledDate").asText()));
        // Night has Mon, Wed, Fri -> 3 sessions, each crossing midnight (end > start, next calendar day in America/Sao_Paulo)
        assertThat(nightFirstWeek).hasSize(3);
        java.time.ZoneId saoPaulo = java.time.ZoneId.of("America/Sao_Paulo");
        OffsetDateTime nightStart = OffsetDateTime.parse(nightFirstWeek.getFirst().get("plannedStartAt").asText());
        OffsetDateTime nightEnd = OffsetDateTime.parse(nightFirstWeek.getFirst().get("plannedEndAt").asText());
        assertThat(nightEnd).isAfter(nightStart);
        assertThat(nightStart.atZoneSameInstant(saoPaulo).toLocalDate()).isEqualTo(baseMonday);
        assertThat(nightEnd.atZoneSameInstant(saoPaulo).toLocalDate()).isEqualTo(baseMonday.plusDays(1));

        // 6. Hard endDate boundary: query day +28..+35 (beyond endDate) -> MUST NOT lazy-extend (0 sessions)
        LocalDate farFrom = baseMonday.plusDays(28);
        LocalDate farTo = baseMonday.plusDays(35);
        mockMvc.perform(get("/api/v1/sessions")
                        .param("from", farFrom.toString())
                        .param("to", farTo.toString())
                        .param("scheduleId", morningScheduleId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // 7. PATCH /sessions/{id}/period: invalid end <= start returns 400 ProblemDetail
        String morningMonSessionId = morningFirstWeek.getFirst().get("id").asText();
        String nightMonSessionId = nightFirstWeek.getFirst().get("id").asText();
        String morningMonStart = morningFirstWeek.getFirst().get("plannedStartAt").asText();

        String invalidPeriodPayload = """
                {
                  "plannedStartAt": "%s",
                  "plannedEndAt": "%s"
                }
                """.formatted(morningMonStart, morningMonStart);

        mockMvc.perform(patch("/api/v1/sessions/{sessionId}/period", morningMonSessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPeriodPayload))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        // 8. PATCH /sessions/{id}/period: move nightMon session to overlap morningMon (07:30-09:00) -> hasTimeConflict=true without losing events
        OffsetDateTime morningStartDt = OffsetDateTime.parse(morningMonStart);
        OffsetDateTime overlappingStart = morningStartDt.plusMinutes(30);
        OffsetDateTime overlappingEnd = morningStartDt.plusMinutes(120);

        String conflictPeriodPayload = """
                {
                  "plannedStartAt": "%s",
                  "plannedEndAt": "%s"
                }
                """.formatted(overlappingStart, overlappingEnd);

        mockMvc.perform(patch("/api/v1/sessions/{sessionId}/period", nightMonSessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conflictPeriodPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasTimeConflict", is(true)))
                .andExpect(jsonPath("$.conflictingSessionIds[0]", is(morningMonSessionId)));

        // Verify GET /sessions also flags BOTH sessions with hasTimeConflict=true and preserves both
        MvcResult conflictDayRes = mockMvc.perform(get("/api/v1/sessions")
                        .param("from", baseMonday.toString())
                        .param("to", baseMonday.toString())
                        .param("planId", planId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andReturn();

        JsonNode conflictDaySessions = objectMapper.readTree(conflictDayRes.getResponse().getContentAsString());
        assertThat(conflictDaySessions.get(0).get("hasTimeConflict").asBoolean()).isTrue();
        assertThat(conflictDaySessions.get(1).get("hasTimeConflict").asBoolean()).isTrue();

        // 9. PUT /schedules/{id}: reorder morning weekday topics and verify ONLY morning future PENDENTE changes (night untouched)
        String updateMorningPayload = """
                {
                  "name": "Turno Manhã — Reordenado",
                  "startDate": "%s",
                  "endDate": "%s",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "MONDAY", "slots": [{ "startTime": "07:00", "endTime": "08:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "TUESDAY", "slots": [{ "startTime": "07:00", "endTime": "08:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "WEDNESDAY", "slots": [{ "startTime": "07:00", "endTime": "08:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "THURSDAY", "slots": [{ "startTime": "07:00", "endTime": "08:30", "crossesMidnight": false, "topicId": "%4$s" }] },
                    { "dayOfWeek": "FRIDAY", "slots": [{ "startTime": "07:00", "endTime": "08:30", "crossesMidnight": false, "topicId": "%5$s" }] }
                  ],
                  "calendarExceptions": [],
                  "referenceDate": "%1$s"
                }
                """.formatted(baseMonday, endDate, topicCId, topicBId, topicAId);

        mockMvc.perform(put("/api/v1/schedules/{scheduleId}", morningScheduleId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateMorningPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", is("Turno Manhã — Reordenado")))
                .andExpect(jsonPath("$.weekDays[0].slots[0].topic.id", is(topicCId)));

        mockMvc.perform(get("/api/v1/sessions")
                        .param("from", baseMonday.toString())
                        .param("to", baseMonday.toString())
                        .param("scheduleId", morningScheduleId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].topicId", is(topicCId)));

        // Night schedule session on baseMonday is still intact with its manually edited start time
        mockMvc.perform(get("/api/v1/sessions")
                        .param("from", baseMonday.toString())
                        .param("to", baseMonday.toString())
                        .param("scheduleId", nightScheduleId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id", is(nightMonSessionId)));

        // 10. Impact of marking topicC as DOMINADO via PUT /topics/{topicId} -> auto-removed from future projections!
        String dominateTopicCPayload = """
                {
                  "block": "PRINCIPAL",
                  "subject": "Segurança",
                  "title": "OWASP Top 10",
                  "priority": "MEDIA",
                  "displayOrder": 2,
                  "recommendedAction": "20 questões + checklist",
                  "questionGoal": 80,
                  "status": "DOMINADO"
                }
                """;

        mockMvc.perform(put("/api/v1/topics/{topicId}", topicCId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(dominateTopicCPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("DOMINADO")));

        MvcResult afterDominatedRes = mockMvc.perform(get("/api/v1/sessions")
                        .param("from", baseMonday.toString())
                        .param("to", baseMonday.plusDays(10).toString())
                        .param("planId", planId))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode afterDominatedSessions = objectMapper.readTree(afterDominatedRes.getResponse().getContentAsString());
        assertThat(afterDominatedSessions.size()).isGreaterThan(0);
        for (JsonNode s : afterDominatedSessions) {
            assertThat(s.get("topicId").asText()).isNotEqualTo(topicCId);
        }

        // Verify GET /schedules/{id} reflects eligibleForProjection=false on Monday's topicC slot
        mockMvc.perform(get("/api/v1/schedules/{scheduleId}", morningScheduleId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.weeklySlotsCount", is(5)))
                .andExpect(jsonPath("$.weekDays[0].slots[0].topic.eligibleForProjection", is(false)));

        // 11. PATCH /schedules/{id}/status -> PAUSADO hides pending sessions by default, visible when includePausedSchedules=true
        mockMvc.perform(patch("/api/v1/schedules/{scheduleId}/status", nightScheduleId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"PAUSADO\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PAUSADO")));

        mockMvc.perform(get("/api/v1/sessions")
                        .param("from", baseMonday.toString())
                        .param("to", baseMonday.plusDays(6).toString())
                        .param("scheduleId", nightScheduleId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        mockMvc.perform(get("/api/v1/sessions")
                        .param("from", baseMonday.toString())
                        .param("to", baseMonday.plusDays(6).toString())
                        .param("scheduleId", nightScheduleId)
                        .param("includePausedSchedules", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", greaterThanOrEqualTo(1)));

        // 12. DELETE /schedules/{id} without history succeeds (204 No Content)
        mockMvc.perform(delete("/api/v1/schedules/{scheduleId}", nightScheduleId))
                .andExpect(status().isNoContent());

        // 13. Historical protection (409 Conflict) on DELETE /schedules/{id} and PATCH /sessions/{id}/period for terminal session
        MvcResult morningSessionLookup = mockMvc.perform(get("/api/v1/sessions")
                        .param("from", baseMonday.toString())
                        .param("to", baseMonday.plusDays(6).toString())
                        .param("scheduleId", morningScheduleId))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode morningFirstSession = objectMapper.readTree(morningSessionLookup.getResponse().getContentAsString()).get(0);
        UUID closedSessionId = UUID.fromString(morningFirstSession.get("id").asText());
        UUID closedTopicId = UUID.fromString(morningFirstSession.get("topicId").asText());
        Instant now = Instant.now();

        jdbcTemplate.update(
                "UPDATE scheduled_sessions SET status = 'CONCLUIDO' WHERE id = ?",
                closedSessionId
        );
        jdbcTemplate.update(
                """
                INSERT INTO study_execution_logs (
                    id, plan_id, schedule_id, scheduled_session_id, topic_id,
                    topic_subject_snapshot, topic_title_snapshot, topic_block_snapshot,
                    schedule_name_snapshot, execution_source,
                    planned_start_at, planned_end_at, actual_start_at, actual_end_at,
                    recorded_at, outcome, questions_done, questions_correct,
                    reschedule_strategy, resulting_topic_status
                ) VALUES (?, ?, ?, ?, ?, ?, ?, 'PRINCIPAL', ?, 'SCHEDULED_SESSION', ?, ?, ?, ?, ?, 'CONCLUIDO', 25, 20, NULL, 'EM_ANDAMENTO')
                """,
                UUID.randomUUID(),
                UUID.fromString(planId),
                UUID.fromString(morningScheduleId),
                closedSessionId,
                closedTopicId,
                "Banco de Dados",
                "SQL Avançado e Índices",
                "Turno Manhã — Reordenado",
                Timestamp.from(now.minusSeconds(3600)),
                Timestamp.from(now),
                Timestamp.from(now.minusSeconds(3600)),
                Timestamp.from(now),
                Timestamp.from(now)
        );

        // Editing period of terminal session -> 409 Conflict
        mockMvc.perform(patch("/api/v1/sessions/{sessionId}/period", closedSessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "plannedStartAt": "2026-12-20T09:00:00-03:00",
                                  "plannedEndAt": "2026-12-20T10:00:00-03:00"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code", is("HISTORICAL_DATA_PROTECTED")));

        // Deleting schedule with execution history -> 409 Conflict
        mockMvc.perform(delete("/api/v1/schedules/{scheduleId}", morningScheduleId))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code", is("HISTORICAL_DATA_PROTECTED")));

        // Archiving schedule removes future PENDENTE sessions while preserving CONCLUIDO session
        mockMvc.perform(patch("/api/v1/schedules/{scheduleId}/status", morningScheduleId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"ARQUIVADO\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ARQUIVADO")));

        Integer remainingPending = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM scheduled_sessions WHERE schedule_id = ? AND status = 'PENDENTE'",
                Integer.class,
                UUID.fromString(morningScheduleId)
        );
        Integer remainingCompleted = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM scheduled_sessions WHERE schedule_id = ? AND status = 'CONCLUIDO'",
                Integer.class,
                UUID.fromString(morningScheduleId)
        );
        assertThat(remainingPending).isEqualTo(0);
        assertThat(remainingCompleted).isEqualTo(1);
    }

    @Test
    @DisplayName("US5: Deve aplicar PUSH_QUEUE, REABSORB_CIRCULAR e KEEP_AS_IS via POST /sessions/{id}/miss com log imutável, isolamento entre cronogramas e proteção 409")
    void shouldApplyAllThreeMissedSessionStrategiesWithImmutableHistoryAndScheduleIsolation() throws Exception {
        // 1. Create a plan with 3 PRINCIPAL topics (A, B, C)
        String createPlanPayload = """
                {
                  "title": "Concurso Auditor — Resiliência US5",
                  "targetExam": "CEBRASPE",
                  "topics": [
                    {
                      "block": "PRINCIPAL",
                      "subject": "Direito Administrativo",
                      "title": "Atos Administrativos",
                      "priority": "ALTA",
                      "displayOrder": 0,
                      "recommendedAction": "30 questões CEBRASPE",
                      "questionGoal": 100
                    },
                    {
                      "block": "PRINCIPAL",
                      "subject": "Direito Constitucional",
                      "title": "Controle de Constitucionalidade",
                      "priority": "ALTA",
                      "displayOrder": 1,
                      "recommendedAction": "25 questões STF",
                      "questionGoal": 100
                    },
                    {
                      "block": "PRINCIPAL",
                      "subject": "Português",
                      "title": "Reescritura de Frases",
                      "priority": "MEDIA",
                      "displayOrder": 2,
                      "recommendedAction": "20 questões comentadas",
                      "questionGoal": 80
                    }
                  ]
                }
                """;

        MvcResult planRes = mockMvc.perform(post("/api/v1/plans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPlanPayload))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode planNode = objectMapper.readTree(planRes.getResponse().getContentAsString());
        String planId = planNode.get("id").asText();
        String topicAId = planNode.get("principalTopics").get(0).get("id").asText();
        String topicBId = planNode.get("principalTopics").get(1).get("id").asText();
        String topicCId = planNode.get("principalTopics").get(2).get("id").asText();

        LocalDate baseMonday = LocalDate.now().plusDays(28);
        while (baseMonday.getDayOfWeek().getValue() != 1) {
            baseMonday = baseMonday.plusDays(1);
        }
        LocalDate tue = baseMonday.plusDays(1);
        LocalDate wed = baseMonday.plusDays(2);
        LocalDate thu = baseMonday.plusDays(3);
        LocalDate fri = baseMonday.plusDays(4);
        LocalDate nextMon = baseMonday.plusDays(7);
        LocalDate satExtra = baseMonday.plusDays(5);
        LocalDate endDate = baseMonday.plusDays(13);

        // 2. Create TWO active schedules on the same plan (Schedule 1 = target, Schedule 2 = control/isolation)
        String schedule1Payload = """
                {
                  "planId": "%s",
                  "name": "Turno Manhã — Principal",
                  "startDate": "%s",
                  "endDate": "%s",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "MONDAY", "slots": [{ "startTime": "08:00", "endTime": "09:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "TUESDAY", "slots": [{ "startTime": "08:00", "endTime": "09:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "WEDNESDAY", "slots": [{ "startTime": "08:00", "endTime": "09:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "THURSDAY", "slots": [{ "startTime": "08:00", "endTime": "09:30", "crossesMidnight": false, "topicId": "%4$s" }] },
                    { "dayOfWeek": "FRIDAY", "slots": [{ "startTime": "08:00", "endTime": "09:30", "crossesMidnight": false, "topicId": "%5$s" }] }
                  ]
                }
                """.formatted(planId, baseMonday, endDate, topicAId, topicBId, topicCId);

        MvcResult sch1Res = mockMvc.perform(post("/api/v1/schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(schedule1Payload))
                .andExpect(status().isCreated())
                .andReturn();
        String schedule1Id = objectMapper.readTree(sch1Res.getResponse().getContentAsString()).get("id").asText();

        String schedule2Payload = """
                {
                  "planId": "%s",
                  "name": "Turno Noite — Isolado",
                  "startDate": "%s",
                  "endDate": "%s",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "MONDAY", "slots": [{ "startTime": "20:00", "endTime": "21:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "WEDNESDAY", "slots": [{ "startTime": "20:00", "endTime": "21:30", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "FRIDAY", "slots": [{ "startTime": "20:00", "endTime": "21:30", "crossesMidnight": false, "topicId": "%4$s" }] }
                  ]
                }
                """.formatted(planId, baseMonday, endDate, topicBId, topicCId);

        MvcResult sch2Res = mockMvc.perform(post("/api/v1/schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(schedule2Payload))
                .andExpect(status().isCreated())
                .andReturn();
        String schedule2Id = objectMapper.readTree(sch2Res.getResponse().getContentAsString()).get("id").asText();

        // Snapshot Schedule 2 sessions before any /miss operation to prove 100% isolation
        JsonNode schedule2Before = objectMapper.readTree(mockMvc.perform(get("/api/v1/sessions")
                        .param("from", baseMonday.toString())
                        .param("to", baseMonday.plusDays(14).toString())
                        .param("scheduleId", schedule2Id))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());

        // Load Schedule 1 initial sessions:
        // Round 1: Mon(A), Tue(B), Wed(C) | Round 2: Thu(A), Fri(B), NextMon(C) | Round 3: NextTue(A), NextWed(B)...
        JsonNode initialSch1 = objectMapper.readTree(mockMvc.perform(get("/api/v1/sessions")
                        .param("from", baseMonday.toString())
                        .param("to", baseMonday.plusDays(14).toString())
                        .param("scheduleId", schedule1Id))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());

        String monSessionId = initialSch1.get(0).get("id").asText();
        String monStart = initialSch1.get(0).get("plannedStartAt").asText();
        String monEnd = initialSch1.get(0).get("plannedEndAt").asText();
        String tueSessionId = initialSch1.get(1).get("id").asText();

        // 3. Complete Monday (Topic A) via real check-in to establish immutable historical record
        mockMvc.perform(post("/api/v1/sessions/{sessionId}/complete", monSessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actualStartAt": "%s",
                                  "actualEndAt": "%s",
                                  "questionsDone": 20,
                                  "questionsCorrect": 16,
                                  "resultingTopicStatus": "EM_ANDAMENTO"
                                }
                                """.formatted(monStart, monEnd)))
                .andExpect(status().isOk());

        // Validation check: missing strategy returns 400 ProblemDetail
        mockMvc.perform(post("/api/v1/sessions/{sessionId}/miss", tueSessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        // 4. STRATEGY 1 — PUSH_QUEUE on Tuesday (Topic B, R1)
        // Expected: Tue(B) closed as NAO_CONCLUIDO; Wed becomes B, Thu becomes C, Fri becomes A...
        MvcResult pushRes = mockMvc.perform(post("/api/v1/sessions/{sessionId}/miss", tueSessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "strategy": "PUSH_QUEUE",
                                  "referenceDate": "%s"
                                }
                                """.formatted(tue)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategyApplied", is("PUSH_QUEUE")))
                .andExpect(jsonPath("$.affectedScheduleId", is(schedule1Id)))
                .andExpect(jsonPath("$.executionLog.outcome", is("NAO_CONCLUIDO")))
                .andExpect(jsonPath("$.executionLog.rescheduleStrategy", is("PUSH_QUEUE")))
                .andExpect(jsonPath("$.executionLog.questionsDone", is(0)))
                .andExpect(jsonPath("$.executionLog.questionsCorrect", is(0)))
                .andExpect(jsonPath("$.executionLog.scheduledSessionId", is(tueSessionId)))
                .andReturn();

        JsonNode pushBody = objectMapper.readTree(pushRes.getResponse().getContentAsString());
        JsonNode afterPushPending = pushBody.get("rescheduledSessions");
        assertThat(afterPushPending.get(0).get("scheduledDate").asText()).isEqualTo(wed.toString());
        assertThat(afterPushPending.get(0).get("topicId").asText()).isEqualTo(topicBId);
        assertThat(afterPushPending.get(1).get("scheduledDate").asText()).isEqualTo(thu.toString());
        assertThat(afterPushPending.get(1).get("topicId").asText()).isEqualTo(topicCId);
        assertThat(afterPushPending.get(2).get("scheduledDate").asText()).isEqualTo(fri.toString());
        assertThat(afterPushPending.get(2).get("topicId").asText()).isEqualTo(topicAId);

        // 5. Protection 409 Conflict when calling /miss on an already closed session (both CONCLUIDO and NAO_CONCLUIDO)
        mockMvc.perform(post("/api/v1/sessions/{sessionId}/miss", monSessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"strategy\": \"KEEP_AS_IS\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code", is("HISTORICAL_DATA_PROTECTED")));

        mockMvc.perform(post("/api/v1/sessions/{sessionId}/miss", tueSessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"strategy\": \"KEEP_AS_IS\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code", is("HISTORICAL_DATA_PROTECTED")));

        // 6. STRATEGY 2 — REABSORB_CIRCULAR on Wednesday (Topic B)
        // First, open an extra AVAILABLE slot on Saturday (borrowing MONDAY's slot window) via SQL so existing session IDs remain untouched,
        // creating a free model slot on satExtra!
        jdbcTemplate.update(
                """
                INSERT INTO schedule_calendar_exceptions (id, schedule_id, exception_date, exception_type, reason, source_day_of_week)
                VALUES (?, ?, ?, 'AVAILABLE', 'Sábado extra', 1)
                """,
                UUID.randomUUID(),
                UUID.fromString(schedule1Id),
                java.sql.Date.valueOf(satExtra)
        );

        String wedSessionId = afterPushPending.get(0).get("id").asText();
        String thuSessionIdBeforeReabsorb = afterPushPending.get(1).get("id").asText();
        String friSessionIdBeforeReabsorb = afterPushPending.get(2).get("id").asText();

        MvcResult reabsorbRes = mockMvc.perform(post("/api/v1/sessions/{sessionId}/miss", wedSessionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "strategy": "REABSORB_CIRCULAR",
                                  "referenceDate": "%s"
                                }
                                """.formatted(wed)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategyApplied", is("REABSORB_CIRCULAR")))
                .andExpect(jsonPath("$.noSlotAvailable", is(false)))
                .andExpect(jsonPath("$.executionLog.outcome", is("NAO_CONCLUIDO")))
                .andExpect(jsonPath("$.executionLog.rescheduleStrategy", is("REABSORB_CIRCULAR")))
                .andReturn();

        JsonNode afterReabsorbPending = objectMapper.readTree(reabsorbRes.getResponse().getContentAsString())
                .get("rescheduledSessions");
        // Thu(C) and Fri(A) preserved with identical IDs & dates (zero domino effect!)
        assertThat(afterReabsorbPending.get(0).get("id").asText()).isEqualTo(thuSessionIdBeforeReabsorb);
        assertThat(afterReabsorbPending.get(0).get("scheduledDate").asText()).isEqualTo(thu.toString());
        assertThat(afterReabsorbPending.get(0).get("topicId").asText()).isEqualTo(topicCId);
        assertThat(afterReabsorbPending.get(1).get("id").asText()).isEqualTo(friSessionIdBeforeReabsorb);
        assertThat(afterReabsorbPending.get(1).get("scheduledDate").asText()).isEqualTo(fri.toString());
        assertThat(afterReabsorbPending.get(1).get("topicId").asText()).isEqualTo(topicAId);
        // Sat extra gets reabsorbed Topic B
        assertThat(afterReabsorbPending.get(2).get("scheduledDate").asText()).isEqualTo(satExtra.toString());
        assertThat(afterReabsorbPending.get(2).get("topicId").asText()).isEqualTo(topicBId);
        assertThat(afterReabsorbPending.get(2).get("isReabsorbed").asBoolean()).isTrue();

        // 7. STRATEGY 3 — KEEP_AS_IS on Thursday (Topic C)
        // Expected: Thu(C) closed as NAO_CONCLUIDO, and Fri + Sat(reabsorbed B) + NextMon remain 100% identical in ID and date!
        String satReabsorbedIdBeforeKeep = afterReabsorbPending.get(2).get("id").asText();
        String nextMonIdBeforeKeep = afterReabsorbPending.get(3).get("id").asText();

        MvcResult keepRes = mockMvc.perform(post("/api/v1/sessions/{sessionId}/miss", thuSessionIdBeforeReabsorb)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "strategy": "KEEP_AS_IS",
                                  "referenceDate": "%s"
                                }
                                """.formatted(thu)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategyApplied", is("KEEP_AS_IS")))
                .andExpect(jsonPath("$.executionLog.outcome", is("NAO_CONCLUIDO")))
                .andExpect(jsonPath("$.executionLog.rescheduleStrategy", is("KEEP_AS_IS")))
                .andReturn();

        JsonNode afterKeepPending = objectMapper.readTree(keepRes.getResponse().getContentAsString())
                .get("rescheduledSessions");
        assertThat(afterKeepPending.get(0).get("id").asText()).isEqualTo(friSessionIdBeforeReabsorb);
        assertThat(afterKeepPending.get(0).get("scheduledDate").asText()).isEqualTo(fri.toString());
        assertThat(afterKeepPending.get(1).get("id").asText()).isEqualTo(satReabsorbedIdBeforeKeep);
        assertThat(afterKeepPending.get(1).get("scheduledDate").asText()).isEqualTo(satExtra.toString());
        assertThat(afterKeepPending.get(2).get("id").asText()).isEqualTo(nextMonIdBeforeKeep);
        assertThat(afterKeepPending.get(2).get("scheduledDate").asText()).isEqualTo(nextMon.toString());

        // 8. Verify 100% immutable history in PostgreSQL (1 CONCLUIDO + 3 NAO_CONCLUIDO = 4 append-only logs)
        Integer totalLogs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM study_execution_logs WHERE plan_id = ?",
                Integer.class,
                UUID.fromString(planId)
        );
        Integer completedLogs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM study_execution_logs WHERE plan_id = ? AND outcome = 'CONCLUIDO' AND questions_done = 20 AND questions_correct = 16",
                Integer.class,
                UUID.fromString(planId)
        );
        Integer missedLogs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM study_execution_logs WHERE plan_id = ? AND outcome = 'NAO_CONCLUIDO' AND questions_done = 0 AND questions_correct = 0",
                Integer.class,
                UUID.fromString(planId)
        );
        assertThat(totalLogs).isEqualTo(4);
        assertThat(completedLogs).isEqualTo(1);
        assertThat(missedLogs).isEqualTo(3);

        // 9. Verify 100% isolation of Schedule 2 (every session keeps exact same id, topic, date, period, round, status)
        JsonNode schedule2After = objectMapper.readTree(mockMvc.perform(get("/api/v1/sessions")
                        .param("from", baseMonday.toString())
                        .param("to", baseMonday.plusDays(14).toString())
                        .param("scheduleId", schedule2Id))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
        assertThat(schedule2After.size()).isEqualTo(schedule2Before.size());
        for (int i = 0; i < schedule2Before.size(); i++) {
            JsonNode before = schedule2Before.get(i);
            JsonNode after = schedule2After.get(i);
            assertThat(after.get("id").asText()).isEqualTo(before.get("id").asText());
            assertThat(after.get("topicId").asText()).isEqualTo(before.get("topicId").asText());
            assertThat(after.get("scheduledDate").asText()).isEqualTo(before.get("scheduledDate").asText());
            assertThat(after.get("plannedStartAt").asText()).isEqualTo(before.get("plannedStartAt").asText());
            assertThat(after.get("plannedEndAt").asText()).isEqualTo(before.get("plannedEndAt").asText());
            assertThat(after.get("cycleRound").asInt()).isEqualTo(before.get("cycleRound").asInt());
            assertThat(after.get("status").asText()).isEqualTo(before.get("status").asText());
        }
    }
}
