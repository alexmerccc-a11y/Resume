package com.alex.resume.model;

import java.util.List;

public record LlmEvaluation(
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
}
