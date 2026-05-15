package com.alex.resume.controller;

import com.alex.resume.model.ApiResponse;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void shouldTranslateDuplicatePresetNameToFriendlyMessage() {
        DuplicateKeyException ex = new DuplicateKeyException(
                "Duplicate entry '1-JAVA开发' for key 'job_jd_preset.uk_job_jd_preset_user_name'"
        );

        ResponseEntity<ApiResponse<Void>> response = handler.handleDataIntegrity(ex);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertFalse(response.getBody().isSuccess());
        assertEquals("岗位 JD 名称已存在，请换一个名称。", response.getBody().getMessage());
    }
}
