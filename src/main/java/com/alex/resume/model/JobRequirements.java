package com.alex.resume.model;

import java.util.List;

public record JobRequirements(List<String> keywords, double minYears, String text) {
}
