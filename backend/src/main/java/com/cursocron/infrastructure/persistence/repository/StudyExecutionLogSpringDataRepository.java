package com.cursocron.infrastructure.persistence.repository;

import com.cursocron.infrastructure.persistence.entity.StudyExecutionLogJpaEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Append-only Spring Data repository for study_execution_logs.
 * Intentionally extends Repository (not JpaRepository) so update/delete methods are never exposed.
 */
public interface StudyExecutionLogSpringDataRepository extends Repository<StudyExecutionLogJpaEntity, UUID> {

    interface TopicAggregateProjection {
        UUID getTopicId();

        Long getQuestionsDone();

        Long getQuestionsCorrect();

        Long getTotalLogCount();
    }

    @Query(value = """
            SELECT l.topic_id AS topicId,
                   COALESCE(SUM(CASE WHEN l.outcome = 'CONCLUIDO' THEN l.questions_done ELSE 0 END), 0) AS questionsDone,
                   COALESCE(SUM(CASE WHEN l.outcome = 'CONCLUIDO' THEN l.questions_correct ELSE 0 END), 0) AS questionsCorrect,
                   COUNT(*) AS totalLogCount
            FROM study_execution_logs l
            WHERE l.plan_id = :planId
            GROUP BY l.topic_id
            """, nativeQuery = true)
    List<TopicAggregateProjection> aggregateByPlanId(@Param("planId") UUID planId);

    @Query(value = """
            SELECT l.topic_id AS topicId,
                   COALESCE(SUM(CASE WHEN l.outcome = 'CONCLUIDO' THEN l.questions_done ELSE 0 END), 0) AS questionsDone,
                   COALESCE(SUM(CASE WHEN l.outcome = 'CONCLUIDO' THEN l.questions_correct ELSE 0 END), 0) AS questionsCorrect,
                   COUNT(*) AS totalLogCount
            FROM study_execution_logs l
            WHERE l.topic_id = :topicId
            GROUP BY l.topic_id
            """, nativeQuery = true)
    List<TopicAggregateProjection> aggregateByTopicId(@Param("topicId") UUID topicId);

    List<StudyExecutionLogJpaEntity> findByTopicIdOrderByRecordedAtDescIdDesc(UUID topicId, Pageable pageable);

    @Query(value = """
            SELECT ranked.id,
                   ranked.plan_id,
                   ranked.schedule_id,
                   ranked.scheduled_session_id,
                   ranked.topic_id,
                   ranked.topic_subject_snapshot,
                   ranked.topic_title_snapshot,
                   ranked.topic_block_snapshot,
                   ranked.schedule_name_snapshot,
                   ranked.execution_source,
                   ranked.planned_start_at,
                   ranked.planned_end_at,
                   ranked.actual_start_at,
                   ranked.actual_end_at,
                   ranked.recorded_at,
                   ranked.outcome,
                   ranked.questions_done,
                   ranked.questions_correct,
                   ranked.reschedule_strategy,
                   ranked.resulting_topic_status
            FROM (
                SELECT l.*,
                       ROW_NUMBER() OVER (PARTITION BY l.topic_id ORDER BY l.recorded_at DESC, l.id DESC) AS rn
                FROM study_execution_logs l
                WHERE l.topic_id IN (:topicIds)
            ) ranked
            WHERE ranked.rn <= :limitPerTopic
            ORDER BY ranked.topic_id, ranked.recorded_at DESC, ranked.id DESC
            """, nativeQuery = true)
    List<StudyExecutionLogJpaEntity> findRecentByTopicIds(
            @Param("topicIds") Collection<UUID> topicIds,
            @Param("limitPerTopic") int limitPerTopic
    );

    boolean existsByPlanId(UUID planId);

    boolean existsByTopicId(UUID topicId);

    boolean existsByScheduleId(UUID scheduleId);

    boolean existsByScheduledSessionId(UUID scheduledSessionId);

    Optional<StudyExecutionLogJpaEntity> findByScheduledSessionId(UUID scheduledSessionId);

    @Modifying
    @Query("DELETE FROM StudyExecutionLogJpaEntity l WHERE l.scheduledSessionId = :scheduledSessionId")
    void deleteByScheduledSessionId(@Param("scheduledSessionId") UUID scheduledSessionId);
}

