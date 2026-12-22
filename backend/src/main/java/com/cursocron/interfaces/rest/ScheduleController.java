package com.cursocron.interfaces.rest;

import com.cursocron.application.port.CurrentUserIdProvider;
import com.cursocron.application.usecase.CyclicScheduleManagementService;
import com.cursocron.application.usecase.CyclicScheduleManagementService.CreateScheduleCommand;
import com.cursocron.application.usecase.CyclicScheduleManagementService.UpdateScheduleCommand;
import com.cursocron.domain.model.ScheduleStatus;
import com.cursocron.interfaces.rest.dto.CalendarExceptionDto;
import com.cursocron.interfaces.rest.dto.CreateScheduleRequest;
import com.cursocron.interfaces.rest.dto.CyclicScheduleDetailResponse;
import com.cursocron.interfaces.rest.dto.CyclicScheduleResponse;
import com.cursocron.interfaces.rest.dto.UpdateScheduleRequest;
import com.cursocron.interfaces.rest.dto.UpdateScheduleStatusRequest;
import com.cursocron.interfaces.rest.dto.WeekDaySlotsDto;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/schedules")
public class ScheduleController {

    private final CyclicScheduleManagementService scheduleService;
    private final CurrentUserIdProvider currentUserIdProvider;

    public ScheduleController(
            CyclicScheduleManagementService scheduleService,
            CurrentUserIdProvider currentUserIdProvider
    ) {
        this.scheduleService = scheduleService;
        this.currentUserIdProvider = currentUserIdProvider;
    }

    @GetMapping
    public List<CyclicScheduleResponse> listSchedules(
            @RequestParam(name = "planId", required = false) UUID planId,
            @RequestParam(name = "status", required = false) ScheduleStatus status
    ) {
        return scheduleService.listSchedules(currentUserIdProvider.getCurrentUserId(), planId, status).stream()
                .map(CyclicScheduleResponse::from)
                .toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CyclicScheduleDetailResponse createSchedule(@Valid @RequestBody CreateScheduleRequest req) {
        CreateScheduleCommand cmd = new CreateScheduleCommand(
                req.planId(),
                req.name(),
                req.startDate(),
                req.endDate(),
                req.timezone(),
                req.weekDays().stream().map(WeekDaySlotsDto::toInput).toList(),
                req.calendarExceptions() == null
                        ? List.of()
                        : req.calendarExceptions().stream().map(CalendarExceptionDto::toInput).toList()
        );
        return CyclicScheduleDetailResponse.from(
                scheduleService.createSchedule(currentUserIdProvider.getCurrentUserId(), cmd)
        );
    }

    @GetMapping("/{scheduleId}")
    public CyclicScheduleDetailResponse getSchedule(@PathVariable UUID scheduleId) {
        return CyclicScheduleDetailResponse.from(
                scheduleService.getScheduleDetail(currentUserIdProvider.getCurrentUserId(), scheduleId)
        );
    }

    @PutMapping("/{scheduleId}")
    public CyclicScheduleDetailResponse updateSchedule(
            @PathVariable UUID scheduleId,
            @Valid @RequestBody UpdateScheduleRequest req
    ) {
        UpdateScheduleCommand cmd = new UpdateScheduleCommand(
                req.name(),
                req.startDate(),
                req.endDate(),
                req.timezone(),
                req.weekDays().stream().map(WeekDaySlotsDto::toInput).toList(),
                req.calendarExceptions() == null
                        ? List.of()
                        : req.calendarExceptions().stream().map(CalendarExceptionDto::toInput).toList(),
                req.referenceDate()
        );
        return CyclicScheduleDetailResponse.from(
                scheduleService.updateSchedule(currentUserIdProvider.getCurrentUserId(), scheduleId, cmd)
        );
    }

    @PatchMapping("/{scheduleId}/status")
    public CyclicScheduleResponse updateScheduleStatus(
            @PathVariable UUID scheduleId,
            @Valid @RequestBody UpdateScheduleStatusRequest req
    ) {
        return CyclicScheduleResponse.from(
                scheduleService.updateScheduleStatus(
                        currentUserIdProvider.getCurrentUserId(),
                        scheduleId,
                        req.status(),
                        req.referenceDate()
                )
        );
    }

    @DeleteMapping("/{scheduleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSchedule(@PathVariable UUID scheduleId) {
        scheduleService.deleteSchedule(currentUserIdProvider.getCurrentUserId(), scheduleId);
    }
}
