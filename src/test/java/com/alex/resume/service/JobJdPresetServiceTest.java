package com.alex.resume.service;

import com.alex.resume.entity.JobJdPresetDO;
import com.alex.resume.mapper.JobJdPresetMapper;
import com.alex.resume.model.JobJdPresetRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JobJdPresetServiceTest {

    @Mock
    private JobJdPresetMapper jobJdPresetMapper;

    @InjectMocks
    private JobJdPresetService jobJdPresetService;

    @Test
    void shouldRejectDuplicatePresetNameBeforeInsert() {
        JobJdPresetRequest request = new JobJdPresetRequest();
        request.setPresetName("JAVA开发");
        request.setInputMode("free_text");
        request.setJdText("负责 Java 后端开发");

        JobJdPresetDO existing = new JobJdPresetDO();
        existing.setId(99L);
        existing.setInterviewerId(1L);
        existing.setPresetName("JAVA开发");
        when(jobJdPresetMapper.selectOne(any())).thenReturn(existing);

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> jobJdPresetService.save(1L, null, request)
        );

        assertEquals("岗位 JD 名称已存在，请换一个名称。", ex.getMessage());
        verify(jobJdPresetMapper, never()).insert(any(JobJdPresetDO.class));
    }
}
