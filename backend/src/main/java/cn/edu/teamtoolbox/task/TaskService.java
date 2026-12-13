package cn.edu.teamtoolbox.task;

import cn.edu.teamtoolbox.common.error.BusinessException;
import cn.edu.teamtoolbox.common.error.ErrorCode;
import cn.edu.teamtoolbox.group.GroupAuthorizationService;
import cn.edu.teamtoolbox.group.GroupMembershipRepository;
import cn.edu.teamtoolbox.file.GroupFileEntity;
import cn.edu.teamtoolbox.file.GroupFileRepository;
import cn.edu.teamtoolbox.permission.PermissionType;
import cn.edu.teamtoolbox.notification.NotificationService;
import cn.edu.teamtoolbox.user.UserEntity;
import cn.edu.teamtoolbox.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.UUID;

@Service
public class TaskService {
    private final TaskRepository taskRepository;
    private final TaskAssignmentRepository assignmentRepository;
    private final TaskSubmissionRepository submissionRepository;
    private final TaskReviewRepository reviewRepository;
    private final GroupMembershipRepository membershipRepository;
    private final GroupAuthorizationService authorizationService;
    private final UserRepository userRepository;
    private final GroupFileRepository fileRepository;
    private final NotificationService notificationService;

    public TaskService(
            TaskRepository taskRepository,
            TaskAssignmentRepository assignmentRepository,
            TaskSubmissionRepository submissionRepository,
            TaskReviewRepository reviewRepository,
            GroupMembershipRepository membershipRepository,
            GroupAuthorizationService authorizationService,
            UserRepository userRepository,
            GroupFileRepository fileRepository,
            NotificationService notificationService
    ) {
        this.taskRepository = taskRepository;
        this.assignmentRepository = assignmentRepository;
        this.submissionRepository = submissionRepository;
        this.reviewRepository = reviewRepository;
        this.membershipRepository = membershipRepository;
        this.authorizationService = authorizationService;
        this.userRepository = userRepository;
        this.fileRepository = fileRepository;
        this.notificationService = notificationService;
    }

    @Transactional
    public TaskView create(String groupId, String requesterId, CreateTaskRequest request) {
        authorizationService.requireLeaderOrPermission(groupId, requesterId, PermissionType.TASK_CREATE);
        if (request.dueAt() != null && request.dueAt().isBefore(Instant.now())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "截止时间必须晚于当前时间");
        }
        List<String> assigneeIds = request.allMembers()
                ? membershipRepository.findAllByGroupIdAndStatus(groupId, "ACTIVE").stream().map(item -> item.getUserId())
                        .filter(id -> !requesterId.equals(id)).toList()
                : new LinkedHashSet<>(request.assigneeIds() == null ? List.<String>of() : request.assigneeIds()).stream().toList();
        validateAssignees(groupId, assigneeIds);
        TaskDeliveryMode mode = request.deliveryMode() == null ? TaskDeliveryMode.LEGACY : request.deliveryMode();
        validatePublisherAssignment(mode, requesterId, assigneeIds);
        validateCoordinator(mode, request.coordinatorId(), assigneeIds);

