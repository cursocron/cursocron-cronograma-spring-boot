package com.cursocron.application.usecase;

import com.cursocron.application.port.CyclicScheduleRepositoryPort;
import com.cursocron.application.port.ScheduledSessionRepositoryPort;
import com.cursocron.application.port.StudyPlanRepositoryPort;
import com.cursocron.application.usecase.CyclicScheduleManagementService.ScheduleSummaryView;
import com.cursocron.application.usecase.CyclicScheduleManagementService.ScheduledSessionView;
import com.cursocron.application.usecase.StudyPlanManagementService.PlanSummaryView;
import com.cursocron.domain.exception.DomainValidationException;
import com.cursocron.domain.exception.ResourceNotFoundException;
import com.cursocron.domain.kpi.ParetoKpiSnapshot;
import com.cursocron.domain.model.CyclicSchedule;
import com.cursocron.domain.model.KpiScope;
import com.cursocron.domain.model.PlanStatus;
import com.cursocron.domain.model.ScheduleStatus;
import com.cursocron.domain.model.ScheduledSession;
import com.cursocron.domain.model.StudyPlan;
import com.cursocron.domain.schedule.CyclicScheduleEngine;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class TodayDashboardService {

    private static final String DEFAULT_TIMEZONE = "America/Sao_Paulo";

    public record TodayDashboardView(
            LocalDate referenceDate,
            String timezone,
            PlanSummaryView activePlan,
            ParetoKpiSnapshot kpis,
            List<ScheduleSummaryView> activeSchedules,
            List<ScheduledSessionView> overdueSessions,
            List<ScheduledSessionView> todaySessions,
            ScheduledSessionView nextUpcomingSession
    ) {}

    private final StudyPlanRepositoryPort planRepository;
    private final CyclicScheduleRepositoryPort scheduleRepository;
    private final ScheduledSessionRepositoryPort sessionRepository;
    private final CyclicScheduleEngine scheduleEngine;
    private final PlanKpiQueryService planKpiQueryService;
    private final StudyPlanManagementService planManagementService;
    private final CyclicScheduleManagementService scheduleManagementService;
    private final Clock clock;

    public TodayDashboardService(
            StudyPlanRepositoryPort planRepository,
            CyclicScheduleRepositoryPort scheduleRepository,
            ScheduledSessionRepositoryPort sessionRepository,
            CyclicScheduleEngine scheduleEngine,
            PlanKpiQueryService planKpiQueryService,
            StudyPlanManagementService planManagementService,
            CyclicScheduleManagementService scheduleManagementService,
            Clock clock
    ) {
        this.planRepository = planRepository;
        this.scheduleRepository = scheduleRepository;
        this.sessionRepository = sessionRepository;
        this.scheduleEngine = scheduleEngine;
        this.planKpiQueryService = planKpiQueryService;
        this.planManagementService = planManagementService;
        this.scheduleManagementService = scheduleManagementService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public TodayDashboardView getTodayDashboard(
            UUID ownerUserId,
            UUID planId,
            UUID scheduleId,
            KpiScope scope,
            LocalDate referenceDate,
            String timezone
    ) {
        ZoneId zoneId = resolveZoneId(timezone);
        LocalDate effectiveReferenceDate = referenceDate != null
                ? referenceDate
                : LocalDate.now(clock.withZone(zoneId));
        KpiScope effectiveScope = scope != null ? scope : KpiScope.PRINCIPAL;

        StudyPlan activePlan = resolveActivePlan(ownerUserId, planId);
        PlanSummaryView activePlanSummary = activePlan != null
                ? planManagementService.toSummaryView(activePlan)
                : null;
        ParetoKpiSnapshot kpis = activePlan != null
                ? planKpiQueryService.calculatePlanKpis(ownerUserId, activePlan.id(), effectiveScope)
                : null;

        if (scheduleId != null && scheduleRepository.findByIdAndOwnerUserId(scheduleId, ownerUserId).isEmpty()) {
            throw new ResourceNotFoundException("Cronograma cíclico não encontrado: " + scheduleId);
        }

        List<ScheduleSummaryView> activeSchedules =
                scheduleManagementService.listSchedules(ownerUserId, null, ScheduleStatus.ATIVO);

        Map<UUID, CyclicSchedule> schedulesById = new HashMap<>();
        for (CyclicSchedule s : scheduleRepository.findAllByOwnerUserId(ownerUserId, null, null)) {
            schedulesById.put(s.id(), s);
        }

        Set<UUID> targetActiveScheduleIds = resolveTargetActiveScheduleIds(activeSchedules, scheduleId);

        // Today's sessions (active schedules + terminal sessions on referenceDate), ordered chronologically
        List<ScheduledSession> todayRaw = sessionRepository
                .findByDateRangeAndOwnerUserId(
                        ownerUserId,
                        effectiveReferenceDate,
                        effectiveReferenceDate,
                        null,
                        scheduleId
                )
                .stream()
                .filter(session -> {
                    CyclicSchedule sch = schedulesById.get(session.scheduleId());
                    if (sch == null) {
                        return false;
                    }
                    return sch != null
                            && sch.status() != ScheduleStatus.ARQUIVADO
                            && (session.isTerminal() || sch.status() == ScheduleStatus.ATIVO);
                })
                .sorted(Comparator
                        .comparing(ScheduledSession::plannedStartAt)
                        .thenComparingInt(ScheduledSession::slotIndex)
                        .thenComparing(ScheduledSession::id))
                .toList();

        // Overdue PENDENTE sessions from previous dates (FR-019), ordered chronologically
        List<ScheduledSession> overdueRaw = sessionRepository.findPendingBeforeDateByScheduleIds(
                targetActiveScheduleIds,
                effectiveReferenceDate
        );

        // Next upcoming PENDENTE session after referenceDate
        Optional<ScheduledSession> nextUpcomingRaw = sessionRepository.findFirstPendingAfterDateByScheduleIds(
                targetActiveScheduleIds,
                effectiveReferenceDate
        );

        // Detect time conflicts across all active/terminal sessions overlapping our returned events
        Map<UUID, List<UUID>> conflictsBySessionId = detectConflictsForDashboard(
                ownerUserId,
                todayRaw,
                overdueRaw,
                nextUpcomingRaw.orElse(null),
                schedulesById
        );

        List<ScheduledSessionView> overdueViews = scheduleManagementService.enrichSessions(
                overdueRaw,
                schedulesById,
                conflictsBySessionId
        );
        List<ScheduledSessionView> todayViews = scheduleManagementService.enrichSessions(
                todayRaw,
                schedulesById,
                conflictsBySessionId
        );
        ScheduledSessionView nextUpcomingView = nextUpcomingRaw
                .map(next -> scheduleManagementService.enrichSessions(
                        List.of(next),
                        schedulesById,
                        conflictsBySessionId
                ))
                .filter(list -> !list.isEmpty())
                .map(List::getFirst)
                .orElse(null);

        return new TodayDashboardView(
                effectiveReferenceDate,
                zoneId.getId(),
                activePlanSummary,
                kpis,
                activeSchedules,
                overdueViews,
                todayViews,
                nextUpcomingView
        );
    }

    private ZoneId resolveZoneId(String timezone) {
        String candidate = (timezone == null || timezone.trim().isEmpty())
                ? DEFAULT_TIMEZONE
                : timezone.trim();
        try {
            return ZoneId.of(candidate);
        } catch (DateTimeException ex) {
            throw new DomainValidationException("timezone", "Fuso horário IANA inválido: " + timezone);
        }
    }

    private StudyPlan resolveActivePlan(UUID ownerUserId, UUID planId) {
        if (planId != null) {
            return planRepository.findByIdAndOwnerUserId(planId, ownerUserId)
                    .orElseThrow(() -> new ResourceNotFoundException("Plano de estudos não encontrado: " + planId));
        }
        List<StudyPlan> activePlans = planRepository.findByOwnerUserIdAndStatusOrderByCreatedAtDesc(ownerUserId, PlanStatus.ATIVO);
        return activePlans.isEmpty() ? null : activePlans.getFirst();
    }

    private Set<UUID> resolveTargetActiveScheduleIds(
            List<ScheduleSummaryView> activeSchedules,
            UUID scheduleIdFilter
    ) {
        Set<UUID> ids = new HashSet<>();
        for (ScheduleSummaryView view : activeSchedules) {
            UUID id = view.schedule().id();
            if (scheduleIdFilter == null || scheduleIdFilter.equals(id)) {
                ids.add(id);
            }
        }
        return ids;
    }

    private Map<UUID, List<UUID>> detectConflictsForDashboard(
            UUID ownerUserId,
            List<ScheduledSession> todayRaw,
            List<ScheduledSession> overdueRaw,
            ScheduledSession nextUpcomingRaw,
            Map<UUID, CyclicSchedule> schedulesById
    ) {
        List<ScheduledSession> allDisplayed = new ArrayList<>(todayRaw.size() + overdueRaw.size() + 1);
        allDisplayed.addAll(todayRaw);
        allDisplayed.addAll(overdueRaw);
        if (nextUpcomingRaw != null) {
            allDisplayed.add(nextUpcomingRaw);
        }
        if (allDisplayed.isEmpty()) {
            return Map.of();
        }

        Map<UUID, ScheduledSession> candidates = new HashMap<>();
        for (ScheduledSession s : allDisplayed) {
            candidates.put(s.id(), s);
        }

        // Check overlapping active/terminal sessions for each distinct window (today, next upcoming, and overdue span)
        addOverlappingCandidates(ownerUserId, candidates, todayRaw, schedulesById);
        addOverlappingCandidates(ownerUserId, candidates, overdueRaw, schedulesById);
        if (nextUpcomingRaw != null) {
            addOverlappingCandidates(ownerUserId, candidates, List.of(nextUpcomingRaw), schedulesById);
        }

        return scheduleEngine.detectTimeConflicts(new ArrayList<>(candidates.values()));
    }

    private void addOverlappingCandidates(
            UUID ownerUserId,
            Map<UUID, ScheduledSession> candidates,
            List<ScheduledSession> group,
            Map<UUID, CyclicSchedule> schedulesById
    ) {
        if (group.isEmpty()) {
            return;
        }
        OffsetDateTime minStart = group.stream()
                .map(ScheduledSession::plannedStartAt)
                .min(Comparator.naturalOrder())
                .orElseThrow();
        OffsetDateTime maxEnd = group.stream()
                .map(ScheduledSession::plannedEndAt)
                .max(Comparator.naturalOrder())
                .orElseThrow();

        for (ScheduledSession overlapping : sessionRepository.findOverlappingWindow(ownerUserId, minStart, maxEnd)) {
            CyclicSchedule sch = schedulesById.get(overlapping.scheduleId());
            if (sch != null && (sch.status() == ScheduleStatus.ATIVO || overlapping.isTerminal())) {
                candidates.putIfAbsent(overlapping.id(), overlapping);
            }
        }
    }
}
