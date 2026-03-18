package com.alex.resume.controller;

import com.alex.resume.model.ApiResponse;
import com.alex.resume.model.AuthenticatedUser;
import com.alex.resume.model.JobJdPresetRequest;
import com.alex.resume.service.AuthContext;
import com.alex.resume.service.JobJdPresetService;
import com.alex.resume.vo.JobJdPresetVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/jd-presets")
public class JobJdPresetController {

    private final JobJdPresetService jobJdPresetService;

    public JobJdPresetController(JobJdPresetService jobJdPresetService) {
        this.jobJdPresetService = jobJdPresetService;
    }

    @GetMapping
    public ApiResponse<List<JobJdPresetVO>> list() {
        AuthenticatedUser user = AuthContext.requireCurrentUser();
        return ApiResponse.ok("已查询岗位 JD 预设。", jobJdPresetService.listByInterviewer(user.id()));
    }

    @PostMapping
    public ApiResponse<JobJdPresetVO> create(@RequestBody JobJdPresetRequest request) {
        AuthenticatedUser user = AuthContext.requireCurrentUser();
        return ApiResponse.ok("岗位 JD 预设已创建。", jobJdPresetService.save(user.id(), null, request));
    }

    @PutMapping("/{presetId}")
    public ApiResponse<JobJdPresetVO> update(@PathVariable Long presetId, @RequestBody JobJdPresetRequest request) {
        AuthenticatedUser user = AuthContext.requireCurrentUser();
        return ApiResponse.ok("岗位 JD 预设已更新。", jobJdPresetService.save(user.id(), presetId, request));
    }

    @DeleteMapping("/{presetId}")
    public ApiResponse<Void> delete(@PathVariable Long presetId) {
        AuthenticatedUser user = AuthContext.requireCurrentUser();
        jobJdPresetService.delete(user.id(), presetId);
        return ApiResponse.ok("岗位 JD 预设已删除。", null);
    }
}
