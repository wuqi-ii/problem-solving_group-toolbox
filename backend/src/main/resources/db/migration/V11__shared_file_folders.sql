CREATE TABLE group_file_folder (
    folder_id VARCHAR(36) PRIMARY KEY,
    group_id VARCHAR(36) NOT NULL,
    name VARCHAR(80) NOT NULL,
    CONSTRAINT fk_file_folder_group FOREIGN KEY (group_id) REFERENCES team_group(group_id),
    CONSTRAINT uq_file_folder_name UNIQUE (group_id, name)
);
ALTER TABLE group_file ADD COLUMN folder_id VARCHAR(36);
ALTER TABLE group_file ADD CONSTRAINT fk_file_folder FOREIGN KEY (folder_id) REFERENCES group_file_folder(folder_id);
