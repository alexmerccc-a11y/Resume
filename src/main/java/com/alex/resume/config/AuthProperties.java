package com.alex.resume.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "auth")
public class AuthProperties {

    private String jwtSecret;
    private long tokenExpireHours = 12;

    public String getJwtSecret() {
        return jwtSecret;
    }

    public void setJwtSecret(String jwtSecret) {
        this.jwtSecret = jwtSecret;
    }

    public long getTokenExpireHours() {
        return tokenExpireHours;
    }

    public void setTokenExpireHours(long tokenExpireHours) {
        this.tokenExpireHours = tokenExpireHours;
    }
}
