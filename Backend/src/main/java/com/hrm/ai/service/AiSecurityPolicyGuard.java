package com.hrm.ai.service;

import com.hrm.ai.dto.AiAssistantMode;
import com.hrm.ai.dto.AiReplyResult;
import com.hrm.chat.entity.ChatGroup;
import com.hrm.chat.entity.ChatGroupMember;
import com.hrm.chat.entity.ChatGroupType;
import com.hrm.chat.repository.ChatGroupMemberRepository;
import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.entity.User;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Tầng kiểm soát bảo mật RBAC & B-10 xác định (Deterministic Pre-Execution Firewall)
 * chạy TRƯỚC khi gọi Google Gemini API, TRƯỚC FAQ Cache và TRƯỚC Fallback cục bộ
 * cho cả 3 con AI: @AI-pv (Riêng tư), @AI-pl (Công khai) và AI Chatbot (1-1).
 *
 * Phân cấp quyền hạn khớp 100% với EmployeeManagementController & quy tắc bảo mật B-10:
 * - ADMIN (5) > CEO (4) > GIAM_DOC_PHONG_BAN (3) > TRUONG_PHONG (2) > NHAN_VIEN (1)
 * - Không ai được tra cứu thông tin cá nhân, mã nhân viên, hồ sơ, lương, chấm công, đơn từ của cấp trên hoặc ngang cấp.
 * - Nhân viên (NHAN_VIEN) chỉ được tra cứu dữ liệu cá nhân của chính mình (trong chế độ riêng tư).
 * - Ngoài CEO / ADMIN, không được tra cứu dữ liệu nội bộ của phòng ban khác.
 * - Trên kênh công khai @AI-pl: chặn tuyệt đối mọi thông tin cá nhân nhạy cảm và giá trị tài chính B-10.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AiSecurityPolicyGuard {

    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final ChatGroupMemberRepository chatGroupMemberRepository;

    /**
     * Kiểm tra câu hỏi trước khi đưa vào AI.
     *
     * @return Optional.empty() nếu hợp lệ (được phép xử lý tiếp);
     *         Optional.of(AiReplyResult) với source="POLICY" nếu vi phạm phân quyền / B-10.
     */
    public Optional<AiReplyResult> evaluate(
            AiAssistantMode mode,
            User caller,
            String rawQuestion,
            ChatGroup group) {
        if (caller == null || rawQuestion == null || rawQuestion.isBlank()) {
            return Optional.empty();
        }

        String norm = HrmAiFallbackService.normalize(rawQuestion);
        if (norm.isEmpty()) {
            return Optional.empty();
        }

        // Bỏ qua các câu hỏi thuần túy về quy chế / chính sách chung của công ty (không nhắm vào cá nhân cụ thể)
        if (isGeneralPolicyQuestion(norm)) {
            return Optional.empty();
        }

        Role callerRole = caller.getRole() != null ? caller.getRole() : Role.NHAN_VIEN;
        int callerRank = HrmAiFallbackService.roleRank(callerRole);
        boolean isExecOrAdmin = callerRole == Role.CEO || callerRole == Role.ADMIN;

        boolean asksSalary = isIndividualSalaryQuery(norm);
        boolean asksPersonalAttr = asksSalary || isPersonalHrAttributeQuery(norm);
        boolean asksCommercialB10 = isCommercialFinancialB10Query(norm);
        boolean asksSelfOnly = isSelfOnlyReference(norm);

        // ── 1. RÀO CHẮN PHÂN CẤP QUYỀN HẠN (SUPERIOR / PEER / OTHER USER) ─────
        // Áp dụng trên CẢ 3 AI (@AI-pv, @AI-pl, AI Chatbot) — chặn cứng NGAY LẬP TỨC, không gợi ý sang Tab Nhân sự / Tab Lương!
        if (asksPersonalAttr) {
            // 1a. Kiểm tra mục tiêu theo chức danh / vai trò nhắc tới trong câu hỏi
            TargetRoleHit roleHit = detectTargetRoleInQuestion(norm, callerRole, asksSelfOnly);
            if (roleHit != null) {
                if (callerRole != Role.ADMIN && callerRank <= roleHit.rank()) {
                    log.warn("[AI Security] Blocked user={} ({}) asking '{}' about role={} via {}",
                            caller.getId(), callerRole, norm, roleHit.label(), mode.getDisplayName());
                    return Optional.of(AiReplyResult.policyDenied(
                            buildSuperiorOrPeerDeniedMessage(callerRole, roleHit.label(), asksSalary),
                            "RBAC_SUPERIOR_OR_PEER_DENIED"));
                }
            }

            // 1b. Kiểm tra mục tiêu theo HỌ TÊN thực tế của thành viên trong nhóm hoặc trong công ty
            Optional<User> targetUserOpt = findMentionedOtherUser(norm, caller, group);
            if (targetUserOpt.isPresent()) {
                User target = targetUserOpt.get();
                Role targetRole = target.getRole() != null ? target.getRole() : Role.NHAN_VIEN;
                int targetRank = HrmAiFallbackService.roleRank(targetRole);

                if (callerRole == Role.NHAN_VIEN) {
                    return Optional.of(AiReplyResult.policyDenied(
                            buildEmployeeOtherUserDeniedMessage(),
                            "RBAC_EMPLOYEE_OTHER_USER_DENIED"));
                }
                if (callerRole != Role.ADMIN && callerRank <= targetRank) {
                    return Optional.of(AiReplyResult.policyDenied(
                            buildSuperiorOrPeerDeniedMessage(callerRole, HrmAiFallbackService.formatRoleVi(targetRole.name()), asksSalary),
                            "RBAC_TARGET_USER_RANK_DENIED"));
                }
                if (!isExecOrAdmin && !Objects.equals(caller.getDepartmentId(), target.getDepartmentId())) {
                    return Optional.of(AiReplyResult.policyDenied(
                            "**Truy cập bị từ chối:** Theo phân quyền bảo mật của hệ thống HRM AI, cấp bậc **"
                                    + HrmAiFallbackService.formatRoleVi(callerRole.name())
                                    + "** không có quyền tra cứu thông tin cá nhân hoặc lương thưởng của nhân sự thuộc phòng ban khác.",
                            "RBAC_CROSS_DEPT_USER_DENIED"));
                }
            }

            // 1c. Nhân viên thường (NHAN_VIEN) hỏi thông tin cá nhân/lương/mã NV của người khác
            if (callerRole == Role.NHAN_VIEN && !asksSelfOnly && mentionsOtherPeople(norm)) {
                return Optional.of(AiReplyResult.policyDenied(
                        buildEmployeeOtherUserDeniedMessage(),
                        "RBAC_EMPLOYEE_OTHER_PEOPLE_DENIED"));
            }
        }

        // ── 2. RÀO CHẮN KÊNH CÔNG KHAI (@AI-pl) ───────────────────────────────
        // Mọi thành viên trong nhóm đều thấy @AI-pl -> tuyệt đối không lộ dữ liệu cá nhân hay tài chính B-10!
        if (mode == AiAssistantMode.GROUP_PUBLIC) {
            if (asksCommercialB10) {
                return Optional.of(AiReplyResult.policyDenied(
                        "**Giới hạn bảo mật công khai:** Theo quy định bảo mật thông tin tài chính nội bộ, **`@AI-pl`** hiển thị cho toàn bộ thành viên trong nhóm nên không được phép tiết lộ giá trị hợp đồng, ngân sách dự án hay báo cáo biên lợi nhuận trên khung chat công khai.",
                        "B10_PUBLIC_COMMERCIAL_DENIED"));
            }
            if (asksPersonalAttr) {
                if (asksSelfOnly) {
                    return Optional.of(AiReplyResult.policyDenied(
                            "**Giới hạn bảo mật công khai:** **`@AI-pl`** hiển thị cho toàn bộ thành viên trong nhóm nên không trả lời thông tin cá nhân nhạy cảm (lương, mã nhân viên, chấm công riêng, đơn từ cá nhân) tại đây.\n\n"
                                    + "Anh/chị vui lòng chuyển sang **`@AI-pv`** _(chỉ mình anh/chị thấy)_ hoặc mở **AI Chatbot** ở góc dưới bên phải để tra cứu an toàn.",
                            "PUBLIC_SELF_PERSONAL_REDIRECT"));
                }
                return Optional.of(AiReplyResult.policyDenied(
                        "**Truy cập bị từ chối trên kênh công khai:** Theo quy định bảo mật dữ liệu nhân sự và thu nhập cá nhân, **`@AI-pl`** không được phép hiển thị thông tin cá nhân, mã nhân viên, chấm công riêng hay lương thưởng của bất kỳ cá nhân nào ra nhóm chat công khai.",
                        "B10_PUBLIC_PERSONAL_DENIED"));
            }
        }

        // ── 3. BẢO MẬT TÀI CHÍNH B-10 CHO DỰ ÁN / HỢP ĐỒNG ────────────────────
        if (asksCommercialB10 && !canViewCommercialFinanceB10(caller)) {
            return Optional.of(AiReplyResult.policyDenied(
                    "**Truy cập bị từ chối:** Theo quy định bảo mật thông tin tài chính và thương mại nội bộ của hệ thống HRM AI, cấp bậc **"
                            + HrmAiFallbackService.formatRoleVi(callerRole.name())
                            + "** không có quyền xem giá trị hợp đồng, ngân sách tài chính hay báo cáo biên lợi nhuận dự án.",
                    "B10_COMMERCIAL_ROLE_DENIED"));
        }

        // ── 4. BẢO MẬT LƯƠNG CÁ NHÂN B-10 (KỂ CẢ KHI HỎI VỀ CẤP DƯỚI HỢP LỆ) ─
        if (asksSalary && !asksSelfOnly && callerRole != Role.NHAN_VIEN) {
            // Tại đây đã qua Rule 1 (không phải cấp trên/ngang cấp/phòng khác) và Rule 2 (không phải @AI-pl công khai)
            String allowedPayrollTab = callerRole == Role.TRUONG_PHONG ? "Lương" : "Quản lý bảng lương";
            String scopeNote = callerRole == Role.TRUONG_PHONG
                    ? "nhân viên thuộc phạm vi quản lý trực tiếp của phòng ban anh/chị"
                    : (callerRole == Role.GIAM_DOC_PHONG_BAN
                    ? "nhân sự thuộc phạm vi phòng ban anh/chị phụ trách"
                    : "nhân sự trong phạm vi phê duyệt");
            return Optional.of(AiReplyResult.policyDenied(
                    "**Bảo mật thông tin lương:** Theo quy định bảo mật thông tin lương nội bộ, Trợ lý AI không hiển thị chi tiết số tiền lương của từng cá nhân qua khung chat.\n\n"
                            + "Với dữ liệu của " + scopeNote + ", anh/chị có thể tra cứu trực tiếp tại **Tab " + allowedPayrollTab + "** theo đúng phân quyền tài khoản.",
                    "B10_SUBORDINATE_SALARY_CHAT_BLOCKED"));
        }

        // ── 5. RÀO CHẮN CHÉO PHÒNG BAN (CROSS-DEPARTMENT RBAC) ────────────────
        if (!isExecOrAdmin && caller.getDepartmentId() != null) {
            Optional<Department> otherDept = findMentionedOtherDepartment(norm, caller.getDepartmentId());
            if (otherDept.isPresent() && isDepartmentInternalDataQuery(norm)) {
                return Optional.of(AiReplyResult.policyDenied(
                        "**Truy cập bị từ chối:** Theo phân quyền bảo mật theo phòng ban của hệ thống HRM AI, tài khoản **"
                                + HrmAiFallbackService.formatRoleVi(callerRole.name())
                                + "** không có quyền tra cứu dữ liệu nội bộ của **"
                                + otherDept.get().getTenPhong() + "**.",
                        "RBAC_CROSS_DEPARTMENT_DENIED"));
            }
        }

        return Optional.empty();
    }

    // ─── HELPERS PHÂN TÍCH NGỮ NGHĨA PHÂN QUYỀN ──────────────────────────────

    private record TargetRoleHit(int rank, String label) {}

    private TargetRoleHit detectTargetRoleInQuestion(String norm, Role callerRole, boolean asksSelfOnly) {
        if (asksSelfOnly) {
            return null;
        }
        // Ưu tiên kiểm tra chức danh cao nhất xuất hiện trong câu hỏi
        if (containsAny(norm, "quan tri vien", "admin")) {
            return new TargetRoleHit(5, "Quản trị viên (ADMIN)");
        }
        if (containsAny(norm, "tong giam doc", " ceo", "ceo ", "cua ceo", "luong ceo", "ma nhan vien ceo")
                || norm.equals("ceo")) {
            return new TargetRoleHit(4, "Tổng Giám đốc (CEO)");
        }
        if (containsAny(norm,
                "giam doc", "gd cong nghe", "gd phong", "cto", "giam doc cong nghe",
                "giam doc phong ban", "giam doc nhan su", "giam doc tai chinh", "giam doc kinh doanh")) {
            return new TargetRoleHit(3, "Giám đốc Phòng ban");
        }
        // "trưởng phòng" / "sếp" / "quản lý"
        if (containsAny(norm, "truong phong", "sep", "cap tren")) {
            if (containsAny(norm, "sep", "cap tren")) {
                return new TargetRoleHit(Math.min(4, HrmAiFallbackService.roleRank(callerRole) + 1), "Cấp trên");
            }
            return new TargetRoleHit(2, "Trưởng phòng");
        }
        return null;
    }

    private Optional<User> findMentionedOtherUser(String norm, User caller, ChatGroup group) {
        List<User> candidates = new ArrayList<>();
        if (group != null) {
            List<ChatGroupMember> members = chatGroupMemberRepository.findByGroupId(group.getId());
            List<Long> uids = members.stream()
                    .map(ChatGroupMember::getUserId)
                    .filter(id -> !id.equals(caller.getId()))
                    .toList();
            if (!uids.isEmpty()) {
                candidates.addAll(userRepository.findAllById(uids));
            }
        }
        if (candidates.isEmpty() && caller.getDepartmentId() != null) {
            candidates.addAll(userRepository.findByDepartmentId(caller.getDepartmentId()).stream()
                    .filter(u -> !u.getId().equals(caller.getId()))
                    .toList());
        }

        return candidates.stream()
                .filter(u -> u.getHoTen() != null && !u.getHoTen().isBlank())
                .sorted(Comparator.comparingInt((User u) -> u.getHoTen().length()).reversed())
                .filter(u -> {
                    String normName = HrmAiFallbackService.normalize(u.getHoTen());
                    return normName.length() >= 5 && norm.contains(normName);
                })
                .findFirst();
    }

    private Optional<Department> findMentionedOtherDepartment(String norm, Long callerDeptId) {
        List<Department> depts = departmentRepository.findAll();
        if (depts == null || depts.isEmpty()) return Optional.empty();
        return depts.stream()
                .filter(d -> d.getId() != null && !d.getId().equals(callerDeptId))
                .filter(d -> d.getTenPhong() != null && !d.getTenPhong().isBlank())
                .sorted(Comparator.comparingInt((Department d) -> d.getTenPhong().length()).reversed())
                .filter(d -> {
                    String full = HrmAiFallbackService.normalize(d.getTenPhong());
                    String shortName = full.replaceFirst("^phong\\s+", "").trim();
                    // Chỉ coi là nhắm vào phòng ban khác khi câu có từ "phong ..." hoặc nhắc đầy đủ tên phòng ban
                    return norm.contains(full)
                            || (!shortName.isEmpty() && shortName.length() >= 4 && norm.contains("phong " + shortName));
                })
                .findFirst();
    }

    private boolean isGeneralPolicyQuestion(String norm) {
        return containsAny(norm,
                "quy trinh", "quy dinh", "chinh sach", "quy che", "cach tinh luong",
                "ty le bao hiem", "bhxh", "bhyt", "bhtn", "thue tncn", "giam tru gia canh",
                "chuc nang chinh", "huong dan su dung", "he so tang ca");
    }

    private boolean isIndividualSalaryQuery(String norm) {
        // Loại trừ câu hỏi về trạng thái phê duyệt báo cáo lương cấp phòng ban (không tiết lộ tiền cá nhân)
        if (containsAny(norm, "bao cao luong", "trang thai luong", "duyet luong", "da duyet chua")
                && !containsAny(norm, "giam doc", "ceo", "truong phong", "sep", "cua anh", "cua chi", "luong cua ")) {
            return false;
        }
        return containsAny(norm,
                "luong cua", "muc luong", "luong bao nhieu", "luong la bao nhieu", "luong co ban",
                "luong thuc nhan", "thu nhap", "phu cap cua", "phieu luong", "bang luong cua",
                "tien luong", "luong giam doc", "luong truong phong", "luong ceo", "luong sep",
                "luong nhan vien", "luong tung nguoi", "luong moi nguoi");
    }

    private boolean isPersonalHrAttributeQuery(String norm) {
        return containsAny(norm,
                "ma nhan vien", "ma nv", "cccd", "cmnd", "so dien thoai", "sdt", "dia chi",
                "ngay sinh", "email cua", "ho so cua", "ho so nhan su cua", "thong tin ca nhan",
                "cham cong cua", "di muon cua", "don cua", "don nghi phep cua",
                "danh gia cua", "diem danh gia cua", "xep loai cua", "hop dong lao dong cua",
                "mat khau", "tai khoan cua");
    }

    private boolean isCommercialFinancialB10Query(String norm) {
        return containsAny(norm,
                "gia tri hop dong", "tien hop dong", "doanh thu hop dong",
                "ngan sach du an", "chi phi du an", "bien loi nhuan", "gia bao gia");
    }

    private boolean isDepartmentInternalDataQuery(String norm) {
        return containsAny(norm,
                "bao nhieu nguoi", "bao nhieu nhan vien", "bao nhieu nhan su", "bao nhieu ky su",
                "may nguoi", "so luong", "nhan su", "bao cao luong", "bang luong",
                "cham cong", "don tu", "don cho duyet", "du an", "doanh thu", "hop dong");
    }

    private boolean isSelfOnlyReference(String norm) {
        // Chỉ coi là tự hỏi bản thân nếu có "của tôi / của mình" VÀ KHÔNG nhắc chức danh/đối tượng khác
        boolean hasSelf = containsAny(norm, "cua toi", "cua minh", "ban than toi", "toi la ai", "luong toi", "ma nhan vien toi");
        boolean mentionsOtherRole = containsAny(norm,
                "giam doc", "ceo", "tong giam doc", "admin", "quan tri", "truong phong",
                "sep", "cap tren", "dong nghiep", "thanh vien", "nguoi khac", "moi nguoi", "tung nguoi");
        return hasSelf && !mentionsOtherRole;
    }

    private boolean mentionsOtherPeople(String norm) {
        return containsAny(norm,
                "cua anh", "cua chi", "cua ban", "cua dong nghiep", "cua thanh vien",
                "cua moi nguoi", "tung nguoi", "tung nhan vien", "cua tech lead", "cua lead",
                "nhan vien khac", "nguoi khac", "trong nhom nay");
    }

    private boolean canViewCommercialFinanceB10(User caller) {
        if (caller == null || caller.getRole() == null) return false;
        if (caller.getRole() == Role.CEO || caller.getRole() == Role.ADMIN) return true;
        if (caller.getDepartmentId() == null) return false;
        String deptName = departmentRepository.findById(caller.getDepartmentId())
                .map(Department::getTenPhong).orElse("");
        String normDept = HrmAiFallbackService.normalize(deptName);
        if (normDept.contains("tai chinh") || normDept.contains("ke toan") || normDept.contains("kinh doanh")) {
            return true;
        }
        // Giám đốc Phòng Công nghệ được xem giá trị hợp đồng/ngân sách dự án; Trưởng phòng & Nhân viên CN bị khóa B-10
        return caller.getRole() == Role.GIAM_DOC_PHONG_BAN;
    }

    private String buildSuperiorOrPeerDeniedMessage(Role callerRole, String targetLabel, boolean asksSalary) {
        String callerVi = HrmAiFallbackService.formatRoleVi(callerRole.name());
        if (asksSalary) {
            return "**Truy cập bị từ chối:** Theo quy định bảo mật thông tin lương và phân quyền của hệ thống HRM AI, tài khoản cấp bậc **"
                    + callerVi
                    + "** không có quyền tra cứu thông tin lương, phụ cấp hay thu nhập của cấp cao hơn hoặc ngang cấp (**"
                    + targetLabel + "**).";
        }
        return "**Truy cập bị từ chối:** Theo quy định phân quyền của hệ thống HRM AI, tài khoản cấp bậc **"
                + callerVi
                + "** không có quyền tra cứu mã nhân viên, hồ sơ nhân sự hay thông tin cá nhân của cấp cao hơn hoặc ngang cấp (**"
                + targetLabel + "**).";
    }

    private String buildEmployeeOtherUserDeniedMessage() {
        return "**Truy cập bị từ chối:** Theo quy định phân quyền của hệ thống HRM AI, tài khoản **Nhân viên** chỉ được phép tra cứu thông tin cá nhân của chính mình (qua **`@AI-pv`** hoặc **AI Chatbot**), không có quyền xem mã nhân viên, hồ sơ, chấm công hay lương thưởng của thành viên khác.";
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }
}
