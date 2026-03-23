package com.alex.resume.model;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public class ScoringBundle {

    private final List<Map<String, Object>> rows;
    private final Map<String, Object> details;
    private final Path csvPath;
    private final Path jsonPath;
    private final int processedCount;
    private final int persistedCount;
    private final long llmInputTokens;
    private final long llmOutputTokens;
    private final long llmTotalTokens;

    public ScoringBundle(
            List<Map<String, Object>> rows,
            Map<String, Object> details,
            Path csvPath,
            Path jsonPath,
            int processedCount,
            int persistedCount
    ) {
        this(rows, details, csvPath, jsonPath, processedCount, persistedCount, 0L, 0L, 0L);
    }

    public ScoringBundle(
            List<Map<String, Object>> rows,
            Map<String, Object> details,
            Path csvPath,
            Path jsonPath,
            int processedCount,
            int persistedCount,
            long llmInputTokens,
            long llmOutputTokens,
            long llmTotalTokens
    ) {
        this.rows = rows;
        this.details = details;
        this.csvPath = csvPath;
        this.jsonPath = jsonPath;
        this.processedCount = processedCount;
        this.persistedCount = persistedCount;
        this.llmInputTokens = llmInputTokens;
        this.llmOutputTokens = llmOutputTokens;
        this.llmTotalTokens = llmTotalTokens;
    }

    public List<Map<String, Object>> getRows() {
        return rows;
    }

    public Map<String, Object> getDetails() {
        return details;
    }

    public Path getCsvPath() {
        return csvPath;
    }

    public Path getJsonPath() {
        return jsonPath;
    }

    public int getProcessedCount() {
        return processedCount;
    }

    public int getPersistedCount() {
        return persistedCount;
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

    public List<Map<String, Object>> rows() {
        return rows;
    }

    public Map<String, Object> details() {
        return details;
    }

    public Path csvPath() {
        return csvPath;
    }

    public Path jsonPath() {
        return jsonPath;
    }

    public int processedCount() {
        return processedCount;
    }

    public int persistedCount() {
        return persistedCount;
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
