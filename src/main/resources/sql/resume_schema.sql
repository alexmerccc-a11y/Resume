CREATE TABLE IF NOT EXISTS interviewer_user (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(64) NOT NULL,
    password_hash VARCHAR(64) NOT NULL,
    display_name VARCHAR(64) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_interviewer_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO interviewer_user (username, password_hash, display_name)
SELECT 'interviewer1', MD5('123456'), '面试官A'
WHERE NOT EXISTS (SELECT 1 FROM interviewer_user WHERE username = 'interviewer1');

INSERT INTO interviewer_user (username, password_hash, display_name)
SELECT 'interviewer2', MD5('123456'), '面试官B'
WHERE NOT EXISTS (SELECT 1 FROM interviewer_user WHERE username = 'interviewer2');

CREATE TABLE IF NOT EXISTS job_jd_preset (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    interviewer_id BIGINT NOT NULL,
    preset_name VARCHAR(128) NOT NULL,
    jd_text MEDIUMTEXT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_job_jd_preset_user_name (interviewer_id, preset_name),
    INDEX idx_job_jd_preset_user (interviewer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS resume_record (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    interviewer_id BIGINT DEFAULT NULL,
    jd_preset_id BIGINT DEFAULT NULL,
    jd_preset_name VARCHAR(128) DEFAULT '',
    stored_file_name VARCHAR(255) NOT NULL,
    display_file_name VARCHAR(255) NOT NULL,
    candidate_name VARCHAR(100) DEFAULT '',
    education_degree VARCHAR(32) DEFAULT '',
    school_name VARCHAR(255) DEFAULT '',
    school_level VARCHAR(32) DEFAULT '',
    phone VARCHAR(64) DEFAULT '',
    email VARCHAR(128) DEFAULT '',
    linkedin VARCHAR(255) DEFAULT '',
    github VARCHAR(255) DEFAULT '',
    total_score DECIMAL(6, 2) DEFAULT 0,
    screening_conclusion VARCHAR(32) DEFAULT '',
    risk_level VARCHAR(16) DEFAULT '',
    interview_priority VARCHAR(16) DEFAULT '',
    overall_level VARCHAR(32) DEFAULT '',
    overall_evaluation TEXT,
    fit_summary TEXT,
    candidate_comment MEDIUMTEXT,
    work_years DECIMAL(6, 2) DEFAULT 0,
    education_content MEDIUMTEXT,
    experience_content MEDIUMTEXT,
    project_content MEDIUMTEXT,
    skills_content MEDIUMTEXT,
    certifications_content MEDIUMTEXT,
    achievements_content MEDIUMTEXT,
    candidate_snapshot_json MEDIUMTEXT,
    hard_requirement_checks_json MEDIUMTEXT,
    highlights_json MEDIUMTEXT,
    risk_points_json MEDIUMTEXT,
    interview_focus_json MEDIUMTEXT,
    interview_questions_json MEDIUMTEXT,
    next_steps_json MEDIUMTEXT,
    llm_analysis_json LONGTEXT,
    jd_text MEDIUMTEXT,
    raw_text LONGTEXT,
    normalized_text LONGTEXT,
    uploaded_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_resume_record_file_name (stored_file_name),
    INDEX idx_resume_record_interviewer (interviewer_id),
    INDEX idx_resume_record_jd (jd_preset_id),
    INDEX idx_resume_record_uploaded_at (uploaded_at),
    INDEX idx_resume_record_total_score (total_score),
    INDEX idx_resume_record_updated_at (updated_at),
    INDEX idx_resume_record_conclusion (screening_conclusion),
    INDEX idx_resume_record_risk (risk_level)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

SET @resume_interviewer_id_exists = (
    SELECT COUNT(1) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume_record' AND COLUMN_NAME = 'interviewer_id'
);
SET @resume_interviewer_id_sql = IF(
    @resume_interviewer_id_exists = 0,
    'ALTER TABLE resume_record ADD COLUMN interviewer_id BIGINT DEFAULT NULL',
    'SELECT 1'
);
PREPARE resume_interviewer_id_stmt FROM @resume_interviewer_id_sql;
EXECUTE resume_interviewer_id_stmt;
DEALLOCATE PREPARE resume_interviewer_id_stmt;

SET @resume_jd_preset_id_exists = (
    SELECT COUNT(1) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume_record' AND COLUMN_NAME = 'jd_preset_id'
);
SET @resume_jd_preset_id_sql = IF(
    @resume_jd_preset_id_exists = 0,
    'ALTER TABLE resume_record ADD COLUMN jd_preset_id BIGINT DEFAULT NULL',
    'SELECT 1'
);
PREPARE resume_jd_preset_id_stmt FROM @resume_jd_preset_id_sql;
EXECUTE resume_jd_preset_id_stmt;
DEALLOCATE PREPARE resume_jd_preset_id_stmt;

SET @resume_jd_preset_name_exists = (
    SELECT COUNT(1) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume_record' AND COLUMN_NAME = 'jd_preset_name'
);
SET @resume_jd_preset_name_sql = IF(
    @resume_jd_preset_name_exists = 0,
    'ALTER TABLE resume_record ADD COLUMN jd_preset_name VARCHAR(128) DEFAULT ''''',
    'SELECT 1'
);
PREPARE resume_jd_preset_name_stmt FROM @resume_jd_preset_name_sql;
EXECUTE resume_jd_preset_name_stmt;
DEALLOCATE PREPARE resume_jd_preset_name_stmt;

SET @resume_uploaded_at_exists = (
    SELECT COUNT(1) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume_record' AND COLUMN_NAME = 'uploaded_at'
);
SET @resume_uploaded_at_sql = IF(
    @resume_uploaded_at_exists = 0,
    'ALTER TABLE resume_record ADD COLUMN uploaded_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP',
    'SELECT 1'
);
PREPARE resume_uploaded_at_stmt FROM @resume_uploaded_at_sql;
EXECUTE resume_uploaded_at_stmt;
DEALLOCATE PREPARE resume_uploaded_at_stmt;

SET @resume_education_degree_exists = (
    SELECT COUNT(1) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume_record' AND COLUMN_NAME = 'education_degree'
);
SET @resume_education_degree_sql = IF(
    @resume_education_degree_exists = 0,
    'ALTER TABLE resume_record ADD COLUMN education_degree VARCHAR(32) DEFAULT ''''',
    'SELECT 1'
);
PREPARE resume_education_degree_stmt FROM @resume_education_degree_sql;
EXECUTE resume_education_degree_stmt;
DEALLOCATE PREPARE resume_education_degree_stmt;

SET @resume_school_name_exists = (
    SELECT COUNT(1) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume_record' AND COLUMN_NAME = 'school_name'
);
SET @resume_school_name_sql = IF(
    @resume_school_name_exists = 0,
    'ALTER TABLE resume_record ADD COLUMN school_name VARCHAR(255) DEFAULT ''''',
    'SELECT 1'
);
PREPARE resume_school_name_stmt FROM @resume_school_name_sql;
EXECUTE resume_school_name_stmt;
DEALLOCATE PREPARE resume_school_name_stmt;

SET @resume_school_level_exists = (
    SELECT COUNT(1) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume_record' AND COLUMN_NAME = 'school_level'
);
SET @resume_school_level_sql = IF(
    @resume_school_level_exists = 0,
    'ALTER TABLE resume_record ADD COLUMN school_level VARCHAR(32) DEFAULT ''''',
    'SELECT 1'
);
PREPARE resume_school_level_stmt FROM @resume_school_level_sql;
EXECUTE resume_school_level_stmt;
DEALLOCATE PREPARE resume_school_level_stmt;

SET @resume_content_type_exists = (
    SELECT COUNT(1) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume_record' AND COLUMN_NAME = 'resume_content_type'
);
SET @resume_content_type_sql = IF(
    @resume_content_type_exists > 0,
    'ALTER TABLE resume_record DROP COLUMN resume_content_type',
    'SELECT 1'
);
PREPARE resume_content_type_stmt FROM @resume_content_type_sql;
EXECUTE resume_content_type_stmt;
DEALLOCATE PREPARE resume_content_type_stmt;

SET @resume_file_size_exists = (
    SELECT COUNT(1) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume_record' AND COLUMN_NAME = 'resume_file_size'
);
SET @resume_file_size_sql = IF(
    @resume_file_size_exists > 0,
    'ALTER TABLE resume_record DROP COLUMN resume_file_size',
    'SELECT 1'
);
PREPARE resume_file_size_stmt FROM @resume_file_size_sql;
EXECUTE resume_file_size_stmt;
DEALLOCATE PREPARE resume_file_size_stmt;

SET @resume_file_data_exists = (
    SELECT COUNT(1) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'resume_record' AND COLUMN_NAME = 'resume_file_data'
);
SET @resume_file_data_sql = IF(
    @resume_file_data_exists > 0,
    'ALTER TABLE resume_record DROP COLUMN resume_file_data',
    'SELECT 1'
);
PREPARE resume_file_data_stmt FROM @resume_file_data_sql;
EXECUTE resume_file_data_stmt;
DEALLOCATE PREPARE resume_file_data_stmt;

CREATE TABLE IF NOT EXISTS resume_dimension_score (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    resume_id BIGINT NOT NULL,
    dimension_key VARCHAR(64) NOT NULL,
    dimension_label VARCHAR(64) NOT NULL,
    weight DECIMAL(10, 2) DEFAULT 0,
    score DECIMAL(10, 2) DEFAULT 0,
    details TEXT,
    sort_order INT DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_resume_dimension (resume_id, dimension_key),
    CONSTRAINT fk_resume_dimension_record FOREIGN KEY (resume_id) REFERENCES resume_record (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
