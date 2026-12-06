-- V41: Nâng cấp toàn diện Tab Thảo luận theo phong cách Zalo PC
-- Hỗ trợ: Trả lời trích dẫn (Reply), Đính kèm Ảnh/File, Ghim tin nhắn (Pin),
-- Thả cảm xúc (Reactions), Bình chọn (Poll) và Tin nhắn hệ thống.

ALTER TABLE group_messages
    ADD COLUMN message_type VARCHAR(20) NOT NULL DEFAULT 'TEXT' AFTER is_ai,
    ADD COLUMN reply_to_message_id BIGINT NULL AFTER content,
    ADD COLUMN attachment_url VARCHAR(500) NULL AFTER reply_to_message_id,
    ADD COLUMN attachment_name VARCHAR(255) NULL AFTER attachment_url,
    ADD COLUMN attachment_type VARCHAR(120) NULL AFTER attachment_name,
    ADD COLUMN attachment_size BIGINT NULL AFTER attachment_type,
    ADD COLUMN is_pinned BIT(1) NOT NULL DEFAULT 0 AFTER deleted_by_sender,
    ADD COLUMN pinned_by BIGINT NULL AFTER is_pinned,
    ADD COLUMN pinned_at DATETIME(6) NULL AFTER pinned_by;

CREATE INDEX idx_gm_group_created ON group_messages (group_id, created_at);
CREATE INDEX idx_gm_group_pinned ON group_messages (group_id, is_pinned);
CREATE INDEX idx_gm_group_type ON group_messages (group_id, message_type);

CREATE TABLE IF NOT EXISTS group_message_reactions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    message_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    emoji VARCHAR(16) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uk_gmr_msg_user_emoji UNIQUE (message_id, user_id, emoji),
    CONSTRAINT fk_gmr_message FOREIGN KEY (message_id) REFERENCES group_messages(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_gmr_message ON group_message_reactions (message_id);

CREATE TABLE IF NOT EXISTS group_polls (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    group_id BIGINT NOT NULL,
    message_id BIGINT NOT NULL,
    question VARCHAR(500) NOT NULL,
    created_by BIGINT NOT NULL,
    allow_multiple BIT(1) NOT NULL DEFAULT 0,
    is_closed BIT(1) NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    closed_at DATETIME(6) NULL,
    CONSTRAINT uk_gp_message UNIQUE (message_id),
    CONSTRAINT fk_gp_group FOREIGN KEY (group_id) REFERENCES chat_groups(id) ON DELETE CASCADE,
    CONSTRAINT fk_gp_message FOREIGN KEY (message_id) REFERENCES group_messages(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_gp_group ON group_polls (group_id, created_at);

CREATE TABLE IF NOT EXISTS group_poll_options (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    poll_id BIGINT NOT NULL,
    option_text VARCHAR(255) NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    CONSTRAINT fk_gpo_poll FOREIGN KEY (poll_id) REFERENCES group_polls(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS group_poll_votes (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    poll_id BIGINT NOT NULL,
    option_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uk_gpv_option_user UNIQUE (option_id, user_id),
    CONSTRAINT fk_gpv_poll FOREIGN KEY (poll_id) REFERENCES group_polls(id) ON DELETE CASCADE,
    CONSTRAINT fk_gpv_option FOREIGN KEY (option_id) REFERENCES group_poll_options(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_gpv_poll ON group_poll_votes (poll_id);
