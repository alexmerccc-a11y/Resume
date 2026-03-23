package com.alex.resume.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "volcengine")
public class VolcengineProperties {

    /**
     * 火山方舟 OpenAI 兼容接口地址。
     */
    private String endpoint = "https://ark.cn-beijing.volces.com/api/v3/chat/completions";

    /**
     * 方舟推理接入点 ID 或可用模型标识。
     */
    private String model;

    /**
     * API Key，通常是 UUID 形式。
     */
    private String apiKey;

    private Double temperature = 0.1;

    private Integer maxTokens = 4096;

    private Integer timeoutSeconds = 60;

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public Double getTemperature() {
        return temperature;
    }

    public void setTemperature(Double temperature) {
        this.temperature = temperature;
    }

    public Integer getMaxTokens() {
        return maxTokens;
    }

    public void setMaxTokens(Integer maxTokens) {
        this.maxTokens = maxTokens;
    }

    public Integer getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(Integer timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }

}
