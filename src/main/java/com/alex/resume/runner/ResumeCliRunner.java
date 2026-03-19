package com.alex.resume.runner;

import com.alex.resume.config.AppProperties;
import com.alex.resume.model.ScoringBundle;
import com.alex.resume.service.ResumeScoringService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;

@Component
@Order(1)
public class ResumeCliRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ResumeCliRunner.class);
    private final AppProperties appProperties;
    private final ResumeScoringService resumeScoringService;
    private final ConfigurableApplicationContext applicationContext;

    public ResumeCliRunner(
            AppProperties appProperties,
            ResumeScoringService resumeScoringService,
            ConfigurableApplicationContext applicationContext
    ) {
        this.appProperties = appProperties;
        this.resumeScoringService = resumeScoringService;
        this.applicationContext = applicationContext;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!appProperties.isCli()) {
            return;
        }

        String jdText = resolveJdText();
        try {
            log.info("CLI 模式启动评分。jdProvided={}, jdLength={}", jdText != null && StringUtils.hasText(jdText), jdText == null ? 0 : jdText.length());
            ScoringBundle bundle = resumeScoringService.scoreWithDefaults(jdText);
            log.info("CLI 模式评分完成。resultCount={}", bundle.rows().size());
            Object enabled = ((java.util.Map<?, ?>) bundle.details().get("岗位信息")).get("是否启用 JD 定制评分");
            if (Boolean.TRUE.equals(enabled)) {
                log.info("CLI 模式本次已启用岗位 JD 定制评分。");
            }
            log.info("CSV 结果文件：{}", bundle.csvPath().toAbsolutePath());
            log.info("JSON 结果文件：{}", bundle.jsonPath().toAbsolutePath());
            exit(0);
        } catch (IOException ex) {
            log.error("CLI 模式评分失败。message={}", ex.getMessage(), ex);
            exit(1);
        }
    }

    private String resolveJdText() throws IOException {
        if (StringUtils.hasText(appProperties.getJdText())) {
            return appProperties.getJdText().trim();
        }
        if (StringUtils.hasText(appProperties.getJdFile())) {
            return resumeScoringService.readJdTextFromFile(Paths.get(appProperties.getJdFile()));
        }
        return "";
    }

    private void exit(int code) {
        int exitCode = SpringApplication.exit(applicationContext, () -> code);
        System.exit(exitCode);
    }
}
