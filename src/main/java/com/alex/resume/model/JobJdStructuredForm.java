package com.alex.resume.model;

import java.util.ArrayList;
import java.util.List;

public class JobJdStructuredForm {

    private String jobTitle;
    private String jobCategory;
    private String yearsRequirement;
    private String educationRequirement;
    private List<String> responsibilities = new ArrayList<String>();
    private List<String> requiredSkills = new ArrayList<String>();
    private List<String> bonusSkills = new ArrayList<String>();
    private List<String> businessScenarios = new ArrayList<String>();
    private List<String> projectComplexities = new ArrayList<String>();
    private List<String> certifications = new ArrayList<String>();
    private String notes;

    public String getJobTitle() {
        return jobTitle;
    }

    public void setJobTitle(String jobTitle) {
        this.jobTitle = jobTitle;
    }

    public String getJobCategory() {
        return jobCategory;
    }

    public void setJobCategory(String jobCategory) {
        this.jobCategory = jobCategory;
    }

    public String getYearsRequirement() {
        return yearsRequirement;
    }

    public void setYearsRequirement(String yearsRequirement) {
        this.yearsRequirement = yearsRequirement;
    }

    public String getEducationRequirement() {
        return educationRequirement;
    }

    public void setEducationRequirement(String educationRequirement) {
        this.educationRequirement = educationRequirement;
    }

    public List<String> getResponsibilities() {
        return responsibilities;
    }

    public void setResponsibilities(List<String> responsibilities) {
        this.responsibilities = responsibilities == null ? new ArrayList<String>() : responsibilities;
    }

    public List<String> getRequiredSkills() {
        return requiredSkills;
    }

    public void setRequiredSkills(List<String> requiredSkills) {
        this.requiredSkills = requiredSkills == null ? new ArrayList<String>() : requiredSkills;
    }

    public List<String> getBonusSkills() {
        return bonusSkills;
    }

    public void setBonusSkills(List<String> bonusSkills) {
        this.bonusSkills = bonusSkills == null ? new ArrayList<String>() : bonusSkills;
    }

    public List<String> getBusinessScenarios() {
        return businessScenarios;
    }

    public void setBusinessScenarios(List<String> businessScenarios) {
        this.businessScenarios = businessScenarios == null ? new ArrayList<String>() : businessScenarios;
    }

    public List<String> getProjectComplexities() {
        return projectComplexities;
    }

    public void setProjectComplexities(List<String> projectComplexities) {
        this.projectComplexities = projectComplexities == null ? new ArrayList<String>() : projectComplexities;
    }

    public List<String> getCertifications() {
        return certifications;
    }

    public void setCertifications(List<String> certifications) {
        this.certifications = certifications == null ? new ArrayList<String>() : certifications;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }
}
