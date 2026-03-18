package com.alex.resume.service;

import com.alex.resume.config.SparkProperties;
import com.alex.resume.model.LlmEvaluation;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class SparkLlmService {

    private static final Logger log = LoggerFactory.getLogger(SparkLlmService.class);

    private final SparkProperties sparkProperties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public SparkLlmService(SparkProperties sparkProperties, ObjectMapper objectMapper) {
        this.sparkProperties = sparkProperties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(10, sparkProperties.getTimeoutSeconds())))
                .build();
    }

    public boolean isConfigured() {
        return StringUtils.hasText(sparkProperties.getApiPassword())
                || (StringUtils.hasText(sparkProperties.getApiKey()) && StringUtils.hasText(sparkProperties.getApiSecret()));
    }

    public LlmEvaluation evaluateResume(String resumeText, String jdText, double ruleTotalScore) {
        if (!isConfigured()) {
            log.warn("跳过星火大模型评分：未配置鉴权信息。model={}, endpoint={}", sparkProperties.getModel(), sparkProperties.getEndpoint());
            return unavailable("未配置星火模型鉴权信息，已跳过大模型评分。");
        }

        long startNanos = System.nanoTime();
        try {
            // 先把简历、JD 和规则分组装成一个稳定提示词，让模型输出固定 JSON 结构。
            String prompt = buildPrompt(resumeText, jdText, ruleTotalScore);
            String requestBody = buildRequestBody(prompt);
            log.info(
                    "开始调用星火大模型。model={}, endpoint={}, ruleScore={}, resumeLength={}, jdLength={}, promptLength={}",
                    sparkProperties.getModel(),
                    sparkProperties.getEndpoint(),
                    String.format(Locale.ROOT, "%.2f", ruleTotalScore),
                    resumeText == null ? 0 : resumeText.length(),
                    jdText == null ? 0 : jdText.length(),
                    prompt.length()
            );
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(sparkProperties.getEndpoint()))
                    .timeout(Duration.ofSeconds(Math.max(10, sparkProperties.getTimeoutSeconds())))
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .header("Authorization", "Bearer " + resolveAuthorizationCredential())
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long elapsedMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
            log.info(
                    "星火大模型响应完成。model={}, status={}, elapsedMs={}, responseLength={}",
                    sparkProperties.getModel(),
                    response.statusCode(),
                    elapsedMs,
                    response.body() == null ? 0 : response.body().length()
            );
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn(
                        "星火大模型调用失败。status={}, bodySnippet={}",
                        response.statusCode(),
                        abbreviate(response.body(), 300)
                );
                return unavailable("星火模型调用失败，HTTP 状态码：" + response.statusCode());
            }
            LlmEvaluation evaluation = parseResponse(response.body());
            log.info(
                    "星火大模型解析成功。semanticScore={}, recommendation={}, summary={}",
                    String.format(Locale.ROOT, "%.2f", evaluation.semanticScore()),
                    evaluation.recommendation(),
                    abbreviate(evaluation.summary(), 120)
            );
            return evaluation;
        } catch (Exception ex) {
            long elapsedMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
            log.error(
                    "星火大模型调用异常。model={}, endpoint={}, elapsedMs={}, message={}",
                    sparkProperties.getModel(),
                    sparkProperties.getEndpoint(),
                    elapsedMs,
                    ex.getMessage(),
                    ex
            );
            return unavailable("星火模型调用异常：" + ex.getMessage());
        }
    }

    private String resolveAuthorizationCredential() {
        // 优先使用口令模式；如果未配置口令，则退回到 APIKey:APISecret 组合鉴权。
        if (StringUtils.hasText(sparkProperties.getApiPassword())) {
            return sparkProperties.getApiPassword().trim();
        }
        return sparkProperties.getApiKey().trim() + ":" + sparkProperties.getApiSecret().trim();
    }

    private String buildPrompt(String resumeText, String jdText, double ruleTotalScore) {
        String clippedResume = clipText(resumeText, 12000);
        String clippedJd = clipText(jdText, 3000);
        return """
                你是一名资深招聘顾问和业务面试官，现在要帮助面试官快速筛选简历。
                请基于简历内容与岗位JD，从“是否值得进入面试、面试时该重点核验什么”两个目标出发，对候选人进行语义化评估。
                请重点判断：
                1. 真实岗位匹配度，而不仅仅是关键词命中
                2. 项目经验、业务场景和成果含金量
                3. 技能表达是否具体、可信，是否足以支撑面试推进
                4. 简历是否存在信息缺失、表述空泛、夸大或无法验证的风险
                5. 面试官应该优先追问哪些问题，才能快速验证候选人的真实水平

                你必须只输出严格JSON，不要输出Markdown，不要输出代码块，不要补充额外解释。
                JSON结构如下：
                {
                  "semantic_score": 0-100的数字,
                  "summary": "一句或两句总体评价，偏向面试官筛选视角",
                  "fit_summary": "一句岗位匹配总结",
                  "strengths": ["优势1","优势2","优势3"],
                  "risks": ["风险1","风险2","风险3"],
                  "suggestions": ["推进建议1","推进建议2","推进建议3"],
                  "interviewer_focus": ["面试关注点1","面试关注点2","面试关注点3"],
                  "interview_questions": ["追问问题1","追问问题2","追问问题3","追问问题4"],
                  "recommendation": "优先约面/建议约面/进入备选/暂不推进 四选一",
                  "reasoning": "简要说明为什么给出这个分数"
                }

                补充要求：
                - 分数必须保守、客观
                - 如果JD为空，也要仅依据简历内容评分
                - strengths、risks、suggestions、interviewer_focus 尽量各返回 2 到 3 条
                - interview_questions 尽量返回 3 到 4 条
                - recommendation 必须站在“是否值得投入面试时间”的视角判断

                规则系统当前总分参考：%s
                岗位JD：
                %s

                简历文本：
                %s
                """.formatted(String.format(Locale.ROOT, "%.2f", ruleTotalScore), clippedJd, clippedResume);
    }

    private String buildRequestBody(String prompt) throws IOException {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("user", StringUtils.hasText(sparkProperties.getAppId()) ? sparkProperties.getAppId() : "resume-scoring-user");
        payload.put("model", sparkProperties.getModel());
        payload.put("stream", false);
        payload.put("max_tokens", sparkProperties.getMaxTokens());
        payload.put("temperature", sparkProperties.getTemperature());

        List<Map<String, Object>> messages = new ArrayList<>();
        Map<String, Object> systemMessage = new LinkedHashMap<>();
        systemMessage.put("role", "system");
        systemMessage.put("content", "你是一个严谨的招聘评估助手。");
        messages.add(systemMessage);

        Map<String, Object> userMessage = new LinkedHashMap<>();
        userMessage.put("role", "user");
        userMessage.put("content", prompt);
        messages.add(userMessage);

        payload.put("messages", messages);
        return objectMapper.writeValueAsString(payload);
    }

    private LlmEvaluation parseResponse(String body) throws IOException {
        JsonNode root = objectMapper.readTree(body);
        JsonNode contentNode = root.path("choices").isArray() && root.path("choices").size() > 0
                ? root.path("choices").get(0).path("message").path("content")
                : null;
        String content = contentNode == null ? "" : contentNode.asText("");
        if (!StringUtils.hasText(content)) {
            return unavailable("星火模型返回内容为空。");
        }

        // 模型有时会在 JSON 外再包一层解释文字，这里只截取最外层 JSON 再解析。
        String jsonContent = extractJson(content);
        JsonNode llmNode = objectMapper.readTree(jsonContent);
        double semanticScore = llmNode.path("semantic_score").asDouble(0.0);
        String summary = llmNode.path("summary").asText("");
        String fitSummary = llmNode.path("fit_summary").asText("");
        String reasoning = llmNode.path("reasoning").asText("");
        String recommendation = llmNode.path("recommendation").asText("");

        return new LlmEvaluation(
                true,
                semanticScore,
                summary,
                fitSummary,
                readStringArray(llmNode.path("strengths")),
                readStringArray(llmNode.path("risks")),
                readStringArray(llmNode.path("suggestions")),
                readStringArray(llmNode.path("interviewer_focus")),
                readStringArray(llmNode.path("interview_questions")),
                recommendation,
                reasoning,
                content,
                "spark",
                sparkProperties.getModel(),
                null
        );
    }

    private List<String> readStringArray(JsonNode node) {
        List<String> values = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                if (item != null && item.isTextual() && StringUtils.hasText(item.asText())) {
                    values.add(item.asText());
                }
            }
        }
        return values;
    }

    private String extractJson(String content) {
        String cleaned = content.trim();
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.replaceFirst("^```json", "").replaceFirst("^```", "").replaceFirst("```$", "").trim();
        }
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return cleaned.substring(start, end + 1);
        }
        return cleaned;
    }

    private String clipText(String text, int maxLength) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        if (text.length() <= maxLength) {
            return text;
        }
        // 控制提示词长度，避免超出模型上下文或让请求体过大。
        return text.substring(0, maxLength) + "\n\n[内容已截断]";
    }

    private String abbreviate(String text, int maxLength) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        String normalized = text.replaceAll("\\s+", " ").trim();
        if (normalized.length() <= maxLength) {
            return normalized;
        }
        return normalized.substring(0, maxLength) + "...";
    }

    private LlmEvaluation unavailable(String message) {
        return new LlmEvaluation(
                false,
                0.0,
                "",
                "",
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                "",
                "",
                "",
                "spark",
                sparkProperties.getModel(),
                message
        );
    }
}
