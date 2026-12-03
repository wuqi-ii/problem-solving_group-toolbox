package cn.edu.teamtoolbox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.storage.location=target/test-storage")
@AutoConfigureMockMvc
class TaskDeliveryAndFolderTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void supportsIndependentReviewsCollaborativeDeliveryAndGroupFolders() throws Exception {
        JsonNode leader = register("delivery_leader");
        JsonNode first = register("delivery_first");
        JsonNode second = register("delivery_second");
        String firstId = first.at("/user/id").asText();
        String secondId = second.at("/user/id").asText();
        String groupId = send(post("/api/v1/groups"), leader, Map.of("name", "任务交付测试")).get("id").asText();
        String groups = "/api/v1/groups/" + groupId;
        String code = send(post(groups + "/invitations"), leader, Map.of("expiresAt", java.time.Instant.now().plusSeconds(3600).toString(), "maxUses", 1)).get("code").asText();
        send(post("/api/v1/groups/join"), first, Map.of("code", code));
        send(post("/api/v1/groups/join"), second, Map.of("code", code));

        JsonNode all = send(post(groups + "/tasks"), leader,
                Map.of("title", "所有人签到", "priority", "NORMAL", "allMembers", true, "deliveryMode", "INDIVIDUAL"));
        assertThat(all.get("assignees").size()).isEqualTo(2);

        JsonNode individual = send(post(groups + "/tasks"), leader, Map.of(
                "title", "个人报告", "priority", "NORMAL", "assigneeIds", List.of(firstId, secondId),
                "deliveryMode", "INDIVIDUAL"));
        String task = "/api/v1/tasks/" + individual.get("id").asText();
        mvc.perform(post(task + "/start").header("Authorization", token(leader))).andExpect(status().isForbidden());
        mvc.perform(post(task + "/submissions").header("Authorization", token(leader))
                        .contentType("application/json").content("{\"content\":\"发布人提交\"}"))
                .andExpect(status().isForbidden());
        JsonNode firstDelivery = send(post(task + "/submissions"), first, Map.of("content", "第一位的报告"));
        assertThat(firstDelivery.get("status").asText()).isEqualTo("IN_PROGRESS");
        String firstSubmission = firstDelivery.at("/submissions/0/id").asText();
        JsonNode reviewed = send(post(task + "/reviews"), leader,
                Map.of("submissionId", firstSubmission, "decision", "APPROVED"));
        assertThat(progress(reviewed, firstId)).isEqualTo("COMPLETED");
        assertThat(progress(reviewed, secondId)).isEqualTo("OPEN");
        JsonNode secondDelivery = send(post(task + "/submissions"), second, Map.of("content", "第二位的报告"));
        assertThat(secondDelivery.get("submissions").size()).isEqualTo(1);
        String secondSubmission = secondDelivery.at("/submissions/0/id").asText();
        JsonNode returned = send(post(task + "/reviews"), leader,
                Map.of("submissionId", secondSubmission, "decision", "CHANGES_REQUESTED"));
        assertThat(progress(returned, firstId)).isEqualTo("COMPLETED");
        assertThat(progress(returned, secondId)).isEqualTo("NEEDS_CHANGES");
        JsonNode revision = send(post(task + "/submissions"), second, Map.of("content", "第二位的修订"));
        JsonNode done = send(post(task + "/reviews"), leader,
                Map.of("submissionId", revision.at("/submissions/0/id").asText(), "decision", "APPROVED"));
        assertThat(done.get("status").asText()).isEqualTo("COMPLETED");

