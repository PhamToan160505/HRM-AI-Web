package com.hrm.ai.service;

import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.entity.User;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.tech.security.TechAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;

/**
 * Bản đồ điều hướng chuẩn hóa 100% theo giao diện thực tế (AppLayout.jsx & các trang nghiệp vụ)
 * dùng chung cho cả 3 con AI (AI Chatbot, @AI-pv, @AI-pl) ở cả chế độ Gemini Online và Fallback cục bộ.
 *
 * Nguyên tắc cốt lõi:
 * - Không bao giờ tự bịa dữ liệu hay trả lời sai rằng "hệ thống HRM AI chưa có chức năng này".
 * - Khi câu hỏi yêu cầu dữ liệu chi tiết chưa được cài đặt Tool cho AI, luôn trả lời đúng mẫu chuẩn
 *   và chỉ dẫn chính xác tới đúng mục con & đúng Tab trên giao diện của vai trò người hỏi.
 */
@Component
@RequiredArgsConstructor
public class HrmNavigationGuide {

    private final DepartmentRepository departmentRepository;

    public record TabPointer(String topicLabel, String subSection, String tabName) {
        public String toGuidanceSentence() {
            if (subSection != null && !subSection.isBlank()) {
                return String.format(
                        "Hiện tại hệ thống AI chưa được cài đặt dữ liệu về vấn đề này (%s). "
                                + "Anh/chị có thể đến phần **%s** trong **Tab %s** để xem dữ liệu chi tiết.",
                        topicLabel, subSection, tabName
                );
            }
            return String.format(
                    "Hiện tại hệ thống AI chưa được cài đặt dữ liệu về vấn đề này (%s). "
                            + "Anh/chị có thể đến **Tab %s** để xem dữ liệu chi tiết.",
                    topicLabel, tabName
            );
        }
    }

