package com.cursocron.interfaces.rest;

import com.cursocron.application.port.CurrentUserIdProvider;
import com.cursocron.application.usecase.PlanKpiQueryService;
import com.cursocron.application.usecase.StudyPlanManagementService;
import com.cursocron.domain.ingestion.PlanIngestionService;
import com.cursocron.domain.ingestion.StudyPlanDraft;
import com.cursocron.domain.ingestion.StudyTopicDraft;
import com.cursocron.domain.model.KpiScope;
import com.cursocron.domain.model.ParetoBlock;
import com.cursocron.domain.model.PlanOrigin;
import com.cursocron.domain.model.PlanStatus;
import com.cursocron.domain.model.StudyPlan;
import com.cursocron.interfaces.rest.dto.CreatePlanRequest;
import com.cursocron.interfaces.rest.dto.CreateTopicRequest;
import com.cursocron.interfaces.rest.dto.PlanKpisResponse;
import com.cursocron.interfaces.rest.dto.StudyPlanDetailResponse;
import com.cursocron.interfaces.rest.dto.StudyPlanSummaryResponse;
import com.cursocron.interfaces.rest.dto.UpdatePlanRequest;
import com.cursocron.interfaces.rest.dto.UpdatePlanStatusRequest;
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

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/plans")
public class PlanController {

    private final PlanIngestionService planIngestionService;
    private final StudyPlanManagementService planManagementService;
    private final PlanKpiQueryService planKpiQueryService;
    private final CurrentUserIdProvider currentUserIdProvider;

    public PlanController(
            PlanIngestionService planIngestionService,
            StudyPlanManagementService planManagementService,
            PlanKpiQueryService planKpiQueryService,
            CurrentUserIdProvider currentUserIdProvider
    ) {
        this.planIngestionService = planIngestionService;
        this.planManagementService = planManagementService;
        this.planKpiQueryService = planKpiQueryService;
        this.currentUserIdProvider = currentUserIdProvider;
    }

    @GetMapping
    public List<StudyPlanSummaryResponse> listPlans(
            @RequestParam(name = "status", required = false) PlanStatus status
    ) {
        UUID ownerUserId = currentUserIdProvider.getCurrentUserId();
        return planManagementService.listPlans(ownerUserId, status).stream()
                .map(StudyPlanSummaryResponse::from)
                .toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StudyPlanDetailResponse createPlan(@Valid @RequestBody CreatePlanRequest request) {
        UUID ownerUserId = currentUserIdProvider.getCurrentUserId();
        List<StudyTopicDraft> topicDrafts = mapTopicDrafts(request.topics());
        StudyPlanDraft draft = new StudyPlanDraft(
                request.title(),
                request.targetExam(),
                PlanOrigin.MANUAL,
                topicDrafts
        );
        StudyPlan created = planIngestionService.ingest(draft);
        return StudyPlanDetailResponse.from(
                planManagementService.getPlanDetail(ownerUserId, created.id(), KpiScope.PRINCIPAL, false)
        );
    }

    @GetMapping("/{planId}")
    public StudyPlanDetailResponse getPlan(
            @PathVariable UUID planId,
            @RequestParam(name = "scope", defaultValue = "PRINCIPAL") KpiScope scope,
            @RequestParam(name = "includeArchivedTopics", defaultValue = "false") boolean includeArchivedTopics
    ) {
        return StudyPlanDetailResponse.from(
                planManagementService.getPlanDetail(
                        currentUserIdProvider.getCurrentUserId(),
                        planId,
                        scope,
                        includeArchivedTopics
                )
        );
    }

    @GetMapping("/{planId}/kpis")
    public PlanKpisResponse getPlanKpis(
            @PathVariable UUID planId,
            @RequestParam(name = "scope", defaultValue = "PRINCIPAL") KpiScope scope
    ) {
        return PlanKpisResponse.from(
                planKpiQueryService.calculatePlanKpis(currentUserIdProvider.getCurrentUserId(), planId, scope)
        );
    }

    @PutMapping("/{planId}")
    public StudyPlanSummaryResponse updatePlan(
            @PathVariable UUID planId,
            @Valid @RequestBody UpdatePlanRequest request
    ) {
        return StudyPlanSummaryResponse.from(
                planManagementService.updatePlanMetadata(
                        currentUserIdProvider.getCurrentUserId(),
                        planId,
                        request.title(),
                        request.targetExam()
                )
        );
    }

    @PatchMapping("/{planId}/status")
    public StudyPlanSummaryResponse updatePlanStatus(
            @PathVariable UUID planId,
            @Valid @RequestBody UpdatePlanStatusRequest request
    ) {
        return StudyPlanSummaryResponse.from(
                planManagementService.updatePlanStatus(
                        currentUserIdProvider.getCurrentUserId(),
                        planId,
                        request.status()
                )
        );
    }

    @DeleteMapping("/{planId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePlan(@PathVariable UUID planId) {
        planManagementService.deletePlan(currentUserIdProvider.getCurrentUserId(), planId);
    }

    private List<StudyTopicDraft> mapTopicDrafts(List<CreateTopicRequest> topics) {
        if (topics == null || topics.isEmpty()) {
            return List.of();
        }
        Map<ParetoBlock, Integer> nextOrderByBlock = new EnumMap<>(ParetoBlock.class);
        List<StudyTopicDraft> drafts = new ArrayList<>(topics.size());
        for (CreateTopicRequest item : topics) {
            int fallbackOrder = nextOrderByBlock.getOrDefault(item.block(), 0);
            int resolvedOrder = item.displayOrder() != null ? item.displayOrder() : fallbackOrder;
            nextOrderByBlock.put(item.block(), Math.max(fallbackOrder, resolvedOrder) + 1);

            drafts.add(new StudyTopicDraft(
                    item.block(),
                    item.subject(),
                    item.title(),
                    item.priority(),
                    resolvedOrder,
                    item.recommendedAction(),
                    item.questionGoal()
            ));
        }
        return drafts;
    }
}

