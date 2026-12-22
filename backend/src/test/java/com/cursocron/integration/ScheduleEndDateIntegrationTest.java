package com.cursocron.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class ScheduleEndDateIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("SC-001: GET /sessions e GET /today são somente-leitura e nunca geram ou retornam sessões após endDate até 12 meses à frente")
    void shouldNeverProjectOrReturnSessionsAfterEndDateAcrossTwelveMonthsNavigation() throws Exception {
        PlanFixture fixture = createSamplePlan();

        // Schedule 2026-12-15 .. 2026-12-31, including an overnight slot on Thursday (2026-12-31 is Thursday!)
        String createPayload = """
                {
                  "planId": "%s",
                  "name": "Reta Final Dezembro",
                  "startDate": "2026-12-15",
                  "endDate": "2026-12-31",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "TUESDAY", "slots": [
                      { "startTime": "19:00", "endTime": "20:30", "crossesMidnight": false, "topicId": "%s" }
                    ]},
                    { "dayOfWeek": "THURSDAY", "slots": [
                      { "startTime": "23:00", "endTime": "00:30", "crossesMidnight": true, "topicId": "%s" }
                    ]}
                  ]
                }
                """.formatted(fixture.planId(), fixture.topicAId(), fixture.topicBId());

        MvcResult createRes = mockMvc.perform(post("/api/v1/schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.startDate", is("2026-12-15")))
                .andExpect(jsonPath("$.endDate", is("2026-12-31")))
                .andExpect(jsonPath("$.warnings", empty()))
                .andReturn();

        String scheduleId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asText();

        Integer countAfterCreate = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM scheduled_sessions WHERE schedule_id = ?",
                Integer.class,
                UUID.fromString(scheduleId)
        );
        // Dec 15 (Tue), Dec 17 (Thu), Dec 22 (Tue), Dec 24 (Thu), Dec 29 (Tue), Dec 31 (Thu overnight) = 6 sessions
        assertThat(countAfterCreate).isEqualTo(6);

        // Verify Dec 31 overnight session exists on scheduledDate = 2026-12-31
        mockMvc.perform(get("/api/v1/sessions")
                        .param("from", "2026-12-31")
                        .param("to", "2026-12-31")
                        .param("scheduleId", scheduleId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].scheduledDate", is("2026-12-31")));

        // Navigate 12 months ahead (2027-01-01 .. 2027-12-31) -> MUST return 0 sessions and write 0 rows
        mockMvc.perform(get("/api/v1/sessions")
                        .param("from", "2027-01-01")
                        .param("to", "2027-12-31")
                        .param("scheduleId", scheduleId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // Query GET /today far in the future -> MUST NOT write new sessions
        mockMvc.perform(get("/api/v1/today")
                        .param("planId", fixture.planId())
                        .param("scheduleId", scheduleId)
                        .param("referenceDate", "2027-02-10")
                        .param("timezone", "America/Sao_Paulo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.todaySessions", hasSize(0)));

        Integer countAfterReads = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM scheduled_sessions WHERE schedule_id = ?",
                Integer.class,
                UUID.fromString(scheduleId)
        );
        assertThat(countAfterReads).isEqualTo(countAfterCreate);
    }

    @Test
    @DisplayName("SC-002: Antecipar e estender apenas endDate preserva 100% sessões encerradas e edições manuais de período anteriores")
    void shouldShortenAndExtendEndDatePreservingClosedSessionsAndManualEdits() throws Exception {
        PlanFixture fixture = createSamplePlan();

        String createPayload = """
                {
                  "planId": "%s",
                  "name": "Cronograma Dezembro",
                  "startDate": "2026-12-15",
                  "endDate": "2026-12-31",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "MONDAY", "slots": [{ "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%2$s" }] },
                    { "dayOfWeek": "TUESDAY", "slots": [{ "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%3$s" }] },
                    { "dayOfWeek": "THURSDAY", "slots": [{ "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%2$s" }] }
                  ]
                }
                """.formatted(fixture.planId(), fixture.topicAId(), fixture.topicBId());

        String scheduleId = objectMapper.readTree(mockMvc.perform(post("/api/v1/schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();

        JsonNode allDec = objectMapper.readTree(mockMvc.perform(get("/api/v1/sessions")
                        .param("from", "2026-12-15")
                        .param("to", "2026-12-31")
                        .param("scheduleId", scheduleId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        // Find Dec 21 (Mon - PENDENTE, will manually edit period), Dec 28 (Mon - complete), Dec 29 (Tue - miss KEEP_AS_IS), Dec 31 (Thu - stays PENDENTE)
        JsonNode dec21 = null;
        JsonNode dec28 = null;
        JsonNode dec29 = null;
        for (JsonNode s : allDec) {
            switch (s.get("scheduledDate").asText()) {
                case "2026-12-21" -> dec21 = s;
                case "2026-12-28" -> dec28 = s;
                case "2026-12-29" -> dec29 = s;
            }
        }
        assertThat(dec21).isNotNull();
        assertThat(dec28).isNotNull();
        assertThat(dec29).isNotNull();

        // 1. Manually adjust period of Dec 21 session (+30 min)
        OffsetDateTime customStart = OffsetDateTime.parse(dec21.get("plannedStartAt").asText()).plusMinutes(30);
        OffsetDateTime customEnd = OffsetDateTime.parse(dec21.get("plannedEndAt").asText()).plusMinutes(30);
        mockMvc.perform(patch("/api/v1/sessions/{id}/period", dec21.get("id").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "plannedStartAt": "%s", "plannedEndAt": "%s" }
                                """.formatted(customStart, customEnd)))
                .andExpect(status().isOk());

        // 2. Close Dec 28 as CONCLUIDO and Dec 29 as NAO_CONCLUIDO (KEEP_AS_IS)
        mockMvc.perform(post("/api/v1/sessions/{id}/complete", dec28.get("id").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actualStartAt": "%s",
                                  "actualEndAt": "%s",
                                  "questionsDone": 20,
                                  "questionsCorrect": 18,
                                  "resultingTopicStatus": "EM_ANDAMENTO"
                                }
                                """.formatted(dec28.get("plannedStartAt").asText(), dec28.get("plannedEndAt").asText())))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/sessions/{id}/miss", dec29.get("id").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "strategy": "KEEP_AS_IS", "referenceDate": "2026-12-29" }
                                """))
                .andExpect(status().isOk());

        // 3. Shorten ONLY endDate to 2026-12-24
        String shortenPayload = """
                {
                  "name": "Cronograma Dezembro",
                  "startDate": "2026-12-15",
                  "endDate": "2026-12-24",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "MONDAY", "slots": [{ "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%1$s" }] },
                    { "dayOfWeek": "TUESDAY", "slots": [{ "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%2$s" }] },
                    { "dayOfWeek": "THURSDAY", "slots": [{ "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%1$s" }] }
                  ],
                  "calendarExceptions": [],
                  "referenceDate": "2026-12-15"
                }
                """.formatted(fixture.topicAId(), fixture.topicBId());

        mockMvc.perform(put("/api/v1/schedules/{id}", scheduleId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(shortenPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.endDate", is("2026-12-24")));

        // Verify 25..31/12: Dec 31 PENDENTE was deleted, while Dec 28 CONCLUIDO and Dec 29 NAO_CONCLUIDO remain intact!
        JsonNode lateDecAfterShorten = objectMapper.readTree(mockMvc.perform(get("/api/v1/sessions")
                        .param("from", "2026-12-25")
                        .param("to", "2026-12-31")
                        .param("scheduleId", scheduleId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        assertThat(lateDecAfterShorten).hasSize(2);
        assertThat(lateDecAfterShorten.get(0).get("id").asText()).isEqualTo(dec28.get("id").asText());
        assertThat(lateDecAfterShorten.get(0).get("status").asText()).isEqualTo("CONCLUIDO");
        assertThat(lateDecAfterShorten.get(1).get("id").asText()).isEqualTo(dec29.get("id").asText());
        assertThat(lateDecAfterShorten.get(1).get("status").asText()).isEqualTo("NAO_CONCLUIDO");

        // Verify Dec 21 PENDENTE kept its EXACT ID and custom manually-adjusted start time!
        JsonNode dec21AfterShorten = objectMapper.readTree(mockMvc.perform(get("/api/v1/sessions")
                        .param("from", "2026-12-21")
                        .param("to", "2026-12-21")
                        .param("scheduleId", scheduleId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get(0);
        assertThat(dec21AfterShorten.get("id").asText()).isEqualTo(dec21.get("id").asText());
        assertThat(OffsetDateTime.parse(dec21AfterShorten.get("plannedStartAt").asText())).isEqualTo(customStart);

        // 4. Extend ONLY endDate to 2027-01-31 -> projects (2026-12-24, 2027-01-31] without touching Dec 15..24 or closed sessions
        String extendPayload = shortenPayload.replace("\"2026-12-24\"", "\"2027-01-31\"");
        mockMvc.perform(put("/api/v1/schedules/{id}", scheduleId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(extendPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.endDate", is("2027-01-31")));

        // Dec 21 still untouched
        JsonNode dec21AfterExtend = objectMapper.readTree(mockMvc.perform(get("/api/v1/sessions")
                        .param("from", "2026-12-21")
                        .param("to", "2026-12-21")
                        .param("scheduleId", scheduleId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get(0);
        assertThat(dec21AfterExtend.get("id").asText()).isEqualTo(dec21.get("id").asText());

        // January 2027 now has projected sessions, while February 2027 has 0!
        JsonNode janSessions = objectMapper.readTree(mockMvc.perform(get("/api/v1/sessions")
                        .param("from", "2027-01-01")
                        .param("to", "2027-01-31")
                        .param("scheduleId", scheduleId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(janSessions.size()).isGreaterThan(0);

        mockMvc.perform(get("/api/v1/sessions")
                        .param("from", "2027-02-01")
                        .param("to", "2027-02-28")
                        .param("scheduleId", scheduleId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("US1: Deve emitir warning END_DATE_IN_PAST ao salvar ou reativar cronograma com endDate no passado e limitar reagendamento no limite")
    void shouldEmitEndDateInPastWarningOnSaveAndReactivateAndClampMissStrategies() throws Exception {
        PlanFixture fixture = createSamplePlan();

        // 1. Create schedule 2026-12-14..2026-12-16 (Mon, Tue, Wed)
        String createPayload = """
                {
                  "planId": "%s",
                  "name": "Sprint Curto",
                  "startDate": "2026-12-14",
                  "endDate": "2026-12-16",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "MONDAY", "slots": [{ "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "TUESDAY", "slots": [{ "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%s" }] },
                    { "dayOfWeek": "WEDNESDAY", "slots": [{ "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%2$s" }] }
                  ]
                }
                """.formatted(fixture.planId(), fixture.topicAId(), fixture.topicBId());

        String scheduleId = objectMapper.readTree(mockMvc.perform(post("/api/v1/schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();

        JsonNode initialSessions = objectMapper.readTree(mockMvc.perform(get("/api/v1/sessions")
                        .param("from", "2026-12-14")
                        .param("to", "2026-12-16")
                        .param("scheduleId", scheduleId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andReturn().getResponse().getContentAsString());

        // 2. Miss Monday with REABSORB_CIRCULAR when Tue & Wed are already occupied up to endDate -> noSlotAvailable = true!
        mockMvc.perform(post("/api/v1/sessions/{id}/miss", initialSessions.get(0).get("id").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "strategy": "REABSORB_CIRCULAR", "referenceDate": "2026-12-14" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.noSlotAvailable", is(true)))
                .andExpect(jsonPath("$.unplacedCount", is(0)));

        // 3. Miss Tuesday with PUSH_QUEUE -> pushes Tue into Wed, pushing Wed out past endDate -> unplacedCount = 1!
        mockMvc.perform(post("/api/v1/sessions/{id}/miss", initialSessions.get(1).get("id").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "strategy": "PUSH_QUEUE", "referenceDate": "2026-12-15" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unplacedCount", is(1)))
                .andExpect(jsonPath("$.noSlotAvailable", is(false)));

        // 4. Update schedule with referenceDate = 2026-12-20 (> endDate 2026-12-16) -> warning END_DATE_IN_PAST
        String updatePastEndPayload = """
                {
                  "name": "Sprint Curto Encerrado",
                  "startDate": "2026-12-14",
                  "endDate": "2026-12-16",
                  "timezone": "America/Sao_Paulo",
                  "weekDays": [
                    { "dayOfWeek": "MONDAY", "slots": [{ "startTime": "19:00", "endTime": "20:00", "crossesMidnight": false, "topicId": "%s" }] }
                  ],
                  "calendarExceptions": [],
                  "referenceDate": "2026-12-20"
                }
                """.formatted(fixture.topicAId());

        mockMvc.perform(put("/api/v1/schedules/{id}", scheduleId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatePastEndPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings", contains("END_DATE_IN_PAST")));

        // 5. Pause and reactivate with referenceDate = 2026-12-25 (> endDate) -> warning END_DATE_IN_PAST and 0 new sessions
        mockMvc.perform(patch("/api/v1/schedules/{id}/status", scheduleId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"PAUSADO\", \"referenceDate\": \"2026-12-25\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PAUSADO")));

        mockMvc.perform(patch("/api/v1/schedules/{id}/status", scheduleId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"ATIVO\", \"referenceDate\": \"2026-12-25\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ATIVO")))
                .andExpect(jsonPath("$.warnings", contains("END_DATE_IN_PAST")));

        mockMvc.perform(get("/api/v1/sessions")
                        .param("from", "2026-12-17")
                        .param("to", "2027-03-01")
                        .param("scheduleId", scheduleId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    private record PlanFixture(String planId, String topicAId, String topicBId) {}

    private PlanFixture createSamplePlan() throws Exception {
        String payload = """
                {
                  "title": "Plano US1 Data Fim",
                  "targetExam": "CEBRASPE",
                  "topics": [
                    {
                      "block": "PRINCIPAL",
                      "subject": "Direito Constitucional",
                      "title": "Artigo 5º",
                      "priority": "ALTA",
                      "displayOrder": 0,
                      "recommendedAction": "30 questões",
                      "questionGoal": 100
                    },
                    {
                      "block": "PRINCIPAL",
                      "subject": "Direito Administrativo",
                      "title": "Poderes Administrativos",
                      "priority": "ALTA",
                      "displayOrder": 1,
                      "recommendedAction": "25 questões",
                      "questionGoal": 100
                    }
                  ]
                }
                """;
        MvcResult res = mockMvc.perform(post("/api/v1/plans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode node = objectMapper.readTree(res.getResponse().getContentAsString());
        return new PlanFixture(
                node.get("id").asText(),
                node.get("principalTopics").get(0).get("id").asText(),
                node.get("principalTopics").get(1).get("id").asText()
        );
    }
}
