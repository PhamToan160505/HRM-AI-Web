-- V38: Lưu trữ tệp tài liệu mô tả chi tiết cho Yêu cầu Thay đổi Phạm vi (Change Request)
-- Tự động trích xuất toàn văn (.docx, .pdf, .txt, .md) làm ngữ cảnh chuẩn cho AI chia Sprint CR, DoD và Task
ALTER TABLE tech_sales_change_requests
    ADD COLUMN req_doc_file_name VARCHAR(255) NULL AFTER description,
    ADD COLUMN req_doc_content_type VARCHAR(150) NULL AFTER req_doc_file_name,
    ADD COLUMN req_doc_file_size BIGINT NULL AFTER req_doc_content_type,
    ADD COLUMN req_doc_bytes LONGBLOB NULL AFTER req_doc_file_size,
    ADD COLUMN req_doc_extracted_text MEDIUMTEXT NULL AFTER req_doc_bytes,
    ADD COLUMN req_doc_char_count INT NOT NULL DEFAULT 0 AFTER req_doc_extracted_text,
    ADD COLUMN req_doc_scanned_pdf BOOLEAN NOT NULL DEFAULT FALSE AFTER req_doc_char_count;
