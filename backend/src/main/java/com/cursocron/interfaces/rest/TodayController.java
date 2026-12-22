package com.cursocron.interfaces.rest;

import com.cursocron.application.port.CurrentUserIdProvider;
import com.cursocron.application.usecase.TodayDashboardService;
import com.cursocron.domain.model.KpiScope;
import com.cursocron.interfaces.rest.dto.TodayDashboardResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/today")
public class TodayController {

    private final TodayDashboardService todayDashboardService;
    private final CurrentUserIdProvider currentUserIdProvider;

    public TodayController(
            TodayDashboardService todayDashboardService,
            CurrentUserIdProvider currentUserIdProvider
    ) {
        this.todayDashboardService = todayDashboardService;
        this.currentUserIdProvider = currentUserIdProvider;
    }

    @GetMapping
    public TodayDashboardResponse getTodayDashboard(
            @RequestParam(name = "planId", required = false) UUID planId,
            @RequestParam(name = "scheduleId", required = false) UUID scheduleId,
            @RequestParam(name = "scope", defaultValue = "PRINCIPAL") KpiScope scope,
            @RequestParam(name = "referenceDate", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate referenceDate,
            @RequestParam(name = "timezone", defaultValue = "America/Sao_Paulo") String timezone
    ) {
        return TodayDashboardResponse.from(
                todayDashboardService.getTodayDashboard(
                        currentUserIdProvider.getCurrentUserId(),
                        planId,
                        scheduleId,
                        scope,
                        referenceDate,
                        timezone
                )
        );
    }
}

