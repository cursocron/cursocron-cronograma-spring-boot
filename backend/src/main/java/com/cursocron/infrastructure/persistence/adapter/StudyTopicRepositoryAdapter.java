package com.cursocron.infrastructure.persistence.adapter;

import com.cursocron.application.port.StudyTopicRepositoryPort;
import com.cursocron.domain.model.ParetoBlock;
import com.cursocron.domain.model.StudyTopic;
import com.cursocron.infrastructure.persistence.entity.StudyTopicJpaEntity;
import com.cursocron.infrastructure.persistence.mapper.StudyTopicPersistenceMapper;
import com.cursocron.infrastructure.persistence.repository.StudyTopicSpringDataRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class StudyTopicRepositoryAdapter implements StudyTopicRepositoryPort {

    private final StudyTopicSpringDataRepository jpaRepository;
    private final StudyTopicPersistenceMapper mapper;
    private final JdbcTemplate jdbcTemplate;

    public StudyTopicRepositoryAdapter(
            StudyTopicSpringDataRepository jpaRepository,
            StudyTopicPersistenceMapper mapper,
            JdbcTemplate jdbcTemplate
    ) {
        this.jpaRepository = jpaRepository;
        this.mapper = mapper;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public StudyTopic save(StudyTopic topic) {
        StudyTopicJpaEntity saved = jpaRepository.saveAndFlush(mapper.toEntity(topic));
        return mapper.toDomain(saved);
    }

    @Override
    public List<StudyTopic> saveAll(List<StudyTopic> topics) {
        List<StudyTopicJpaEntity> entities = topics.stream()
                .map(mapper::toEntity)
                .toList();
        return jpaRepository.saveAllAndFlush(entities).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public Optional<StudyTopic> findById(UUID topicId) {
        return jpaRepository.findById(topicId).map(mapper::toDomain);
    }

    @Override
    public Optional<StudyTopic> findByIdAndOwnerUserId(UUID topicId, UUID ownerUserId) {
        return jpaRepository.findByIdAndOwnerUserId(topicId, ownerUserId).map(mapper::toDomain);
    }

    @Override
    public List<StudyTopic> findByPlanId(UUID planId) {
        return jpaRepository.findByPlanIdOrderByDisplayOrderAscCreatedAtAsc(planId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<StudyTopic> findByPlanIdAndOwnerUserId(UUID planId, UUID ownerUserId) {
        return jpaRepository.findByPlanIdAndOwnerUserId(planId, ownerUserId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<StudyTopic> findByPlanIdAndBlock(UUID planId, ParetoBlock block) {
        return jpaRepository.findByPlanIdAndBlockOrderByDisplayOrderAscCreatedAtAsc(planId, block).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public int findMaxDisplayOrder(UUID planId, ParetoBlock block) {
        return jpaRepository.findMaxDisplayOrder(planId, block);
    }

    @Override
    public boolean hasExecutionHistory(UUID topicId) {
        Boolean exists = jdbcTemplate.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM study_execution_logs WHERE topic_id = ?)",
                Boolean.class,
                topicId
        );
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public Map<UUID, TopicExecutionSummary> findExecutionSummariesByPlanId(UUID planId) {
        Map<UUID, TopicExecutionSummary> map = new HashMap<>();
        jdbcTemplate.query(
                """
                SELECT topic_id,
                       COALESCE(SUM(CASE WHEN outcome = 'CONCLUIDO' THEN questions_done ELSE 0 END), 0) AS done,
                       COALESCE(SUM(CASE WHEN outcome = 'CONCLUIDO' THEN questions_correct ELSE 0 END), 0) AS correct,
                       COUNT(*) AS total_logs
                FROM study_execution_logs
                WHERE plan_id = ?
                GROUP BY topic_id
                """,
                rs -> {
                    UUID topicId = rs.getObject("topic_id", UUID.class);
                    int done = rs.getInt("done");
                    int correct = rs.getInt("correct");
                    long totalLogs = rs.getLong("total_logs");
                    map.put(topicId, new TopicExecutionSummary(topicId, done, correct, totalLogs));
                },
                planId
        );
        return map;
    }

    @Override
    public TopicExecutionSummary findExecutionSummaryByTopicId(UUID topicId) {
        List<TopicExecutionSummary> rows = jdbcTemplate.query(
                """
                SELECT topic_id,
                       COALESCE(SUM(CASE WHEN outcome = 'CONCLUIDO' THEN questions_done ELSE 0 END), 0) AS done,
                       COALESCE(SUM(CASE WHEN outcome = 'CONCLUIDO' THEN questions_correct ELSE 0 END), 0) AS correct,
                       COUNT(*) AS total_logs
                FROM study_execution_logs
                WHERE topic_id = ?
                GROUP BY topic_id
                """,
                (rs, rowNum) -> new TopicExecutionSummary(
                        rs.getObject("topic_id", UUID.class),
                        rs.getInt("done"),
                        rs.getInt("correct"),
                        rs.getLong("total_logs")
                ),
                topicId
        );
        return rows.isEmpty() ? TopicExecutionSummary.empty(topicId) : rows.getFirst();
    }

    @Override
    public void deleteById(UUID topicId) {
        jpaRepository.deleteById(topicId);
        jpaRepository.flush();
    }
}

