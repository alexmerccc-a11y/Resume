package com.alex.resume.service;

import com.alex.resume.config.AppProperties;
import com.alex.resume.entity.ResumeDimensionScoreDO;
import com.alex.resume.entity.JobJdPresetDO;
import com.alex.resume.entity.ResumeRecordDO;
import com.alex.resume.model.AuthenticatedUser;
import com.alex.resume.model.DimensionConfig;
import com.alex.resume.model.JobRequirements;
import com.alex.resume.model.LlmEvaluation;
import com.alex.resume.model.ScoreResult;
import com.alex.resume.model.ScoringBundle;
import com.alex.resume.model.ScoringConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class ResumeScoringService {

    /*
     * Core scoring service.
     *
     * Recommended reading order:
     * 1. scoreUploadedResumes / scoreResumes
     * 2. scoreResumePdfWithFallback
     * 3. scoreResume / scoreResumePdfUsingExtractedText
     * 4. calibrateTotalScore / buildResumeSummary
     */

    private static final Logger log = LoggerFactory.getLogger(ResumeScoringService.class);
    private static final Map<String, List<String>> SECTION_ALIASES = linkedMapOf(
            "education", listOf("education", "academic", "学历", "教育背景", "教育经历"),
            "experience", listOf("experience", "employment", "work history", "实习经历", "工作经历", "项目经历"),
            "projects", listOf("projects", "project", "项目经历", "项目经验"),
            "skills", listOf("skills", "technical skills", "专业技能", "技能", "技术栈"),
            "certifications", listOf("certifications", "certificates", "证书", "认证"),
            "achievements", listOf("achievements", "awards", "honors", "获奖", "荣誉", "成果")
    );
    private static final Map<String, List<String>> DETAIL_SECTION_ALIASES = linkedMapOf(
            "education", listOf("教育背景", "教育经历", "学历", "education", "academic"),
            "experience", listOf("工作经历", "实习经历", "experience", "employment", "work history"),
            "projects", listOf("项目经历", "项目经验", "projects", "project"),
            "skills", listOf("专业技能", "技能", "技术栈", "technical skills", "skills"),
            "certifications", listOf("证书", "认证", "certifications", "certificates"),
            "achievements", listOf("成果", "获奖", "荣誉", "achievements", "awards", "honors")
    );

    private static final Map<String, Pattern> CONTACT_PATTERNS = linkedMapOf(
            "email", Pattern.compile("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", Pattern.CASE_INSENSITIVE),
            "phone", Pattern.compile("(\\+?\\d[\\d\\s\\-()]{7,}\\d)"),
            "linkedin", Pattern.compile("linkedin\\.com", Pattern.CASE_INSENSITIVE),
            "github", Pattern.compile("github\\.com", Pattern.CASE_INSENSITIVE)
    );

    private static final Map<String, String> CONTACT_LABELS = linkedMapOf(
            "email", "邮箱",
            "phone", "电话",
            "linkedin", "LinkedIn",
            "github", "GitHub"
    );

    private static final Map<String, String> DIMENSION_LABELS = linkedMapOf(
            "education", "教育背景",
            "experience", "经验经历",
            "skills", "技能匹配",
            "projects", "项目经历",
            "certifications", "证书认证",
            "achievements", "成果奖项",
            "completeness", "简历完整度",
            "job_match", "岗位匹配度",
            "llm_semantic", "大模型语义分"
    );

    private static final Pattern DATE_RANGE_PATTERN = Pattern.compile(
            "(?<start>(?:19|20)\\d{2})(?:[./-]\\d{1,2})?\\s*(?:to|-|–|—|~|至)\\s*(?<end>(?:19|20)\\d{2}|present|current|now|至今)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern MONTH_DATE_RANGE_PATTERN = Pattern.compile(
            "(?<startYear>(?:19|20)\\d{2})(?:[年./-](?<startMonth>\\d{1,2}))?(?:月)?\\s*(?:to|-|–|—|~|至)\\s*"
                    + "(?<endYear>(?:19|20)\\d{2}|present|current|now|至今)(?:[年./-](?<endMonth>\\d{1,2}))?(?:月)?",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern DATE_ONLY_LINE_PATTERN = Pattern.compile(
            "^(?:19|20)\\d{2}(?:[./-]\\d{1,2})?\\s*(?:to|-|–|—|~|至)\\s*(?:(?:19|20)\\d{2}|present|current|now|至今)(?:[./-]\\d{1,2})?$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(19|20)\\d{2}\\b");
    private static final Pattern QUANTIFIED_PATTERN = Pattern.compile(
            "(\\d+%|\\d+\\+|¥\\d+|\\$\\d+|\\d+\\s*(?:people|users|projects|clients|次|人|个|万))",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern JD_YEAR_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:年|years?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern EN_TOKEN_PATTERN = Pattern.compile("[A-Za-z][A-Za-z0-9.+#/-]{1,}");
    private static final Pattern CN_TOKEN_PATTERN = Pattern.compile("[\\u4e00-\\u9fff]{2,}");
    private static final Set<String> JD_STOPWORDS = setOf(
            "负责", "熟悉", "具备", "优先", "相关", "工作", "岗位", "能力", "经验", "本科", "硕士", "以上",
            "能够", "以及", "参与", "我们", "你将", "需要", "要求", "职责", "加分", "candidate", "experience",
            "ability", "skills", "skill", "years", "year", "with", "and", "for", "the", "you", "our", "job"
    );
    private static final List<String> CSV_HEADERS = listOf(
            "排名", "上传时间", "岗位JD", "简历文件名", "筛选结论", "面试优先级", "风险等级", "总分", "综合等级",
            "岗位匹配度", "大模型语义分", "估算工作年限", "JD关键词命中",
            "教育背景", "经验经历", "技能匹配", "项目经历", "证书认证", "成果奖项", "简历完整度"
    );
    private static final String DISPLAY_NAME_MAP_FILE = ".resume-display-names.json";
    private static final Pattern INTERNAL_FILE_SUFFIX_PATTERN = Pattern.compile("_[0-9a-f]{8}(?=\\.[^.]+$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NAME_LABEL_PATTERN = Pattern.compile(
            "(?:\\bname\\b|\\u59d3\\u540d)\\s*[:\\uFF1A]?\\s*([A-Za-z\\u4e00-\\u9fff·\\s]{2,30})",
            Pattern.CASE_INSENSITIVE
    );
    private static final List<String> NAME_STOPWORDS = listOf(
            "\u5de5\u4f5c\u7ecf\u5386", "\u9879\u76ee\u7ecf\u5386", "\u6559\u80b2\u80cc\u666f", "\u4e13\u4e1a\u6280\u80fd",
            "\u6280\u80fd\u4fe1\u606f", "\u8bc1\u4e66\u8ba4\u8bc1", "\u6210\u679c\u5956\u9879", "\u8054\u7cfb\u65b9\u5f0f",
            "\u4e2a\u4eba\u4fe1\u606f", "\u8d1f\u8d23", "\u53c2\u4e0e", "\u719f\u6089", "\u64c5\u957f", "\u638c\u63e1",
            "\u5f00\u53d1", "\u6d4b\u8bd5", "\u8f6f\u4ef6", "\u5de5\u7a0b\u5e08", "\u624b\u673a", "\u7535\u8bdd",
            "\u90ae\u7bb1", "\u5fae\u4fe1", "\u6027\u522b", "\u5e74\u9f84", "\u7c4d\u8d2f", "\u57fa\u672c\u4fe1\u606f",
            "\u6c42\u804c\u610f\u5411", "\u671f\u671b\u85aa\u8d44", "\u5730\u5740", "\u5bf9\u63a5\u4f01\u4e1a",
            "\u4f01\u4e1a", "\u9762\u8bae", "\u5b66\u751f", "\u4e13\u4e1a", "\u5b66\u9662", "\u5927\u5b66",
            "\u5b66\u6821", "\u9662\u6821", "\u5c97\u4f4d", "\u610f\u5411", "\u85aa\u8d44", "\u7b80\u5386",
            "\u8d44\u683c\u8bc1\u4e66", "\u6280\u80fd\u7279\u957f", "\u6838\u5fc3\u804c\u8d23",
            "\u9879\u76ee\u4e00", "\u9879\u76ee\u4e8c", "\u9879\u76ee\u4e09",
            "\u4e2a\u4eba\u6280\u80fd", "\u4ed3\u5e93", "\u6a21\u5757", "\u5e73\u53f0", "\u7cfb\u7edf",
            "\u5e74\u9f84", "\u81ea\u6211\u8bc4\u4ef7"
    );
    private static final List<String> PROFILE_FIELD_KEYWORDS = listOf(
            "\u624b\u673a", "\u7535\u8bdd", "\u90ae\u7bb1", "\u5fae\u4fe1", "\u6027\u522b",
            "\u5e74\u9f84", "\u7c4d\u8d2f", "\u51fa\u751f", "\u5c45\u4f4f", "\u6c42\u804c",
            "\u610f\u5411\u5c97\u4f4d", "\u6c42\u804c\u5c97\u4f4d", "\u5230\u5c97\u65f6\u95f4",
            "email", "phone"
    );
    private static final List<String> CONTACT_HINT_KEYWORDS = listOf(
            "\u624b\u673a", "\u7535\u8bdd", "\u90ae\u7bb1", "\u5fae\u4fe1", "email", "phone", "@"
    );
    private static final Map<String, List<String>> SECTION_HEADER_KEYWORDS = linkedMapOf(
            "education", listOf("\u6559\u80b2\u80cc\u666f", "\u6559\u80b2\u7ecf\u5386", "\u5b66\u5386", "education", "academic", "educational background"),
            "experience", listOf("\u5de5\u4f5c\u7ecf\u5386", "\u5b9e\u4e60\u7ecf\u5386", "\u5de5\u4f5c\u7ecf\u9a8c", "experience", "employment", "work history", "internship experience"),
            "projects", listOf("\u9879\u76ee\u7ecf\u5386", "\u9879\u76ee\u7ecf\u9a8c", "\u9879\u76ee", "projects", "project"),
            "skills", listOf("\u4e13\u4e1a\u6280\u80fd", "\u6280\u80fd", "\u6280\u80fd\u4fe1\u606f", "\u6280\u672f\u6808", "technical skills", "skills"),
            "certifications", listOf("\u8bc1\u4e66", "\u8bc1\u4e66\u8ba4\u8bc1", "\u8ba4\u8bc1", "certifications", "certificates"),
            "achievements", listOf("\u6210\u679c", "\u5956\u9879", "\u6210\u679c\u5956\u9879", "\u8363\u8a89", "achievements", "awards", "honors", "award experience")
    );
    private static final List<String> EDUCATION_HINT_KEYWORDS = listOf(
            "\u5927\u5b66", "\u5b66\u9662", "\u672c\u79d1", "\u7855\u58eb", "\u535a\u58eb", "\u5b66\u58eb",
            "\u4e13\u4e1a", "\u4e3b\u4fee\u8bfe\u7a0b", "\u6bd5\u4e1a\u9662\u6821", "\u6559\u80b2", "\u5b66\u4f4d",
            "university", "college", "academic"
    );
    private static final Pattern SCHOOL_NAME_PATTERN = Pattern.compile(
            "([\\u4e00-\\u9fa5A-Za-z（）()\\-]{2,40}(?:大学|学院|职业技术学院|职业学院|专科学校|University|College|Institute))"
    );
    private static final List<String> DOUBLE_FIRST_CLASS_SCHOOLS = listOf(
            "清华大学", "北京大学", "复旦大学", "上海交通大学", "浙江大学", "南京大学", "中国科学技术大学",
            "武汉大学", "华中科技大学", "中国人民大学", "同济大学", "中山大学", "北京航空航天大学"
    );
    private static final List<String> PROJECT_985_SCHOOLS = listOf(
            "清华大学", "北京大学", "复旦大学", "上海交通大学", "浙江大学", "南京大学", "中国科学技术大学",
            "武汉大学", "华中科技大学", "中国人民大学", "同济大学", "中山大学", "北京航空航天大学",
            "西安交通大学", "哈尔滨工业大学", "东南大学", "天津大学", "厦门大学", "南开大学"
    );
    private static final List<String> PROJECT_211_SCHOOLS = listOf(
            "北京邮电大学", "北京交通大学", "华东师范大学", "上海财经大学", "暨南大学", "苏州大学",
            "南京理工大学", "华中师范大学", "湖南大学", "郑州大学", "西南大学", "合肥工业大学"
    );
    private static final List<String> EXPERIENCE_HINT_KEYWORDS = listOf(
            "\u6709\u9650\u516c\u53f8", "\u96c6\u56e2", "\u5de5\u4f5c",
            "\u5b9e\u4e60", "\u4efb\u804c", "\u5c97\u4f4d", "intern", "employment", "experience"
    );
    private static final List<String> PROJECT_HINT_KEYWORDS = listOf(
            "\u9879\u76ee", "\u9879\u76ee\u4ecb\u7ecd", "\u9879\u76ee\u7b80\u4ecb", "\u9879\u76ee\u5730\u5740",
            "\u91cd\u6784", "\u4e0a\u7ebf",
            "project", "system", "platform", "module"
    );
    private static final List<String> SKILL_HINT_KEYWORDS = listOf(
            "\u6280\u672f\u6808", "\u4f7f\u7528\u6280\u672f", "\u719f\u6089", "\u638c\u63e1", "\u4e86\u89e3",
            "\u8bed\u8a00\u4e0e\u57fa\u7840", "\u6570\u636e\u5e93\u4e0e\u7f13\u5b58", "\u5e76\u53d1\u4e0e\u6027\u80fd",
            "\u6846\u67b6\u4e0e\u4e2d\u95f4\u4ef6", "\u6280\u80fd", "skills", "technical"
    );
    private static final List<String> CERTIFICATION_HINT_KEYWORDS = listOf(
            "\u8bc1\u4e66", "\u8ba4\u8bc1", "\u8f6f\u8003", "\u8f6f\u4ef6\u8bbe\u8ba1\u5e08",
            "cet", "\u82f1\u8bed\u516d\u7ea7", "\u8d44\u683c"
    );
    private static final List<String> ACHIEVEMENT_HINT_KEYWORDS = listOf(
            "\u83b7\u5956", "\u5956\u5b66\u91d1", "\u7ade\u8d5b", "\u5956", "\u8363\u8a89",
            "\u56fd\u4e09", "\u7701\u4e8c", "\u4e00\u7b49\u5956", "\u4e8c\u7b49\u5956", "\u4e09\u7b49\u5956",
            "award", "honor", "competition"
    );
    private static final List<String> TECH_TERM_KEYWORDS = listOf(
            "java", "spring", "springboot", "spring cloud", "mysql", "redis", "rabbitmq", "rocketmq",
            "nginx", "jwt", "minio", "mybatis", "mybatis-plus", "juc", "jvm", "go", "gin", "gorm",
            "c#", "c/c++", "labview", "mqtt", "tcp", "sql", "linux"
    );
    private static final List<String> SECTION_OUTPUT_ORDER = listOf(
            "education", "experience", "projects", "skills", "certifications", "achievements"
    );
    private static final List<String> SECTION_CLASSIFY_ORDER = listOf(
            "certifications", "achievements", "skills", "projects", "experience", "education"
    );
    private static final List<String> EXPERIENCE_EMPLOYER_HINT_KEYWORDS = listOf(
            "有限公司", "公司", "集团", "科技", "银行", "研究院", "研究所", "事务所", "工作室"
    );
    private static final List<String> EXPERIENCE_ROLE_HINT_KEYWORDS = listOf(
            "实习", "实习生", "工程师", "开发", "测试", "架构师", "经理", "主管", "顾问", "任职", "岗位"
    );
    private static final List<String> EXPERIENCE_NOISE_KEYWORDS = listOf(
            "项目", "项目介绍", "项目简介", "项目地址", "挑战杯", "竞赛", "大学生", "校园经历", "实验室", "成员"
    );
    private static final List<String> EDUCATION_NOISE_KEYWORDS = listOf(
            "校园经历", "实验室", "成员"
    );

    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;
    private final ObjectMapper configObjectMapper;
    private final SparkLlmService sparkLlmService;
    private final ResumeRecordService resumeRecordService;

    public ResumeScoringService(
            AppProperties appProperties,
            ObjectMapper objectMapper,
            SparkLlmService sparkLlmService,
            ResumeRecordService resumeRecordService
    ) {
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
        this.configObjectMapper = objectMapper.copy().setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        this.sparkLlmService = sparkLlmService;
        this.resumeRecordService = resumeRecordService;
    }

    public Path getResumeDir() {
        return Paths.get(appProperties.getResumeDir());
    }

    public Path getOutputDir() {
        return Paths.get(appProperties.getOutputDir());
    }

    public Path getConfigPath() {
        return Paths.get(appProperties.getConfigPath());
    }

    public ScoringBundle scoreWithDefaults(String jdText) throws IOException {
        return scoreResumes(getResumeDir(), getOutputDir(), jdText);
    }

    public ScoringConfig getScoringConfig() throws IOException {
        return loadConfig(getConfigPath());
    }

    // Config is editable from the UI, so save must tolerate a missing external config directory.
    public ScoringConfig saveScoringConfig(ScoringConfig scoringConfig) throws IOException {
        validateScoringConfig(scoringConfig);
        Path configPath = getConfigPath();
        Path parent = configPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        configObjectMapper.writerWithDefaultPrettyPrinter().writeValue(configPath.toFile(), scoringConfig);
        return scoringConfig;
    }

    public ScoringBundle scoreResumes(Path resumeDir, Path outputDir, String jdText) throws IOException {
        // CLI/batch entry: read PDFs from disk, score them, persist records, then export CSV/JSON summaries.
        Files.createDirectories(outputDir);
        Files.createDirectories(resumeDir);

        ScoringConfig config = loadConfig(getConfigPath());
        JobRequirements jobRequirements = StringUtils.hasText(jdText) ? extractJobRequirements(jdText, config) : null;
        List<Path> pdfFiles = listPdfFiles(resumeDir);
        Map<String, String> displayNameMap = loadDisplayNameMap(resumeDir);
        log.info(
                "开始批量评分。resumeDir={}, outputDir={}, resumeCount={}, jdEnabled={}, jdLength={}",
                resumeDir.toAbsolutePath(),
                outputDir.toAbsolutePath(),
                pdfFiles.size(),
                jobRequirements != null && StringUtils.hasText(jobRequirements.text()),
                jdText == null ? 0 : jdText.length()
        );
        if (pdfFiles.isEmpty()) {
            throw new IOException("在目录 " + resumeDir.toAbsolutePath() + " 中未找到 PDF 简历。");
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        List<Map<String, Object>> detailResults = new ArrayList<>();
        int persistedCount = 0;
        for (Path pdfFile : pdfFiles) {
            String storedFileName = pdfFile.getFileName().toString();
            String displayFileName = resolveDisplayName(storedFileName, displayNameMap);
            try {
                log.info("开始分析简历。displayName={}, storedName={}", displayFileName, storedFileName);
                byte[] pdfBytes = Files.readAllBytes(pdfFile);
                ResumeScoreBundle bundle = scoreResumeByLlmPipeline(pdfBytes, displayFileName, config, jobRequirements);
                PdfTextBundle textBundle = resolvePersistedTextBundle(pdfBytes, displayFileName, bundle);
                persistResumeAnalysis(
                        pdfBytes,
                        storedFileName,
                        displayFileName,
                        textBundle,
                        jobRequirements,
                        bundle,
                        null,
                        null,
                        StringUtils.hasText(jdTextLabel(jobRequirements)) ? jdTextLabel(jobRequirements) : "未绑定岗位 JD",
                        LocalDateTime.now()
                );
                persistedCount++;
                rows.add(buildCsvRow(
                        storedFileName, displayFileName, bundle.totalScore(), bundle.summary(), bundle.results(), bundle.llmEvaluation(),
                        jdTextLabel(jobRequirements), LocalDateTime.now()
                ));
                detailResults.add(buildDetailItem(
                        storedFileName, displayFileName, bundle.totalScore(), bundle.summary(), bundle.results(), bundle.llmEvaluation(),
                        jdTextLabel(jobRequirements), LocalDateTime.now()
                ));
                log.info(
                        "简历分析完成。displayName={}, totalScore={}, recommendation={}, llmAvailable={}",
                        displayFileName,
                        bundle.totalScore(),
                        bundle.summary().getOrDefault("筛选结论", ""),
                        bundle.llmEvaluation() != null && bundle.llmEvaluation().available()
                );
            } catch (Exception ex) {
                log.warn("简历分析失败。displayName={}, storedName={}, message={}", displayFileName, storedFileName, ex.getMessage(), ex);
                Map<String, Object> errorItem = new LinkedHashMap<>();
                errorItem.put("文件标识", storedFileName);
                errorItem.put("简历文件名", displayFileName);
                errorItem.put("错误", ex.getMessage());
                detailResults.add(errorItem);
            }
        }

        rows.sort(this::compareResultsForScreening);
        detailResults.sort(this::compareResultsForScreening);

        for (int index = 0; index < rows.size(); index++) {
            rows.get(index).put("排名", index + 1);
        }
        int rank = 1;
        for (Map<String, Object> item : detailResults) {
            if (item.containsKey("总分")) {
                item.put("排名", rank++);
            }
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("筛选概览", buildScreeningOverview(rows));
        details.put("岗位信息", buildJobInfo(jobRequirements));
        details.put("简历结果", detailResults);

        Path csvPath = outputDir.resolve("resume_scores.csv");
        Path jsonPath = outputDir.resolve("resume_scores.json");
        writeCsv(csvPath, rows);
        writeJson(jsonPath, details);
        log.info(
                "批量评分完成。resumeCount={}, persistedCount={}, csvPath={}, jsonPath={}",
                rows.size(),
                persistedCount,
                csvPath.toAbsolutePath(),
                jsonPath.toAbsolutePath()
        );
        return new ScoringBundle(rows, details, csvPath, jsonPath, pdfFiles.size(), persistedCount);
    }

    public ScoringBundle scoreUploadedResumes(
            AuthenticatedUser interviewer,
            JobJdPresetDO jdPreset,
            List<org.springframework.web.multipart.MultipartFile> resumeFiles
    ) throws IOException {
        // Web entry: score uploaded PDFs for one interviewer under one selected JD preset.
        if (interviewer == null) {
            throw new IllegalArgumentException("当前面试官信息不能为空。");
        }
        if (jdPreset == null || !StringUtils.hasText(jdPreset.getJdText())) {
            throw new IllegalArgumentException("请先选择有效的岗位 JD 预设。");
        }
        if (resumeFiles == null || resumeFiles.isEmpty()) {
            throw new IllegalArgumentException("请至少上传一份 PDF 简历。");
        }

        Files.createDirectories(getOutputDir());
        ScoringConfig config = loadConfig(getConfigPath());
        JobRequirements jobRequirements = extractJobRequirements(jdPreset.getJdText(), config);

        List<Map<String, Object>> rows = new ArrayList<>();
        List<Map<String, Object>> detailResults = new ArrayList<>();
        int processedCount = 0;
        int persistedCount = 0;
        LocalDateTime uploadTime = LocalDateTime.now();

        for (org.springframework.web.multipart.MultipartFile resumeFile : resumeFiles) {
            if (resumeFile == null || resumeFile.isEmpty()) {
                continue;
            }
            String originalFileName = resumeFile.getOriginalFilename();
            if (!StringUtils.hasText(originalFileName) || !originalFileName.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                continue;
            }
            processedCount++;

            String storedFileName = generateStoredFileName(originalFileName);
            String displayFileName = normalizeOriginalFilename(originalFileName);
            try {
                byte[] pdfBytes = resumeFile.getBytes();
                ResumeScoreBundle bundle = scoreResumeByLlmPipeline(pdfBytes, displayFileName, config, jobRequirements);
                PdfTextBundle textBundle = resolvePersistedTextBundle(pdfBytes, displayFileName, bundle);
                persistResumeAnalysis(
                        pdfBytes,
                        storedFileName,
                        displayFileName,
                        textBundle,
                        jobRequirements,
                        bundle,
                        interviewer.id(),
                        jdPreset.getId(),
                        jdPreset.getPresetName(),
                        uploadTime
                );
                persistedCount++;
                rows.add(buildCsvRow(
                        storedFileName, displayFileName, bundle.totalScore(), bundle.summary(), bundle.results(), bundle.llmEvaluation(),
                        jdPreset.getPresetName(), uploadTime
                ));
                detailResults.add(buildDetailItem(
                        storedFileName, displayFileName, bundle.totalScore(), bundle.summary(), bundle.results(), bundle.llmEvaluation(),
                        jdPreset.getPresetName(), uploadTime
                ));
            } catch (Exception ex) {
                Map<String, Object> errorItem = new LinkedHashMap<>();
                errorItem.put("文件标识", storedFileName);
                errorItem.put("简历文件名", displayFileName);
                errorItem.put("岗位JD", jdPreset.getPresetName());
                errorItem.put("错误", ex.getMessage());
                detailResults.add(errorItem);
                log.warn("上传评分失败。userId={}, jdPresetId={}, displayName={}, message={}",
                        interviewer.id(), jdPreset.getId(), displayFileName, ex.getMessage(), ex);
            }
        }

        rows.sort(this::compareResultsForScreening);
        detailResults.sort(this::compareResultsForScreening);
        for (int index = 0; index < rows.size(); index++) {
            rows.get(index).put("排名", index + 1);
        }
        int rank = 1;
        for (Map<String, Object> item : detailResults) {
            if (item.containsKey("总分")) {
                item.put("排名", rank++);
            }
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("筛选概览", buildScreeningOverview(rows));
        details.put("岗位信息", buildJobInfo(jobRequirements));
        details.put("简历结果", detailResults);

        Path csvPath = getOutputDir().resolve("resume_scores.csv");
        Path jsonPath = getOutputDir().resolve("resume_scores.json");
        writeCsv(csvPath, rows);
        writeJson(jsonPath, details);
        return new ScoringBundle(rows, details, csvPath, jsonPath, processedCount, persistedCount);
    }

    private ScoringConfig loadConfig(Path configPath) throws IOException {
        // Deployment fallback:
        // 1. Prefer external config/scoring_config.json for runtime tuning.
        // 2. Fall back to the classpath copy bundled in the jar when the external file is absent.
        if (configPath != null && Files.exists(configPath)) {
            return configObjectMapper.readValue(Files.newBufferedReader(configPath, StandardCharsets.UTF_8), ScoringConfig.class);
        }
        try (InputStream inputStream = ResumeScoringService.class.getClassLoader().getResourceAsStream("scoring_config.json")) {
            if (inputStream == null) {
                throw new IOException("评分配置文件不存在：" + configPath + "，且 classpath:scoring_config.json 不存在。");
            }
            return configObjectMapper.readValue(inputStream, ScoringConfig.class);
        }
    }

    private void validateScoringConfig(ScoringConfig scoringConfig) {
        if (scoringConfig == null || safeDimensions(scoringConfig.getDimensions()).isEmpty()) {
            throw new IllegalArgumentException("评分配置不能为空，且至少需要一个评分维度。");
        }
        for (DimensionConfig dimension : safeDimensions(scoringConfig.getDimensions())) {
            if (!StringUtils.hasText(dimension.getName())) {
                throw new IllegalArgumentException("评分维度名称不能为空。");
            }
            if (dimension.getWeight() < 0) {
                throw new IllegalArgumentException("评分维度权重不能小于 0。");
            }
        }
        if (scoringConfig.getJobMatch() != null && scoringConfig.getJobMatch().getWeight() < 0) {
            throw new IllegalArgumentException("岗位匹配度权重不能小于 0。");
        }
        if (scoringConfig.getLlmScoring() != null && scoringConfig.getLlmScoring().getWeight() < 0) {
            throw new IllegalArgumentException("大模型语义评分权重不能小于 0。");
        }
    }

    private List<Path> listPdfFiles(Path resumeDir) throws IOException {
        try (Stream<Path> pathStream = Files.list(resumeDir)) {
            return pathStream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf"))
                    .sorted()
                    .collect(Collectors.toList());
        }
    }

    private PdfTextBundle extractTextFromPdf(Path pdfPath) throws IOException {
        try (PDDocument document = PDDocument.load(pdfPath.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            String rawText = stripper.getText(document);
            return new PdfTextBundle(normalizeMultilineText(rawText), normalizeText(rawText));
        }
    }

    private PdfTextBundle extractTextFromPdf(byte[] pdfBytes) throws IOException {
        try (PDDocument document = PDDocument.load(pdfBytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            String rawText = stripper.getText(document);
            return new PdfTextBundle(normalizeMultilineText(rawText), normalizeText(rawText));
        }
    }

    private ResumeScoreBundle scoreResumePdfWithFallback(byte[] pdfBytes, String fileName, ScoringConfig config, JobRequirements jobRequirements) throws IOException {
        // Use the cheapest path first. Most text PDFs can be handled by PDFBox.
        // Only fall back to direct LLM PDF understanding when the extracted text is missing or unusable.
        log.info("开始分析 PDF 简历。fileName={}, fileSize={}, jdLength={}",
                fileName,
                pdfBytes == null ? 0 : pdfBytes.length,
                jobRequirements == null || jobRequirements.text() == null ? 0 : jobRequirements.text().length());

        PdfTextBundle textBundle = null;
        try {
            textBundle = extractTextFromPdf(pdfBytes);
        } catch (Exception ex) {
            log.warn("PDFBox 提取文本失败，准备回退到大模型。fileName={}, message={}", fileName, ex.getMessage());
        }

        if (hasUsablePdfText(textBundle)) {
            log.info("PDFBox 文本提取成功，优先使用文本评分。fileName={}, rawLength={}, normalizedLength={}",
                    fileName,
                    textBundle.rawText() == null ? 0 : textBundle.rawText().length(),
                    textBundle.normalizedText() == null ? 0 : textBundle.normalizedText().length());
            return scoreResume(textBundle.rawText(), textBundle.normalizedText(), config, jobRequirements);
        }

        log.info("PDFBox 未提取到足够文本，回退到大模型直读 PDF。fileName={}, rawLength={}, normalizedLength={}",
                fileName,
                textBundle == null || textBundle.rawText() == null ? 0 : textBundle.rawText().length(),
                textBundle == null || textBundle.normalizedText() == null ? 0 : textBundle.normalizedText().length());
        return scoreResumePdf(pdfBytes, fileName, config, jobRequirements);
    }

    private ResumeScoreBundle scoreResumePdf(byte[] pdfBytes, String fileName, ScoringConfig config, JobRequirements jobRequirements) {
        // In the PDF-LLM path, the model acts as a document reader.
        // Final scoring still runs through the same rule-based pipeline below.
        log.info("开始使用大模型直读 PDF 评分。fileName={}, fileSize={}, jdLength={}",
                fileName,
                pdfBytes == null ? 0 : pdfBytes.length,
                jobRequirements == null || jobRequirements.text() == null ? 0 : jobRequirements.text().length());

        LlmEvaluation llmEvaluation = sparkLlmService.evaluateResumePdf(pdfBytes, fileName, jobRequirements == null ? "" : jobRequirements.text());
        if (llmEvaluation == null || !llmEvaluation.available()) {
            throw new IllegalStateException(llmEvaluation == null ? "文件理解模型未返回结果。" : llmEvaluation.errorMessage());
        }

        String extractedText = buildScoringTextFromLlm(llmEvaluation);
        if (!StringUtils.hasText(extractedText)) {
            throw new IllegalStateException("文件理解模型未返回可用的简历文本。");
        }
        return scoreResumePdfUsingExtractedText(extractedText, config, jobRequirements, llmEvaluation);
    }

    private ResumeScoreBundle scoreResumePdfUsingExtractedText(
            String extractedText,
            ScoringConfig config,
            JobRequirements jobRequirements,
            LlmEvaluation llmEvaluation
    ) {
        // This method scores the effective resume text after extraction.
        // The source can be PDFBox text or text reconstructed by the PDF-reading model.
        List<ScoreResult> results = new ArrayList<ScoreResult>();
        double totalWeight = 0.0;
        double weightedSum = 0.0;

        for (DimensionConfig dimension : safeDimensions(config.getDimensions())) {
            ScoreResult scoreResult = scorePdfDimension(extractedText, llmEvaluation, dimension, jobRequirements);
            if (scoreResult == null) {
                continue;
            }
            results.add(scoreResult);
            weightedSum += scoreResult.score() * scoreResult.weight();
            totalWeight += scoreResult.weight();
        }

        if (jobRequirements != null && StringUtils.hasText(jobRequirements.text())) {
            double jobMatchWeight = config.getJobMatch() == null ? 20.0 : config.getJobMatch().getWeight();
            ScoreResult jobMatchResult = scorePdfJobMatch(extractedText, llmEvaluation, jobRequirements, jobMatchWeight);
            results.add(jobMatchResult);
            weightedSum += jobMatchResult.score() * jobMatchResult.weight();
            totalWeight += jobMatchResult.weight();
        }

        results = applyL2Normalization(results);
        weightedSum = recalculateWeightedSum(results);
        totalWeight = recalculateTotalWeight(results);

        if (config.getLlmScoring() != null && config.getLlmScoring().isEnabled() && llmEvaluation != null && llmEvaluation.available()) {
            results = mergeLlmDimensionScores(results, llmEvaluation);
            weightedSum = recalculateWeightedSum(results);
            totalWeight = recalculateTotalWeight(results);

            ScoreResult llmScoreResult = new ScoreResult(
                    "llm_semantic",
                    config.getLlmScoring().getWeight(),
                    llmEvaluation.semanticScore(),
                    "大模型通过 PDF 直接给出的语义总分：" + llmEvaluation.summary()
            );
            results.add(llmScoreResult);
            results = applyL2Normalization(results);
            weightedSum = recalculateWeightedSum(results);
            totalWeight = recalculateTotalWeight(results);
        }

        double totalScore = totalWeight == 0 ? 0.0 : calibrateTotalScore(round(weightedSum / totalWeight), results, llmEvaluation);
        totalScore = applyPdfRoleConflictPenalty(totalScore, extractedText, llmEvaluation, jobRequirements);
        Map<String, Object> summary = buildResumeSummary(extractedText, config, totalScore, results, jobRequirements, llmEvaluation);
        return new ResumeScoreBundle(totalScore, results, llmEvaluation, summary);
    }

    private ScoreResult scorePdfDimension(
            String extractedText,
            LlmEvaluation llmEvaluation,
            DimensionConfig dimension,
            JobRequirements jobRequirements
    ) {
        if (dimension == null || !StringUtils.hasText(dimension.getName())) {
            return null;
        }
        String dimensionName = dimension.getName();
        if ("education".equals(dimensionName)) {
            return scorePdfEducation(llmEvaluation, dimension);
        }
        if ("experience".equals(dimensionName)) {
            return scorePdfExperience(extractedText, llmEvaluation, dimension);
        }
        if ("skills".equals(dimensionName)) {
            return scorePdfSkills(extractedText, llmEvaluation, dimension, jobRequirements);
        }
        if ("projects".equals(dimensionName)) {
            return scorePdfProjects(extractedText, llmEvaluation, dimension, jobRequirements);
        }
        if ("certifications".equals(dimensionName)) {
            return scorePdfCertifications(extractedText, llmEvaluation, dimension);
        }
        if ("achievements".equals(dimensionName)) {
            return scorePdfAchievements(extractedText, llmEvaluation, dimension);
        }
        if ("completeness".equals(dimensionName)) {
            return scorePdfCompleteness(extractedText, llmEvaluation, dimension);
        }
        return null;
    }

    private ResumeScoreBundle scoreResumeByLlmPipeline(
            byte[] pdfBytes,
            String fileName,
            ScoringConfig config,
            JobRequirements jobRequirements
    ) {
        log.info("开始使用大模型双阶段评分。fileName={}, fileSize={}, jdLength={}",
                fileName,
                pdfBytes == null ? 0 : pdfBytes.length,
                jobRequirements == null || jobRequirements.text() == null ? 0 : jobRequirements.text().length());

        LlmEvaluation extractionEvaluation = sparkLlmService.evaluateResumePdf(pdfBytes, fileName, "");
        if (extractionEvaluation == null || !extractionEvaluation.available()) {
            throw new IllegalStateException(extractionEvaluation == null ? "文件理解模型未返回结果。" : extractionEvaluation.errorMessage());
        }

        String extractedText = buildScoringTextFromLlm(extractionEvaluation);
        if (!StringUtils.hasText(extractedText)) {
            throw new IllegalStateException("文件理解模型未返回可用的结构化简历文本。");
        }

        log.info("大模型结构化提取完成，开始使用大模型打分。fileName={}, extractedLength={}",
                fileName, extractedText.length());

        LlmEvaluation scoringEvaluation = sparkLlmService.evaluateResume(
                extractedText,
                jobRequirements == null ? "" : jobRequirements.text(),
                extractionEvaluation.semanticScore()
        );
        if (scoringEvaluation == null || !scoringEvaluation.available()) {
            log.warn("大模型打分失败，回退到提取阶段返回的评分。fileName={}, message={}",
                    fileName, scoringEvaluation == null ? "null" : scoringEvaluation.errorMessage());
            scoringEvaluation = extractionEvaluation;
        }

        LlmEvaluation mergedEvaluation = mergeLlmEvaluations(extractionEvaluation, scoringEvaluation);
        List<ScoreResult> dimensionResults = buildLlmOnlyScoreResults(config, mergedEvaluation, jobRequirements);
        dimensionResults = applyL2Normalization(dimensionResults);

        double weightedSum = recalculateWeightedSum(dimensionResults);
        double totalWeight = recalculateTotalWeight(dimensionResults);
        double weightedAverage = totalWeight == 0.0 ? mergedEvaluation.semanticScore() : round(weightedSum / totalWeight);
        double totalScore = round(mergedEvaluation.semanticScore() * 0.60 + weightedAverage * 0.40);
        totalScore = applyPdfRoleConflictPenalty(totalScore, extractedText, mergedEvaluation, jobRequirements);

        List<ScoreResult> finalResults = new ArrayList<ScoreResult>(dimensionResults);
        if (config.getLlmScoring() != null && config.getLlmScoring().isEnabled()) {
            finalResults.add(new ScoreResult(
                    "llm_semantic",
                    config.getLlmScoring().getWeight(),
                    mergedEvaluation.semanticScore(),
                    "大模型综合语义评分：" + defaultIfBlank(mergedEvaluation.summary(), "未返回摘要")
            ));
        }

        Map<String, Object> summary = buildResumeSummary(extractedText, config, totalScore, finalResults, jobRequirements, mergedEvaluation);
        return new ResumeScoreBundle(totalScore, finalResults, mergedEvaluation, summary);
    }

    private LlmEvaluation mergeLlmEvaluations(LlmEvaluation extractionEvaluation, LlmEvaluation scoringEvaluation) {
        LlmEvaluation extraction = extractionEvaluation == null ? scoringEvaluation : extractionEvaluation;
        LlmEvaluation scoring = scoringEvaluation == null ? extraction : scoringEvaluation;
        if (extraction == null && scoring == null) {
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
                    "",
                    "",
                    "大模型未返回结果",
                    0L,
                    0L,
                    0L
            );
        }

        return new LlmEvaluation(
                extraction.available() || scoring.available(),
                scoring.available() ? scoring.semanticScore() : extraction.semanticScore(),
                scoring.available() && scoring.dimensionScores() != null && !scoring.dimensionScores().isEmpty()
                        ? scoring.dimensionScores()
                        : extraction.dimensionScores(),
                firstNonBlank(extraction.candidateName(), scoring.candidateName()),
                firstNonBlank(extraction.phone(), scoring.phone()),
                firstNonBlank(extraction.email(), scoring.email()),
                firstNonBlank(extraction.educationDegree(), scoring.educationDegree()),
                firstNonBlank(extraction.schoolName(), scoring.schoolName()),
                firstNonBlank(extraction.schoolLevel(), scoring.schoolLevel()),
                extraction.workYears() > 0 ? extraction.workYears() : scoring.workYears(),
                firstNonBlank(extraction.educationContent(), scoring.educationContent()),
                firstNonBlank(extraction.experienceContent(), scoring.experienceContent()),
                firstNonBlank(extraction.projectContent(), scoring.projectContent()),
                firstNonBlank(extraction.skillsContent(), scoring.skillsContent()),
                firstNonBlank(extraction.certificationsContent(), scoring.certificationsContent()),
                firstNonBlank(extraction.achievementsContent(), scoring.achievementsContent()),
                firstNonBlank(extraction.extractedText(), scoring.extractedText()),
                firstNonBlank(scoring.summary(), extraction.summary()),
                firstNonBlank(scoring.fitSummary(), extraction.fitSummary()),
                firstNonEmpty(scoring.strengths(), extraction.strengths()),
                firstNonEmpty(scoring.risks(), extraction.risks()),
                firstNonEmpty(scoring.suggestions(), extraction.suggestions()),
                firstNonEmpty(scoring.interviewerFocus(), extraction.interviewerFocus()),
                firstNonEmpty(scoring.interviewQuestions(), extraction.interviewQuestions()),
                firstNonBlank(scoring.recommendation(), extraction.recommendation()),
                firstNonBlank(scoring.reasoning(), extraction.reasoning()),
                firstNonBlank(scoring.rawContent(), extraction.rawContent()),
                firstNonBlank(scoring.provider(), extraction.provider()),
                firstNonBlank(scoring.model(), extraction.model()),
                firstNonBlank(scoring.errorMessage(), extraction.errorMessage()),
                extraction.inputTokens() + scoring.inputTokens(),
                extraction.outputTokens() + scoring.outputTokens(),
                extraction.totalTokens() + scoring.totalTokens()
        );
    }

    private List<ScoreResult> buildLlmOnlyScoreResults(
            ScoringConfig config,
            LlmEvaluation llmEvaluation,
            JobRequirements jobRequirements
    ) {
        List<ScoreResult> results = new ArrayList<ScoreResult>();
        Map<String, Double> dimensionScores = llmEvaluation == null ? Collections.<String, Double>emptyMap() : llmEvaluation.dimensionScores();
        for (DimensionConfig dimension : safeDimensions(config.getDimensions())) {
            if (dimension == null || !StringUtils.hasText(dimension.getName())) {
                continue;
            }
            Double llmScore = dimensionScores.get(dimension.getName());
            if (llmScore == null) {
                continue;
            }
            results.add(new ScoreResult(
                    dimension.getName(),
                    dimension.getWeight(),
                    round(llmScore.doubleValue()),
                    buildLlmDimensionDetail(dimension.getName(), llmEvaluation)
            ));
        }

        if (jobRequirements != null && config.getJobMatch() != null) {
            Double llmJobMatch = dimensionScores.get("job_match");
            if (llmJobMatch != null) {
                results.add(new ScoreResult(
                        "job_match",
                        config.getJobMatch().getWeight(),
                        round(llmJobMatch.doubleValue()),
                        defaultIfBlank(llmEvaluation == null ? "" : llmEvaluation.fitSummary(), "大模型未返回岗位匹配摘要")
                ));
            }
        }
        return results;
    }

    private String buildLlmDimensionDetail(String dimensionName, LlmEvaluation llmEvaluation) {
        if (llmEvaluation == null) {
            return "大模型未返回详情";
        }
        if ("education".equals(dimensionName)) {
            return joinReadableParts("；",
                    "学历：" + defaultIfBlank(llmEvaluation.educationDegree(), "未识别"),
                    "学校：" + defaultIfBlank(llmEvaluation.schoolName(), "未识别"),
                    "层级：" + defaultIfBlank(llmEvaluation.schoolLevel(), "未识别"));
        }
        if ("experience".equals(dimensionName)) {
            return joinReadableParts("；",
                    formatYearsDetail(llmEvaluation.workYears()),
                    clipDetail(llmEvaluation.experienceContent(), 120));
        }
        if ("skills".equals(dimensionName)) {
            return clipDetail(llmEvaluation.skillsContent(), 120);
        }
        if ("projects".equals(dimensionName)) {
            return clipDetail(llmEvaluation.projectContent(), 120);
        }
        if ("certifications".equals(dimensionName)) {
            return clipDetail(llmEvaluation.certificationsContent(), 120);
        }
        if ("achievements".equals(dimensionName)) {
            return clipDetail(llmEvaluation.achievementsContent(), 120);
        }
        if ("completeness".equals(dimensionName)) {
            int fields = 0;
            fields += StringUtils.hasText(llmEvaluation.candidateName()) ? 1 : 0;
            fields += StringUtils.hasText(llmEvaluation.phone()) ? 1 : 0;
            fields += StringUtils.hasText(llmEvaluation.email()) ? 1 : 0;
            fields += StringUtils.hasText(llmEvaluation.educationDegree()) ? 1 : 0;
            fields += StringUtils.hasText(llmEvaluation.schoolName()) ? 1 : 0;
            fields += StringUtils.hasText(llmEvaluation.experienceContent()) ? 1 : 0;
            fields += StringUtils.hasText(llmEvaluation.projectContent()) ? 1 : 0;
            fields += StringUtils.hasText(llmEvaluation.skillsContent()) ? 1 : 0;
            return "大模型识别出核心字段 " + fields + "/8 项";
        }
        return defaultIfBlank(llmEvaluation.summary(), "大模型未返回详情");
    }

    private String clipDetail(String value, int limit) {
        if (!StringUtils.hasText(value)) {
            return "大模型未返回详情";
        }
        String trimmed = value.replaceAll("\\s+", " ").trim();
        if (trimmed.length() <= limit) {
            return trimmed;
        }
        return trimmed.substring(0, limit) + "...";
    }

    private String formatYearsDetail(double workYears) {
        if (workYears <= 0) {
            return "工作年限：未识别";
        }
        return "工作年限：" + formatScore(workYears) + " 年";
    }

    private String joinReadableParts(String delimiter, String... parts) {
        List<String> values = new ArrayList<String>();
        for (String part : parts) {
            if (StringUtils.hasText(part)) {
                values.add(part);
            }
        }
        return values.isEmpty() ? "大模型未返回详情" : String.join(delimiter, values);
    }

    private String firstNonBlank(String first, String second) {
        return StringUtils.hasText(first) ? first : second;
    }

    private List<String> firstNonEmpty(List<String> first, List<String> second) {
        if (first != null && !first.isEmpty()) {
            return first;
        }
        return second == null ? Collections.<String>emptyList() : second;
    }

    private String defaultIfBlank(String value, String defaultValue) {
        return StringUtils.hasText(value) ? value : defaultValue;
    }

    private ScoreResult scorePdfEducation(LlmEvaluation llmEvaluation, DimensionConfig dimension) {
        List<String> details = new ArrayList<String>();
        double score = 0.0;

        String degree = llmEvaluation == null ? "" : llmEvaluation.educationDegree();
        String schoolName = llmEvaluation == null ? "" : llmEvaluation.schoolName();
        String schoolLevel = llmEvaluation == null ? "" : llmEvaluation.schoolLevel();
        String educationText = llmEvaluation == null ? "" : llmEvaluation.educationContent();

        if (StringUtils.hasText(degree)) {
            String lower = degree.toLowerCase(Locale.ROOT);
            if (lower.contains("博")) {
                score += 38.0;
            } else if (lower.contains("硕") || lower.contains("master")) {
                score += 34.0;
            } else if (lower.contains("学士") || lower.contains("本科") || lower.contains("bachelor")) {
                score += 26.0;
            } else if (lower.contains("专") || lower.contains("associate")) {
                score += 16.0;
            } else {
                score += 12.0;
            }
            details.add("识别到学历：" + degree);
        }

        if (StringUtils.hasText(schoolName)) {
            score += 18.0;
            details.add("识别到学校：" + schoolName);
        }

        if (StringUtils.hasText(schoolLevel)) {
            String lower = schoolLevel.toLowerCase(Locale.ROOT);
            if (lower.contains("双一流") || lower.contains("985")) {
                score += 20.0;
            } else if (lower.contains("211")) {
                score += 16.0;
            } else {
                score += 10.0;
            }
            details.add("学校层级：" + schoolLevel);
        }

        if (StringUtils.hasText(educationText)) {
            score += 12.0;
        }

        return new ScoreResult("education", dimension.getWeight(), Math.min(round(score), 100.0), joinOrDefault(details, "教育背景信息较少"));
    }

    private ScoreResult scorePdfExperience(String extractedText, LlmEvaluation llmEvaluation, DimensionConfig dimension) {
        List<String> details = new ArrayList<String>();
        double score = 0.0;
        String experienceText = llmEvaluation == null ? "" : llmEvaluation.experienceContent();
        double workYears = llmEvaluation == null ? 0.0 : llmEvaluation.workYears();
        double targetYears = dimension.getTargetYears() == null || dimension.getTargetYears() <= 0 ? 3.0 : dimension.getTargetYears();

        if (StringUtils.hasText(experienceText)) {
            score += 28.0;
            details.add("识别到实习/工作经历");
        }
        if (workYears > 0) {
            score += Math.min(workYears / targetYears * 35.0, 35.0);
            details.add(String.format(Locale.ROOT, "估算年限 %.1f 年", workYears));
        }

        int quantifiedHits = countQuantifiedHits(extractedText);
        if (quantifiedHits > 0) {
            score += Math.min(quantifiedHits * 6.0, 22.0);
            details.add("量化成果 " + quantifiedHits + " 处");
        }

        if (containsAnyKeyword(extractedText.toLowerCase(Locale.ROOT), Arrays.asList("实习", "测试", "开发", "项目"))) {
            score += 10.0;
        }
        return new ScoreResult("experience", dimension.getWeight(), Math.min(round(score), 100.0), joinOrDefault(details, "经验经历信息较少"));
    }

    private ScoreResult scorePdfSkills(
            String extractedText,
            LlmEvaluation llmEvaluation,
            DimensionConfig dimension,
            JobRequirements jobRequirements
    ) {
        List<String> details = new ArrayList<String>();
        String skillText = joinWithNewline(extractedText, llmEvaluation == null ? "" : llmEvaluation.skillsContent());
        List<String> matched = new ArrayList<String>();
        int hitCount = 0;

        for (String keyword : buildPdfKeywordSet(dimension, jobRequirements)) {
            if (containsKeyword(skillText, keyword)) {
                hitCount++;
                if (matched.size() < 8) {
                    matched.add(keyword);
                }
            }
        }

        double score = Math.min(hitCount * 8.0, 72.0);
        if (StringUtils.hasText(llmEvaluation == null ? "" : llmEvaluation.skillsContent())) {
            score += 18.0;
        }
        if (containsAnyKeyword(skillText.toLowerCase(Locale.ROOT), Arrays.asList("java", "python", "mysql", "linux", "selenium", "postman", "jmeter", "playwright", "appium", "测试"))) {
            score += 10.0;
        }
        details.add("技能命中 " + hitCount + " 项");
        if (!matched.isEmpty()) {
            details.add("命中关键词：" + String.join(" / ", matched));
        }
        return new ScoreResult("skills", dimension.getWeight(), Math.min(round(score), 100.0), joinOrDefault(details, "技能信息较少"));
    }

    private ScoreResult scorePdfProjects(
            String extractedText,
            LlmEvaluation llmEvaluation,
            DimensionConfig dimension,
            JobRequirements jobRequirements
    ) {
        List<String> details = new ArrayList<String>();
        String projectText = joinWithNewline(extractedText, llmEvaluation == null ? "" : llmEvaluation.projectContent(), llmEvaluation == null ? "" : llmEvaluation.achievementsContent());
        int quantifiedHits = countQuantifiedHits(projectText);
        int keywordHits = 0;
        for (String keyword : buildPdfKeywordSet(dimension, jobRequirements)) {
            if (containsKeyword(projectText, keyword)) {
                keywordHits++;
            }
        }

        double score = 0.0;
        if (StringUtils.hasText(llmEvaluation == null ? "" : llmEvaluation.projectContent())) {
            score += 35.0;
            details.add("识别到项目经历");
        }
        score += Math.min(keywordHits * 6.0, 30.0);
        score += Math.min(quantifiedHits * 5.0, 20.0);
        if (containsAnyKeyword(projectText.toLowerCase(Locale.ROOT), Arrays.asList("项目", "测试", "接口", "自动化", "系统", "平台"))) {
            score += 10.0;
        }
        details.add("项目关键词命中 " + keywordHits + " 项");
        return new ScoreResult("projects", dimension.getWeight(), Math.min(round(score), 100.0), joinOrDefault(details, "项目经历信息较少"));
    }

    private ScoreResult scorePdfCertifications(String extractedText, LlmEvaluation llmEvaluation, DimensionConfig dimension) {
        List<String> details = new ArrayList<String>();
        String certText = joinWithNewline(extractedText, llmEvaluation == null ? "" : llmEvaluation.certificationsContent());
        double score = 0.0;
        if (StringUtils.hasText(llmEvaluation == null ? "" : llmEvaluation.certificationsContent())) {
            score += 45.0;
        }
        if (containsAnyKeyword(certText.toLowerCase(Locale.ROOT), Arrays.asList("证书", "认证", "软考", "cet", "六级", "四级"))) {
            score += 35.0;
            details.add("识别到证书/认证信息");
        }
        return new ScoreResult("certifications", dimension.getWeight(), Math.min(round(score), 100.0), joinOrDefault(details, "证书认证信息较少"));
    }

    private ScoreResult scorePdfAchievements(String extractedText, LlmEvaluation llmEvaluation, DimensionConfig dimension) {
        List<String> details = new ArrayList<String>();
        String achievementText = joinWithNewline(extractedText, llmEvaluation == null ? "" : llmEvaluation.achievementsContent());
        double score = 0.0;
        if (StringUtils.hasText(llmEvaluation == null ? "" : llmEvaluation.achievementsContent())) {
            score += 35.0;
        }
        if (containsAnyKeyword(achievementText.toLowerCase(Locale.ROOT), Arrays.asList("奖", "竞赛", "奖学金", "一等奖", "二等奖", "三等奖", "排名"))) {
            score += 40.0;
            details.add("识别到获奖/竞赛信息");
        }
        score += Math.min(countQuantifiedHits(achievementText) * 6.0, 15.0);
        return new ScoreResult("achievements", dimension.getWeight(), Math.min(round(score), 100.0), joinOrDefault(details, "成果奖项信息较少"));
    }

    private ScoreResult scorePdfCompleteness(String extractedText, LlmEvaluation llmEvaluation, DimensionConfig dimension) {
        double score = 0.0;
        int blocks = 0;
        if (StringUtils.hasText(llmEvaluation == null ? "" : llmEvaluation.candidateName())) {
            score += 12.0;
            blocks++;
        }
        if (StringUtils.hasText(llmEvaluation == null ? "" : llmEvaluation.phone())) {
            score += 12.0;
            blocks++;
        }
        if (StringUtils.hasText(llmEvaluation == null ? "" : llmEvaluation.email())) {
            score += 12.0;
            blocks++;
        }
        if (StringUtils.hasText(llmEvaluation == null ? "" : llmEvaluation.educationContent())) {
            score += 16.0;
            blocks++;
        }
        if (StringUtils.hasText(llmEvaluation == null ? "" : llmEvaluation.experienceContent())) {
            score += 16.0;
            blocks++;
        }
        if (StringUtils.hasText(llmEvaluation == null ? "" : llmEvaluation.skillsContent())) {
            score += 16.0;
            blocks++;
        }
        if (StringUtils.hasText(llmEvaluation == null ? "" : llmEvaluation.projectContent())) {
            score += 16.0;
            blocks++;
        }
        return new ScoreResult("completeness", dimension.getWeight(), Math.min(round(score), 100.0), "识别到核心信息块 " + blocks + " 项");
    }

    private ScoreResult scorePdfJobMatch(String extractedText, LlmEvaluation llmEvaluation, JobRequirements jobRequirements, double weight) {
        List<String> jdKeywords = new ArrayList<String>();
        if (jobRequirements != null) {
            jdKeywords.addAll(safeList(jobRequirements.keywords()));
            Matcher enMatcher = EN_TOKEN_PATTERN.matcher(jobRequirements.text());
            while (enMatcher.find()) {
                jdKeywords.add(enMatcher.group().toLowerCase(Locale.ROOT));
            }
            Matcher cnMatcher = CN_TOKEN_PATTERN.matcher(jobRequirements.text());
            while (cnMatcher.find()) {
                String token = cnMatcher.group();
                if (token.length() >= 2 && !JD_STOPWORDS.contains(token)) {
                    jdKeywords.add(token);
                }
            }
        }
        List<String> matched = new ArrayList<String>();
        int hitCount = 0;
        for (String keyword : jdKeywords) {
            if (containsKeyword(extractedText, keyword)) {
                hitCount++;
                if (matched.size() < 8) {
                    matched.add(keyword);
                }
            }
        }

        double coverage = jdKeywords.isEmpty() ? 0.0 : (double) hitCount / jdKeywords.size();
        double score = coverage * 70.0;

        String lowerText = extractedText.toLowerCase(Locale.ROOT);
        String lowerJd = jobRequirements == null || jobRequirements.text() == null ? "" : jobRequirements.text().toLowerCase(Locale.ROOT);
        int backendEvidence = countContains(lowerText, Arrays.asList("java", "spring", "springboot", "jvm", "mysql", "redis", "linux", "git", "maven", "sql", "后端"));
        int testEvidence = countContains(lowerText, Arrays.asList("测试", "test", "bug", "缺陷", "自动化", "测试用例", "postman", "jmeter", "selenium", "appium", "playwright", "回归"));
        if (lowerJd.contains("测试") || lowerJd.contains("test")) {
            score += Math.min(testEvidence * 5.0, 24.0);
            if (testEvidence < 2) {
                score -= 10.0;
            }
        }
        if (lowerJd.contains("java")) {
            score += Math.min(backendEvidence * 5.0, 24.0);
            if (backendEvidence < 3) {
                score -= 12.0;
            }
            if (testEvidence >= backendEvidence + 2) {
                score -= 18.0;
            }
        }

        Double llmJobMatch = llmEvaluation == null || llmEvaluation.dimensionScores() == null ? null : llmEvaluation.dimensionScores().get("job_match");
        if (llmJobMatch != null) {
            score = score * 0.70 + llmJobMatch.doubleValue() * 0.30;
        }

        List<String> details = new ArrayList<String>();
        details.add("JD 关键词命中 " + hitCount + "/" + jdKeywords.size());
        if (!matched.isEmpty()) {
            details.add("命中关键词：" + String.join(" / ", matched));
        }
        return new ScoreResult("job_match", weight, Math.min(round(score), 100.0), joinOrDefault(details, "岗位匹配信息较少"));
    }

    private int countContains(String text, List<String> keywords) {
        if (!StringUtils.hasText(text) || keywords == null || keywords.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (String keyword : keywords) {
            if (containsKeyword(text, keyword)) {
                count++;
            }
        }
        return count;
    }

    private double applyPdfRoleConflictPenalty(
            double totalScore,
            String extractedText,
            LlmEvaluation llmEvaluation,
            JobRequirements jobRequirements
    ) {
        if (jobRequirements == null || !StringUtils.hasText(jobRequirements.text())) {
            return totalScore;
        }
        String lowerJd = jobRequirements.text().toLowerCase(Locale.ROOT);
        String lowerText = joinWithNewline(
                extractedText,
                llmEvaluation == null ? "" : llmEvaluation.summary(),
                llmEvaluation == null ? "" : llmEvaluation.fitSummary(),
                llmEvaluation == null ? "" : llmEvaluation.reasoning()
        ).toLowerCase(Locale.ROOT);
        int backendEvidence = countContains(lowerText, Arrays.asList("java", "spring", "springboot", "jvm", "mysql", "redis", "linux", "git", "maven", "后端"));
        int testEvidence = countContains(lowerText, Arrays.asList("测试", "test", "bug", "缺陷", "自动化", "测试用例", "postman", "jmeter", "selenium", "appium", "playwright", "回归"));
        double penalty = 0.0;

        if ((lowerJd.contains("java") || lowerJd.contains("后端")) && testEvidence >= backendEvidence + 2) {
            penalty += 22.0;
        }
        if ((lowerJd.contains("测试") || lowerJd.contains("test")) && backendEvidence >= testEvidence + 3) {
            penalty += 16.0;
        }
        return Math.max(round(totalScore - penalty), 0.0);
    }

    private List<String> buildPdfKeywordSet(DimensionConfig dimension, JobRequirements jobRequirements) {
        LinkedHashSet<String> keywords = new LinkedHashSet<String>();
        if (dimension != null && dimension.getKeywords() != null) {
            keywords.addAll(dimension.getKeywords());
        }
        if (jobRequirements != null && jobRequirements.keywords() != null) {
            keywords.addAll(jobRequirements.keywords());
        }
        return new ArrayList<String>(keywords);
    }

    private String joinWithNewline(String... values) {
        StringBuilder builder = new StringBuilder();
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (!StringUtils.hasText(value)) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(value.trim());
        }
        return builder.toString();
    }

    private boolean containsKeyword(String text, String keyword) {
        if (!StringUtils.hasText(text) || !StringUtils.hasText(keyword)) {
            return false;
        }
        return text.toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT));
    }

    private PdfTextBundle resolvePersistedTextBundle(byte[] pdfBytes, String fileName, ResumeScoreBundle bundle) {
        PdfTextBundle llmTextBundle = buildTextBundleFromLlm(bundle == null ? null : bundle.llmEvaluation());
        if (hasUsablePdfText(llmTextBundle)) {
            return llmTextBundle;
        }
        try {
            PdfTextBundle textBundle = extractTextFromPdf(pdfBytes);
            if (hasUsablePdfText(textBundle)) {
                return textBundle;
            }
        } catch (Exception ex) {
            log.warn("保存分析结果时 PDFBox 再次提取失败，改用大模型抽取文本。fileName={}, message={}", fileName, ex.getMessage());
        }
        return llmTextBundle;
    }

    private PdfTextBundle buildTextBundleFromLlm(LlmEvaluation llmEvaluation) {
        String rawText = buildScoringTextFromLlm(llmEvaluation);
        return new PdfTextBundle(normalizeMultilineText(rawText), normalizeText(rawText));
    }

    private boolean hasUsablePdfText(PdfTextBundle textBundle) {
        if (textBundle == null) {
            return false;
        }
        String normalizedText = textBundle.normalizedText();
        if (!StringUtils.hasText(normalizedText) || normalizedText.length() < 80) {
            return false;
        }
        return CONTACT_PATTERNS.get("phone").matcher(normalizedText).find()
                || CONTACT_PATTERNS.get("email").matcher(normalizedText).find()
                || normalizedText.contains("教育")
                || normalizedText.contains("工作经历")
                || normalizedText.contains("项目经历")
                || normalizedText.contains("技能");
    }

    private String buildScoringTextFromLlm(LlmEvaluation llmEvaluation) {
        if (llmEvaluation == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        appendSection(builder, llmEvaluation.extractedText());
        appendSection(builder, llmEvaluation.educationContent());
        appendSection(builder, llmEvaluation.experienceContent());
        appendSection(builder, llmEvaluation.projectContent());
        appendSection(builder, llmEvaluation.skillsContent());
        appendSection(builder, llmEvaluation.certificationsContent());
        appendSection(builder, llmEvaluation.achievementsContent());
        return builder.toString().trim();
    }

    private void appendSection(StringBuilder builder, String value) {
        if (StringUtils.hasText(value)) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(value.trim());
        }
    }

    private void persistResumeAnalysis(
            byte[] pdfBytes,
            String storedFileName,
            String displayFileName,
            PdfTextBundle textBundle,
            JobRequirements jobRequirements,
            ResumeScoreBundle bundle,
            Long interviewerId,
            Long jdPresetId,
            String jdPresetName,
            LocalDateTime uploadedAt
    ) throws IOException {
        ContactInfo extractedContactInfo = extractContactInfo(textBundle.rawText());
        ResumeSections sections = resolvePersistedSections(textBundle.rawText(), bundle.llmEvaluation());
        EducationProfile educationProfile = resolveEducationProfile(sections.education(), textBundle.rawText());
        Map<String, Object> summary = bundle.summary();
        LlmEvaluation identityEvaluation = enrichIdentityFieldsIfNeeded(
                pdfBytes,
                displayFileName,
                textBundle.rawText(),
                extractedContactInfo,
                educationProfile,
                bundle.llmEvaluation()
        );
        educationProfile = mergeEducationProfile(educationProfile, identityEvaluation);
        ContactInfo contactInfo = resolveContactInfo(extractedContactInfo, identityEvaluation);
        String candidateName = resolveCandidateName(identityEvaluation, textBundle.rawText(), displayFileName);

        ResumeRecordDO record = new ResumeRecordDO();
        record.setInterviewerId(interviewerId);
        record.setJdPresetId(jdPresetId);
        record.setJdPresetName(StringUtils.hasText(jdPresetName) ? jdPresetName : "未绑定岗位 JD");
        record.setStoredFileName(storedFileName);
        record.setDisplayFileName(displayFileName);
        record.setCandidateName(candidateName);
        record.setEducationDegree(educationProfile.degree());
        record.setSchoolName(educationProfile.schoolName());
        record.setSchoolLevel(educationProfile.schoolLevel());
        record.setPhone(contactInfo.phone());
        record.setEmail(contactInfo.email());
        record.setLinkedin(contactInfo.linkedin());
        record.setGithub(contactInfo.github());
        record.setTotalScore(round(bundle.totalScore()));
        record.setScreeningConclusion(stringValue(summary.get("筛选结论")));
        record.setRiskLevel(stringValue(summary.get("风险等级")));
        record.setInterviewPriority(stringValue(summary.get("面试优先级")));
        record.setOverallLevel(stringValue(summary.get("综合等级")));
        record.setOverallEvaluation(stringValue(summary.get("综合评价")));
        record.setFitSummary(stringValue(summary.get("岗位匹配摘要")));
        record.setCandidateComment(stringValue(summary.get("候选人评语")));
        record.setWorkYears(round(estimateExperienceYearsFromSection(sections.experience())));
        record.setEducationContent(sections.education());
        record.setExperienceContent(sections.experience());
        record.setProjectContent(sections.projects());
        record.setSkillsContent(sections.skills());
        record.setCertificationsContent(sections.certifications());
        record.setAchievementsContent(sections.achievements());
        record.setCandidateSnapshotJson(toJson(summary.get("候选人快照")));
        record.setHardRequirementChecksJson(toJson(summary.get("硬性条件判断")));
        record.setHighlightsJson(toJson(summary.get("优势亮点")));
        record.setRiskPointsJson(toJson(summary.get("风险提示")));
        record.setInterviewFocusJson(toJson(summary.get("面试关注项")));
        record.setInterviewQuestionsJson(toJson(summary.get("建议追问问题")));
        record.setNextStepsJson(toJson(summary.get("推进建议")));
        record.setLlmAnalysisJson(toJson(buildLlmAnalysisReadable(bundle.llmEvaluation())));
        record.setJdText(jobRequirements == null ? "" : jobRequirements.text());
        record.setRawText(textBundle.rawText());
        record.setNormalizedText(textBundle.normalizedText());
        record.setUploadedAt(uploadedAt == null ? LocalDateTime.now() : uploadedAt);
        resumeRecordService.saveResume(record, buildDimensionScores(bundle.results()));
    }

    private List<ResumeDimensionScoreDO> buildDimensionScores(List<ScoreResult> results) {
        List<ResumeDimensionScoreDO> items = new ArrayList<>();
        for (ScoreResult result : results) {
            ResumeDimensionScoreDO item = new ResumeDimensionScoreDO();
            item.setDimensionKey(result.name());
            item.setDimensionLabel(DIMENSION_LABELS.getOrDefault(result.name(), result.name()));
            item.setWeight(result.weight());
            item.setScore(round(result.score()));
            item.setDetails(result.details());
            items.add(item);
        }
        return items;
    }

    private ContactInfo extractContactInfo(String text) {
        String phone = extractBestPhoneNumber(text);
        String email = normalizeEmail(extractFirstMatch(CONTACT_PATTERNS.get("email"), text));
        String linkedin = extractFirstMatch(Pattern.compile("(https?://)?([\\w-]+\\.)?linkedin\\.com/[^\\s]+", Pattern.CASE_INSENSITIVE), text);
        String github = extractFirstMatch(Pattern.compile("(https?://)?([\\w-]+\\.)?github\\.com/[^\\s]+", Pattern.CASE_INSENSITIVE), text);
        return new ContactInfo(phone, email, linkedin, github);
    }

    private ContactInfo resolveContactInfo(ContactInfo extractedContactInfo, LlmEvaluation llmEvaluation) {
        String phone = selectBestPhone(
                extractedContactInfo == null ? "" : extractedContactInfo.phone(),
                llmEvaluation == null ? "" : llmEvaluation.phone()
        );
        String email = selectBestEmail(
                extractedContactInfo == null ? "" : extractedContactInfo.email(),
                llmEvaluation == null ? "" : llmEvaluation.email()
        );
        String linkedin = extractedContactInfo == null ? "" : extractedContactInfo.linkedin();
        String github = extractedContactInfo == null ? "" : extractedContactInfo.github();
        return new ContactInfo(phone, email, linkedin, github);
    }

    private LlmEvaluation enrichIdentityFieldsIfNeeded(
            byte[] pdfBytes,
            String displayFileName,
            String rawText,
            ContactInfo extractedContactInfo,
            EducationProfile educationProfile,
            LlmEvaluation currentEvaluation
    ) {
        if (!needsPdfIdentityEnrichment(rawText, displayFileName, extractedContactInfo, educationProfile, currentEvaluation)) {
            return currentEvaluation;
        }
        if (pdfBytes == null || pdfBytes.length == 0) {
            return currentEvaluation;
        }
        try {
            log.info("关键身份字段缺失，触发 PDF 模型补抽。fileName={}", displayFileName);
            LlmEvaluation pdfEvaluation = sparkLlmService.evaluateResumePdf(pdfBytes, displayFileName, "");
            if (pdfEvaluation != null && pdfEvaluation.available()) {
                return pdfEvaluation;
            }
        } catch (Exception ex) {
            log.warn("PDF 模型补抽失败，继续使用现有结果。fileName={}, message={}", displayFileName, ex.getMessage());
        }
        return currentEvaluation;
    }

    private boolean needsPdfIdentityEnrichment(
            String rawText,
            String displayFileName,
            ContactInfo extractedContactInfo,
            EducationProfile educationProfile,
            LlmEvaluation currentEvaluation
    ) {
        String resolvedName = resolveCandidateName(currentEvaluation, rawText, displayFileName);
        if (!looksLikeCandidateNameReliable(resolvedName)) {
            return true;
        }
        String resolvedPhone = selectBestPhone(
                extractedContactInfo == null ? "" : extractedContactInfo.phone(),
                currentEvaluation == null ? "" : currentEvaluation.phone()
        );
        if (!looksLikePhoneNumber(resolvedPhone)) {
            return true;
        }
        String resolvedEmail = selectBestEmail(
                extractedContactInfo == null ? "" : extractedContactInfo.email(),
                currentEvaluation == null ? "" : currentEvaluation.email()
        );
        if (!looksLikeEmailAddress(resolvedEmail)) {
            return true;
        }
        return needsEducationEnrichment(educationProfile, currentEvaluation);
    }

    private boolean needsEducationEnrichment(EducationProfile educationProfile, LlmEvaluation currentEvaluation) {
        String extractedSchool = educationProfile == null ? "" : educationProfile.schoolName();
        String llmSchool = currentEvaluation == null ? "" : currentEvaluation.schoolName();
        if (!looksLikeReliableSchoolName(extractedSchool)) {
            return !looksLikeReliableSchoolName(llmSchool);
        }
        String extractedDegree = educationProfile == null ? "" : educationProfile.degree();
        return !StringUtils.hasText(extractedDegree) && !StringUtils.hasText(currentEvaluation == null ? "" : currentEvaluation.educationDegree());
    }

    private EducationProfile mergeEducationProfile(EducationProfile extractedProfile, LlmEvaluation llmEvaluation) {
        String degree = extractedProfile == null ? "" : extractedProfile.degree();
        String schoolName = extractedProfile == null ? "" : extractedProfile.schoolName();
        String schoolLevel = extractedProfile == null ? "" : extractedProfile.schoolLevel();

        String llmDegree = llmEvaluation == null ? "" : llmEvaluation.educationDegree();
        String llmSchoolName = llmEvaluation == null ? "" : llmEvaluation.schoolName();

        if (!looksLikeReliableSchoolName(schoolName) && looksLikeReliableSchoolName(llmSchoolName)) {
            schoolName = llmSchoolName;
        }
        if (!StringUtils.hasText(degree) && StringUtils.hasText(llmDegree)) {
            degree = llmDegree;
        }
        if (!StringUtils.hasText(degree) && StringUtils.hasText(schoolName)) {
            degree = "瀛﹀＋";
        }
        if (!StringUtils.hasText(schoolLevel)) {
            schoolLevel = extractSchoolLevelFromReadableText("", "", schoolName);
        }
        return new EducationProfile(degree, schoolName, schoolLevel);
    }

    private boolean looksLikeReliableSchoolName(String schoolName) {
        if (!StringUtils.hasText(schoolName)) {
            return false;
        }
        String normalized = schoolName.replace(" ", "");
        if (normalized.contains("\u5927\u5b66") || normalized.contains("\u804c\u4e1a\u6280\u672f\u5b66\u9662")
                || normalized.contains("\u804c\u4e1a\u5b66\u9662") || normalized.contains("\u4e13\u79d1\u5b66\u6821")) {
            return true;
        }
        if (!normalized.endsWith("\u5b66\u9662")) {
            return false;
        }
        return !normalized.matches(".*(\u8ba1\u7b97\u673a|\u8f6f\u4ef6|\u4fe1\u606f|\u79d1\u5b66|\u6280\u672f|\u5de5\u7a0b|\u7ba1\u7406|\u7ecf\u6d4e|\u5916\u56fd\u8bed|\u7535\u5b50|\u901a\u4fe1|\u7269\u8054\u7f51|\u81ea\u52a8\u5316|\u673a\u7535|\u6570\u5b66|\u91d1\u878d|\u6cd5\u5b66)\u5b66\u9662$");
    }

    private String selectBestPhone(String primary, String fallback) {
        String normalizedPrimary = normalizePhoneNumber(primary);
        if (looksLikePhoneNumber(normalizedPrimary)) {
            return normalizedPrimary;
        }
        String normalizedFallback = normalizePhoneNumber(fallback);
        return looksLikePhoneNumber(normalizedFallback) ? normalizedFallback : "";
    }

    private String selectBestEmail(String primary, String fallback) {
        String normalizedPrimary = normalizeEmail(primary);
        if (looksLikeEmailAddress(normalizedPrimary)) {
            return normalizedPrimary;
        }
        String normalizedFallback = normalizeEmail(fallback);
        return looksLikeEmailAddress(normalizedFallback) ? normalizedFallback : "";
    }

    private String extractBestPhoneNumber(String text) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        Matcher matcher = CONTACT_PATTERNS.get("phone").matcher(text);
        while (matcher.find()) {
            String candidate = normalizePhoneNumber(matcher.group());
            if (looksLikePhoneNumber(candidate)) {
                return candidate;
            }
        }
        return "";
    }

    private String normalizePhoneNumber(String value) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        return value.replaceAll("[^0-9+]", "");
    }

    private boolean looksLikePhoneNumber(String value) {
        if (!StringUtils.hasText(value)) {
            return false;
        }
        String digits = value.replaceAll("\\D", "");
        if (digits.matches("1\\d{10}")) {
            return true;
        }
        return digits.length() >= 10 && digits.length() <= 12 && !digits.matches("(19|20)\\d{2,}");
    }

    private String normalizeEmail(String value) {
        return StringUtils.hasText(value) ? value.trim().toLowerCase(Locale.ROOT) : "";
    }

    private boolean looksLikeEmailAddress(String value) {
        return StringUtils.hasText(value) && CONTACT_PATTERNS.get("email").matcher(value).matches();
    }

    private String extractFirstMatch(Pattern pattern, String text) {
        if (pattern == null || !StringUtils.hasText(text)) {
            return "";
        }
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) {
            return "";
        }
        return matcher.group().replaceAll("\\s+", " ").trim();
    }

    private EducationProfile extractEducationProfile(String educationText, String fallbackText) {
        String source = StringUtils.hasText(educationText) ? educationText : fallbackText;
        if (!StringUtils.hasText(source)) {
            return new EducationProfile("", "", "");
        }

        String degree = "";
        if (source.contains("博士")) {
            degree = "博士";
        } else if (source.contains("硕士") || source.contains("研究生")) {
            degree = "硕士";
        } else if (source.contains("本科") || source.contains("学士")) {
            degree = "学士";
        } else if (source.contains("大专") || source.contains("专科")) {
            degree = "大专";
        }

        String schoolName = "";
        Matcher matcher = SCHOOL_NAME_PATTERN.matcher(source.replace('\n', ' '));
        while (matcher.find()) {
            String candidate = matcher.group(1).trim();
            if (candidate.length() >= 3 && !candidate.contains("毕业设计") && !candidate.contains("主修课程")) {
                schoolName = candidate;
                break;
            }
        }

        String schoolLevel = "";
        if (containsAnyKeyword(source, listOf("双一流"))) {
            schoolLevel = "双一流";
        } else if (containsSchoolName(schoolName, DOUBLE_FIRST_CLASS_SCHOOLS)) {
            schoolLevel = "双一流";
        } else if (containsAnyKeyword(source, listOf("985"))) {
            schoolLevel = "985";
        } else if (containsSchoolName(schoolName, PROJECT_985_SCHOOLS)) {
            schoolLevel = "985";
        } else if (containsAnyKeyword(source, listOf("211"))) {
            schoolLevel = "211";
        } else if (containsSchoolName(schoolName, PROJECT_211_SCHOOLS)) {
            schoolLevel = "211";
        }

        return new EducationProfile(degree, schoolName, schoolLevel);
    }

    private EducationProfile resolveEducationProfile(String educationText, String fallbackText) {
        String scopedSource = extractScopedEducationText(educationText, fallbackText);
        String fallbackSource = StringUtils.hasText(fallbackText) ? fallbackText : educationText;

        EducationProfile bestEntry = extractBestEducationEntry(scopedSource);
        if (!StringUtils.hasText(bestEntry.degree()) && !StringUtils.hasText(bestEntry.schoolName())) {
            bestEntry = extractBestEducationEntry(fallbackSource);
        }

        String degree = bestEntry.degree();
        if (!StringUtils.hasText(degree)) {
            degree = extractDegreeFromReadableText(scopedSource);
        }
        if (!StringUtils.hasText(degree)) {
            degree = extractDegreeFromReadableText(fallbackSource);
        }

        String schoolName = bestEntry.schoolName();
        if (!StringUtils.hasText(schoolName)) {
            schoolName = extractSchoolNameFromReadableText(scopedSource);
        }
        if (!StringUtils.hasText(schoolName)) {
            schoolName = extractSchoolNameFromReadableText(fallbackSource);
        }
        if (!StringUtils.hasText(degree) && StringUtils.hasText(schoolName)) {
            degree = "学士";
        }

        String schoolLevel = extractSchoolLevelFromReadableText(scopedSource, fallbackSource, schoolName);
        return new EducationProfile(degree, schoolName, schoolLevel);
    }

    private String extractScopedEducationText(String educationText, String fallbackText) {
        List<String> candidates = new ArrayList<>();
        if (looksLikeEducationSection(educationText)) {
            candidates.add(educationText);
        }

        if (StringUtils.hasText(fallbackText)) {
            List<String> lines = textLines(fallbackText)
                    .map(this::sanitizeResumeLine)
                    .filter(StringUtils::hasText)
                    .collect(Collectors.toList());

            String headerSection = extractSectionSafely(lines, "education");
            if (looksLikeEducationSection(headerSection)) {
                candidates.add(headerSection);
            }

            List<String> degreeLines = lines.stream()
                    .filter(this::looksLikeEducationLine)
                    .limit(12)
                    .collect(Collectors.toList());
            if (!degreeLines.isEmpty()) {
                candidates.add(String.join("\n", degreeLines));
            }
        }

        for (String candidate : candidates) {
            if (StringUtils.hasText(extractDegreeFromReadableText(candidate))
                    && StringUtils.hasText(extractSchoolNameFromReadableText(candidate))) {
                return candidate;
            }
        }
        return candidates.isEmpty() ? (StringUtils.hasText(fallbackText) ? fallbackText : educationText) : candidates.get(0);
    }

    private boolean looksLikeEducationSection(String text) {
        if (!StringUtils.hasText(text)) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        boolean hasDegree = StringUtils.hasText(extractDegreeFromReadableText(text));
        boolean hasSchool = StringUtils.hasText(extractSchoolNameFromReadableText(text));
        long noiseHits = EDUCATION_NOISE_KEYWORDS.stream().filter(text::contains).count();
        boolean serviceNoise = lower.contains("服务") || lower.contains("负责") || lower.contains("项目") || lower.contains("模块");
        return (hasDegree && hasSchool) || (hasSchool && containsAnyKeyword(lower, EDUCATION_HINT_KEYWORDS) && !serviceNoise && noiseHits == 0);
    }

    private boolean looksLikeEducationLine(String line) {
        if (!StringUtils.hasText(line)) {
            return false;
        }
        String lower = line.toLowerCase(Locale.ROOT);
        boolean hasDegree = line.matches(".*(本科|硕士|博士|学士|研究生|大专|专科).*");
        boolean hasSchool = (line.contains("大学") || line.contains("学院")
                || lower.contains("university") || lower.contains("college"))
                && !line.contains("大学生");
        boolean hasEducationHint = containsAnyKeyword(lower, EDUCATION_HINT_KEYWORDS);
        boolean serviceNoise = lower.contains("服务") || lower.contains("负责") || lower.contains("项目") || lower.contains("模块");
        return hasSchool && (hasDegree || hasEducationHint) && !serviceNoise;
    }

    private EducationProfile extractBestEducationEntry(String source) {
        if (!StringUtils.hasText(source)) {
            return new EducationProfile("", "", "");
        }
        List<String> lines = textLines(source)
                .map(this::sanitizeResumeLine)
                .filter(StringUtils::hasText)
                .collect(Collectors.toList());

        EducationProfile best = new EducationProfile("", "", "");
        int bestScore = Integer.MIN_VALUE;
        for (String line : lines) {
            String degree = extractDegreeFromReadableText(line);
            String schoolName = extractSchoolNameFromReadableText(line);
            if (!StringUtils.hasText(degree) && !StringUtils.hasText(schoolName)) {
                continue;
            }
            int score = educationRank(degree) * 10;
            if (StringUtils.hasText(schoolName)) {
                score += 5;
            }
            if (looksLikeEducationLine(line)) {
                score += 4;
            }
            if (line.matches(".*\\b(19|20)\\d{2}[./-]\\d{1,2}.*")) {
                score += 2;
            }
            if (score > bestScore) {
                bestScore = score;
                best = new EducationProfile(degree, schoolName, "");
            }
        }
        return best;
    }

    private int educationRank(String degree) {
        if ("博士".equals(degree)) {
            return 4;
        }
        if ("硕士".equals(degree)) {
            return 3;
        }
        if ("学士".equals(degree)) {
            return 2;
        }
        if ("大专".equals(degree)) {
            return 1;
        }
        return 0;
    }

    private String extractDegreeFromReadableText(String source) {
        if (!StringUtils.hasText(source)) {
            return "";
        }
        if (source.contains("博士")) {
            return "博士";
        }
        if (source.contains("硕士") || source.contains("研究生")) {
            return "硕士";
        }
        if (source.contains("本科") || source.contains("学士")) {
            return "学士";
        }
        if (source.contains("大专") || source.contains("专科")) {
            return "大专";
        }
        return "";
    }

    private String extractSchoolNameFromReadableText(String source) {
        if (!StringUtils.hasText(source)) {
            return "";
        }
        List<String> lines = textLines(source)
                .map(this::sanitizeResumeLine)
                .filter(StringUtils::hasText)
                .collect(Collectors.toList());

        String bestCandidate = "";
        int bestScore = Integer.MIN_VALUE;
        for (String line : lines) {
            Matcher matcher = SCHOOL_NAME_PATTERN.matcher(line);
            while (matcher.find()) {
                String candidate = normalizeSchoolCandidateSafe(matcher.group(1), line);
                if (!isLikelySchoolName(candidate, line)) {
                    continue;
                }
                int score = 0;
                if (extractDegreeFromReadableText(line).length() > 0) {
                    score += 6;
                }
                if (containsAnyKeyword(line.toLowerCase(Locale.ROOT), EDUCATION_HINT_KEYWORDS)) {
                    score += 3;
                }
                if (line.matches(".*\\b(19|20)\\d{2}[./-]\\d{1,2}.*")) {
                    score += 1;
                }
                if (candidate.contains("大学")) {
                    score += 1;
                }
                if (score > bestScore) {
                    bestScore = score;
                    bestCandidate = candidate;
                }
            }
        }
        return bestScore >= 1 ? bestCandidate : "";
    }

    private String normalizeSchoolCandidate(String candidate, String line) {
        if (!StringUtils.hasText(candidate)) {
            return "";
        }
        String normalized = candidate.trim();
        if (normalized.contains("澶у")) {
            Matcher universityMatcher = Pattern.compile("([\\u4e00-\\u9fa5A-Za-z锛堬級()\\-]{2,40}澶у)").matcher(normalized);
            if (universityMatcher.find()) {
                return universityMatcher.group(1).trim();
            }
        }
        if (normalized.endsWith("瀛﹂櫌") && StringUtils.hasText(line) && line.contains("澶у")) {
            Matcher universityMatcher = Pattern.compile("([\\u4e00-\\u9fa5A-Za-z锛堬級()\\-]{2,40}澶у)").matcher(line);
            if (universityMatcher.find()) {
                return universityMatcher.group(1).trim();
            }
        }
        return normalized;
    }

    private String normalizeSchoolCandidateSafe(String candidate, String line) {
        if (!StringUtils.hasText(candidate)) {
            return "";
        }
        String normalized = candidate.trim();
        if (normalized.contains("\u5927\u5b66")) {
            Matcher universityMatcher = Pattern.compile("([\\u4e00-\\u9fa5A-Za-z\\uFF08\\uFF09()\\-]{2,40}\u5927\u5b66)").matcher(normalized);
            if (universityMatcher.find()) {
                return universityMatcher.group(1).trim();
            }
        }
        if (normalized.endsWith("\u5b66\u9662") && StringUtils.hasText(line) && line.contains("\u5927\u5b66")) {
            Matcher universityMatcher = Pattern.compile("([\\u4e00-\\u9fa5A-Za-z\\uFF08\\uFF09()\\-]{2,40}\u5927\u5b66)").matcher(line);
            if (universityMatcher.find()) {
                return universityMatcher.group(1).trim();
            }
        }
        return normalized;
    }

    private boolean isLikelySchoolName(String candidate, String line) {
        if (!StringUtils.hasText(candidate) || candidate.length() < 3) {
            return false;
        }
        if (candidate.contains("毕业设计") || candidate.contains("主修课程")) {
            return false;
        }
        if (candidate.startsWith("服务") || candidate.startsWith("负责") || candidate.startsWith("参与")) {
            return false;
        }
        String lowerLine = line == null ? "" : line.toLowerCase(Locale.ROOT);
        if ((lowerLine.contains("服务") || lowerLine.contains("负责") || lowerLine.contains("项目") || lowerLine.contains("模块"))
                && !looksLikeEducationLine(line)) {
            return false;
        }
        return !candidate.contains("和");
    }

    private String extractSchoolLevelFromReadableText(String primarySource, String secondarySource, String schoolName) {
        String merged = (StringUtils.hasText(primarySource) ? primarySource : "")
                + "\n"
                + (StringUtils.hasText(secondarySource) ? secondarySource : "");
        if (containsAnyKeyword(merged, listOf("双一流"))) {
            return "双一流";
        }
        if (containsSchoolName(schoolName, DOUBLE_FIRST_CLASS_SCHOOLS)) {
            return "双一流";
        }
        if (containsAnyKeyword(merged, listOf("985"))) {
            return "985";
        }
        if (containsSchoolName(schoolName, PROJECT_985_SCHOOLS)) {
            return "985";
        }
        if (containsAnyKeyword(merged, listOf("211"))) {
            return "211";
        }
        if (containsSchoolName(schoolName, PROJECT_211_SCHOOLS)) {
            return "211";
        }
        return "";
    }

    private boolean containsSchoolName(String schoolName, List<String> schools) {
        if (!StringUtils.hasText(schoolName)) {
            return false;
        }
        return schools.stream().anyMatch(schoolName::contains);
    }

    private String extractCandidateName(String rawText, String displayFileName) {
        Matcher nameMatcher = Pattern.compile("(?:姓名|name)\\s*[:：]?\\s*([A-Za-z\\u4e00-\\u9fff·\\s]{2,30})", Pattern.CASE_INSENSITIVE)
                .matcher(rawText);
        if (nameMatcher.find()) {
            String matched = cleanupName(nameMatcher.group(1));
            if (StringUtils.hasText(matched)) {
                return matched;
            }
        }

        List<String> topLines = textLines(rawText)
                .map(String::trim)
                .filter(StringUtils::hasText)
                .limit(10)
                .collect(Collectors.toList());
        for (String line : topLines) {
            String candidate = cleanupName(line);
            if (looksLikeName(candidate)) {
                return candidate;
            }
        }
        return fallbackName(displayFileName);
    }

    private boolean looksLikeName(String line) {
        if (!StringUtils.hasText(line) || line.length() < 2 || line.length() > 20) {
            return false;
        }
        String lower = line.toLowerCase(Locale.ROOT);
        if (lower.contains("@")
                || lower.contains("http")
                || lower.contains("github")
                || lower.contains("linkedin")
                || lower.contains("简历")
                || lower.contains("resume")
                || lower.contains("curriculum")
                || lower.contains("个人信息")
                || lower.contains("电话")
                || lower.contains("邮箱")
                || lower.contains("联系方式")
                || line.matches(".*\\d.*")) {
            return false;
        }
        return line.matches("[A-Za-z\\u4e00-\\u9fff·\\s]{2,20}");
    }

    private String cleanupName(String line) {
        if (!StringUtils.hasText(line)) {
            return "";
        }
        return line.replace("姓名", "")
                .replace("Name", "")
                .replace("name", "")
                .replace("：", " ")
                .replace(":", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private String fallbackName(String displayFileName) {
        String name = displayFileName;
        int dotIndex = name.lastIndexOf('.');
        if (dotIndex > 0) {
            name = name.substring(0, dotIndex);
        }
        name = name.replaceAll("(?i)resume|cv|个人简历|简历|最新版|最新版本|version", "")
                .replaceAll("[_\\-]+", " ")
                .trim();
        return StringUtils.hasText(name) ? name : "未识别姓名";
    }

    private ResumeSections extractResumeSections(String rawText) {
        List<String> lines = textLines(rawText)
                .map(String::trim)
                .filter(StringUtils::hasText)
                .collect(Collectors.toList());
        return new ResumeSections(
                extractSection(lines, "education"),
                extractSection(lines, "experience"),
                extractSection(lines, "projects"),
                extractSection(lines, "skills"),
                extractSection(lines, "certifications"),
                extractSection(lines, "achievements")
        );
    }

    private String extractSection(List<String> lines, String sectionKey) {
        List<String> aliases = DETAIL_SECTION_ALIASES.getOrDefault(sectionKey, listOf(sectionKey));
        int startIndex = findSectionIndex(lines, aliases);
        if (startIndex < 0) {
            return "";
        }
        List<String> content = new ArrayList<>();
        for (int index = startIndex + 1; index < lines.size(); index++) {
            String line = lines.get(index);
            if (isAnySectionHeader(line) && !content.isEmpty()) {
                break;
            }
            content.add(line);
            if (content.size() >= 40) {
                break;
            }
        }
        return String.join("\n", content).trim();
    }

    private int findSectionIndex(List<String> lines, List<String> aliases) {
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            if (matchesAnyAlias(line, aliases)) {
                return index;
            }
        }
        return -1;
    }

    private boolean isAnySectionHeader(String line) {
        for (List<String> aliases : DETAIL_SECTION_ALIASES.values()) {
            if (matchesAnyAlias(line, aliases)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesAnyAlias(String line, List<String> aliases) {
        if (!StringUtils.hasText(line) || line.length() > 30) {
            return false;
        }
        String lowerLine = line.toLowerCase(Locale.ROOT);
        return aliases.stream()
                .map(alias -> alias.toLowerCase(Locale.ROOT))
                .anyMatch(lowerLine::contains);
    }

    private String extractCandidateNameSafely(String rawText, String displayFileName) {
        Matcher nameMatcher = NAME_LABEL_PATTERN.matcher(rawText);
        while (nameMatcher.find()) {
            String matched = cleanupCandidateNameReliable(nameMatcher.group(1));
            if (looksLikeCandidateNameReliable(matched)) {
                return matched;
            }
        }

        List<String> lines = textLines(rawText)
                .map(this::sanitizeResumeLine)
                .filter(StringUtils::hasText)
                .collect(Collectors.toList());

        for (int index = 0; index < lines.size(); index++) {
            String candidate = cleanupCandidateNameReliable(lines.get(index));
            if (looksLikeCandidateNameReliable(candidate) && hasNearbyContactSignal(lines, index)) {
                return candidate;
            }
        }

        String inferredFromFileName = safeFallbackCandidateName(displayFileName);
        if (looksLikeCandidateNameReliable(inferredFromFileName)) {
            return inferredFromFileName;
        }

        int previewSize = Math.min(lines.size(), 20);
        List<String> topLines = lines.subList(0, previewSize);
        for (String line : topLines) {
            String candidate = cleanupCandidateNameReliable(line);
            if (looksLikeCandidateNameReliable(candidate)) {
                return candidate;
            }
        }
        return safeFallbackCandidateName(displayFileName);
    }

    private String resolveCandidateName(LlmEvaluation llmEvaluation, String rawText, String displayFileName) {
        String llmCandidate = cleanupCandidateNameReliable(llmEvaluation == null ? "" : llmEvaluation.candidateName());
        if (looksLikeCandidateNameReliable(llmCandidate)) {
            return llmCandidate;
        }
        return extractCandidateNameSafely(rawText, displayFileName);
    }

    private ResumeSections extractResumeSectionsSafely(String rawText) {
        List<String> lines = textLines(rawText)
                .map(this::sanitizeResumeLine)
                .filter(StringUtils::hasText)
                .collect(Collectors.toList());
        Map<String, List<String>> classifiedSections = classifySectionLines(lines);
        return new ResumeSections(
                resolveSectionContent(classifiedSections, lines, "education"),
                resolveSectionContent(classifiedSections, lines, "experience"),
                resolveSectionContent(classifiedSections, lines, "projects"),
                resolveSectionContent(classifiedSections, lines, "skills"),
                resolveSectionContent(classifiedSections, lines, "certifications"),
                resolveSectionContent(classifiedSections, lines, "achievements")
        );
    }

    private ResumeSections resolvePersistedSections(String rawText, LlmEvaluation llmEvaluation) {
        if (llmEvaluation != null && llmEvaluation.available()) {
            String education = firstNonBlank(llmEvaluation.educationContent(), "");
            String experience = firstNonBlank(llmEvaluation.experienceContent(), "");
            String projects = firstNonBlank(llmEvaluation.projectContent(), "");
            String skills = firstNonBlank(llmEvaluation.skillsContent(), "");
            String certifications = firstNonBlank(llmEvaluation.certificationsContent(), "");
            String achievements = firstNonBlank(llmEvaluation.achievementsContent(), "");
            if (StringUtils.hasText(education)
                    || StringUtils.hasText(experience)
                    || StringUtils.hasText(projects)
                    || StringUtils.hasText(skills)
                    || StringUtils.hasText(certifications)
                    || StringUtils.hasText(achievements)) {
                return new ResumeSections(education, experience, projects, skills, certifications, achievements);
            }
        }
        return extractResumeSectionsSafely(rawText);
    }

    private String extractSectionSafely(List<String> lines, String sectionKey) {
        int startIndex = findSectionIndexSafely(lines, sectionKey);
        if (startIndex < 0) {
            return "";
        }

        List<String> content = new ArrayList<>();
        for (int index = startIndex + 1; index < lines.size(); index++) {
            String line = sanitizeResumeLine(lines.get(index));
            if (!StringUtils.hasText(line)) {
                continue;
            }
            if (isAnySectionHeaderSafely(line)) {
                break;
            }
            if (content.isEmpty() && looksLikeMetadataLine(line)) {
                continue;
            }
            content.add(line);
            if (content.size() >= 40) {
                break;
            }
        }

        if (content.isEmpty() || content.stream().allMatch(this::looksLikeMetadataLine)) {
            return "";
        }
        return String.join("\n", content).trim();
    }

    private int findSectionIndexSafely(List<String> lines, String sectionKey) {
        for (int index = 0; index < lines.size(); index++) {
            if (isSectionHeaderSafely(lines.get(index), sectionKey)) {
                return index;
            }
        }
        return -1;
    }

    private boolean isAnySectionHeaderSafely(String line) {
        for (String sectionKey : SECTION_HEADER_KEYWORDS.keySet()) {
            if (isSectionHeaderSafely(line, sectionKey)) {
                return true;
            }
        }
        return false;
    }

    private boolean isSectionHeaderSafely(String line, String sectionKey) {
        if (!StringUtils.hasText(line)) {
            return false;
        }
        String normalizedLine = normalizeHeaderText(line);
        if (!StringUtils.hasText(normalizedLine) || normalizedLine.length() > 24) {
            return false;
        }
        List<String> aliases = SECTION_HEADER_KEYWORDS.getOrDefault(sectionKey, listOf(sectionKey));
        for (String alias : aliases) {
            String normalizedAlias = normalizeHeaderText(alias);
            if (normalizedLine.equals(normalizedAlias) || normalizedLine.startsWith(normalizedAlias)) {
                return true;
            }
        }
        return false;
    }

    private boolean looksLikeCandidateName(String line) {
        if (!StringUtils.hasText(line) || line.length() < 2 || line.length() > 20) {
            return false;
        }
        String lower = line.toLowerCase(Locale.ROOT);
        if (containsContactSignal(line) || containsAnyKeyword(lower, NAME_STOPWORDS) || line.matches(".*\\d.*")) {
            return false;
        }

        String compact = line.replace(" ", "");
        if (compact.matches("[\\u4e00-\\u9fff·]{2,8}")) {
            return true;
        }
        return line.matches("[A-Za-z]+(?:\\s+[A-Za-z]+){0,3}");
    }

    private boolean looksLikeCandidateNameStrict(String line) {
        if (!looksLikeCandidateName(line)) {
            return false;
        }
        String compact = line.replace(" ", "");
        if (!StringUtils.hasText(compact)) {
            return false;
        }
        if (compact.matches(".*(信息|意向|薪资|地址|企业|学院|大学|学校|专业|岗位|简历|求职|面议)$")) {
            return false;
        }
        for (List<String> aliases : SECTION_HEADER_KEYWORDS.values()) {
            for (String alias : aliases) {
                String normalizedAlias = normalizeHeaderText(alias);
                if (StringUtils.hasText(normalizedAlias) && compact.equals(normalizedAlias)) {
                    return false;
                }
            }
        }
        // Chinese names are usually 2-4 characters; longer strings are usually labels or titles.
        if (compact.matches("[\\u4e00-\\u9fff·]{2,4}")) {
            return true;
        }
        return line.matches("[A-Za-z]+(?:\\s+[A-Za-z]+){0,3}");
    }

    private boolean looksLikeCandidateNameReliable(String line) {
        if (!looksLikeCandidateNameStrict(line)) {
            return false;
        }
        String compact = line == null ? "" : line.replace(" ", "");
        if (!StringUtils.hasText(compact)) {
            return false;
        }
        if (compact.matches("(?i)[a-z]{1,3}")) {
            return false;
        }
        if (compact.matches("(\u5e74\u9f84|\u81ea\u6211\u8bc4\u4ef7)")) {
            return false;
        }
        if (compact.matches(".*(\u6027\u522b|\u6c11\u65cf|\u6c49\u65cf|\u7537|\u5973)$")) {
            return false;
        }
        if (looksLikeLocationText(compact)) {
            return false;
        }
        return !compact.matches("(\u6027\u522b\u7537|\u6027\u522b\u5973|\u6c11\u65cf\u6c49\u65cf|\u6c11\u65cf|\u6c49\u65cf)");
    }

    private boolean looksLikeLocationText(String value) {
        if (!StringUtils.hasText(value)) {
            return false;
        }
        if (value.matches(".*(\u7701|\u5e02|\u533a|\u53bf|\u5dde|\u65d7|\u76df)$")) {
            return true;
        }
        return value.matches(".*(\u7c4d\u8d2f|\u5c45\u4f4f\u5730|\u6240\u5728\u5730|\u73b0\u5c45\u5730)");
    }

    private boolean hasNearbyContactSignal(List<String> lines, int index) {
        int start = Math.max(0, index - 1);
        int end = Math.min(lines.size() - 1, index + 3);
        for (int cursor = start; cursor <= end; cursor++) {
            if (containsContactSignal(lines.get(cursor))) {
                return true;
            }
        }
        return false;
    }

    private boolean containsContactSignal(String text) {
        if (!StringUtils.hasText(text)) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("@")) {
            return true;
        }
        if (containsAnyKeyword(lower, CONTACT_HINT_KEYWORDS)) {
            return true;
        }
        return CONTACT_PATTERNS.get("phone").matcher(text).find();
    }

    private boolean containsAnyKeyword(String text, List<String> keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private String cleanupCandidateName(String line) {
        if (!StringUtils.hasText(line)) {
            return "";
        }
        String cleaned = sanitizeResumeLine(line)
                .replaceFirst("(?i)^\\s*name\\s*[:\\uFF1A]?\\s*", "")
                .replaceFirst("^\\s*姓\\s*名\\s*[:\\uFF1A]?\\s*", "")
                .replaceAll("(?i)\\bname\\b", " ")
                .replace("\u59d3\u540d", " ")
                .replace('\uFF1A', ':');
        cleaned = cleaned.split("(性\\s*别|民\\s*族|电\\s*话|手\\s*机|邮\\s*箱|微\\s*信|求\\s*职|意\\s*向\\s*岗\\s*位|求\\s*职\\s*岗\\s*位|到\\s*岗\\s*时\\s*间|期\\s*望\\s*薪\\s*资)", 2)[0];
        for (String keyword : PROFILE_FIELD_KEYWORDS) {
            int keywordIndex = cleaned.indexOf(keyword);
            if (keywordIndex > 0) {
                cleaned = cleaned.substring(0, keywordIndex);
                break;
            }
        }
        return cleaned.replaceAll("^[\\-•·|:：]+", "")
                .replaceAll("[:：|/\\\\]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private String fallbackCandidateName(String displayFileName) {
        String name = displayFileName;
        int dotIndex = name.lastIndexOf('.');
        if (dotIndex > 0) {
            name = name.substring(0, dotIndex);
        }
        name = name.replaceAll("^【[^】]{1,80}】", "");
        name = name.replaceAll("(?i)resume|cv|version|final", "")
                .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*年\\b", "")
                .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*years?\\b", "")
                .replaceAll("[_\\-]+", " ")
                .trim();
        name = name.replaceAll("\\b\\d+(?:\\.\\d+)?\\s*\u5e74(?:\u4ee5\u5185|\u4ee5\u4e0a)?\\b", "")
                .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*\u4e2a\\u6708(?:\u4ee5\u5185|\u4ee5\u4e0a)?\\b", "")
                .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*years?\\s*(?:or\\s*above|or\\s*below|\\+)?\\b", "")
                .trim();
        String normalized = name.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        if (!StringUtils.hasText(name)
                || normalized.isEmpty()
                || normalized.matches("(\\u6700\\u65b0\\u7248|\\u7b80\\u5386|\\u4e2a\\u4eba\\u7b80\\u5386|\\u9ad8\\u5206\\u7b80\\u5386)+")) {
            return "\u672a\u8bc6\u522b\u59d3\u540d";
        }
        return name;
    }

    private String safeFallbackCandidateName(String displayFileName) {
        if (!StringUtils.hasText(displayFileName)) {
            return "\u672a\u8bc6\u522b\u59d3\u540d";
        }
        String name = displayFileName;
        int dotIndex = name.lastIndexOf('.');
        if (dotIndex > 0) {
            name = name.substring(0, dotIndex);
        }
        name = name.replaceAll("^\\s*[【\\[].{1,80}?[】\\]]\\s*", "")
                .replaceAll("(?i)resume|cv|version|final", "")
                .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*\u5e74(?:\u4ee5\u5185|\u4ee5\u4e0a)?\\b", "")
                .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*\u4e2a\\u6708(?:\u4ee5\u5185|\u4ee5\u4e0a)?\\b", "")
                .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*years?\\s*(?:or\\s*above|or\\s*below|\\+)?\\b", "")
                .replaceAll("[_\\-]+", " ")
                .trim();
        String normalized = name.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        if (!StringUtils.hasText(name)
                || normalized.isEmpty()
                || normalized.matches("(\u6700\u65b0\u7248|\u7b80\u5386|\u4e2a\u4eba\u7b80\u5386|\u9ad8\u5206\u7b80\u5386)+")) {
            return "\u672a\u8bc6\u522b\u59d3\u540d";
        }
        return name;
    }

    private String cleanupCandidateNameReliable(String line) {
        if (!StringUtils.hasText(line)) {
            return "";
        }
        String cleaned = sanitizeResumeLine(line)
                .replace('\uFF1A', ':')
                .replace('\u3000', ' ')
                .replaceFirst("(?i)^\\s*name\\s*[:]?\\s*", "")
                .replaceFirst("^\\s*\u59d3\\s*\u540d\\s*[:]?\\s*", "")
                .replaceFirst("^\\s*\u5019\\s*\u9009\\s*\u4eba\\s*[:]?\\s*", "");
        String[] nameFragments = cleaned.split("[/\\\\|｜]+");
        if (nameFragments.length > 0 && StringUtils.hasText(nameFragments[0])) {
            cleaned = nameFragments[0].trim();
        }
        nameFragments = cleaned.split("[/\\\\|｜]+");
        if (nameFragments.length > 0 && StringUtils.hasText(nameFragments[0])) {
            cleaned = nameFragments[0].trim();
        }
        String[] trailingFields = new String[] {
                "\u6027\\s*\u522b",
                "\u6c11\\s*\u65cf",
                "\u624b\\s*\u673a",
                "\u7535\\s*\u8bdd",
                "\u90ae\\s*\u7bb1",
                "\u5fae\\s*\u4fe1",
                "\u5730\\s*\u5740",
                "\u6c42\\s*\u804c\\s*\u610f\\s*\u5411",
                "\u610f\\s*\u5411\\s*\u5c97\\s*\u4f4d",
                "\u6c42\\s*\u804c\\s*\u5c97\\s*\u4f4d",
                "\u5230\\s*\u5c97\\s*\u65f6\\s*\u95f4",
                "\u51fa\\s*\u751f\\s*\u5e74\\s*\u6708"
        };
        for (String fieldPattern : trailingFields) {
            cleaned = cleaned.split(fieldPattern, 2)[0];
        }
        for (String keyword : PROFILE_FIELD_KEYWORDS) {
            int keywordIndex = cleaned.indexOf(keyword);
            if (keywordIndex > 0) {
                cleaned = cleaned.substring(0, keywordIndex);
                break;
            }
        }
        cleaned = cleaned
                .replaceAll("[（(]\\s*(男|女|汉族|党员|团员)[^）)]*[）)]", "")
                .replaceAll("\\b\\d{1,2}\\s*岁\\b.*$", "")
                .trim();
        String[] tokens = cleaned.split("\\s+");
        if (tokens.length > 0 && tokens[0].matches("[A-Za-z\\u4e00-\\u9fff\\u00b7]{2,4}")) {
            cleaned = tokens[0];
        }
        return cleaned.replaceAll("^[\\-:：/\\\\|]+", "")
                .replaceAll("[:：/\\\\|]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private boolean looksLikeMetadataLine(String line) {
        if (!StringUtils.hasText(line)) {
            return true;
        }
        if (containsContactSignal(line)) {
            return true;
        }
        String compact = line.replace(" ", "");
        for (String keyword : PROFILE_FIELD_KEYWORDS) {
            if (compact.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private String normalizeHeaderText(String text) {
        return text == null
                ? ""
                : text.toLowerCase(Locale.ROOT).replaceAll("[\\s:：/|()（）\\[\\]【】._-]+", "");
    }

    private String sanitizeResumeLine(String line) {
        if (line == null) {
            return "";
        }
        return line.replace('\u3000', ' ')
                .replaceAll("^[\\-•·]+", "")
                .trim();
    }

    private String resolveSectionContent(Map<String, List<String>> classifiedSections, List<String> lines, String sectionKey) {
        String classifiedContent = joinSectionLines(sectionKey, classifiedSections.get(sectionKey));
        if (StringUtils.hasText(classifiedContent)) {
            return classifiedContent;
        }
        return extractSectionSafely(lines, sectionKey);
    }

    private Map<String, List<String>> classifySectionLines(List<String> lines) {
        Map<String, List<String>> sectionLines = new LinkedHashMap<>();
        for (String sectionKey : SECTION_OUTPUT_ORDER) {
            sectionLines.put(sectionKey, new ArrayList<>());
        }

        String currentSection = null;
        for (String rawLine : lines) {
            String line = sanitizeResumeLine(rawLine);
            if (!StringUtils.hasText(line) || looksLikeMetadataLine(line)) {
                continue;
            }

            String headerSection = matchSectionHeader(line);
            if (headerSection != null) {
                currentSection = headerSection;
                continue;
            }

            String bestSection = chooseBestSection(line, currentSection);
            if (bestSection == null && canAppendToCurrentSection(line, currentSection)) {
                bestSection = currentSection;
            }
            if (!StringUtils.hasText(bestSection)) {
                continue;
            }

            appendSectionLine(sectionLines.get(bestSection), line);
            currentSection = bestSection;
        }
        return sectionLines;
    }

    private String matchSectionHeader(String line) {
        for (String sectionKey : SECTION_OUTPUT_ORDER) {
            if (isSectionHeaderSafely(line, sectionKey)) {
                return sectionKey;
            }
        }
        return null;
    }

    private String chooseBestSection(String line, String currentSection) {
        String bestSection = null;
        int bestScore = 0;
        for (String sectionKey : SECTION_CLASSIFY_ORDER) {
            int score = scoreLineForSection(line, sectionKey);
            if (sectionKey.equals(currentSection) && score > 0) {
                score++;
            }
            if (score > bestScore) {
                bestScore = score;
                bestSection = sectionKey;
            }
        }
        return bestScore >= 2 ? bestSection : null;
    }

    private int scoreLineForSection(String line, String sectionKey) {
        String lower = line.toLowerCase(Locale.ROOT);
        int score = 0;

        switch (sectionKey) {
            case "education": {
                boolean degreeLine = line.matches(".*(本科|硕士|博士|学士|研究生|主修课程|毕业院校|教育背景|教育经历).*");
                boolean schoolLine = (line.contains("大学") || line.contains("学院")
                        || lower.contains("university") || lower.contains("college"))
                        && !line.contains("大学生");
                if (line.matches(".*(高等数学|线性代数|数据结构|计算机组成原理|操作系统|计算机网络|程序设计|数据库系统).*")) {
                    score += 4;
                }
                if (degreeLine) {
                    score += 5;
                }
                if (schoolLine) {
                    score += 3;
                }
                if (containsAnyKeyword(lower, EDUCATION_HINT_KEYWORDS)) {
                    score += 2;
                }
                if (line.matches(".*\\b(19|20)\\d{2}[./-]\\d{1,2}.*(大学|学院|本科|硕士|博士).*")) {
                    score += 2;
                }
                if (!degreeLine && line.matches(".*(挑战杯|竞赛|项目|后端开发|AI智能体开发).*")) {
                    score -= 4;
                }
                break;
            }
            case "experience": {
                if (containsAnyKeyword(lower, EXPERIENCE_HINT_KEYWORDS)) {
                    score += 4;
                }
                if (line.matches(".*(有限公司|集团|研究院|事务所).*(实习|开发|工程师|经理|主管)?.*")) {
                    score += 5;
                }
                if (line.matches(".*(实习生|工程师|后端开发|测试开发|测试工程师|研发工程师).*")) {
                    score += 3;
                }
                if (line.matches(".*\\b(19|20)\\d{2}[./-]\\d{1,2}.*(19|20)\\d{2}[./-]\\d{1,2}|.*至今.*")) {
                    score += 2;
                }
                if (line.contains("项目介绍") || line.contains("项目简介") || line.contains("项目成果")) {
                    score -= 3;
                }
                break;
            }
            case "projects": {
                if (containsAnyKeyword(lower, PROJECT_HINT_KEYWORDS)) {
                    score += 4;
                }
                if (line.contains("项目地址") || line.contains("项目简介") || line.contains("项目介绍")) {
                    score += 4;
                }
                if (line.matches(".*(系统|平台|模块|重构|上线|接口开发|后端开发).*")) {
                    score += 2;
                }
                if (line.matches(".*(智慧农场|校园点餐系统|在线教育系统|升级系统).*")) {
                    score += 3;
                }
                break;
            }
            case "skills": {
                if (containsAnyKeyword(lower, SKILL_HINT_KEYWORDS)) {
                    score += 4;
                }
                if (countKeywordHits(lower, TECH_TERM_KEYWORDS).count() >= 2) {
                    score += 4;
                }
                if (line.matches(".*(熟悉|掌握|了解).*(Java|Spring|MySQL|Redis|RabbitMQ|Go|C#|C/C\\+\\+).*")) {
                    score += 3;
                }
                break;
            }
            case "certifications": {
                if (containsAnyKeyword(lower, CERTIFICATION_HINT_KEYWORDS)) {
                    score += 5;
                }
                if (line.contains("登录认证") || line.contains("权限控制") || line.contains("鉴权")) {
                    score -= 5;
                }
                break;
            }
            case "achievements": {
                if (containsAnyKeyword(lower, ACHIEVEMENT_HINT_KEYWORDS)) {
                    score += 5;
                }
                if (line.contains("大学生") && line.matches(".*(竞赛|挑战赛|挑战杯|能力赛).*")) {
                    score += 3;
                }
                if (line.matches(".*(国赛|省赛|校级|一等奖|二等奖|三等奖|奖学金).*")) {
                    score += 3;
                }
                break;
            }
            default: {
                break;
            }
        }
        return score;
    }

    private boolean canAppendToCurrentSection(String line, String currentSection) {
        if (!StringUtils.hasText(currentSection) || looksLikeMetadataLine(line)) {
            return false;
        }
        if ("education".equals(currentSection)) {
            return containsAnyKeyword(line.toLowerCase(Locale.ROOT), EDUCATION_HINT_KEYWORDS)
                    || line.contains("\u4e13\u4e1a")
                    || line.contains("\u7ee9\u70b9")
                    || line.contains("\u6392\u540d")
                    || line.contains("CET");
        }
        if ("experience".equals(currentSection)) {
            return line.startsWith("\u8d1f\u8d23")
                    || line.startsWith("\u53c2\u4e0e")
                    || line.startsWith("\u4e3b\u5bfc")
                    || line.contains("\u63a5\u53e3")
                    || line.contains("\u6d4b\u8bd5");
        }
        if ("projects".equals(currentSection)) {
            return line.startsWith("\u9879\u76ee")
                    || line.startsWith("\u672c\u9879\u76ee")
                    || line.startsWith("\u6211\u5728\u8be5\u9879\u76ee")
                    || line.startsWith("\u8d1f\u8d23")
                    || line.startsWith("\u5b9e\u73b0")
                    || line.startsWith("\u4f7f\u7528")
                    || line.startsWith("\u8bbe\u8ba1")
                    || line.contains("\u9879\u76ee\u6210\u679c")
                    || line.contains("\u9879\u76ee\u5730\u5740")
                    || line.startsWith("\u6280\u672f\u6808");
        }
        if ("skills".equals(currentSection)) {
            return line.contains("\u6280\u672f\u6808")
                    || line.contains("\u719f\u6089")
                    || line.contains("\u638c\u63e1")
                    || line.contains("\u4e86\u89e3")
                    || line.contains("\u57fa\u7840")
                    || line.contains("\u4e2d\u95f4\u4ef6")
                    || countKeywordHits(line.toLowerCase(Locale.ROOT), TECH_TERM_KEYWORDS).count() >= 2;
        }
        if ("certifications".equals(currentSection)) {
            return line.contains("\u8bc1\u4e66")
                    || line.contains("\u8ba4\u8bc1")
                    || line.contains("\u8f6f\u8003")
                    || line.contains("CET");
        }
        if ("achievements".equals(currentSection)) {
            return line.contains("\u7ade\u8d5b")
                    || line.contains("\u5956\u5b66\u91d1")
                    || line.contains("\u8363\u8a89")
                    || line.contains("\u4e00\u7b49\u5956")
                    || line.contains("\u4e8c\u7b49\u5956")
                    || line.contains("\u4e09\u7b49\u5956");
        }
        return false;
    }
    private void appendSectionLine(List<String> sectionLines, String line) {
        if (sectionLines == null || !StringUtils.hasText(line)) {
            return;
        }
        String sanitized = sanitizeResumeLine(line);
        if (!StringUtils.hasText(sanitized) || sectionLines.contains(sanitized)) {
            return;
        }
        sectionLines.add(sanitized);
    }

    private String joinSectionLines(List<String> sectionLines) {
        if (sectionLines == null || sectionLines.isEmpty()) {
            return "";
        }
        return joinSectionLines("", sectionLines);
    }

    private String joinSectionLines(String sectionKey, List<String> sectionLines) {
        if (sectionLines == null || sectionLines.isEmpty()) {
            return "";
        }
        return sectionLines.stream()
                .map(this::sanitizeResumeLine)
                .filter(StringUtils::hasText)
                .filter(line -> !isNoiseLineForSection(sectionKey, line))
                .limit(40)
                .collect(Collectors.joining("\n"));
    }

    private boolean isNoiseLineForSection(String sectionKey, String line) {
        if (!StringUtils.hasText(line)) {
            return true;
        }
        String lower = line.toLowerCase(Locale.ROOT);
        if (matchSectionHeader(line) != null) {
            return true;
        }

        if ("education".equals(sectionKey)) {
            return containsAnyKeyword(lower, EDUCATION_NOISE_KEYWORDS);
        }
        if ("experience".equals(sectionKey)) {
            return lower.contains("campus experience")
                    || line.contains("\u6821\u56ed\u7ecf\u5386")
                    || DATE_ONLY_LINE_PATTERN.matcher(line).matches()
                    || (!shouldCountForExperienceYears(line)
                    && !line.startsWith("\u8d1f\u8d23")
                    && !line.startsWith("\u53c2\u4e0e")
                    && !line.startsWith("\u4e3b\u5bfc")
                    && !line.startsWith("\u534f\u52a9"));
        }
        if ("projects".equals(sectionKey)) {
            return line.startsWith("\u4e3b")
                    || line.matches(".*(\u9ad8\u7b49\u6570\u5b66|\u7ebf\u6027\u4ee3\u6570|\u6570\u636e\u7ed3\u6784|\u64cd\u4f5c\u7cfb\u7edf|\u8ba1\u7b97\u673a\u7f51\u7edc|\u7a0b\u5e8f\u8bbe\u8ba1|\u6570\u636e\u5e93\u7cfb\u7edf|\u82f1\u8bed\u516d\u7ea7|\u8f6f\u8003).*")
                    || lower.contains("campus experience");
        }
        if ("skills".equals(sectionKey)) {
            return containsContactSignal(line);
        }
        if ("certifications".equals(sectionKey)) {
            return line.contains("\u767b\u5f55\u8ba4\u8bc1")
                    || line.contains("\u6743\u9650\u63a7\u5236")
                    || line.contains("\u5f02\u5e38\u5904\u7406")
                    || line.contains("\u8fd4\u56de\u7ed3\u679c")
                    || countKeywordHits(lower, TECH_TERM_KEYWORDS).count() >= 2;
        }
        if ("achievements".equals(sectionKey)) {
            return lower.contains("campus experience");
        }
        return false;
    }

    private String toJson(Object value) throws IOException {
        return value == null ? "" : objectMapper.writeValueAsString(value);
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private String normalizeText(String text) {
        return text == null ? "" : text.replaceAll("\\s+", " ").trim();
    }

    private String normalizeMultilineText(String text) {
        if (text == null) {
            return "";
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        return textLines(normalized)
                .map(String::trim)
                .filter(StringUtils::hasText)
                .collect(Collectors.joining("\n"));
    }

    private HitResult countKeywordHits(String text, List<String> keywords) {
        if (!StringUtils.hasText(text) || keywords == null) {
            return new HitResult(0, listOf());
        }
        String lowerText = text.toLowerCase(Locale.ROOT);
        List<String> hits = new ArrayList<>();
        for (String keyword : keywords) {
            if (!StringUtils.hasText(keyword)) {
                continue;
            }
            String normalizedKeyword = keyword.toLowerCase(Locale.ROOT);
            boolean matched;
            if (normalizedKeyword.matches(".*[a-z0-9].*")) {
                matched = Pattern.compile("\\b" + Pattern.quote(keyword) + "\\b", Pattern.CASE_INSENSITIVE).matcher(text).find();
            } else {
                matched = lowerText.contains(normalizedKeyword);
            }
            if (matched) {
                hits.add(keyword);
            }
        }
        return new HitResult(hits.size(), hits);
    }

    private boolean hasSection(String text, String sectionName) {
        List<String> aliases = SECTION_ALIASES.getOrDefault(sectionName, listOf(sectionName));
        String lowerText = text.toLowerCase(Locale.ROOT);
        return aliases.stream().map(alias -> alias.toLowerCase(Locale.ROOT)).anyMatch(lowerText::contains);
    }

    private double estimateExperienceYearsFromResume(String text) {
        return estimateExperienceYearsFromSection(extractExperienceEvidenceText(text));
    }

    private double estimateExperienceYearsFromSection(String text) {
        if (!StringUtils.hasText(text)) {
            return 0.0;
        }

        List<MonthRange> ranges = new ArrayList<>();
        for (String line : textLines(text).map(this::sanitizeResumeLine).filter(StringUtils::hasText).collect(Collectors.toList())) {
            if (!shouldCountForExperienceYears(line)) {
                continue;
            }
            Matcher matcher = MONTH_DATE_RANGE_PATTERN.matcher(line);
            while (matcher.find()) {
                MonthRange range = toMonthRange(
                        matcher.group("startYear"),
                        matcher.group("startMonth"),
                        matcher.group("endYear"),
                        matcher.group("endMonth")
                );
                if (range != null) {
                    ranges.add(range);
                }
            }
        }

        if (ranges.isEmpty()) {
            return 0.0;
        }

        ranges.sort(Comparator.comparingInt(MonthRange::startMonthIndex));
        int totalMonths = 0;
        int currentStart = ranges.get(0).startMonthIndex();
        int currentEnd = ranges.get(0).endMonthIndex();
        for (int index = 1; index < ranges.size(); index++) {
            MonthRange range = ranges.get(index);
            if (range.startMonthIndex() <= currentEnd + 1) {
                currentEnd = Math.max(currentEnd, range.endMonthIndex());
                continue;
            }
            totalMonths += currentEnd - currentStart + 1;
            currentStart = range.startMonthIndex();
            currentEnd = range.endMonthIndex();
        }
        totalMonths += currentEnd - currentStart + 1;
        return Math.min(round(totalMonths / 12.0), 20.0);
    }

    private String extractExperienceEvidenceText(String text) {
        ResumeSections sections = extractResumeSectionsSafely(text);
        if (StringUtils.hasText(sections.experience())) {
            return sections.experience();
        }
        return text;
    }

    private boolean shouldCountForExperienceYears(String line) {
        if (!StringUtils.hasText(line) || DATE_ONLY_LINE_PATTERN.matcher(line).matches()) {
            return false;
        }
        if (!MONTH_DATE_RANGE_PATTERN.matcher(line).find()) {
            return false;
        }
        String lower = line.toLowerCase(Locale.ROOT);
        if (containsAnyKeyword(lower, EXPERIENCE_NOISE_KEYWORDS) && !containsAnyKeyword(lower, EXPERIENCE_EMPLOYER_HINT_KEYWORDS)) {
            return false;
        }
        return containsAnyKeyword(lower, EXPERIENCE_EMPLOYER_HINT_KEYWORDS)
                || containsAnyKeyword(lower, EXPERIENCE_ROLE_HINT_KEYWORDS);
    }

    private MonthRange toMonthRange(String startYear, String startMonth, String endYear, String endMonth) {
        if (!StringUtils.hasText(startYear) || !StringUtils.hasText(endYear)) {
            return null;
        }
        int startYearValue = Integer.parseInt(startYear);
        int startMonthValue = parseMonthValue(startMonth, 1);
        YearMonth start = YearMonth.of(startYearValue, startMonthValue);

        YearMonth end;
        String normalizedEndYear = endYear.toLowerCase(Locale.ROOT);
        if (normalizedEndYear.equals("present") || normalizedEndYear.equals("current") || normalizedEndYear.equals("now") || normalizedEndYear.equals("至今")) {
            end = YearMonth.now();
        } else {
            int endYearValue = Integer.parseInt(endYear);
            int endMonthValue = parseMonthValue(endMonth, 12);
            end = YearMonth.of(endYearValue, endMonthValue);
        }
        if (end.isBefore(start)) {
            return null;
        }
        return new MonthRange(start.getYear() * 12 + start.getMonthValue(), end.getYear() * 12 + end.getMonthValue());
    }

    private int parseMonthValue(String month, int defaultValue) {
        if (!StringUtils.hasText(month)) {
            return defaultValue;
        }
        int value = Integer.parseInt(month);
        if (value < 1 || value > 12) {
            return defaultValue;
        }
        return value;
    }

    private int countQuantifiedHits(String text) {
        Matcher matcher = QUANTIFIED_PATTERN.matcher(text);
        int quantifiedHits = 0;
        while (matcher.find()) {
            quantifiedHits++;
        }
        return quantifiedHits;
    }

    private List<String> detectContacts(String text) {
        return CONTACT_PATTERNS.entrySet().stream()
                .filter(entry -> entry.getValue().matcher(text).find())
                .map(entry -> CONTACT_LABELS.getOrDefault(entry.getKey(), entry.getKey()))
                .collect(Collectors.toList());
    }

    private ScoreText computeContactScore(String text) {
        List<String> found = detectContacts(text);
        double score = Math.min(found.size() / 4.0 * 100.0, 100.0);
        String foundText = found.isEmpty() ? "无" : String.join("、", found);
        return new ScoreText(score, "联系方式命中：" + foundText);
    }

    private ScoreResult scoreEducation(String text, DimensionConfig dimension) {
        List<String> details = new ArrayList<>();
        double score = 0.0;
        if (hasSection(text, "education")) {
            score += 35;
            details.add("识别到教育背景版块");
        }

        HitResult hits = countKeywordHits(text, safeList(dimension.getDegreeKeywords()));
        if (hits.count() > 0) {
            score += Math.min(hits.count() * 20.0, 45.0);
            details.add("学历关键词命中：" + String.join(", ", hits.matches().subList(0, Math.min(4, hits.matches().size()))));
        }

        if (Pattern.compile("gpa|绩点|top\\s*\\d+%", Pattern.CASE_INSENSITIVE).matcher(text).find()) {
            score += 20;
            details.add("识别到绩点或排名信息");
        }
        return new ScoreResult("education", dimension.getWeight(), Math.min(score, 100.0), joinOrDefault(details, "教育背景信息较少"));
    }

    private ScoreResult scoreEducationEnhanced(String text, DimensionConfig dimension) {
        List<String> details = new ArrayList<>();
        double score = 0.0;
        String educationText = extractResumeSectionsSafely(text).education();
        EducationProfile profile = resolveEducationProfile(educationText, text);
        if (hasSection(text, "education")) {
            score += 15;
            details.add("识别到教育背景版块");
        }

        if (StringUtils.hasText(profile.degree())) {
            double degreeScore = 10.0;
            if ("???".equals(profile.degree())) {
                degreeScore = 40.0;
            } else if ("???".equals(profile.degree())) {
                degreeScore = 34.0;
            } else if ("???".equals(profile.degree())) {
                degreeScore = 28.0;
            } else if ("???".equals(profile.degree())) {
                degreeScore = 18.0;
            }
            score += degreeScore;
            details.add("学历识别：" + profile.degree());
        }

        if (StringUtils.hasText(profile.schoolName())) {
            score += 15;
            details.add("学校识别：" + profile.schoolName());
        }

        if (StringUtils.hasText(profile.schoolLevel())) {
            double schoolLevelScore = 0.0;
            if ("???".equals(profile.schoolLevel())) {
                schoolLevelScore = 20.0;
            } else if ("985".equals(profile.schoolLevel())) {
                schoolLevelScore = 18.0;
            } else if ("211".equals(profile.schoolLevel())) {
                schoolLevelScore = 15.0;
            }
            score += schoolLevelScore;
            details.add("学校层级：" + profile.schoolLevel());
        }

        if (Pattern.compile("gpa|绩点|top\\s*\\d+%|排名", Pattern.CASE_INSENSITIVE).matcher(text).find()) {
            score += 10;
            details.add("识别到绩点或排名信息");
        }
        return new ScoreResult("education", dimension.getWeight(), Math.min(score, 100.0), joinOrDefault(details, "教育背景信息较少"));
    }

    private ScoreResult scoreEducationEnhancedReadable(String text, DimensionConfig dimension) {
        List<String> details = new ArrayList<>();
        double score = 0.0;
        String educationText = extractResumeSectionsSafely(text).education();
        EducationProfile profile = resolveEducationProfile(educationText, text);
        if (hasSection(text, "education")) {
            score += 15;
            details.add("识别到教育背景版块");
        }

        if (StringUtils.hasText(profile.degree())) {
            double degreeScore = 10.0;
            if ("博士".equals(profile.degree())) {
                degreeScore = 40.0;
            } else if ("硕士".equals(profile.degree())) {
                degreeScore = 34.0;
            } else if ("本科".equals(profile.degree()) || "学士".equals(profile.degree())) {
                degreeScore = 28.0;
            } else if ("大专".equals(profile.degree()) || "专科".equals(profile.degree())) {
                degreeScore = 18.0;
            }
            score += degreeScore;
            details.add("学历识别：" + profile.degree());
        }

        if (StringUtils.hasText(profile.schoolName())) {
            score += 15;
            details.add("学校识别：" + profile.schoolName());
        }

        if (StringUtils.hasText(profile.schoolLevel())) {
            double schoolLevelScore = 0.0;
            if ("双一流".equals(profile.schoolLevel())) {
                schoolLevelScore = 20.0;
            } else if ("985".equals(profile.schoolLevel())) {
                schoolLevelScore = 18.0;
            } else if ("211".equals(profile.schoolLevel())) {
                schoolLevelScore = 15.0;
            }
            score += schoolLevelScore;
            details.add("学校层级：" + profile.schoolLevel());
        }

        if (Pattern.compile("gpa|绩点|top\\s*\\d+%|排名", Pattern.CASE_INSENSITIVE).matcher(text).find()) {
            score += 10;
            details.add("识别到绩点或排名信息");
        }
        return new ScoreResult("education", dimension.getWeight(), Math.min(score, 100.0), joinOrDefault(details, "教育背景信息较少"));
    }

    private ScoreResult scoreExperience(String text, DimensionConfig dimension) {
        List<String> details = new ArrayList<>();
        double score = 0.0;
        double years = estimateExperienceYearsFromResume(text);
        if (hasSection(text, "experience")) {
            score += 30;
            details.add("识别到工作或实习经历版块");
        }

        double targetYears = dimension.getTargetYears() == null || dimension.getTargetYears() <= 0 ? 3.0 : dimension.getTargetYears();
        score += Math.min(years / targetYears * 40.0, 40.0);
        details.add(String.format(Locale.ROOT, "估算经历年限：%.1f 年", years));

        Matcher matcher = QUANTIFIED_PATTERN.matcher(text);
        int quantifiedHits = 0;
        while (matcher.find()) {
            quantifiedHits++;
        }
        if (quantifiedHits > 0) {
            score += Math.min(quantifiedHits * 5.0, 30.0);
            details.add("量化成果表达：" + quantifiedHits + " 处");
        }
        return new ScoreResult("experience", dimension.getWeight(), Math.min(score, 100.0), joinOrDefault(details, "经验经历信息较少"));
    }

    private ScoreResult scoreSkills(String text, DimensionConfig dimension) {
        List<String> keywords = safeList(dimension.getKeywords());
        HitResult hits = countKeywordHits(text, keywords);
        double coverage = keywords.isEmpty() ? 0.0 : (double) hits.count() / keywords.size();
        double score = Math.min(coverage * 100.0, 100.0);
        StringBuilder details = new StringBuilder("命中目标技能 " + hits.count() + "/" + keywords.size());
        if (!hits.matches().isEmpty()) {
            details.append("：").append(String.join(", ", hits.matches().subList(0, Math.min(8, hits.matches().size()))));
        }
        if (hasSection(text, "skills")) {
            score = Math.min(score + 10.0, 100.0);
            details.append("；识别到技能版块");
        }
        return new ScoreResult("skills", dimension.getWeight(), score, details.toString());
    }

    private ScoreResult scoreProjects(String text, DimensionConfig dimension) {
        List<String> details = new ArrayList<>();
        double score = 0.0;
        if (hasSection(text, "projects")) {
            score += 40;
            details.add("识别到项目经历版块");
        }

        HitResult hits = countKeywordHits(text, safeList(dimension.getKeywords()));
        if (hits.count() > 0) {
            score += Math.min(hits.count() * 12.0, 40.0);
            details.add("项目关键词命中：" + String.join(", ", hits.matches().subList(0, Math.min(5, hits.matches().size()))));
        }

        if (Pattern.compile("deployed|上线|launched|implemented|built", Pattern.CASE_INSENSITIVE).matcher(text).find()) {
            score += 20;
            details.add("识别到落地或交付信号");
        }
        return new ScoreResult("projects", dimension.getWeight(), Math.min(score, 100.0), joinOrDefault(details, "项目经历信息较少"));
    }

    private ScoreResult scoreCertifications(String text, DimensionConfig dimension) {
        List<String> details = new ArrayList<>();
        double score = 0.0;
        if (hasSection(text, "certifications")) {
            score += 45;
            details.add("识别到证书认证版块");
        }

        HitResult hits = countKeywordHits(text, safeList(dimension.getKeywords()));
        if (hits.count() > 0) {
            score += Math.min(hits.count() * 18.0, 55.0);
            details.add("证书关键词命中：" + String.join(", ", hits.matches().subList(0, Math.min(4, hits.matches().size()))));
        }
        return new ScoreResult("certifications", dimension.getWeight(), Math.min(score, 100.0), joinOrDefault(details, "未识别到明显证书优势"));
    }

    private ScoreResult scoreAchievements(String text, DimensionConfig dimension) {
        List<String> details = new ArrayList<>();
        double score = 0.0;

        Matcher quantifiedMatcher = QUANTIFIED_PATTERN.matcher(text);
        int quantifiedHits = 0;
        while (quantifiedMatcher.find()) {
            quantifiedHits++;
        }
        if (quantifiedHits > 0) {
            score += Math.min(quantifiedHits * 10.0, 50.0);
            details.add("量化结果表达：" + quantifiedHits + " 处");
        }

        HitResult hits = countKeywordHits(text, safeList(dimension.getKeywords()));
        if (hits.count() > 0) {
            score += Math.min(hits.count() * 18.0, 40.0);
            details.add("成果关键词命中：" + String.join(", ", hits.matches().subList(0, Math.min(5, hits.matches().size()))));
        }

        if (hasSection(text, "achievements")) {
            score += 10;
            details.add("识别到成果或奖项版块");
        }
        return new ScoreResult("achievements", dimension.getWeight(), Math.min(score, 100.0), joinOrDefault(details, "成果与奖项信息较少"));
    }

    private ScoreResult scoreCompleteness(String text, DimensionConfig dimension) {
        ScoreText contactScore = computeContactScore(text);
        long sectionHits = listOf("education", "experience", "projects", "skills").stream().filter(section -> hasSection(text, section)).count();
        double sectionScore = Math.min(sectionHits / 4.0 * 60.0, 60.0);
        double score = Math.min(contactScore.score() * 0.4 + sectionScore, 100.0);
        return new ScoreResult("completeness", dimension.getWeight(), score, contactScore.details() + "；核心版块命中：" + sectionHits + "/4");
    }

    private ScoreResult scoreJobMatch(String resumeText, JobRequirements jobRequirements, double weight) {
        List<String> details = new ArrayList<>();
        double score = 0.0;

        HitResult hits = countKeywordHits(resumeText, jobRequirements.keywords());
        if (!jobRequirements.keywords().isEmpty()) {
            score += (double) hits.count() / jobRequirements.keywords().size() * 70.0;
            details.add("JD 关键词命中 " + hits.count() + "/" + jobRequirements.keywords().size());
            if (!hits.matches().isEmpty()) {
                details.add("匹配关键词：" + String.join(", ", hits.matches().subList(0, Math.min(8, hits.matches().size()))));
            }
        } else {
            score += 20.0;
            details.add("未从 JD 中提取到稳定关键词，岗位匹配度主要参考经历信息");
        }

        double resumeYears = estimateExperienceYearsFromResume(resumeText);
        if (jobRequirements.minYears() > 0) {
            double yearScore = resumeYears >= jobRequirements.minYears()
                    ? 20.0
                    : Math.max(resumeYears / jobRequirements.minYears() * 20.0, 0.0);
            score += yearScore;
            details.add(String.format(Locale.ROOT, "JD 年限要求：%.1f 年；简历估算：%.1f 年", jobRequirements.minYears(), resumeYears));
        } else {
            score += 10.0;
            details.add("JD 未明确要求工作年限");
        }

        long sectionHits = listOf("experience", "projects", "skills").stream().filter(section -> hasSection(resumeText, section)).count();
        score += Math.min(sectionHits / 3.0 * 10.0, 10.0);
        details.add("与岗位相关核心版块命中：" + sectionHits + "/3");
        return new ScoreResult("job_match", weight, Math.min(score, 100.0), joinOrDefault(details, "岗位匹配度信息较少"));
    }

    private ResumeScoreBundle scoreResume(String rawText, String normalizedText, ScoringConfig config, JobRequirements jobRequirements) {
        // Plain text scoring path used when PDFBox successfully extracts enough text.
        String scoringText = StringUtils.hasText(rawText) ? rawText : normalizedText;
        if (!StringUtils.hasText(scoringText)) {
            log.warn("简历文本为空，可能是图片型 PDF 或文本提取失败。");
        }
        List<ScoreResult> results = new ArrayList<>();
        double totalWeight = 0.0;
        double weightedSum = 0.0;
        LlmEvaluation llmEvaluation = null;

        for (DimensionConfig dimension : safeDimensions(config.getDimensions())) {
            ScoreResult scoreResult = null;
            if ("education".equals(dimension.getName())) {
                scoreResult = scoreEducationEnhancedReadable(scoringText, dimension);
            } else if ("experience".equals(dimension.getName())) {
                scoreResult = scoreExperience(scoringText, dimension);
            } else if ("skills".equals(dimension.getName())) {
                scoreResult = scoreSkills(scoringText, dimension);
            } else if ("projects".equals(dimension.getName())) {
                scoreResult = scoreProjects(scoringText, dimension);
            } else if ("certifications".equals(dimension.getName())) {
                scoreResult = scoreCertifications(scoringText, dimension);
            } else if ("achievements".equals(dimension.getName())) {
                scoreResult = scoreAchievements(scoringText, dimension);
            } else if ("completeness".equals(dimension.getName())) {
                scoreResult = scoreCompleteness(scoringText, dimension);
            }
            if (scoreResult != null) {
                results.add(scoreResult);
                weightedSum += scoreResult.score() * scoreResult.weight();
                totalWeight += scoreResult.weight();
            }
        }

        if (jobRequirements != null && StringUtils.hasText(jobRequirements.text())) {
            double jobMatchWeight = config.getJobMatch() == null ? 20.0 : config.getJobMatch().getWeight();
            ScoreResult jobMatchResult = scoreJobMatch(scoringText, jobRequirements, jobMatchWeight);
            results.add(jobMatchResult);
            weightedSum += jobMatchResult.score() * jobMatchResult.weight();
            totalWeight += jobMatchResult.weight();
        }

        results = applyL2Normalization(results);
        weightedSum = recalculateWeightedSum(results);
        totalWeight = recalculateTotalWeight(results);

        if (config.getLlmScoring() != null && config.getLlmScoring().isEnabled()) {
            double ruleOnlyScore = totalWeight == 0 ? 0.0 : round(weightedSum / totalWeight);
            llmEvaluation = sparkLlmService.evaluateResume(normalizedText, jobRequirements == null ? "" : jobRequirements.text(), ruleOnlyScore);
            if (llmEvaluation.available()) {
                results = mergeLlmDimensionScores(results, llmEvaluation);
                weightedSum = recalculateWeightedSum(results);
                totalWeight = recalculateTotalWeight(results);
                ScoreResult llmScoreResult = new ScoreResult(
                        "llm_semantic",
                        config.getLlmScoring().getWeight(),
                        llmEvaluation.semanticScore(),
                        "大模型语义评估：" + llmEvaluation.summary()
                );
                results.add(llmScoreResult);
                results = applyL2Normalization(results);
                weightedSum = recalculateWeightedSum(results);
                totalWeight = recalculateTotalWeight(results);
            }
        }

        double totalScore = totalWeight == 0 ? 0.0 : calibrateTotalScore(round(weightedSum / totalWeight), results, llmEvaluation);
        Map<String, Object> summary = buildResumeSummary(scoringText, config, totalScore, results, jobRequirements, llmEvaluation);
        return new ResumeScoreBundle(totalScore, results, llmEvaluation, summary);
    }

    private double calibrateTotalScore(double baseScore, List<ScoreResult> results, LlmEvaluation llmEvaluation) {
        // Convert weighted dimension scores into a final interviewer-facing total score.
        // The calibration layer penalizes weak core dimensions and over-concentrated profiles.
        double fusedBaseScore = baseScore;
        if (llmEvaluation != null && llmEvaluation.available()) {
            fusedBaseScore = llmEvaluation.semanticScore() * 0.20 + baseScore * 0.80;
        }

        double bonus = 0.0;
        double penaltyRatio = 0.0;

        double experience = getScore(results, "experience");
        double skills = getScore(results, "skills");
        double projects = getScore(results, "projects");
        double completeness = getScore(results, "completeness");
        double jobMatch = getScore(results, "job_match");

        if (experience < 40) {
            penaltyRatio += 0.08;
        } else if (experience >= 75) {
            bonus += 1.5;
        }
        if (skills < 35) {
            penaltyRatio += 0.08;
        } else if (skills >= 75) {
            bonus += 1.5;
        }
        if (projects < 35) {
            penaltyRatio += 0.06;
        } else if (projects >= 80) {
            bonus += 1.5;
        }
        if (completeness < 45) {
            penaltyRatio += 0.05;
        } else if (completeness >= 80) {
            bonus += 1;
        }
        if (jobMatch > 0 && jobMatch < 35) {
            penaltyRatio += 0.16;
        } else if (jobMatch < 50) {
            penaltyRatio += 0.08;
        } else if (jobMatch >= 75) {
            bonus += 1.5;
        }

        long weakCoreCount = listOf(experience, skills, projects, completeness).stream().filter(score -> score < 45).count();
        long strongCoreCount = listOf(experience, skills, projects, completeness).stream().filter(score -> score >= 70).count();
        penaltyRatio += weakCoreCount * 0.015;
        bonus += strongCoreCount * 0.8;

        if (llmEvaluation != null && llmEvaluation.available()) {
            if (llmEvaluation.semanticScore() < 45) {
                penaltyRatio += 0.06;
            } else if (llmEvaluation.semanticScore() >= 80) {
                bonus += 1.5;
            }
        }

        double balanceFactor = 1.0;
        if (results != null && !results.isEmpty()) {
            double sum = 0.0;
            double normSquare = 0.0;
            int count = 0;
            for (ScoreResult result : results) {
                if (result == null) {
                    continue;
                }
                sum += result.score();
                normSquare += result.score() * result.score();
                count++;
            }
            if (count > 0 && normSquare > 0.0) {
                double norm = Math.sqrt(normSquare);
                double average = sum / count;
                balanceFactor = Math.max(0.80, Math.min((average * Math.sqrt(count)) / norm, 1.0));
            }
        }

        double penaltyFactor = Math.max(0.55, 1.0 - penaltyRatio);
        double finalScore = fusedBaseScore * balanceFactor * penaltyFactor + bonus;
        return round(Math.max(0.0, Math.min(finalScore, 100.0)));
    }

    private JobRequirements extractJobRequirements(String jdText, ScoringConfig config) {
        String normalizedJd = normalizeText(jdText);
        List<String> keywords = extractJdKeywords(normalizedJd, config);
        Matcher matcher = JD_YEAR_PATTERN.matcher(normalizedJd);
        double minYears = 0.0;
        while (matcher.find()) {
            minYears = Math.max(minYears, Double.parseDouble(matcher.group(1)));
        }
        return new JobRequirements(keywords, minYears, normalizedJd);
    }

    private List<String> extractJdKeywords(String jdText, ScoringConfig config) {
        if (!StringUtils.hasText(jdText)) {
            return listOf();
        }

        LinkedHashSet<String> tokens = new LinkedHashSet<>();
        List<String> vocabHits = collectVocabulary(config).stream()
                .filter(keyword -> countKeywordHits(jdText, listOf(keyword)).count() > 0)
                .collect(Collectors.toList());
        tokens.addAll(vocabHits);

        Matcher enMatcher = EN_TOKEN_PATTERN.matcher(jdText);
        while (enMatcher.find()) {
            tokens.add(enMatcher.group().toLowerCase(Locale.ROOT));
        }
        Matcher cnMatcher = CN_TOKEN_PATTERN.matcher(jdText);
        while (cnMatcher.find()) {
            tokens.add(cnMatcher.group());
        }
        return tokens.stream()
                .filter(token -> token.length() >= 2)
                .filter(token -> !JD_STOPWORDS.contains(token))
                .limit(20)
                .collect(Collectors.toList());
    }

    private List<String> collectVocabulary(ScoringConfig config) {
        LinkedHashSet<String> vocab = new LinkedHashSet<>();
        for (DimensionConfig dimension : safeDimensions(config.getDimensions())) {
            vocab.addAll(safeList(dimension.getKeywords()));
            vocab.addAll(safeList(dimension.getDegreeKeywords()));
        }
        return new ArrayList<>(vocab);
    }

    private List<ScoreResult> mergeLlmDimensionScores(List<ScoreResult> results, LlmEvaluation llmEvaluation) {
        // Merge policy: keep rule scores as the base and let the LLM adjust them.
        // This avoids a single model response fully replacing deterministic checks.
        if (llmEvaluation == null || !llmEvaluation.available() || llmEvaluation.dimensionScores() == null || llmEvaluation.dimensionScores().isEmpty()) {
            return results;
        }

        List<ScoreResult> merged = new ArrayList<>();
        for (ScoreResult result : results) {
            if ("llm_semantic".equals(result.name())) {
                merged.add(result);
                continue;
            }

            Double llmScore = llmEvaluation.dimensionScores().get(result.name());
            if (llmScore == null) {
                merged.add(result);
                continue;
            }

            double fusedScore = round(result.score() * 0.55 + llmScore.doubleValue() * 0.45);
            String details = result.details();
            if (StringUtils.hasText(details)) {
                details = details + "；大模型给出 " + formatScore(llmScore.doubleValue()) + " 分";
            } else {
                details = "大模型评估 " + formatScore(llmScore.doubleValue()) + " 分";
            }
            merged.add(new ScoreResult(result.name(), result.weight(), fusedScore, details));
        }
        return merged;
    }

    private List<ScoreResult> applyL2Normalization(List<ScoreResult> results) {
        // L2 normalization is used as a balance penalty.
        // If only a few dimensions are extremely high, the whole vector is scaled down slightly
        // so the final score reflects overall profile quality rather than isolated spikes.
        if (results == null || results.isEmpty()) {
            return results;
        }

        double sum = 0.0;
        double normSquare = 0.0;
        int count = 0;
        for (ScoreResult result : results) {
            if (result == null) {
                continue;
            }
            sum += result.score();
            normSquare += result.score() * result.score();
            count++;
        }

        if (count == 0 || normSquare <= 0.0) {
            return results;
        }

        double norm = Math.sqrt(normSquare);
        double average = sum / count;
        if (norm <= 0.0 || average <= 0.0) {
            return results;
        }

        double balance = Math.max(0.75, Math.min((average * Math.sqrt(count)) / norm, 1.0));
        List<ScoreResult> normalized = new ArrayList<>();
        for (ScoreResult result : results) {
            if (result == null) {
                continue;
            }
            double normalizedScore = round(Math.max(0.0, Math.min(result.score() * balance, 100.0)));
            normalized.add(new ScoreResult(result.name(), result.weight(), normalizedScore, result.details()));
        }
        return normalized;
    }

    private double recalculateWeightedSum(List<ScoreResult> results) {
        double weightedSum = 0.0;
        for (ScoreResult result : results) {
            weightedSum += result.score() * result.weight();
        }
        return weightedSum;
    }

    private double recalculateTotalWeight(List<ScoreResult> results) {
        double totalWeight = 0.0;
        for (ScoreResult result : results) {
            totalWeight += result.weight();
        }
        return totalWeight;
    }

    private Map<String, Object> buildResumeSummary(
            String text,
            ScoringConfig config,
            double totalScore,
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            LlmEvaluation llmEvaluation
    ) {
        // This summary is what the detail page finally consumes:
        // recommendation, risk, highlights, focus areas and next-step suggestions all come from here.
        ScreeningFacts facts = extractScreeningFacts(text, config, jobRequirements);
        String recommendation = determineRecommendation(totalScore, results, jobRequirements, facts, llmEvaluation);
        String priority = determineInterviewPriorityReadable(recommendation);
        String riskLevel = determineRiskLevelReadable(totalScore, results, jobRequirements, facts, llmEvaluation);
        String overall = buildOverallEvaluationReadable(recommendation);
        String fitSummary = buildFitSummaryReadable(results, jobRequirements, facts, llmEvaluation);

        List<String> highlights = buildHighlightSignalsReadable(results, facts, llmEvaluation);
        List<String> riskPoints = buildRiskPointsReadable(results, jobRequirements, facts, llmEvaluation);
        List<String> focusAreas = buildInterviewFocusReadable(results, jobRequirements, facts, llmEvaluation);
        List<String> interviewQuestions = buildInterviewQuestionsReadable(results, jobRequirements, facts, llmEvaluation);
        List<String> nextSteps = buildNextStepAdviceReadable(recommendation, riskLevel, jobRequirements, facts, llmEvaluation);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("综合等级", getScoreLevelReadable(totalScore));
        summary.put("综合评价", overall);
        summary.put("筛选结论", recommendation);
        summary.put("面试优先级", priority);
        summary.put("风险等级", riskLevel);
        summary.put("岗位匹配摘要", fitSummary);
        summary.put("候选人评语", buildNarrative(totalScore, recommendation, priority, riskLevel, overall, fitSummary, llmEvaluation));
        summary.put("候选人快照", buildCandidateSnapshot(results, jobRequirements, facts));
        summary.put("硬性条件判断", buildHardRequirementChecks(results, jobRequirements, facts, llmEvaluation));
        summary.put("优势亮点", highlights);
        summary.put("风险提示", riskPoints);
        summary.put("面试关注项", focusAreas);
        summary.put("建议追问问题", interviewQuestions);
        summary.put("推进建议", nextSteps);
        return summary;
    }

    private ScreeningFacts extractScreeningFacts(String text, ScoringConfig config, JobRequirements jobRequirements) {
        double experienceYears = estimateExperienceYearsFromResume(text);
        List<String> contacts = detectContacts(text);
        DimensionConfig educationDimension = findDimension(config, "education");
        DimensionConfig skillDimension = findDimension(config, "skills");
        List<String> degreeHits = educationDimension == null
                ? listOf()
                : countKeywordHits(text, safeList(educationDimension.getDegreeKeywords())).matches();
        List<String> skillHits = skillDimension == null
                ? listOf()
                : countKeywordHits(text, safeList(skillDimension.getKeywords())).matches();
        HitResult jdHits = jobRequirements == null ? new HitResult(0, listOf()) : countKeywordHits(text, jobRequirements.keywords());
        boolean yearRequirementMet = jobRequirements == null
                || jobRequirements.minYears() <= 0
                || experienceYears >= jobRequirements.minYears();
        long coreSectionHits = listOf("education", "experience", "projects", "skills")
                .stream()
                .filter(section -> hasSection(text, section))
                .count();
        return new ScreeningFacts(
                experienceYears,
                countQuantifiedHits(text),
                contacts,
                degreeHits,
                skillHits,
                jdHits,
                yearRequirementMet,
                coreSectionHits
        );
    }

    private DimensionConfig findDimension(ScoringConfig config, String name) {
        return safeDimensions(config.getDimensions()).stream()
                .filter(item -> name.equals(item.getName()))
                .findFirst()
                .orElse(null);
    }

    private String determineRecommendation(
            double totalScore,
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        double jobMatchScore = getScore(results, "job_match");
        double skillsScore = getScore(results, "skills");
        double experienceScore = getScore(results, "experience");
        double jdCoverage = jobRequirements == null || jobRequirements.keywords().isEmpty()
                ? 0.5
                : (double) facts.jdHits().count() / jobRequirements.keywords().size();

        int level;
        if (totalScore >= 78
                && experienceScore >= 60
                && skillsScore >= 45
                && (jobRequirements == null || jobMatchScore >= 60 || jdCoverage >= 0.5)) {
            level = 4;
        } else if (totalScore >= 65
                && experienceScore >= 50
                && (jobRequirements == null || jobMatchScore >= 45 || jdCoverage >= 0.35)) {
            level = 3;
        } else if (totalScore >= 52) {
            level = 2;
        } else {
            level = 1;
        }

        int ruleLevel = level;

        boolean yearRequirementUnmet = jobRequirements != null && jobRequirements.minYears() > 0 && !facts.yearRequirementMet();
        boolean missingContact = facts.contacts().size() < 1;
        if (llmEvaluation != null && llmEvaluation.available()) {
            String modelRecommendation = normalizeRecommendationReadable(llmEvaluation.recommendation());
            int llmLevel = llmDecisionLevel(llmEvaluation);

            if (StringUtils.hasText(modelRecommendation)) {
                llmLevel = Math.max(llmLevel, recommendationLevelReadable(modelRecommendation));
            }

            if (llmEvaluation.semanticScore() >= 70) {
                level = Math.max(level, llmLevel);
            } else if (llmEvaluation.semanticScore() >= 55) {
                level = Math.max(level, Math.min(llmLevel, ruleLevel + 1));
            } else if (llmEvaluation.semanticScore() < 25) {
                level = 1;
            } else if (llmEvaluation.semanticScore() < 40) {
                level = Math.min(level, 2);
            }

            if (StringUtils.hasText(modelRecommendation)
                    && recommendationLevelReadable(modelRecommendation) < level
                    && llmEvaluation.semanticScore() < 55) {
                level = recommendationLevelReadable(modelRecommendation);
            }
        }
        if (yearRequirementUnmet) {
            level = Math.min(level, 3);
        }
        if (missingContact) {
            level = Math.min(level, 2);
        }
        return recommendationFromLevelReadable(level);
    }

    private int llmDecisionLevel(LlmEvaluation llmEvaluation) {
        if (llmEvaluation == null || !llmEvaluation.available()) {
            return 1;
        }
        double semanticScore = llmEvaluation.semanticScore();
        if (semanticScore >= 85) {
            return 4;
        }
        if (semanticScore >= 70) {
            return 3;
        }
        if (semanticScore >= 55) {
            return 2;
        }
        return 1;
    }

    private String determineInterviewPriority(String recommendation) {
        if ("浼樺厛绾﹂潰".equals(recommendation)) {
            return "楂?";
        }
        if ("寤鸿绾﹂潰".equals(recommendation) || "杩涘叆澶囬€?".equals(recommendation)) {
            return "涓?";
        }
        return "浣?";
/*        return switch (recommendation) {
            case "优先约面" -> "高";
            case "建议约面", "进入备选" -> "中";
            default -> "低";
        };*/
    }

    private String determineRiskLevel(
            double totalScore,
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        int riskScore = 0;
        if (totalScore < 55) {
            riskScore += 2;
        }
        if (jobRequirements != null && jobRequirements.minYears() > 0 && !facts.yearRequirementMet()) {
            riskScore += 2;
        }
        if (getScore(results, "skills") < 40) {
            riskScore += 1;
        }
        if (jobRequirements != null && getScore(results, "job_match") < 45) {
            riskScore += 2;
        }
        if (facts.quantifiedHits() == 0) {
            riskScore += 1;
        }
        if (facts.contacts().size() < 2) {
            riskScore += 1;
        }
        if (llmEvaluation != null && llmEvaluation.available() && llmEvaluation.semanticScore() < 40) {
            riskScore += 2;
        }
        if (riskScore >= 5) {
            return "高";
        }
        if (riskScore >= 3) {
            return "中";
        }
        return "低";
    }

    private String buildOverallEvaluation(String recommendation) {
        String normalized = normalizeRecommendation(recommendation);
        if ("优先约面".equals(normalized)) {
            return "当前简历在岗位相关经历、技能覆盖和整体完成度上表现较好，建议优先进入正式面试流程。";
        }
        if ("建议约面".equals(normalized)) {
            return "当前简历与岗位存在较明显匹配点，建议安排面试进一步核验项目深度与实际贡献。";
        }
        if ("进入备选".equals(normalized)) {
            return "当前简历具备一定匹配信号，但亮点不够集中，建议进入备选池，结合岗位紧急程度再决定是否推进。";
        }
        return "当前简历中的有效信号不足以支撑面试优先级，暂不建议投入完整面试时段。";
    }

    private String buildFitSummary(
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        if (jobRequirements == null || !StringUtils.hasText(jobRequirements.text())) {
            return llmEvaluation != null && llmEvaluation.available() && StringUtils.hasText(llmEvaluation.fitSummary())
                    ? llmEvaluation.fitSummary()
                    : "未提供 JD，系统当前以经历质量、项目落地度、技能覆盖和语义判断做通用筛选。";
        }

        String yearsText = jobRequirements.minYears() > 0
                ? String.format(Locale.ROOT, "年限要求 %.1f 年，候选人估算 %.1f 年，%s",
                jobRequirements.minYears(), facts.experienceYears(), facts.yearRequirementMet() ? "满足要求" : "暂未满足")
                : String.format(Locale.ROOT, "候选人估算工作年限 %.1f 年", facts.experienceYears());
        String keywordText = jobRequirements.keywords().isEmpty()
                ? "JD 未提取到稳定关键词"
                : "JD 关键词命中 " + facts.jdHits().count() + "/" + jobRequirements.keywords().size();
        String matchText = "岗位匹配度 " + formatScore(getScore(results, "job_match")) + " 分";
        if (llmEvaluation != null && llmEvaluation.available() && StringUtils.hasText(llmEvaluation.fitSummary())) {
            return yearsText + "；" + keywordText + "；" + matchText + "。模型判断：" + llmEvaluation.fitSummary();
        }
        return yearsText + "；" + keywordText + "；" + matchText + "。";
    }

    private List<String> buildHighlightSignals(List<ScoreResult> results, ScreeningFacts facts, LlmEvaluation llmEvaluation) {
        List<String> highlights = results.stream()
                .filter(item -> !"llm_semantic".equals(item.name()) && item.score() >= 65)
                .sorted((left, right) -> Double.compare(right.score(), left.score()))
                .limit(3)
                .map(item -> DIMENSION_LABELS.get(item.name()) + "较强：" + item.details())
                .collect(Collectors.toCollection(ArrayList::new));
        if (facts.quantifiedHits() > 0) {
            highlights.add("简历中识别到 " + facts.quantifiedHits() + " 处量化成果表达，便于快速判断候选人的结果导向。");
        }
        if (llmEvaluation != null && llmEvaluation.available()) {
            highlights = mergeUnique(llmEvaluation.strengths(), highlights);
        }
        if (highlights.isEmpty()) {
            highlights.add("暂未识别到特别集中的亮点，需要通过面试进一步验证候选人的强项。");
        }
        return highlights.stream().limit(4).collect(Collectors.toList());
    }

    private List<String> buildRiskPoints(
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        List<String> riskPoints = new ArrayList<>();
        if (jobRequirements != null && jobRequirements.minYears() > 0 && !facts.yearRequirementMet()) {
            riskPoints.add(String.format(Locale.ROOT, "岗位要求 %.1f 年经验，但简历估算仅 %.1f 年，需优先核验真实年限与独立负责范围。",
                    jobRequirements.minYears(), facts.experienceYears()));
        }
        if (facts.quantifiedHits() == 0) {
            riskPoints.add("简历中缺少明确量化成果，候选人贡献度和结果含金量不容易直接判断。");
        }
        results.stream()
                .filter(item -> item.score() < 55)
                .limit(3)
                .forEach(item -> riskPoints.add(buildRiskMessage(item.name())));
        if (llmEvaluation != null && llmEvaluation.available()) {
            return mergeUnique(llmEvaluation.risks(), riskPoints).stream().limit(4).collect(Collectors.toList());
        }
        if (riskPoints.isEmpty()) {
            riskPoints.add("当前未识别到明显高风险项，但仍建议在面试中验证核心项目真实性与深度。");
        }
        return riskPoints.stream().limit(4).collect(Collectors.toList());
    }

    private List<String> buildInterviewFocus(
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        List<String> focusAreas = new ArrayList<>();
        if (jobRequirements != null && !jobRequirements.keywords().isEmpty()) {
            List<String> missingKeywords = missingKeywords(jobRequirements.keywords(), facts.jdHits().matches());
            if (!missingKeywords.isEmpty()) {
                focusAreas.add("重点核验候选人对 " + String.join(" / ", missingKeywords.stream().limit(3).collect(Collectors.toList())) + " 的真实使用场景与深度。");
            }
        }
        results.stream()
                .filter(item -> item.score() < 60)
                .limit(3)
                .forEach(item -> focusAreas.add(buildFocusMessage(item.name())));
        if (llmEvaluation != null && llmEvaluation.available()) {
            return mergeUnique(llmEvaluation.interviewerFocus(), focusAreas).stream().limit(4).collect(Collectors.toList());
        }
        if (focusAreas.isEmpty()) {
            focusAreas.add("优先验证候选人与岗位最相关的项目深度、业务理解和实际产出。");
        }
        return focusAreas.stream().limit(4).collect(Collectors.toList());
    }

    private String buildRiskMessage(String dimensionName) {
        if ("skills".equals(dimensionName)) {
            return "技能描述相对笼统，需进一步核验工具链、框架和熟练度。";
        }
        if ("projects".equals(dimensionName)) {
            return "项目经历展示不够充分，需确认个人职责和最终结果。";
        }
        if ("experience".equals(dimensionName)) {
            return "工作经历信息偏少，需核实岗位职责、团队规模和独立负责范围。";
        }
        if ("job_match".equals(dimensionName)) {
            return "与 JD 的直接匹配信号偏弱，需要重点核实是否具备岗位核心能力。";
        }
        return DIMENSION_LABELS.get(dimensionName) + "维度信号偏弱，建议面试时重点追问。";
    }

    private String buildFocusMessage(String dimensionName) {
        if ("experience".equals(dimensionName)) {
            return "重点追问最近两段经历中的职责变化、团队关系和独立交付内容。";
        }
        if ("projects".equals(dimensionName)) {
            return "重点追问代表性项目的业务背景、技术方案和个人贡献。";
        }
        if ("skills".equals(dimensionName)) {
            return "重点核验简历中出现的核心技术是否真正用于实际业务。";
        }
        if ("achievements".equals(dimensionName)) {
            return "重点核验获奖、认证或量化成果的真实性和含金量。";
        }
        return "重点追问" + DIMENSION_LABELS.get(dimensionName) + "维度的真实场景和深度。";
    }

    private List<String> buildInterviewQuestions(
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        List<String> questions = new ArrayList<>();
        if (llmEvaluation != null && llmEvaluation.available()) {
            questions = mergeUnique(llmEvaluation.interviewQuestions(), questions);
        }
        if (jobRequirements != null && !jobRequirements.keywords().isEmpty()) {
            questions.add("请挑一个最贴近该岗位的项目，重点说明你如何使用 "
                    + String.join(" / ", jobRequirements.keywords().stream().limit(3).collect(Collectors.toList()))
                    + " 解决实际问题，并最终带来了什么结果？");
        } else {
            questions.add("请讲一个最能代表你当前能力上限的项目：背景、你的职责、最难的问题、最终结果分别是什么？");
        }
        if (getScore(results, "experience") < 60 || (jobRequirements != null && !facts.yearRequirementMet())) {
            questions.add("请按时间线说明最近两段经历中的职责变化、团队规模、汇报对象，以及你真正独立负责的部分。");
        }
        if (getScore(results, "skills") < 60) {
            questions.add("简历中出现的关键技能里，你最熟悉的三项分别在哪些业务场景下用过？如何证明熟练度？");
        }
        if (getScore(results, "projects") < 60) {
            questions.add("请详细拆解一个你主导或深度参与的项目：目标、约束、关键决策、上线结果和复盘。");
        }
        if (facts.quantifiedHits() == 0) {
            questions.add("你提到的成果如何衡量？有没有具体指标、金额、效率、用户规模或业务影响可以佐证？");
        }
        return new ArrayList<>(new LinkedHashSet<>(questions)).stream().limit(4).collect(Collectors.toList());
    }

    private List<String> buildNextStepAdvice(
            String recommendation,
            String riskLevel,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        List<String> steps = new ArrayList<>();
        String normalized = normalizeRecommendation(recommendation);
        if ("优先约面".equals(normalized)) {
            steps.add("建议优先安排首轮面试，重点确认项目深度、岗位相关性和稳定性。");
        } else if ("建议约面".equals(normalized)) {
            steps.add("建议在 20 到 30 分钟电话初筛后再决定是否进入完整面试流程。");
        } else if ("进入备选".equals(normalized)) {
            steps.add("建议先进入备选池，待核心岗位候选人不足时再推进。");
        } else {
            steps.add("建议暂不推进，除非岗位紧急且候选人池明显不足。");
        }
        if ("高".equals(riskLevel)) {
            steps.add("如仍需推进，建议增加针对真实性、稳定性和核心能力的核验环节。");
        }
        if (jobRequirements != null && jobRequirements.minYears() > 0 && !facts.yearRequirementMet()) {
            steps.add("建议先核实真实工作年限与独立负责内容，再决定是否进入正式面试。");
        }
        if (llmEvaluation != null && llmEvaluation.available()) {
            steps = mergeUnique(llmEvaluation.suggestions(), steps);
        }
        return steps.stream().limit(4).collect(java.util.stream.Collectors.toList());
    }

    private String buildNarrative(
            double totalScore,
            String recommendation,
            String priority,
            String riskLevel,
            String overall,
            String fitSummary,
            LlmEvaluation llmEvaluation
    ) {
        StringBuilder report = new StringBuilder();
        report.append("筛选结论为").append(recommendation)
                .append("，面试优先级").append(priority)
                .append("，风险等级").append(riskLevel)
                .append("，总分 ").append(String.format(Locale.ROOT, "%.2f", totalScore)).append(" 分。 ")
                .append(overall).append(" ").append(fitSummary);
        if (llmEvaluation != null && llmEvaluation.available()) {
            report.append(" 大模型补充判断：").append(llmEvaluation.summary());
        } else if (llmEvaluation != null && StringUtils.hasText(llmEvaluation.errorMessage())) {
            report.append(" 大模型语义评分未生效：").append(llmEvaluation.errorMessage());
        }
        return report.toString();
    }

    private Map<String, Object> buildCandidateSnapshot(
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            ScreeningFacts facts
    ) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("估算工作年限", String.format(Locale.ROOT, "%.1f 年", facts.experienceYears()));
        snapshot.put("学历信号", facts.degreeHits().isEmpty() ? "未明显识别" : String.join(" / ", facts.degreeHits().stream().limit(3).collect(Collectors.toList())));
        snapshot.put("技能命中", facts.skillHits().isEmpty() ? "未明显识别" : String.join(" / ", facts.skillHits().stream().limit(5).collect(Collectors.toList())));
        snapshot.put("量化成果", facts.quantifiedHits() + " 处");
        snapshot.put("联系方式", facts.contacts().isEmpty() ? "未明显识别" : String.join(" / ", facts.contacts()));
        snapshot.put("核心版块完整度", facts.coreSectionHits() + "/4");
        snapshot.put("岗位匹配度", formatScore(getScore(results, "job_match")) + " 分");
        if (jobRequirements != null && !jobRequirements.keywords().isEmpty()) {
            snapshot.put("JD关键词命中", facts.jdHits().count() + "/" + jobRequirements.keywords().size()
                    + (facts.jdHits().matches().isEmpty() ? "" : "：" + String.join(" / ", facts.jdHits().matches().stream().limit(4).collect(Collectors.toList()))));
        } else {
            snapshot.put("JD关键词命中", "未提供 JD");
        }
        return snapshot;
    }

    private List<Map<String, Object>> buildHardRequirementChecks(
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        List<Map<String, Object>> checks = new ArrayList<>();
        if (jobRequirements != null && jobRequirements.minYears() > 0) {
            checks.add(checkItem(
                    "工作年限",
                    facts.yearRequirementMet() ? "达标" : "未达标",
                    String.format(Locale.ROOT, "要求 %.1f 年，当前估算 %.1f 年", jobRequirements.minYears(), facts.experienceYears())
            ));
        } else {
            checks.add(checkItem("工作年限", "未设门槛", String.format(Locale.ROOT, "当前估算 %.1f 年", facts.experienceYears())));
        }

        if (jobRequirements != null && !jobRequirements.keywords().isEmpty()) {
            double coverage = (double) facts.jdHits().count() / jobRequirements.keywords().size();
            String verdict = coverage >= 0.6 ? "达标" : coverage >= 0.3 ? "部分匹配" : "偏弱";
            checks.add(checkItem("关键技能", verdict, "命中 " + facts.jdHits().count() + "/" + jobRequirements.keywords().size()));
        } else {
            checks.add(checkItem(
                    "关键技能",
                    getScore(results, "skills") >= 55 ? "有支撑" : "待确认",
                    "技能匹配度 " + formatScore(getScore(results, "skills")) + " 分"
            ));
        }

        checks.add(checkItem(
                "联系方式",
                facts.contacts().size() >= 2 ? "完整" : "待补充",
                facts.contacts().isEmpty() ? "未明显识别" : String.join(" / ", facts.contacts())
        ));
        checks.add(checkItem(
                "核心版块",
                facts.coreSectionHits() >= 4 ? "完整" : facts.coreSectionHits() >= 3 ? "基本完整" : "偏弱",
                "命中 " + facts.coreSectionHits() + "/4"
        ));
        if (llmEvaluation != null && llmEvaluation.available()) {
            checks.add(checkItem(
                    "语义判断",
                    StringUtils.hasText(llmEvaluation.recommendation()) ? normalizeRecommendationReadable(llmEvaluation.recommendation()) : "已分析",
                    "大模型语义分 " + formatScore(llmEvaluation.semanticScore()) + " 分"
            ));
        }
        return checks;
    }

    private Map<String, Object> checkItem(String name, String verdict, String detail) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("项", name);
        item.put("结论", verdict);
        item.put("说明", detail);
        return item;
    }

    private Map<String, Object> buildCsvRow(
            String storedFileName,
            String displayFileName,
            double totalScore,
            Map<String, Object> summary,
            List<ScoreResult> results,
            LlmEvaluation llmEvaluation,
            String jdPresetName,
            LocalDateTime uploadedAt
    ) {
        Map<String, Object> snapshot = mapValue(summary.get("候选人快照"));
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("文件标识", storedFileName);
        row.put("上传时间", uploadedAt == null ? "" : uploadedAt.toString());
        row.put("岗位JD", StringUtils.hasText(jdPresetName) ? jdPresetName : "未绑定岗位 JD");
        row.put("简历文件名", displayFileName);
        row.put("筛选结论", summary.get("筛选结论"));
        row.put("面试优先级", summary.get("面试优先级"));
        row.put("风险等级", summary.get("风险等级"));
        row.put("总分", totalScore);
        row.put("综合等级", summary.get("综合等级"));
        row.put("岗位匹配度", "");
        row.put("大模型语义分", llmEvaluation != null && llmEvaluation.available() ? round(llmEvaluation.semanticScore()) : "");
        row.put("估算工作年限", snapshot.getOrDefault("估算工作年限", ""));
        row.put("JD关键词命中", snapshot.getOrDefault("JD关键词命中", ""));
        for (ScoreResult result : results) {
            row.put(DIMENSION_LABELS.get(result.name()), round(result.score()));
        }
        for (String header : CSV_HEADERS) {
            row.putIfAbsent(header, "");
        }
        return row;
    }

    private Map<String, Object> buildDetailItem(
            String storedFileName,
            String displayFileName,
            double totalScore,
            Map<String, Object> summary,
            List<ScoreResult> results,
            LlmEvaluation llmEvaluation,
            String jdPresetName,
            LocalDateTime uploadedAt
    ) {
        Map<String, Object> detailItem = new LinkedHashMap<>();
        detailItem.put("文件标识", storedFileName);
        detailItem.put("上传时间", uploadedAt == null ? "" : uploadedAt.toString());
        detailItem.put("岗位JD", StringUtils.hasText(jdPresetName) ? jdPresetName : "未绑定岗位 JD");
        detailItem.put("简历文件名", displayFileName);
        detailItem.put("总分", totalScore);
        detailItem.put("综合等级", summary.get("综合等级"));
        detailItem.put("综合评价", summary.get("综合评价"));
        detailItem.put("筛选结论", summary.get("筛选结论"));
        detailItem.put("面试优先级", summary.get("面试优先级"));
        detailItem.put("风险等级", summary.get("风险等级"));
        detailItem.put("岗位匹配摘要", summary.get("岗位匹配摘要"));
        detailItem.put("候选人评语", summary.get("候选人评语"));
        detailItem.put("候选人快照", summary.get("候选人快照"));
        detailItem.put("硬性条件判断", summary.get("硬性条件判断"));
        detailItem.put("优势亮点", summary.get("优势亮点"));
        detailItem.put("风险提示", summary.get("风险提示"));
        detailItem.put("面试关注项", summary.get("面试关注项"));
        detailItem.put("建议追问问题", summary.get("建议追问问题"));
        detailItem.put("推进建议", summary.get("推进建议"));

        List<Map<String, Object>> dimensionDetails = new ArrayList<>();
        for (ScoreResult result : results) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("维度", DIMENSION_LABELS.get(result.name()));
            item.put("权重", result.weight());
            item.put("分数", round(result.score()));
            item.put("说明", result.details());
            dimensionDetails.add(item);
        }
        detailItem.put("维度评分", dimensionDetails);
        detailItem.put("大模型分析", buildLlmAnalysisReadable(llmEvaluation));
        return detailItem;
    }

    private Map<String, Object> buildJobInfo(JobRequirements jobRequirements) {
        Map<String, Object> jobInfo = new LinkedHashMap<>();
        jobInfo.put("是否启用 JD 定制评分", jobRequirements != null && StringUtils.hasText(jobRequirements.text()));
        jobInfo.put("JD 摘要", jobRequirements == null ? "" : jobRequirements.text().substring(0, Math.min(300, jobRequirements.text().length())));
        jobInfo.put("JD 关键词", jobRequirements == null ? listOf() : jobRequirements.keywords());
        jobInfo.put("JD 最低年限要求", jobRequirements == null ? 0 : jobRequirements.minYears());
        return jobInfo;
    }

    private String jdTextLabel(JobRequirements jobRequirements) {
        if (jobRequirements == null || !StringUtils.hasText(jobRequirements.text())) {
            return "未绑定岗位 JD";
        }
        String text = jobRequirements.text();
        int splitIndex = text.indexOf(' ');
        String preview = splitIndex > 0 ? text.substring(0, splitIndex) : text;
        return preview.length() > 24 ? preview.substring(0, 24) + "..." : preview;
    }

    private Map<String, Object> buildScreeningOverview(List<Map<String, Object>> rows) {
        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("总候选人数", rows.size());
        overview.put("优先约面人数", countByField(rows, "筛选结论", "优先约面"));
        overview.put("建议约面人数", countByField(rows, "筛选结论", "建议约面"));
        overview.put("进入备选人数", countByField(rows, "筛选结论", "进入备选"));
        overview.put("暂不推进人数", countByField(rows, "筛选结论", "暂不推进"));
        overview.put("高风险人数", countByField(rows, "风险等级", "高"));
        overview.put("高优先级人数", countByField(rows, "面试优先级", "高"));
        overview.put("建议优先查看", rows.stream()
                .filter(item -> recommendationLevelReadable(String.valueOf(item.getOrDefault("筛选结论", ""))) >= recommendationLevelReadable("建议约面"))
                .limit(5)
                .map(item -> linkedMapOf(
                        "文件标识", item.getOrDefault("文件标识", ""),
                        "简历文件名", item.getOrDefault("简历文件名", ""),
                        "筛选结论", item.getOrDefault("筛选结论", ""),
                        "总分", item.getOrDefault("总分", 0)
                ))
                .collect(Collectors.toList()));
        return overview;
    }

    private Map<String, String> loadDisplayNameMap(Path resumeDir) throws IOException {
        Path mappingPath = resumeDir.resolve(DISPLAY_NAME_MAP_FILE);
        if (!Files.exists(mappingPath)) {
            return new LinkedHashMap<>();
        }
        Map<String, String> loaded = objectMapper.readValue(
                Files.newBufferedReader(mappingPath, StandardCharsets.UTF_8),
                objectMapper.getTypeFactory().constructMapType(LinkedHashMap.class, String.class, String.class)
        );
        return loaded == null ? new LinkedHashMap<>() : new LinkedHashMap<>(loaded);
    }

    private void saveDisplayNameMap(Path resumeDir, Map<String, String> displayNameMap) throws IOException {
        Path mappingPath = resumeDir.resolve(DISPLAY_NAME_MAP_FILE);
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(mappingPath.toFile(), displayNameMap);
    }

    private String resolveDisplayName(String storedFileName, Map<String, String> displayNameMap) {
        String displayName = displayNameMap.get(storedFileName);
        if (StringUtils.hasText(displayName)) {
            return displayName;
        }
        return INTERNAL_FILE_SUFFIX_PATTERN.matcher(storedFileName).replaceFirst("");
    }

    private String normalizeOriginalFilename(String originalFilename) {
        if (!StringUtils.hasText(originalFilename)) {
            return "resume.pdf";
        }
        String normalized = originalFilename.replace("\\", "/");
        int slashIndex = normalized.lastIndexOf('/');
        return slashIndex >= 0 ? normalized.substring(slashIndex + 1) : normalized;
    }

    private Map<String, Object> buildLlmAnalysis(LlmEvaluation llmEvaluation) {
        Map<String, Object> analysis = new LinkedHashMap<>();
        analysis.put("可用", llmEvaluation != null && llmEvaluation.available());
        analysis.put("提供商", llmEvaluation == null ? "spark" : llmEvaluation.provider());
        analysis.put("模型", llmEvaluation == null ? "" : llmEvaluation.model());
        analysis.put("语义分", llmEvaluation != null && llmEvaluation.available() ? round(llmEvaluation.semanticScore()) : "");
        analysis.put("摘要", llmEvaluation == null ? "" : llmEvaluation.summary());
        analysis.put("匹配摘要", llmEvaluation == null ? "" : llmEvaluation.fitSummary());
        analysis.put("推荐结论", llmEvaluation == null ? "" : normalizeRecommendation(llmEvaluation.recommendation()));
        analysis.put("优势", llmEvaluation == null ? listOf() : llmEvaluation.strengths());
        analysis.put("风险", llmEvaluation == null ? listOf() : llmEvaluation.risks());
        analysis.put("建议", llmEvaluation == null ? listOf() : llmEvaluation.suggestions());
        analysis.put("面试关注项", llmEvaluation == null ? listOf() : llmEvaluation.interviewerFocus());
        analysis.put("追问问题", llmEvaluation == null ? listOf() : llmEvaluation.interviewQuestions());
        analysis.put("推理说明", llmEvaluation == null ? "" : llmEvaluation.reasoning());
        analysis.put("错误信息", llmEvaluation == null ? "" : llmEvaluation.errorMessage());
        return analysis;
    }

    private int compareResultsForScreening(Map<String, Object> left, Map<String, Object> right) {
        int recommendationCompare = Integer.compare(
                recommendationLevelReadable(String.valueOf(right.getOrDefault("筛选结论", "暂不推进"))),
                recommendationLevelReadable(String.valueOf(left.getOrDefault("筛选结论", "暂不推进")))
        );
        if (recommendationCompare != 0) {
            return recommendationCompare;
        }

        int priorityCompare = Integer.compare(
                interviewPriorityLevelReadable(String.valueOf(right.getOrDefault("面试优先级", "低"))),
                interviewPriorityLevelReadable(String.valueOf(left.getOrDefault("面试优先级", "低")))
        );
        if (priorityCompare != 0) {
            return priorityCompare;
        }

        return Double.compare(numericValue(right.get("总分")), numericValue(left.get("总分")));
    }

    private long countByField(List<Map<String, Object>> rows, String fieldName, String targetValue) {
        return rows.stream()
                .filter(item -> targetValue.equals(String.valueOf(item.getOrDefault(fieldName, ""))))
                .count();
    }

    private int interviewPriorityLevel(String label) {
        if ("?".equals(label)) {
            return 3;
        }
        if ("?".equals(label)) {
            return 2;
        }
        return 1;
    }

    private double numericValue(Object value) {
        if (value instanceof Number) {
            Number number = (Number) value;
            return number.doubleValue();
        }
        return -1.0;
    }

    private double getScore(List<ScoreResult> results, String name) {
        return results.stream()
                .filter(item -> name.equals(item.name()))
                .map(ScoreResult::score)
                .findFirst()
                .orElse(0.0);
    }

    private List<String> missingKeywords(List<String> all, List<String> hits) {
        LinkedHashSet<String> missing = new LinkedHashSet<>(all);
        missing.removeAll(hits);
        return new ArrayList<>(missing);
    }

    private String normalizeRecommendation(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        String value = raw.trim();
        if (value.contains("优先") && value.contains("面")) {
            return "优先约面";
        }
        if ((value.contains("建议") && value.contains("面")) || value.contains("建议约面")) {
            return "建议约面";
        }
        if (value.contains("备选")) {
            return "进入备选";
        }
        if (value.contains("不推进") || value.contains("淘汰") || value.contains("不建议")) {
            return "暂不推进";
        }
        return value;
    }

    private int recommendationLevel(String recommendation) {
        String normalized = normalizeRecommendation(recommendation);
        if ("优先约面".equals(normalized)) {
            return 4;
        }
        if ("建议约面".equals(normalized)) {
            return 3;
        }
        if ("进入备选".equals(normalized)) {
            return 2;
        }
        return 1;
    }

    private String recommendationFromLevel(int level) {
        int safeLevel = Math.max(1, Math.min(level, 4));
        if (safeLevel == 4) {
            return "优先约面";
        }
        if (safeLevel == 3) {
            return "建议约面";
        }
        if (safeLevel == 2) {
            return "进入备选";
        }
        return "暂不推进";
    }

    private String determineInterviewPriorityReadable(String recommendation) {
        if ("优先约面".equals(recommendation)) {
            return "高";
        }
        if ("建议约面".equals(recommendation) || "进入备选".equals(recommendation)) {
            return "中";
        }
        return "低";
    }

    private String determineRiskLevelReadable(
            double totalScore,
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        int riskScore = 0;
        if (totalScore < 55) {
            riskScore += 2;
        }
        if (jobRequirements != null && jobRequirements.minYears() > 0 && !facts.yearRequirementMet()) {
            riskScore += 2;
        }
        if (getScore(results, "skills") < 40) {
            riskScore += 1;
        }
        if (jobRequirements != null && getScore(results, "job_match") < 45) {
            riskScore += 2;
        }
        if (facts.quantifiedHits() == 0) {
            riskScore += 1;
        }
        if (facts.contacts().size() < 2) {
            riskScore += 1;
        }
        if (llmEvaluation != null && llmEvaluation.available() && llmEvaluation.semanticScore() < 40) {
            riskScore += 2;
        }
        if (riskScore >= 5) {
            return "高";
        }
        if (riskScore >= 3) {
            return "中";
        }
        return "低";
    }

    private String buildOverallEvaluationReadable(String recommendation) {
        String normalized = normalizeRecommendationReadable(recommendation);
        if ("优先约面".equals(normalized)) {
            return "当前简历在岗位相关经历、技能覆盖和整体完成度上表现较好，建议优先进入正式面试流程。";
        }
        if ("建议约面".equals(normalized)) {
            return "当前简历与岗位存在较明显匹配点，建议安排面试进一步核验项目深度与实际贡献。";
        }
        if ("进入备选".equals(normalized)) {
            return "当前简历具备一定匹配信号，但亮点不够集中，建议进入备选池，结合岗位紧急程度再决定是否推进。";
        }
        return "当前简历中的有效信号不足以支撑面试优先级，暂不建议投入完整面试时段。";
    }

    private String buildFitSummaryReadable(
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        if (jobRequirements == null || !StringUtils.hasText(jobRequirements.text())) {
            return llmEvaluation != null && llmEvaluation.available() && StringUtils.hasText(llmEvaluation.fitSummary())
                    ? llmEvaluation.fitSummary()
                    : "未提供 JD，系统当前以经历质量、项目落地度、技能覆盖和语义判断做通用筛选。";
        }

        String yearsText = jobRequirements.minYears() > 0
                ? String.format(Locale.ROOT, "年限要求 %.1f 年，候选人估算 %.1f 年，%s",
                jobRequirements.minYears(), facts.experienceYears(), facts.yearRequirementMet() ? "满足要求" : "暂未满足")
                : String.format(Locale.ROOT, "候选人估算工作年限 %.1f 年", facts.experienceYears());
        String keywordText = jobRequirements.keywords().isEmpty()
                ? "JD 未提取到稳定关键词"
                : "JD 关键词命中 " + facts.jdHits().count() + "/" + jobRequirements.keywords().size();
        String matchText = "岗位匹配度 " + formatScore(getScore(results, "job_match")) + " 分";
        if (llmEvaluation != null && llmEvaluation.available() && StringUtils.hasText(llmEvaluation.fitSummary())) {
            return yearsText + "；" + keywordText + "；" + matchText + "。模型判断：" + llmEvaluation.fitSummary();
        }
        return yearsText + "；" + keywordText + "；" + matchText + "。";
    }

    private List<String> buildHighlightSignalsReadable(List<ScoreResult> results, ScreeningFacts facts, LlmEvaluation llmEvaluation) {
        List<String> highlights = results.stream()
                .filter(item -> !"llm_semantic".equals(item.name()) && item.score() >= 65)
                .sorted((left, right) -> Double.compare(right.score(), left.score()))
                .limit(3)
                .map(item -> DIMENSION_LABELS.get(item.name()) + "较强：" + item.details())
                .collect(Collectors.toCollection(ArrayList::new));
        if (facts.quantifiedHits() > 0) {
            highlights.add("简历中识别到 " + facts.quantifiedHits() + " 处量化成果表达，便于快速判断候选人的结果导向。");
        }
        if (llmEvaluation != null && llmEvaluation.available()) {
            highlights = mergeUnique(llmEvaluation.strengths(), highlights);
        }
        if (highlights.isEmpty()) {
            highlights.add("暂未识别到特别集中的亮点，需要通过面试进一步验证候选人的强项。");
        }
        return highlights.stream().limit(4).collect(Collectors.toList());
    }

    private List<String> buildRiskPointsReadable(
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        List<String> riskPoints = new ArrayList<>();
        if (jobRequirements != null && jobRequirements.minYears() > 0 && !facts.yearRequirementMet()) {
            riskPoints.add(String.format(Locale.ROOT, "岗位要求 %.1f 年经验，但简历估算仅 %.1f 年，需优先核验真实年限与独立负责范围。",
                    jobRequirements.minYears(), facts.experienceYears()));
        }
        if (facts.quantifiedHits() == 0) {
            riskPoints.add("简历中缺少明确量化成果，候选人贡献度和结果含金量不容易直接判断。");
        }
        results.stream()
                .filter(item -> item.score() < 55)
                .limit(3)
                .forEach(item -> riskPoints.add(buildRiskMessageReadable(item.name())));
        if (llmEvaluation != null && llmEvaluation.available()) {
            return mergeUnique(llmEvaluation.risks(), riskPoints).stream().limit(4).collect(Collectors.toList());
        }
        if (riskPoints.isEmpty()) {
            riskPoints.add("当前未识别到明显高风险项，但仍建议在面试中验证核心项目真实性与深度。");
        }
        return riskPoints.stream().limit(4).collect(Collectors.toList());
    }

    private List<String> buildInterviewFocusReadable(
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        List<String> focusAreas = new ArrayList<>();
        if (jobRequirements != null && !jobRequirements.keywords().isEmpty()) {
            List<String> missingKeywords = missingKeywords(jobRequirements.keywords(), facts.jdHits().matches());
            if (!missingKeywords.isEmpty()) {
                focusAreas.add("重点核验候选人对 " + String.join(" / ", missingKeywords.stream().limit(3).collect(Collectors.toList())) + " 的真实使用场景与深度。");
            }
        }
        results.stream()
                .filter(item -> item.score() < 60)
                .limit(3)
                .forEach(item -> focusAreas.add(buildFocusMessageReadable(item.name())));
        if (llmEvaluation != null && llmEvaluation.available()) {
            return mergeUnique(llmEvaluation.interviewerFocus(), focusAreas).stream().limit(4).collect(Collectors.toList());
        }
        if (focusAreas.isEmpty()) {
            focusAreas.add("优先验证候选人与岗位最相关的项目深度、业务理解和实际产出。");
        }
        return focusAreas.stream().limit(4).collect(Collectors.toList());
    }

    private String buildRiskMessageReadable(String dimensionName) {
        if ("skills".equals(dimensionName)) {
            return "技能描述相对笼统，需进一步核验工具链、框架和熟练度。";
        }
        if ("projects".equals(dimensionName)) {
            return "项目经历展示不够充分，需确认个人职责和最终结果。";
        }
        if ("experience".equals(dimensionName)) {
            return "工作经历信息偏少，需核实岗位职责、团队规模和独立负责范围。";
        }
        if ("job_match".equals(dimensionName)) {
            return "与 JD 的直接匹配信号偏弱，需要重点核实是否具备岗位核心能力。";
        }
        return DIMENSION_LABELS.get(dimensionName) + "维度信号偏弱，建议面试时重点追问。";
    }

    private String buildFocusMessageReadable(String dimensionName) {
        if ("experience".equals(dimensionName)) {
            return "重点追问最近两段经历中的职责变化、团队关系和独立交付内容。";
        }
        if ("projects".equals(dimensionName)) {
            return "重点追问代表性项目的业务背景、技术方案和个人贡献。";
        }
        if ("skills".equals(dimensionName)) {
            return "重点核验简历中出现的核心技术是否真正用于实际业务。";
        }
        if ("achievements".equals(dimensionName)) {
            return "重点核验获奖、认证或量化成果的真实性和含金量。";
        }
        return "重点追问" + DIMENSION_LABELS.get(dimensionName) + "维度的真实场景和深度。";
    }

    private List<String> buildInterviewQuestionsReadable(
            List<ScoreResult> results,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        List<String> questions = new ArrayList<>();
        if (llmEvaluation != null && llmEvaluation.available()) {
            questions = mergeUnique(llmEvaluation.interviewQuestions(), questions);
        }
        if (jobRequirements != null && !jobRequirements.keywords().isEmpty()) {
            questions.add("请挑一个最贴近该岗位的项目，重点说明你如何使用 "
                    + String.join(" / ", jobRequirements.keywords().stream().limit(3).collect(Collectors.toList()))
                    + " 解决实际问题，并最终带来了什么结果？");
        } else {
            questions.add("请讲一个最能代表你当前能力上限的项目：背景、你的职责、最难的问题、最终结果分别是什么？");
        }
        if (getScore(results, "experience") < 60 || (jobRequirements != null && !facts.yearRequirementMet())) {
            questions.add("请按时间线说明最近两段经历中的职责变化、团队规模、汇报对象，以及你真正独立负责的部分。");
        }
        if (getScore(results, "skills") < 60) {
            questions.add("简历中出现的关键技能里，你最熟悉的三项分别在哪些业务场景下用过？如何证明熟练度？");
        }
        return questions.stream().limit(4).collect(Collectors.toList());
    }

    private List<String> buildNextStepAdviceReadable(
            String recommendation,
            String riskLevel,
            JobRequirements jobRequirements,
            ScreeningFacts facts,
            LlmEvaluation llmEvaluation
    ) {
        List<String> steps = new ArrayList<>();
        String normalized = normalizeRecommendationReadable(recommendation);
        if ("优先约面".equals(normalized)) {
            steps.add("建议优先安排首轮面试，重点确认项目深度、岗位相关性和稳定性。");
        } else if ("建议约面".equals(normalized)) {
            steps.add("建议在 20 到 30 分钟电话初筛后再决定是否进入完整面试流程。");
        } else if ("进入备选".equals(normalized)) {
            steps.add("建议先进入备选池，待核心岗位候选人不足时再推进。");
        } else {
            steps.add("建议暂不推进，除非岗位紧急且候选人池明显不足。");
        }
        if ("高".equals(riskLevel)) {
            steps.add("如仍需推进，建议增加针对真实性、稳定性和核心能力的核验环节。");
        }
        if (jobRequirements != null && jobRequirements.minYears() > 0 && !facts.yearRequirementMet()) {
            steps.add("建议先核实真实工作年限与独立负责内容，再决定是否进入正式面试。");
        }
        if (llmEvaluation != null && llmEvaluation.available()) {
            steps = mergeUnique(llmEvaluation.suggestions(), steps);
        }
        return steps.stream().limit(4).collect(Collectors.toList());
    }

    private Map<String, Object> buildLlmAnalysisReadable(LlmEvaluation llmEvaluation) {
        Map<String, Object> analysis = new LinkedHashMap<>();
        analysis.put("可用", llmEvaluation != null && llmEvaluation.available());
        analysis.put("提供商", llmEvaluation == null ? "spark" : llmEvaluation.provider());
        analysis.put("模型", llmEvaluation == null ? "" : llmEvaluation.model());
        analysis.put("语义分", llmEvaluation != null && llmEvaluation.available() ? round(llmEvaluation.semanticScore()) : "");
        analysis.put("摘要", llmEvaluation == null ? "" : llmEvaluation.summary());
        analysis.put("匹配摘要", llmEvaluation == null ? "" : llmEvaluation.fitSummary());
        analysis.put("推荐结论", llmEvaluation == null ? "" : normalizeRecommendationReadable(llmEvaluation.recommendation()));
        analysis.put("优势", llmEvaluation == null ? listOf() : llmEvaluation.strengths());
        analysis.put("风险", llmEvaluation == null ? listOf() : llmEvaluation.risks());
        analysis.put("建议", llmEvaluation == null ? listOf() : llmEvaluation.suggestions());
        analysis.put("面试关注项", llmEvaluation == null ? listOf() : llmEvaluation.interviewerFocus());
        analysis.put("追问问题", llmEvaluation == null ? listOf() : llmEvaluation.interviewQuestions());
        analysis.put("推理说明", llmEvaluation == null ? "" : llmEvaluation.reasoning());
        analysis.put("错误信息", llmEvaluation == null ? "" : llmEvaluation.errorMessage());
        return analysis;
    }

    private int interviewPriorityLevelReadable(String label) {
        if ("高".equals(label)) {
            return 3;
        }
        if ("中".equals(label)) {
            return 2;
        }
        return 1;
    }

    private String normalizeRecommendationReadable(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        String value = raw.trim();
        if (value.contains("优先") && value.contains("面")) {
            return "优先约面";
        }
        if ((value.contains("建议") && value.contains("面")) || value.contains("建议约面")) {
            return "建议约面";
        }
        if (value.contains("备选")) {
            return "进入备选";
        }
        if (value.contains("不推进") || value.contains("淘汰") || value.contains("不建议")) {
            return "暂不推进";
        }
        return value;
    }

    private int recommendationLevelReadable(String recommendation) {
        String normalized = normalizeRecommendationReadable(recommendation);
        if ("优先约面".equals(normalized)) {
            return 4;
        }
        if ("建议约面".equals(normalized)) {
            return 3;
        }
        if ("进入备选".equals(normalized)) {
            return 2;
        }
        return 1;
    }

    private String recommendationFromLevelReadable(int level) {
        int safeLevel = Math.max(1, Math.min(level, 4));
        if (safeLevel == 4) {
            return "优先约面";
        }
        if (safeLevel == 3) {
            return "建议约面";
        }
        if (safeLevel == 2) {
            return "进入备选";
        }
        return "暂不推进";
    }

    private String getScoreLevelReadable(double score) {
        if (score >= 85) {
            return "优秀";
        }
        if (score >= 70) {
            return "良好";
        }
        if (score >= 50) {
            return "一般";
        }
        return "较弱";
    }

    private String formatScore(double score) {
        return String.format(Locale.ROOT, "%.2f", round(score));
    }

    private Map<String, Object> mapValue(Object value) {
        if (!(value instanceof Map<?, ?>)) {
            return new LinkedHashMap<String, Object>();
        }
        Map<?, ?> map = (Map<?, ?>) value;
        Map<String, Object> copied = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            copied.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return copied;
    }

    private void writeCsv(Path csvPath, List<Map<String, Object>> rows) throws IOException {
        CSVFormat csvFormat = CSVFormat.DEFAULT.builder().setHeader(CSV_HEADERS.toArray(new String[0])).build();
        try (BufferedWriter writer = Files.newBufferedWriter(csvPath, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
             CSVPrinter printer = new CSVPrinter(writer, csvFormat)) {
            for (Map<String, Object> row : rows) {
                List<Object> values = CSV_HEADERS.stream().map(header -> row.getOrDefault(header, "")).collect(Collectors.toList());
                printer.printRecord(values);
            }
        }
    }

    private void writeJson(Path jsonPath, Map<String, Object> details) throws IOException {
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(jsonPath.toFile(), details);
    }

    public String readJdTextFromFile(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8).trim();
    }

    private String generateStoredFileName(String originalFilename) {
        String displayName = normalizeOriginalFilename(originalFilename);
        String baseName = StringUtils.hasText(displayName) ? displayName : "resume.pdf";
        String cleanName = baseName.replaceAll("[^A-Za-z0-9\\u4e00-\\u9fff._-]", "_");
        int dotIndex = cleanName.lastIndexOf('.');
        String prefix = dotIndex > 0 ? cleanName.substring(0, dotIndex) : cleanName;
        String extension = dotIndex > 0 ? cleanName.substring(dotIndex) : ".pdf";
        return prefix + "_" + Integer.toHexString((prefix + System.nanoTime()).hashCode()) + extension;
    }

    public Path saveUploadedPdf(String originalFilename, byte[] bytes) throws IOException {
        Files.createDirectories(getResumeDir());
        String displayName = normalizeOriginalFilename(originalFilename);
        String baseName = StringUtils.hasText(displayName) ? displayName : "resume.pdf";
        String cleanName = baseName.replaceAll("[^A-Za-z0-9\\u4e00-\\u9fff._-]", "_");
        int dotIndex = cleanName.lastIndexOf('.');
        String prefix = dotIndex > 0 ? cleanName.substring(0, dotIndex) : cleanName;
        String extension = dotIndex > 0 ? cleanName.substring(dotIndex) : ".pdf";
        String fileName = prefix + "_" + Integer.toHexString((prefix + System.nanoTime()).hashCode()) + extension;
        Path target = getResumeDir().resolve(fileName);
        Files.write(target, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        Map<String, String> displayNameMap = loadDisplayNameMap(getResumeDir());
        displayNameMap.put(fileName, displayName);
        saveDisplayNameMap(getResumeDir(), displayNameMap);
        log.info(
                "已保存上传简历。displayName={}, storedName={}, sizeBytes={}, target={}",
                displayName,
                fileName,
                bytes == null ? 0 : bytes.length,
                target.toAbsolutePath()
        );
        return target;
    }

    @SafeVarargs
    private static <T> List<T> listOf(T... values) {
        return new ArrayList<T>(Arrays.asList(values));
    }

    @SafeVarargs
    private static <T> Set<T> setOf(T... values) {
        return new LinkedHashSet<T>(Arrays.asList(values));
    }

    private static <K, V> Map<K, V> linkedMapOf(Object... keyValues) {
        LinkedHashMap<K, V> map = new LinkedHashMap<K, V>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            @SuppressWarnings("unchecked")
            K key = (K) keyValues[i];
            @SuppressWarnings("unchecked")
            V value = (V) keyValues[i + 1];
            map.put(key, value);
        }
        return map;
    }

    private static Stream<String> textLines(String text) {
        if (text == null) {
            return Stream.empty();
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        return Arrays.stream(normalized.split("\n"));
    }

    private List<String> safeList(List<String> values) {
        return values == null ? listOf() : values;
    }

    private List<DimensionConfig> safeDimensions(List<DimensionConfig> values) {
        return values == null ? listOf() : values;
    }

    private List<String> mergeUnique(List<String> primary, List<String> secondary) {
        LinkedHashSet<String> merged = new LinkedHashSet<>();
        merged.addAll(primary == null ? listOf() : primary);
        merged.addAll(secondary == null ? listOf() : secondary);
        return new ArrayList<>(merged);
    }

    private String joinOrDefault(List<String> details, String fallback) {
        return details.isEmpty() ? fallback : String.join("；", details);
    }

    private String getScoreLevel(double score) {
        if (score >= 85) {
            return "优秀";
        }
        if (score >= 70) {
            return "良好";
        }
        if (score >= 50) {
            return "一般";
        }
        return "较弱";
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static final class HitResult {
        private final int count;
        private final List<String> matches;

        private HitResult(int count, List<String> matches) {
            this.count = count;
            this.matches = matches;
        }

        private int count() {
            return count;
        }

        private List<String> matches() {
            return matches;
        }
    }

    private static final class ScoreText {
        private final double score;
        private final String details;

        private ScoreText(double score, String details) {
            this.score = score;
            this.details = details;
        }

        private double score() {
            return score;
        }

        private String details() {
            return details;
        }
    }

    private static final class PdfTextBundle {
        private final String rawText;
        private final String normalizedText;

        private PdfTextBundle(String rawText, String normalizedText) {
            this.rawText = rawText;
            this.normalizedText = normalizedText;
        }

        private String rawText() {
            return rawText;
        }

        private String normalizedText() {
            return normalizedText;
        }
    }

    private static final class ContactInfo {
        private final String phone;
        private final String email;
        private final String linkedin;
        private final String github;

        private ContactInfo(String phone, String email, String linkedin, String github) {
            this.phone = phone;
            this.email = email;
            this.linkedin = linkedin;
            this.github = github;
        }

        private String phone() {
            return phone;
        }

        private String email() {
            return email;
        }

        private String linkedin() {
            return linkedin;
        }

        private String github() {
            return github;
        }
    }

    private static final class EducationProfile {
        private final String degree;
        private final String schoolName;
        private final String schoolLevel;

        private EducationProfile(String degree, String schoolName, String schoolLevel) {
            this.degree = degree;
            this.schoolName = schoolName;
            this.schoolLevel = schoolLevel;
        }

        private String degree() {
            return degree;
        }

        private String schoolName() {
            return schoolName;
        }

        private String schoolLevel() {
            return schoolLevel;
        }
    }

    private static final class ResumeSections {
        private final String education;
        private final String experience;
        private final String projects;
        private final String skills;
        private final String certifications;
        private final String achievements;

        private ResumeSections(String education, String experience, String projects, String skills, String certifications, String achievements) {
            this.education = education;
            this.experience = experience;
            this.projects = projects;
            this.skills = skills;
            this.certifications = certifications;
            this.achievements = achievements;
        }

        private String education() {
            return education;
        }

        private String experience() {
            return experience;
        }

        private String projects() {
            return projects;
        }

        private String skills() {
            return skills;
        }

        private String certifications() {
            return certifications;
        }

        private String achievements() {
            return achievements;
        }
    }

    private static final class MonthRange {
        private final int startMonthIndex;
        private final int endMonthIndex;

        private MonthRange(int startMonthIndex, int endMonthIndex) {
            this.startMonthIndex = startMonthIndex;
            this.endMonthIndex = endMonthIndex;
        }

        private int startMonthIndex() {
            return startMonthIndex;
        }

        private int endMonthIndex() {
            return endMonthIndex;
        }
    }

    private static final class ScreeningFacts {
        private final double experienceYears;
        private final int quantifiedHits;
        private final List<String> contacts;
        private final List<String> degreeHits;
        private final List<String> skillHits;
        private final HitResult jdHits;
        private final boolean yearRequirementMet;
        private final long coreSectionHits;

        private ScreeningFacts(double experienceYears, int quantifiedHits, List<String> contacts, List<String> degreeHits, List<String> skillHits, HitResult jdHits, boolean yearRequirementMet, long coreSectionHits) {
            this.experienceYears = experienceYears;
            this.quantifiedHits = quantifiedHits;
            this.contacts = contacts;
            this.degreeHits = degreeHits;
            this.skillHits = skillHits;
            this.jdHits = jdHits;
            this.yearRequirementMet = yearRequirementMet;
            this.coreSectionHits = coreSectionHits;
        }

        private double experienceYears() {
            return experienceYears;
        }

        private int quantifiedHits() {
            return quantifiedHits;
        }

        private List<String> contacts() {
            return contacts;
        }

        private List<String> degreeHits() {
            return degreeHits;
        }

        private List<String> skillHits() {
            return skillHits;
        }

        private HitResult jdHits() {
            return jdHits;
        }

        private boolean yearRequirementMet() {
            return yearRequirementMet;
        }

        private long coreSectionHits() {
            return coreSectionHits;
        }
    }

    private static final class ResumeScoreBundle {
        private final double totalScore;
        private final List<ScoreResult> results;
        private final LlmEvaluation llmEvaluation;
        private final Map<String, Object> summary;

        private ResumeScoreBundle(double totalScore, List<ScoreResult> results, LlmEvaluation llmEvaluation, Map<String, Object> summary) {
            this.totalScore = totalScore;
            this.results = results;
            this.llmEvaluation = llmEvaluation;
            this.summary = summary;
        }

        private double totalScore() {
            return totalScore;
        }

        private List<ScoreResult> results() {
            return results;
        }

        private LlmEvaluation llmEvaluation() {
            return llmEvaluation;
        }

        private Map<String, Object> summary() {
            return summary;
        }
    }
}
