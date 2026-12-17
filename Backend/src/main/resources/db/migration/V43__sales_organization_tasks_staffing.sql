-- V43: Phân quyền theo chức danh/đội nhóm Kinh doanh, Giao việc nội bộ & KPI tải công việc,
-- và Yêu cầu nhân sự liên kết trực tiếp luồng Tuyển dụng (JobRequisition 3 cấp).

CREATE TABLE sales_teams (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    department_id BIGINT NOT NULL,
    code VARCHAR(40) NOT NULL,
    name VARCHAR(150) NOT NULL,
    lead_user_id BIGINT NULL,
    description VARCHAR(1000) NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uk_sales_teams_dept_code (department_id, code),
    UNIQUE KEY uk_sales_teams_dept_name (department_id, name),
    INDEX ix_sales_teams_lead (lead_user_id),
    CONSTRAINT fk_sales_teams_dept FOREIGN KEY (department_id) REFERENCES departments(id),
    CONSTRAINT fk_sales_teams_lead FOREIGN KEY (lead_user_id) REFERENCES users(id),
    CONSTRAINT fk_sales_teams_creator FOREIGN KEY (created_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sales_member_profiles (
    user_id BIGINT PRIMARY KEY,
    department_id BIGINT NOT NULL,
    team_id BIGINT NULL,
    sales_title VARCHAR(40) NOT NULL DEFAULT 'ACCOUNT_EXECUTIVE',
    monthly_revenue_target DECIMAL(19,2) NOT NULL DEFAULT 0.00,
    max_active_customers INT NOT NULL DEFAULT 20,
    can_manage_customers BOOLEAN NOT NULL DEFAULT TRUE,
    can_create_quotations BOOLEAN NOT NULL DEFAULT TRUE,
    can_create_contracts BOOLEAN NOT NULL DEFAULT TRUE,
    can_send_handovers BOOLEAN NOT NULL DEFAULT TRUE,
    can_assign_tasks BOOLEAN NOT NULL DEFAULT FALSE,
    updated_by BIGINT NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX ix_sales_profiles_dept_team (department_id, team_id),
    CONSTRAINT fk_sales_profiles_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_sales_profiles_dept FOREIGN KEY (department_id) REFERENCES departments(id),
    CONSTRAINT fk_sales_profiles_team FOREIGN KEY (team_id) REFERENCES sales_teams(id) ON DELETE SET NULL,
    CONSTRAINT fk_sales_profiles_updater FOREIGN KEY (updated_by) REFERENCES users(id),
    CONSTRAINT ck_sales_profile_title CHECK (sales_title IN (
        'SDR', 'ACCOUNT_EXECUTIVE', 'KEY_ACCOUNT_MANAGER', 'SALES_OPS',
        'SALES_TEAM_LEAD', 'SALES_MANAGER', 'SALES_DIRECTOR'
    )),
    CONSTRAINT ck_sales_profile_limits CHECK (monthly_revenue_target >= 0 AND max_active_customers > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sales_tasks (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    department_id BIGINT NOT NULL,
    team_id BIGINT NULL,
    customer_id BIGINT NULL,
    opportunity_id BIGINT NULL,
    title VARCHAR(200) NOT NULL,
    description TEXT NULL,
    task_type VARCHAR(30) NOT NULL DEFAULT 'FOLLOW_UP',
    priority VARCHAR(20) NOT NULL DEFAULT 'MEDIUM',
    status VARCHAR(25) NOT NULL DEFAULT 'TODO',
    assignee_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    due_date DATE NOT NULL,
    result_note TEXT NULL,
    review_note VARCHAR(1000) NULL,
    reviewed_by BIGINT NULL,
    completed_at DATETIME(6) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX ix_sales_tasks_dept_status (department_id, status),
    INDEX ix_sales_tasks_assignee_status (assignee_id, status),
    INDEX ix_sales_tasks_team (team_id),
    CONSTRAINT fk_sales_tasks_dept FOREIGN KEY (department_id) REFERENCES departments(id),
    CONSTRAINT fk_sales_tasks_team FOREIGN KEY (team_id) REFERENCES sales_teams(id) ON DELETE SET NULL,
    CONSTRAINT fk_sales_tasks_customer FOREIGN KEY (customer_id) REFERENCES sales_customers(id) ON DELETE SET NULL,
    CONSTRAINT fk_sales_tasks_opportunity FOREIGN KEY (opportunity_id) REFERENCES sales_opportunities(id) ON DELETE SET NULL,
    CONSTRAINT fk_sales_tasks_assignee FOREIGN KEY (assignee_id) REFERENCES users(id),
    CONSTRAINT fk_sales_tasks_creator FOREIGN KEY (created_by) REFERENCES users(id),
    CONSTRAINT fk_sales_tasks_reviewer FOREIGN KEY (reviewed_by) REFERENCES users(id),
    CONSTRAINT ck_sales_task_type CHECK (task_type IN (
        'PROSPECTING', 'FOLLOW_UP', 'PROPOSAL', 'NEGOTIATION', 'CONTRACT', 'HANDOVER', 'OTHER'
    )),
    CONSTRAINT ck_sales_task_priority CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT')),
    CONSTRAINT ck_sales_task_status CHECK (status IN ('TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sales_staffing_requests (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    request_code VARCHAR(40) NOT NULL UNIQUE,
    department_id BIGINT NOT NULL,
    team_id BIGINT NULL,
    title VARCHAR(200) NOT NULL,
    sales_title_needed VARCHAR(40) NOT NULL DEFAULT 'ACCOUNT_EXECUTIVE',
    quantity INT NOT NULL DEFAULT 1,
    urgency VARCHAR(20) NOT NULL DEFAULT 'NORMAL',
    reason TEXT NOT NULL,
    status VARCHAR(35) NOT NULL DEFAULT 'PENDING',
    requested_by BIGINT NOT NULL,
    decided_by BIGINT NULL,
    decision_note VARCHAR(1000) NULL,
    linked_requisition_id BIGINT NULL,
    decided_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX ix_sales_staffing_dept_status (department_id, status),
    CONSTRAINT fk_sales_staffing_dept FOREIGN KEY (department_id) REFERENCES departments(id),
    CONSTRAINT fk_sales_staffing_team FOREIGN KEY (team_id) REFERENCES sales_teams(id) ON DELETE SET NULL,
    CONSTRAINT fk_sales_staffing_requester FOREIGN KEY (requested_by) REFERENCES users(id),
    CONSTRAINT fk_sales_staffing_decider FOREIGN KEY (decided_by) REFERENCES users(id),
    CONSTRAINT fk_sales_staffing_requisition FOREIGN KEY (linked_requisition_id) REFERENCES job_requisitions(id) ON DELETE SET NULL,
    CONSTRAINT ck_sales_staffing_qty CHECK (quantity > 0),
    CONSTRAINT ck_sales_staffing_urgency CHECK (urgency IN ('LOW', 'NORMAL', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_sales_staffing_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CONVERTED_TO_REQUISITION')),
    CONSTRAINT ck_sales_staffing_title CHECK (sales_title_needed IN (
        'SDR', 'ACCOUNT_EXECUTIVE', 'KEY_ACCOUNT_MANAGER', 'SALES_OPS',
        'SALES_TEAM_LEAD', 'SALES_MANAGER', 'SALES_DIRECTOR'
    ))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
