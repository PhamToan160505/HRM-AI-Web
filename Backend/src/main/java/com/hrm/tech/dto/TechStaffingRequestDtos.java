package com.hrm.tech.dto;

import com.hrm.tech.entity.ProficiencyLevel;
import com.hrm.tech.entity.ProjectRole;
import com.hrm.tech.entity.TechStaffingRequestStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public class TechStaffingRequestDtos {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateStaffingRequestDto {
        @NotNull(message = "Vui lòng chọn vai trò nhân sự cần bổ sung")
        private ProjectRole requestedRole;

        @Min(value = 1, message = "Số lượng nhân sự tối thiểu là 1")
        @Max(value = 5, message = "Mỗi phiếu xin cấp tối đa 5 nhân sự")
        private Integer quantity;

        @Min(value = 10, message = "Tỷ lệ tải phân bổ tối thiểu 10%")
        @Max(value = 100, message = "Tỷ lệ tải phân bổ tối đa 100%")
        private Integer allocationPercent;

        private ProficiencyLevel minProficiencyLevel;

        private List<Long> requiredSkillIds;

        private String urgency; // NORMAL | HIGH | CRITICAL

        private LocalDate neededByDate;

        @NotBlank(message = "Vui lòng nhập lý do và bối cảnh cần bổ sung nhân sự")
        private String reason;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AssignedEngineerSelection {
        @NotNull(message = "Vui lòng chọn kỹ sư cần cấp cho dự án")
        private Long userId;

        private ProjectRole projectRole;

        @Min(value = 10, message = "Tỷ lệ tải tối thiểu 10%")
        @Max(value = 100, message = "Tỷ lệ tải tối đa 100%")
        private Integer allocationPercent;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ApproveStaffingRequestDto {
        private List<AssignedEngineerSelection> assignments;
        private String reviewNote;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RejectStaffingRequestDto {
        @NotBlank(message = "Vui lòng nhập lý do từ chối yêu cầu")
        private String reviewNote;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RequiredSkillBadge {
        private Long id;
        private String skillName;
        private String category;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AssignedMemberSummary {
        private Long userId;
        private String hoTen;
        private String maNhanVien;
        private String email;
        private ProjectRole projectRole;
        private Integer allocationPercent;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SuggestedEngineerDto {
        private Long userId;
        private String hoTen;
        private String maNhanVien;
        private String email;
        private String chucVu;
        private String avatarUrl;
        private Integer totalCurrentAllocation;
        private Integer availableCapacity;
        private Boolean wouldOverload;
        private Integer matchScore;
        private String matchTier; // EXCELLENT | GOOD | PARTIAL | BACKUP
        private Integer activeProjectsCount;
        private List<String> activeProjectSummaries;
        private List<UserSkillResponse> matchedSkills;
        private List<UserSkillResponse> allSkills;
        private List<String> recommendationReasons;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TechStaffingRequestResponse {
        private Long id;
        private String requestCode;
        private Long projectId;
        private String projectCode;
        private String projectName;
        private List<String> projectTechStack;
        private Long requesterId;
        private String requesterName;
        private String requesterMaNhanVien;
        private ProjectRole requestedRole;
        private Integer quantity;
        private Integer allocationPercent;
        private ProficiencyLevel minProficiencyLevel;
        private List<RequiredSkillBadge> requiredSkills;
        private String urgency;
        private LocalDate neededByDate;
        private String reason;
        private TechStaffingRequestStatus status;
        private Long reviewerId;
        private String reviewerName;
        private LocalDateTime reviewedAt;
        private String reviewNote;
        private List<AssignedMemberSummary> assignedMembers;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }
}
