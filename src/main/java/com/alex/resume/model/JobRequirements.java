package com.alex.resume.model;

import java.util.List;

public class JobRequirements {

    private final List<String> keywords;
    private final double minYears;
    private final String text;

    public JobRequirements(List<String> keywords, double minYears, String text) {
        this.keywords = keywords;
        this.minYears = minYears;
        this.text = text;
    }

    public List<String> keywords() {
        return keywords;
    }

    public double minYears() {
        return minYears;
    }

    public String text() {
        return text;
    }
}
