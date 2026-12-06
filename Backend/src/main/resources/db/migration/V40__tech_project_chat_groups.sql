-- V40: Mở rộng phân hệ Thảo luận nhóm hỗ trợ Nhóm Dự án Công nghệ (ChatGroupType.PROJECT)
-- Mỗi dự án Công nghệ liên kết tối đa 1 nhóm thảo luận riêng (tech_project_id UNIQUE)
ALTER TABLE chat_groups
    MODIFY COLUMN type ENUM('DEPARTMENT', 'EXECUTIVE', 'PROJECT') NOT NULL,
    ADD COLUMN tech_project_id BIGINT NULL AFTER department_id,
    ADD UNIQUE KEY uk_chat_groups_tech_project (tech_project_id),
    ADD CONSTRAINT fk_chat_groups_tech_project FOREIGN KEY (tech_project_id) REFERENCES tech_projects(id) ON DELETE CASCADE;
