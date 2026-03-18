package com.alex.resume.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "llm")
public class LlmProperties {

    /**
     * 可选值：spark / volcengine。
     * 留空时按已配置的鉴权信息自动选择，优先火山引擎，其次星火。
     */
    private String provider;

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }
}
