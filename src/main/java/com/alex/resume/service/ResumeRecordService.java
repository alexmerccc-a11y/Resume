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

        Page<ResumeRecordDO> page = new Page<>(safePageNum, safePageSize);
        Page<ResumeRecordDO> resultPage = resumeRecordMapper.selectPage(page, wrapper);

        List<ResumeListItemVO> list = new ArrayList<>();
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
            item.setJdPresetName(blankToDefault(record.getJdPresetName(), "未绑定岗位 JD"));
            item.setTotalScore(record.getTotalScore());
            item.setScreeningConclusion(record.getScreeningConclusion());
            item.setRiskLevel(record.getRiskLevel());
            item.setWorkYears(record.getWorkYears());
            item.setUploadedAt(record.getUploadedAt() == null ? record.getCreatedAt() : record.getUploadedAt());
            list.add(item);
        }

        return new PageResult<>(safePageNum, safePageSize, resultPage.getTotal(), resultPage.getPages(), list);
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
        detail.setJdPresetName(blankToDefault(record.getJdPresetName(), "未绑定岗位 JD"));
        detail.setUploadedAt(record.getUploadedAt() == null ? record.getCreatedAt() : record.getUploadedAt());
        detail.setTotalScore(record.getTotalScore());
        detail.setScreeningConclusion(record.getScreeningConclusion());
        detail.setRiskLevel(record.getRiskLevel());
        detail.setInterviewPriority(record.getInterviewPriority());
        detail.setOverallLevel(record.getOverallLevel());
        detail.setOverallEvaluation(record.getOverallEvaluation());
        detail.setFitSummary(record.getFitSummary());
        detail.setCandidateComment(record.getCandidateComment());
        detail.setWorkYears(record.getWorkYears());
        detail.setEducationContent(defaultText(record.getEducationContent()));
        detail.setExperienceContent(defaultText(record.getExperienceContent()));
        detail.setProjectContent(defaultText(record.getProjectContent()));
        detail.setSkillsContent(defaultText(record.getSkillsContent()));
        detail.setCertificationsContent(defaultText(record.getCertificationsContent()));
        detail.setAchievementsContent(defaultText(record.getAchievementsContent()));
        detail.setCandidateSnapshot(readMap(record.getCandidateSnapshotJson()));
        detail.setHardRequirementChecks(readMapList(record.getHardRequirementChecksJson()));
        detail.setHighlights(readStringList(record.getHighlightsJson()));
        detail.setRiskPoints(readStringList(record.getRiskPointsJson()));
        detail.setInterviewFocus(readStringList(record.getInterviewFocusJson()));
        detail.setInterviewQuestions(readStringList(record.getInterviewQuestionsJson()));
        detail.setNextSteps(readStringList(record.getNextStepsJson()));
        detail.setLlmAnalysis(readMap(record.getLlmAnalysisJson()));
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

        List<ResumeDimensionScoreVO> result = new ArrayList<>();
        for (ResumeDimensionScoreDO record : records) {
            ResumeDimensionScoreVO item = new ResumeDimensionScoreVO();
            item.setDimensionKey(record.getDimensionKey());
            item.setDimensionLabel(record.getDimensionLabel());
            item.setWeight(record.getWeight());
            item.setScore(record.getScore());
            item.setDetails(record.getDetails());
            result.add(item);
        }
        return result;
    }

    private Map<String, Object> readMap(String json) {
        if (!StringUtils.hasText(json)) {
            return Map.of();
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
            return List.of();
        }
        try {
            List<LinkedHashMap<String, Object>> items = objectMapper.readValue(
                    json,
                    new TypeReference<List<LinkedHashMap<String, Object>>>() {
                    }
            );
            return new ArrayList<>(items);
        } catch (IOException ex) {
            throw new IllegalStateException("解析简历列表 JSON 失败", ex);
        }
    }

    private List<String> readStringList(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
        } catch (IOException ex) {
            throw new IllegalStateException("解析简历字符串列表失败", ex);
        }
    }

    private String defaultText(String value) {
        return StringUtils.hasText(value) ? value : "未识别到相关内容";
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
        return StringUtils.hasText(candidateName) ? candidateName : "未识别姓名";
    }

    private String blankToDefault(String value, String defaultValue) {
        return StringUtils.hasText(value) ? value : defaultValue;
    }
}
