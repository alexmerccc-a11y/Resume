package com.alex.resume.model;

import java.util.List;

public class ScoringConfig {

    private List<DimensionConfig> dimensions;
    private JobMatchConfig jobMatch = new JobMatchConfig();
    private LlmScoringConfig llmScoring = new LlmScoringConfig();

    public List<DimensionConfig> getDimensions() {
        return dimensions;
    }

    public void setDimensions(List<DimensionConfig> dimensions) {
        this.dimensions = dimensions;
    }

    public JobMatchConfig getJobMatch() {
        return jobMatch;
    }

    public void setJobMatch(JobMatchConfig jobMatch) {
        this.jobMatch = jobMatch;
    }

    public LlmScoringConfig getLlmScoring() {
        return llmScoring;
    }

    public void setLlmScoring(LlmScoringConfig llmScoring) {
        this.llmScoring = llmScoring;
    }
}
