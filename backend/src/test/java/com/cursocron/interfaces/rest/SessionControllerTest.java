package com.cursocron.interfaces.rest;

import com.cursocron.application.port.CurrentUserIdProvider;
import com.cursocron.application.usecase.CyclicScheduleManagementService;
import com.cursocron.application.usecase.CyclicScheduleManagementService.ScheduledSessionView;
import com.cursocron.application.usecase.SessionExecutionService;
import com.cursocron.domain.exception.DomainValidationException;
import com.cursocron.domain.exception.HistoricalDataProtectedException;
import com.cursocron.domain.model.*;
import com.cursocron.interfaces.rest.dto.UpdateSessionPeriodRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SessionControllerTest {

    @Mock
    private CyclicScheduleManagementService scheduleService;

    @Mock
    private SessionExecutionService sessionExecutionService;

    @Mock
    private CurrentUserIdProvider currentUserIdProvider;

    @InjectMocks
    private SessionController controller;

    @Test
    void updateSessionTime_validPendingSession_returnsUpdatedResponse() {
        UUID sessionId = UUID.randomUUID();
        LocalDate date = LocalDate.of(2026, 12, 17);
        OffsetDateTime start = OffsetDateTime.of(date, LocalTime.of(14, 0), ZoneOffset.ofHours(-3));
        OffsetDateTime end = OffsetDateTime.of(date, LocalTime.of(15, 30), ZoneOffset.ofHours(-3));

        UUID planId = UUID.randomUUID();
        UUID topicId = UUID.randomUUID();
        ScheduledSession session = new ScheduledSession(
                sessionId,
                planId,
                UUID.randomUUID(),
                topicId,
                date,
                0,
                start,
                end,
                1,
                0,
                false,
                null,
                SessionStatus.PENDENTE,
                start,
                start
        );
        StudyTopic topic = new StudyTopic(
                topicId,
                planId,
                ParetoBlock.PRINCIPAL,
                "Matemática",
                "Probabilidade",
                TopicPriority.ALTA,
                1,
                "Resolver questões",
                20,
                TopicStatus.EM_ANDAMENTO,
                false,
                start,
                start
        );
        ScheduledSessionView view = new ScheduledSessionView(
                session,
                "Cronograma",
                topic,
                0,
                0,
                BigDecimal.ZERO,
                false,
                List.of(),
                List.of()
        );

        when(sessionExecutionService.updateSessionTime(any(), eq(sessionId), eq(start), eq(end))).thenReturn(view);

        var response = controller.updateSessionTime(sessionId, new UpdateSessionPeriodRequest(start, end));

        assertEquals(sessionId, response.id());
        assertEquals(start, response.plannedStartAt());
        assertEquals(end, response.plannedEndAt());
        assertEquals(SessionStatus.PENDENTE, response.status());
    }

    @Test
    void updateSessionTime_nonPendingSession_throwsHistoricalDataProtectedException() {
        UUID sessionId = UUID.randomUUID();
        LocalDate date = LocalDate.of(2026, 12, 17);
        OffsetDateTime start = OffsetDateTime.of(date, LocalTime.of(14, 0), ZoneOffset.ofHours(-3));
        OffsetDateTime end = OffsetDateTime.of(date, LocalTime.of(15, 30), ZoneOffset.ofHours(-3));

        when(sessionExecutionService.updateSessionTime(any(), eq(sessionId), eq(start), eq(end)))
                .thenThrow(new HistoricalDataProtectedException("Apenas sessões com status PENDENTE podem ter o horário alterado."));

        assertThrows(
                HistoricalDataProtectedException.class,
                () -> controller.updateSessionTime(sessionId, new UpdateSessionPeriodRequest(start, end))
        );
    }

    @Test
    void updateSessionTime_invalidTimeRange_throwsDomainValidationException() {
        UUID sessionId = UUID.randomUUID();
        LocalDate date = LocalDate.of(2026, 12, 17);
        OffsetDateTime start = OffsetDateTime.of(date, LocalTime.of(16, 0), ZoneOffset.ofHours(-3));
        OffsetDateTime end = OffsetDateTime.of(date, LocalTime.of(15, 0), ZoneOffset.ofHours(-3));

        when(sessionExecutionService.updateSessionTime(any(), eq(sessionId), eq(start), eq(end)))
                .thenThrow(new DomainValidationException("plannedEndAt", "O horário de fim deve ser posterior ao horário de início."));

        assertThrows(
                DomainValidationException.class,
                () -> controller.updateSessionTime(sessionId, new UpdateSessionPeriodRequest(start, end))
        );
    }
}
