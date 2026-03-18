package com.alex.resume.model;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public record ScoringBundle(
        List<Map<String, Object>> rows,
        Map<String, Object> details,
        Path csvPath,
        Path jsonPath,
        int processedCount,
        int persistedCount
) {
}
