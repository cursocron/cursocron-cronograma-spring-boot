package com.cursocron.interfaces.rest;

import com.cursocron.application.port.CurrentUserIdProvider;
import com.cursocron.application.usecase.PlanKpiQueryService;
import com.cursocron.domain.model.ExecutionOutcome;
import com.cursocron.interfaces.rest.dto.ExecutionLogPageResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class HistoryController {

    private final PlanKpiQueryService planKpiQueryService;
    private final CurrentUserIdProvider currentUserIdProvider;

    public HistoryController(
            PlanKpiQueryService planKpiQueryService,
            CurrentUserIdProvider currentUserIdProvider
    ) {
        this.planKpiQueryService = planKpiQueryService;
        this.currentUserIdProvider = currentUserIdProvider;
    }

    @GetMapping("/plans/{planId}/history")
    public ExecutionLogPageResponse getPlanHistory(
            @PathVariable UUID planId,
            @RequestParam(name = "topicId", required = false) UUID topicId,
            @RequestParam(name = "scheduleId", required = false) UUID scheduleId,
            @RequestParam(name = "outcome", required = false) ExecutionOutcome outcome,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "30") int size
    ) {
        return ExecutionLogPageResponse.from(
                planKpiQueryService.findPlanHistory(
                        currentUserIdProvider.getCurrentUserId(),
                        planId,
                        topicId,
                        scheduleId,
                        outcome,
                        page,
                        size
                )
        );
    }
}
