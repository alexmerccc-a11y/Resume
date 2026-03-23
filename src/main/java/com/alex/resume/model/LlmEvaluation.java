package com.alex.resume.model;

import java.util.Collections;
import java.util.List;
import java.util.Map;

public class LlmEvaluation {

    private final boolean available;
    private final double semanticScore;
    private final Map<String, Double> dimensionScores;
    private final String candidateName;
    private final String phone;
    private final String email;
    private final String educationDegree;
    private final String schoolName;
    private final String schoolLevel;
    private final double workYears;
    private final String educationContent;
    private final String experienceContent;
    private final String projectContent;
    private final String skillsContent;
    private final String certificationsContent;
    private final String achievementsContent;
    private final String extractedText;
    private final String summary;
    private final String fitSummary;
    private final List<String> strengths;
    private final List<String> risks;
    private final List<String> suggestions;
    private final List<String> interviewerFocus;
    private final List<String> interviewQuestions;
    private final String recommendation;
    private final String reasoning;
    private final String rawContent;
    private final String provider;
    private final String model;
    private final String errorMessage;
    private final long inputTokens;
    private final long outputTokens;
    private final long totalTokens;

    public LlmEvaluation(
            boolean available,
            double semanticScore,
            Map<String, Double> dimensionScores,
            String candidateName,
            String phone,
            String email,
            String educationDegree,
            String schoolName,
            String schoolLevel,
            double workYears,
            String educationContent,
            String experienceContent,
            String projectContent,
            String skillsContent,
            String certificationsContent,
            String achievementsContent,
            String extractedText,
            String summary,
            String fitSummary,
            List<String> strengths,
            List<String> risks,
            List<String> suggestions,
            List<String> interviewerFocus,
            List<String> interviewQuestions,
            String recommendation,
            String reasoning,
            String rawContent,
            String provider,
            String model,
            String errorMessage
    ) {
        this(
                available,
                semanticScore,
                dimensionScores,
                candidateName,
                phone,
                email,
                educationDegree,
                schoolName,
                schoolLevel,
                workYears,
                educationContent,
                experienceContent,
                projectContent,
                skillsContent,
                certificationsContent,
                achievementsContent,
                extractedText,
                summary,
                fitSummary,
                strengths,
                risks,
                suggestions,
                interviewerFocus,
                interviewQuestions,
                recommendation,
                reasoning,
                rawContent,
                provider,
                model,
                errorMessage,
                0L,
                0L,
                0L
        );
    }

    public LlmEvaluation(
            boolean available,
            double semanticScore,
            Map<String, Double> dimensionScores,
            String candidateName,
            String phone,
            String email,
            String educationDegree,
            String schoolName,
            String schoolLevel,
            double workYears,
            String educationContent,
            String experienceContent,
            String projectContent,
            String skillsContent,
            String certificationsContent,
            String achievementsContent,
            String extractedText,
            String summary,
            String fitSummary,
            List<String> strengths,
            List<String> risks,
            List<String> suggestions,
            List<String> interviewerFocus,
            List<String> interviewQuestions,
            String recommendation,
            String reasoning,
            String rawContent,
            String provider,
            String model,
            String errorMessage,
            long inputTokens,
            long outputTokens,
            long totalTokens
    ) {
        this.available = available;
        this.semanticScore = semanticScore;
        this.dimensionScores = dimensionScores == null ? Collections.<String, Double>emptyMap() : dimensionScores;
        this.candidateName = candidateName;
        this.phone = phone;
        this.email = email;
        this.educationDegree = educationDegree;
        this.schoolName = schoolName;
        this.schoolLevel = schoolLevel;
        this.workYears = workYears;
        this.educationContent = educationContent;
        this.experienceContent = experienceContent;
        this.projectContent = projectContent;
        this.skillsContent = skillsContent;
        this.certificationsContent = certificationsContent;
        this.achievementsContent = achievementsContent;
        this.extractedText = extractedText;
        this.summary = summary;
        this.fitSummary = fitSummary;
        this.strengths = strengths;
        this.risks = risks;
        this.suggestions = suggestions;
        this.interviewerFocus = interviewerFocus;
        this.interviewQuestions = interviewQuestions;
        this.recommendation = recommendation;
        this.reasoning = reasoning;
        this.rawContent = rawContent;
        this.provider = provider;
        this.model = model;
        this.errorMessage = errorMessage;
        this.inputTokens = inputTokens;
        this.outputTokens = outputTokens;
        this.totalTokens = totalTokens;
    }

