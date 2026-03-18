package com.alex.resume.service;

import com.alex.resume.config.AuthProperties;
import com.alex.resume.model.AuthenticatedUser;
import com.alex.resume.model.UnauthorizedException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

@Service
public class JwtService {

    private final SecretKey secretKey;
    private final long tokenExpireHours;

    public JwtService(AuthProperties authProperties) {
        String secret = StringUtils.hasText(authProperties.getJwtSecret())
                ? authProperties.getJwtSecret()
                : "resume-screening-jwt-secret-please-change-2026";
        String normalizedSecret = secret.length() < 32
                ? String.format("%-32s", secret).replace(' ', '0')
                : secret;
        this.secretKey = Keys.hmacShaKeyFor(normalizedSecret.getBytes(StandardCharsets.UTF_8));
        this.tokenExpireHours = Math.max(1, authProperties.getTokenExpireHours());
    }

    public String issueToken(AuthenticatedUser user) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(user.id()))
                .claim("username", user.username())
                .claim("displayName", user.displayName())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(tokenExpireHours, ChronoUnit.HOURS)))
                .signWith(secretKey)
                .compact();
    }

    public AuthenticatedUser parseToken(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(secretKey).build().parseSignedClaims(token).getPayload();
            return new AuthenticatedUser(
                    Long.parseLong(claims.getSubject()),
                    String.valueOf(claims.get("username")),
                    String.valueOf(claims.get("displayName"))
            );
        } catch (Exception ex) {
            throw new UnauthorizedException("登录状态已失效，请重新登录。");
        }
    }
}
