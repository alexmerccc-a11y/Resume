package com.alex.resume.vo;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public class ResumeDetailVO {

    private Long resumeId;
    private String name;
    private String educationDegree;
    private String schoolName;
    private String schoolLevel;
    private Integer schoolRank;
    private String phone;
    private String email;
    private String linkedin;
    private String github;
    private String displayFileName;
    private String jdPresetName;
    private Double totalScore;
    private String screeningConclusion;
    private String riskLevel;
    private String interviewPriority;
    private String overallLevel;
    private String overallEvaluation;
    private String fitSummary;
    private String candidateComment;
    private Double workYears;
    private LocalDateTime uploadedAt;
    private String educationContent;
    private String experienceContent;
    private String projectContent;
    private String skillsContent;
    private String certificationsContent;
    private String achievementsContent;
    private Map<String, Object> candidateSnapshot;
    private List<Map<String, Object>> hardRequirementChecks;
    private List<String> highlights;
    private List<String> riskPoints;
    private List<String> interviewFocus;
    private List<String> interviewQuestions;
    private List<String> nextSteps;
    private Map<String, Object> llmAnalysis;
    private List<ResumeDimensionScoreVO> dimensionScores;

    public Long getResumeId() {
        return resumeId;
    }

    public void setResumeId(Long resumeId) {
        this.resumeId = resumeId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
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

    public Integer getSchoolRank() {
        return schoolRank;
    }

    public void setSchoolRank(Integer schoolRank) {
        this.schoolRank = schoolRank;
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

    public String getDisplayFileName() {
        return displayFileName;
    }

    public void setDisplayFileName(String displayFileName) {
        this.displayFileName = displayFileName;
    }

    public String getJdPresetName() {
        return jdPresetName;
    }

    public void setJdPresetName(String jdPresetName) {
        this.jdPresetName = jdPresetName;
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

    public LocalDateTime getUploadedAt() {
        return uploadedAt;
    }

    public void setUploadedAt(LocalDateTime uploadedAt) {
        this.uploadedAt = uploadedAt;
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

    public Map<String, Object> getCandidateSnapshot() {
        return candidateSnapshot;
    }

    public void setCandidateSnapshot(Map<String, Object> candidateSnapshot) {
        this.candidateSnapshot = candidateSnapshot;
    }

    public List<Map<String, Object>> getHardRequirementChecks() {
        return hardRequirementChecks;
    }

    public void setHardRequirementChecks(List<Map<String, Object>> hardRequirementChecks) {
        this.hardRequirementChecks = hardRequirementChecks;
    }

    public List<String> getHighlights() {
        return highlights;
    }

    public void setHighlights(List<String> highlights) {
        this.highlights = highlights;
    }

    public List<String> getRiskPoints() {
        return riskPoints;
    }

    public void setRiskPoints(List<String> riskPoints) {
        this.riskPoints = riskPoints;
    }

    public List<String> getInterviewFocus() {
        return interviewFocus;
    }

    public void setInterviewFocus(List<String> interviewFocus) {
        this.interviewFocus = interviewFocus;
    }

    public List<String> getInterviewQuestions() {
        return interviewQuestions;
    }

    public void setInterviewQuestions(List<String> interviewQuestions) {
        this.interviewQuestions = interviewQuestions;
    }

    public List<String> getNextSteps() {
        return nextSteps;
    }

    public void setNextSteps(List<String> nextSteps) {
        this.nextSteps = nextSteps;
    }

    public Map<String, Object> getLlmAnalysis() {
        return llmAnalysis;
    }

    public void setLlmAnalysis(Map<String, Object> llmAnalysis) {
        this.llmAnalysis = llmAnalysis;
    }

    public List<ResumeDimensionScoreVO> getDimensionScores() {
        return dimensionScores;
    }

    public void setDimensionScores(List<ResumeDimensionScoreVO> dimensionScores) {
        this.dimensionScores = dimensionScores;
    }
}
