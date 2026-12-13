package cn.edu.teamtoolbox.task;

import java.time.Instant;
import java.util.List;

public record TaskView(
        String id,
        String groupId,
        String title,
        String description,
        TaskPriority priority,
        TaskStatus status,
        String createdBy,
        Instant createdAt, Instant dueAt,
        List<TaskAssigneeView> assignees,
        List<TaskAssigneeView> historicalAssignees,
        TaskSubmissionView latestSubmission,
        List<TaskSubmissionView> submissions,
        TaskDeliveryMode deliveryMode,
        String coordinatorId,
        String attachmentFileId,
        String attachmentName,
        boolean canFinalize,
        boolean canStart,
        boolean canSubmit,
        boolean canReview,
        boolean canManage,
        boolean canEdit,
        boolean overdue
) {
}
