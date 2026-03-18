package com.alex.resume.model;

import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

public class ResumeBatchDeleteRequest {

    private Double scoreThreshold;
    private Long jdPresetId;

    @DateTimeFormat(pattern = "yyyy-MM-dd")
    private LocalDate uploadDate;

    public Double getScoreThreshold() {
        return scoreThreshold;
    }

    public void setScoreThreshold(Double scoreThreshold) {
        this.scoreThreshold = scoreThreshold;
    }

    public Long getJdPresetId() {
        return jdPresetId;
    }

    public void setJdPresetId(Long jdPresetId) {
        this.jdPresetId = jdPresetId;
    }

    public LocalDate getUploadDate() {
        return uploadDate;
    }

    public void setUploadDate(LocalDate uploadDate) {
        this.uploadDate = uploadDate;
    }
}
