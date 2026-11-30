-- V34: Liên kết Nghiệp vụ Phòng Công nghệ <-> Phòng Kinh doanh + Agile Scrum (Sprint -> Milestone -> Task) & Change Request

-- 1. Liên kết TechProject với Hợp đồng thương mại & Bàn giao Kinh doanh
ALTER TABLE tech_projects
    ADD COLUMN sales_contract_id BIGINT NULL,
    ADD COLUMN sales_handover_id BIGINT NULL,
    ADD COLUMN client_name VARCHAR(200) NULL,
    ADD COLUMN contract_value DECIMAL(19,2) NULL,
    ADD COLUMN estimated_effort_days DECIMAL(10,2) NULL,
    ADD CONSTRAINT uk_tech_projects_sales_contract UNIQUE (sales_contract_id),
    ADD CONSTRAINT fk_tech_projects_sales_contract FOREIGN KEY (sales_contract_id) REFERENCES sales_contracts(id),
    ADD CONSTRAINT fk_tech_projects_sales_handover FOREIGN KEY (sales_handover_id) REFERENCES sales_handovers(id);

-- 2. Bảng Sprint Agile Scrum trong Dự án (CORE / CHANGE_REQUEST) + vòng lặp nghiệm thu với Kinh doanh
CREATE TABLE tech_project_sprints (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    project_id BIGINT NOT NULL,
    sprint_number INT NOT NULL,
    sprint_code VARCHAR(40) NOT NULL,
    name VARCHAR(150) NOT NULL,
    goal TEXT NULL,
    sprint_type VARCHAR(25) NOT NULL DEFAULT 'CORE',
    source_change_request_id BIGINT NULL,
    duration_weeks INT NOT NULL DEFAULT 2,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    planned_effort_days DECIMAL(10,2) NOT NULL DEFAULT 10.00,
    status VARCHAR(35) NOT NULL DEFAULT 'PLANNED',
    requires_client_acceptance BOOLEAN NOT NULL DEFAULT TRUE,
    ai_generated BOOLEAN NOT NULL DEFAULT FALSE,
    handover_note TEXT NULL,
    demo_url VARCHAR(500) NULL,
    handed_over_by BIGINT NULL,
    handed_over_at DATETIME(6) NULL,
    sales_acceptance_note TEXT NULL,
    client_acceptance_evidence VARCHAR(1000) NULL,
    accepted_by BIGINT NULL,
    accepted_at DATETIME(6) NULL,
    rework_count INT NOT NULL DEFAULT 0,
    created_by BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uk_tps_project_number (project_id, sprint_number),
    INDEX ix_tps_project_status (project_id, status),
    CONSTRAINT fk_tps_project FOREIGN KEY (project_id) REFERENCES tech_projects(id) ON DELETE CASCADE,
    CONSTRAINT fk_tps_creator FOREIGN KEY (created_by) REFERENCES users(id),
    CONSTRAINT fk_tps_handover_by FOREIGN KEY (handed_over_by) REFERENCES users(id),
    CONSTRAINT fk_tps_accepted_by FOREIGN KEY (accepted_by) REFERENCES users(id),
    CONSTRAINT ck_tps_dates CHECK (end_date >= start_date),
    CONSTRAINT ck_tps_effort CHECK (planned_effort_days > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 3. Gắn Milestone vào Sprint (nullable để tương thích ngược 100% dự án cũ không dùng Sprint)
ALTER TABLE tech_project_milestones
    ADD COLUMN sprint_id BIGINT NULL,
    ADD INDEX ix_tpm_sprint (sprint_id),
    ADD CONSTRAINT fk_tpm_sprint FOREIGN KEY (sprint_id) REFERENCES tech_project_sprints(id) ON DELETE SET NULL;

-- 4. Bảng Task con của Milestone (AI #2 gợi ý chia & phân công -> Kỹ sư thực hiện -> Tech Lead duyệt)
CREATE TABLE tech_milestone_tasks (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    milestone_id BIGINT NOT NULL,
    project_id BIGINT NOT NULL,
    assignee_id BIGINT NULL,
    title VARCHAR(200) NOT NULL,
    description TEXT NULL,
    required_role VARCHAR(30) NULL,
    priority VARCHAR(20) NOT NULL DEFAULT 'MEDIUM',
    estimated_hours DECIMAL(8,2) NOT NULL DEFAULT 4.00,
    due_date DATE NULL,
    status VARCHAR(25) NOT NULL DEFAULT 'TODO',
    deliverable_url VARCHAR(500) NULL,
    employee_note VARCHAR(1000) NULL,
    ai_generated BOOLEAN NOT NULL DEFAULT FALSE,
    ai_assignment_reason VARCHAR(500) NULL,
    submitted_for_review_at DATETIME(6) NULL,
    reviewed_by BIGINT NULL,
    reviewed_at DATETIME(6) NULL,
    review_note VARCHAR(1000) NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX ix_tmt_milestone (milestone_id),
    INDEX ix_tmt_project_assignee (project_id, assignee_id),
    INDEX ix_tmt_assignee_status (assignee_id, status),
    CONSTRAINT fk_tmt_milestone FOREIGN KEY (milestone_id) REFERENCES tech_project_milestones(id) ON DELETE CASCADE,
    CONSTRAINT fk_tmt_project FOREIGN KEY (project_id) REFERENCES tech_projects(id) ON DELETE CASCADE,
    CONSTRAINT fk_tmt_assignee FOREIGN KEY (assignee_id) REFERENCES users(id),
    CONSTRAINT fk_tmt_reviewer FOREIGN KEY (reviewed_by) REFERENCES users(id),
    CONSTRAINT fk_tmt_creator FOREIGN KEY (created_by) REFERENCES users(id),
    CONSTRAINT ck_tmt_hours CHECK (estimated_hours > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 5. Bảng Change Request (CR) 2 chiều giữa Kinh doanh & Công nghệ, gắn Sprint phát sinh & Sprint CR triển khai
CREATE TABLE tech_sales_change_requests (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    cr_code VARCHAR(30) NOT NULL UNIQUE,
    project_id BIGINT NOT NULL,
    sales_contract_id BIGINT NOT NULL,
    source_sprint_id BIGINT NULL,
    target_sprint_id BIGINT NULL,
    origin_dept VARCHAR(20) NOT NULL DEFAULT 'SALES',
    title VARCHAR(200) NOT NULL,
    description TEXT NOT NULL,
    reason_category VARCHAR(40) NOT NULL DEFAULT 'NEW_FEATURE',
    extra_effort_days DECIMAL(10,2) NULL,
    schedule_impact_days INT NOT NULL DEFAULT 0,
    tech_assessment_note VARCHAR(2000) NULL,
    estimated_extra_fee_vnd DECIMAL(19,2) NULL,
    status VARCHAR(35) NOT NULL DEFAULT 'PENDING_TECH_ESTIMATE',
    requested_by BIGINT NOT NULL,
    tech_estimator_id BIGINT NULL,
    sales_owner_id BIGINT NULL,
    sales_note VARCHAR(2000) NULL,
    client_approval_evidence VARCHAR(1000) NULL,
    applied_to_project BOOLEAN NOT NULL DEFAULT FALSE,
    decided_by BIGINT NULL,
    decided_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX ix_tscr_project (project_id),
    INDEX ix_tscr_contract (sales_contract_id),
    INDEX ix_tscr_status (status),
    CONSTRAINT fk_tscr_project FOREIGN KEY (project_id) REFERENCES tech_projects(id) ON DELETE CASCADE,
    CONSTRAINT fk_tscr_contract FOREIGN KEY (sales_contract_id) REFERENCES sales_contracts(id),
    CONSTRAINT fk_tscr_source_sprint FOREIGN KEY (source_sprint_id) REFERENCES tech_project_sprints(id) ON DELETE SET NULL,
    CONSTRAINT fk_tscr_target_sprint FOREIGN KEY (target_sprint_id) REFERENCES tech_project_sprints(id) ON DELETE SET NULL,
    CONSTRAINT fk_tscr_requester FOREIGN KEY (requested_by) REFERENCES users(id),
    CONSTRAINT fk_tscr_estimator FOREIGN KEY (tech_estimator_id) REFERENCES users(id),
    CONSTRAINT fk_tscr_sales_owner FOREIGN KEY (sales_owner_id) REFERENCES users(id),
    CONSTRAINT fk_tscr_decider FOREIGN KEY (decided_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE tech_project_sprints
    ADD CONSTRAINT fk_tps_source_cr FOREIGN KEY (source_change_request_id) REFERENCES tech_sales_change_requests(id) ON DELETE SET NULL;
