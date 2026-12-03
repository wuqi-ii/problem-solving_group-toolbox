ALTER TABLE task_item ADD COLUMN attachment_file_id VARCHAR(36);
ALTER TABLE task_item ADD CONSTRAINT fk_task_reference_file FOREIGN KEY (attachment_file_id) REFERENCES group_file(file_id);
