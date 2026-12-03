package cn.edu.teamtoolbox.task;

public enum TaskStatus {
    OPEN,
    IN_PROGRESS,
    SUBMITTED,
    NEEDS_CHANGES,
    COMPLETED,
    CANCELLED;

    public static TaskStatus aggregateIndividual(java.util.List<TaskAssignmentEntity> assignments) {
        if (assignments.isEmpty()) return OPEN;
        if (assignments.stream().allMatch(item -> item.getProgress() == COMPLETED)) return COMPLETED;
        if (assignments.stream().anyMatch(item -> item.getProgress() == NEEDS_CHANGES)) return NEEDS_CHANGES;
        if (assignments.stream().allMatch(item -> item.getProgress() == SUBMITTED || item.getProgress() == COMPLETED)) return SUBMITTED;
        if (assignments.stream().allMatch(item -> item.getProgress() == OPEN)) return OPEN;
        return IN_PROGRESS;
    }
}
