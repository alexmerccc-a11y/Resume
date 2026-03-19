package com.alex.resume.model;

import java.util.List;

public class LlmEvaluation {

    private final boolean available;
    private final double semanticScore;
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

    public LlmEvaluation(
            boolean available,
            double semanticScore,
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
        this.available = available;
        this.semanticScore = semanticScore;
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

    public boolean available() {
        return available;
    }

    public double semanticScore() {
        return semanticScore;
    }

    public String summary() {
        return summary;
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
}
