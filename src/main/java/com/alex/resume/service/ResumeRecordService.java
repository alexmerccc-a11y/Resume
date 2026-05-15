package com.alex.resume.service;

import com.alex.resume.entity.ResumeDimensionScoreDO;
import com.alex.resume.entity.ResumeRecordDO;
import com.alex.resume.mapper.ResumeDimensionScoreMapper;
import com.alex.resume.mapper.ResumeRecordMapper;
import com.alex.resume.vo.PageResult;
import com.alex.resume.vo.ResumeDetailVO;
import com.alex.resume.vo.ResumeDimensionScoreVO;
import com.alex.resume.vo.ResumeListItemVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class ResumeRecordService {

    // Read/write service for persisted scoring results.
    // ResumeScoringService focuses on analysis; this class focuses on storage and view shaping.

    private final SchoolRankingService schoolRankingService;
    private final ResumeRecordMapper resumeRecordMapper;
    private final ResumeDimensionScoreMapper resumeDimensionScoreMapper;
    private final ObjectMapper objectMapper;

    public ResumeRecordService(
            SchoolRankingService schoolRankingService,
            ResumeRecordMapper resumeRecordMapper,
            ResumeDimensionScoreMapper resumeDimensionScoreMapper,
            ObjectMapper objectMapper
    ) {
        this.schoolRankingService = schoolRankingService;
        this.resumeRecordMapper = resumeRecordMapper;
        this.resumeDimensionScoreMapper = resumeDimensionScoreMapper;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public Long saveResume(ResumeRecordDO record, List<ResumeDimensionScoreDO> dimensionScores) {
        resumeRecordMapper.insert(record);
        Long resumeId = record.getId();

        if (dimensionScores != null && !dimensionScores.isEmpty()) {
            for (int index = 0; index < dimensionScores.size(); index++) {
                ResumeDimensionScoreDO item = dimensionScores.get(index);
                item.setResumeId(resumeId);
                item.setSortOrder(index + 1);
                resumeDimensionScoreMapper.insert(item);
            }
        }
        return resumeId;
    }

    public PageResult<ResumeListItemVO> queryResumePage(
            Long interviewerId,
            int pageNum,
            int pageSize,
            Long jdPresetId,
            LocalDate uploadDate
    ) {
        // List page query keeps the payload narrow on purpose.
        // Heavy JSON fields are only loaded in getResumeDetail.
        int safePageSize = pageSize <= 0 ? 10 : Math.min(pageSize, 100);
        int safePageNum = Math.max(pageNum, 1);

        LambdaQueryWrapper<ResumeRecordDO> wrapper = new LambdaQueryWrapper<ResumeRecordDO>()
                .eq(ResumeRecordDO::getInterviewerId, interviewerId)
                .eq(jdPresetId != null, ResumeRecordDO::getJdPresetId, jdPresetId)
                .select(
                        ResumeRecordDO::getId,
                        ResumeRecordDO::getDisplayFileName,
                        ResumeRecordDO::getStoredFileName,
                        ResumeRecordDO::getCandidateName,
                        ResumeRecordDO::getEducationDegree,
                        ResumeRecordDO::getSchoolName,
                        ResumeRecordDO::getSchoolLevel,
                        ResumeRecordDO::getPhone,
                        ResumeRecordDO::getEmail,
                        ResumeRecordDO::getJdPresetName,
                        ResumeRecordDO::getTotalScore,
                        ResumeRecordDO::getScreeningConclusion,
                        ResumeRecordDO::getRiskLevel,
                        ResumeRecordDO::getWorkYears,
                        ResumeRecordDO::getUploadedAt,
                        ResumeRecordDO::getCreatedAt
                )
                .orderByDesc(ResumeRecordDO::getUploadedAt)
                .orderByDesc(ResumeRecordDO::getTotalScore)
                .orderByDesc(ResumeRecordDO::getId);

        if (uploadDate != null) {
            LocalDateTime start = uploadDate.atStartOfDay();
            LocalDateTime end = uploadDate.plusDays(1).atStartOfDay();
            wrapper.ge(ResumeRecordDO::getUploadedAt, start).lt(ResumeRecordDO::getUploadedAt, end);
        }

        Page<ResumeRecordDO> page = new Page<ResumeRecordDO>(safePageNum, safePageSize);
        Page<ResumeRecordDO> resultPage = resumeRecordMapper.selectPage(page, wrapper);

        List<ResumeListItemVO> list = new ArrayList<ResumeListItemVO>();
        for (ResumeRecordDO record : resultPage.getRecords()) {
            ResumeListItemVO item = new ResumeListItemVO();
            item.setResumeId(record.getId());
            item.setDisplayFileName(displayFileName(record));
            item.setName(resolveDisplayCandidateName(record.getCandidateName(), displayFileName(record)));
            item.setEducationDegree(resolveDisplayEducationDegree(record));
            item.setSchoolName(blankToDefault(record.getSchoolName(), "未识别学校"));
            item.setSchoolLevel(blankToDefault(record.getSchoolLevel(), "普通院校"));
            item.setSchoolRank(schoolRankingService.findRank(record.getSchoolName()));
            item.setPhone(record.getPhone());
            item.setEmail(record.getEmail());
            item.setJdPresetName(blankToDefault(record.getJdPresetName(), "未绑定岗位JD"));
            item.setTotalScore(record.getTotalScore());
            item.setScreeningConclusion(normalizeRecommendationLabel(record.getScreeningConclusion()));
            item.setRiskLevel(normalizeRiskLevel(record.getRiskLevel()));
            item.setWorkYears(record.getWorkYears());
            item.setUploadedAt(record.getUploadedAt() == null ? record.getCreatedAt() : record.getUploadedAt());
            list.add(item);
        }

        return new PageResult<ResumeListItemVO>(
                safePageNum,
                safePageSize,
                resultPage.getTotal(),
                resultPage.getPages(),
                list
        );
    }

    @Transactional
    public void deleteResume(Long interviewerId, Long resumeId) {
        ResumeRecordDO record = requireOwnedResume(interviewerId, resumeId);
        resumeRecordMapper.deleteById(record.getId());
    }

    @Transactional
    public long deleteResumesBelowScore(
            Long interviewerId,
            Double scoreThreshold,
            Long jdPresetId,
            LocalDate uploadDate
    ) {
        if (scoreThreshold == null) {
            throw new IllegalArgumentException("批量删除时必须提供分数阈值。");
        }

        LambdaQueryWrapper<ResumeRecordDO> wrapper = new LambdaQueryWrapper<ResumeRecordDO>()
                .eq(ResumeRecordDO::getInterviewerId, interviewerId)
                .lt(ResumeRecordDO::getTotalScore, scoreThreshold)
                .eq(jdPresetId != null, ResumeRecordDO::getJdPresetId, jdPresetId);

        if (uploadDate != null) {
            LocalDateTime start = uploadDate.atStartOfDay();
            LocalDateTime end = uploadDate.plusDays(1).atStartOfDay();
            wrapper.ge(ResumeRecordDO::getUploadedAt, start).lt(ResumeRecordDO::getUploadedAt, end);
        }

        return resumeRecordMapper.delete(wrapper);
    }

    public ResumeDetailVO getResumeDetail(Long interviewerId, Long resumeId) {
        // Detail query expands the stored JSON fragments into the shape the detail page expects.
        ResumeRecordDO record = requireOwnedResume(interviewerId, resumeId);

        ResumeDetailVO detail = new ResumeDetailVO();
        detail.setResumeId(record.getId());
        detail.setName(resolveDisplayCandidateName(record.getCandidateName(), displayFileName(record)));
        detail.setEducationDegree(resolveDisplayEducationDegree(record));
        detail.setSchoolName(blankToDefault(record.getSchoolName(), "未识别学校"));
        detail.setSchoolLevel(blankToDefault(record.getSchoolLevel(), "普通院校"));
        detail.setSchoolRank(schoolRankingService.findRank(record.getSchoolName()));
        detail.setPhone(record.getPhone());
        detail.setEmail(record.getEmail());
        detail.setLinkedin(record.getLinkedin());
        detail.setGithub(record.getGithub());
        detail.setDisplayFileName(displayFileName(record));
        detail.setJdPresetName(blankToDefault(record.getJdPresetName(), "未绑定岗位JD"));
        detail.setUploadedAt(record.getUploadedAt() == null ? record.getCreatedAt() : record.getUploadedAt());
        detail.setTotalScore(record.getTotalScore());
        detail.setScreeningConclusion(normalizeRecommendationLabel(record.getScreeningConclusion()));
        detail.setRiskLevel(normalizeRiskLevel(record.getRiskLevel()));
        detail.setInterviewPriority(normalizeInterviewPriority(record.getInterviewPriority()));
        detail.setOverallLevel(normalizeOverallLevel(record.getOverallLevel()));
        detail.setOverallEvaluation(normalizeOverallEvaluation(record.getOverallEvaluation(), record.getScreeningConclusion()));
        detail.setFitSummary(defaultText(record.getFitSummary()));
        detail.setCandidateComment(defaultText(record.getCandidateComment()));
        detail.setWorkYears(record.getWorkYears());
        detail.setEducationContent(defaultText(record.getEducationContent()));
        detail.setExperienceContent(defaultText(record.getExperienceContent()));
        detail.setProjectContent(defaultText(record.getProjectContent()));
        detail.setSkillsContent(defaultText(record.getSkillsContent()));
        detail.setCertificationsContent(defaultText(record.getCertificationsContent()));
        detail.setAchievementsContent(defaultText(record.getAchievementsContent()));
        detail.setCandidateSnapshot(sanitizeMap(readMap(record.getCandidateSnapshotJson())));
        detail.setHardRequirementChecks(readMapList(record.getHardRequirementChecksJson()));
        detail.setHighlights(sanitizeDisplayList(readStringList(record.getHighlightsJson())));
        detail.setRiskPoints(sanitizeDisplayList(readStringList(record.getRiskPointsJson())));
        detail.setInterviewFocus(sanitizeDisplayList(readStringList(record.getInterviewFocusJson())));
        detail.setInterviewQuestions(sanitizeDisplayList(readStringList(record.getInterviewQuestionsJson())));
        detail.setNextSteps(sanitizeDisplayList(readStringList(record.getNextStepsJson())));
        detail.setLlmAnalysis(sanitizeMap(readMap(record.getLlmAnalysisJson())));
        detail.setDimensionScores(buildDimensionScores(resumeId));
        return detail;
    }

    private ResumeRecordDO requireOwnedResume(Long interviewerId, Long resumeId) {
        ResumeRecordDO record = resumeRecordMapper.selectOne(
                new LambdaQueryWrapper<ResumeRecordDO>()
                        .eq(ResumeRecordDO::getId, resumeId)
                        .eq(ResumeRecordDO::getInterviewerId, interviewerId)
                        .last("LIMIT 1")
        );
        if (record == null) {
            throw new IllegalArgumentException("未找到对应的简历记录，resumeId=" + resumeId);
        }
        return record;
    }

    private String resolveDisplayEducationDegree(ResumeRecordDO record) {
        if (record == null) {
            return "未识别学历";
        }
        if (StringUtils.hasText(record.getEducationDegree())) {
            return record.getEducationDegree();
        }
        if (StringUtils.hasText(record.getSchoolName())) {
            return "学士";
        }
        return "未识别学历";
    }

    private List<ResumeDimensionScoreVO> buildDimensionScores(Long resumeId) {
        List<ResumeDimensionScoreDO> records = resumeDimensionScoreMapper.selectList(
                new LambdaQueryWrapper<ResumeDimensionScoreDO>()
                        .eq(ResumeDimensionScoreDO::getResumeId, resumeId)
                        .orderByAsc(ResumeDimensionScoreDO::getSortOrder)
                        .orderByAsc(ResumeDimensionScoreDO::getId)
        );

        List<ResumeDimensionScoreVO> result = new ArrayList<ResumeDimensionScoreVO>();
        for (ResumeDimensionScoreDO record : records) {
            ResumeDimensionScoreVO item = new ResumeDimensionScoreVO();
            item.setDimensionKey(record.getDimensionKey());
            item.setDimensionLabel(defaultText(record.getDimensionLabel()));
            item.setWeight(record.getWeight());
            item.setScore(record.getScore());
            item.setDetails(defaultText(record.getDetails()));
            result.add(item);
        }
        return result;
    }

    private Map<String, Object> readMap(String json) {
        if (!StringUtils.hasText(json)) {
            return new LinkedHashMap<String, Object>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (IOException ex) {
            throw new IllegalStateException("解析简历详情 JSON 失败", ex);
        }
    }

    private List<Map<String, Object>> readMapList(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<Map<String, Object>>();
        }
        try {
            List<LinkedHashMap<String, Object>> items = objectMapper.readValue(
                    json,
                    new TypeReference<List<LinkedHashMap<String, Object>>>() {
                    }
            );
            return new ArrayList<Map<String, Object>>(items);
        } catch (IOException ex) {
            throw new IllegalStateException("解析简历列表 JSON 失败", ex);
        }
    }

    private List<String> readStringList(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<String>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
        } catch (IOException ex) {
            throw new IllegalStateException("解析简历字符串列表失败", ex);
        }
    }

    private Map<String, Object> sanitizeMap(Map<String, Object> source) {
        Map<String, Object> sanitized = new LinkedHashMap<String, Object>();
        if (source == null) {
            return sanitized;
        }
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            String key = normalizeMapKey(entry.getKey());
            Object value = entry.getValue();
            if (value instanceof String) {
                String normalized = normalizeText((String) value);
                if (StringUtils.hasText(normalized)) {
                    sanitized.put(key, normalized);
                }
            } else if (value instanceof List<?>) {
                List<String> list = new ArrayList<String>();
                for (Object item : (List<?>) value) {
                    if (item instanceof String) {
                        String normalized = normalizeText((String) item);
                        if (StringUtils.hasText(normalized)) {
                            list.add(normalized);
                        }
                    }
                }
                sanitized.put(key, list);
            } else if (value != null) {
                sanitized.put(key, value);
            }
        }
        return sanitized;
    }

    private String normalizeMapKey(String key) {
        if (!StringUtils.hasText(key)) {
            return key;
        }
        String normalized = key.trim();
        if ("model".equalsIgnoreCase(normalized)) {
            return "模型";
        }
        if ("semanticScore".equalsIgnoreCase(normalized) || "semantic_score".equalsIgnoreCase(normalized)) {
            return "语义分";
        }
        if ("summary".equalsIgnoreCase(normalized)) {
            return "总结";
        }
        if ("fitSummary".equalsIgnoreCase(normalized) || "fit_summary".equalsIgnoreCase(normalized)) {
            return "岗位匹配总结";
        }
        if ("strengths".equalsIgnoreCase(normalized)) {
            return "优势";
        }
        if ("risks".equalsIgnoreCase(normalized) || "risk".equalsIgnoreCase(normalized)) {
            return "风险";
        }
        if ("suggestions".equalsIgnoreCase(normalized)) {
            return "建议";
        }
        if ("interviewerFocus".equalsIgnoreCase(normalized) || "interviewer_focus".equalsIgnoreCase(normalized)) {
            return "面试关注项";
        }
        if ("interviewQuestions".equalsIgnoreCase(normalized) || "interview_questions".equalsIgnoreCase(normalized)) {
            return "追问问题";
        }
        if ("error".equalsIgnoreCase(normalized) || "errorMessage".equalsIgnoreCase(normalized)) {
            return "错误";
        }
        return normalized;
    }

    private List<String> sanitizeDisplayList(List<String> values) {
        List<String> sanitized = new ArrayList<String>();
        if (values == null) {
            return sanitized;
        }
        for (String value : values) {
            String normalized = normalizeText(value);
            if (StringUtils.hasText(normalized)) {
                sanitized.add(normalized);
            }
        }
        return sanitized;
    }

    private String defaultText(String value) {
        String normalized = normalizeText(value);
        return StringUtils.hasText(normalized) ? normalized : "未识别到相关内容";
    }

    private String displayFileName(ResumeRecordDO record) {
        if (record == null) {
            return "未命名简历";
        }
        if (StringUtils.hasText(record.getDisplayFileName())) {
            return record.getDisplayFileName();
        }
        if (StringUtils.hasText(record.getStoredFileName())) {
            return record.getStoredFileName();
        }
        return "未命名简历";
    }

    private String displayCandidateName(String candidateName) {
        String normalized = normalizeText(candidateName);
        return StringUtils.hasText(normalized) ? normalized : "未识别姓名";
    }

    private String displayCandidateNameSafe(String candidateName) {
        String normalized = normalizeText(candidateName);
        if (!StringUtils.hasText(normalized)) {
            return "未识别姓名";
        }
        normalized = normalized
                .replaceFirst("^(?i)name\\s*[:：]?\\s*", "")
                .replaceFirst("^姓名\\s*[:：]?\\s*", "")
                .trim();
        if (normalized.matches(".*(信息|意向|薪资|地址|企业|学院|大学|学校|专业|岗位|简历|求职|面议)$")) {
            return "未识别姓名";
        }
        if (!normalized.matches("[A-Za-z\\u4e00-\\u9fff·\\s]{2,20}")) {
            return "未识别姓名";
        }
        if (normalized.replace(" ", "").matches("[\\u4e00-\\u9fff·]{5,}")) {
            return "未识别姓名";
        }
        return normalized;
    }

    private String displayCandidateNameSafe(String candidateName, String displayFileName) {
        String resolved = displayCandidateNameSafe(candidateName);
        if (!"未识别姓名".equals(resolved)) {
            return resolved;
        }
        return inferCandidateNameFromFileName(displayFileName);
    }

    private String inferCandidateNameFromFileName(String displayFileName) {
        if (!StringUtils.hasText(displayFileName)) {
            return "未识别姓名";
        }
        String name = displayFileName;
        int dotIndex = name.lastIndexOf('.');
        if (dotIndex > 0) {
            name = name.substring(0, dotIndex);
        }
        name = name.replaceAll("^【[^】]{1,80}】", "")
                .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*年\\b", "")
                .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*years?\\b", "")
                .replaceAll("[_\\-]+", " ")
                .trim();
        if (!StringUtils.hasText(name)) {
            return "未识别姓名";
        }
        if (!name.matches("[A-Za-z\\u4e00-\\u9fff·\\s]{2,20}")) {
            return "未识别姓名";
        }
        if (name.replace(" ", "").matches("[\\u4e00-\\u9fff·]{5,}")) {
            return "未识别姓名";
        }
        return name;
    }

    private String resolveDisplayCandidateName(String candidateName, String displayFileName) {
        String normalized = sanitizeReadableCandidateName(candidateName);
        if (isObviousNameNoise(normalized)) {
            normalized = "";
        }
        if (looksLikeReadableCandidateName(normalized)) {
            return normalized;
        }
        String inferred = inferReadableCandidateNameFromFileName(displayFileName);
        if (isObviousNameNoise(inferred)) {
            inferred = "";
        }
        if (looksLikeReadableCandidateName(inferred)) {
            return inferred;
        }
        return "\u672a\u8bc6\u522b\u59d3\u540d";
    }

    private boolean isObviousNameNoise(String candidateName) {
        if (!StringUtils.hasText(candidateName)) {
            return false;
        }
        String compact = candidateName.replace(" ", "");
        return "\u5e74\u9f84".equals(compact)
                || "\u81ea\u6211\u8bc4\u4ef7".equals(compact)
                || compact.matches(".*(\u7701|\u5e02|\u533a|\u53bf|\u5dde|\u65d7|\u76df)$")
                || compact.matches(".*(\u7c4d\u8d2f|\u5c45\u4f4f\u5730|\u6240\u5728\u5730|\u73b0\u5c45\u5730)");
    }

    private String inferReadableCandidateNameFromFileName(String displayFileName) {
        if (!StringUtils.hasText(displayFileName)) {
            return "";
        }
        String name = displayFileName;
        int dotIndex = name.lastIndexOf('.');
        if (dotIndex > 0) {
            name = name.substring(0, dotIndex);
        }
        return sanitizeReadableCandidateName(
                name.replaceAll("^\\s*[【\\[].{1,80}?[】\\]]\\s*", "")
                        .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*\u5e74\\b", "")
                        .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*years?\\b", "")
                        .replaceAll("(?i)resume|cv|version|final", "")
                        .replaceAll("[_\\-]+", " ")
                        .trim()
        );
    }

    private String sanitizeReadableCandidateName(String candidateName) {
        String normalized = normalizeText(candidateName);
        if (!StringUtils.hasText(normalized)) {
            return "";
        }
        return normalized
                .replaceFirst("^(?i)name\\s*[:\uFF1A]?\\s*", "")
                .replaceFirst("^\u59d3\u540d\\s*[:\uFF1A]?\\s*", "")
                .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*\u5e74(?:\u4ee5\u5185|\u4ee5\u4e0a)?\\b", "")
                .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*\u4e2a\\u6708(?:\u4ee5\u5185|\u4ee5\u4e0a)?\\b", "")
                .replaceAll("\\b\\d+(?:\\.\\d+)?\\s*years?\\s*(?:or\\s*above|or\\s*below|\\+)?\\b", "")
                .replaceAll("[/\\\\|]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private boolean looksLikeReadableCandidateName(String candidateName) {
        if (!StringUtils.hasText(candidateName)) {
            return false;
        }
        String compact = candidateName.replace(" ", "");
        if (!candidateName.matches("[A-Za-z\\u4e00-\\u9fff\\u00b7\\s]{2,20}")) {
            return false;
        }
        if (compact.toLowerCase(Locale.ROOT).matches("[a-z]{1,3}")) {
            return false;
        }
        if (compact.matches(".*(\u6027\u522b|\u6c11\u65cf|\u6c49\u65cf|\u7537|\u5973|\u515a\u5458|\u56e2\u5458)$")) {
            return false;
        }
        if (compact.matches(".*(性别|民族|汉族|男|女|党员|团员)$")) {
            return false;
        }
        if (compact.matches("[\\u4e00-\\u9fff\\u00b7]{5,}")) {
            return false;
        }
        if (compact.matches(".*(\u4fe1\u606f|\u610f\u5411|\u85aa\u8d44|\u5730\u5740|\u4f01\u4e1a|\u5b66\u9662|\u5927\u5b66|\u5b66\u6821|\u4e13\u4e1a|\u5c97\u4f4d|\u7b80\u5386|\u6c42\u804c|\u9762\u8bae)$")) {
            return false;
        }
        if (compact.matches("(\u4e2a\u4eba\u6280\u80fd|\u6280\u80fd\u7279\u957f|\u8d44\u683c\u8bc1\u4e66|\u4ed3\u5e93|\u6838\u5fc3\u804c\u8d23|\u9879\u76ee\u4e00|\u9879\u76ee\u4e8c|\u9879\u76ee\u4e09)")) {
            return false;
        }
        return !compact.matches("(\u57fa\u672c\u4fe1\u606f|\u6c42\u804c\u610f\u5411|\u671f\u671b\u85aa\u8d44|\u5730\u5740|\u5bf9\u63a5\u4f01\u4e1a|\u8d44\u683c\u8bc1\u4e66|\u6280\u80fd\u7279\u957f|\u804c\u4e1a\u6280\u80fd|\u4e2a\u4eba\u4fe1\u606f|\u6559\u80b2\u80cc\u666f|\u5de5\u4f5c\u7ecf\u5386|\u9879\u76ee\u7ecf\u5386|\u6027\u522b|\u6c11\u65cf|\u6c49\u65cf|\u6838\u5fc3\u804c\u8d23|\u9879\u76ee\u4e00|\u9879\u76ee\u4e8c|\u9879\u76ee\u4e09)");
    }

    private String blankToDefault(String value, String defaultValue) {
        String normalized = normalizeText(value);
        return StringUtils.hasText(normalized) ? normalized : defaultValue;
    }

    private String normalizeRecommendationLabel(String value) {
        if (!StringUtils.hasText(value)) {
            return "暂不推进";
        }
        String lower = value.toLowerCase();
        if (lower.contains("priority_interview") || lower.contains("priority interview") || value.contains("优先")) {
            return "优先约面";
        }
        if (lower.contains("recommend_interview") || lower.contains("recommend interview")
                || value.contains("建议") || value.contains("约面") || value.contains("面试")) {
            return "建议约面";
        }
        if (lower.contains("backup") || value.contains("备选")) {
            return "进入备选";
        }
        if (lower.contains("do_not_proceed") || lower.contains("do not proceed") || value.contains("暂不")) {
            return "暂不推进";
        }
        return isCorruptedText(value) ? "暂不推进" : value;
    }

    private String normalizeRiskLevel(String value) {
        if (!StringUtils.hasText(value)) {
            return "--";
        }
        String lower = value.toLowerCase();
        if ("high".equals(lower) || value.contains("高")) {
            return "高";
        }
        if ("medium".equals(lower) || "mid".equals(lower) || value.contains("中")) {
            return "中";
        }
        if ("low".equals(lower) || value.contains("低")) {
            return "低";
        }
        return isCorruptedText(value) ? "--" : value;
    }

    private String normalizeInterviewPriority(String value) {
        if (!StringUtils.hasText(value)) {
            return "--";
        }
        String lower = value.toLowerCase();
        if ("high".equals(lower) || value.contains("高")) {
            return "高";
        }
        if ("medium".equals(lower) || "mid".equals(lower) || value.contains("中")) {
            return "中";
        }
        if ("low".equals(lower) || value.contains("低")) {
            return "低";
        }
        return isCorruptedText(value) ? "--" : value;
    }

    private String normalizeOverallLevel(String value) {
        if (!StringUtils.hasText(value)) {
            return "--";
        }
        if (value.contains("优秀")) {
            return "优秀";
        }
        if (value.contains("良好")) {
            return "良好";
        }
        if (value.contains("中等")) {
            return "中等";
        }
        if (value.contains("待提升")) {
            return "待提升";
        }
        return isCorruptedText(value) ? "--" : value;
    }

    private String normalizeOverallEvaluation(String value, String recommendation) {
        String normalized = normalizeText(value);
        if (StringUtils.hasText(normalized)) {
            return normalized;
        }
        String normalizedRecommendation = normalizeRecommendationLabel(recommendation);
        if ("优先约面".equals(normalizedRecommendation)) {
            return "当前简历信息较完整，经历和岗位匹配度较高，建议优先安排完整面试。";
        }
        if ("建议约面".equals(normalizedRecommendation)) {
            return "当前简历具备进入面试的基础，建议通过面试进一步核验项目深度和岗位匹配度。";
        }
        if ("进入备选".equals(normalizedRecommendation)) {
            return "当前简历具备部分匹配信号，但亮点不够集中，建议先放入备选池。";
        }
        return "当前简历中的有效信息不足以支撑面试优先级，建议暂不推进。";
    }

    private String normalizeText(String value) {
        if (!StringUtils.hasText(value) || isCorruptedText(value)) {
            return "";
        }
        return value.trim();
    }

    private boolean isCorruptedText(String value) {
        if (!StringUtils.hasText(value)) {
            return false;
        }
        return value.contains("???")
                || value.contains("�")
                || value.contains("鏈")
                || value.contains("浼樺")
                || value.contains("寤鸿")
                || value.contains("鏆備")
                || value.contains("楂?")
                || value.contains("涓?")
                || value.contains("浣?");
    }
}
