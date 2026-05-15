package com.alex.resume.service;

import com.alex.resume.model.JobJdStructuredForm;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class JobJdPresetCodec {

    private static final String MODE_HEADER = "【JD录入方式】表单";
    private static final String JOB_TITLE = "【岗位名称】";
    private static final String JOB_CATEGORY = "【岗位类别】";
    private static final String YEARS_REQUIREMENT = "【年限要求】";
    private static final String EDUCATION_REQUIREMENT = "【学历要求】";
    private static final String RESPONSIBILITIES = "【核心职责】";
    private static final String REQUIRED_SKILLS = "【必备技能】";
    private static final String BONUS_SKILLS = "【加分项】";
    private static final String BUSINESS_SCENARIOS = "【业务场景】";
    private static final String PROJECT_COMPLEXITIES = "【项目复杂度】";
    private static final String CERTIFICATIONS = "【证书/奖项】";
    private static final String NOTES = "【补充说明】";

    private static final List<String> SECTION_HEADERS = Arrays.asList(
            JOB_TITLE,
            JOB_CATEGORY,
            YEARS_REQUIREMENT,
            EDUCATION_REQUIREMENT,
            RESPONSIBILITIES,
            REQUIRED_SKILLS,
            BONUS_SKILLS,
            BUSINESS_SCENARIOS,
            PROJECT_COMPLEXITIES,
            CERTIFICATIONS,
            NOTES
    );

    private JobJdPresetCodec() {
    }

    static boolean isStructuredText(String text) {
        return StringUtils.hasText(text) && text.trim().startsWith(MODE_HEADER);
    }

    static String buildStructuredText(JobJdStructuredForm form) {
        StringBuilder builder = new StringBuilder();
        builder.append(MODE_HEADER).append('\n');
        appendSingleLine(builder, JOB_TITLE, form == null ? null : form.getJobTitle());
        appendSingleLine(builder, JOB_CATEGORY, form == null ? null : form.getJobCategory());
        appendSingleLine(builder, YEARS_REQUIREMENT, form == null ? null : form.getYearsRequirement());
        appendSingleLine(builder, EDUCATION_REQUIREMENT, form == null ? null : form.getEducationRequirement());
        appendListSection(builder, RESPONSIBILITIES, form == null ? null : form.getResponsibilities());
        appendListSection(builder, REQUIRED_SKILLS, form == null ? null : form.getRequiredSkills());
        appendListSection(builder, BONUS_SKILLS, form == null ? null : form.getBonusSkills());
        appendListSection(builder, BUSINESS_SCENARIOS, form == null ? null : form.getBusinessScenarios());
        appendListSection(builder, PROJECT_COMPLEXITIES, form == null ? null : form.getProjectComplexities());
        appendListSection(builder, CERTIFICATIONS, form == null ? null : form.getCertifications());
        appendSingleLine(builder, NOTES, form == null ? null : form.getNotes());
        return builder.toString().trim();
    }

    static JobJdStructuredForm parseStructuredText(String text) {
        JobJdStructuredForm form = new JobJdStructuredForm();
        if (!isStructuredText(text)) {
            return form;
        }

        Map<String, List<String>> sections = new LinkedHashMap<String, List<String>>();
        String currentHeader = null;
        String[] lines = text.split("\\r?\\n");
        for (String rawLine : lines) {
            String line = rawLine == null ? "" : rawLine.trim();
            if (!StringUtils.hasText(line)) {
                continue;
            }
            if (MODE_HEADER.equals(line)) {
                continue;
            }

            String matchedHeader = matchHeader(line);
            if (matchedHeader != null) {
                currentHeader = matchedHeader;
                List<String> values = sections.get(matchedHeader);
                if (values == null) {
                    values = new ArrayList<String>();
                    sections.put(matchedHeader, values);
                }
                String tail = line.substring(matchedHeader.length()).trim();
                if (StringUtils.hasText(tail)) {
                    values.add(stripListPrefix(tail));
                }
                continue;
            }

            if (currentHeader != null) {
                List<String> values = sections.get(currentHeader);
                if (values == null) {
                    values = new ArrayList<String>();
                    sections.put(currentHeader, values);
                }
                values.add(stripListPrefix(line));
            }
        }

        form.setJobTitle(firstValue(sections.get(JOB_TITLE)));
        form.setJobCategory(firstValue(sections.get(JOB_CATEGORY)));
        form.setYearsRequirement(firstValue(sections.get(YEARS_REQUIREMENT)));
        form.setEducationRequirement(firstValue(sections.get(EDUCATION_REQUIREMENT)));
        form.setResponsibilities(copy(sections.get(RESPONSIBILITIES)));
        form.setRequiredSkills(copy(sections.get(REQUIRED_SKILLS)));
        form.setBonusSkills(copy(sections.get(BONUS_SKILLS)));
        form.setBusinessScenarios(copy(sections.get(BUSINESS_SCENARIOS)));
        form.setProjectComplexities(copy(sections.get(PROJECT_COMPLEXITIES)));
        form.setCertifications(copy(sections.get(CERTIFICATIONS)));
        form.setNotes(joinLines(sections.get(NOTES)));
        return form;
    }

    private static void appendSingleLine(StringBuilder builder, String header, String value) {
        if (!StringUtils.hasText(value)) {
            return;
        }
        builder.append(header).append(value.trim()).append('\n');
    }

    private static void appendListSection(StringBuilder builder, String header, List<String> items) {
        List<String> normalized = normalizeList(items);
        if (normalized.isEmpty()) {
            return;
        }
        builder.append(header).append('\n');
        for (String item : normalized) {
            builder.append("- ").append(item).append('\n');
        }
    }

    private static List<String> normalizeList(List<String> items) {
        List<String> normalized = new ArrayList<String>();
        if (items == null) {
            return normalized;
        }
        for (String item : items) {
            if (StringUtils.hasText(item)) {
                normalized.add(item.trim());
            }
        }
        return normalized;
    }

    private static String matchHeader(String line) {
        for (String header : SECTION_HEADERS) {
            if (line.startsWith(header)) {
                return header;
            }
        }
        return null;
    }

    private static String stripListPrefix(String value) {
        String result = value;
        if (result.startsWith("-")) {
            result = result.substring(1).trim();
        }
        if (result.startsWith("•")) {
            result = result.substring(1).trim();
        }
        return result;
    }

    private static String firstValue(List<String> values) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        return values.get(0);
    }

    private static List<String> copy(List<String> values) {
        return values == null ? new ArrayList<String>() : new ArrayList<String>(values);
    }

    private static String joinLines(List<String> values) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (String value : values) {
            if (!StringUtils.hasText(value)) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(value.trim());
        }
        return builder.toString();
    }
}
