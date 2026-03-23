package com.alex.resume.model;

public class ScoreResponse {

    private final int savedCount;
    private final int processedCount;
    private final int persistedCount;
    private final String csvPath;
    private final String jsonPath;
    private final long llmInputTokens;
    private final long llmOutputTokens;
    private final long llmTotalTokens;

    public ScoreResponse(int savedCount, int processedCount, int persistedCount, String csvPath, String jsonPath) {
        this(savedCount, processedCount, persistedCount, csvPath, jsonPath, 0L, 0L, 0L);
    }

    public ScoreResponse(
            int savedCount,
            int processedCount,
            int persistedCount,
            String csvPath,
            String jsonPath,
            long llmInputTokens,
            long llmOutputTokens,
            long llmTotalTokens
    ) {
        this.savedCount = savedCount;
        this.processedCount = processedCount;
        this.persistedCount = persistedCount;
        this.csvPath = csvPath;
        this.jsonPath = jsonPath;
        this.llmInputTokens = llmInputTokens;
        this.llmOutputTokens = llmOutputTokens;
        this.llmTotalTokens = llmTotalTokens;
    }

    public int getSavedCount() {
        return savedCount;
    }

    public int getProcessedCount() {
        return processedCount;
    }

    public int getPersistedCount() {
        return persistedCount;
    }

    public String getCsvPath() {
        return csvPath;
    }

    public String getJsonPath() {
        return jsonPath;
    }

    public long getLlmInputTokens() {
        return llmInputTokens;
    }

    public long getLlmOutputTokens() {
        return llmOutputTokens;
    }

    public long getLlmTotalTokens() {
        return llmTotalTokens;
    }

    public int savedCount() {
        return savedCount;
    }

    public int processedCount() {
        return processedCount;
    }

    public int persistedCount() {
        return persistedCount;
    }

    public String csvPath() {
        return csvPath;
    }

    public String jsonPath() {
        return jsonPath;
    }

    public long llmInputTokens() {
        return llmInputTokens;
    }

    public long llmOutputTokens() {
        return llmOutputTokens;
    }

    public long llmTotalTokens() {
        return llmTotalTokens;
    }
}
