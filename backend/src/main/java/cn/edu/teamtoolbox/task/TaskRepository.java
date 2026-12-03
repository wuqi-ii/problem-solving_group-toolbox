package cn.edu.teamtoolbox.task;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.time.Instant;

public interface TaskRepository extends JpaRepository<TaskEntity, String> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select t from TaskEntity t where t.id = :id")
    java.util.Optional<TaskEntity> lockById(@org.springframework.data.repository.query.Param("id") String id);

    List<TaskEntity> findAllByGroupIdOrderByCreatedAtDesc(String groupId);
    boolean existsByAttachmentFileId(String attachmentFileId);
    List<TaskEntity> findAllByStatusInAndDueAtBetween(List<TaskStatus> statuses, Instant start, Instant end);
    List<TaskEntity> findAllByStatusInAndDueAtBefore(List<TaskStatus> statuses, Instant dueAt);
}
