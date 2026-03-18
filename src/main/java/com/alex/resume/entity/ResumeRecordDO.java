package com.alex.resume.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("resume_record")
public class ResumeRecordDO {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long interviewerId;
    private Long jdPresetId;
    private String jdPresetName;
    private String storedFileName;
    private String displayFileName;
    private String candidateName;
    private String educationDegree;
    private String schoolName;
    private String schoolLevel;
    private String phone;
    private String email;
    private String linkedin;
    private String github;
    private Double totalScore;
    private String screeningConclusion;
    private String riskLevel;
    private String interviewPriority;
    private String overallLevel;
    private String overallEvaluation;
    private String fitSummary;
    private String candidateComment;
    private Double workYears;
    private String educationContent;
    private String experienceContent;
    private String projectContent;
    private String skillsContent;
    private String certificationsContent;
    private String achievementsContent;
    private String candidateSnapshotJson;
    private String hardRequirementChecksJson;
    private String highlightsJson;
    private String riskPointsJson;
    private String interviewFocusJson;
    private String interviewQuestionsJson;
    private String nextStepsJson;
    private String llmAnalysisJson;
    private String jdText;
    private String rawText;
    private String normalizedText;
    private LocalDateTime uploadedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getInterviewerId() {
        return interviewerId;
    }

    public void setInterviewerId(Long interviewerId) {
        this.interviewerId = interviewerId;
    }

    public Long getJdPresetId() {
        return jdPresetId;
    }

    public void setJdPresetId(Long jdPresetId) {
        this.jdPresetId = jdPresetId;
    }

    public String getJdPresetName() {
        return jdPresetName;
    }

    public void setJdPresetName(String jdPresetName) {
        this.jdPresetName = jdPresetName;
    }

    public String getStoredFileName() {
        return storedFileName;
    }

    public void setStoredFileName(String storedFileName) {
        this.storedFileName = storedFileName;
    }

    public String getDisplayFileName() {
        return displayFileName;
    }

    public void setDisplayFileName(String displayFileName) {
        this.displayFileName = displayFileName;
    }

    public String getCandidateName() {
        return candidateName;
    }

    public void setCandidateName(String candidateName) {
        this.candidateName = candidateName;
    }

    public String getEducationDegree() {
        return educationDegree;
    }

    public void setEducationDegree(String educationDegree) {
        this.educationDegree = educationDegree;
    }

    public String getSchoolName() {
        return schoolName;
    }

    public void setSchoolName(String schoolName) {
        this.schoolName = schoolName;
    }

    public String getSchoolLevel() {
        return schoolLevel;
    }

    public void setSchoolLevel(String schoolLevel) {
        this.schoolLevel = schoolLevel;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getLinkedin() {
        return linkedin;
    }

    public void setLinkedin(String linkedin) {
        this.linkedin = linkedin;
    }

    public String getGithub() {
        return github;
    }

    public void setGithub(String github) {
        this.github = github;
    }

    public Double getTotalScore() {
        return totalScore;
    }

    public void setTotalScore(Double totalScore) {
        this.totalScore = totalScore;
    }

    public String getScreeningConclusion() {
        return screeningConclusion;
    }

    public void setScreeningConclusion(String screeningConclusion) {
        this.screeningConclusion = screeningConclusion;
    }

    public String getRiskLevel() {
        return riskLevel;
    }

    public void setRiskLevel(String riskLevel) {
        this.riskLevel = riskLevel;
    }

    public String getInterviewPriority() {
        return interviewPriority;
    }

    public void setInterviewPriority(String interviewPriority) {
        this.interviewPriority = interviewPriority;
    }

    public String getOverallLevel() {
        return overallLevel;
    }

    public void setOverallLevel(String overallLevel) {
        this.overallLevel = overallLevel;
    }

    public String getOverallEvaluation() {
        return overallEvaluation;
    }

    public void setOverallEvaluation(String overallEvaluation) {
        this.overallEvaluation = overallEvaluation;
    }

    public String getFitSummary() {
        return fitSummary;
    }

    public void setFitSummary(String fitSummary) {
        this.fitSummary = fitSummary;
    }

    public String getCandidateComment() {
        return candidateComment;
    }

    public void setCandidateComment(String candidateComment) {
        this.candidateComment = candidateComment;
    }

    public Double getWorkYears() {
        return workYears;
    }

    public void setWorkYears(Double workYears) {
        this.workYears = workYears;
    }

    public String getEducationContent() {
        return educationContent;
    }

    public void setEducationContent(String educationContent) {
        this.educationContent = educationContent;
    }

    public String getExperienceContent() {
        return experienceContent;
    }

    public void setExperienceContent(String experienceContent) {
        this.experienceContent = experienceContent;
    }

    public String getProjectContent() {
        return projectContent;
    }

    public void setProjectContent(String projectContent) {
        this.projectContent = projectContent;
    }

    public String getSkillsContent() {
        return skillsContent;
    }

    public void setSkillsContent(String skillsContent) {
        this.skillsContent = skillsContent;
    }

    public String getCertificationsContent() {
        return certificationsContent;
    }

    public void setCertificationsContent(String certificationsContent) {
        this.certificationsContent = certificationsContent;
    }

    public String getAchievementsContent() {
        return achievementsContent;
    }

    public void setAchievementsContent(String achievementsContent) {
        this.achievementsContent = achievementsContent;
    }

    public String getCandidateSnapshotJson() {
        return candidateSnapshotJson;
    }

    public void setCandidateSnapshotJson(String candidateSnapshotJson) {
        this.candidateSnapshotJson = candidateSnapshotJson;
    }

    public String getHardRequirementChecksJson() {
        return hardRequirementChecksJson;
    }

    public void setHardRequirementChecksJson(String hardRequirementChecksJson) {
        this.hardRequirementChecksJson = hardRequirementChecksJson;
    }

    public String getHighlightsJson() {
        return highlightsJson;
    }

    public void setHighlightsJson(String highlightsJson) {
        this.highlightsJson = highlightsJson;
    }

    public String getRiskPointsJson() {
        return riskPointsJson;
    }

    public void setRiskPointsJson(String riskPointsJson) {
        this.riskPointsJson = riskPointsJson;
    }

    public String getInterviewFocusJson() {
        return interviewFocusJson;
    }

    public void setInterviewFocusJson(String interviewFocusJson) {
        this.interviewFocusJson = interviewFocusJson;
    }

    public String getInterviewQuestionsJson() {
        return interviewQuestionsJson;
    }

    public void setInterviewQuestionsJson(String interviewQuestionsJson) {
        this.interviewQuestionsJson = interviewQuestionsJson;
    }

    public String getNextStepsJson() {
        return nextStepsJson;
    }

    public void setNextStepsJson(String nextStepsJson) {
        this.nextStepsJson = nextStepsJson;
    }

    public String getLlmAnalysisJson() {
        return llmAnalysisJson;
    }

    public void setLlmAnalysisJson(String llmAnalysisJson) {
        this.llmAnalysisJson = llmAnalysisJson;
    }

    public String getJdText() {
        return jdText;
    }

    public void setJdText(String jdText) {
        this.jdText = jdText;
    }

    public String getRawText() {
        return rawText;
    }

    public void setRawText(String rawText) {
        this.rawText = rawText;
    }

    public String getNormalizedText() {
        return normalizedText;
    }

    public void setNormalizedText(String normalizedText) {
        this.normalizedText = normalizedText;
    }

    public LocalDateTime getUploadedAt() {
        return uploadedAt;
    }

    public void setUploadedAt(LocalDateTime uploadedAt) {
        this.uploadedAt = uploadedAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
