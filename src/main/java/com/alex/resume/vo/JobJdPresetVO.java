package com.alex.resume.vo;

import com.alex.resume.model.JobJdStructuredForm;

import java.time.LocalDateTime;

public class JobJdPresetVO {

    private Long id;
    private String presetName;
    private String jdText;
    private String inputMode;
    private JobJdStructuredForm structuredForm;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getPresetName() {
        return presetName;
    }

    public void setPresetName(String presetName) {
        this.presetName = presetName;
    }

    public String getJdText() {
        return jdText;
    }

    public void setJdText(String jdText) {
        this.jdText = jdText;
    }

    public String getInputMode() {
        return inputMode;
    }

    public void setInputMode(String inputMode) {
        this.inputMode = inputMode;
    }

    public JobJdStructuredForm getStructuredForm() {
        return structuredForm;
    }

    public void setStructuredForm(JobJdStructuredForm structuredForm) {
        this.structuredForm = structuredForm;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
