package com.alex.resume.model;

public class JobJdPresetRequest {

    private String presetName;
    private String jdText;
    private String inputMode;
    private JobJdStructuredForm structuredForm;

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
}
