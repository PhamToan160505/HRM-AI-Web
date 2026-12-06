-- V42: Tính năng Ghim nhóm cá nhân (Personal Pin Group)
-- Lưu trực tiếp trên bảng chat_group_members theo cặp (group_id, user_id),
-- đảm bảo việc ghim nhóm chỉ có tác dụng trên Dashboard của từng cá nhân và không ảnh hưởng người khác.

ALTER TABLE chat_group_members
    ADD COLUMN is_pinned BIT(1) NOT NULL DEFAULT 0 AFTER last_read_message_id,
    ADD COLUMN pinned_at DATETIME(6) NULL AFTER is_pinned;

CREATE INDEX idx_cgm_user_pinned ON chat_group_members (user_id, is_pinned, pinned_at);
