-- V35: Lưu trữ tài liệu Phạm vi/BRD (từ Phòng Kinh doanh khi bàn giao) và Tài liệu đặc tả kỹ thuật SRS (từ Phòng Công nghệ khi lập kế hoạch AI Sprint)
CREATE TABLE tech_sales_handover_documents (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    handover_id BIGINT NOT NULL,
    contract_id BIGINT NOT NULL,
    origin_dept VARCHAR(20) NOT NULL COMMENT 'SALES | TECHNICAL',
    doc_category VARCHAR(30) NOT NULL DEFAULT 'SCOPE_BRD' COMMENT 'SCOPE_BRD | TECH_SRS | ARCHITECTURE | OTHER',
    file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(150) NULL,
    file_size_bytes BIGINT NOT NULL DEFAULT 0,
    file_bytes LONGBLOB NOT NULL,
    extracted_text MEDIUMTEXT NULL,
    extracted_char_count INT NOT NULL DEFAULT 0,
    is_scanned_pdf BOOLEAN NOT NULL DEFAULT FALSE,
    note VARCHAR(500) NULL,
    uploaded_by BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX ix_tshd_handover (handover_id),
    INDEX ix_tshd_contract (contract_id),
    CONSTRAINT fk_tshd_handover FOREIGN KEY (handover_id) REFERENCES sales_handovers(id) ON DELETE CASCADE,
    CONSTRAINT fk_tshd_contract FOREIGN KEY (contract_id) REFERENCES sales_contracts(id) ON DELETE CASCADE,
    CONSTRAINT fk_tshd_uploader FOREIGN KEY (uploaded_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
