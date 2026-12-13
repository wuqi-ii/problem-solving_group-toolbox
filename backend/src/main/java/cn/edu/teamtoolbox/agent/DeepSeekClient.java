package cn.edu.teamtoolbox.agent;

import cn.edu.teamtoolbox.common.error.BusinessException;
import cn.edu.teamtoolbox.common.error.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@org.springframework.stereotype.Service
class DeepSeekClient {
    private final ObjectMapper json;
    private final String key;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    DeepSeekClient(ObjectMapper json, @Value("${DEEPSEEK_API_KEY:}") String key) {
        this.json = json;
        this.key = key;
    }

    String generate(String reviewInstructions, Object material, int tokens) {
        if (key.isBlank()) throw unavailable("服务端尚未配置AI 密钥");
        try {
            var messages = List.of(Map.of("role", "system", "content",
                    reviewInstructions),
                    Map.of("role", "user", "content", json.writeValueAsString(material)));
            var body = Map.of("model", "deepseek-flash", "messages", messages,
                    "thinking", Map.of("type", "disabled"), "max_tokens", tokens);
            var request = HttpRequest.newBuilder(URI.create("https://api.deepseek.com/chat/completions"))
                    .timeout(Duration.ofSeconds(tokens > 700 ? 75 : 40)).header("Authorization", "Bearer " + key)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw unavailable("DeepSeek 暂不可用，请检查服务端密钥、余额或稍后重试");
            var choice = json.readTree(response.body()).at("/choices/0");
            if ("length".equals(choice.path("finish_reason").asText()))
                throw unavailable("内容过长，请减少材料后重试");
            var advice = choice.at("/message/content").asText("").strip();
            if (advice.isEmpty()) throw unavailable("模型未返回建议，请重试");
            return advice;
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
