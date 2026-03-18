package com.alex.resume.service;

import com.alex.resume.entity.JobJdPresetDO;
import com.alex.resume.mapper.JobJdPresetMapper;
import com.alex.resume.model.JobJdPresetRequest;
import com.alex.resume.model.ForbiddenException;
import com.alex.resume.vo.JobJdPresetVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.time.LocalDateTime;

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
        List<JobJdPresetVO> result = new ArrayList<>();
        for (JobJdPresetDO record : records) {
            result.add(toVo(record));
        }
        return result;
    }

    @Transactional
    public JobJdPresetVO save(Long interviewerId, Long presetId, JobJdPresetRequest request) {
        validateRequest(request);
        JobJdPresetDO record;
        if (presetId == null) {
            record = new JobJdPresetDO();
            record.setInterviewerId(interviewerId);
            record.setPresetName(request.getPresetName().trim());
            record.setJdText(request.getJdText().trim());
            jobJdPresetMapper.insert(record);
            JobJdPresetDO persisted = requireOwnedPreset(interviewerId, record.getId());
            fillMissingTimestamps(persisted);
            return toVo(persisted);
        }

        record = requireOwnedPreset(interviewerId, presetId);
        record.setPresetName(request.getPresetName().trim());
        record.setJdText(request.getJdText().trim());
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
        if (request == null || !StringUtils.hasText(request.getPresetName()) || !StringUtils.hasText(request.getJdText())) {
            throw new IllegalArgumentException("岗位名称和 JD 内容不能为空。");
        }
    }

    private JobJdPresetVO toVo(JobJdPresetDO record) {
        JobJdPresetVO vo = new JobJdPresetVO();
        vo.setId(record.getId());
        vo.setPresetName(record.getPresetName());
        vo.setJdText(record.getJdText());
        vo.setCreatedAt(record.getCreatedAt());
        vo.setUpdatedAt(record.getUpdatedAt());
        return vo;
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
}
