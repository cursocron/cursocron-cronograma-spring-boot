package com.cursocron.interfaces.rest;

import com.cursocron.application.port.CurrentUserIdProvider;
import com.cursocron.application.usecase.SessionExecutionService;
import com.cursocron.application.usecase.SessionExecutionService.PunctualCheckInCommand;
import com.cursocron.application.usecase.StudyTopicManagementService;
import com.cursocron.interfaces.rest.dto.ArchiveTopicRequest;
import com.cursocron.interfaces.rest.dto.CheckInResultResponse;
import com.cursocron.interfaces.rest.dto.CreateTopicRequest;
import com.cursocron.interfaces.rest.dto.PunctualCheckInRequest;
import com.cursocron.interfaces.rest.dto.ReorderTopicsRequest;
import com.cursocron.interfaces.rest.dto.StudyTopicResponse;
import com.cursocron.interfaces.rest.dto.UpdateTopicRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class TopicController {

    private final StudyTopicManagementService topicService;
    private final SessionExecutionService sessionExecutionService;
    private final CurrentUserIdProvider currentUserIdProvider;

    public TopicController(
            StudyTopicManagementService topicService,
            SessionExecutionService sessionExecutionService,
            CurrentUserIdProvider currentUserIdProvider
    ) {
        this.topicService = topicService;
        this.sessionExecutionService = sessionExecutionService;
        this.currentUserIdProvider = currentUserIdProvider;
    }

    @PostMapping("/plans/{planId}/topics")
    @ResponseStatus(HttpStatus.CREATED)
    public StudyTopicResponse addTopic(
            @PathVariable UUID planId,
            @Valid @RequestBody CreateTopicRequest req
    ) {
        var created = topicService.createTopic(
                currentUserIdProvider.getCurrentUserId(),
                planId,
                req.block(),
                req.subject(),
                req.title(),
                req.priority(),
                req.displayOrder(),
                req.recommendedAction(),
                req.questionGoal()
        );
        return StudyTopicResponse.from(created);
    }

    @PatchMapping("/plans/{planId}/topics/reorder")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reorderTopics(
            @PathVariable UUID planId,
            @Valid @RequestBody ReorderTopicsRequest req
    ) {
        topicService.reorderTopics(currentUserIdProvider.getCurrentUserId(), planId, req.block(), req.orderedTopicIds());
    }

    @PutMapping("/topics/{topicId}")
    public StudyTopicResponse editTopic(
            @PathVariable UUID topicId,
            @Valid @RequestBody UpdateTopicRequest req
    ) {
        var updated = topicService.updateTopic(
                currentUserIdProvider.getCurrentUserId(),
                topicId,
                req.block(),
                req.subject(),
                req.title(),
                req.priority(),
                req.displayOrder(),
                req.recommendedAction(),
                req.questionGoal(),
                req.status()
        );
        return StudyTopicResponse.from(updated);
    }

    @PatchMapping("/topics/{topicId}/archive")
    public StudyTopicResponse setArchived(
            @PathVariable UUID topicId,
            @Valid @RequestBody ArchiveTopicRequest req
    ) {
        var updated = topicService.archiveTopic(currentUserIdProvider.getCurrentUserId(), topicId, req.archived());
        return StudyTopicResponse.from(updated);
    }

    @DeleteMapping("/topics/{topicId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeTopic(@PathVariable UUID topicId) {
        topicService.deleteTopic(currentUserIdProvider.getCurrentUserId(), topicId);
    }

    @PostMapping("/topics/{topicId}/punctual-check-ins")
    @ResponseStatus(HttpStatus.CREATED)
    public CheckInResultResponse recordPunctualCheckIn(
            @PathVariable UUID topicId,
            @Valid @RequestBody PunctualCheckInRequest req
    ) {
        PunctualCheckInCommand cmd = new PunctualCheckInCommand(
                req.actualStartAt(),
                req.actualEndAt(),
                req.questionsDone(),
                req.questionsCorrect(),
                req.resultingTopicStatus()
        );
        return CheckInResultResponse.from(
                sessionExecutionService.recordPunctualStudy(currentUserIdProvider.getCurrentUserId(), topicId, cmd)
        );
    }
}

