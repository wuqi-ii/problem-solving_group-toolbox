package cn.edu.teamtoolbox.agent;

import cn.edu.teamtoolbox.common.api.ApiResponse;
import cn.edu.teamtoolbox.common.error.BusinessException;
import cn.edu.teamtoolbox.common.error.ErrorCode;
import cn.edu.teamtoolbox.security.CurrentUserPrincipal;
import cn.edu.teamtoolbox.task.TaskService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import java.net.http.*;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@RestController
public class ReviewAdviceController {
    private final TaskService tasks;
    private final ObjectMapper json;
    private final String key;
    private final String reviewInstructions;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    public ReviewAdviceController(TaskService tasks, ObjectMapper json, @Value("${DEEPSEEK_API_KEY:}") String key) throws IOException {
        this.tasks = tasks;
        this.json = json;
        this.key = key;
        this.reviewInstructions = new ClassPathResource("skills/review-feedback/SKILL.md")
                .getContentAsString(StandardCharsets.UTF_8);
    }

    @PostMapping("/api/v1/tasks/{taskId}/submissions/{submissionId}/review-advice")
    public ApiResponse<String> advise(@PathVariable String taskId, @PathVariable String submissionId,
                                      @AuthenticationPrincipal CurrentUserPrincipal principal) {
        var material = tasks.reviewMaterial(taskId, submissionId, principal.id());
        if (key.isBlank()) throw unavailable("服务端尚未配置审核助手密钥");
        try {
            var messages = List.of(Map.of("role", "system", "content",
                    reviewInstructions),
                    Map.of("role", "user", "content", json.writeValueAsString(material)));
            var body = Map.of("model", "deepseek-flash", "messages", messages,
                    "thinking", Map.of("type", "disabled"), "max_tokens", 700);
            var request = HttpRequest.newBuilder(URI.create("https://api.deepseek.com/chat/completions"))
                    .timeout(Duration.ofSeconds(40)).header("Authorization", "Bearer " + key)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw unavailable("DeepSeek 暂不可用，请检查服务端密钥、余额或稍后重试");
            var advice = json.readTree(response.body()).at("/choices/0/message/content").asText("").strip();
            if (advice.isEmpty()) throw unavailable("模型未返回建议，请重试");
            return ApiResponse.ok(advice);
        } catch (IOException e) {
            throw unavailable("连接 DeepSeek 失败，请稍后重试");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable("生成建议已中断");
        }
    }

    private BusinessException unavailable(String message) {
        return new BusinessException(ErrorCode.INTERNAL_ERROR, message);
    }
}
