package com.alex.resume.model;

public class ScoreResult {

    private final String name;
    private final double weight;
    private final double score;
    private final String details;

    public ScoreResult(String name, double weight, double score, String details) {
        this.name = name;
        this.weight = weight;
        this.score = score;
        this.details = details;
    }

    public String getName() {
        return name;
    }

    public double getWeight() {
        return weight;
    }

    public double getScore() {
        return score;
    }

    public String getDetails() {
        return details;
    }

    public String name() {
        return name;
    }

    public double weight() {
        return weight;
    }

    public double score() {
        return score;
    }

    public String details() {
        return details;
    }
}
