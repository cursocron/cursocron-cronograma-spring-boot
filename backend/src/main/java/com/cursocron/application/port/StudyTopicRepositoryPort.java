package com.cursocron.application.port;

import com.cursocron.domain.model.ParetoBlock;
import com.cursocron.domain.model.StudyTopic;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface StudyTopicRepositoryPort {

    record TopicExecutionSummary(
            UUID topicId,
            int questionsDone,
            int questionsCorrect,
            long totalLogCount
    ) {
        public static TopicExecutionSummary empty(UUID topicId) {
            return new TopicExecutionSummary(topicId, 0, 0, 0L);
        }

        public boolean hasExecutionHistory() {
            return totalLogCount > 0;
        }
    }

    StudyTopic save(StudyTopic topic);

    List<StudyTopic> saveAll(List<StudyTopic> topics);

    Optional<StudyTopic> findById(UUID topicId);

    Optional<StudyTopic> findByIdAndOwnerUserId(UUID topicId, UUID ownerUserId);

    List<StudyTopic> findByPlanId(UUID planId);

    List<StudyTopic> findByPlanIdAndOwnerUserId(UUID planId, UUID ownerUserId);

    List<StudyTopic> findByPlanIdAndBlock(UUID planId, ParetoBlock block);

    int findMaxDisplayOrder(UUID planId, ParetoBlock block);

    boolean hasExecutionHistory(UUID topicId);

    Map<UUID, TopicExecutionSummary> findExecutionSummariesByPlanId(UUID planId);

    TopicExecutionSummary findExecutionSummaryByTopicId(UUID topicId);

    void deleteById(UUID topicId);
}

