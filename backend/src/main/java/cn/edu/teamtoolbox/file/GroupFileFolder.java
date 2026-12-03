package cn.edu.teamtoolbox.file;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "group_file_folder")
public class GroupFileFolder {
    @Id
    @Column(name = "folder_id")
    private String id;
    @Column(name = "group_id")
    private String groupId;
    private String name;

    protected GroupFileFolder() {}

    GroupFileFolder(String groupId, String name) {
        this.id = UUID.randomUUID().toString();
        this.groupId = groupId;
        this.name = name;
    }

    public String getId() { return id; }
    public String getGroupId() { return groupId; }
    public String getName() { return name; }
}