    /**
     * Khối hướng dẫn chống bịa đặt & Bản đồ các Tab chính xác theo vai trò người dùng
     * để nhúng trực tiếp vào System Prompt của Gemini (AI Chatbot, @AI-pv, @AI-pl).
     */
    public String buildSystemPromptNavigationBlock(User user) {
        Role role = user != null && user.getRole() != null ? user.getRole() : Role.NHAN_VIEN;
        String deptName = resolveDepartmentName(user);
        boolean isTech = TechAccess.isTechDepartmentName(deptName);
        boolean isFinance = isFinanceDept(deptName);
        boolean isHr = isHrDept(deptName);
        boolean isSales = isSalesDept(deptName);
        boolean isExecOrAdmin = role == Role.CEO || role == Role.ADMIN;
        boolean isManagerOrDirector = role == Role.TRUONG_PHONG || role == Role.GIAM_DOC_PHONG_BAN;

        StringBuilder sb = new StringBuilder();
        sb.append("\nQUY TẮC ƯU TIÊN SỐ 0 — PHÂN QUYỀN & BẢO MẬT THÔNG TIN LƯƠNG, TÀI CHÍNH NỘI BỘ (TRÊN TẤT CẢ MỌI QUY TẮC KHÁC):\n");
        sb.append("0. Phân cấp quyền xem hồ sơ & lương trong HRM AI: ADMIN > CEO > GIAM_DOC_PHONG_BAN > TRUONG_PHONG > NHAN_VIEN.\n");
        sb.append("   - NHAN_VIEN chỉ được xem dữ liệu cá nhân của CHÍNH MÌNH (trong chế độ riêng tư), KHÔNG xem được thông tin cá nhân/mã NV/lương của người khác.\n");
        sb.append("   - TRUONG_PHONG chỉ xem được hồ sơ của NHAN_VIEN cùng phòng ban — TUYỆT ĐỐI KHÔNG xem được mã nhân viên, hồ sơ hay lương của GIAM_DOC_PHONG_BAN, CEO, ADMIN hay Trưởng phòng khác.\n");
        sb.append("   - GIAM_DOC_PHONG_BAN chỉ xem được TRUONG_PHONG và NHAN_VIEN cùng phòng ban — KHÔNG xem được CEO hay Giám đốc phòng khác.\n");
        sb.append("   - Nếu câu hỏi vi phạm phân quyền trên -> BẮT BUỘC từ chối thẳng ('Truy cập bị từ chối') và TUYỆT ĐỐI KHÔNG chỉ dẫn người dùng vào Tab Nhân sự hay Tab Lương!\n");
        sb.append("\nQUY TẮC CHỐNG BỊA ĐẶT & CHỈ DẪN ĐÚNG TAB (CHỈ ÁP DỤNG KHI NGƯỜI DÙNG CÓ QUYỀN XEM):\n");
        sb.append("1. TUYỆT ĐỐI KHÔNG tự bịa số liệu, không đoán mò và KHÔNG BAO GIỜ nói sai rằng 'hệ thống HRM AI chưa tích hợp/không lưu trữ tính năng này', 'qua API này', hay 'hãy liên hệ phòng HR' khi tính năng đó ĐANG CÓ SẴN trên giao diện HRM AI!\n");
        sb.append("2. Nếu người dùng hỏi dữ liệu chi tiết chưa có Function Tool truy vấn trực tiếp, BẮT BUỘC trả lời đúng mẫu chuẩn sau (thay tên phần và tên Tab chính xác theo bản đồ bên dưới):\n");
        sb.append("   \"Hiện tại hệ thống AI chưa được cài đặt dữ liệu về vấn đề này. Anh/chị có thể đến phần [Tên phần/mục con] trong Tab [Tên Tab] để xem dữ liệu chi tiết.\"\n");
        sb.append("3. Nếu câu hỏi có 2 vế (1 vế CÓ Tool dữ liệu + 1 vế CHƯA có Tool dữ liệu — VD: hỏi số lượng kỹ sư VÀ ma trận năng lực từng kỹ sư): hãy trả lời chính xác vế có dữ liệu từ Tool trước, rồi áp dụng đúng mẫu chuẩn ở mục 2 cho vế chưa có dữ liệu AI.\n");
        sb.append("4. BẢN ĐỒ CÁC TAB THỰC TẾ TRÊN GIAO DIỆN CỦA NGƯỜI DÙNG HIỆN TẠI:\n");

        if (isExecOrAdmin || (isTech && isManagerOrDirector)) {
            String evalSubTab = (role == Role.CEO) ? "Đánh giá & Phê duyệt" : "Đánh giá & Nâng bậc";
            sb.append("   - Tab **Dự án công nghệ** gồm 5 phần:\n");
            sb.append("     + **Danh mục Dự án**: danh sách dự án, bấm vào từng dự án để xem Trang Chi tiết Dự án (Sprint, Milestone, Checklist DoD, Task, Tài liệu Kiến trúc, Môi trường triển khai & Nhật ký Deploy, Đội ngũ kỹ thuật).\n");
            sb.append("     + **Công suất & Bench**: % tải từng kỹ sư, biểu đồ công suất, danh sách ghế chờ (Bench), kỹ sư Pre-boarding & kiểm tra bàn giao Offboarding.\n");
            sb.append("     + **Ma trận Năng lực**: ma trận kỹ năng từng kỹ sư (Fresher -> Expert), xác thực kỹ năng, Smart Skill Matcher, Chứng chỉ quốc tế & Chương trình Kèm cặp 1-1 (Mentorship).\n");
            sb.append("     + **Giờ công & Hiệu suất**: nhật ký giờ công (Worklog) chi tiết, cảnh báo đối chiếu chấm công/WFH, đối soát FTE & xuất báo cáo Excel.\n");
            sb.append("     + **").append(evalSubTab).append("**: kỳ đánh giá hiệu suất 60/40 (Telemetry + Định tính), xếp loại S/A/B/C/D, đề xuất nâng bậc kỹ năng & lộ trình nghề nghiệp.\n");
        } else if (isTech) {
            sb.append("   - Tab **Dự án của tôi** gồm 5 phần:\n");
            sb.append("     + **Dự án đang tham gia**: dự án được phân bổ, vai trò, đồng đội, tạo/mở nhóm chat và trang Chi tiết Dự án (Sprint, Milestone, Checklist DoD, Tài liệu Kiến trúc, Môi trường triển khai).\n");
            sb.append("     + **Quản lý Task**: bảng Kanban 4 cột kiểu Trello cho nhiệm vụ Sprint cá nhân.\n");
            sb.append("     + **Nhật ký Giờ công**: ghi nhận & theo dõi trạng thái duyệt giờ công (Worklog) hàng ngày.\n");
            sb.append("     + **Hồ sơ Năng lực Kỹ thuật**: khai báo kỹ năng cá nhân, biểu đồ Radar 6 chiều, quản lý Chứng chỉ quốc tế & đề xuất hoàn ứng lệ phí chứng chỉ.\n");
            sb.append("     + **Đánh giá & Lộ trình**: tự đánh giá hiệu suất, đề xuất nâng bậc kỹ năng & dòng thời gian sự nghiệp.\n");
        }

        if (role == Role.CEO || isSales) {
            sb.append("   - Tab **Kinh doanh**: quản lý khách hàng, cơ hội, báo giá thẩm định kỹ thuật, hợp đồng, bàn giao hợp đồng, nghiệm thu Sprint & Change Request (CR).\n");
        } else if (isTech && isManagerOrDirector) {
            sb.append("   - Tab **Bàn giao Kinh doanh**: thẩm định báo giá Pre-Sales, tiếp nhận bàn giao hợp đồng từ Kinh doanh, bàn giao nghiệm thu Sprint & xử lý Change Request (CR).\n");
        }

        if (isExecOrAdmin || isManagerOrDirector) {
            String hrScope = role == Role.TRUONG_PHONG
                    ? "CHỈ xem hồ sơ của NHAN_VIEN cùng phòng ban (KHÔNG xem được Giám đốc/CEO)"
                    : (role == Role.GIAM_DOC_PHONG_BAN
                    ? "CHỈ xem hồ sơ của TRUONG_PHONG và NHAN_VIEN cùng phòng ban (KHÔNG xem được CEO)"
                    : "hồ sơ nhân sự toàn công ty");
            sb.append("   - Tab **Nhân sự** (").append(hrScope).append("): hồ sơ chi tiết, mã nhân viên, chức vụ, liên hệ.\n");
            sb.append("   - Tab **Tuyển dụng**: yêu cầu tuyển dụng 3 cấp, chiến dịch/tin tuyển dụng, chấm điểm CV bằng AI, danh sách ứng viên & lịch phỏng vấn.\n");
            sb.append("   - Tab **Quản lý chấm công** (và **Chấm công cá nhân**): bảng chấm công chi tiết theo từng ngày, duyệt giải trình ngoại lệ & chốt công.\n");
            sb.append("   - Tab **Quản lý đơn từ** (và **Đơn từ của tôi**): duyệt hoặc gửi đơn nghỉ phép, nghỉ nửa ngày, WFH, tăng ca.\n");
            String payrollTab = (role == Role.TRUONG_PHONG)
                    ? (isFinance ? "Kế toán lương" : "Lương")
                    : "Quản lý bảng lương";
            String payScope = role == Role.TRUONG_PHONG
                    ? "CHỈ bảng lương nhân viên dưới quyền (KHÔNG xem được lương Giám đốc/CEO)"
                    : "bảng lương thuộc phạm vi phụ trách";
            sb.append("   - Tab **").append(payrollTab).append("** (").append(payScope).append(") và **Phiếu lương của tôi**.\n");
        } else {
            sb.append("   - Tab **Chấm công**: lịch sử chấm công chi tiết từng ngày, giờ vào/ra & gửi giải trình ngoại lệ.\n");
            sb.append("   - Tab **Đơn từ**: gửi và theo dõi chi tiết đơn nghỉ phép, WFH, tăng ca.\n");
            sb.append("   - Tab **Phiếu lương**: xem chi tiết lương thực nhận, phụ cấp, khấu trừ BHXH/thuế TNCN & khoản hoàn ứng chứng chỉ.\n");
        }

        if (role == Role.CEO || isFinance) {
            sb.append("   - Tab **Tài chính ↔ Công nghệ**: đối soát chi phí giờ công dự án, báo cáo biên lợi nhuận 3 bên, đồng bộ tăng lương theo kỳ khóa & duyệt hoàn ứng chứng chỉ quốc tế.\n");
        }
        if (role == Role.CEO || isHr) {
            sb.append("   - Tab **Nhân viên mới**: quản lý vòng đời nhân sự (Pre-boarding, Thử việc, Hợp đồng lao động, Offboarding).\n");
        }
        if (role == Role.ADMIN) {
            sb.append("   - Tab **Quản lý phòng ban**, **Quản lý tài khoản**, **Cấu hình hệ thống**: quản trị hệ thống, phòng ban, tài khoản và tham số cấu hình.\n");
        }
        sb.append("   - Tab **Thảo luận**: các nhóm thảo luận Phòng ban / Dự án / Ban Giám Đốc, Ghim nhóm, Bình chọn & Kho Ảnh/File/Link.\n");
        sb.append("   - Tab **Hồ sơ cá nhân**: thông tin cá nhân, ảnh đại diện & đổi mật khẩu.\n");

        return sb.toString();
    }

