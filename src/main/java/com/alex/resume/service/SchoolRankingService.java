package com.alex.resume.service;

import com.alex.resume.config.AppProperties;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class SchoolRankingService {

    private static final Logger log = LoggerFactory.getLogger(SchoolRankingService.class);
    private static final Pattern RANKING_LINE_PATTERN = Pattern.compile("^(\\d+)\\s+(.+?)\\s+\\S+$");

    private final AppProperties appProperties;
    private volatile Map<String, Integer> rankings = Map.of();

    public SchoolRankingService(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    @PostConstruct
    public void init() {
        this.rankings = loadRankings();
    }

    public Integer findRank(String schoolName) {
        if (!StringUtils.hasText(schoolName)) {
            return null;
        }
        Integer direct = rankings.get(normalizeSchoolName(schoolName));
        if (direct != null) {
            return direct;
        }
        String normalized = normalizeSchoolName(schoolName);
        return rankings.entrySet().stream()
                .filter(entry -> normalized.contains(entry.getKey()) || entry.getKey().contains(normalized))
                .map(Map.Entry::getValue)
                .min(Integer::compareTo)
                .orElse(null);
    }

    private Map<String, Integer> loadRankings() {
        String configuredPath = appProperties.getSchoolRankingPath();
        if (!StringUtils.hasText(configuredPath)) {
            log.info("未配置高校排名文件路径，跳过学校排名加载。");
            return Map.of();
        }

        Path path = Path.of(configuredPath);
        if (!Files.exists(path)) {
            log.warn("高校排名文件不存在，path={}", path.toAbsolutePath());
            return Map.of();
        }

        for (Charset charset : List.of(StandardCharsets.UTF_8, Charset.forName("GB18030"))) {
            try {
                Map<String, Integer> parsed = parseLines(Files.readAllLines(path, charset));
                if (!parsed.isEmpty()) {
                    log.info("高校排名文件加载成功，path={}, charset={}, schoolCount={}", path.toAbsolutePath(), charset.displayName(), parsed.size());
                    return parsed;
                }
            } catch (IOException ex) {
                log.warn("读取高校排名文件失败，path={}, charset={}, message={}", path.toAbsolutePath(), charset.displayName(), ex.getMessage());
            }
        }

        log.warn("高校排名文件解析结果为空，path={}", path.toAbsolutePath());
        return Map.of();
    }

    private Map<String, Integer> parseLines(List<String> lines) {
        Map<String, Integer> parsed = new LinkedHashMap<>();
        for (String line : lines) {
            if (!StringUtils.hasText(line)) {
                continue;
            }
            String trimmed = line.trim();
            Matcher matcher = RANKING_LINE_PATTERN.matcher(trimmed);
            if (!matcher.matches()) {
                continue;
            }
            Integer rank = Integer.valueOf(matcher.group(1));
            String schoolName = normalizeSchoolName(matcher.group(2));
            if (StringUtils.hasText(schoolName) && !parsed.containsKey(schoolName)) {
                parsed.put(schoolName, rank);
            }
        }
        return parsed;
    }

    private String normalizeSchoolName(String schoolName) {
        if (!StringUtils.hasText(schoolName)) {
            return "";
        }
        return schoolName
                .replace('（', '(')
                .replace('）', ')')
                .replaceAll("\\s+", "")
                .trim();
    }
}