        JsonNode shared = send(post(groups + "/tasks"), leader, Map.of(
                "title", "合作报告", "priority", "NORMAL", "assigneeIds", List.of(firstId, secondId),
                "deliveryMode", "COLLABORATIVE", "coordinatorId", firstId));
        String sharedTask = "/api/v1/tasks/" + shared.get("id").asText();
        JsonNode part = send(post(sharedTask + "/submissions"), first, Map.of("content", "大纲"));
        assertThat(part.get("canFinalize").asBoolean()).isFalse();
        assertThat(part.at("/submissions/0/finalDelivery").asBoolean()).isFalse();
        send(post(sharedTask + "/submissions"), second, Map.of("content", "数据"));
        mvc.perform(post(sharedTask + "/submissions").header("Authorization", token(second))
                        .contentType("application/json").content("{\"content\":\"越权汇总\",\"finalDelivery\":true}"))
                .andExpect(status().isConflict());
        JsonNode finalWork = send(post(sharedTask + "/submissions"), first, Map.of("content", "最终稿", "finalDelivery", true));
        assertThat(finalWork.get("status").asText()).isEqualTo("SUBMITTED");
        assertThat(finalWork.get("submissions").size()).isEqualTo(3);
        JsonNode accepted = send(post(sharedTask + "/reviews"), leader,
                Map.of("submissionId", finalWork.at("/latestSubmission/id").asText(), "decision", "APPROVED"));
        assertThat(accepted.get("status").asText()).isEqualTo("COMPLETED");

        String folderId = send(post(groups + "/file-folders"), first, Map.of("name", "课程资料")).get("id").asText();
        JsonNode uploaded = send(multipart(groups + "/files").file(
                new MockMultipartFile("file", "notes.txt", "text/plain", new byte[] {65})).param("folderId", folderId), first, null);
        assertThat(uploaded.get("folderId").asText()).isEqualTo(folderId);
        String move = "/api/v1/files/" + uploaded.get("id").asText() + "/folder";
        mvc.perform(patch(move).header("Authorization", token(second)).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        send(patch(move), first, Map.of());
        assertThat(send(get(groups + "/files"), first, null).at("/0/folderId").isNull()).isTrue();

        String uploadedId = uploaded.get("id").asText();
        JsonNode withAttachment = send(post(groups + "/tasks"), leader, Map.of(
                "title", "带参考资料", "priority", "NORMAL", "assigneeIds", List.of(firstId),
                "deliveryMode", "INDIVIDUAL", "attachmentFileId", uploadedId));
        assertThat(withAttachment.get("attachmentName").asText()).isEqualTo("notes.txt");
        mvc.perform(get("/api/v1/files/" + uploadedId + "/download").header("Authorization", token(second)))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/v1/files/" + uploadedId).header("Authorization", token(first)))
                .andExpect(status().isConflict());
        JsonNode edited = send(patch("/api/v1/tasks/" + withAttachment.get("id").asText()), leader, Map.of(
                "title", "移除参考资料", "priority", "NORMAL", "assigneeIds", List.of(firstId), "clearAttachment", true));
        assertThat(edited.get("attachmentFileId").isNull()).isTrue();

        String otherGroup = send(post("/api/v1/groups"), second, Map.of("name", "另一个组")).get("id").asText();
        String otherFolder = send(post("/api/v1/groups/" + otherGroup + "/file-folders"), second, Map.of("name", "其他资料"))
                .get("id").asText();
        mvc.perform(patch(move).header("Authorization", token(first)).contentType("application/json")
                        .content(json.writeValueAsString(Map.of("folderId", otherFolder))))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/groups/" + otherGroup + "/tasks").header("Authorization", token(second))
                        .contentType("application/json").content(json.writeValueAsString(Map.of(
                                "title", "跨组引用", "priority", "NORMAL", "assigneeIds", List.of(secondId),
                                "deliveryMode", "INDIVIDUAL", "attachmentFileId", uploadedId))))
                .andExpect(status().isBadRequest());
    }

    private JsonNode register(String account) throws Exception {
        return send(post("/api/v1/auth/register"), null, Map.of("account", account, "password", "password123", "nickname", account));
    }

    private String token(JsonNode auth) {
        return "Bearer " + auth.get("accessToken").asText();
    }

    private JsonNode send(MockHttpServletRequestBuilder request, JsonNode auth, Object body) throws Exception {
        if (auth != null) request.header("Authorization", token(auth));
        if (body != null) request.contentType("application/json").content(json.writeValueAsString(body));
        return json.readTree(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray()).get("data");
    }

    private String progress(JsonNode task, String userId) {
        for (JsonNode assignment : task.get("assignees")) {
            if (assignment.get("userId").asText().equals(userId)) return assignment.get("progress").asText();
        }
        throw new IllegalArgumentException("Assignment not found");
    }
}
