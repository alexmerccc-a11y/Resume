package com.alex.resume.model;

public record ScoreResponse(
        int savedCount,
        int processedCount,
        int persistedCount,
        String csvPath,
        String jsonPath
) {
}
