-- Bảng quản lý Yêu cầu xin cấp nhân sự cho Dự án Công nghệ (Tech Lead -> Trưởng phòng / Giám đốc Công nghệ)
CREATE TABLE IF NOT EXISTS tech_project_staffing_requests (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    request_code VARCHAR(30) NOT NULL UNIQUE,
    project_id BIGINT NOT NULL,
    requester_id BIGINT NOT NULL,
    requested_role VARCHAR(30) NOT NULL,
    quantity INT NOT NULL DEFAULT 1,
    allocation_percent INT NOT NULL DEFAULT 50,
    min_proficiency_level VARCHAR(20) NULL,
    required_skill_ids_json TEXT NULL,
    urgency VARCHAR(20) NOT NULL DEFAULT 'NORMAL',
    needed_by_date DATE NULL,
    reason TEXT NOT NULL,
    status VARCHAR(25) NOT NULL DEFAULT 'PENDING',
    reviewer_id BIGINT NULL,
    reviewed_at DATETIME NULL,
    review_note TEXT NULL,
    assigned_user_ids_json TEXT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_tpsr_project FOREIGN KEY (project_id) REFERENCES tech_projects(id) ON DELETE CASCADE,
    CONSTRAINT fk_tpsr_requester FOREIGN KEY (requester_id) REFERENCES users(id),
    CONSTRAINT fk_tpsr_reviewer FOREIGN KEY (reviewer_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_tpsr_project_status ON tech_project_staffing_requests (project_id, status);
CREATE INDEX idx_tpsr_status_created ON tech_project_staffing_requests (status, created_at);
CREATE INDEX idx_tpsr_requester ON tech_project_staffing_requests (requester_id);
