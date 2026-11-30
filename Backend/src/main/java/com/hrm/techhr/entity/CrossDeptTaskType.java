package com.hrm.techhr.entity;

public enum CrossDeptTaskType {
    TECH_PREBOARDING_SETUP,         // HR -> Tech: Chuẩn bị môi trường Git/Jira & Buddy cho kỹ sư sắp nhận việc
    PROBATION_OFFICIAL_CONTRACT,    // Tech -> HR: Đạt thử việc -> Lập Hợp đồng Chính thức
    PROBATION_TERMINATION_REVIEW,   // Tech -> HR: Không đạt thử việc -> Xử lý kết thúc thử việc
    CONTRACT_ADDENDUM_REQUIRED,     // Tech -> HR: Thăng chức danh / điều chỉnh C&B -> Lập Phụ lục Hợp đồng
    TECH_OFFBOARDING_HANDOVER,      // HR -> Tech: Bàn giao dự án / Tech Lead / Mentor / Server trước khi nghỉ việc/chuyển phòng
    FINANCE_REQUISITION_BUDGET,     // Tech -> Finance: Thẩm định ngân sách quỹ lương Yêu cầu Tuyển dụng (Bước 2)
    FINANCE_PROJECT_COST_REVIEW,    // Tech -> Finance: Đối soát & xác nhận hạch toán giờ công/chi phí dự án tháng
    FINANCE_PAYROLL_SALARY_SYNC,    // Tech -> Finance: Đồng bộ quyết định tăng lương/phụ cấp vào kỳ lương hiệu lực
    FINANCE_CERT_REIMBURSEMENT,     // Tech -> Finance: Duyệt chi & hoàn ứng lệ phí Chứng chỉ Quốc tế
    SALES_PRESALES_REVIEW,          // Sales -> Tech: Thẩm định kỹ thuật & công suất Bench cho báo giá ngoài chuẩn
    SALES_CONTRACT_TO_PROJECT,      // Sales -> Tech: Bàn giao hợp đồng đã ký -> Khởi tạo Dự án & Sprints Agile
    SALES_SPRINT_ACCEPTANCE,        // Tech -> Sales: Bàn giao kết quả Sprint cho Kinh doanh / Khách hàng nghiệm thu
    SALES_CHANGE_REQUEST_REVIEW;    // Sales <-> Tech: Yêu cầu Thay đổi Phạm vi (Change Request) 2 chiều

    /**
     * Chỉ 5 loại tác vụ thuộc luồng phối hợp Công nghệ <-> Nhân sự (Onboarding, Thử việc, Phụ lục C&B, Bàn giao nghỉ việc).
     * Các tác vụ FINANCE_* và SALES_* có không gian làm việc riêng, không hiển thị trong Trung tâm Công nghệ <-> Nhân sự.
     */
    public boolean isTechHrTask() {
        return this == TECH_PREBOARDING_SETUP
                || this == PROBATION_OFFICIAL_CONTRACT
                || this == PROBATION_TERMINATION_REVIEW
                || this == CONTRACT_ADDENDUM_REQUIRED
                || this == TECH_OFFBOARDING_HANDOVER;
    }
}