    public boolean isAvailable() {
        return available;
    }

    public double getSemanticScore() {
        return semanticScore;
    }

    public String getSummary() {
        return summary;
    }

    public Map<String, Double> getDimensionScores() {
        return dimensionScores;
    }

    public String getCandidateName() {
        return candidateName;
    }

    public String getPhone() {
        return phone;
    }

    public String getEmail() {
        return email;
    }

    public String getEducationDegree() {
        return educationDegree;
    }

    public String getSchoolName() {
        return schoolName;
    }

    public String getSchoolLevel() {
        return schoolLevel;
    }

    public double getWorkYears() {
        return workYears;
    }

    public String getEducationContent() {
        return educationContent;
    }

    public String getExperienceContent() {
        return experienceContent;
    }

    public String getProjectContent() {
        return projectContent;
    }

    public String getSkillsContent() {
        return skillsContent;
    }

    public String getCertificationsContent() {
        return certificationsContent;
    }

    public String getAchievementsContent() {
        return achievementsContent;
    }

    public String getExtractedText() {
        return extractedText;
    }

    public String getFitSummary() {
        return fitSummary;
    }

    public List<String> getStrengths() {
        return strengths;
    }

    public List<String> getRisks() {
        return risks;
    }

    public List<String> getSuggestions() {
        return suggestions;
    }

    public List<String> getInterviewerFocus() {
        return interviewerFocus;
    }

    public List<String> getInterviewQuestions() {
        return interviewQuestions;
    }

    public String getRecommendation() {
        return recommendation;
    }

    public String getReasoning() {
        return reasoning;
    }

    public String getRawContent() {
        return rawContent;
    }

    public String getProvider() {
        return provider;
    }

    public String getModel() {
        return model;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public long getInputTokens() {
        return inputTokens;
    }

    public long getOutputTokens() {
        return outputTokens;
    }

    public long getTotalTokens() {
        return totalTokens;
    }

    public boolean available() {
        return available;
    }

    public double semanticScore() {
        return semanticScore;
    }

    public String summary() {
        return summary;
    }

    public Map<String, Double> dimensionScores() {
        return dimensionScores;
    }

    public String candidateName() {
        return candidateName;
    }

    public String phone() {
        return phone;
    }

    public String email() {
        return email;
    }

    public String educationDegree() {
        return educationDegree;
    }

    public String schoolName() {
        return schoolName;
    }

    public String schoolLevel() {
        return schoolLevel;
    }

    public double workYears() {
        return workYears;
    }

    public String educationContent() {
        return educationContent;
    }

    public String experienceContent() {
        return experienceContent;
    }

    public String projectContent() {
        return projectContent;
    }

    public String skillsContent() {
        return skillsContent;
    }

    public String certificationsContent() {
        return certificationsContent;
    }

    public String achievementsContent() {
        return achievementsContent;
    }

    public String extractedText() {
        return extractedText;
    }

    public String fitSummary() {
        return fitSummary;
    }

    public List<String> strengths() {
        return strengths;
    }

    public List<String> risks() {
        return risks;
    }

    public List<String> suggestions() {
        return suggestions;
    }

    public List<String> interviewerFocus() {
        return interviewerFocus;
    }

    public List<String> interviewQuestions() {
        return interviewQuestions;
    }

    public String recommendation() {
        return recommendation;
    }

    public String reasoning() {
        return reasoning;
    }

    public String rawContent() {
        return rawContent;
    }

    public String provider() {
        return provider;
    }

    public String model() {
        return model;
    }

    public String errorMessage() {
        return errorMessage;
    }

    public long inputTokens() {
        return inputTokens;
    }

    public long outputTokens() {
        return outputTokens;
    }

    public long totalTokens() {
        return totalTokens;
    }
}
