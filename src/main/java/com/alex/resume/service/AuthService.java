package com.alex.resume.service;

import com.alex.resume.entity.InterviewerUserDO;
import com.alex.resume.mapper.InterviewerUserMapper;
import com.alex.resume.model.AuthenticatedUser;
import com.alex.resume.model.LoginRequest;
import com.alex.resume.model.LoginResponse;
import com.alex.resume.model.RegisterRequest;
import com.alex.resume.model.UnauthorizedException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.DigestUtils;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;

@Service
public class AuthService {

    private final InterviewerUserMapper interviewerUserMapper;
    private final JwtService jwtService;

    public AuthService(InterviewerUserMapper interviewerUserMapper, JwtService jwtService) {
        this.interviewerUserMapper = interviewerUserMapper;
        this.jwtService = jwtService;
    }

    @Transactional
    public LoginResponse register(RegisterRequest request) {
        validateRegisterRequest(request);
        InterviewerUserDO existing = findByUsername(request.getUsername());
        if (existing != null) {
            throw new IllegalArgumentException("用户名已存在，请更换后重试。");
        }

        InterviewerUserDO user = new InterviewerUserDO();
        user.setUsername(request.getUsername().trim());
        user.setDisplayName(StringUtils.hasText(request.getDisplayName()) ? request.getDisplayName().trim() : request.getUsername().trim());
        user.setPasswordHash(hashPassword(request.getPassword()));
        interviewerUserMapper.insert(user);
        AuthenticatedUser authenticatedUser = toAuthenticatedUser(user);
        return new LoginResponse(jwtService.issueToken(authenticatedUser), authenticatedUser);
    }

    public LoginResponse login(LoginRequest request) {
        if (request == null || !StringUtils.hasText(request.getUsername()) || !StringUtils.hasText(request.getPassword())) {
            throw new IllegalArgumentException("用户名和密码不能为空。");
        }
        InterviewerUserDO user = findByUsername(request.getUsername().trim());
        if (user == null || !hashPassword(request.getPassword()).equals(user.getPasswordHash())) {
            throw new UnauthorizedException("用户名或密码错误。");
        }
        AuthenticatedUser authenticatedUser = toAuthenticatedUser(user);
        return new LoginResponse(jwtService.issueToken(authenticatedUser), authenticatedUser);
    }

    public AuthenticatedUser getAuthenticatedUser(Long userId) {
        InterviewerUserDO user = interviewerUserMapper.selectById(userId);
        if (user == null) {
            throw new UnauthorizedException("当前登录用户不存在，请重新登录。");
        }
        return toAuthenticatedUser(user);
    }

    public InterviewerUserDO requireUser(Long userId) {
        InterviewerUserDO user = interviewerUserMapper.selectById(userId);
        if (user == null) {
            throw new UnauthorizedException("当前登录用户不存在，请重新登录。");
        }
        return user;
    }

    private InterviewerUserDO findByUsername(String username) {
        return interviewerUserMapper.selectOne(
                new LambdaQueryWrapper<InterviewerUserDO>()
                        .eq(InterviewerUserDO::getUsername, username)
                        .last("LIMIT 1")
        );
    }

    private void validateRegisterRequest(RegisterRequest request) {
        if (request == null || !StringUtils.hasText(request.getUsername()) || !StringUtils.hasText(request.getPassword())) {
            throw new IllegalArgumentException("用户名和密码不能为空。");
        }
        if (request.getUsername().trim().length() < 3) {
            throw new IllegalArgumentException("用户名至少需要 3 个字符。");
        }
        if (request.getPassword().length() < 6) {
            throw new IllegalArgumentException("密码至少需要 6 个字符。");
        }
    }

    private String hashPassword(String password) {
        return DigestUtils.md5DigestAsHex(password.trim().getBytes(StandardCharsets.UTF_8));
    }

    private AuthenticatedUser toAuthenticatedUser(InterviewerUserDO user) {
        return new AuthenticatedUser(user.getId(), user.getUsername(), user.getDisplayName());
    }
}
