package com.alex.resume.service;

import com.alex.resume.config.LlmProperties;
import com.alex.resume.config.SparkProperties;
import com.alex.resume.config.VolcengineProperties;
import com.alex.resume.model.LlmEvaluation;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.volcengine.ark.runtime.model.responses.content.InputContentItem;
import com.volcengine.ark.runtime.model.responses.content.InputContentItemFile;
import com.volcengine.ark.runtime.model.responses.content.InputContentItemText;
import com.volcengine.ark.runtime.model.responses.item.InputItem;
import com.volcengine.ark.runtime.model.responses.item.ItemEasyMessage;
import com.volcengine.ark.runtime.model.responses.item.MessageContent;
import com.volcengine.ark.runtime.model.responses.request.CreateResponsesRequest;
import com.volcengine.ark.runtime.model.responses.request.ResponsesInput;
import com.volcengine.ark.runtime.model.responses.response.ResponseObject;
import com.volcengine.ark.runtime.service.ArkService;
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
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class SparkLlmService {

    /*
     * Unified LLM gateway.
     *
     * Two modes are used by the scoring pipeline:
     * 1. evaluateResume: text-in, structured scoring result out
     * 2. evaluateResumePdf: PDF-in, structured extraction result out
     *
     * ResumeScoringService decides which mode to call.
     */

    private static final Logger log = LoggerFactory.getLogger(SparkLlmService.class);
    private static final String PROVIDER_SPARK = "spark";
    private static final String PROVIDER_VOLCENGINE = "volcengine";
    private static final String DEFAULT_VOLCENGINE_RESPONSES_BASE_URL = "https://ark.cn-beijing.volces.com/api/v3";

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
        // Text-mode LLM call used after PDFBox extracts usable resume text.
        String provider = resolveProvider();
        if (!isConfigured()) {
            log.warn("跳过大模型评分：未配置鉴权信息。provider={}, model={}, endpoint={}",
                    provider, getActiveModel(), getActiveEndpoint());
            return unavailable(provider, "未配置大模型鉴权信息或模型信息，已跳过大模型评分。");
        }

        long startMillis = System.currentTimeMillis();
        HttpURLConnection connection = null;
        try {
            String prompt = buildPromptV2(resumeText, jdText, ruleTotalScore);
            String requestBody = buildRequestBody(provider, prompt);
            log.info("开始调用大模型。provider={}, model={}, endpoint={}, ruleScore={}, resumeLength={}, jdLength={}, promptLength={}",
                    provider,
                    getActiveModel(),
                    getActiveEndpoint(),
                    String.format(Locale.ROOT, "%.2f", ruleTotalScore),
                    resumeText == null ? 0 : resumeText.length(),
                    jdText == null ? 0 : jdText.length(),
                    prompt.length());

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
            log.info("大模型响应完成。provider={}, model={}, status={}, elapsedMs={}, responseLength={}",
                    provider, getActiveModel(), statusCode, elapsedMs, responseBody == null ? 0 : responseBody.length());

            if (statusCode < 200 || statusCode >= 300) {
                log.warn("大模型调用失败。provider={}, status={}, bodySnippet={}",
                        provider, statusCode, abbreviate(responseBody, 300));
                return unavailable(provider, "大模型调用失败，HTTP 状态码：" + statusCode);
            }

            LlmEvaluation evaluation = parseTextResponse(provider, responseBody);
            log.info("大模型解析成功。provider={}, available={}, semanticScore={}, recommendation={}, summary={}",
                    provider,
                    evaluation.available(),
                    String.format(Locale.ROOT, "%.2f", evaluation.semanticScore()),
                    evaluation.recommendation(),
                    abbreviate(evaluation.summary(), 120));
            return evaluation;
        } catch (Exception ex) {
            long elapsedMs = System.currentTimeMillis() - startMillis;
            log.error("大模型调用异常。provider={}, model={}, endpoint={}, elapsedMs={}, message={}",
                    provider, getActiveModel(), getActiveEndpoint(), elapsedMs, ex.getMessage(), ex);
            return unavailable(provider, "大模型调用异常：" + ex.getMessage());
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    public LlmEvaluation evaluateResumePdf(byte[] pdfBytes, String fileName, String jdText) {
        // PDF-mode LLM call used only as a fallback for scanned/image PDFs
        // or when PDFBox cannot extract enough text.
        String provider = resolveProvider();
        if (!PROVIDER_VOLCENGINE.equals(provider)) {
            return unavailable(provider, "当前仅火山引擎支持 PDF 文件直读理解。");
        }
        if (!isConfigured()) {
            return unavailable(provider, "未配置火山模型的 API Key 或模型标识。");
        }
        if (pdfBytes == null || pdfBytes.length == 0) {
            return unavailable(provider, "PDF 文件内容为空。");
        }

        long startMillis = System.currentTimeMillis();
        ArkService arkService = null;
        try {
            arkService = ArkService.builder()
                    .apiKey(resolveAuthorizationCredential(provider))
                    .baseUrl(resolveVolcengineResponsesBaseUrl())
                    .build();

            CreateResponsesRequest request = buildPdfResponsesRequest(pdfBytes, fileName, jdText);
            log.info("开始调用 PDF 文件理解模型。provider={}, model={}, baseUrl={}, fileName={}, fileSize={}, maxTokens={}",
                    provider,
                    getActiveModel(),
                    resolveVolcengineResponsesBaseUrl(),
                    StringUtils.hasText(fileName) ? fileName : "resume.pdf",
                    pdfBytes.length,
                    getActiveMaxTokens());

            ResponseObject response = arkService.createResponse(request);
            String responseBody = objectMapper.writeValueAsString(response);
            long elapsedMs = System.currentTimeMillis() - startMillis;
            String status = response == null ? "" : response.getStatus();
            log.info("PDF 文件理解响应完成。provider={}, model={}, status={}, elapsedMs={}, responseLength={}",
                    provider,
                    getActiveModel(),
                    status,
                    elapsedMs,
                    responseBody == null ? 0 : responseBody.length());

            if (response == null) {
                return unavailable(provider, "PDF 文件理解接口返回为空。");
            }
            if (response.getError() != null) {
                log.warn("PDF 文件理解调用失败。provider={}, status={}, bodySnippet={}",
                        provider, status, abbreviate(responseBody, 300));
                return unavailable(provider, buildPdfModelErrorMessage(response.getError().getMessage()));
            }

            JsonNode root = objectMapper.readTree(responseBody);
            String extractedContent = extractResponsesText(root);
            log.info("PDF 文件理解返回内容摘要。provider={}, model={}, status={}, hasStructuredText={}, contentSnippet={}, responseSnippet={}",
                    provider,
                    getActiveModel(),
                    status,
                    StringUtils.hasText(extractedContent),
                    abbreviate(extractedContent, 240),
                    abbreviate(responseBody, 300));

            LlmEvaluation evaluation = parsePdfResponse(provider, responseBody);
            log.info("PDF 文件理解解析完成。provider={}, available={}, semanticScore={}, candidateName={}, extractedTextLength={}, errorMessage={}",
                    provider,
                    evaluation.available(),
                    String.format(Locale.ROOT, "%.2f", evaluation.semanticScore()),
                    evaluation.candidateName(),
                    evaluation.extractedText() == null ? 0 : evaluation.extractedText().length(),
                    evaluation.errorMessage());
            return evaluation;
        } catch (Exception ex) {
            long elapsedMs = System.currentTimeMillis() - startMillis;
            log.error("PDF 文件理解异常。provider={}, model={}, elapsedMs={}, message={}",
                    provider, getActiveModel(), elapsedMs, ex.getMessage(), ex);
            return unavailable(provider, buildPdfModelErrorMessage(ex.getMessage()));
        } finally {
            if (arkService != null) {
                arkService.shutdownExecutor();
            }
        }
    }

    public Map<String, Object> probeResponsesText(String prompt) {
        // Debug endpoint helper: validate whether the configured Responses API works for plain text.
        String provider = resolveProvider();
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("success", Boolean.FALSE);
        result.put("provider", provider);
        result.put("model", getActiveModel());
        result.put("baseUrl", resolveVolcengineResponsesBaseUrl());

        if (!PROVIDER_VOLCENGINE.equals(provider)) {
            result.put("message", "当前仅火山引擎支持 Responses 探针。");
            return result;
        }
        if (!isConfigured()) {
            result.put("message", "未配置火山模型 API Key 或模型标识。");
            return result;
        }

        ArkService arkService = null;
        long startMillis = System.currentTimeMillis();
        try {
            arkService = ArkService.builder()
                    .apiKey(resolveAuthorizationCredential(provider))
                    .baseUrl(resolveVolcengineResponsesBaseUrl())
                    .build();

            InputContentItemText textItem = new InputContentItemText();
            textItem.setText(StringUtils.hasText(prompt) ? prompt : "请只返回 ok");

            List<InputContentItem> contentItems = new ArrayList<InputContentItem>();
            contentItems.add(textItem);

            MessageContent messageContent = new MessageContent();
            messageContent.setListValue(contentItems);

            ItemEasyMessage userMessage = new ItemEasyMessage();
            userMessage.setRole("user");
            userMessage.setContent(messageContent);

            List<InputItem> inputItems = new ArrayList<InputItem>();
            inputItems.add(userMessage);

            ResponsesInput input = new ResponsesInput();
            input.setListValue(inputItems);

            CreateResponsesRequest request = new CreateResponsesRequest();
            request.setModel(getActiveModel());
            request.setInput(input);
            request.setMaxOutputTokens(Long.valueOf(256));
            request.setTemperature(Double.valueOf(0.0));
            request.setStore(Boolean.FALSE);

            log.info("开始执行 Responses 文本探针。provider={}, model={}, baseUrl={}",
                    provider, getActiveModel(), resolveVolcengineResponsesBaseUrl());

            ResponseObject response = arkService.createResponse(request);
            String responseBody = objectMapper.writeValueAsString(response);
            JsonNode root = objectMapper.readTree(responseBody);
            String content = extractResponsesText(root);
            long elapsedMs = System.currentTimeMillis() - startMillis;

            result.put("success", response != null && response.getError() == null);
            result.put("status", response == null ? "" : response.getStatus());
            result.put("elapsedMs", Long.valueOf(elapsedMs));
            result.put("content", content);
            result.put("responseSnippet", abbreviate(responseBody, 300));
            result.put("message", response != null && response.getError() != null
                    ? response.getError().getMessage()
                    : "Responses 文本探针调用成功。");

            log.info("Responses 文本探针完成。provider={}, model={}, success={}, elapsedMs={}, contentSnippet={}",
                    provider, getActiveModel(), result.get("success"), elapsedMs, abbreviate(content, 120));
            return result;
        } catch (Exception ex) {
            long elapsedMs = System.currentTimeMillis() - startMillis;
            log.error("Responses 文本探针异常。provider={}, model={}, elapsedMs={}, message={}",
                    provider, getActiveModel(), elapsedMs, ex.getMessage(), ex);
            result.put("elapsedMs", Long.valueOf(elapsedMs));
            result.put("message", ex.getMessage());
            return result;
        } finally {
            if (arkService != null) {
                arkService.shutdownExecutor();
            }
        }
    }

    public Map<String, Object> probeResponsesPdf(byte[] pdfBytes, String fileName) {
        // Debug endpoint helper: validate whether the configured model can read PDF files directly.
        LlmEvaluation evaluation = evaluateResumePdf(pdfBytes, fileName, "");
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("provider", resolveProvider());
        result.put("model", getActiveModel());
        result.put("success", evaluation != null && evaluation.available());
        result.put("candidateName", evaluation == null ? "" : evaluation.candidateName());
        result.put("phone", evaluation == null ? "" : evaluation.phone());
        result.put("email", evaluation == null ? "" : evaluation.email());
        result.put("educationDegree", evaluation == null ? "" : evaluation.educationDegree());
        result.put("schoolName", evaluation == null ? "" : evaluation.schoolName());
        result.put("semanticScore", evaluation == null ? Double.valueOf(0.0) : Double.valueOf(evaluation.semanticScore()));
        result.put("summary", evaluation == null ? "" : evaluation.summary());
        result.put("errorMessage", evaluation == null ? "LlmEvaluation 为空" : evaluation.errorMessage());
        result.put("rawContentSnippet", evaluation == null ? "" : abbreviate(evaluation.rawContent(), 300));
        return result;
    }

    private String resolveProvider() {
        String configured = normalizeProvider(llmProperties.getProvider());
        if (StringUtils.hasText(configured)) {
            return configured;
        }
        if (StringUtils.hasText(volcengineProperties.getApiKey()) && StringUtils.hasText(volcengineProperties.getModel())) {
            return PROVIDER_VOLCENGINE;
        }
        return PROVIDER_SPARK;
    }

    private String normalizeProvider(String provider) {
        if (!StringUtils.hasText(provider)) {
            return "";
        }
        String normalized = provider.trim().toLowerCase(Locale.ROOT);
        if (normalized.contains("volc")) {
            return PROVIDER_VOLCENGINE;
        }
        if (normalized.contains("spark")) {
            return PROVIDER_SPARK;
        }
        return normalized;
    }

    private String getActiveEndpoint() {
        if (PROVIDER_VOLCENGINE.equals(resolveProvider())) {
            return StringUtils.hasText(volcengineProperties.getEndpoint())
                    ? volcengineProperties.getEndpoint()
                    : "https://ark.cn-beijing.volces.com/api/v3/chat/completions";
        }
        return sparkProperties.getEndpoint();
    }

    private String getActiveModel() {
        return PROVIDER_VOLCENGINE.equals(resolveProvider()) ? volcengineProperties.getModel() : sparkProperties.getModel();
    }

    private int getActiveTimeoutSeconds() {
        Integer timeout = PROVIDER_VOLCENGINE.equals(resolveProvider())
                ? volcengineProperties.getTimeoutSeconds()
                : sparkProperties.getTimeoutSeconds();
        return safeInt(timeout, 60);
    }

    private int getActiveMaxTokens() {
        Integer maxTokens = PROVIDER_VOLCENGINE.equals(resolveProvider())
                ? volcengineProperties.getMaxTokens()
                : sparkProperties.getMaxTokens();
        return safeInt(maxTokens, 4096);
    }

    private double getActiveTemperature() {
        Double temperature = PROVIDER_VOLCENGINE.equals(resolveProvider())
                ? volcengineProperties.getTemperature()
                : sparkProperties.getTemperature();
        return safeDouble(temperature, 0.0D);
    }

    private String resolveAuthorizationCredential(String provider) {
        if (PROVIDER_VOLCENGINE.equals(provider)) {
            return volcengineProperties.getApiKey();
        }
        if (StringUtils.hasText(sparkProperties.getApiPassword())) {
            return sparkProperties.getApiPassword();
        }
        return sparkProperties.getApiKey();
    }

    private String resolveVolcengineResponsesBaseUrl() {
        String endpoint = volcengineProperties.getEndpoint();
        if (!StringUtils.hasText(endpoint)) {
            return DEFAULT_VOLCENGINE_RESPONSES_BASE_URL;
        }
        String normalized = endpoint.trim();
        if (normalized.endsWith("/chat/completions")) {
            return normalized.substring(0, normalized.length() - "/chat/completions".length());
        }
        if (normalized.endsWith("/responses")) {
            return normalized.substring(0, normalized.length() - "/responses".length());
        }
        if (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.endsWith("/api/v3")) {
            return normalized;
        }
        return DEFAULT_VOLCENGINE_RESPONSES_BASE_URL;
    }

    private String buildPrompt(String resumeText, String jdText, double ruleTotalScore) {
        String clippedResume = clipText(resumeText, 12000);
        String clippedJd = clipText(jdText, 3000);
        StringBuilder builder = new StringBuilder();
        builder.append("你是一名资深招聘顾问和业务面试官，请结合岗位 JD 与候选人简历，为面试官输出结构化筛选结论。\n");
        builder.append("只输出严格 JSON，不要输出 markdown 或解释。\n");
        builder.append("{\n");
        builder.append("  \"semantic_score\": 0-100,\n");
        builder.append("  \"dimension_scores\": {\n");
        builder.append("    \"education\": 0-100,\n");
        builder.append("    \"experience\": 0-100,\n");
        builder.append("    \"skills\": 0-100,\n");
        builder.append("    \"projects\": 0-100,\n");
        builder.append("    \"certifications\": 0-100,\n");
        builder.append("    \"achievements\": 0-100,\n");
        builder.append("    \"completeness\": 0-100,\n");
        builder.append("    \"job_match\": 0-100\n");
        builder.append("  },\n");
        builder.append("  \"summary\": \"一句整体评价\",\n");
        builder.append("  \"fit_summary\": \"一句岗位匹配总结\",\n");
        builder.append("  \"strengths\": [\"优势1\", \"优势2\"],\n");
        builder.append("  \"risks\": [\"风险1\", \"风险2\"],\n");
        builder.append("  \"suggestions\": [\"推进建议1\", \"推进建议2\"],\n");
        builder.append("  \"interviewer_focus\": [\"面试关注点1\", \"面试关注点2\"],\n");
        builder.append("  \"interview_questions\": [\"追问问题1\", \"追问问题2\"],\n");
        builder.append("  \"recommendation\": \"优先约面/建议约面/进入备选/暂不推进\",\n");
        builder.append("  \"reasoning\": \"给出该结论的原因\"\n");
        builder.append("}\n\n");
        builder.append("规则系统当前总分参考：").append(String.format(Locale.ROOT, "%.2f", ruleTotalScore)).append("\n");
        builder.append("岗位 JD：\n").append(clippedJd).append("\n\n");
        builder.append("简历文本：\n").append(clippedResume);
        return builder.toString();
    }

    private String buildPdfAnalysisPrompt(String jdText) {
        String clippedJd = clipText(jdText, 1200);
        StringBuilder builder = new StringBuilder();
        builder.append("请直接阅读上传的 PDF 简历，并只返回严格 JSON，不要输出解释、Markdown 或代码块。\n");
        builder.append("所有面向人阅读的字符串字段必须使用简体中文回答，包括 education_degree、school_level、summary、fit_summary、strengths、risks、suggestions、interviewer_focus、interview_questions、recommendation、reasoning。\n");
        builder.append("如果字段无法确认，返回空字符串或 0。\n");
        builder.append("请控制输出长度，避免截断：sections 下每个字段最多 160 字；extracted_text 最多 500 字；strengths、risks、suggestions、interviewer_focus、interview_questions 各最多 3 条，每条最多 30 字；summary、fit_summary、reasoning 各最多 60 字。\n");
        builder.append("JSON schema: ");
        builder.append("{");
        builder.append("\"candidate_name\":\"\",");
        builder.append("\"phone\":\"\",");
        builder.append("\"email\":\"\",");
        builder.append("\"education_degree\":\"大专/学士/硕士/博士/\",");
        builder.append("\"school_name\":\"\",");
        builder.append("\"school_level\":\"双一流/985/211/普通院校\",");
        builder.append("\"work_years\":0,");
        builder.append("\"sections\":{");
        builder.append("\"education\":\"\",");
        builder.append("\"experience\":\"\",");
        builder.append("\"projects\":\"\",");
        builder.append("\"skills\":\"\",");
        builder.append("\"certifications\":\"\",");
        builder.append("\"achievements\":\"\"");
        builder.append("},");
        builder.append("\"extracted_text\":\"\",");
        builder.append("\"semantic_score\":0,");
        builder.append("\"dimension_scores\":{");
        builder.append("\"education\":0,");
        builder.append("\"experience\":0,");
        builder.append("\"skills\":0,");
        builder.append("\"projects\":0,");
        builder.append("\"certifications\":0,");
        builder.append("\"achievements\":0,");
        builder.append("\"completeness\":0,");
        builder.append("\"job_match\":0");
        builder.append("},");
        builder.append("\"summary\":\"\",");
        builder.append("\"fit_summary\":\"\",");
        builder.append("\"strengths\":[\"\"],");
        builder.append("\"risks\":[\"\"],");
        builder.append("\"suggestions\":[\"\"],");
        builder.append("\"interviewer_focus\":[\"\"],");
        builder.append("\"interview_questions\":[\"\"],");
        builder.append("\"recommendation\":\"优先约面/建议约面/进入备选/暂不推进\",");
        builder.append("\"reasoning\":\"\"");
        builder.append("}. ");
        if (StringUtils.hasText(clippedJd)) {
            builder.append("岗位 JD：").append(clippedJd).append(" ");
        }
        builder.append("请重点提取姓名、联系方式、学历、学校、工作经历、项目经历、技能、风险和筛选建议。");
        builder.append(" candidate_name 蹇呴』鏄€欓€変汉鐪熷疄濮撳悕锛岄€氬父涓?2-4 涓眽瀛楁垨瀹屾暣鑻辨枃濮撳悕锛涗笉瑕佹妸鎬у埆銆佹皯鏃忋€佹眽鏃忋€佸熀鏈俊鎭€佹妧鑳界壒闀裤€佽祫鏍艰瘉涔︺€侀」鐩粡鍘嗙瓑鏍忕洰鏍囬褰撴垚濮撳悕锛涘鏋滄棤娉曠‘瀹氾紝杩斿洖绌哄瓧绗︿覆銆?");
        return builder.toString();
    }

    private CreateResponsesRequest buildPdfResponsesRequest(byte[] pdfBytes, String fileName, String jdText) {
        InputContentItemFile fileItem = new InputContentItemFile();
        fileItem.setFileName(StringUtils.hasText(fileName) ? fileName : "resume.pdf");
        fileItem.setFileData("data:application/pdf;base64," + Base64.getEncoder().encodeToString(pdfBytes));

        InputContentItemText textItem = new InputContentItemText();
        textItem.setText(buildPdfAnalysisPromptV2(jdText));

        List<InputContentItem> contentItems = new ArrayList<InputContentItem>();
        contentItems.add(fileItem);
        contentItems.add(textItem);

        MessageContent messageContent = new MessageContent();
        messageContent.setListValue(contentItems);

        ItemEasyMessage userMessage = new ItemEasyMessage();
        userMessage.setRole("user");
        userMessage.setContent(messageContent);

        List<InputItem> inputItems = new ArrayList<InputItem>();
        inputItems.add(userMessage);

        ResponsesInput input = new ResponsesInput();
        input.setListValue(inputItems);

        CreateResponsesRequest request = new CreateResponsesRequest();
        request.setModel(getActiveModel());
        request.setInput(input);
        request.setMaxOutputTokens(Long.valueOf(getActiveMaxTokens()));
        request.setTemperature(Double.valueOf(0.0D));
        request.setStore(Boolean.FALSE);
        return request;
    }

    private String buildPromptV2(String resumeText, String jdText, double referenceScore) {
        String clippedResume = clipText(resumeText, 12000);
        String clippedJd = clipText(jdText, 3000);
        StringBuilder builder = new StringBuilder();
        builder.append("You are a senior resume screening analyst.\n");
        builder.append("Read the resume text and the job description, then return strict JSON only.\n");
        builder.append("Do not output markdown, explanations, or code fences.\n");
        builder.append("All human-readable string fields must be in Simplified Chinese.\n");
        builder.append("Use this schema:\n");
        builder.append("{\n");
        builder.append("  \"semantic_score\": 0-100,\n");
        builder.append("  \"dimension_scores\": {\n");
        builder.append("    \"education\": 0-100,\n");
        builder.append("    \"experience\": 0-100,\n");
        builder.append("    \"skills\": 0-100,\n");
        builder.append("    \"projects\": 0-100,\n");
        builder.append("    \"certifications\": 0-100,\n");
        builder.append("    \"achievements\": 0-100,\n");
        builder.append("    \"completeness\": 0-100,\n");
        builder.append("    \"job_match\": 0-100\n");
        builder.append("  },\n");
        builder.append("  \"summary\": \"一句整体评价\",\n");
        builder.append("  \"fit_summary\": \"一句岗位匹配结论\",\n");
        builder.append("  \"strengths\": [\"优势1\", \"优势2\"],\n");
        builder.append("  \"risks\": [\"风险1\", \"风险2\"],\n");
        builder.append("  \"suggestions\": [\"建议1\", \"建议2\"],\n");
        builder.append("  \"interviewer_focus\": [\"面试关注点1\", \"面试关注点2\"],\n");
        builder.append("  \"interview_questions\": [\"追问问题1\", \"追问问题2\"],\n");
        builder.append("  \"recommendation\": \"优先约面/建议约面/进入备选/暂不推进\",\n");
        builder.append("  \"reasoning\": \"给出结论的核心原因\"\n");
        builder.append("}\n\n");
        builder.append("Reference score from previous stage: ")
                .append(String.format(Locale.ROOT, "%.2f", referenceScore))
                .append("\n");
        builder.append("Job description:\n").append(clippedJd).append("\n\n");
        builder.append("Resume text:\n").append(clippedResume);
        return builder.toString();
    }

    private String buildPdfAnalysisPromptV2(String jdText) {
        String clippedJd = clipText(jdText, 1200);
        StringBuilder builder = new StringBuilder();
        builder.append("Read the uploaded PDF resume and return strict JSON only.\n");
        builder.append("Do not output markdown, explanations, or code fences.\n");
        builder.append("All human-readable string fields must be in Simplified Chinese.\n");
        builder.append("If a field cannot be confirmed, return an empty string or 0.\n");
        builder.append("Keep output concise to avoid truncation: each section <= 220 Chinese characters, ");
        builder.append("extracted_text <= 1000 Chinese characters, each list <= 3 items.\n");
        builder.append("candidate_name must be the real person name only, usually 2-4 Chinese characters. ");
        builder.append("Do not use labels, section titles, provinces, cities, genders, ethnic groups, schools, or skills as the name.\n");
        builder.append("JSON schema: ");
        builder.append("{");
        builder.append("\"candidate_name\":\"\",");
        builder.append("\"phone\":\"\",");
        builder.append("\"email\":\"\",");
        builder.append("\"education_degree\":\"大专/学士/硕士/博士/\",");
        builder.append("\"school_name\":\"\",");
        builder.append("\"school_level\":\"双一流/985/211/普通院校\",");
        builder.append("\"work_years\":0,");
        builder.append("\"sections\":{");
        builder.append("\"education\":\"\",");
        builder.append("\"experience\":\"\",");
        builder.append("\"projects\":\"\",");
        builder.append("\"skills\":\"\",");
        builder.append("\"certifications\":\"\",");
        builder.append("\"achievements\":\"\"");
        builder.append("},");
        builder.append("\"extracted_text\":\"\",");
        builder.append("\"semantic_score\":0,");
        builder.append("\"dimension_scores\":{");
        builder.append("\"education\":0,");
        builder.append("\"experience\":0,");
        builder.append("\"skills\":0,");
        builder.append("\"projects\":0,");
        builder.append("\"certifications\":0,");
        builder.append("\"achievements\":0,");
        builder.append("\"completeness\":0,");
        builder.append("\"job_match\":0");
        builder.append("},");
        builder.append("\"summary\":\"\",");
        builder.append("\"fit_summary\":\"\",");
        builder.append("\"strengths\":[\"\"],");
        builder.append("\"risks\":[\"\"],");
        builder.append("\"suggestions\":[\"\"],");
        builder.append("\"interviewer_focus\":[\"\"],");
        builder.append("\"interview_questions\":[\"\"],");
        builder.append("\"recommendation\":\"优先约面/建议约面/进入备选/暂不推进\",");
        builder.append("\"reasoning\":\"\"");
        builder.append("}. ");
        if (StringUtils.hasText(clippedJd)) {
            builder.append("Reference job description: ").append(clippedJd).append(" ");
        }
        builder.append("Focus on extracting identity, education, experience, projects, skills, and contact information from the resume.");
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

    private String readResponseBody(HttpURLConnection connection, int statusCode) throws IOException {
        InputStream stream = statusCode >= 200 && statusCode < 300 ? connection.getInputStream() : connection.getErrorStream();
        if (stream == null) {
            return "";
        }
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            builder.append(line);
        }
        reader.close();
        return builder.toString();
    }

    private LlmEvaluation parseTextResponse(String provider, String body) throws IOException {
        JsonNode root = objectMapper.readTree(body);
        long[] usage = readChatUsage(root);
        JsonNode contentNode = root.path("choices").isArray() && root.path("choices").size() > 0
                ? root.path("choices").get(0).path("message").path("content")
                : null;
        String content = contentNode == null ? "" : contentNode.asText("");
        if (!StringUtils.hasText(content)) {
            return unavailable(provider, "大模型返回内容为空。");
        }

        String jsonContent = extractJson(content);
        JsonNode llmNode = objectMapper.readTree(jsonContent);
        return new LlmEvaluation(
                true,
                normalizeModelScore(llmNode.path("semantic_score").asDouble(0.0)),
                readDimensionScores(llmNode.path("dimension_scores")),
                "",
                "",
                "",
                "",
                "",
                "",
                0.0,
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                llmNode.path("summary").asText(""),
                llmNode.path("fit_summary").asText(""),
                readStringArray(llmNode.path("strengths")),
                readStringArray(llmNode.path("risks")),
                readStringArray(llmNode.path("suggestions")),
                readStringArray(llmNode.path("interviewer_focus")),
                readStringArray(llmNode.path("interview_questions")),
                llmNode.path("recommendation").asText(""),
                llmNode.path("reasoning").asText(""),
                content,
                provider,
                getActiveModel(),
                null,
                usage[0],
                usage[1],
                usage[2]
        );
    }

    private LlmEvaluation parsePdfResponse(String provider, String body) throws IOException {
        JsonNode root = objectMapper.readTree(body);
        long[] usage = readResponsesUsage(root);
        String content = extractResponsesText(root);
        if (!StringUtils.hasText(content)) {
            return unavailable(provider, buildIncompletePdfResponseMessage(root));
        }

        String jsonContent = extractJson(content);
        JsonNode llmNode;
        try {
            llmNode = objectMapper.readTree(jsonContent);
        } catch (Exception ex) {
            try {
                llmNode = objectMapper.readTree(repairJsonContent(jsonContent));
            } catch (Exception innerEx) {
                return unavailable(provider, "文件理解模型返回了文本，但不是可解析的 JSON。内容片段：" + abbreviate(content, 200));
            }
        }


        JsonNode sectionsNode = llmNode.path("sections");
        LlmEvaluation evaluation = new LlmEvaluation(
                true,
                normalizeModelScore(llmNode.path("semantic_score").asDouble(0.0)),
                readDimensionScores(llmNode.path("dimension_scores")),
                llmNode.path("candidate_name").asText(""),
                llmNode.path("phone").asText(""),
                llmNode.path("email").asText(""),
                llmNode.path("education_degree").asText(""),
                llmNode.path("school_name").asText(""),
                llmNode.path("school_level").asText(""),
                llmNode.path("work_years").asDouble(0.0),
                sectionsNode.path("education").asText(""),
                sectionsNode.path("experience").asText(""),
                sectionsNode.path("projects").asText(""),
                sectionsNode.path("skills").asText(""),
                sectionsNode.path("certifications").asText(""),
                sectionsNode.path("achievements").asText(""),
                llmNode.path("extracted_text").asText(""),
                llmNode.path("summary").asText(""),
                llmNode.path("fit_summary").asText(""),
                readStringArray(llmNode.path("strengths")),
                readStringArray(llmNode.path("risks")),
                readStringArray(llmNode.path("suggestions")),
                readStringArray(llmNode.path("interviewer_focus")),
                readStringArray(llmNode.path("interview_questions")),
                llmNode.path("recommendation").asText(""),
                llmNode.path("reasoning").asText(""),
                content,
                provider,
                getActiveModel(),
                null,
                usage[0],
                usage[1],
                usage[2]
        );
        if (!hasMeaningfulPdfExtraction(evaluation)) {
            return unavailable(provider, buildIncompletePdfResponseMessage(root));
        }
        return evaluation;
    }

    private String extractResponsesText(JsonNode root) {
        JsonNode outputText = root.path("output_text");
        if (outputText != null) {
            if (outputText.isTextual() && StringUtils.hasText(outputText.asText())) {
                return outputText.asText();
            }
            if (outputText.isArray()) {
                StringBuilder builder = new StringBuilder();
                for (JsonNode item : outputText) {
                    if (item != null && item.isTextual() && StringUtils.hasText(item.asText())) {
                        if (builder.length() > 0) {
                            builder.append('\n');
                        }
                        builder.append(item.asText());
                    }
                }
                if (builder.length() > 0) {
                    return builder.toString();
                }
            }
        }

        JsonNode output = root.path("output");
        if (output != null && output.isArray()) {
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < output.size(); i++) {
                JsonNode item = output.get(i);
                JsonNode content = item.path("content");
                if (content != null && content.isArray()) {
                    for (int j = 0; j < content.size(); j++) {
                        JsonNode contentItem = content.get(j);
                        String text = "";
                        if (contentItem.path("text").isTextual()) {
                            text = contentItem.path("text").asText("");
                        } else if (contentItem.path("output_text").isTextual()) {
                            text = contentItem.path("output_text").asText("");
                        }
                        if (StringUtils.hasText(text)) {
                            if (builder.length() > 0) {
                                builder.append('\n');
                            }
                            builder.append(text);
                        }
                    }
                }
            }
            if (builder.length() > 0) {
                return builder.toString();
            }
        }
        return "";
    }

    private String buildIncompletePdfResponseMessage(JsonNode root) {
        String status = root.path("status").asText("");
        String reason = root.path("incomplete_details").path("reason").asText("");
        if (!StringUtils.hasText(reason)) {
            reason = root.path("incomplete_details").path("error").asText("");
        }
        if ("incomplete".equalsIgnoreCase(status)) {
            return "文件理解模型返回了 incomplete 状态，通常表示输出被截断、超时或最大输出 token 不足。"
                    + (StringUtils.hasText(reason) ? " 原因：" + reason : "");
        }
        return "文件理解模型未返回可解析内容。";
    }

    private boolean hasMeaningfulPdfExtraction(LlmEvaluation evaluation) {
        if (evaluation == null) {
            return false;
        }
        if (StringUtils.hasText(evaluation.candidateName())
                || StringUtils.hasText(evaluation.phone())
                || StringUtils.hasText(evaluation.email())
                || StringUtils.hasText(evaluation.educationDegree())
                || StringUtils.hasText(evaluation.schoolName())
                || StringUtils.hasText(evaluation.extractedText())
                || StringUtils.hasText(evaluation.educationContent())
                || StringUtils.hasText(evaluation.experienceContent())
                || StringUtils.hasText(evaluation.projectContent())
                || StringUtils.hasText(evaluation.skillsContent())
                || StringUtils.hasText(evaluation.summary())
                || StringUtils.hasText(evaluation.recommendation())) {
            return true;
        }
        return evaluation.semanticScore() > 0.0 || !evaluation.dimensionScores().isEmpty();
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

    private Map<String, Double> readDimensionScores(JsonNode node) {
        Map<String, Double> scores = new LinkedHashMap<String, Double>();
        if (node == null || !node.isObject()) {
            return scores;
        }
        putDimensionScore(scores, node, "education");
        putDimensionScore(scores, node, "experience");
        putDimensionScore(scores, node, "skills");
        putDimensionScore(scores, node, "projects");
        putDimensionScore(scores, node, "certifications");
        putDimensionScore(scores, node, "achievements");
        putDimensionScore(scores, node, "completeness");
        putDimensionScore(scores, node, "job_match");
        return scores;
    }

    private void putDimensionScore(Map<String, Double> scores, JsonNode node, String key) {
        JsonNode scoreNode = node.path(key);
        if (scoreNode != null && scoreNode.isNumber()) {
            double value = normalizeModelScore(scoreNode.asDouble());
            if (value >= 0 && value <= 100) {
                scores.put(key, Double.valueOf(value));
            }
        }
    }

    private double normalizeModelScore(double value) {
        if (value > 0.0 && value <= 1.0) {
            return value * 100.0;
        }
        return value;
    }

    private long[] readChatUsage(JsonNode root) {
        JsonNode usage = root.path("usage");
        return new long[]{
                usage.path("prompt_tokens").asLong(0L),
                usage.path("completion_tokens").asLong(0L),
                usage.path("total_tokens").asLong(0L)
        };
    }

    private long[] readResponsesUsage(JsonNode root) {
        JsonNode usage = root.path("usage");
        long inputTokens = usage.path("input_tokens").asLong(0L);
        long outputTokens = usage.path("output_tokens").asLong(0L);
        long totalTokens = usage.path("total_tokens").asLong(0L);
        if (totalTokens <= 0L) {
            totalTokens = inputTokens + outputTokens;
        }
        return new long[]{inputTokens, outputTokens, totalTokens};
    }

    private String repairJsonContent(String content) {
        if (!StringUtils.hasText(content)) {
            return "";
        }
        String normalized = content.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder builder = new StringBuilder();
        java.util.Deque<Character> stack = new java.util.ArrayDeque<Character>();
        boolean inString = false;
        boolean escaping = false;
        for (int i = 0; i < normalized.length(); i++) {
            char current = normalized.charAt(i);
            if (escaping) {
                builder.append(current);
                escaping = false;
                continue;
            }
            if (current == '\\') {
                builder.append(current);
                escaping = true;
                continue;
            }
            if (current == '"') {
                builder.append(current);
                inString = !inString;
                continue;
            }
            if (inString) {
                if (current == '\n') {
                    builder.append("\\n");
                } else if (current == '\t') {
                    builder.append("\\t");
                } else {
                    builder.append(current);
                }
                continue;
            }
            if (current == '{') {
                stack.push('}');
            } else if (current == '[') {
                stack.push(']');
            } else if ((current == '}' || current == ']') && !stack.isEmpty() && stack.peek() == current) {
                stack.pop();
            }
            builder.append(current);
        }
        while (!stack.isEmpty()) {
            char closing = stack.pop();
            int lastIndex = builder.length() - 1;
            while (lastIndex >= 0 && Character.isWhitespace(builder.charAt(lastIndex))) {
                lastIndex--;
            }
            if (lastIndex >= 0 && builder.charAt(lastIndex) == ',') {
                builder.deleteCharAt(lastIndex);
            }
            builder.append(closing);
        }
        return builder.toString()
                .replaceAll(",\\s*}", "}")
                .replaceAll(",\\s*]", "]");
    }

    private String extractJson(String content) {
        String cleaned = content == null ? "" : content.trim();
        if (cleaned.startsWith("```json")) {
            cleaned = cleaned.substring("```json".length()).trim();
        } else if (cleaned.startsWith("```")) {
            cleaned = cleaned.substring(3).trim();
        }
        if (cleaned.endsWith("```")) {
            cleaned = cleaned.substring(0, cleaned.length() - 3).trim();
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

    private String buildPdfModelErrorMessage(String rawMessage) {
        if (!StringUtils.hasText(rawMessage)) {
            return "PDF 文件理解模型调用失败，请检查模型配置或火山权限。";
        }
        String normalized = rawMessage.trim();
        if (normalized.contains("ModelNotOpen")) {
            return "当前火山账号未开通所配置的文件理解模型，请到火山方舟控制台开通该模型后再试。原始信息：" + normalized;
        }
        if (normalized.contains("does not have access to responses api")) {
            return "当前模型没有 Responses API / 文件理解权限，请更换支持文件输入的模型或接入点。原始信息：" + normalized;
        }
        if (normalized.contains("AccessDenied")) {
            return "当前火山账号无权访问该模型或文件理解接口，请检查 API Key、模型权限和接入点配置。原始信息：" + normalized;
        }
        return "PDF 文件理解模型调用失败：" + normalized;
    }

    private LlmEvaluation unavailable(String provider, String message) {
        return new LlmEvaluation(
                false,
                0.0,
                Collections.<String, Double>emptyMap(),
                "",
                "",
                "",
                "",
                "",
                "",
                0.0,
                "",
                "",
                "",
                "",
                "",
                "",
                "",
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

