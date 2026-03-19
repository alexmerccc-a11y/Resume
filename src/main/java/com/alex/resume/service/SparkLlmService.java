package com.alex.resume.service;

import com.alex.resume.config.LlmProperties;
import com.alex.resume.config.SparkProperties;
import com.alex.resume.config.VolcengineProperties;
import com.alex.resume.model.LlmEvaluation;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class SparkLlmService {

    private static final Logger log = LoggerFactory.getLogger(SparkLlmService.class);
    private static final String PROVIDER_SPARK = "spark";
    private static final String PROVIDER_VOLCENGINE = "volcengine";

    private final LlmProperties llmProperties;
    private final SparkProperties sparkProperties;
    private final VolcengineProperties volcengineProperties;
    private final ObjectMapper objectMapper;

    public SparkLlmService(
            LlmProperties llmProperties,
            SparkProperties sparkProperties,
            VolcengineProperties volcengineProperties,
            ObjectMapper objectMapper
    ) {
        this.llmProperties = llmProperties;
        this.sparkProperties = sparkProperties;
        this.volcengineProperties = volcengineProperties;
        this.objectMapper = objectMapper;
    }

    public boolean isConfigured() {
        String provider = resolveProvider();
        if (PROVIDER_VOLCENGINE.equals(provider)) {
            return StringUtils.hasText(volcengineProperties.getApiKey())
                    && StringUtils.hasText(volcengineProperties.getModel());
        }
        return StringUtils.hasText(sparkProperties.getApiPassword())
                || (StringUtils.hasText(sparkProperties.getApiKey()) && StringUtils.hasText(sparkProperties.getApiSecret()));
    }

    public LlmEvaluation evaluateResume(String resumeText, String jdText, double ruleTotalScore) {
        String provider = resolveProvider();
        if (!isConfigured()) {
            log.warn(
                    "跳过大模型评分：未配置鉴权信息或模型信息。provider={}, model={}, endpoint={}",
                    provider,
                    getActiveModel(),
                    getActiveEndpoint()
            );
            return unavailable(provider, "未配置大模型鉴权信息或模型信息，已跳过大模型评分。");
        }

        long startMillis = System.currentTimeMillis();
        HttpURLConnection connection = null;
        try {
            String prompt = buildPrompt(resumeText, jdText, ruleTotalScore);
            String requestBody = buildRequestBody(provider, prompt);
            log.info(
                    "开始调用大模型。provider={}, model={}, endpoint={}, ruleScore={}, resumeLength={}, jdLength={}, promptLength={}",
                    provider,
                    getActiveModel(),
                    getActiveEndpoint(),
                    String.format(Locale.ROOT, "%.2f", ruleTotalScore),
                    resumeText == null ? 0 : resumeText.length(),
                    jdText == null ? 0 : jdText.length(),
                    prompt.length()
            );

            connection = (HttpURLConnection) new URL(getActiveEndpoint()).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(Math.max(10000, getActiveTimeoutSeconds() * 1000));
            connection.setReadTimeout(Math.max(10000, getActiveTimeoutSeconds() * 1000));
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            connection.setRequestProperty("Authorization", "Bearer " + resolveAuthorizationCredential(provider));

            OutputStream outputStream = connection.getOutputStream();
            outputStream.write(requestBody.getBytes(StandardCharsets.UTF_8));
            outputStream.flush();
            outputStream.close();

            int statusCode = connection.getResponseCode();
            String responseBody = readResponseBody(connection, statusCode);
            long elapsedMs = System.currentTimeMillis() - startMillis;
            log.info(
                    "大模型响应完成。provider={}, model={}, status={}, elapsedMs={}, responseLength={}",
                    provider,
                    getActiveModel(),
                    statusCode,
                    elapsedMs,
                    responseBody == null ? 0 : responseBody.length()
            );

            if (statusCode < 200 || statusCode >= 300) {
                log.warn(
                        "大模型调用失败。provider={}, status={}, bodySnippet={}",
                        provider,
                        statusCode,
                        abbreviate(responseBody, 300)
                );
                return unavailable(provider, "大模型调用失败，HTTP 状态码：" + statusCode);
            }

            LlmEvaluation evaluation = parseResponse(provider, responseBody);
            log.info(
                    "大模型解析成功。provider={}, semanticScore={}, recommendation={}, summary={}",
                    provider,
                    String.format(Locale.ROOT, "%.2f", evaluation.semanticScore()),
                    evaluation.recommendation(),
                    abbreviate(evaluation.summary(), 120)
            );
            return evaluation;
        } catch (Exception ex) {
            long elapsedMs = System.currentTimeMillis() - startMillis;
            log.error(
                    "大模型调用异常。provider={}, model={}, endpoint={}, elapsedMs={}, message={}",
                    provider,
                    getActiveModel(),
                    getActiveEndpoint(),
                    elapsedMs,
                    ex.getMessage(),
                    ex
            );
            return unavailable(provider, "大模型调用异常：" + ex.getMessage());
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private String readResponseBody(HttpURLConnection connection, int statusCode) throws IOException {
        InputStream inputStream = statusCode >= 200 && statusCode < 300
                ? connection.getInputStream()
                : connection.getErrorStream();
        if (inputStream == null) {
            return "";
        }

        BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            builder.append(line);
        }
        reader.close();
        return builder.toString();
    }

    private String resolveProvider() {
        String configuredProvider = llmProperties.getProvider();
        if (StringUtils.hasText(configuredProvider)) {
            return normalizeProvider(configuredProvider);
        }
        if (StringUtils.hasText(volcengineProperties.getApiKey()) && StringUtils.hasText(volcengineProperties.getModel())) {
            return PROVIDER_VOLCENGINE;
        }
        return PROVIDER_SPARK;
    }

    private String normalizeProvider(String provider) {
        String normalized = provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
        if ("volc".equals(normalized) || "ark".equals(normalized) || "volcano".equals(normalized) || PROVIDER_VOLCENGINE.equals(normalized)) {
            return PROVIDER_VOLCENGINE;
        }
        return PROVIDER_SPARK;
    }

    private String getActiveEndpoint() {
        if (PROVIDER_VOLCENGINE.equals(resolveProvider())) {
            return volcengineProperties.getEndpoint();
        }
        return sparkProperties.getEndpoint();
    }

    private String getActiveModel() {
        if (PROVIDER_VOLCENGINE.equals(resolveProvider())) {
            return volcengineProperties.getModel();
        }
        return sparkProperties.getModel();
    }

    private int getActiveTimeoutSeconds() {
        if (PROVIDER_VOLCENGINE.equals(resolveProvider())) {
            return safeInt(volcengineProperties.getTimeoutSeconds(), 60);
        }
        return safeInt(sparkProperties.getTimeoutSeconds(), 60);
    }

    private int getActiveMaxTokens() {
        if (PROVIDER_VOLCENGINE.equals(resolveProvider())) {
            return safeInt(volcengineProperties.getMaxTokens(), 4096);
        }
        return safeInt(sparkProperties.getMaxTokens(), 4096);
    }

    private double getActiveTemperature() {
        if (PROVIDER_VOLCENGINE.equals(resolveProvider())) {
            return safeDouble(volcengineProperties.getTemperature(), 0.1);
        }
        return safeDouble(sparkProperties.getTemperature(), 0.1);
    }

    private String resolveAuthorizationCredential(String provider) {
        if (PROVIDER_VOLCENGINE.equals(provider)) {
            return volcengineProperties.getApiKey().trim();
        }
        if (StringUtils.hasText(sparkProperties.getApiPassword())) {
            return sparkProperties.getApiPassword().trim();
        }
        return sparkProperties.getApiKey().trim() + ":" + sparkProperties.getApiSecret().trim();
    }

    private String buildPrompt(String resumeText, String jdText, double ruleTotalScore) {
        String clippedResume = clipText(resumeText, 12000);
        String clippedJd = clipText(jdText, 3000);
        StringBuilder builder = new StringBuilder();
        builder.append("你是一名资深招聘顾问和业务面试官，现在要帮助面试官快速筛选简历。\n");
        builder.append("请基于简历内容与岗位JD，从“是否值得进入面试、面试时该重点核验什么”两个目标出发，对候选人进行语义化评估。\n");
        builder.append("请重点判断：\n");
        builder.append("1. 真实岗位匹配度，而不仅仅是关键词命中\n");
        builder.append("2. 项目经验、业务场景和成果含金量\n");
        builder.append("3. 技能表达是否具体、可信，是否足以支撑面试推进\n");
        builder.append("4. 简历是否存在信息缺失、表述空泛、夸大或无法验证的风险\n");
        builder.append("5. 面试官应该优先追问哪些问题，才能快速验证候选人的真实水平\n");
        builder.append("你必须只输出严格 JSON，不要输出 markdown，不要输出代码块，不要补充额外解释。\n");
        builder.append("JSON 结构如下：\n");
        builder.append("{\n");
        builder.append("  \"semantic_score\": 0-100 的数字,\n");
        builder.append("  \"summary\": \"一到两句整体评价，站在面试官筛选视角\",\n");
        builder.append("  \"fit_summary\": \"一句岗位匹配总结\",\n");
        builder.append("  \"strengths\": [\"优势1\",\"优势2\",\"优势3\"],\n");
        builder.append("  \"risks\": [\"风险1\",\"风险2\",\"风险3\"],\n");
        builder.append("  \"suggestions\": [\"推进建议1\",\"推进建议2\",\"推进建议3\"],\n");
        builder.append("  \"interviewer_focus\": [\"面试关注点1\",\"面试关注点2\",\"面试关注点3\"],\n");
        builder.append("  \"interview_questions\": [\"追问问题1\",\"追问问题2\",\"追问问题3\",\"追问问题4\"],\n");
        builder.append("  \"recommendation\": \"优先约面/建议约面/进入备选/暂不推进 四选一\",\n");
        builder.append("  \"reasoning\": \"简要说明为什么给出这个分数和结论\"\n");
        builder.append("}\n\n");
        builder.append("补充要求：\n");
        builder.append("- 分数必须保守、客观\n");
        builder.append("- 如果 JD 为空，也要仅依据简历内容评分\n");
        builder.append("- strengths、risks、suggestions、interviewer_focus 尽量各返回 2 到 4 条\n");
        builder.append("- interview_questions 尽量返回 3 到 4 条\n");
        builder.append("- recommendation 必须站在“是否值得投入面试时间”的角度判断\n\n");
        builder.append("规则系统当前总分参考：").append(String.format(Locale.ROOT, "%.2f", ruleTotalScore)).append("\n");
        builder.append("岗位JD：\n").append(clippedJd).append("\n\n");
        builder.append("简历文本：\n").append(clippedResume);
        return builder.toString();
    }

    private String buildRequestBody(String provider, String prompt) throws IOException {
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        if (PROVIDER_SPARK.equals(provider)) {
            payload.put("user", StringUtils.hasText(sparkProperties.getAppId()) ? sparkProperties.getAppId() : "resume-scoring-user");
        }
        payload.put("model", getActiveModel());
        payload.put("stream", Boolean.FALSE);
        payload.put("max_tokens", Integer.valueOf(getActiveMaxTokens()));
        payload.put("temperature", Double.valueOf(getActiveTemperature()));

        List<Map<String, Object>> messages = new ArrayList<Map<String, Object>>();
        Map<String, Object> systemMessage = new LinkedHashMap<String, Object>();
        systemMessage.put("role", "system");
        systemMessage.put("content", "你是一个严谨的招聘评估助手。");
        messages.add(systemMessage);

        Map<String, Object> userMessage = new LinkedHashMap<String, Object>();
        userMessage.put("role", "user");
        userMessage.put("content", prompt);
        messages.add(userMessage);

        payload.put("messages", messages);
        return objectMapper.writeValueAsString(payload);
    }

    private LlmEvaluation parseResponse(String provider, String body) throws IOException {
        JsonNode root = objectMapper.readTree(body);
        JsonNode contentNode = root.path("choices").isArray() && root.path("choices").size() > 0
                ? root.path("choices").get(0).path("message").path("content")
                : null;
        String content = contentNode == null ? "" : contentNode.asText("");
        if (!StringUtils.hasText(content)) {
            return unavailable(provider, "大模型返回内容为空。");
        }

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
                provider,
                getActiveModel(),
                null
        );
    }

    private List<String> readStringArray(JsonNode node) {
        List<String> values = new ArrayList<String>();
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

    private int safeInt(Integer value, int fallback) {
        return value == null ? fallback : value.intValue();
    }

    private double safeDouble(Double value, double fallback) {
        return value == null ? fallback : value.doubleValue();
    }

    private LlmEvaluation unavailable(String provider, String message) {
        return new LlmEvaluation(
                false,
                0.0,
                "",
                "",
                Collections.<String>emptyList(),
                Collections.<String>emptyList(),
                Collections.<String>emptyList(),
                Collections.<String>emptyList(),
                Collections.<String>emptyList(),
                "",
                "",
                "",
                provider,
                getActiveModel(),
                message
        );
    }
}