    /**
     * Nhận diện các chủ đề dữ liệu chi tiết chưa cài đặt Tool truy vấn cho AI
     * và trả về chỉ dẫn chính xác tới đúng phần/Tab theo vai trò người dùng.
     */
    public Optional<TabPointer> detectUninstalledDataTopic(String normQuestion, User user) {
        if (normQuestion == null || normQuestion.isBlank()) {
            return Optional.empty();
        }
        Role role = user != null && user.getRole() != null ? user.getRole() : Role.NHAN_VIEN;
        String deptName = resolveDepartmentName(user);
        boolean isTech = TechAccess.isTechDepartmentName(deptName);
        boolean isFinance = isFinanceDept(deptName);
        boolean isHr = isHrDept(deptName);
        boolean isSales = isSalesDept(deptName);
        boolean isMgrOrExec = role == Role.TRUONG_PHONG || role == Role.GIAM_DOC_PHONG_BAN
                || role == Role.CEO || role == Role.ADMIN;

        String techTab = isMgrOrExec ? "Dự án công nghệ" : "Dự án của tôi";

        // 1. Ma trận năng lực / Kỹ năng từng kỹ sư / Smart Skill Matcher / Radar năng lực
        if (containsAny(normQuestion,
                "ma tran nang luc", "ma tran ky nang", "skills matrix", "skill matrix",
                "nang luc tung ky su", "ky nang tung ky su", "ky nang cua", "ho so nang luc",
                "tech profile", "radar nang luc", "smart skill matcher", "xac thuc ky nang")) {
            return Optional.of(new TabPointer(
                    "ma trận năng lực & kỹ năng chi tiết từng kỹ sư",
                    isMgrOrExec ? "Ma trận Năng lực" : "Hồ sơ Năng lực Kỹ thuật",
                    techTab
            ));
        }

        // 2. Chứng chỉ quốc tế / Gia hạn chứng chỉ / Hoàn ứng chứng chỉ
        if (containsAny(normQuestion,
                "chung chi", "certificate", "sap het han", "hoan ung chung chi", "aws", "istqb", "oracle")) {
            if (isFinance || role == Role.CEO) {
                return Optional.of(new TabPointer(
                        "chứng chỉ quốc tế & hoàn ứng lệ phí chứng chỉ",
                        "Hoàn ứng Chứng chỉ",
                        "Tài chính ↔ Công nghệ"
                ));
            }
            return Optional.of(new TabPointer(
                    "danh sách chứng chỉ quốc tế & thời hạn hiệu lực",
                    isMgrOrExec ? "Ma trận Năng lực" : "Hồ sơ Năng lực Kỹ thuật",
                    techTab
            ));
        }

        // 3. Chương trình Kèm cặp 1-1 (Mentorship)
        if (containsAny(normQuestion, "kem cap", "mentorship", "mentor", "mentee", "check in 1 1", "checkin 1 1")) {
            return Optional.of(new TabPointer(
                    "chương trình kèm cặp 1-1 (Mentorship) & lịch sử check-in",
                    isMgrOrExec ? "Ma trận Năng lực (mục Chương trình Kèm cặp)" : "Dự án đang tham gia",
                    techTab
            ));
        }

        // 4. Công suất & Ghế chờ (Bench) / % tải kỹ sư / quá tải / FTE
        if (containsAny(normQuestion,
                "cong suat", "ghe cho", "bench", "qua tai", "ty le tai", "phan bo tai", "fte", "ky su ranh")) {
            return Optional.of(new TabPointer(
                    "công suất huy động, % tải kỹ sư & danh sách ghế chờ (Bench)",
                    isMgrOrExec ? "Công suất & Bench" : "Dự án đang tham gia",
                    techTab
            ));
        }

        // 5. Nhật ký Giờ công (Worklog) chi tiết / Timesheet / Cảnh báo đối chiếu Worklog
        if (containsAny(normQuestion,
                "worklog", "nhat ky gio cong", "gio cong", "timesheet", "man days", "billable", "duyet gio cong")) {
            return Optional.of(new TabPointer(
                    "nhật ký giờ công (Worklog) & đối chiếu hiệu suất chi tiết",
                    isMgrOrExec ? "Giờ công & Hiệu suất" : "Nhật ký Giờ công",
                    techTab
            ));
        }

        // 6. Đánh giá hiệu suất 60/40 / Telemetry / Nâng bậc / Lộ trình nghề nghiệp
        if (containsAny(normQuestion,
                "danh gia hieu suat", "ky danh gia", "telemetry", "xep loai", "nang bac",
                "lo trinh nghe nghiep", "career timeline", "phieu danh gia", "tu danh gia")) {
            String sub = role == Role.CEO ? "Đánh giá & Phê duyệt"
                    : (isMgrOrExec ? "Đánh giá & Nâng bậc" : "Đánh giá & Lộ trình");
            return Optional.of(new TabPointer(
                    "kỳ đánh giá hiệu suất 60/40, điểm Telemetry & lộ trình nâng bậc",
                    sub,
                    techTab
            ));
        }

        // 7. Tài liệu Kiến trúc / Môi trường triển khai Server / Deploy / Checklist DoD chi tiết
        if (containsAny(normQuestion,
                "tai lieu kien truc", "moi truong trien khai", "server", "deploy", "deployment",
                "checklist dod", "tieu chi dod", "definition of done", "link git", "link figma", "link jira")) {
            return Optional.of(new TabPointer(
                    "tài liệu kiến trúc, môi trường triển khai & Checklist DoD chi tiết",
                    isMgrOrExec ? "Trang Chi tiết Dự án (mục Danh mục Dự án)" : "Trang Chi tiết Dự án (mục Dự án đang tham gia)",
                    techTab
            ));
        }

        // 8. Hợp đồng thương mại / Báo giá / Change Request / Nghiệm thu khách hàng / Kinh doanh
        if (containsAny(normQuestion,
                "hop dong", "bao gia", "change request", "ban giao kinh doanh", "co hoi kinh doanh",
                "khach hang", "nghiem thu sprint", "phu luc hop dong")) {
            String salesTab = (role == Role.CEO || isSales) ? "Kinh doanh" : "Bàn giao Kinh doanh";
            return Optional.of(new TabPointer(
                    "dữ liệu hợp đồng, báo giá, bàn giao & Change Request chi tiết",
                    null,
                    salesTab
            ));
        }

        // 9. Biên lợi nhuận / Hạch toán chi phí dự án / Đồng bộ tăng lương kế toán
        if (containsAny(normQuestion,
                "bien loi nhuan", "chi phi du an", "hach toan", "ngan sach du an", "dong bo tang luong")) {
            return Optional.of(new TabPointer(
                    "báo cáo chi phí dự án, biên lợi nhuận 3 bên & đồng bộ hạch toán",
                    null,
                    "Tài chính ↔ Công nghệ"
            ));
        }

        // 10. Hồ sơ CV ứng viên / Điểm phù hợp CV / Lịch phỏng vấn
        if (containsAny(normQuestion,
                "ho so cv", "ung vien", "cham diem cv", "lich phong van", "phong van", "tin tuyen dung", "chien dich tuyen")) {
            return Optional.of(new TabPointer(
                    "danh sách ứng viên, kết quả lọc CV & lịch phỏng vấn chi tiết",
                    null,
                    isMgrOrExec ? "Tuyển dụng" : (isTech ? "Dự án của tôi" : "Tuyển dụng")
            ));
        }

        // 11. Vòng đời nhân sự: Pre-boarding / Thử việc / Hợp đồng lao động / Offboarding
        if (containsAny(normQuestion,
                "pre boarding", "preboarding", "thu viec", "offboarding", "ban giao nghi viec", "vong doi nhan su")) {
            if (isTech && isMgrOrExec) {
                return Optional.of(new TabPointer(
                        "kỹ sư Pre-boarding, thử việc & kiểm tra bàn giao Offboarding",
                        "Công suất & Bench",
                        "Dự án công nghệ"
                ));
            }
            return Optional.of(new TabPointer(
                    "hồ sơ Pre-boarding, thử việc & vòng đời nhân sự",
                    null,
                    (role == Role.CEO || isHr) ? "Nhân viên mới" : "Nhân sự"
            ));
        }

        // 12. Phiếu lương chi tiết / Số tiền lương thực nhận / Khấu trừ cụ thể từng tháng
        if (containsAny(normQuestion,
                "luong thuc nhan", "so tien luong", "chi tiet phieu luong", "phieu luong cua toi",
                "luong co ban", "phu cap cua toi", "luong cua tung nguoi", "chi tiet bang luong")) {
            String payTab = isMgrOrExec ? "Phiếu lương của tôi" : "Phiếu lương";
            if (containsAny(normQuestion, "chi tiet bang luong", "luong cua tung nguoi") && isMgrOrExec) {
                payTab = role == Role.TRUONG_PHONG ? (isFinance ? "Kế toán lương" : "Lương") : "Quản lý bảng lương";
            }
            return Optional.of(new TabPointer(
                    "chi tiết số tiền lương, phụ cấp & khấu trừ theo quy định bảo mật thông tin lương nội bộ",
                    null,
                    payTab
            ));
        }

        // 13. Hồ sơ nhân viên chi tiết (email, SĐT, địa chỉ, CCCD, lịch sử công tác)
        if (containsAny(normQuestion,
                "so dien thoai", "cccd", "cmnd", "dia chi", "ngay sinh", "thong tin lien he", "ho so nhan vien")) {
            return Optional.of(new TabPointer(
                    "hồ sơ chi tiết và thông tin liên hệ nhân sự",
                    null,
                    isMgrOrExec ? "Nhân sự" : "Hồ sơ cá nhân"
            ));
        }

        return Optional.empty();
    }

    private String resolveDepartmentName(User user) {
        if (user == null || user.getDepartmentId() == null) return "";
        return departmentRepository.findById(user.getDepartmentId())
                .map(Department::getTenPhong)
                .orElse("");
    }

    private boolean isFinanceDept(String tenPhong) {
        String norm = HrmAiFallbackService.normalize(tenPhong);
        return norm.contains("tai chinh") || norm.contains("ke toan");
    }

    private boolean isHrDept(String tenPhong) {
        String norm = HrmAiFallbackService.normalize(tenPhong);
        return norm.contains("nhan su") || norm.equals("hr");
    }

    private boolean isSalesDept(String tenPhong) {
        String norm = HrmAiFallbackService.normalize(tenPhong);
        return norm.contains("kinh doanh") || norm.contains("sales");
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }
}
