package com.alex.resume;

import com.alex.resume.config.AppProperties;
import com.alex.resume.config.AuthProperties;
import com.alex.resume.config.LlmProperties;
import com.alex.resume.config.SparkProperties;
import com.alex.resume.config.VolcengineProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({
        AppProperties.class,
        SparkProperties.class,
        VolcengineProperties.class,
        LlmProperties.class,
        AuthProperties.class
})
public class ResumeScoringApplication {

    public static void main(String[] args) {
        // 某些本地环境会注入 DEBUG 环境变量，导致 Spring Boot 打开调试日志。
        // 这里默认关闭，只有在显式传入 -Ddebug=true 时才开启。
        if (System.getProperty("debug") == null) {
            System.setProperty("debug", "false");
        }
        SpringApplication.run(ResumeScoringApplication.class, args);
    }
}
