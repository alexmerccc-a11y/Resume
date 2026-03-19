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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ResumeRecordService {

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
            item.setName(displayCandidateName(record.getCandidateName()));
            item.setEducationDegree(blankToDefault(record.getEducationDegree(), "未识别学历"));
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

        return new PageResult<ResumeListItemVO>(safePageNum, safePageSize, resultPage.getTotal(), resultPage.getPages(), list);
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
        ResumeRecordDO record = requireOwnedResume(interviewerId, resumeId);

        ResumeDetailVO detail = new ResumeDetailVO();
        detail.setResumeId(record.getId());
        detail.setName(displayCandidateName(record.getCandidateName()));
        detail.setEducationDegree(blankToDefault(record.getEducationDegree(), "未识别学历"));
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
        detail.setFitSummary(normalizeText(record.getFitSummary()));
        detail.setCandidateComment(normalizeText(record.getCandidateComment()));
        detail.setWorkYears(record.getWorkYears());
        detail.setEducationContent(defaultText(record.getEducationContent()));
        detail.setExperienceContent(defaultText(record.getExperienceContent()));
        detail.setProjectContent(defaultText(record.getProjectContent()));
        detail.setSkillsContent(defaultText(record.getSkillsContent()));
        detail.setCertificationsContent(defaultText(record.getCertificationsContent()));
        detail.setAchievementsContent(defaultText(record.getAchievementsContent()));
        detail.setCandidateSnapshot(readMap(record.getCandidateSnapshotJson()));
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
            item.setDimensionLabel(normalizeText(record.getDimensionLabel()));
            item.setWeight(record.getWeight());
            item.setScore(record.getScore());
            item.setDetails(normalizeText(record.getDetails()));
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
            } else {
                sanitized.put(key, value);
            }
        }
        return sanitized;
    }

    private String normalizeMapKey(String key) {
        if (!StringUtils.hasText(key)) {
            return key;
        }
        if (key.contains("妯")) {
            return "模型";
        }
        if (key.contains("璇")) {
            return "语义分";
        }
        if (key.contains("鎬荤粨")) {
            return "总结";
        }
        if (key.contains("椋庨櫓")) {
            return "风险";
        }
        if (key.contains("浼樺娍")) {
            return "优势";
        }
        if (key.contains("鎺ㄨ繘")) {
            return "推进建议";
        }
        if (key.contains("闈㈣瘯")) {
            return "面试关注项";
        }
        if (key.contains("寤鸿杩介棶")) {
            return "建议追问";
        }
        if (key.contains("閿欒")) {
            return "错误";
        }
        return key;
    }

    private List<String> sanitizeDisplayList(List<String> values) {
        List<String> sanitized = new ArrayList<String>();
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

    private String blankToDefault(String value, String defaultValue) {
        String normalized = normalizeText(value);
        return StringUtils.hasText(normalized) ? normalized : defaultValue;
    }

    private String normalizeRecommendationLabel(String value) {
        if (!StringUtils.hasText(value)) {
            return "暂不推进";
        }
        if (value.contains("优先")) {
            return "优先约面";
        }
        if (value.contains("建议") || value.contains("约面") || value.contains("面试")) {
            return "建议约面";
        }
        if (value.contains("备选")) {
            return "进入备选";
        }
        if (isCorruptedText(value)) {
            return "暂不推进";
        }
        return value;
    }

    private String normalizeRiskLevel(String value) {
        if (!StringUtils.hasText(value)) {
            return "--";
        }
        if (value.contains("高")) {
            return "高";
        }
        if (value.contains("中")) {
            return "中";
        }
        if (value.contains("低")) {
            return "低";
        }
        return isCorruptedText(value) ? "--" : value;
    }

    private String normalizeInterviewPriority(String value) {
        if (!StringUtils.hasText(value)) {
            return "--";
        }
        if (value.contains("高")) {
            return "高";
        }
        if (value.contains("中")) {
            return "中";
        }
        if (value.contains("低")) {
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
            return "当前简历信息完整、关键经历较清晰，建议优先安排完整面试，重点核验项目深度与业务结果。";
        }
        if ("建议约面".equals(normalizedRecommendation)) {
            return "当前简历已经具备进入面试的基础，建议安排面试进一步核验项目真实性、技术深度和岗位匹配度。";
        }
        if ("进入备选".equals(normalizedRecommendation)) {
            return "当前简历具备部分匹配信号，但亮点不够集中，建议放入备选池，结合岗位紧急度再决定是否推进。";
        }
        return "当前简历中的有效信号不足以支撑面试优先级，暂不建议投入完整面试时段。";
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
                || value.contains("鏈")
                || value.contains("鍒")
                || value.contains("绛")
                || value.contains("椋")
                || value.contains("璇")
                || value.contains("浼")
                || value.contains("闈");
    }
}
