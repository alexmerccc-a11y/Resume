package com.alex.resume.service;

import com.alex.resume.entity.JobJdPresetDO;
import com.alex.resume.mapper.JobJdPresetMapper;
import com.alex.resume.model.ForbiddenException;
import com.alex.resume.model.JobJdPresetRequest;
import com.alex.resume.model.JobJdStructuredForm;
import com.alex.resume.vo.JobJdPresetVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class JobJdPresetService {

    private final JobJdPresetMapper jobJdPresetMapper;

    public JobJdPresetService(JobJdPresetMapper jobJdPresetMapper) {
        this.jobJdPresetMapper = jobJdPresetMapper;
    }

    public List<JobJdPresetVO> listByInterviewer(Long interviewerId) {
        List<JobJdPresetDO> records = jobJdPresetMapper.selectList(
                new LambdaQueryWrapper<JobJdPresetDO>()
                        .eq(JobJdPresetDO::getInterviewerId, interviewerId)
                        .orderByDesc(JobJdPresetDO::getUpdatedAt)
                        .orderByDesc(JobJdPresetDO::getId)
        );
        List<JobJdPresetVO> result = new ArrayList<JobJdPresetVO>();
        for (JobJdPresetDO record : records) {
            result.add(toVo(record));
        }
        return result;
    }

    @Transactional
    public JobJdPresetVO save(Long interviewerId, Long presetId, JobJdPresetRequest request) {
        validateRequest(request);
        String resolvedPresetName = resolvePresetName(request);
        String resolvedJdText = resolveJdText(request);
        ensureUniquePresetName(interviewerId, presetId, resolvedPresetName);

        JobJdPresetDO record;
        if (presetId == null) {
            record = new JobJdPresetDO();
            record.setInterviewerId(interviewerId);
            record.setPresetName(resolvedPresetName);
            record.setJdText(resolvedJdText);
            jobJdPresetMapper.insert(record);
            JobJdPresetDO persisted = requireOwnedPreset(interviewerId, record.getId());
            fillMissingTimestamps(persisted);
            return toVo(persisted);
        }

        record = requireOwnedPreset(interviewerId, presetId);
        record.setPresetName(resolvedPresetName);
        record.setJdText(resolvedJdText);
        jobJdPresetMapper.updateById(record);
        JobJdPresetDO persisted = requireOwnedPreset(interviewerId, record.getId());
        fillMissingTimestamps(persisted);
        return toVo(persisted);
    }

    @Transactional
    public void delete(Long interviewerId, Long presetId) {
        JobJdPresetDO record = requireOwnedPreset(interviewerId, presetId);
        jobJdPresetMapper.deleteById(record.getId());
    }

    public JobJdPresetDO requireOwnedPreset(Long interviewerId, Long presetId) {
        JobJdPresetDO record = jobJdPresetMapper.selectById(presetId);
        if (record == null) {
            throw new IllegalArgumentException("未找到对应的岗位 JD 预设。");
        }
        if (!interviewerId.equals(record.getInterviewerId())) {
            throw new ForbiddenException("无权访问该岗位 JD 预设。");
        }
        return record;
    }

    private void validateRequest(JobJdPresetRequest request) {
        if (request == null || !StringUtils.hasText(resolvePresetName(request))) {
            throw new IllegalArgumentException("岗位名称不能为空。");
        }
        if (isStructuredMode(request)) {
            JobJdStructuredForm form = request.getStructuredForm();
            if (form == null
                    || !StringUtils.hasText(form.getJobTitle())
                    || !StringUtils.hasText(form.getJobCategory())
                    || !StringUtils.hasText(form.getYearsRequirement())
                    || !StringUtils.hasText(form.getEducationRequirement())
                    || form.getResponsibilities() == null || form.getResponsibilities().isEmpty()
                    || form.getRequiredSkills() == null || form.getRequiredSkills().isEmpty()) {
                throw new IllegalArgumentException("表单模式下请至少填写岗位名称、岗位类别、年限要求、学历要求、核心职责和必备技能。");
            }
            return;
        }
        if (!StringUtils.hasText(request.getJdText())) {
            throw new IllegalArgumentException("自然语言模式下 JD 内容不能为空。");
        }
    }

    private JobJdPresetVO toVo(JobJdPresetDO record) {
        JobJdPresetVO vo = new JobJdPresetVO();
        vo.setId(record.getId());
        vo.setPresetName(record.getPresetName());
        vo.setJdText(record.getJdText());
        if (JobJdPresetCodec.isStructuredText(record.getJdText())) {
            vo.setInputMode("structured");
            vo.setStructuredForm(JobJdPresetCodec.parseStructuredText(record.getJdText()));
        } else {
            vo.setInputMode("free_text");
        }
        vo.setCreatedAt(record.getCreatedAt());
        vo.setUpdatedAt(record.getUpdatedAt());
        return vo;
    }

    private String resolvePresetName(JobJdPresetRequest request) {
        return request == null || !StringUtils.hasText(request.getPresetName())
                ? ""
                : request.getPresetName().trim();
    }

    private String resolveJdText(JobJdPresetRequest request) {
        if (isStructuredMode(request)) {
            return JobJdPresetCodec.buildStructuredText(request.getStructuredForm());
        }
        return request.getJdText().trim();
    }

    private boolean isStructuredMode(JobJdPresetRequest request) {
        return request != null && "structured".equalsIgnoreCase(request.getInputMode());
    }

    private void fillMissingTimestamps(JobJdPresetDO record) {
        if (record == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        if (record.getCreatedAt() == null) {
            record.setCreatedAt(now);
        }
        if (record.getUpdatedAt() == null) {
            record.setUpdatedAt(record.getCreatedAt());
        }
    }

    private void ensureUniquePresetName(Long interviewerId, Long presetId, String presetName) {
        JobJdPresetDO existing = jobJdPresetMapper.selectOne(
                new LambdaQueryWrapper<JobJdPresetDO>()
                        .eq(JobJdPresetDO::getInterviewerId, interviewerId)
                        .eq(JobJdPresetDO::getPresetName, presetName)
                        .last("LIMIT 1")
        );
        if (existing != null && (presetId == null || !presetId.equals(existing.getId()))) {
            throw new IllegalArgumentException("岗位 JD 名称已存在，请换一个名称。");
        }
    }
}
