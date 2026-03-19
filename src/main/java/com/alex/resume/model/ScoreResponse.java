package com.alex.resume.model;

public class ScoreResponse {

    private final int savedCount;
    private final int processedCount;
    private final int persistedCount;
    private final String csvPath;
    private final String jsonPath;

    public ScoreResponse(int savedCount, int processedCount, int persistedCount, String csvPath, String jsonPath) {
        this.savedCount = savedCount;
        this.processedCount = processedCount;
        this.persistedCount = persistedCount;
        this.csvPath = csvPath;
        this.jsonPath = jsonPath;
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
}
