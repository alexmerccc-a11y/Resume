package com.alex.resume.controller;

import com.alex.resume.model.ApiResponse;
import com.alex.resume.model.ForbiddenException;
import com.alex.resume.model.UnauthorizedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.io.IOException;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    private static final String DUPLICATE_JD_NAME_KEY = "job_jd_preset.uk_job_jd_preset_user_name";

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class, IOException.class, MethodArgumentNotValidException.class})
    public ResponseEntity<ApiResponse<Void>> handleBadRequest(Exception ex) {
        log.warn("请求处理失败（客户端错误），message={}", ex.getMessage(), ex);
        return ResponseEntity.badRequest().body(ApiResponse.fail(ex.getMessage()));
    }

    @ExceptionHandler({DuplicateKeyException.class, DataIntegrityViolationException.class})
    public ResponseEntity<ApiResponse<Void>> handleDataIntegrity(Exception ex) {
        String message = resolveFriendlyDataErrorMessage(ex);
        log.warn("请求处理失败（数据约束错误），message={}, resolved={}", ex.getMessage(), message, ex);
        return ResponseEntity.badRequest().body(ApiResponse.fail(message));
    }

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnauthorized(UnauthorizedException ex) {
        log.warn("请求处理失败（未授权），message={}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiResponse.fail(ex.getMessage()));
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ApiResponse<Void>> handleForbidden(ForbiddenException ex) {
        log.warn("请求处理失败（禁止访问），message={}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiResponse.fail(ex.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleServerError(Exception ex) {
        log.error("请求处理失败（服务端异常），message={}", ex.getMessage(), ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.fail("服务处理失败，请稍后重试。"));
    }

    private String resolveFriendlyDataErrorMessage(Exception ex) {
        String rawMessage = ex.getMessage();
        if (rawMessage == null) {
            return "数据保存失败，请检查输入内容后重试。";
        }
        if (rawMessage.contains(DUPLICATE_JD_NAME_KEY) || rawMessage.contains("Duplicate entry")) {
            return "岗位 JD 名称已存在，请换一个名称。";
        }
        return "数据保存失败，请检查输入内容后重试。";
    }
}
