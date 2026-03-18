package com.alex.resume.controller;

import com.alex.resume.model.ApiResponse;
import com.alex.resume.model.AuthenticatedUser;
import com.alex.resume.model.LoginRequest;
import com.alex.resume.model.LoginResponse;
import com.alex.resume.model.RegisterRequest;
import com.alex.resume.service.AuthContext;
import com.alex.resume.service.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public ApiResponse<LoginResponse> register(@RequestBody RegisterRequest request) {
        log.info("收到账号注册请求，username={}", request == null ? "" : request.getUsername());
        return ApiResponse.ok("注册成功，已自动登录。", authService.register(request));
    }

    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(@RequestBody LoginRequest request) {
        log.info("收到登录请求，username={}", request == null ? "" : request.getUsername());
        return ApiResponse.ok("登录成功。", authService.login(request));
    }

    @GetMapping("/me")
    public ApiResponse<AuthenticatedUser> me() {
        return ApiResponse.ok("已获取当前登录用户。", AuthContext.requireCurrentUser());
    }
}
