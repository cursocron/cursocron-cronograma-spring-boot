package com.cursocron.application.port;

import com.cursocron.domain.model.ExecutionOutcome;
import com.cursocron.domain.model.StudyExecutionLog;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Append-only persistence port for immutable study execution history.
 * Update and delete operations are strictly forbidden by domain invariant (Principle III).
 */
public interface StudyExecutionLogRepositoryPort {

    record TopicQuestionAggregate(
            UUID topicId,
            int questionsDone,
            int questionsCorrect,
            long totalLogCount
    ) {
        public static TopicQuestionAggregate empty(UUID topicId) {
            return new TopicQuestionAggregate(topicId, 0, 0, 0L);
        }

        public boolean hasExecutionHistory() {
            return totalLogCount > 0L;
        }
    }

    record ExecutionLogPage(
            List<StudyExecutionLog> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {}

    StudyExecutionLog append(StudyExecutionLog log);

    Map<UUID, TopicQuestionAggregate> aggregateByPlanId(UUID planId);

    TopicQuestionAggregate aggregateByTopicId(UUID topicId);

    List<StudyExecutionLog> findRecentByTopicId(UUID topicId, int limit);

    List<StudyExecutionLog> findRecentByTopicIdAndOwnerUserId(UUID topicId, UUID ownerUserId, int limit);

    Map<UUID, List<StudyExecutionLog>> findRecentByTopicIds(Set<UUID> topicIds, int limitPerTopic);

    boolean existsByPlanId(UUID planId);

    boolean existsByTopicId(UUID topicId);

    boolean existsByScheduleId(UUID scheduleId);

    boolean existsByScheduledSessionId(UUID scheduledSessionId);

    Optional<StudyExecutionLog> findByScheduledSessionId(UUID scheduledSessionId);

    void deleteByScheduledSessionId(UUID scheduledSessionId);

    ExecutionLogPage findByPlanIdFiltered(
            UUID planId,
            UUID topicId,
            UUID scheduleId,
            ExecutionOutcome outcome,
            int page,
            int size
    );
}

