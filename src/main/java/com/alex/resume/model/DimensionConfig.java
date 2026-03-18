package com.alex.resume.model;

import java.util.List;

public class DimensionConfig {

    private String name;
    private double weight;
    private List<String> keywords;
    private List<String> degreeKeywords;
    private Double targetYears;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public double getWeight() {
        return weight;
    }

    public void setWeight(double weight) {
        this.weight = weight;
    }

    public List<String> getKeywords() {
        return keywords;
    }

    public void setKeywords(List<String> keywords) {
        this.keywords = keywords;
    }

    public List<String> getDegreeKeywords() {
        return degreeKeywords;
    }

    public void setDegreeKeywords(List<String> degreeKeywords) {
        this.degreeKeywords = degreeKeywords;
    }

    public Double getTargetYears() {
        return targetYears;
    }

    public void setTargetYears(Double targetYears) {
        this.targetYears = targetYears;
    }
}
