package com.cursocron.application.usecase;

import com.cursocron.application.port.CurrentUserIdProvider;
import com.cursocron.application.port.StudyPlanRepositoryPort;
import com.cursocron.application.port.StudyTopicRepositoryPort;
import com.cursocron.domain.exception.DomainValidationException;
import com.cursocron.domain.ingestion.PlanIngestionService;
import com.cursocron.domain.ingestion.StudyPlanDraft;
import com.cursocron.domain.ingestion.StudyTopicDraft;
import com.cursocron.domain.model.StudyPlan;
import com.cursocron.domain.model.StudyTopic;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class DefaultPlanIngestionService implements PlanIngestionService {

    private final StudyPlanRepositoryPort planRepository;
    private final StudyTopicRepositoryPort topicRepository;
    private final CurrentUserIdProvider currentUserIdProvider;
    private final Clock clock;

    public DefaultPlanIngestionService(
            StudyPlanRepositoryPort planRepository,
            StudyTopicRepositoryPort topicRepository,
            CurrentUserIdProvider currentUserIdProvider,
            Clock clock
    ) {
        this.planRepository = planRepository;
        this.topicRepository = topicRepository;
        this.currentUserIdProvider = currentUserIdProvider;
        this.clock = clock;
    }

    @Override
    @Transactional
    public StudyPlan ingest(StudyPlanDraft draft) {
        if (draft == null) {
            throw new DomainValidationException("draft", "Contrato canônico do plano (StudyPlanDraft) é obrigatório.");
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        StudyPlan plan = StudyPlan.create(
                currentUserIdProvider.getCurrentUserId(),
                draft.title(),
                draft.targetExam(),
                draft.origin(),
                now
        );

        StudyPlan savedPlan = planRepository.save(plan);

        List<StudyTopic> createdTopics = new ArrayList<>(draft.topics().size());
        for (StudyTopicDraft topicDraft : draft.topics()) {
            createdTopics.add(StudyTopic.create(
                    savedPlan.id(),
                    topicDraft.block(),
                    topicDraft.subject(),
                    topicDraft.title(),
                    topicDraft.priority(),
                    topicDraft.displayOrder(),
                    topicDraft.recommendedAction(),
                    topicDraft.questionGoal(),
                    now
            ));
        }

        List<StudyTopic> savedTopics = createdTopics.isEmpty()
                ? List.of()
                : topicRepository.saveAll(createdTopics);

        return savedPlan.withTopics(savedTopics);
    }
}

