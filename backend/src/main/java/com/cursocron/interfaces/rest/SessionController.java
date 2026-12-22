package com.cursocron.interfaces.rest;

import com.cursocron.application.port.CurrentUserIdProvider;
import com.cursocron.application.usecase.CyclicScheduleManagementService;
import com.cursocron.application.usecase.SessionExecutionService;
import com.cursocron.application.usecase.SessionExecutionService.CompleteSessionCommand;
import com.cursocron.application.usecase.SessionExecutionService.MissSessionCommand;
import com.cursocron.interfaces.rest.dto.CheckInResultResponse;
import com.cursocron.interfaces.rest.dto.CompleteSessionRequest;
import com.cursocron.interfaces.rest.dto.CreateSessionRequest;
import com.cursocron.interfaces.rest.dto.MissSessionRequest;
import com.cursocron.interfaces.rest.dto.MissSessionResultResponse;
import com.cursocron.interfaces.rest.dto.ReopenSessionRequest;
import com.cursocron.interfaces.rest.dto.ReopenSessionResultResponse;
import com.cursocron.interfaces.rest.dto.ScheduledSessionResponse;
import com.cursocron.interfaces.rest.dto.UpdateSessionPeriodRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/sessions")
public class SessionController {

    private final CyclicScheduleManagementService scheduleService;
    private final SessionExecutionService sessionExecutionService;
    private final CurrentUserIdProvider currentUserIdProvider;

    public SessionController(
            CyclicScheduleManagementService scheduleService,
            SessionExecutionService sessionExecutionService,
            CurrentUserIdProvider currentUserIdProvider
    ) {
        this.scheduleService = scheduleService;
        this.sessionExecutionService = sessionExecutionService;
        this.currentUserIdProvider = currentUserIdProvider;
    }

    @GetMapping
    public List<ScheduledSessionResponse> listSessions(
            @RequestParam(name = "from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "planId", required = false) UUID planId,
            @RequestParam(name = "scheduleId", required = false) UUID scheduleId,
            @RequestParam(name = "includePausedSchedules", defaultValue = "false") boolean includePausedSchedules
    ) {
        return scheduleService.listSessions(
                        currentUserIdProvider.getCurrentUserId(),
                        from,
                        to,
                        planId,
                        scheduleId,
                        includePausedSchedules
                )
                .stream()
                .map(ScheduledSessionResponse::from)
                .toList();
    }

    @PatchMapping("/{sessionId}/period")
    public ScheduledSessionResponse updateSessionPeriod(
            @PathVariable UUID sessionId,
            @Valid @RequestBody UpdateSessionPeriodRequest req
    ) {
        return ScheduledSessionResponse.from(
                scheduleService.updateSessionPeriod(
                        currentUserIdProvider.getCurrentUserId(),
                        sessionId,
                        req.plannedStartAt(),
                        req.plannedEndAt()
                )
        );
    }

    @PostMapping("/{sessionId}/complete")
    public CheckInResultResponse completeSession(
            @PathVariable UUID sessionId,
            @Valid @RequestBody CompleteSessionRequest req
    ) {
        CompleteSessionCommand cmd = new CompleteSessionCommand(
                req.actualStartAt(),
                req.actualEndAt(),
                req.questionsDone(),
                req.questionsCorrect(),
                req.resultingTopicStatus()
        );
        return CheckInResultResponse.from(
                sessionExecutionService.completeSession(currentUserIdProvider.getCurrentUserId(), sessionId, cmd)
        );
    }

    @PostMapping("/{sessionId}/miss")
    public MissSessionResultResponse missSession(
            @PathVariable UUID sessionId,
            @Valid @RequestBody MissSessionRequest req
    ) {
        MissSessionCommand cmd = new MissSessionCommand(
                req.strategy(),
                req.referenceDate(),
                req.plannedStartAt(),
                req.plannedEndAt()
        );
        return MissSessionResultResponse.from(
                sessionExecutionService.missSession(currentUserIdProvider.getCurrentUserId(), sessionId, cmd)
        );
    }

    @PatchMapping("/{sessionId}/time")
    public ScheduledSessionResponse updateSessionTime(
            @PathVariable UUID sessionId,
            @Valid @RequestBody UpdateSessionPeriodRequest req
    ) {
        return ScheduledSessionResponse.from(
                sessionExecutionService.updateSessionTime(
                        currentUserIdProvider.getCurrentUserId(),
                        sessionId,
                        req.plannedStartAt(),
                        req.plannedEndAt()
                )
        );
    }

    @PostMapping("/{sessionId}/reopen")
    public ReopenSessionResultResponse reopenSession(
            @PathVariable UUID sessionId,
            @RequestBody(required = false) ReopenSessionRequest req
    ) {
        LocalDate referenceDate = req != null ? req.referenceDate() : null;
        return ReopenSessionResultResponse.from(
                sessionExecutionService.reopenSession(currentUserIdProvider.getCurrentUserId(), sessionId, referenceDate)
        );
    }

    @PostMapping
    public ScheduledSessionResponse createSession(@Valid @RequestBody CreateSessionRequest req) {
        return ScheduledSessionResponse.from(
                sessionExecutionService.createSession(
                        currentUserIdProvider.getCurrentUserId(),
                        req.scheduleId(),
                        req.topicId(),
                        req.plannedStartAt(),
                        req.plannedEndAt()
                )
        );
    }

    @DeleteMapping("/{sessionId}")
    public ResponseEntity<Void> deleteSession(@PathVariable UUID sessionId) {
        sessionExecutionService.deleteSession(currentUserIdProvider.getCurrentUserId(), sessionId);
        return ResponseEntity.noContent().build();
    }
}

