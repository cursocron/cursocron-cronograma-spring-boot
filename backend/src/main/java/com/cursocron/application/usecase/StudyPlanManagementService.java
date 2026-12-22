package com.cursocron.application.usecase;

import com.cursocron.application.port.StudyExecutionLogRepositoryPort;
import com.cursocron.application.port.StudyExecutionLogRepositoryPort.TopicQuestionAggregate;
import com.cursocron.application.port.StudyPlanRepositoryPort;
import com.cursocron.application.port.StudyTopicRepositoryPort;
import com.cursocron.domain.exception.HistoricalDataProtectedException;
import com.cursocron.domain.exception.ResourceNotFoundException;
import com.cursocron.domain.kpi.ParetoKpiSnapshot;
import com.cursocron.domain.model.KpiScope;
import com.cursocron.domain.model.ParetoBlock;
import com.cursocron.domain.model.PlanStatus;
import com.cursocron.domain.model.StudyPlan;
import com.cursocron.domain.model.StudyTopic;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class StudyPlanManagementService {

    private static final Comparator<StudyTopic> PARETO_TOPIC_COMPARATOR = Comparator
            .comparingInt(StudyTopic::displayOrder)
            .thenComparingInt(t -> t.priority().sortWeight())
            .thenComparing(StudyTopic::createdAt);

    public record PlanSummaryView(
            StudyPlan plan,
            int principalTopicsCount,
            int lowRiskTopicsCount
    ) {}

    public record TopicWithMetricsView(
            StudyTopic topic,
            int questionsDone,
            int questionsCorrect,
            BigDecimal accuracyPercent,
            boolean hasAnsweredQuestions,
            boolean hasExecutionHistory
    ) {}

    public record PlanDetailView(
            StudyPlan plan,
            ParetoKpiSnapshot kpis,
            List<TopicWithMetricsView> principalTopics,
            List<TopicWithMetricsView> lowRiskTopics
    ) {}

    private final StudyPlanRepositoryPort planRepository;
    private final StudyTopicRepositoryPort topicRepository;
    private final StudyExecutionLogRepositoryPort executionLogRepository;
    private final PlanKpiQueryService planKpiQueryService;
    private final Clock clock;

    public StudyPlanManagementService(
            StudyPlanRepositoryPort planRepository,
            StudyTopicRepositoryPort topicRepository,
            StudyExecutionLogRepositoryPort executionLogRepository,
            PlanKpiQueryService planKpiQueryService,
            Clock clock
    ) {
        this.planRepository = planRepository;
        this.topicRepository = topicRepository;
        this.executionLogRepository = executionLogRepository;
        this.planKpiQueryService = planKpiQueryService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<PlanSummaryView> listPlans(UUID ownerUserId, PlanStatus statusFilter) {
        List<StudyPlan> plans = statusFilter == null
                ? planRepository.findByOwnerUserIdOrderByCreatedAtDesc(ownerUserId)
                : planRepository.findByOwnerUserIdAndStatusOrderByCreatedAtDesc(ownerUserId, statusFilter);

        return plans.stream()
                .map(this::toSummaryView)
                .toList();
    }

    @Transactional(readOnly = true)
    public PlanDetailView getPlanDetail(UUID ownerUserId, UUID planId, KpiScope scope, boolean includeArchivedTopics) {
        StudyPlan plan = planRepository.findByIdAndOwnerUserId(planId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Plano de estudos não encontrado: " + planId));

        KpiScope effectiveScope = scope != null ? scope : KpiScope.PRINCIPAL;
        List<StudyTopic> allTopics = topicRepository.findByPlanId(planId);
        Map<UUID, TopicQuestionAggregate> aggregates = executionLogRepository.aggregateByPlanId(planId);

        ParetoKpiSnapshot kpis = planKpiQueryService.calculateForLoadedData(
                planId,
                effectiveScope,
                allTopics,
                aggregates
        );

        List<TopicWithMetricsView> principalTopics = allTopics.stream()
                .filter(t -> t.block() == ParetoBlock.PRINCIPAL)
                .filter(t -> includeArchivedTopics || !t.archived())
                .sorted(PARETO_TOPIC_COMPARATOR)
                .map(t -> toTopicWithMetrics(
                        t,
                        aggregates.getOrDefault(t.id(), TopicQuestionAggregate.empty(t.id()))
                ))
                .toList();

        List<TopicWithMetricsView> lowRiskTopics = allTopics.stream()
                .filter(t -> t.block() == ParetoBlock.BAIXO_RISCO)
                .filter(t -> includeArchivedTopics || !t.archived())
                .sorted(PARETO_TOPIC_COMPARATOR)
                .map(t -> toTopicWithMetrics(
                        t,
                        aggregates.getOrDefault(t.id(), TopicQuestionAggregate.empty(t.id()))
                ))
                .toList();

        return new PlanDetailView(plan, kpis, principalTopics, lowRiskTopics);
    }

    @Transactional
    public PlanSummaryView updatePlanMetadata(UUID ownerUserId, UUID planId, String title, String targetExam) {
        StudyPlan existing = planRepository.findByIdAndOwnerUserId(planId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Plano de estudos não encontrado: " + planId));

        StudyPlan updated = existing.withMetadata(title, targetExam, OffsetDateTime.now(clock));
        StudyPlan saved = planRepository.save(updated);
        return toSummaryView(saved);
    }

    @Transactional
    public PlanSummaryView updatePlanStatus(UUID ownerUserId, UUID planId, PlanStatus status) {
        StudyPlan existing = planRepository.findByIdAndOwnerUserId(planId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Plano de estudos não encontrado: " + planId));

        StudyPlan updated = existing.withStatus(status, OffsetDateTime.now(clock));
        StudyPlan saved = planRepository.save(updated);
        return toSummaryView(saved);
    }

    @Transactional
    public void deletePlan(UUID ownerUserId, UUID planId) {
        if (!planRepository.existsByIdAndOwnerUserId(planId, ownerUserId)) {
            throw new ResourceNotFoundException("Plano de estudos não encontrado: " + planId);
        }
        if (executionLogRepository.existsByPlanId(planId)) {
            throw new HistoricalDataProtectedException(
                    "Não é possível excluir este plano porque já existem registros históricos de estudo vinculados. Utilize o arquivamento do plano para preservar o histórico."
            );
        }
        planRepository.deleteById(planId);
    }

    PlanSummaryView toSummaryView(StudyPlan plan) {
        List<StudyTopic> topics = topicRepository.findByPlanId(plan.id());
        int principalCount = (int) topics.stream()
                .filter(t -> !t.archived() && t.block() == ParetoBlock.PRINCIPAL)
                .count();
        int lowRiskCount = (int) topics.stream()
                .filter(t -> !t.archived() && t.block() == ParetoBlock.BAIXO_RISCO)
                .count();
        return new PlanSummaryView(plan, principalCount, lowRiskCount);
    }

    TopicWithMetricsView toTopicWithMetrics(StudyTopic topic, TopicQuestionAggregate aggregate) {
        int done = aggregate.questionsDone();
        int correct = aggregate.questionsCorrect();
        boolean hasAnswered = done > 0;
        BigDecimal accuracy = planKpiQueryService.calculateTopicAccuracy(done, correct);

        return new TopicWithMetricsView(
                topic,
                done,
                correct,
                accuracy,
                hasAnswered,
                aggregate.hasExecutionHistory()
        );
    }
}
