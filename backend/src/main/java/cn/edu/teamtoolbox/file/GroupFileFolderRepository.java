package cn.edu.teamtoolbox.file;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface GroupFileFolderRepository extends JpaRepository<GroupFileFolder, String> {
    List<GroupFileFolder> findByGroupIdOrderByName(String groupId);
    boolean existsByGroupIdAndNameIgnoreCase(String groupId, String name);
}
