-- V36: Liên kết tùy chọn giữa Nhật ký Giờ công (tech_worklogs) và Task con trong Sprint (tech_milestone_tasks)
-- Cho phép hiển thị chính xác tổng giờ công đã log trên từng Task Sprint (VD: Đã log 4h / 16h)
ALTER TABLE tech_worklogs
    ADD COLUMN task_id BIGINT NULL AFTER milestone_id,
    ADD INDEX ix_tw_task (task_id),
    ADD CONSTRAINT fk_tw_task FOREIGN KEY (task_id) REFERENCES tech_milestone_tasks(id) ON DELETE SET NULL;
