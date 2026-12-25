package com.hrm.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.hrm.ai.dto.AiAssistantMode;
import com.hrm.ai.dto.AiReplyResult;
import com.hrm.ai.entity.FaqCache;
import com.hrm.ai.repository.FaqCacheRepository;
import com.hrm.attendance.dto.AttendanceDaySummary;
import com.hrm.attendance.entity.Attendance;
import com.hrm.attendance.repository.AttendanceRepository;
import com.hrm.chat.entity.ChatGroup;
import com.hrm.chat.entity.ChatGroupMember;
import com.hrm.chat.entity.ChatGroupType;
import com.hrm.chat.entity.GroupMessage;
import com.hrm.chat.repository.ChatGroupMemberRepository;
import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.entity.User;
import com.hrm.common.payroll.entity.PayrollReport;
import com.hrm.common.payroll.repository.PayrollReportRepository;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.recruitment.entity.JobRequisition;
import com.hrm.recruitment.entity.JobRequisitionStatus;
import com.hrm.recruitment.repository.JobRequisitionRepository;
import com.hrm.request.entity.EmployeeRequest;
import com.hrm.request.entity.RequestStatus;
import com.hrm.request.entity.RequestType;
import com.hrm.request.repository.EmployeeRequestRepository;
import com.hrm.tech.entity.MilestoneStatus;
import com.hrm.tech.entity.ProjectRole;
import com.hrm.tech.entity.ProjectStatus;
import com.hrm.tech.entity.ProjectType;
import com.hrm.tech.entity.TechProject;
import com.hrm.tech.entity.TechProjectMember;
import com.hrm.tech.entity.TechProjectMilestone;
import com.hrm.tech.entity.TechProjectStaffingRequest;
import com.hrm.tech.entity.TechStaffingRequestStatus;
import com.hrm.tech.repository.TechProjectMemberRepository;
import com.hrm.tech.repository.TechProjectMilestoneRepository;
import com.hrm.tech.repository.TechProjectRepository;
import com.hrm.tech.repository.TechProjectStaffingRequestRepository;
import com.hrm.tech.security.TechAccess;
import com.hrm.techsales.entity.TechMilestoneTask;
import com.hrm.techsales.entity.TechProjectSprint;
import com.hrm.techsales.repository.TechMilestoneTaskRepository;
import com.hrm.techsales.repository.TechProjectSprintRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Bộ máy Fallback Cục bộ chuẩn hóa (Deterministic Local AI Engine) dùng chung cho cả 3 trợ lý:
 * 1. AI Chatbot (ChatWidget 1-1)
 * 2. @AI-pv (Trợ lý AI riêng tư trong Tab Thảo luận)
 * 3. @AI-pl (Trợ lý AI công khai trong Tab Thảo luận)
 *
 * Khi Google Gemini API không phản hồi (mất mạng, hết quota 429, lỗi API key 401/403, timeout, lỗi model),
 * bộ máy này vẫn phân tích câu hỏi tiếng Việt, truy vấn trực tiếp dữ liệu thật từ Database theo đúng
 * phân quyền RBAC & bảo mật B-10, đồng thời giữ nguyên phạm vi công khai/riêng tư của từng trợ lý.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HrmAiFallbackService {

    public static final String FALLBACK_NOTICE =
            "\n\n---\n_Chế độ dự phòng cục bộ — Dữ liệu tổng hợp trực tiếp từ hệ thống HRM AI (kết nối Google Gemini API đang tạm gián đoạn)._";

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm dd/MM");

    private static final Pattern MONTH_YEAR_PATTERN = Pattern.compile(
            "(?:thang|t)\\s*(\\d{1,2})(?:\\s*(?:/|-|nam)\\s*(\\d{4}))?"
    );
    private static final Pattern SLASH_MONTH_YEAR_PATTERN = Pattern.compile("\\b(0?[1-9]|1[0-2])/(20\\d{2})\\b");

    private static final Set<String> STOP_WORDS = Set.of(
            "la", "gi", "cua", "cho", "toi", "minh", "co", "duoc", "khong", "nhu", "the", "nao",
            "bao", "nhieu", "trong", "va", "hay", "ve", "voi", "cac", "nhung", "mot", "o", "tai",
            "khi", "can", "muon", "biet", "xem", "hoi", "giup", "vui", "long", "oi", "nhe", "a", "em", "anh", "chi"
    );

    private static final List<String> OUT_OF_SCOPE_PATTERNS = List.of(
            "thoi tiet", "du bao thoi tiet", "nhiet do hom nay", "troi mua",
            "bong da", "world cup", "premier league", "ty so tran", "lich thi dau",
            "xo so", "vietlott", "lo de", "ket qua xo so",
            "gia vang", "bitcoin", "chung khoan", "vnindex", "crypto", "forex",
            "cong thuc nau an", "mon an ngon", "nau pho", "tra sua",
            "ke chuyen cuoi", "lam tho tinh", "xem boi", "tu vi", "cung hoang dao",
            "phim chieu rap", "ca si", "bai hat", "game lien quan"
    );

    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final PayrollReportRepository payrollReportRepository;
    private final AttendanceRepository attendanceRepository;
    private final EmployeeRequestRepository employeeRequestRepository;
    private final TechProjectRepository techProjectRepository;
    private final TechProjectMemberRepository techProjectMemberRepository;
    private final TechProjectSprintRepository sprintRepository;
    private final TechProjectMilestoneRepository milestoneRepository;
    private final TechMilestoneTaskRepository taskRepository;
    private final TechProjectStaffingRequestRepository staffingRequestRepository;
    private final JobRequisitionRepository jobRequisitionRepository;
    private final ChatGroupMemberRepository chatGroupMemberRepository;
    private final FaqCacheRepository faqCacheRepository;
    private final HrmNavigationGuide navigationGuide;

    // ─── 1. ENTRY POINT CHÍNH CHO FALLBACK CẢ 3 CON AI ───────────────────────

    public AiReplyResult buildFallbackReply(
            AiAssistantMode mode,
            User user,
            String rawQuestion,
            ChatGroup group,
            List<GroupMessage> scopedGroupMessages,
            String reason) {
        String question = rawQuestion != null ? rawQuestion.trim() : "";
        String norm = normalize(question);

        // 1. Câu hỏi trống (người dùng chỉ gõ @AI-pv hoặc @AI-pl)
        if (norm.isEmpty()) {
            return AiReplyResult.fallback(buildWelcomeGuide(mode, user, group) + FALLBACK_NOTICE, reason);
        }

        // 2. Từ chối câu hỏi ngoài lề công ty/HRM (giữ đúng chính sách)
        if (isOutOfScope(norm)) {
            return AiReplyResult.fallback(
                    "Xin lỗi, tôi chỉ hỗ trợ các nghiệp vụ liên quan đến công ty **HRM AI**, nhân sự, dự án và nội dung công việc trong hệ thống."
                            + FALLBACK_NOTICE,
                    reason);
        }

        // 3. Chào hỏi đơn giản
        if (isPureGreeting(norm)) {
            return AiReplyResult.fallback(buildWelcomeGuide(mode, user, group) + FALLBACK_NOTICE, reason);
        }

        // 4. Rào chắn bảo mật công khai cho @AI-pl (không tiết lộ thông tin cá nhân nhạy cảm ra cả nhóm)
        if (mode == AiAssistantMode.GROUP_PUBLIC && isPersonalSensitiveQuery(norm)) {
            return AiReplyResult.fallback(
                    "Để bảo mật thông tin cá nhân (chấm công riêng, đơn từ cá nhân, lương/thu nhập cá nhân), "
                            + "**@AI-pl** không hiển thị dữ liệu nhạy cảm trên khung chat công khai của nhóm.\n\n"
                            + "Bạn vui lòng sử dụng **`@AI-pv`** (chỉ mình bạn nhìn thấy) hoặc mở **AI Chatbot** ở góc dưới bên phải để tra cứu an toàn nhé."
                            + FALLBACK_NOTICE,
                    reason);
        }

        // Nhận diện trước xem câu hỏi có đề cập tới dữ liệu chi tiết chưa cài đặt Tool (VD: ma trận năng lực, worklog, bench...)
        Optional<HrmNavigationGuide.TabPointer> uninstalledTopic = navigationGuide.detectUninstalledDataTopic(norm, user);

        // 5. Tóm tắt hội thoại nhóm (@AI-pv / @AI-pl)
        if (mode.isGroupContext() && containsAny(norm,
                "tom tat", "tong hop", "vua noi gi", "noi dung vua roi", "cuoc tro chuyen",
                "tin nhan gan day", "doan chat", "recap", "summary", "nhom dang ban gi")) {
            return AiReplyResult.fallback(
                    appendGuidanceIfPresent(buildGroupConversationSummary(mode, group, scopedGroupMessages), uninstalledTopic)
                            + FALLBACK_NOTICE,
                    reason);
        }

        // 6. Thông tin nhóm & danh sách thành viên nhóm (@AI-pv / @AI-pl)
        if (mode.isGroupContext() && containsAny(norm,
                "thanh vien nhom", "ai trong nhom", "nhom co ai", "nhom nay co bao nhieu",
                "nhom nay gom", "danh sach thanh vien", "thong tin nhom", "nhom co may nguoi")) {
            return AiReplyResult.fallback(
                    appendGuidanceIfPresent(buildGroupMembersSummary(group), uninstalledTopic) + FALLBACK_NOTICE,
                    reason);
        }

        // 7. Tổng quan Dự án / Sprint / Milestone / Task của Nhóm Dự án hiện tại
        if (mode.isGroupContext()
                && group != null
                && group.getType() == ChatGroupType.PROJECT
                && group.getTechProjectId() != null
                && containsAny(norm,
                        "du an", "tien do", "sprint", "milestone", "moc ban giao",
                        "task", "cong viec", "nhiem vu", "tech stack", "cong nghe", "deadline", "han chot", "ban giao")) {
            if (mode == AiAssistantMode.GROUP_PRIVATE
                    && containsAny(norm, "cua toi", "cua minh", "toi dang lam", "giao cho toi", "viec cua toi")) {
                return AiReplyResult.fallback(
                        appendGuidanceIfPresent(buildMyProjectsAndTasksAnswer(user), uninstalledTopic) + FALLBACK_NOTICE,
                        reason);
            }
            return AiReplyResult.fallback(
                    appendGuidanceIfPresent(buildProjectGroupOverviewAnswer(group.getTechProjectId()), uninstalledTopic)
                            + FALLBACK_NOTICE,
                    reason);
        }

        // 8. Danh mục Dự án Công nghệ của Phòng / Công ty (hoặc chi tiết 1 dự án cụ thể theo tên/mã)
        if (containsAny(norm, "du an")) {
            if (mode.isPersonalDataAllowed() && containsAny(norm,
                    "du an cua toi", "du an toi tham gia", "du an dang tham gia",
                    "toi tham gia du an", "task cua toi", "viec cua toi", "nhiem vu cua toi")) {
                return AiReplyResult.fallback(
                        appendGuidanceIfPresent(buildMyProjectsAndTasksAnswer(user), uninstalledTopic) + FALLBACK_NOTICE,
                        reason);
            }
            TechProject matchedProject = findMentionedTechProject(norm);
            if (matchedProject != null && canViewTechProject(user, matchedProject.getId())) {
                return AiReplyResult.fallback(
                        appendGuidanceIfPresent(buildProjectGroupOverviewAnswer(matchedProject.getId()), uninstalledTopic)
                                + FALLBACK_NOTICE,
                        reason);
            }
            if (containsAny(norm,
                    "bao nhieu du an", "tong so du an", "tong cong bao nhieu du an", "may du an",
                    "dang trien khai", "dang phat trien", "len ke hoach", "danh sach du an",
                    "danh muc du an", "cac du an", "du an cua phong", "phong toi co", "phong minh co")) {
                return AiReplyResult.fallback(
                        appendGuidanceIfPresent(buildTechProjectsPortfolioAnswer(user), uninstalledTopic) + FALLBACK_NOTICE,
                        reason);
            }
        }

        // 8d. Task cá nhân (khi không có từ "dự án")
        if (mode.isPersonalDataAllowed() && containsAny(norm,
                "task cua toi", "nhiem vu cua toi", "viec cua toi", "cong viec cua toi", "sprint cua toi")) {
            return AiReplyResult.fallback(
                    appendGuidanceIfPresent(buildMyProjectsAndTasksAnswer(user), uninstalledTopic) + FALLBACK_NOTICE,
                    reason);
        }

        // 8e. Yêu cầu xin cấp nhân sự dự án / Yêu cầu tuyển dụng đang chờ duyệt (dữ liệu thật cho Quản lý / CEO)
        if (isManagerOrExecutive(user) && containsAny(norm,
                "xin cap nhan su", "cap nhan su", "yeu cau tuyen dung", "phieu tuyen dung")
                && containsAny(norm, "bao nhieu", "may", "cho duyet", "dang cho", "trang thai", "danh sach", "hien tai")) {
            return AiReplyResult.fallback(
                    appendGuidanceIfPresent(buildStaffingAndRecruitmentStatusAnswer(user), uninstalledTopic) + FALLBACK_NOTICE,
                    reason);
        }

        // 9. Tra cứu báo cáo lương / trạng thái bảng lương phòng ban
        if (containsAny(norm, "bao cao luong", "bang luong", "duyet luong", "trang thai luong", "luong thang")
                && !containsAny(norm, "chi tiet bang luong", "luong cua tung nguoi")) {
            return AiReplyResult.fallback(
                    appendGuidanceIfPresent(buildPayrollStatusAnswer(user, norm, mode), uninstalledTopic) + FALLBACK_NOTICE,
                    reason);
        }

        // 10. Danh sách các phòng ban công ty
        if (containsAny(norm, "danh sach phong ban", "cac phong ban", "may phong ban",
                "bao nhieu phong ban", "nhung phong ban", "cong ty co phong nao")) {
            return AiReplyResult.fallback(
                    appendGuidanceIfPresent(buildAllDepartmentsAnswer(), uninstalledTopic) + FALLBACK_NOTICE,
                    reason);
        }

        // 11. Chấm công phòng ban hôm nay (cho Quản lý / Giám đốc / CEO)
        if (isManagerOrExecutive(user) && containsAny(norm,
                "phong toi co may nguoi di lam", "phong co may nguoi di lam", "hom nay phong",
                "cham cong phong", "cham cong hom nay", "ngoai le cham cong", "di muon hom nay")) {
            return AiReplyResult.fallback(
                    appendGuidanceIfPresent(buildDepartmentAttendanceAnswer(user), uninstalledTopic) + FALLBACK_NOTICE,
                    reason);
        }

        // 12. Đơn từ đang chờ duyệt của phòng ban (cho Quản lý / Giám đốc / CEO)
        if (mode.isPersonalDataAllowed() && isManagerOrExecutive(user) && containsAny(norm,
                "don cho duyet", "don dang cho duyet", "bao nhieu don", "don cua phong", "duyet don")) {
            return AiReplyResult.fallback(
                    appendGuidanceIfPresent(buildDepartmentPendingRequestsAnswer(user), uninstalledTopic) + FALLBACK_NOTICE,
                    reason);
        }

        // 13. Số lượng nhân sự / kỹ sư phòng ban / nhân viên dưới quyền (hỗ trợ câu hỏi 2 vế như + ma trận năng lực)
        if (containsAny(norm, "bao nhieu nguoi", "bao nhieu nhan vien", "bao nhieu nhan su", "bao nhieu ky su",
                "may nguoi", "may nhan vien", "may ky su", "so luong nhan vien", "so luong nhan su", "so luong ky su",
                "nhan vien duoi quyen", "cap duoi", "phong toi co", "phong minh co", "co cau nhan su")) {
            return AiReplyResult.fallback(
                    appendGuidanceIfPresent(buildDepartmentHeadcountAnswer(user, norm), uninstalledTopic) + FALLBACK_NOTICE,
                    reason);
        }

        // 14. Chấm công cá nhân (AI Chatbot & @AI-pv)
        if (mode.isPersonalDataAllowed() && containsAny(norm,
                "cham cong cua toi", "cham cong thang", "ngay cong", "di muon",
                "check in", "check out", "gio vao", "gio ra", "bang cong", "lich su cham cong")) {
            return AiReplyResult.fallback(
                    appendGuidanceIfPresent(buildMyAttendanceAnswer(user, norm), uninstalledTopic) + FALLBACK_NOTICE,
                    reason);
        }

        // 15. Đơn từ cá nhân: nghỉ phép / WFH / tăng ca (AI Chatbot & @AI-pv)
        if (mode.isPersonalDataAllowed() && containsAny(norm,
                "don cua toi", "don tu cua toi", "don nghi phep", "don wfh", "don tang ca",
                "don ot", "trang thai don", "don da duyet")) {
            return AiReplyResult.fallback(
                    appendGuidanceIfPresent(buildMyRequestsAnswer(user), uninstalledTopic) + FALLBACK_NOTICE,
                    reason);
        }

        // 16. Thông tin tài khoản / vai trò của chính người hỏi
        if (containsAny(norm, "toi la ai", "thong tin cua toi", "vai tro cua toi",
                "chuc vu cua toi", "quyen cua toi", "phong ban cua toi")) {
            return AiReplyResult.fallback(
                    appendGuidanceIfPresent(buildMyIdentityAnswer(user), uninstalledTopic) + FALLBACK_NOTICE,
                    reason);
        }

        // 17. Chỉ dẫn trực tiếp tới đúng Tab nếu người dùng hỏi dữ liệu chi tiết chưa cài đặt cho AI
        if (uninstalledTopic.isPresent()) {
            return AiReplyResult.fallback(uninstalledTopic.get().toGuidanceSentence() + FALLBACK_NOTICE, reason);
        }

        // 15. So khớp FAQ Cache cục bộ (không cần Gemini Embedding)
        FaqCache localFaq = findBestLocalFaqMatch(question, safeAllFaqCaches());
        if (localFaq != null && localFaq.getAnswer() != null && !localFaq.getAnswer().isBlank()) {
            try {
                localFaq.setHitCount((localFaq.getHitCount() != null ? localFaq.getHitCount() : 0) + 1);
                faqCacheRepository.save(localFaq);
            } catch (Exception ignored) {
                // Không làm gián đoạn câu trả lời nếu cập nhật hitCount lỗi
            }
            return AiReplyResult.fallback(localFaq.getAnswer().trim() + FALLBACK_NOTICE, reason);
        }

        // 16. Kho Tri thức Nghiệp vụ Chuẩn của Hệ thống HRM AI (Built-in Knowledge Base)
        String kbAnswer = matchBuiltInKnowledgeBase(norm);
        if (kbAnswer != null) {
            return AiReplyResult.fallback(kbAnswer + FALLBACK_NOTICE, reason);
        }

        // 17. Trả lời dự phòng có cấu trúc, lịch sự & gợi ý câu hỏi tra cứu được ngay
        return AiReplyResult.fallback(buildGracefulUnknownFallback(mode, user, group) + FALLBACK_NOTICE, reason);
    }

    /**
     * Dùng khi Gemini Lượt 1 đã gọi Tool thành công và lấy được JSON từ DB,
     * nhưng Gemini Lượt 2 (tóm tắt) bị lỗi/timeout — biến kết quả Tool thành câu trả lời Markdown gọn đẹp.
     */
    public AiReplyResult formatToolResultFallback(
            String functionName,
            JsonNode toolResult,
            User user,
            AiAssistantMode mode,
            String reason) {
        if (toolResult == null) {
            return AiReplyResult.fallback(buildGracefulUnknownFallback(mode, user, null) + FALLBACK_NOTICE, reason);
        }
        String status = toolResult.path("status").asText("");
        if ("access_denied".equals(status)) {
            return AiReplyResult.fallback(
                    "Xin lỗi **" + safeName(user) + "**, bạn không có quyền truy cập dữ liệu nội bộ của phòng ban này."
                            + FALLBACK_NOTICE,
                    reason);
        }
        if ("error".equals(status)) {
            String msg = toolResult.path("message").asText("Không tìm thấy dữ liệu phù hợp.");
            return AiReplyResult.fallback("Không thể tra cứu dữ liệu: " + msg + FALLBACK_NOTICE, reason);
        }

        StringBuilder sb = new StringBuilder();
        switch (functionName) {
            case "get_department_employee_count" -> {
                String deptName = toolResult.path("departmentName").asText("Phòng ban");
                int total = toolResult.path("employeeCount").asInt(0);
                sb.append("**Thống kê nhân sự ").append(deptName).append(":**\n");
                sb.append("- Tổng số nhân sự: **").append(total).append(" người**\n");
                JsonNode dist = toolResult.get("roleDistribution");
                if (dist != null && dist.isObject() && dist.size() > 0) {
                    int subordinateCount = 0;
                    int myRank = roleRank(user != null ? user.getRole() : Role.NHAN_VIEN);
                    sb.append("- Phân bổ cấp bậc:\n");
                    Iterator<Map.Entry<String, JsonNode>> fields = dist.fields();
                    while (fields.hasNext()) {
                        Map.Entry<String, JsonNode> entry = fields.next();
                        int cnt = entry.getValue().asInt(0);
                        sb.append("  - ").append(formatRoleVi(entry.getKey())).append(": **").append(cnt).append("**\n");
                        if (roleRank(entry.getKey()) < myRank) {
                            subordinateCount += cnt;
                        }
                    }
                    if (myRank > 1) {
                        sb.append("- Nhân sự dưới quyền trực tiếp theo cấp bậc của bạn: **").append(subordinateCount).append(" người**");
                    }
                }
            }
            case "check_payroll_status" -> {
                String reportStatus = toolResult.path("reportStatus").asText("Chưa rõ");
                int month = toolResult.path("month").asInt(0);
                int year = toolResult.path("year").asInt(0);
                sb.append("**Trạng thái báo cáo lương");
                if (toolResult.has("departmentName")) sb.append(" ").append(toolResult.path("departmentName").asText());
                if (month > 0 && year > 0) sb.append(" tháng ").append(month).append("/").append(year);
                if (toolResult.path("departments").isArray()) {
                    sb.append(":**");
                    for (JsonNode d : toolResult.path("departments")) {
                        sb.append("\n- ").append(d.path("departmentName").asText()).append(": **")
                                .append(d.path("reportStatusVi").asText()).append("**");
                    }
                    break;
                }
                sb.append(":** ").append(translatePayrollStatus(reportStatus));
            }
            case "get_all_departments" -> {
                int count = toolResult.path("count").asInt(0);
                sb.append("**Danh sách phòng ban trong công ty (").append(count).append(" phòng ban):**\n");
                JsonNode arr = toolResult.get("departments");
                if (arr != null && arr.isArray()) {
                    for (JsonNode d : arr) {
                        sb.append("- ").append(d.asText()).append("\n");
                    }
                }
            }
            case "get_my_attendance_summary" -> {
                sb.append("**Tổng hợp chấm công cá nhân");
                if (toolResult.has("period")) sb.append(" (").append(toolResult.path("period").asText()).append(")");
                sb.append(":**\n");
                sb.append("- Số ngày ghi nhận công: **").append(toolResult.path("totalDays").asInt(0)).append(" ngày**\n");
                sb.append("- Đúng giờ: **").append(toolResult.path("presentDays").asInt(0)).append("** • Đi muộn: **")
                        .append(toolResult.path("lateDays").asInt(0)).append("** • Nghỉ/Vắng: **")
                        .append(toolResult.path("absentDays").asInt(0)).append("**\n");
                if (toolResult.path("missingCheckoutDays").asInt(0) > 0) {
                    sb.append("- Thiếu check-out: **").append(toolResult.path("missingCheckoutDays").asInt(0)).append(" ngày**");
                }
            }
            case "get_my_requests_summary" -> {
                sb.append("**Tình trạng đơn từ cá nhân:**\n");
                sb.append("- Tổng số đơn: **").append(toolResult.path("total").asInt(0))
                        .append("** (Chờ duyệt: **").append(toolResult.path("pending").asInt(0))
                        .append("**, Đã duyệt: **").append(toolResult.path("approved").asInt(0))
                        .append("**, Từ chối: **").append(toolResult.path("rejected").asInt(0)).append("**)");
            }
            case "get_my_projects_and_tasks" -> {
                sb.append("**Dự án & Nhiệm vụ của bạn:**\n");
                sb.append("- Đang tham gia: **").append(toolResult.path("projectCount").asInt(0)).append(" dự án**\n");
                sb.append("- Nhiệm vụ Sprint: Chờ làm **").append(toolResult.path("todoTasks").asInt(0))
                        .append("** • Đang làm **").append(toolResult.path("inProgressTasks").asInt(0))
                        .append("** • Chờ duyệt **").append(toolResult.path("inReviewTasks").asInt(0))
                        .append("** • Hoàn tất **").append(toolResult.path("doneTasks").asInt(0)).append("**");
            }
            case "get_project_group_overview", "get_tech_project_detail" -> {
                sb.append("**Tổng quan Dự án [").append(toolResult.path("projectCode").asText("")).append("] ")
                        .append(toolResult.path("projectName").asText("")).append(":**\n");
                sb.append("- Trạng thái: **").append(translateProjectStatus(toolResult.path("projectStatus").asText(""))).append("**");
                if (toolResult.has("projectStartDate") || toolResult.has("projectEndDate")) {
                    sb.append(" • Lịch trình dự án: **").append(toolResult.path("projectStartDate").asText("—"))
                            .append(" → ").append(toolResult.path("projectEndDate").asText("—")).append("**");
                }
                sb.append("\n");
                JsonNode curSp = toolResult.get("currentSprint");
                if (curSp != null && curSp.isObject()) {
                    sb.append("- **Sprint hiện tại:** **").append(curSp.path("sprintCode").asText())
                            .append(" (Sprint ").append(curSp.path("sprintNumber").asInt(0)).append(" — ")
                            .append(curSp.path("name").asText()).append(")** — ")
                            .append(curSp.path("statusVi").asText())
                            .append(" | Thời gian: **").append(curSp.path("startDate").asText("—"))
                            .append(" → Hạn chót: ").append(curSp.path("endDate").asText("—")).append("**\n");
                }
                sb.append("- Sprints: **").append(toolResult.path("sprintCount").asInt(0)).append("** • Milestones: **")
                        .append(toolResult.path("completedMilestones").asInt(0)).append("/")
                        .append(toolResult.path("milestoneCount").asInt(0)).append("** • Thành viên: **")
                        .append(toolResult.path("memberCount").asInt(0)).append("**\n");
                sb.append("- Tasks: Chờ làm **").append(toolResult.path("todoTasks").asInt(0))
                        .append("** • Đang làm **").append(toolResult.path("inProgressTasks").asInt(0))
                        .append("** • Chờ duyệt **").append(toolResult.path("inReviewTasks").asInt(0))
                        .append("** • Hoàn tất **").append(toolResult.path("doneTasks").asInt(0)).append("**");
            }
            case "get_tech_projects_portfolio" -> {
                sb.append("**Danh mục Dự án Công nghệ hiện tại:**\n");
                sb.append("- Tổng số dự án: **").append(toolResult.path("totalProjects").asInt(0)).append(" dự án**\n");
                sb.append("- Đang triển khai: **").append(toolResult.path("inProgressCount").asInt(0))
                        .append("** • Lên kế hoạch: **").append(toolResult.path("planningCount").asInt(0))
                        .append("** • Bảo trì: **").append(toolResult.path("maintenanceCount").asInt(0))
                        .append("** • Hoàn thành: **").append(toolResult.path("completedCount").asInt(0))
                        .append("** • Tạm dừng: **").append(toolResult.path("pausedCount").asInt(0)).append("**\n");
                JsonNode projects = toolResult.get("projects");
                if (projects != null && projects.isArray() && !projects.isEmpty()) {
                    sb.append("- **Danh sách dự án:**\n");
                    for (JsonNode p : projects) {
                        sb.append("  - **[").append(p.path("projectCode").asText()).append("] ")
                                .append(p.path("projectName").asText()).append("** — ")
                                .append(p.path("statusVi").asText())
                                .append(" (").append(p.path("activeMemberCount").asInt(0)).append(" kỹ sư)\n");
                    }
                }
            }
            case "get_department_attendance_summary" -> {
                sb.append("**Tình hình chấm công (").append(toolResult.path("date").asText("")).append("):**\n");
                sb.append("- Có mặt / đi làm: **").append(toolResult.path("presentOrLateCount").asInt(0))
                        .append("/").append(toolResult.path("totalEmployees").asInt(0)).append(" nhân sự**\n");
                sb.append("- Đi muộn: **").append(toolResult.path("lateCount").asInt(0))
                        .append("** • Nghỉ phép/WFH: **").append(toolResult.path("onLeaveCount").asInt(0))
                        .append("** • Vắng: **").append(toolResult.path("absentCount").asInt(0))
                        .append("** • Ngoại lệ chờ duyệt: **").append(toolResult.path("pendingExceptionsCount").asInt(0)).append("**");
            }
            case "get_department_pending_requests" -> {
                sb.append("**Đơn từ đang chờ duyệt:** **").append(toolResult.path("pendingCount").asInt(0)).append(" đơn**");
            }
            case "get_staffing_and_recruitment_status" -> {
                sb.append("**Tình hình Tuyển dụng & Xin cấp nhân sự:**\n");
                if (toolResult.has("pendingStaffingRequests")) {
                    sb.append("- Phiếu xin cấp nhân sự dự án chờ duyệt: **").append(toolResult.path("pendingStaffingRequests").asInt(0)).append("**\n");
                }
                sb.append("- Yêu cầu tuyển dụng: Tổng **").append(toolResult.path("totalRequisitions").asInt(0))
                        .append("** (Chờ duyệt: **").append(toolResult.path("pendingRequisitions").asInt(0))
                        .append("**, Đã duyệt: **").append(toolResult.path("approvedRequisitions").asInt(0)).append("**)");
                JsonNode candidates = toolResult.path("candidates");
                if (candidates.isObject()) {
                    sb.append("\n- Ứng viên đang xử lý: **").append(candidates.path("totalInProgress").asInt(0))
                            .append("** (Chờ duyệt CV: **").append(candidates.path("waitingCvReview").asInt(0))
                            .append("**, Phỏng vấn: **").append(candidates.path("waitingInterview").asInt(0))
                            .append("**, Offer: **").append(candidates.path("waitingOffer").asInt(0)).append("**)");
                }
            }
            default -> sb.append("Kết quả tra cứu từ hệ thống: ").append(toolResult.toString());
        }

        return AiReplyResult.fallback(sb.toString().trim() + FALLBACK_NOTICE, reason);
    }

    // ─── 2. SO KHỚP FAQ CACHE CỤC BỘ (KHÔNG CẦN GEMINI EMBEDDING) ────────────

    public FaqCache findBestLocalFaqMatch(String question, List<FaqCache> allCaches) {
        if (question == null || question.isBlank() || allCaches == null || allCaches.isEmpty()) {
            return null;
        }
        String normQ = normalize(question);
        Set<String> qTokens = tokenizeMeaningful(normQ);
        if (qTokens.isEmpty()) return null;

        FaqCache best = null;
        double bestScore = 0.0;
        for (FaqCache cache : allCaches) {
            if (cache == null || cache.getQuestion() == null || cache.getAnswer() == null) continue;
            String normC = normalize(cache.getQuestion());
            if (normC.equals(normQ)) {
                return cache;
            }
            Set<String> cTokens = tokenizeMeaningful(normC);
            if (cTokens.isEmpty()) continue;

            long intersection = qTokens.stream().filter(cTokens::contains).count();
            long union = qTokens.size() + cTokens.size() - intersection;
            double jaccard = union > 0 ? (double) intersection / union : 0.0;
            double containment = (double) intersection / Math.min(qTokens.size(), cTokens.size());
            double score = (jaccard * 0.65) + (containment * 0.35);

            if (normC.contains(normQ) || normQ.contains(normC)) {
                score = Math.max(score, 0.78);
            }
            if (score >= 0.58 && score > bestScore) {
                bestScore = score;
                best = cache;
            }
        }
        return best;
    }

    // ─── 3. CÁC BỘ XỬ LÝ DỮ LIỆU THẬT TỪ DATABASE ────────────────────────────

    private String buildGroupConversationSummary(AiAssistantMode mode, ChatGroup group, List<GroupMessage> scopedMessages) {
        String groupName = group != null ? group.getName() : "nhóm thảo luận";
        if (scopedMessages == null || scopedMessages.isEmpty()) {
            return "**Tóm tắt nhóm " + groupName + ":**\n"
                    + "Hiện chưa có tin nhắn trao đổi nào gần đây để tổng hợp.";
        }

        List<GroupMessage> humanMsgs = scopedMessages.stream()
                .filter(m -> m != null && !m.isAi() && !m.isRecalled() && !"SYSTEM".equalsIgnoreCase(m.getMessageType()))
                .toList();

        if (humanMsgs.isEmpty()) {
            return "**Tóm tắt nhóm " + groupName + ":**\n"
                    + "Chưa có tin nhắn thảo luận mới từ thành viên trong phạm vi gần đây.";
        }

        Set<Long> senderIds = humanMsgs.stream()
                .map(GroupMessage::getSenderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> nameMap = senderIds.isEmpty() ? Map.of()
                : userRepository.findAllById(senderIds).stream()
                        .collect(Collectors.toMap(User::getId, u -> u.getHoTen() != null ? u.getHoTen() : "Thành viên", (a, b) -> a));

        List<GroupMessage> pinned = humanMsgs.stream().filter(GroupMessage::isPinned).toList();
        int fromIdx = Math.max(0, humanMsgs.size() - 6);
        List<GroupMessage> latestHighlights = humanMsgs.subList(fromIdx, humanMsgs.size());

        StringBuilder sb = new StringBuilder();
        sb.append("**Tóm tắt nhanh nhóm ").append(groupName).append("** ");
        sb.append(mode == AiAssistantMode.GROUP_PUBLIC ? "_(dựa trên tin nhắn công khai)_" : "_(phạm vi riêng tư của bạn)_").append(":\n");
        sb.append("- Số tin nhắn thành viên gần đây: **").append(humanMsgs.size()).append("** từ **")
                .append(Math.max(1, senderIds.size())).append(" thành viên**");
        if (!nameMap.isEmpty()) {
            sb.append(" (").append(nameMap.values().stream().distinct().limit(5).collect(Collectors.joining(", "))).append(")");
        }
        sb.append("\n");

        if (!pinned.isEmpty()) {
            sb.append("- **Tin nhắn đang ghim (").append(pinned.size()).append("):**\n");
            for (GroupMessage pm : pinned.stream().limit(3).toList()) {
                String who = pm.getSenderId() != null ? nameMap.getOrDefault(pm.getSenderId(), "Thành viên") : "Thành viên";
                sb.append("  - **").append(who).append(":** ").append(truncate(cleanMentions(pm.getContent()), 120)).append("\n");
            }
        }

        sb.append("- **Các trao đổi mới nhất:**\n");
        for (GroupMessage hm : latestHighlights) {
            String who = hm.getSenderId() != null ? nameMap.getOrDefault(hm.getSenderId(), "Thành viên") : "Thành viên";
            String ts = hm.getCreatedAt() != null ? hm.getCreatedAt().format(TIME_FMT) : "";
            String preview = cleanMentions(hm.getContent());
            if (preview.isBlank()) {
                preview = "IMAGE".equalsIgnoreCase(hm.getMessageType()) ? "[Đã gửi hình ảnh]"
                        : ("FILE".equalsIgnoreCase(hm.getMessageType()) ? "[Đã gửi tệp: " + safeText(hm.getAttachmentName()) + "]" : "[Tin nhắn]");
            }
            sb.append("  - **").append(who).append("**");
            if (!ts.isEmpty()) sb.append(" (").append(ts).append(")");
            sb.append(": ").append(truncate(preview, 130)).append("\n");
        }
        return sb.toString().trim();
    }

    private String buildGroupMembersSummary(ChatGroup group) {
        if (group == null) {
            return "Không tìm thấy thông tin nhóm thảo luận hiện tại.";
        }
        List<ChatGroupMember> memberships = chatGroupMemberRepository.findByGroupId(group.getId());
        Set<Long> uids = memberships.stream().map(ChatGroupMember::getUserId).collect(Collectors.toSet());
        Map<Long, User> userMap = uids.isEmpty() ? Map.of()
                : userRepository.findAllById(uids).stream().collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));

        String typeLabel = switch (group.getType()) {
            case PROJECT -> "Nhóm Dự án";
            case EXECUTIVE -> "Nhóm Ban Giám Đốc";
            default -> "Nhóm Phòng ban";
        };

        StringBuilder sb = new StringBuilder();
        sb.append("**Thông tin nhóm ").append(group.getName()).append(":**\n");
        sb.append("- Phân loại: **").append(typeLabel).append("**\n");
        sb.append("- Tổng số thành viên: **").append(memberships.size()).append(" người**\n");
        if (!userMap.isEmpty()) {
            sb.append("- Danh sách thành viên:\n");
            userMap.values().stream()
                    .sorted(Comparator.comparing(u -> u.getHoTen() != null ? u.getHoTen() : ""))
                    .limit(12)
                    .forEach(u -> sb.append("  - **").append(u.getHoTen()).append("** — ")
                            .append(formatRoleVi(u.getRole() != null ? u.getRole().name() : "NHAN_VIEN")).append("\n"));
            if (userMap.size() > 12) {
                sb.append("  - _...và ").append(userMap.size() - 12).append(" thành viên khác (xem đầy đủ ở bảng Thông tin bên phải)._");
            }
        }
        return sb.toString().trim();
    }

    private String buildProjectGroupOverviewAnswer(Long projectId) {
        TechProject project = techProjectRepository.findById(projectId).orElse(null);
        if (project == null) {
            return "Không tìm thấy thông tin dự án liên kết với nhóm thảo luận này.";
        }
        List<TechProjectSprint> sprints = sprintRepository.findByProjectIdOrderBySprintNumberAsc(projectId);
        List<TechProjectMilestone> milestones = milestoneRepository.findByProjectIdOrderByDueDateAscIdAsc(projectId);
        List<TechMilestoneTask> tasks = taskRepository.findByProjectIdOrderByMilestoneIdAscIdAsc(projectId);

        long doneMilestones = milestones.stream().filter(m -> m.getStatus() == MilestoneStatus.COMPLETED).count();
        long todo = tasks.stream().filter(t -> "TODO".equalsIgnoreCase(t.getStatus())).count();
        long inProg = tasks.stream().filter(t -> "IN_PROGRESS".equalsIgnoreCase(t.getStatus())).count();
        long inRev = tasks.stream().filter(t -> "IN_REVIEW".equalsIgnoreCase(t.getStatus())).count();
        long done = tasks.stream().filter(t -> "DONE".equalsIgnoreCase(t.getStatus())).count();

        StringBuilder sb = new StringBuilder();
        sb.append("**Tổng quan Dự án [").append(project.getProjectCode()).append("] ").append(project.getProjectName()).append(":**\n");
        sb.append("- Trạng thái: **").append(translateProjectStatus(project.getStatus() != null ? project.getStatus().name() : "")).append("**");
        if (project.getStartDate() != null || project.getEndDate() != null) {
            sb.append(" • Lịch trình: **")
                    .append(project.getStartDate() != null ? project.getStartDate().format(DATE_FMT) : "—")
                    .append(" → ")
                    .append(project.getEndDate() != null ? project.getEndDate().format(DATE_FMT) : "—")
                    .append("**");
        }
        sb.append("\n");

        if (!sprints.isEmpty()) {
            long acceptedSprints = sprints.stream().filter(s -> "CLIENT_ACCEPTED".equalsIgnoreCase(s.getStatus())).count();
            TechProjectSprint currentSprint = sprints.stream()
                    .filter(s -> "IN_PROGRESS".equalsIgnoreCase(s.getStatus()) || "REWORK_REQUIRED".equalsIgnoreCase(s.getStatus()))
                    .findFirst()
                    .or(() -> sprints.stream()
                            .filter(s -> "HANDED_OVER_TO_SALES".equalsIgnoreCase(s.getStatus()) || "SUBMITTED_TO_CLIENT".equalsIgnoreCase(s.getStatus()))
                            .findFirst())
                    .or(() -> sprints.stream().filter(s -> "PLANNED".equalsIgnoreCase(s.getStatus())).findFirst())
                    .orElse(sprints.get(sprints.size() - 1));

            sb.append("- **Lộ trình Sprints:** Tổng **").append(sprints.size()).append(" Sprint** (Đã nghiệm thu: **").append(acceptedSprints).append("**)\n");
            if (currentSprint != null) {
                sb.append("- **Sprint hiện tại:** **Sprint ").append(currentSprint.getSprintNumber())
                        .append(" (").append(currentSprint.getSprintCode()).append(" — ").append(currentSprint.getName()).append(")**")
                        .append(" — Trạng thái: **").append(translateSprintStatus(currentSprint.getStatus())).append("**\n");
                sb.append("- **Hạn chót bàn giao Sprint hiện tại:** **")
                        .append(currentSprint.getEndDate() != null ? currentSprint.getEndDate().format(DATE_FMT) : "Chưa đặt")
                        .append("**");
                if (currentSprint.getStartDate() != null) {
                    sb.append(" _(bắt đầu từ ").append(currentSprint.getStartDate().format(DATE_FMT)).append(")_");
                }
                sb.append("\n");
            }
        }

        sb.append("- Mốc bàn giao (Milestones): **").append(doneMilestones).append("/").append(milestones.size()).append("** mốc hoàn thành\n");
        sb.append("- Tiến độ Tasks (**").append(tasks.size()).append(" task**): Chờ làm **").append(todo)
                .append("** • Đang làm **").append(inProg)
                .append("** • Chờ duyệt **").append(inRev)
                .append("** • Hoàn tất **").append(done).append("**");

        List<TechMilestoneTask> openUrgent = tasks.stream()
                .filter(t -> !"DONE".equalsIgnoreCase(t.getStatus()))
                .sorted(Comparator.comparing(TechMilestoneTask::getDueDate, Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(3)
                .toList();
        if (!openUrgent.isEmpty()) {
            sb.append("\n- **Task đang mở cần chú ý:**\n");
            for (TechMilestoneTask t : openUrgent) {
                sb.append("  - ").append(t.getTitle()).append(" (`").append(translateTaskStatus(t.getStatus())).append("`");
                if (t.getDueDate() != null) sb.append(", hạn ").append(t.getDueDate().format(DATE_FMT));
                sb.append(")\n");
            }
        }
        return sb.toString().trim();
    }

    private String buildTechProjectsPortfolioAnswer(User user) {
        if (!canViewTechPortfolio(user)) {
            return "Xin lỗi **" + safeName(user) + "**, danh mục dự án công nghệ chỉ mở cho **Phòng Công nghệ**, **CEO** và **Quản trị viên**.";
        }
        List<TechProject> projects = techProjectRepository.findAllByOrderByCreatedAtDesc();
        if (projects.isEmpty()) {
            return "**Danh mục Dự án Công nghệ:** Hiện chưa có dự án nào được khởi tạo trên hệ thống.";
        }

        long inProgress = projects.stream().filter(p -> p.getStatus() == ProjectStatus.IN_PROGRESS).count();
        long planning = projects.stream().filter(p -> p.getStatus() == ProjectStatus.PLANNING).count();
        long maintenance = projects.stream().filter(p -> p.getStatus() == ProjectStatus.MAINTENANCE).count();
        long completed = projects.stream().filter(p -> p.getStatus() == ProjectStatus.COMPLETED).count();
        long paused = projects.stream().filter(p -> p.getStatus() == ProjectStatus.PAUSED).count();
        long clientCnt = projects.stream().filter(p -> p.getProjectType() == ProjectType.CLIENT).count();
        long internalCnt = projects.size() - clientCnt;

        StringBuilder sb = new StringBuilder();
        sb.append("**Danh mục Dự án Phòng Công nghệ hiện tại:**\n");
        sb.append("- **Tổng số dự án:** **").append(projects.size()).append(" dự án** (Khách hàng: **").append(clientCnt)
                .append("** • Nội bộ: **").append(internalCnt).append("**)\n");
        sb.append("- **Theo trạng thái:** Đang triển khai **").append(inProgress)
                .append("** • Lên kế hoạch **").append(planning)
                .append("** • Bảo trì **").append(maintenance)
                .append("** • Hoàn thành **").append(completed)
                .append("** • Tạm dừng **").append(paused).append("**\n");

        if (isManagerOrExecutive(user)) {
            long pendingStaffing = staffingRequestRepository.countByStatus(TechStaffingRequestStatus.PENDING);
            if (pendingStaffing > 0) {
                sb.append("- Yêu cầu xin cấp nhân sự từ Tech Lead đang chờ duyệt: **").append(pendingStaffing).append(" phiếu**\n");
            }
        }

        sb.append("- **Chi tiết từng dự án:**\n");
        for (TechProject p : projects.stream().limit(10).toList()) {
            List<TechProjectMember> activeMembers = techProjectMemberRepository.findByProjectIdAndIsActiveTrue(p.getId());
            String leadName = activeMembers.stream()
                    .filter(m -> m.getProjectRole() == ProjectRole.TECH_LEAD)
                    .findFirst()
                    .flatMap(m -> userRepository.findById(m.getUserId()))
                    .map(User::getHoTen)
                    .orElse("Chưa chỉ định");
            sb.append("  - **[").append(p.getProjectCode()).append("] ").append(p.getProjectName()).append("** — **")
                    .append(translateProjectStatus(p.getStatus() != null ? p.getStatus().name() : "")).append("** (")
                    .append(activeMembers.size()).append(" kỹ sư • Lead: ").append(leadName).append(")\n");
        }
        return sb.toString().trim();
    }

    private static final List<Role> STAFF_ROLES = List.of(
            Role.NHAN_VIEN, Role.TRUONG_PHONG, Role.GIAM_DOC_PHONG_BAN, Role.CEO);

    /** departmentId = null: toàn công ty (không tính tài khoản quản trị hệ thống). */
    AttendanceDaySummary summarizeAttendance(Long departmentId, LocalDate date) {
        boolean holiday = attendanceRepository.countHolidays(date) > 0;
        return departmentId == null
                ? AttendanceDaySummary.of(date, holiday, userRepository.countByActiveAndRoleIn(true, STAFF_ROLES),
                        attendanceRepository.findActiveStaffByDate(date, STAFF_ROLES))
                : AttendanceDaySummary.of(date, holiday, userRepository.countByDepartmentIdAndActiveTrue(departmentId),
                        attendanceRepository.findActiveStaffByDepartmentIdAndDate(departmentId, date));
    }

    private String absenceText(AttendanceDaySummary att) {
        return "Nghỉ phép/WFH: **" + att.onLeave() + "** • "
                + (att.workingDay() ? "Vắng: **" + att.absent() + "**" : "Ngày nghỉ, không tính vắng");
    }

    void appendCompanyPayrollStatus(ArrayNode target, int month, int year) {
        Map<Long, PayrollReport> byDepartment = new HashMap<>();
        for (PayrollReport report : payrollReportRepository.findByMonthAndYearAndReportLevel(month, year, "DEPARTMENT")) {
            byDepartment.putIfAbsent(report.getDepartmentId(), report);
        }
        for (Department dept : departmentRepository.findAll()) {
            PayrollReport report = byDepartment.get(dept.getId());
            target.addObject().put("departmentName", dept.getTenPhong())
                    .put("reportStatusVi", translatePayrollStatus(report == null ? null : report.getStatus()));
        }
    }

    private String buildDepartmentAttendanceAnswer(User user) {
        LocalDate today = LocalDate.now(VN_ZONE);
        if (user.getDepartmentId() == null) {
            AttendanceDaySummary att = summarizeAttendance(null, today);
            return "**Chấm công toàn công ty ngày " + today.format(DATE_FMT) + ":**\n"
                    + "- Nhân sự có mặt / đi làm: **" + att.presentOrLate() + "/" + att.totalEmployees() + " người**\n"
                    + "- Đúng giờ: **" + att.present() + "** • Đi muộn: **" + att.late() + "** • " + absenceText(att);
        }
        Department dept = departmentRepository.findById(user.getDepartmentId()).orElse(null);
        String deptName = dept != null ? dept.getTenPhong() : ("Phòng ban #" + user.getDepartmentId());
        AttendanceDaySummary att = summarizeAttendance(user.getDepartmentId(), today);
        long pendingExceptions = attendanceRepository.countByExceptionStatusAndDepartmentId("PENDING", user.getDepartmentId());

        return "**Tình hình chấm công " + deptName + " ngày " + today.format(DATE_FMT) + ":**\n"
                + "- Nhân sự có mặt / đi làm: **" + att.presentOrLate() + "/" + att.totalEmployees() + " người**\n"
                + "- Đi muộn: **" + att.late() + "** • " + absenceText(att) + "\n"
                + "- Giải trình chấm công ngoại lệ đang chờ duyệt: **" + pendingExceptions + "**";
    }

    private String buildDepartmentPendingRequestsAnswer(User user) {
        List<EmployeeRequest> pending;
        String scopeLabel;
        if (user.getRole() == Role.CEO || user.getRole() == Role.ADMIN) {
            pending = employeeRequestRepository.findByStatusWithUser(RequestStatus.PENDING);
            scopeLabel = "toàn công ty";
        } else if (user.getDepartmentId() != null) {
            List<Long> deptUserIds = userRepository.findByDepartmentId(user.getDepartmentId()).stream()
                    .map(User::getId).toList();
            pending = deptUserIds.isEmpty() ? List.of()
                    : employeeRequestRepository.findByUserIdInOrderByCreatedAtDesc(deptUserIds).stream()
                            .filter(r -> r.getStatus() == RequestStatus.PENDING || r.getStatus() == RequestStatus.FORWARDED)
                            .toList();
            scopeLabel = departmentRepository.findById(user.getDepartmentId())
                    .map(Department::getTenPhong).orElse("phòng ban của bạn");
        } else {
            return "Tài khoản chưa gắn phòng ban cụ thể.";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("**Đơn từ đang chờ duyệt tại ").append(scopeLabel).append(":** **").append(pending.size()).append(" đơn**\n");
        if (!pending.isEmpty()) {
            for (EmployeeRequest r : pending.stream().limit(5).toList()) {
                String empName = r.getUser() != null ? r.getUser().getHoTen() : "Nhân viên";
                sb.append("- **").append(empName).append("**: ").append(translateRequestType(r.getRequestType()))
                        .append(" (").append(r.getStartDate() != null ? r.getStartDate().format(DATE_FMT) : "—")
                        .append(" → ").append(r.getEndDate() != null ? r.getEndDate().format(DATE_FMT) : "—").append(")\n");
            }
        }
        return sb.toString().trim();
    }

    private String buildStaffingAndRecruitmentStatusAnswer(User user) {
        StringBuilder sb = new StringBuilder();
        sb.append("**Tình hình Tuyển dụng & Xin cấp Nhân sự:**\n");
        if (canViewTechPortfolio(user)) {
            List<TechProjectStaffingRequest> pendingStaffing =
                    staffingRequestRepository.findByStatusOrderByCreatedAtDesc(TechStaffingRequestStatus.PENDING);
            sb.append("- **Phiếu xin cấp nhân sự dự án đang chờ duyệt:** **").append(pendingStaffing.size()).append(" phiếu**\n");
            for (TechProjectStaffingRequest sr : pendingStaffing.stream().limit(3).toList()) {
                sb.append("  - `").append(sr.getRequestCode()).append("` — cần **").append(sr.getQuantity())
                        .append(" ").append(sr.getRequestedRole()).append("** (").append(sr.getAllocationPercent()).append("% tải)\n");
            }
        }

        List<JobRequisition> reqs = (user.getRole() == Role.CEO || user.getRole() == Role.ADMIN)
                ? jobRequisitionRepository.findAll()
                : (user.getDepartmentId() != null ? jobRequisitionRepository.findByDepartmentId(user.getDepartmentId()) : List.of());
        long pendingReq = reqs.stream().filter(r -> r.getStatus() == JobRequisitionStatus.PENDING_APPROVAL).count();
        long approvedReq = reqs.stream().filter(r -> r.getStatus() == JobRequisitionStatus.APPROVED).count();
        sb.append("- **Yêu cầu tuyển dụng:** Tổng **").append(reqs.size()).append("** (Đang chờ duyệt: **")
                .append(pendingReq).append("**, Đã duyệt mở tuyển: **").append(approvedReq).append("**)");
        return sb.toString().trim();
    }

    public boolean canViewTechPortfolio(User user) {
        if (user == null) return false;
        if (user.getRole() == Role.ADMIN || user.getRole() == Role.CEO) return true;
        if (user.getDepartmentId() == null) return false;
        return departmentRepository.findById(user.getDepartmentId())
                .map(d -> TechAccess.isTechDepartmentName(d.getTenPhong()))
                .orElse(false);
    }

    public boolean canViewTechProject(User user, Long projectId) {
        if (canViewTechPortfolio(user)) return true;
        return user != null && projectId != null
                && techProjectMemberRepository.existsByProjectIdAndUserIdAndIsActiveTrue(projectId, user.getId());
    }

    private boolean isManagerOrExecutive(User user) {
        if (user == null || user.getRole() == null) return false;
        return user.getRole() == Role.TRUONG_PHONG
                || user.getRole() == Role.GIAM_DOC_PHONG_BAN
                || user.getRole() == Role.CEO
                || user.getRole() == Role.ADMIN;
    }

    private TechProject findMentionedTechProject(String normQuestion) {
        if (normQuestion == null || normQuestion.isBlank()) return null;
        List<TechProject> all = techProjectRepository.findAllByOrderByCreatedAtDesc();
        return all.stream()
                .filter(p -> {
                    String code = normalize(p.getProjectCode());
                    String name = normalize(p.getProjectName());
                    return (!code.isEmpty() && normQuestion.contains(code))
                            || (!name.isEmpty() && name.length() >= 4 && normQuestion.contains(name));
                })
                .findFirst()
                .orElse(null);
    }

    private String buildMyProjectsAndTasksAnswer(User user) {
        List<TechProject> projects = techProjectRepository.findProjectsByMemberUserId(user.getId());
        List<TechMilestoneTask> myTasks = taskRepository.findByAssigneeIdOrderByDueDateAscIdDesc(user.getId());

        long todo = myTasks.stream().filter(t -> "TODO".equalsIgnoreCase(t.getStatus())).count();
        long inProg = myTasks.stream().filter(t -> "IN_PROGRESS".equalsIgnoreCase(t.getStatus())).count();
        long inRev = myTasks.stream().filter(t -> "IN_REVIEW".equalsIgnoreCase(t.getStatus())).count();
        long done = myTasks.stream().filter(t -> "DONE".equalsIgnoreCase(t.getStatus())).count();

        StringBuilder sb = new StringBuilder();
        sb.append("**Dự án & Nhiệm vụ của ").append(safeName(user)).append(":**\n");
        if (projects.isEmpty()) {
            sb.append("- Hiện bạn chưa được phân bổ vào dự án công nghệ nào đang hoạt động.\n");
        } else {
            sb.append("- **Dự án đang tham gia (").append(projects.size()).append("):**\n");
            for (TechProject p : projects.stream().limit(5).toList()) {
                sb.append("  - **[").append(p.getProjectCode()).append("] ").append(p.getProjectName())
                        .append("** — ").append(translateProjectStatus(p.getStatus() != null ? p.getStatus().name() : "")).append("\n");
            }
        }

        sb.append("- **Nhiệm vụ Sprint được giao (").append(myTasks.size()).append(" task):** Chờ làm **").append(todo)
                .append("** • Đang làm **").append(inProg)
                .append("** • Chờ duyệt **").append(inRev)
                .append("** • Hoàn tất **").append(done).append("**");

        List<TechMilestoneTask> openTasks = myTasks.stream()
                .filter(t -> !"DONE".equalsIgnoreCase(t.getStatus()))
                .limit(4)
                .toList();
        if (!openTasks.isEmpty()) {
            sb.append("\n- **Việc ưu tiên sắp tới:**\n");
            for (TechMilestoneTask t : openTasks) {
                sb.append("  - ").append(t.getTitle()).append(" (`").append(translateTaskStatus(t.getStatus())).append("`");
                if (t.getDueDate() != null) sb.append(", hạn ").append(t.getDueDate().format(DATE_FMT));
                sb.append(")\n");
            }
        }
        return sb.toString().trim();
    }

    private String buildDepartmentHeadcountAnswer(User user, String normQuestion) {
        List<Department> allDepts = departmentRepository.findAll();
        Department requestedDept = findMentionedDepartment(normQuestion, allDepts);

        Department targetDept = requestedDept;
        if (targetDept == null && user.getDepartmentId() != null) {
            targetDept = departmentRepository.findById(user.getDepartmentId()).orElse(null);
        }
        if (targetDept == null) {
            return "Hiện tài khoản của bạn chưa gắn phòng ban cụ thể. Bạn có thể nêu rõ tên phòng ban (nếu có quyền CEO/Admin) để tôi tra cứu.";
        }

        boolean isPrivileged = user.getRole() == Role.ADMIN || user.getRole() == Role.CEO;
        boolean isSameDept = user.getDepartmentId() != null && user.getDepartmentId().equals(targetDept.getId());
        if (!isPrivileged && !isSameDept) {
            return "Xin lỗi **" + safeName(user) + "**, theo phân quyền bảo mật của hệ thống, bạn chỉ có thể tra cứu nhân sự của phòng ban mình phụ trách/tham gia (không xem được nội bộ **"
                    + targetDept.getTenPhong() + "**).";
        }

        long total = userRepository.countByDepartmentId(targetDept.getId());
        List<Object[]> dist = userRepository.getRoleDistributionByDepartmentId(targetDept.getId());

        int myRank = roleRank(user.getRole());
        long subordinates = 0;

        StringBuilder sb = new StringBuilder();
        sb.append("**Thống kê nhân sự ").append(targetDept.getTenPhong()).append(":**\n");
        sb.append("- Tổng nhân sự hiện tại: **").append(total).append(" người**\n");
        if (dist != null && !dist.isEmpty()) {
            sb.append("- Cơ cấu theo cấp bậc:\n");
            for (Object[] row : dist) {
                if (row == null || row.length < 2 || row[0] == null || row[1] == null) continue;
                String roleKey = row[0].toString();
                long cnt = ((Number) row[1]).longValue();
                sb.append("  - ").append(formatRoleVi(roleKey)).append(": **").append(cnt).append(" người**\n");
                if (roleRank(roleKey) < myRank) {
                    subordinates += cnt;
                }
            }
            if (containsAny(normQuestion, "duoi quyen", "cap duoi") && myRank > 1) {
                sb.append("- Số lượng nhân sự **dưới quyền** cấp bậc ").append(formatRoleVi(user.getRole().name()))
                        .append(": **").append(subordinates).append(" người**");
            }
        }
        return sb.toString().trim();
    }

    private String buildAllDepartmentsAnswer() {
        List<Department> depts = departmentRepository.findAll();
        if (depts.isEmpty()) {
            return "Hiện chưa có dữ liệu phòng ban nào trong hệ thống.";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("**Danh sách phòng ban trong công ty (").append(depts.size()).append(" phòng ban):**\n");
        for (Department d : depts) {
            sb.append("- ").append(d.getTenPhong()).append("\n");
        }
        return sb.toString().trim();
    }

    private String buildPayrollStatusAnswer(User user, String normQuestion, AiAssistantMode mode) {
        YearMonth ym = extractYearMonth(normQuestion);
        if (user.getRole() == Role.CEO || user.getRole() == Role.ADMIN) {
            ArrayNode departments = new com.fasterxml.jackson.databind.ObjectMapper().createArrayNode();
            appendCompanyPayrollStatus(departments, ym.getMonthValue(), ym.getYear());
            StringBuilder all = new StringBuilder("**Trạng thái báo cáo lương các phòng — Tháng ")
                    .append(ym.getMonthValue()).append("/").append(ym.getYear()).append(":**");
            for (JsonNode d : departments) {
                all.append("\n- ").append(d.path("departmentName").asText()).append(": **")
                        .append(d.path("reportStatusVi").asText()).append("**");
            }
            return all.toString();
        }
        if (user.getDepartmentId() == null) {
            return "Tài khoản của bạn chưa gắn phòng ban cụ thể nên chưa thể tra cứu báo cáo lương cấp phòng ban.";
        }
        Department dept = departmentRepository.findById(user.getDepartmentId()).orElse(null);
        String deptName = dept != null ? dept.getTenPhong() : ("Phòng ban #" + user.getDepartmentId());

        List<PayrollReport> reports = payrollReportRepository.findByDepartmentIdAndMonthAndYearAndReportLevel(
                user.getDepartmentId(), ym.getMonthValue(), ym.getYear(), "DEPARTMENT");
        PayrollReport report = reports.isEmpty() ? null : reports.get(0);

        StringBuilder sb = new StringBuilder();
        sb.append("**Trạng thái báo cáo lương ").append(deptName)
                .append(" — Tháng ").append(ym.getMonthValue()).append("/").append(ym.getYear()).append(":**\n");
        if (report == null) {
            sb.append("- Tình trạng: **Chưa khởi tạo báo cáo lương** cho kỳ này.\n");
            sb.append("- Bạn có thể kiểm tra tiến độ chốt công tại mục **Quản lý chấm công / Bảng lương**.");
        } else {
            sb.append("- Tình trạng: **").append(translatePayrollStatus(report.getStatus())).append("**\n");
            if (report.getTotalEmployees() != null) {
                sb.append("- Quy mô bảng lương: **").append(report.getTotalEmployees()).append(" nhân sự**");
            }
            if ("REJECTED".equalsIgnoreCase(report.getStatus()) && report.getRejectionReason() != null
                    && !report.getRejectionReason().isBlank() && mode != AiAssistantMode.GROUP_PUBLIC) {
                sb.append("\n- Lý do cần chỉnh sửa: ").append(report.getRejectionReason());
            }
        }
        return sb.toString().trim();
    }

    private String buildMyAttendanceAnswer(User user, String normQuestion) {
        YearMonth ym = extractYearMonth(normQuestion);
        LocalDate start = ym.atDay(1);
        LocalDate end = ym.atEndOfMonth();
        List<Attendance> rows = attendanceRepository.findByEmployeeIdAndDateBetween(user.getId(), start, end);

        long present = rows.stream().filter(a -> "PRESENT".equalsIgnoreCase(a.getStatus())).count();
        long late = rows.stream().filter(a -> "LATE".equalsIgnoreCase(a.getStatus())).count();
        long halfDay = rows.stream().filter(a -> "HALF_DAY".equalsIgnoreCase(a.getStatus())).count();
        long absent = rows.stream().filter(a -> "ABSENT".equalsIgnoreCase(a.getStatus())).count();
        long wfh = rows.stream().filter(a -> "SPECIAL_WFH_LEAVE".equalsIgnoreCase(a.getLoaiNghiPhep())).count();
        long missingOut = rows.stream().filter(a -> a.getTimeIn() != null && a.getTimeOut() == null
                && !"ABSENT".equalsIgnoreCase(a.getStatus())).count();

        StringBuilder sb = new StringBuilder();
        sb.append("**Tổng hợp chấm công cá nhân — Tháng ").append(ym.getMonthValue()).append("/").append(ym.getYear()).append(":**\n");
        if (rows.isEmpty()) {
            sb.append("- Chưa có bản ghi chấm công nào trong tháng ").append(ym.getMonthValue()).append("/").append(ym.getYear()).append(".");
            return sb.toString();
        }
        sb.append("- Tổng số ngày có dữ liệu: **").append(rows.size()).append(" ngày**\n");
        sb.append("- Đúng giờ: **").append(present).append("** • Đi muộn: **").append(late).append("**");
        if (halfDay > 0) sb.append(" • Nửa ngày: **").append(halfDay).append("**");
        if (wfh > 0) sb.append(" • WFH: **").append(wfh).append("**");
        if (absent > 0) sb.append(" • Nghỉ/Vắng: **").append(absent).append("**");
        if (missingOut > 0) {
            sb.append("\n- Lưu ý: Có **").append(missingOut).append(" ngày** chưa ghi nhận giờ ra (check-out).");
        }
        return sb.toString().trim();
    }

    private String buildMyRequestsAnswer(User user) {
        List<EmployeeRequest> requests = employeeRequestRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        if (requests.isEmpty()) {
            return "**Đơn từ cá nhân:** Bạn chưa gửi đơn nghỉ phép, WFH hay tăng ca nào trên hệ thống.";
        }
        long pending = requests.stream().filter(r -> r.getStatus() == RequestStatus.PENDING || r.getStatus() == RequestStatus.FORWARDED).count();
        long approved = requests.stream().filter(r -> r.getStatus() == RequestStatus.APPROVED).count();
        long rejected = requests.stream().filter(r -> r.getStatus() == RequestStatus.REJECTED).count();

        StringBuilder sb = new StringBuilder();
        sb.append("**Tình trạng đơn từ của ").append(safeName(user)).append(" (").append(requests.size()).append(" đơn):**\n");
        sb.append("- Chờ duyệt: **").append(pending).append("** • Đã duyệt: **").append(approved)
                .append("** • Từ chối: **").append(rejected).append("**\n");
        sb.append("- **3 đơn gần nhất:**\n");
        for (EmployeeRequest r : requests.stream().limit(3).toList()) {
            sb.append("  - **").append(translateRequestType(r.getRequestType())).append("** (")
                    .append(r.getStartDate() != null ? r.getStartDate().format(DATE_FMT) : "—")
                    .append(" → ")
                    .append(r.getEndDate() != null ? r.getEndDate().format(DATE_FMT) : "—")
                    .append("): **").append(translateRequestStatus(r.getStatus())).append("**\n");
        }
        return sb.toString().trim();
    }

    private String buildMyIdentityAnswer(User user) {
        String deptName = "Chưa gắn phòng ban";
        if (user.getDepartmentId() != null) {
            deptName = departmentRepository.findById(user.getDepartmentId())
                    .map(Department::getTenPhong).orElse(deptName);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("**Thông tin tài khoản hiện tại:**\n");
        sb.append("- Họ và tên: **").append(safeName(user)).append("**\n");
        if (user.getMaNhanVien() != null && !user.getMaNhanVien().isBlank()) {
            sb.append("- Mã nhân viên: **").append(user.getMaNhanVien()).append("**\n");
        }
        sb.append("- Cấp bậc (Role): **").append(formatRoleVi(user.getRole() != null ? user.getRole().name() : "NHAN_VIEN")).append("**\n");
        sb.append("- Phòng ban: **").append(deptName).append("**");
        return sb.toString();
    }

    // ─── 4. KHO TRI THỨC NGHIỆP VỤ CHUẨN CỦA HỆ THỐNG HRM AI ─────────────────

    private String matchBuiltInKnowledgeBase(String norm) {
        // Chức năng chính của hệ thống HRM AI
        if (containsAny(norm, "chuc nang chinh", "he thong lam gi", "hrm ai la gi",
                "tinh nang cua he thong", "he thong co nhung gi", "gioi thieu he thong")) {
            return """
                    **Các phân hệ chính của hệ thống HRM AI:**
                    - **Quản trị Nhân sự & Vòng đời (HR):** Hồ sơ nhân sự, Pre-boarding, thử việc, hợp đồng, lịch sử công tác & Offboarding.
                    - **Tuyển dụng Thông minh (AI Recruitment):** Yêu cầu tuyển dụng duyệt 3 cấp, đăng tin, lọc & chấm điểm CV bằng AI, đặt lịch phỏng vấn kỹ thuật.
                    - **Chấm công, Đơn từ & Bảng lương:** Chấm công nhận diện khuôn mặt, đơn nghỉ phép/WFH/OT, chốt công, tính lương tự động (BHXH/BHYT/BHTN/TNCN) và phiếu lương cá nhân.
                    - **Quản lý Dự án Công nghệ & Agile Scrum:** Lộ trình Sprint/Milestone/DoD Quality Gate, bảng Kanban Task, nhật ký giờ công (Worklog), Ma trận kỹ năng, Kèm cặp 1-1, Xin cấp nhân sự dự án & Đánh giá hiệu suất 60/40.
                    - **Thảo luận Nhóm (kiểu Zalo PC) & Trợ lý AI:** Phòng chat Phòng ban/Dự án/Ban Giám Đốc, Ghim nhóm cá nhân, Ghim tin nhắn, Bình chọn, Kho Ảnh/File/Link và bộ Trợ lý `@AI-pl`, `@AI-pv`, AI Chatbot.""";
        }

        // Quy trình duyệt yêu cầu tuyển dụng 3 cấp
        if (containsAny(norm, "tuyen dung", "yeu cau tuyen dung", "job requisition", "quy trinh tuyen")) {
            return """
                    **Quy trình duyệt Yêu cầu Tuyển dụng (3 cấp) trên HRM AI:**
                    1. **Khởi tạo đề xuất:** Trưởng phòng / Quản lý chuyên môn tạo Yêu cầu tuyển dụng (có thể gắn dự án công nghệ, kỹ năng chuyên môn, mức độ ưu tiên và dự toán quỹ lương năm +21,5% BHXH DN).
                    2. **Cấp 1 — Giám đốc Phòng ban:** Thẩm định nhu cầu chuyên môn và rà soát công suất nội bộ (Bench).
                    3. **Cấp 2 — Phòng Tài chính - Kế toán:** Kế toán trưởng hoặc Giám đốc Tài chính thẩm định ngân sách quỹ lương.
                    4. **Cấp 3 — Tổng Giám đốc (CEO):** Phê duyệt cuối cùng.
                    5. **Triển khai HR:** Sau khi CEO duyệt, Phòng Nhân sự mở chiến dịch tuyển dụng, tiếp nhận CV và phối hợp hội đồng phỏng vấn chuyên môn.""";
        }

        // Quy định chấm công / nghỉ phép / WFH / đi muộn / OT
        if (containsAny(norm, "quy dinh cham cong", "quy dinh nghi phep", "chinh sach nghi phep",
                "quy dinh di muon", "chinh sach wfh", "he so tang ca", "lam don nghi phep", "nghi phep")) {
            return """
                    **Quy định Chấm công, Nghỉ phép & Tăng ca trên HRM AI:**
                    - **Đi muộn:** Được miễn trừ **1 lần/tháng**; từ lần 2–3 áp dụng mức khấu trừ theo tỷ lệ quy chế, lần thứ 4 khấu trừ **0,5 ngày công**, từ lần thứ 5 khấu trừ **1,0 ngày công**.
                    - **Nghỉ phép & WFH:** Định mức chuẩn **1 ngày phép thường/tháng** và **1 ngày WFH đặc biệt/tháng**; nghỉ nửa ngày tính **0,5 ngày công**.
                    - **Tăng ca (OT):** Hệ số tính công mặc định **1,5x** (áp dụng khi có đơn Tăng ca được phê duyệt).
                    - **Cách nộp đơn:** Vào mục **Đơn từ** trên thanh menu trái → chọn loại đơn (*Nghỉ phép thường, Nghỉ nửa ngày, WFH, Nghỉ không lương, Tăng ca*) và gửi cấp quản lý phê duyệt.""";
        }

        // Quy định lương, bảo hiểm, thuế TNCN
        if (containsAny(norm, "tinh luong", "bao hiem", "bhxh", "thue tncn", "giam tru gia canh", "phieu luong")) {
            return """
                    **Quy chế Tính lương, Bảo hiểm & Thuế TNCN trên HRM AI:**
                    - **Tỷ lệ trích đóng Bảo hiểm (phần người lao động):** BHXH **8%**, BHYT **1,5%**, BHTN **1%** (tổng **10,5%**).
                    - **Giảm trừ gia cảnh thuế TNCN:** Bản thân **15.500.000đ/tháng**, mỗi người phụ thuộc **6.200.000đ/tháng**.
                    - **Luồng phê duyệt bảng lương:** Chốt công → Lập bảng lương phòng → Giám đốc Phòng ban xác nhận → Kế toán trưởng rà soát → CEO phê duyệt → Chi trả & phát hành **Phiếu lương** cá nhân bảo mật.""";
        }

        // Hướng dẫn Tab Thảo luận & @AI-pv / @AI-pl / Quản trị nhóm
        if (containsAny(norm, "ai-pv", "ai-pl", "ghim nhom", "giai tan nhom", "roi nhom", "them thanh vien", "thao luan")) {
            return """
                    **Hướng dẫn sử dụng Tab Thảo luận & Trợ lý AI trong nhóm:**
                    - **`@AI-pl` (Công khai):** Gọi AI hỗ trợ công khai cho cả nhóm (tóm tắt cuộc trao đổi, kiểm tra tiến độ dự án/Sprint/Task, thông tin nhóm). Tự động chặn dữ liệu cá nhân nhạy cảm.
                    - **`@AI-pv` (Riêng tư):** Gọi AI trả lời riêng — **chỉ mình bạn nhìn thấy** cả câu hỏi lẫn câu trả lời (có thể hỏi thêm chấm công, đơn từ, task cá nhân).
                    - **Ghim nhóm cá nhân:** Di chuột vào thẻ nhóm ở cột trái (hoặc bấm nút Ghim ở thanh tiêu đề / bảng thông tin) để đưa nhóm quan trọng lên đầu danh sách của riêng bạn.
                    - **Quản trị Nhóm Dự án:** Tech Lead dự án, Trưởng phòng CN & Giám đốc CN có quyền **Thêm/Xóa thành viên** (mời được nhân sự toàn công ty); mọi thành viên có thể **Rời nhóm**; duy nhất **Tech Lead dự án** có quyền **Giải tán nhóm**.""";
        }

        // Quy trình Agile / Sprint / DoD / Worklog / Xin cấp nhân sự
        if (containsAny(norm, "quality gate", "dod", "worklog", "ghi gio cong", "xin cap nhan su", "kanban", "scrum")) {
            return """
                    **Quy trình Thực thi Dự án Công nghệ (Agile Scrum) trên HRM AI:**
                    - **Sprint & Milestone:** Mỗi Sprint (Hợp đồng gốc hoặc Change Request) có tổng trọng số Milestone ≤ 100%. Khi Sprint đã **Khách hàng nghiệm thu**, hệ thống tự khóa Sửa/Xóa để bảo toàn dữ liệu.
                    - **DoD Quality Gate:** Mốc bàn giao chỉ chốt hoàn thành **100%** khi toàn bộ tiêu chí DoD bắt buộc đã được nghiệm thu (nếu thiếu sẽ dừng ở 95%).
                    - **Kanban Task & 4-Eyes:** Kỹ sư cập nhật Task qua 4 cột (*Chờ làm → Đang làm → Chờ duyệt → Hoàn tất*), Tech Lead / Quản lý thẩm định trước khi chốt `DONE`.
                    - **Nhật ký giờ công (Worklog):** Tối đa **16 giờ/ngày** trên tất cả dự án, không log ngày tương lai.
                    - **Xin cấp nhân sự:** Tech Lead gửi yêu cầu bổ sung kỹ sư ngay trên trang Chi tiết Dự án; hệ thống tự gợi ý kỹ sư phù hợp để Trưởng phòng / Giám đốc Công nghệ duyệt cấp trực tiếp.""";
        }

        return null;
    }

    // ─── 5. THÔNG ĐIỆP HƯỚNG DẪN & DEFAULT FALLBACK ──────────────────────────

    private String buildWelcomeGuide(AiAssistantMode mode, User user, ChatGroup group) {
        String name = safeName(user);
        return switch (mode) {
            case GROUP_PRIVATE -> "**Xin chào " + name + "!** Bạn đang trò chuyện riêng tư với **`@AI-pv`**"
                    + (group != null ? " trong nhóm **" + group.getName() + "**" : "")
                    + " _(chỉ mình bạn nhìn thấy hội thoại này)_.\n\n"
                    + "Bạn có thể hỏi tôi:\n"
                    + "- `Tóm tắt nội dung nhóm vừa rồi`\n"
                    + "- `Tiến độ dự án và các task hiện tại`\n"
                    + "- `Chấm công tháng này của tôi` / `Trạng thái đơn từ của tôi`\n"
                    + "- `Phòng tôi có bao nhiêu người?` / `Báo cáo lương tháng này đã duyệt chưa?`";
            case GROUP_PUBLIC -> "**Xin chào nhóm " + (group != null ? group.getName() : "") + "!** Tôi là **`@AI-pl`** (Trợ lý AI công khai của nhóm).\n\n"
                    + "Các câu hỏi công khai tôi hỗ trợ tốt:\n"
                    + "- `Tóm tắt nội dung trao đổi gần đây của nhóm`\n"
                    + "- `Tổng quan tiến độ dự án, Sprint và Task` _(với Nhóm Dự án)_\n"
                    + "- `Danh sách thành viên nhóm` / `Phòng mình có bao nhiêu nhân sự?`\n"
                    + "- `Quy trình duyệt tuyển dụng` / `Quy định chấm công & nghỉ phép`\n\n"
                    + "_Lưu ý: Nếu cần hỏi thông tin cá nhân (chấm công riêng, đơn từ cá nhân), hãy dùng **`@AI-pv`** nhé._";
            case CHATBOT_PERSONAL -> "**Xin chào " + name + "!** Tôi là **HRM AI Assistant**.\n\n"
                    + "Bạn có thể hỏi trực tiếp:\n"
                    + "- `Phòng tôi có bao nhiêu người?`\n"
                    + "- `Báo cáo lương tháng này đã duyệt chưa?`\n"
                    + "- `Chấm công tháng này của tôi` / `Trạng thái đơn từ của tôi`\n"
                    + "- `Dự án và task của tôi` / `Quy trình duyệt yêu cầu tuyển dụng`";
        };
    }

    private String buildGracefulUnknownFallback(AiAssistantMode mode, User user, ChatGroup group) {
        StringBuilder sb = new StringBuilder();
        sb.append("Hiện kết nối tới **Google Gemini API** đang tạm gián đoạn, nên **")
                .append(mode.getDisplayName())
                .append("** đang hoạt động ở **Chế độ dự phòng cục bộ** (chưa phân tích được câu hỏi tự do phức tạp này).\n\n");
        sb.append("Trong lúc chờ kết nối AI khôi phục, bạn vẫn có thể tra cứu tức thì dữ liệu thật từ hệ thống bằng các câu hỏi sau:\n");
        if (mode.isGroupContext()) {
            sb.append("- **Tóm tắt nhóm:** _\"Tóm tắt nội dung nhóm vừa rồi\"_\n");
            sb.append("- **Thành viên nhóm:** _\"Nhóm này gồm những thành viên nào?\"_\n");
            if (group != null && group.getType() == ChatGroupType.PROJECT) {
                sb.append("- **Tiến độ dự án:** _\"Tổng quan tiến độ dự án và Sprint hiện tại\"_\n");
            }
        }
        sb.append("- **Nhân sự & Phòng ban:** _\"Phòng tôi có bao nhiêu người?\"_, _\"Danh sách các phòng ban\"_\n");
        sb.append("- **Báo cáo lương:** _\"Báo cáo lương tháng này đã duyệt chưa?\"_\n");
        if (mode.isPersonalDataAllowed()) {
            sb.append("- **Dữ liệu cá nhân:** _\"Chấm công tháng này của tôi\"_, _\"Đơn từ của tôi\"_, _\"Dự án và task của tôi\"_\n");
        }
        sb.append("- **Quy trình nội bộ:** _\"Quy trình tuyển dụng\"_, _\"Quy định chấm công nghỉ phép\"_, _\"Chức năng chính của hệ thống\"_");
        return sb.toString();
    }

    // ─── 6. HELPERS CHUẨN HÓA TIẾNG VIỆT & FORMATTER ─────────────────────────

    public static String normalize(String input) {
        if (input == null) return "";
        String decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9/\\s-]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return decomposed;
    }

    private Set<String> tokenizeMeaningful(String norm) {
        if (norm == null || norm.isBlank()) return Set.of();
        return Arrays.stream(norm.split("\\s+"))
                .filter(t -> t.length() >= 2 && !STOP_WORDS.contains(t))
                .collect(Collectors.toSet());
    }

    private boolean containsAny(String haystack, String... needles) {
        if (haystack == null || haystack.isEmpty()) return false;
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }

    private boolean isOutOfScope(String norm) {
        for (String p : OUT_OF_SCOPE_PATTERNS) {
            if (norm.contains(p)) return true;
        }
        return false;
    }

    private boolean isPureGreeting(String norm) {
        return Set.of("hi", "hello", "hey", "chao", "xin chao", "chao ban", "chao ai", "ban la ai", "help", "tro giup")
                .contains(norm);
    }

    private boolean isPersonalSensitiveQuery(String norm) {
        return containsAny(norm,
                "luong cua toi", "luong ca nhan", "phieu luong cua toi", "thu nhap cua toi",
                "muc luong cua", "luong giam doc", "luong truong phong", "luong sep",
                "cham cong cua toi", "don cua toi", "don nghi phep cua toi", "nghi phep cua toi");
    }

    private Department findMentionedDepartment(String normQuestion, List<Department> allDepts) {
        if (allDepts == null || allDepts.isEmpty()) return null;
        return allDepts.stream()
                .filter(d -> d.getTenPhong() != null && !d.getTenPhong().isBlank())
                .sorted(Comparator.comparingInt((Department d) -> d.getTenPhong().length()).reversed())
                .filter(d -> {
                    String full = normalize(d.getTenPhong());
                    String shortName = full.replaceFirst("^phong\\s+", "").trim();
                    return normQuestion.contains(full)
                            || (!shortName.isEmpty() && shortName.length() >= 3 && normQuestion.contains(shortName));
                })
                .findFirst()
                .orElse(null);
    }

    private YearMonth extractYearMonth(String normQuestion) {
        YearMonth now = YearMonth.now(VN_ZONE);
        if (normQuestion.contains("thang truoc") || normQuestion.contains("thang roi")) {
            return now.minusMonths(1);
        }
        if (normQuestion.contains("thang sau") || normQuestion.contains("thang toi")) {
            return now.plusMonths(1);
        }
        Matcher m1 = MONTH_YEAR_PATTERN.matcher(normQuestion);
        if (m1.find()) {
            int month = Integer.parseInt(m1.group(1));
            int year = m1.group(2) != null ? Integer.parseInt(m1.group(2)) : now.getYear();
            if (month >= 1 && month <= 12) {
                return YearMonth.of(year, month);
            }
        }
        Matcher m2 = SLASH_MONTH_YEAR_PATTERN.matcher(normQuestion);
        if (m2.find()) {
            int month = Integer.parseInt(m2.group(1));
            int year = Integer.parseInt(m2.group(2));
            return YearMonth.of(year, month);
        }
        return now;
    }

    private List<FaqCache> safeAllFaqCaches() {
        try {
            List<FaqCache> list = faqCacheRepository.findAll();
            return list != null ? list : List.of();
        } catch (Exception e) {
            return List.of();
        }
    }

    public static int roleRank(Role role) {
        return role != null ? roleRank(role.name()) : 1;
    }

    public static int roleRank(String roleName) {
        if (roleName == null) return 1;
        return switch (roleName.toUpperCase(Locale.ROOT)) {
            case "ADMIN" -> 5;
            case "CEO" -> 4;
            case "GIAM_DOC_PHONG_BAN", "DIRECTOR" -> 3;
            case "TRUONG_PHONG", "MANAGER" -> 2;
            default -> 1;
        };
    }

    public static String formatRoleVi(String roleName) {
        if (roleName == null) return "Nhân viên";
        return switch (roleName.toUpperCase(Locale.ROOT)) {
            case "ADMIN" -> "Quản trị viên (ADMIN)";
            case "CEO" -> "Tổng Giám đốc (CEO)";
            case "GIAM_DOC_PHONG_BAN", "DIRECTOR" -> "Giám đốc Phòng ban";
            case "TRUONG_PHONG", "MANAGER" -> "Trưởng phòng";
            default -> "Nhân viên";
        };
    }

    public static String translatePayrollStatus(String status) {
        if (status == null || status.isBlank()) return "Chưa khởi tạo";
        return switch (status.toUpperCase(Locale.ROOT)) {
            case "ATTENDANCE_CLOSED" -> "Đã chốt công — chờ lập bảng lương";
            case "ATTENDANCE_REOPENED" -> "Đã mở lại bảng công để điều chỉnh";
            case "DRAFT" -> "Bản nháp (đang hoàn thiện)";
            case "PENDING_DIRECTOR" -> "Đang chờ Giám đốc Phòng ban xác nhận";
            case "PENDING_CHIEF_ACCOUNTANT" -> "Đang chờ Kế toán trưởng thẩm định";
            case "PENDING_CEO" -> "Đang chờ Tổng Giám đốc (CEO) phê duyệt";
            case "APPROVED_BY_CEO", "APPROVED" -> "Đã được CEO phê duyệt (chờ chi trả)";
            case "PAID" -> "Đã chi trả lương hoàn tất";
            case "REJECTED" -> "Bị trả lại — cần điều chỉnh";
            default -> status;
        };
    }

    private String appendGuidanceIfPresent(String primaryAnswer, Optional<HrmNavigationGuide.TabPointer> uninstalledTopic) {
        if (uninstalledTopic == null || uninstalledTopic.isEmpty()) {
            return primaryAnswer;
        }
        return primaryAnswer + "\n\n" + uninstalledTopic.get().toGuidanceSentence();
    }

    public static String translateSprintStatus(String status) {
        if (status == null || status.isBlank()) return "Kế hoạch";
        return switch (status.toUpperCase(Locale.ROOT)) {
            case "PLANNED" -> "Kế hoạch";
            case "IN_PROGRESS" -> "Đang triển khai";
            case "HANDED_OVER_TO_SALES" -> "Đã bàn giao Kinh doanh";
            case "SUBMITTED_TO_CLIENT" -> "Đã gửi khách hàng";
            case "CLIENT_ACCEPTED" -> "Khách đã nghiệm thu";
            case "REWORK_REQUIRED" -> "Cần sửa lại";
            default -> status;
        };
    }

    private String translateProjectStatus(String status) {
        if (status == null) return "Đang cập nhật";
        return switch (status.toUpperCase(Locale.ROOT)) {
            case "PLANNING" -> "Lên kế hoạch";
            case "IN_PROGRESS" -> "Đang triển khai";
            case "MAINTENANCE" -> "Bảo trì";
            case "COMPLETED" -> "Hoàn thành";
            case "PAUSED" -> "Tạm dừng";
            default -> status;
        };
    }

    private String translateTaskStatus(String status) {
        if (status == null) return "Chờ làm";
        return switch (status.toUpperCase(Locale.ROOT)) {
            case "IN_PROGRESS" -> "Đang làm";
            case "IN_REVIEW" -> "Chờ duyệt";
            case "DONE" -> "Hoàn tất";
            default -> "Chờ làm";
        };
    }

    private String translateRequestType(RequestType type) {
        if (type == null) return "Đơn từ";
        return switch (type) {
            case NORMAL_LEAVE -> "Nghỉ phép thường";
            case HALF_DAY_LEAVE -> "Nghỉ nửa ngày";
            case SPECIAL_WFH_LEAVE -> "Làm việc từ xa (WFH)";
            case UNPAID_LEAVE -> "Nghỉ không lương";
            case OVERTIME -> "Tăng ca (OT)";
        };
    }

    private String translateRequestStatus(RequestStatus status) {
        if (status == null) return "Chờ duyệt";
        return switch (status) {
            case PENDING -> "Đang chờ duyệt";
            case FORWARDED -> "Đã chuyển cấp trên";
            case APPROVED -> "Đã duyệt";
            case REJECTED -> "Bị từ chối";
            case CANCELLED -> "Đã hủy";
        };
    }

    private String cleanMentions(String content) {
        if (content == null) return "";
        return content.replaceAll("(?i)@ai-pv\\b|(?i)@ai-pl\\b|(?i)@ai(?=\\s|$)", "").trim();
    }

    private String truncate(String s, int maxLen) {
        if (s == null) return "";
        return s.length() <= maxLen ? s : s.substring(0, maxLen).trim() + "...";
    }

    private String safeName(User user) {
        return user != null && user.getHoTen() != null && !user.getHoTen().isBlank() ? user.getHoTen() : "bạn";
    }

    private String safeText(String s) {
        return s != null && !s.isBlank() ? s : "tệp đính kèm";
    }
}