        TaskEntity task = taskRepository.save(new TaskEntity(
                groupId, request.title().trim(), normalize(request.description()), request.priority(),
                requesterId, request.dueAt()));
        task.configureDelivery(mode, mode == TaskDeliveryMode.COLLABORATIVE ? request.coordinatorId() : null);
        task.setAttachmentFileId(validateAttachment(groupId, request.attachmentFileId()));
        assignmentRepository.saveAll(assigneeIds.stream()
                .map(userId -> new TaskAssignmentEntity(task.getId(), userId)).toList());
        assigneeIds.stream().filter(userId -> !userId.equals(requesterId)).forEach(userId ->
                notificationService.create(userId, "task-assigned:" + task.getId(), "TASK_ASSIGNED",
                        "你有一个新任务", task.getTitle(), "/tasks?group=" + task.getGroupId() + "&item=" + task.getId()));
        return toView(task, requesterId);
    }

    @Transactional(readOnly = true)
    public List<TaskView> listByGroup(String groupId, String requesterId) {
        authorizationService.requireMember(groupId, requesterId);
        return taskRepository.findAllByGroupIdOrderByCreatedAtDesc(groupId).stream()
                .map(task -> toView(task, requesterId)).toList();
    }

    @Transactional
    public TaskView update(String taskId, String requesterId, UpdateTaskRequest request) {
        TaskEntity task = requireTask(taskId);
        authorizationService.requireMember(task.getGroupId(), requesterId);
        if (!canEditAsPublisher(task, requesterId)) {
            authorizationService.requireLeaderOrPermission(task.getGroupId(), requesterId, PermissionType.TASK_CREATE);
        }
        if (!editableStatus(task)) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前任务状态不允许修改");
        }
        if (request.dueAt() != null && request.dueAt().isBefore(Instant.now())) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "截止时间必须晚于当前时间");
        }
        List<String> assigneeIds = new LinkedHashSet<>(request.assigneeIds()).stream().toList();
        validateAssignees(task.getGroupId(), assigneeIds);
        String coordinator = request.coordinatorId() == null ? task.getCoordinatorId() : request.coordinatorId();
        validatePublisherAssignment(task.getDeliveryMode(), task.getCreatedBy(), assigneeIds);
        validateCoordinator(task.getDeliveryMode(), coordinator, assigneeIds);
        task.configureDelivery(task.getDeliveryMode(), coordinator);
        if (request.attachmentFileId() != null || request.clearAttachment()) {
            task.setAttachmentFileId(validateAttachment(task.getGroupId(), request.attachmentFileId()));
        }
        task.update(request.title().trim(), normalize(request.description()), request.priority(), request.dueAt());

        Map<String, TaskAssignmentEntity> existing = assignmentRepository.findAllByTaskId(taskId).stream()
                .collect(Collectors.toMap(TaskAssignmentEntity::getUserId, Function.identity()));
        existing.values().stream().filter(item -> !assigneeIds.contains(item.getUserId()))
                .forEach(TaskAssignmentEntity::deactivate);
        assigneeIds.forEach(userId -> {
            TaskAssignmentEntity assignment = existing.get(userId);
            if (assignment == null) {
                assignmentRepository.save(new TaskAssignmentEntity(taskId, userId));
                notificationService.create(userId, "task-assigned:" + taskId, "TASK_ASSIGNED",
                        "你有一个新任务", task.getTitle(), "/tasks?group=" + task.getGroupId() + "&item=" + task.getId());
            } else if (!"ACTIVE".equals(assignment.getStatus())) {
                assignment.activate();
            }
        });
        if (task.getDeliveryMode() == TaskDeliveryMode.INDIVIDUAL) updateIndividualStatus(task);
        String updateEvent = "task-updated:" + taskId + ":" + UUID.randomUUID();
        existing.values().stream()
                .filter(item -> assigneeIds.contains(item.getUserId()))
                .filter(item -> !item.getUserId().equals(requesterId))
                .forEach(item -> notificationService.create(
                        item.getUserId(), updateEvent, "TASK_UPDATED",
                        "任务内容已更新", task.getTitle(), "/tasks?group=" + task.getGroupId() + "&item=" + task.getId()));
        return toView(task, requesterId);
    }

    @Transactional
    public TaskView cancel(String taskId, String requesterId) {
        TaskEntity task = requireTask(taskId);
        authorizationService.requireLeaderOrPermission(task.getGroupId(), requesterId, PermissionType.TASK_CREATE);
        if (!List.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS, TaskStatus.NEEDS_CHANGES).contains(task.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前任务状态不允许取消");
        }
        List<TaskAssignmentEntity> assignments = assignmentRepository.findAllByTaskIdAndStatus(taskId, "ACTIVE");
        task.setStatus(TaskStatus.CANCELLED);
        assignments.forEach(assignment -> {
            notificationService.create(assignment.getUserId(), "task-cancelled:" + taskId,
                    "TASK_CANCELLED", "任务已取消", task.getTitle(), "/tasks?group=" + task.getGroupId() + "&item=" + task.getId());
        });
        return toView(task, requesterId);
    }

    @Transactional
    public TaskView start(String taskId, String requesterId) {
        TaskEntity task = requireTask(taskId);
        authorizationService.requireMember(task.getGroupId(), requesterId);
        TaskAssignmentEntity assignment = requireAssignee(taskId, requesterId);
        if (task.getDeliveryMode() != TaskDeliveryMode.LEGACY) {
            if (!isAcceptingWork(task) || !List.of(TaskStatus.OPEN, TaskStatus.NEEDS_CHANGES).contains(assignment.getProgress())) {
                throw new BusinessException(ErrorCode.CONFLICT, "当前个人进度无法开始");
            }
            assignment.setProgress(TaskStatus.IN_PROGRESS);
            if (task.getDeliveryMode() == TaskDeliveryMode.INDIVIDUAL) updateIndividualStatus(task);
            else if (task.getStatus() == TaskStatus.OPEN) task.setStatus(TaskStatus.IN_PROGRESS);
            return toView(task, requesterId);
        }
        if (task.getStatus() != TaskStatus.OPEN && task.getStatus() != TaskStatus.NEEDS_CHANGES) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前任务状态无法开始");
        }
        task.setStatus(TaskStatus.IN_PROGRESS);
        return toView(task, requesterId);
    }

    @Transactional
    public TaskView submit(String taskId, String requesterId, SubmitTaskRequest request) {
        TaskEntity task = requireTask(taskId);
        authorizationService.requireMember(task.getGroupId(), requesterId);
        TaskAssignmentEntity assignment = requireAssignee(taskId, requesterId);
        boolean collaborative = task.getDeliveryMode() == TaskDeliveryMode.COLLABORATIVE;
        boolean finalDelivery = !collaborative || request.finalDelivery();
        if (!isAcceptingWork(task) || (collaborative && finalDelivery
                ? !canFinalize(task, requesterId, activeAssignments(task))
                : !canSubmitWork(task, assignment))) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前进度无法提交");
        }
        int version = submissionRepository.findTopByTaskIdOrderByVersionNoDesc(taskId)
                .map(item -> item.getVersionNo() + 1).orElse(1);
        String attachmentFileId = validateAttachment(task.getGroupId(), request.attachmentFileId());
        TaskSubmissionEntity submission = new TaskSubmissionEntity(
                taskId, requesterId, version, request.content().trim(), attachmentFileId);
        submission.setFinalDelivery(finalDelivery);
        submissionRepository.save(submission);
        if (task.getDeliveryMode() == TaskDeliveryMode.INDIVIDUAL) {
            assignment.setProgress(TaskStatus.SUBMITTED);
            updateIndividualStatus(task);
        } else if (finalDelivery) {
            task.setStatus(TaskStatus.SUBMITTED);
        } else {
            assignment.setProgress(TaskStatus.SUBMITTED);
            if (task.getStatus() == TaskStatus.OPEN) task.setStatus(TaskStatus.IN_PROGRESS);
        }
        return toView(task, requesterId);
    }

    @Transactional
    public TaskView review(String taskId, String requesterId, ReviewTaskRequest request) {
        TaskEntity task = requireTask(taskId);
        authorizationService.requireLeaderOrPermission(task.getGroupId(), requesterId, PermissionType.TASK_REVIEW);
        boolean individual = task.getDeliveryMode() == TaskDeliveryMode.INDIVIDUAL;
        if (task.getStatus() == TaskStatus.CANCELLED || (!individual && task.getStatus() != TaskStatus.SUBMITTED)) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前任务没有可审核的成果");
        }
        TaskSubmissionEntity submission = request.submissionId() == null && !individual
                ? submissionRepository.findTopByTaskIdOrderByVersionNoDesc(taskId).orElse(null)
                : request.submissionId() == null ? null : submissionRepository.findById(request.submissionId()).orElse(null);
        if (submission == null || !taskId.equals(submission.getTaskId()) || !submission.isFinalDelivery()) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "请选择本任务的待审核成果");
        }
        TaskAssignmentEntity reviewedAssignment = individual ? requireAssignee(taskId, submission.getSubmittedBy()) : null;
        var versions = submissionRepository.findAllByTaskIdOrderByVersionNoDesc(taskId);
        boolean latest = versions.stream().filter(TaskSubmissionEntity::isFinalDelivery)
                .filter(item -> !individual || item.getSubmittedBy().equals(submission.getSubmittedBy()))
                .findFirst().map(item -> item.getId().equals(submission.getId())).orElse(false);
        if (!latest || (individual && reviewedAssignment.getProgress() != TaskStatus.SUBMITTED)) {
            throw new BusinessException(ErrorCode.CONFLICT, "此成果已更新或不再待审核");
        }
        if (reviewRepository.findBySubmissionId(submission.getId()).isPresent()) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前提交版本已经审核");
        }
        reviewRepository.save(new TaskReviewEntity(
                taskId, submission.getId(), requesterId, request.decision(), normalize(request.comment())));
        if (request.decision() == ReviewDecision.APPROVED && submission.getAttachmentFileId() != null) {
            fileRepository.findById(submission.getAttachmentFileId())
                    .ifPresent(file -> file.setCategory("TASK_RESULT"));
        }
        TaskStatus resultStatus = request.decision() == ReviewDecision.APPROVED
                ? TaskStatus.COMPLETED : TaskStatus.NEEDS_CHANGES;
        if (individual) {
            reviewedAssignment.setProgress(resultStatus);
            updateIndividualStatus(task);
        } else {
            task.setStatus(resultStatus);
        }
        String result = request.decision() == ReviewDecision.APPROVED ? "已通过" : "需要修改";
        notificationService.create(submission.getSubmittedBy(), "task-reviewed:" + submission.getId(),
                "TASK_REVIEWED", "任务审核结果：" + result, task.getTitle(), "/tasks?group=" + task.getGroupId() + "&item=" + task.getId());
        return toView(task, requesterId);
    }

    public record ReviewMaterial(String title, String requirements, String submission, boolean hasAttachments) {}

    @Transactional(readOnly = true)
    public ReviewMaterial reviewMaterial(String taskId, String submissionId, String requesterId) {
        TaskEntity task = requireTask(taskId);
        authorizationService.requireLeaderOrPermission(task.getGroupId(), requesterId, PermissionType.TASK_REVIEW);
        var submission = toView(task, requesterId).submissions().stream()
                .filter(item -> item.id().equals(submissionId) && item.canReview())
                .findFirst().orElseThrow(() -> new BusinessException(ErrorCode.CONFLICT, "该版本已无法审核"));
        return new ReviewMaterial(task.getTitle(), task.getDescription(), submission.content(),
                task.getAttachmentFileId() != null || submission.attachmentFileId() != null);
    }

    private TaskView toView(TaskEntity task, String requesterId) {
        List<TaskAssignmentEntity> allAssignments = assignmentRepository.findAllByTaskId(task.getId());
        Map<String, UserEntity> users = userRepository.findAllById(
                        allAssignments.stream().map(TaskAssignmentEntity::getUserId).toList()).stream()
                .collect(Collectors.toMap(UserEntity::getId, Function.identity()));
        List<TaskAssigneeView> assignees = allAssignments.stream()
                .filter(item -> "ACTIVE".equals(item.getStatus()))
                .filter(item -> users.containsKey(item.getUserId()))
                .map(item -> new TaskAssigneeView(item.getUserId(), users.get(item.getUserId()).getNickname(), item.getProgress()))
                .toList();
        List<TaskAssigneeView> historicalAssignees = allAssignments.stream()
                .filter(item -> !"ACTIVE".equals(item.getStatus()))
                .filter(item -> users.containsKey(item.getUserId()))
                .map(item -> new TaskAssigneeView(item.getUserId(), users.get(item.getUserId()).getNickname(), item.getProgress()))
                .toList();
        boolean individual = task.getDeliveryMode() == TaskDeliveryMode.INDIVIDUAL;
        boolean reviewer = authorizationService.isLeaderOrHas(task.getGroupId(), requesterId, PermissionType.TASK_REVIEW);
        var assignment = allAssignments.stream().filter(item -> "ACTIVE".equals(item.getStatus()))
                .filter(item -> requesterId.equals(item.getUserId())).findFirst().orElse(null);
        var active = allAssignments.stream().filter(item -> "ACTIVE".equals(item.getStatus())).toList();
        TaskStatus effectiveStatus = individual && task.getStatus() != TaskStatus.CANCELLED
                ? TaskStatus.aggregateIndividual(active) : task.getStatus();
        var versions = submissionRepository.findAllByTaskIdOrderByVersionNoDesc(task.getId());
        var pendingUsers = active.stream().filter(item -> item.getProgress() == TaskStatus.SUBMITTED)
                .map(TaskAssignmentEntity::getUserId).collect(Collectors.toSet());
        var seen = new java.util.HashSet<String>();
        List<TaskSubmissionView> submissions = versions.stream()
                .filter(item -> !individual || reviewer || requesterId.equals(item.getSubmittedBy()))
                .map(item -> {
                    boolean pending = item.isFinalDelivery() && (individual
                            ? seen.add(item.getSubmittedBy()) && pendingUsers.contains(item.getSubmittedBy())
                            : seen.add(task.getId()) && effectiveStatus == TaskStatus.SUBMITTED);
                    return toSubmissionView(item, reviewer && effectiveStatus != TaskStatus.CANCELLED && pending);
                }).toList();
        TaskSubmissionView latest = submissions.stream().filter(TaskSubmissionView::finalDelivery).findFirst().orElse(null);
        boolean canReview = submissions.stream().anyMatch(TaskSubmissionView::canReview);
        boolean canManage = !List.of(TaskStatus.COMPLETED, TaskStatus.CANCELLED, TaskStatus.SUBMITTED)
                .contains(task.getStatus())
                && authorizationService.isLeaderOrHas(task.getGroupId(), requesterId, PermissionType.TASK_CREATE);
        boolean overdue = task.getDueAt() != null && task.getDueAt().isBefore(Instant.now())
                && !List.of(TaskStatus.COMPLETED, TaskStatus.CANCELLED).contains(effectiveStatus);
        String attachmentName = task.getAttachmentFileId() == null ? null
                : fileRepository.findById(task.getAttachmentFileId()).map(GroupFileEntity::getDisplayName).orElse(null);
        return new TaskView(
                task.getId(), task.getGroupId(), task.getTitle(), task.getDescription(), task.getPriority(),
                effectiveStatus, task.getCreatedBy(), task.getCreatedAt(), task.getDueAt(), assignees, historicalAssignees,
                latest, submissions,
                task.getDeliveryMode(), task.getCoordinatorId(), task.getAttachmentFileId(), attachmentName,
                canFinalize(task, requesterId, active),
                false,
                assignment != null && isAcceptingWork(task) && canSubmitWork(task, assignment),
                canReview, canManage, canManage || (editableStatus(task) && canEditAsPublisher(task, requesterId)), overdue);
    }

    private TaskSubmissionView toSubmissionView(TaskSubmissionEntity submission, boolean canReview) {
        TaskReviewEntity review = reviewRepository.findBySubmissionId(submission.getId()).orElse(null);
        GroupFileEntity attachment = submission.getAttachmentFileId() == null ? null
                : fileRepository.findById(submission.getAttachmentFileId()).orElse(null);
        return new TaskSubmissionView(
                submission.getId(), submission.getVersionNo(), submission.getContent(),
                submission.getAttachmentFileId(), attachment == null ? null : attachment.getDisplayName(),
                submission.getSubmittedBy(), submission.getSubmittedAt(),
                review == null ? null : review.getDecision(),
                review == null ? null : review.getComment(),
                submission.isFinalDelivery(), canReview && review == null,
                review == null ? null : review.getReviewedAt());
    }

    private TaskEntity requireTask(String taskId) {
        return taskRepository.lockById(taskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "任务不存在"));
    }

    private TaskAssignmentEntity requireAssignee(String taskId, String userId) {
        return assignmentRepository.findAllByTaskIdAndStatus(taskId, "ACTIVE").stream()
                .filter(item -> userId.equals(item.getUserId())).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN, "你不是该任务的执行人"));
    }

    private List<TaskAssignmentEntity> activeAssignments(TaskEntity task) {
        return assignmentRepository.findAllByTaskIdAndStatus(task.getId(), "ACTIVE");
    }

    private boolean isAcceptingWork(TaskEntity task) {
        return task.getDeliveryMode() == TaskDeliveryMode.INDIVIDUAL
                ? task.getStatus() != TaskStatus.CANCELLED
                : List.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS, TaskStatus.NEEDS_CHANGES).contains(task.getStatus());
    }

    private boolean canSubmitWork(TaskEntity task, TaskAssignmentEntity assignment) {
        if (task.getDeliveryMode() == TaskDeliveryMode.INDIVIDUAL && task.getCreatedBy().equals(assignment.getUserId())) return false;
        return switch (task.getDeliveryMode()) {
            case LEGACY, COLLABORATIVE -> true;
            case INDIVIDUAL -> List.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS, TaskStatus.NEEDS_CHANGES)
                    .contains(assignment.getProgress());
        };
    }

    private boolean canFinalize(TaskEntity task, String requesterId, List<TaskAssignmentEntity> assignments) {
        return task.getDeliveryMode() == TaskDeliveryMode.COLLABORATIVE && isAcceptingWork(task)
                && requesterId.equals(task.getCoordinatorId())
                && assignments.stream().anyMatch(item -> requesterId.equals(item.getUserId()))
                && assignments.stream().allMatch(item -> item.getProgress() == TaskStatus.SUBMITTED);
    }

    private void updateIndividualStatus(TaskEntity task) {
        task.setStatus(TaskStatus.aggregateIndividual(activeAssignments(task)));
    }

    private boolean editableStatus(TaskEntity task) {
        return List.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS, TaskStatus.NEEDS_CHANGES).contains(task.getStatus());
    }

    private boolean canEditAsPublisher(TaskEntity task, String userId) {
        return task.getDeliveryMode() == TaskDeliveryMode.COLLABORATIVE && task.getCreatedBy().equals(userId);
    }

    private void validatePublisherAssignment(TaskDeliveryMode mode, String publisher, List<String> assignees) {
        if (mode == TaskDeliveryMode.INDIVIDUAL && assignees.contains(publisher)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "独立提交任务不能将发布人设为执行人");
        }
    }

    private void validateCoordinator(TaskDeliveryMode mode, String coordinatorId, List<String> assignees) {
        if (mode == TaskDeliveryMode.COLLABORATIVE && (assignees.size() < 2 || coordinatorId == null || !assignees.contains(coordinatorId))) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "协作任务至少需要两名执行人，并从中选择汇总人");
        }
    }

    private void validateAssignees(String groupId, List<String> assigneeIds) {
        if (assigneeIds.isEmpty()) throw new BusinessException(ErrorCode.INVALID_ARGUMENT, "请选择至少一名执行人");
        assigneeIds.forEach(userId -> membershipRepository
                .findByGroupIdAndUserIdAndStatus(groupId, userId, "ACTIVE")
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_ARGUMENT, "被指派人不是小组成员")));
    }

    private String validateAttachment(String groupId, String requestedId) {
        String fileId = normalize(requestedId);
        if (fileId != null) {
            fileRepository.findById(fileId)
                    .filter(file -> "ACTIVE".equals(file.getStatus()) && groupId.equals(file.getGroupId()))
                    .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_ARGUMENT, "附件不属于当前小组或已被删除"));
        }
        return fileId;
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
