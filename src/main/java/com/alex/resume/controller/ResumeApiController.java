package com.alex.resume.controller;

import com.alex.resume.entity.JobJdPresetDO;
import com.alex.resume.model.ApiResponse;
import com.alex.resume.model.AuthenticatedUser;
import com.alex.resume.model.ResumeBatchDeleteRequest;
import com.alex.resume.model.ResumeDeleteResponse;
import com.alex.resume.model.ScoreResponse;
import com.alex.resume.model.ScoringBundle;
import com.alex.resume.model.ScoringConfig;
import com.alex.resume.service.AuthContext;
import com.alex.resume.service.JobJdPresetService;
import com.alex.resume.service.ResumeRecordService;
import com.alex.resume.service.ResumeScoringService;
import com.alex.resume.service.SparkLlmService;
import com.alex.resume.vo.PageResult;
import com.alex.resume.vo.ResumeDetailVO;
import com.alex.resume.vo.ResumeListItemVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ResumeApiController {

    // Main web entry for resume scoring, list/detail query and config maintenance.

    private static final Logger log = LoggerFactory.getLogger(ResumeApiController.class);

    private final ResumeScoringService resumeScoringService;
    private final ResumeRecordService resumeRecordService;
    private final JobJdPresetService jobJdPresetService;
    private final SparkLlmService sparkLlmService;

    public ResumeApiController(
            ResumeScoringService resumeScoringService,
            ResumeRecordService resumeRecordService,
            JobJdPresetService jobJdPresetService,
            SparkLlmService sparkLlmService
    ) {
        this.resumeScoringService = resumeScoringService;
        this.resumeRecordService = resumeRecordService;
        this.jobJdPresetService = jobJdPresetService;
        this.sparkLlmService = sparkLlmService;
    }

    @GetMapping("/config")
    public ApiResponse<ScoringConfig> getConfig() throws IOException {
        return ApiResponse.ok("已读取评分配置。", resumeScoringService.getScoringConfig());
    }

    @PutMapping("/config")
    public ApiResponse<ScoringConfig> updateConfig(@RequestBody ScoringConfig scoringConfig) throws IOException {
        return ApiResponse.ok("评分配置已保存。", resumeScoringService.saveScoringConfig(scoringConfig));
    }

    @GetMapping("/resumes")
    public ApiResponse<PageResult<ResumeListItemVO>> queryResumePage(
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "10") int pageSize,
            @RequestParam(value = "jdPresetId", required = false) Long jdPresetId,
            @RequestParam(value = "uploadDate", required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate uploadDate
    ) {
        AuthenticatedUser user = AuthContext.requireCurrentUser();
        log.info("收到简历列表分页查询请求，userId={}, pageNum={}, pageSize={}, jdPresetId={}, uploadDate={}",
                user.id(), pageNum, pageSize, jdPresetId, uploadDate);
        return ApiResponse.ok(
                "已查询简历列表。",
                resumeRecordService.queryResumePage(user.id(), pageNum, pageSize, jdPresetId, uploadDate)
        );
    }

    @GetMapping("/resumes/{resumeId}")
    public ApiResponse<ResumeDetailVO> getResumeDetail(@PathVariable("resumeId") Long resumeId) {
        AuthenticatedUser user = AuthContext.requireCurrentUser();
        log.info("收到简历详情查询请求，userId={}, resumeId={}", user.id(), resumeId);
        return ApiResponse.ok("已查询简历详情。", resumeRecordService.getResumeDetail(user.id(), resumeId));
    }

    @DeleteMapping("/resumes/{resumeId}")
    public ApiResponse<Void> deleteResume(@PathVariable("resumeId") Long resumeId) {
        AuthenticatedUser user = AuthContext.requireCurrentUser();
        log.info("收到简历删除请求，userId={}, resumeId={}", user.id(), resumeId);
        resumeRecordService.deleteResume(user.id(), resumeId);
        return ApiResponse.ok("简历已删除。", null);
    }

    @PostMapping("/resumes/delete-below-score")
    public ApiResponse<ResumeDeleteResponse> deleteResumesBelowScore(@RequestBody ResumeBatchDeleteRequest request) {
        AuthenticatedUser user = AuthContext.requireCurrentUser();
        log.info("收到按分数批量删除简历请求，userId={}, scoreThreshold={}, jdPresetId={}, uploadDate={}",
                user.id(), request.getScoreThreshold(), request.getJdPresetId(), request.getUploadDate());
        long deletedCount = resumeRecordService.deleteResumesBelowScore(
                user.id(),
                request.getScoreThreshold(),
                request.getJdPresetId(),
                request.getUploadDate()
        );
        return ApiResponse.ok("批量删除已完成。", new ResumeDeleteResponse(deletedCount));
    }

    @PostMapping(value = "/score", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ScoreResponse> score(
            @RequestParam("jdPresetId") Long jdPresetId,
            @RequestParam(value = "resumeFiles") List<MultipartFile> resumeFiles
    ) throws IOException {
        // Upload-and-score endpoint.
        // One request binds many resumes to one JD preset owned by the current interviewer.
        AuthenticatedUser user = AuthContext.requireCurrentUser();
        JobJdPresetDO jdPreset = jobJdPresetService.requireOwnedPreset(user.id(), jdPresetId);
        log.info("收到简历评分请求，userId={}, jdPresetId={}, uploadCount={}",
                user.id(), jdPresetId, resumeFiles == null ? 0 : resumeFiles.size());

        ScoringBundle bundle = resumeScoringService.scoreUploadedResumes(user, jdPreset, resumeFiles);
        ScoreResponse response = new ScoreResponse(
                bundle.processedCount(),
                bundle.processedCount(),
                bundle.persistedCount(),
                bundle.csvPath().toAbsolutePath().toString(),
                bundle.jsonPath().toAbsolutePath().toString(),
                bundle.llmInputTokens(),
                bundle.llmOutputTokens(),
                bundle.llmTotalTokens()
        );
        return ApiResponse.ok("已完成简历分析评分并保存到当前面试官账号下。", response);
    }
    @GetMapping("/debug/llm-text-check")
    public ApiResponse<Map<String, Object>> debugLlmTextCheck(
            @RequestParam(value = "prompt", required = false) String prompt
    ) {
        AuthenticatedUser user = AuthContext.requireCurrentUser();
        log.info("收到 LLM 文本探针请求，userId={}", user.id());
        return ApiResponse.ok("已执行 LLM 文本探针。", sparkLlmService.probeResponsesText(prompt));
    }

    @PostMapping(value = "/debug/llm-pdf-check", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> debugLlmPdfCheck(
            @RequestParam("resumeFile") MultipartFile resumeFile
    ) throws IOException {
        AuthenticatedUser user = AuthContext.requireCurrentUser();
        log.info("收到 LLM PDF 探针请求，userId={}, fileName={}, size={}",
                user.id(),
                resumeFile == null ? "" : resumeFile.getOriginalFilename(),
                resumeFile == null ? 0 : resumeFile.getSize());
        return ApiResponse.ok(
                "已执行 LLM PDF 探针。",
                sparkLlmService.probeResponsesPdf(resumeFile.getBytes(), resumeFile.getOriginalFilename())
        );
    }
}
