package com.cursocron.application.usecase;

import com.cursocron.application.port.StudyExecutionLogRepositoryPort;
import com.cursocron.application.port.StudyExecutionLogRepositoryPort.TopicQuestionAggregate;
import com.cursocron.application.port.StudyPlanRepositoryPort;
import com.cursocron.application.port.StudyTopicRepositoryPort;
import com.cursocron.application.usecase.StudyPlanManagementService.TopicWithMetricsView;
import com.cursocron.domain.exception.DomainValidationException;
import com.cursocron.domain.exception.HistoricalDataProtectedException;
import com.cursocron.domain.exception.ResourceNotFoundException;
import com.cursocron.domain.model.ParetoBlock;
import com.cursocron.domain.model.StudyTopic;
import com.cursocron.domain.model.TopicPriority;
import com.cursocron.domain.model.TopicStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class StudyTopicManagementService {

    private final StudyPlanRepositoryPort planRepository;
    private final StudyTopicRepositoryPort topicRepository;
    private final StudyExecutionLogRepositoryPort executionLogRepository;
    private final PlanKpiQueryService planKpiQueryService;
    private final CyclicScheduleManagementService scheduleManagementService;
    private final Clock clock;

    public StudyTopicManagementService(
            StudyPlanRepositoryPort planRepository,
            StudyTopicRepositoryPort topicRepository,
            StudyExecutionLogRepositoryPort executionLogRepository,
            PlanKpiQueryService planKpiQueryService,
            CyclicScheduleManagementService scheduleManagementService,
            Clock clock
    ) {
        this.planRepository = planRepository;
        this.topicRepository = topicRepository;
        this.executionLogRepository = executionLogRepository;
        this.planKpiQueryService = planKpiQueryService;
        this.scheduleManagementService = scheduleManagementService;
        this.clock = clock;
    }

    @Transactional
    public TopicWithMetricsView createTopic(
            UUID ownerUserId,
            UUID planId,
            ParetoBlock block,
            String subject,
            String title,
            TopicPriority priority,
            Integer requestedDisplayOrder,
            String recommendedAction,
            int questionGoal
    ) {
        if (!planRepository.existsByIdAndOwnerUserId(planId, ownerUserId)) {
            throw new ResourceNotFoundException("Plano de estudos não encontrado: " + planId);
        }

        int displayOrder = requestedDisplayOrder != null
                ? requestedDisplayOrder
                : topicRepository.findMaxDisplayOrder(planId, block) + 1;

        OffsetDateTime now = OffsetDateTime.now(clock);
        StudyTopic topic = StudyTopic.create(
                planId,
                block,
                subject,
                title,
                priority,
                displayOrder,
                recommendedAction,
                questionGoal,
                now
        );

        StudyTopic saved = topicRepository.save(topic);
        return toTopicWithMetrics(saved, TopicQuestionAggregate.empty(saved.id()));
    }

    @Transactional
    public TopicWithMetricsView updateTopic(
            UUID ownerUserId,
            UUID topicId,
            ParetoBlock block,
            String subject,
            String title,
            TopicPriority priority,
            int displayOrder,
            String recommendedAction,
            int questionGoal,
            TopicStatus status
    ) {
        StudyTopic existing = topicRepository.findByIdAndOwnerUserId(topicId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Tópico não encontrado: " + topicId));

        OffsetDateTime now = OffsetDateTime.now(clock);
        StudyTopic updated = existing.withUpdatedDetails(
                block,
                subject,
                title,
                priority,
                displayOrder,
                recommendedAction,
                questionGoal,
                status,
                now
        );

        StudyTopic saved = topicRepository.save(updated);
        if (existing.isEligibleForCycleProjection() != saved.isEligibleForCycleProjection()) {
            scheduleManagementService.reprojectActiveSchedulesForTopic(saved.planId(), saved.id());
        }
        TopicQuestionAggregate aggregate = executionLogRepository.aggregateByTopicId(saved.id());
        return toTopicWithMetrics(saved, aggregate);
    }

    @Transactional
    public void reorderTopics(UUID ownerUserId, UUID planId, ParetoBlock block, List<UUID> orderedTopicIds) {
        if (!planRepository.existsByIdAndOwnerUserId(planId, ownerUserId)) {
            throw new ResourceNotFoundException("Plano de estudos não encontrado: " + planId);
        }
        if (block == null) {
            throw new DomainValidationException("block", "Bloco Pareto é obrigatório para reordenação.");
        }
        if (orderedTopicIds == null || orderedTopicIds.isEmpty()) {
            throw new DomainValidationException("orderedTopicIds", "Informe ao menos um tópico para reordenar.");
        }

        Set<UUID> uniqueIds = new HashSet<>(orderedTopicIds);
        if (uniqueIds.size() != orderedTopicIds.size()) {
            throw new DomainValidationException("orderedTopicIds", "A lista de tópicos contém identificadores duplicados.");
        }

        List<StudyTopic> blockTopics = topicRepository.findByPlanIdAndBlock(planId, block);
        Map<UUID, StudyTopic> blockTopicMap = blockTopics.stream()
                .collect(Collectors.toMap(StudyTopic::id, Function.identity()));

        for (UUID id : orderedTopicIds) {
            if (!blockTopicMap.containsKey(id)) {
                throw new DomainValidationException(
                        "orderedTopicIds",
                        "Tópico " + id + " não pertence ao plano " + planId + " no bloco " + block + "."
                );
            }
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        List<StudyTopic> reordered = new ArrayList<>(blockTopics.size());
        int position = 0;

        for (UUID id : orderedTopicIds) {
            reordered.add(blockTopicMap.get(id).withDisplayOrder(position++, now));
        }

        for (StudyTopic topic : blockTopics) {
            if (!uniqueIds.contains(topic.id())) {
                reordered.add(topic.withDisplayOrder(position++, now));
            }
        }

        topicRepository.saveAll(reordered);
    }

    @Transactional
    public TopicWithMetricsView archiveTopic(UUID ownerUserId, UUID topicId, boolean archived) {
        StudyTopic existing = topicRepository.findByIdAndOwnerUserId(topicId, ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Tópico não encontrado: " + topicId));

        StudyTopic updated = existing.withArchived(archived, OffsetDateTime.now(clock));
        StudyTopic saved = topicRepository.save(updated);
        if (existing.isEligibleForCycleProjection() != saved.isEligibleForCycleProjection()) {
            scheduleManagementService.reprojectActiveSchedulesForTopic(saved.planId(), saved.id());
        }
        TopicQuestionAggregate aggregate = executionLogRepository.aggregateByTopicId(saved.id());
        return toTopicWithMetrics(saved, aggregate);
    }

    @Transactional
    public void deleteTopic(UUID ownerUserId, UUID topicId) {
        if (topicRepository.findByIdAndOwnerUserId(topicId, ownerUserId).isEmpty()) {
            throw new ResourceNotFoundException("Tópico não encontrado: " + topicId);
        }
        if (executionLogRepository.existsByTopicId(topicId)) {
            throw new HistoricalDataProtectedException(
                    "Não é possível excluir este tópico porque já existem execuções registradas no histórico imutável. Arquive o tópico para removê-lo do ciclo preservando o histórico."
            );
        }
        topicRepository.deleteById(topicId);
    }

    private TopicWithMetricsView toTopicWithMetrics(StudyTopic topic, TopicQuestionAggregate aggregate) {
        int done = aggregate.questionsDone();
        int correct = aggregate.questionsCorrect();
        return new TopicWithMetricsView(
                topic,
                done,
                correct,
                planKpiQueryService.calculateTopicAccuracy(done, correct),
                done > 0,
                aggregate.hasExecutionHistory()
        );
    }
}
