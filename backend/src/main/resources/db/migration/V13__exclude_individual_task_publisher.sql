-- Preserve existing submissions and completed reviews; retire outstanding publisher assignments.
CREATE TEMPORARY TABLE publisher_assignment_fix (task_id VARCHAR(36) PRIMARY KEY);
INSERT INTO publisher_assignment_fix
SELECT t.task_id FROM task_item t JOIN task_assignment a
ON a.task_id = t.task_id AND a.user_id = t.created_by
WHERE t.delivery_mode = 'INDIVIDUAL' AND t.status NOT IN ('COMPLETED', 'CANCELLED')
  AND a.status = 'ACTIVE' AND a.progress IN ('OPEN', 'IN_PROGRESS', 'NEEDS_CHANGES');

UPDATE task_assignment a SET status = 'INACTIVE'
WHERE EXISTS (SELECT 1 FROM task_item t JOIN publisher_assignment_fix f ON f.task_id = t.task_id
              WHERE t.task_id = a.task_id AND t.created_by = a.user_id);

UPDATE task_item t SET status = (
    SELECT CASE WHEN COUNT(*) = 0 THEN 'OPEN'
        WHEN SUM(CASE WHEN a.progress = 'COMPLETED' THEN 1 ELSE 0 END) = COUNT(*) THEN 'COMPLETED'
        WHEN SUM(CASE WHEN a.progress = 'NEEDS_CHANGES' THEN 1 ELSE 0 END) > 0 THEN 'NEEDS_CHANGES'
        WHEN SUM(CASE WHEN a.progress IN ('COMPLETED', 'SUBMITTED') THEN 1 ELSE 0 END) = COUNT(*) THEN 'SUBMITTED'
        WHEN SUM(CASE WHEN a.progress = 'OPEN' THEN 1 ELSE 0 END) = COUNT(*) THEN 'OPEN'
        ELSE 'IN_PROGRESS' END
    FROM task_assignment a WHERE a.task_id = t.task_id AND a.status = 'ACTIVE')
WHERE t.task_id IN (SELECT task_id FROM publisher_assignment_fix);
DROP TABLE publisher_assignment_fix;
