package com.hrm.tech.security;

import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.security.CustomUserDetails;
import com.hrm.tech.entity.ProjectRole;
import com.hrm.tech.repository.TechProjectMemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Bean bảo mật phân quyền theo Phòng ban cho toàn bộ module Phòng Công nghệ (/api/tech/**).
 *
 * Chặn triệt để trường hợp Trưởng phòng / Giám đốc / Nhân viên phòng ban khác
 * (Kinh doanh, Tài chính - Kế toán, Nhân sự...) gọi trực tiếp API quản trị dự án Công nghệ.
 *
 * Lưu ý:
 * - CEO & ADMIN không trả về true ở {@link #isTechMember} / {@link #isTechManager} mà được khai báo
 *   tường minh trong biểu thức {@code @PreAuthorize} (giúp giữ nguyên chế độ CEO chỉ xem — Executive Read-Only).
 */
@Component("techAccess")
@RequiredArgsConstructor
public class TechAccess {

    private final DepartmentRepository departmentRepository;
    private final TechProjectMemberRepository projectMemberRepository;

    public static boolean isTechDepartmentName(String tenPhong) {
        if (tenPhong == null || tenPhong.isBlank()) return false;
        String lower = tenPhong.trim().toLowerCase(Locale.ROOT);
        String ascii = Normalizer.normalize(lower, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace('đ', 'd')
                .replaceAll("\\s+", " ")
                .trim();
        return ascii.contains("cong nghe")
                || ascii.contains("ky thuat")
                || ascii.equals("tech")
                || ascii.equals("it");
    }

    public boolean isTechDepartment(Long departmentId) {
        if (departmentId == null) return false;
        return departmentRepository.findById(departmentId)
                .map(Department::getTenPhong)
                .map(TechAccess::isTechDepartmentName)
                .orElse(false);
    }

    /** Thành viên thuộc Phòng Công nghệ / Kỹ thuật (bao gồm Nhân viên, Trưởng phòng, Giám đốc phòng). */
    public boolean isTechMember(CustomUserDetails user) {
        if (user == null || user.getDepartmentId() == null) return false;
        if (user.getRole() == Role.ADMIN || user.getRole() == Role.CEO) return false;
        return isTechDepartment(user.getDepartmentId());
    }

    /** Quản lý Phòng Công nghệ (Trưởng phòng hoặc Giám đốc Phòng Công nghệ / Kỹ thuật). */
    public boolean isTechManager(CustomUserDetails user) {
        return isTechMember(user)
                && (user.getRole() == Role.TRUONG_PHONG || user.getRole() == Role.GIAM_DOC_PHONG_BAN);
    }

    /** Giám đốc Phòng Công nghệ / Kỹ thuật. */
    public boolean isTechDirector(CustomUserDetails user) {
        return isTechMember(user) && user.getRole() == Role.GIAM_DOC_PHONG_BAN;
    }

    /** Tech Lead đang active của đúng dự án projectId (thuộc Phòng Công nghệ). */
    public boolean isProjectTechLead(Long projectId, CustomUserDetails user) {
        if (projectId == null || !isTechMember(user)) return false;
        return projectMemberRepository.findByProjectIdAndUserIdAndIsActiveTrue(projectId, user.getUserId())
                .map(m -> m.getProjectRole() == ProjectRole.TECH_LEAD)
                .orElse(false);
    }

    /** Quyền quản trị Agile phạm vi dự án: Quản lý Phòng Công nghệ HOẶC Tech Lead của chính dự án đó. */
    public boolean canManageProjectAgile(Long projectId, CustomUserDetails user) {
        return isTechManager(user) || isProjectTechLead(projectId, user);
    }
}
