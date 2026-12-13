package cn.edu.teamtoolbox.agent;

import cn.edu.teamtoolbox.common.api.ApiResponse;
import cn.edu.teamtoolbox.security.CurrentUserPrincipal;
import cn.edu.teamtoolbox.task.TaskService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;

import java.util.Map;

@RestController
public class ReviewAdviceController {
    private final TaskService tasks;
    private final String reviewInstructions;
    private final DeepSeekClient client;

    public ReviewAdviceController(TaskService tasks, DeepSeekClient client) throws IOException {
        this.tasks = tasks;
        this.client = client;
        this.reviewInstructions = new ClassPathResource("skills/review-feedback/SKILL.md")
                .getContentAsString(StandardCharsets.UTF_8);
    }

    @PostMapping("/api/v1/tasks/{taskId}/submissions/{submissionId}/review-advice")
    public ApiResponse<String> advise(@PathVariable String taskId, @PathVariable String submissionId,
                                      @AuthenticationPrincipal CurrentUserPrincipal principal) {
        var material = tasks.reviewMaterial(taskId, submissionId, principal.id());
        return ApiResponse.ok(client.generate(reviewInstructions, material, 700));
    }
}
