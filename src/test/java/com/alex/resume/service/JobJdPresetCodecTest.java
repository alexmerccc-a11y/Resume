package com.alex.resume.service;

import com.alex.resume.model.JobJdStructuredForm;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class JobJdPresetCodecTest {

    @Test
    void shouldBuildStructuredTextFromForm() {
        JobJdStructuredForm form = new JobJdStructuredForm();
        form.setJobTitle("JAVA后端开发工程师");
        form.setJobCategory("后端开发");
        form.setYearsRequirement("3-5年");
        form.setEducationRequirement("本科及以上");
        form.setResponsibilities(Arrays.asList("负责接口开发与联调", "参与业务系统模块设计与维护"));
        form.setRequiredSkills(Arrays.asList("Java", "Spring Boot", "MySQL", "Linux"));
        form.setBonusSkills(Arrays.asList("Redis", "Docker"));
        form.setBusinessScenarios(Arrays.asList("中后台系统", "制造业"));
        form.setProjectComplexities(Arrays.asList("高并发", "复杂业务流程"));
        form.setCertifications(Collections.singletonList("软考"));
        form.setNotes("有制造业MES经验优先");

        String text = JobJdPresetCodec.buildStructuredText(form);

        assertTrue(text.contains("【JD录入方式】表单"));
        assertTrue(text.contains("【岗位名称】JAVA后端开发工程师"));
        assertTrue(text.contains("【岗位类别】后端开发"));
        assertTrue(text.contains("【必备技能】"));
        assertTrue(text.contains("- Java"));
        assertTrue(text.contains("【补充说明】"));
        assertTrue(text.contains("有制造业MES经验优先"));
    }

    @Test
    void shouldParseStructuredTextBackToForm() {
        String text = ""
                + "【JD录入方式】表单\n"
                + "【岗位名称】测试工程师\n"
                + "【岗位类别】测试开发\n"
                + "【年限要求】1-3年\n"
                + "【学历要求】本科及以上\n"
                + "【核心职责】\n"
                + "- 负责接口测试\n"
                + "- 跟进缺陷闭环\n"
                + "【必备技能】\n"
                + "- Postman\n"
                + "- JMeter\n"
                + "【加分项】\n"
                + "- 自动化测试\n"
                + "【业务场景】\n"
                + "- 中后台系统\n"
                + "【项目复杂度】\n"
                + "- 多系统联调\n"
                + "【证书/奖项】\n"
                + "- 软考\n"
                + "【补充说明】\n"
                + "有制造业经验优先\n";

        JobJdStructuredForm form = JobJdPresetCodec.parseStructuredText(text);

        assertEquals("测试工程师", form.getJobTitle());
        assertEquals("测试开发", form.getJobCategory());
        assertEquals("1-3年", form.getYearsRequirement());
        assertEquals("本科及以上", form.getEducationRequirement());
        assertEquals(Arrays.asList("负责接口测试", "跟进缺陷闭环"), form.getResponsibilities());
        assertEquals(Arrays.asList("Postman", "JMeter"), form.getRequiredSkills());
        assertEquals(Collections.singletonList("自动化测试"), form.getBonusSkills());
        assertEquals(Collections.singletonList("中后台系统"), form.getBusinessScenarios());
        assertEquals(Collections.singletonList("多系统联调"), form.getProjectComplexities());
        assertEquals(Collections.singletonList("软考"), form.getCertifications());
        assertEquals("有制造业经验优先", form.getNotes());
    }

    @Test
    void shouldDetectStructuredText() {
        assertTrue(JobJdPresetCodec.isStructuredText("【JD录入方式】表单\n【岗位名称】测试工程师"));
        assertFalse(JobJdPresetCodec.isStructuredText("岗位职责：负责测试。任职要求：会JMeter。"));
    }
}
