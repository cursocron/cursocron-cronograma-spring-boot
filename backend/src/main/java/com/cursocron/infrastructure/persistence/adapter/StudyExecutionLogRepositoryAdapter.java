package com.cursocron.infrastructure.persistence.adapter;

import com.cursocron.application.port.StudyExecutionLogRepositoryPort;
import com.cursocron.domain.model.ExecutionOutcome;
import com.cursocron.domain.model.StudyExecutionLog;
import com.cursocron.infrastructure.persistence.entity.StudyExecutionLogJpaEntity;
import com.cursocron.infrastructure.persistence.mapper.StudyExecutionLogPersistenceMapper;
import com.cursocron.infrastructure.persistence.repository.StudyExecutionLogSpringDataRepository;
import com.cursocron.infrastructure.persistence.repository.StudyExecutionLogSpringDataRepository.TopicAggregateProjection;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public class StudyExecutionLogRepositoryAdapter implements StudyExecutionLogRepositoryPort {

    private final StudyExecutionLogSpringDataRepository jpaRepository;
    private final StudyExecutionLogPersistenceMapper mapper;
    private final EntityManager entityManager;

    public StudyExecutionLogRepositoryAdapter(
            StudyExecutionLogSpringDataRepository jpaRepository,
            StudyExecutionLogPersistenceMapper mapper,
            EntityManager entityManager
    ) {
        this.jpaRepository = jpaRepository;
        this.mapper = mapper;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public StudyExecutionLog append(StudyExecutionLog log) {
        StudyExecutionLogJpaEntity entity = mapper.toEntity(log);
        entityManager.persist(entity);
        entityManager.flush();
        return mapper.toDomain(entity);
    }

    @Override
    public Map<UUID, TopicQuestionAggregate> aggregateByPlanId(UUID planId) {
        List<TopicAggregateProjection> rows = jpaRepository.aggregateByPlanId(planId);
        Map<UUID, TopicQuestionAggregate> result = new HashMap<>(rows.size());
        for (TopicAggregateProjection row : rows) {
            result.put(
                    row.getTopicId(),
                    new TopicQuestionAggregate(
                            row.getTopicId(),
                            row.getQuestionsDone() != null ? row.getQuestionsDone().intValue() : 0,
                            row.getQuestionsCorrect() != null ? row.getQuestionsCorrect().intValue() : 0,
                            row.getTotalLogCount() != null ? row.getTotalLogCount() : 0L
                    )
            );
        }
        return result;
    }

    @Override
    public List<StudyExecutionLog> findRecentByTopicIdAndOwnerUserId(UUID topicId, UUID ownerUserId, int limit) {
        return entityManager.createQuery(
                        """
                        SELECT l FROM StudyExecutionLogJpaEntity l
                        JOIN StudyPlanJpaEntity p ON p.id = l.planId
                        WHERE l.topicId = :topicId AND p.ownerUserId = :ownerUserId
                        ORDER BY l.executedAt DESC
                        """,
                        StudyExecutionLogJpaEntity.class
                )
                .setParameter("topicId", topicId)
                .setParameter("ownerUserId", ownerUserId)
                .setMaxResults(limit)
                .getResultList()
                .stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public TopicQuestionAggregate aggregateByTopicId(UUID topicId) {
        List<TopicAggregateProjection> rows = jpaRepository.aggregateByTopicId(topicId);
        if (rows.isEmpty()) {
            return TopicQuestionAggregate.empty(topicId);
        }
        TopicAggregateProjection row = rows.getFirst();
        return new TopicQuestionAggregate(
                row.getTopicId(),
                row.getQuestionsDone() != null ? row.getQuestionsDone().intValue() : 0,
                row.getQuestionsCorrect() != null ? row.getQuestionsCorrect().intValue() : 0,
                row.getTotalLogCount() != null ? row.getTotalLogCount() : 0L
        );
    }

    @Override
    public List<StudyExecutionLog> findRecentByTopicId(UUID topicId, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        return jpaRepository
                .findByTopicIdOrderByRecordedAtDescIdDesc(topicId, PageRequest.of(0, limit))
                .stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public Map<UUID, List<StudyExecutionLog>> findRecentByTopicIds(Set<UUID> topicIds, int limitPerTopic) {
        if (topicIds == null || topicIds.isEmpty() || limitPerTopic <= 0) {
            return Map.of();
        }
        List<StudyExecutionLogJpaEntity> rows = jpaRepository.findRecentByTopicIds(topicIds, limitPerTopic);
        Map<UUID, List<StudyExecutionLog>> grouped = new LinkedHashMap<>();
        for (StudyExecutionLogJpaEntity row : rows) {
            grouped.computeIfAbsent(row.getTopicId(), ignored -> new ArrayList<>())
                    .add(mapper.toDomain(row));
        }
        return grouped;
    }

    @Override
    public boolean existsByPlanId(UUID planId) {
        return jpaRepository.existsByPlanId(planId);
    }

    @Override
    public boolean existsByTopicId(UUID topicId) {
        return jpaRepository.existsByTopicId(topicId);
    }

    @Override
    public boolean existsByScheduleId(UUID scheduleId) {
        return jpaRepository.existsByScheduleId(scheduleId);
    }

    @Override
    public boolean existsByScheduledSessionId(UUID scheduledSessionId) {
        return jpaRepository.existsByScheduledSessionId(scheduledSessionId);
    }

    @Override
    public Optional<StudyExecutionLog> findByScheduledSessionId(UUID scheduledSessionId) {
        return jpaRepository.findByScheduledSessionId(scheduledSessionId).map(mapper::toDomain);
    }

    @Override
    @Transactional
    public void deleteByScheduledSessionId(UUID scheduledSessionId) {
        jpaRepository.deleteByScheduledSessionId(scheduledSessionId);
    }

    @Override
    public ExecutionLogPage findByPlanIdFiltered(
            UUID planId,
            UUID topicId,
            UUID scheduleId,
            ExecutionOutcome outcome,
            int page,
            int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));

        StringBuilder whereClause = new StringBuilder(" WHERE l.planId = :planId");
        if (topicId != null) {
            whereClause.append(" AND l.topicId = :topicId");
        }
        if (scheduleId != null) {
            whereClause.append(" AND l.scheduleId = :scheduleId");
        }
        if (outcome != null) {
            whereClause.append(" AND l.outcome = :outcome");
        }

        TypedQuery<Long> countQuery = entityManager.createQuery(
                "SELECT COUNT(l) FROM StudyExecutionLogJpaEntity l" + whereClause,
                Long.class
        );
        TypedQuery<StudyExecutionLogJpaEntity> dataQuery = entityManager.createQuery(
                "SELECT l FROM StudyExecutionLogJpaEntity l" + whereClause + " ORDER BY l.recordedAt DESC, l.id DESC",
                StudyExecutionLogJpaEntity.class
        );

        countQuery.setParameter("planId", planId);
        dataQuery.setParameter("planId", planId);
        if (topicId != null) {
            countQuery.setParameter("topicId", topicId);
            dataQuery.setParameter("topicId", topicId);
        }
        if (scheduleId != null) {
            countQuery.setParameter("scheduleId", scheduleId);
            dataQuery.setParameter("scheduleId", scheduleId);
        }
        if (outcome != null) {
            countQuery.setParameter("outcome", outcome);
            dataQuery.setParameter("outcome", outcome);
        }

        long totalElements = countQuery.getSingleResult();
        int totalPages = totalElements == 0L ? 0 : (int) Math.ceil((double) totalElements / safeSize);

        dataQuery.setFirstResult(safePage * safeSize);
        dataQuery.setMaxResults(safeSize);

        List<StudyExecutionLog> items = dataQuery.getResultList().stream()
                .map(mapper::toDomain)
                .toList();

        return new ExecutionLogPage(items, safePage, safeSize, totalElements, totalPages);
    }
}
