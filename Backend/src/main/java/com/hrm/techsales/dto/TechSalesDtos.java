package com.hrm.techsales.dto;

import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class TechSalesDtos {

    private TechSalesDtos() {}

    // ─── MODULE S1: PRE-SALES CAPACITY & INBOX SUMMARY ───────────────────────

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AvailableEngineerDto {
        private Long userId;
        private String maNhanVien;
        private String hoTen;
        private String chucVu;
        private int currentAllocationPercent;
        private int remainingPercent;
        private double availableManDaysPerMonth;
        private List<String> topSkills;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PreSalesCapacityResponse {
        private Long quotationId;
        private String opportunityTitle;
        private LocalDate validUntil;
        private int totalActiveEngineers;
        private double totalFte;
        private double allocatedFte;
        private double availableFte;
        private double availableManDaysPerMonth;
        private int pendingTechnicalReviewsCount;
        private List<AvailableEngineerDto> availableEngineers;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TechSalesInboxSummaryResponse {
        private long pendingTechnicalReviewsCount;
        private long pendingHandoversCount;
        private long acceptedHandoversWithoutProjectCount;
        private long pendingTechEstimateCrCount;
        private long approvedCrAwaitingSprintCount;
        private long sprintsAwaitingSalesAcceptanceCount;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TechnicalReviewHistoryDto {
        private Long id;
        private Long quotationId;
        private Integer revision;
        private String opportunityTitle;
        private String quotationStatus;
        private LocalDate validUntil;
        private boolean approved;
        private BigDecimal effortDays;
        private String feasibility;
        private String deliveryPlan;
        private String resourceNeeds;
        private boolean requiresExecutive;
        private String reviewerName;
        private LocalDateTime reviewedAt;
        private List<String> scopeItems;
    }

    // ─── MODULE S2 + AI #1: CONTRACT HANDOVER -> SPRINT & MILESTONE PLAN ─────

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class HandoverDocumentDto {
        private Long id;
        private Long handoverId;
        private Long contractId;
        private String originDept; // SALES | TECHNICAL
        private String docCategory; // SCOPE_BRD | TECH_SRS | ARCHITECTURE | OTHER
        private String fileName;
        private String contentType;
        private long fileSizeBytes;
        private int extractedCharCount;
        private boolean scannedPdf;
        private String note;
        private Long uploadedBy;
        private String uploadedByName;
        private LocalDateTime createdAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class HandoverReadyForProjectResponse {
        private Long handoverId;
        private Long contractId;
        private String contractNumber;
        private String customerName;
        private String opportunityTitle;
        private String opportunityRequirements;
        private LocalDate signedDate;
        private LocalDate endDate;
        private String scope;
        private String milestonesText;
        private String paymentTerms;
        private String implementationNotes;
        private BigDecimal estimatedEffortDays;
        private BigDecimal contractValue; // Ẩn (null) nếu không đủ quyền B-10 / GĐ
        private boolean contractValueVisible;
        private String salesOwnerName;
        private Long linkedProjectId;
        private String linkedProjectCode;
        private String linkedProjectName;
        private List<HandoverDocumentDto> documents;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AiPlanSprintsRequest {
        private Integer sprintDurationWeeks; // 1..4, mặc định 2
        private LocalDate startDate;
        private String projectDescription; // Mô tả dự án chi tiết (pre-fill từ Cơ hội/Phạm vi, Trưởng phòng CN có thể bổ sung)
        private String extraGuidance;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MilestoneDraftDto {
        private String title;
        private String description;
        private LocalDate dueDate;
        private Integer weightPercent; // Tổng trong 1 Sprint <= 100% (Mô hình B)
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SprintDraftDto {
        private Integer sprintNumber;
        private String name;
        private String goal;
        private Integer durationWeeks;
        private LocalDate startDate;
        private LocalDate endDate;
        private BigDecimal plannedEffortDays;
        private Boolean requiresClientAcceptance;
        private Boolean generatedByAi;
        private String aiNote;
        private Integer analyzedDocumentsCount;
        private Integer analyzedDocumentsChars;
        private String crDocFileName;
        /** Gợi ý phương án Chèn làm ngay & tự lùi lịch các Sprint kế hoạch phía sau (dành cho Sprint CR) */
        private Integer insertSprintNumber;
        private LocalDate insertStartDate;
        private LocalDate insertEndDate;
        private String insertAfterSprintCode;
        private LocalDate firstShiftableStartDate;
        private Integer shiftableSprintsCount;
        private List<String> shiftableSprintCodes;
        private List<MilestoneDraftDto> milestones;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AiSprintPlanResponse {
        private Long handoverId;
        private Long contractId;
        private String suggestedProjectCode;
        private String suggestedProjectName;
        private String clientName;
        private String suggestedDescription;
        private List<String> suggestedTechStack;
        private LocalDate startDate;
        private LocalDate endDate;
        private BigDecimal estimatedEffortDays;
        private boolean generatedByAi;
        private String aiNote;
        private int analyzedDocumentsCount;
        private int analyzedDocumentsChars;
        private List<SprintDraftDto> sprints;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ProvisionProjectRequest {
        private String projectCode;
        private String projectName;
        private List<String> techStack;
        private LocalDate startDate;
        private LocalDate endDate;
        private String description;
        private BigDecimal budgetAmount;
        private BigDecimal estimatedEffortDays;
        private Boolean aiGenerated;
        private List<SprintDraftDto> sprints;
    }

    // ─── MODULE S3 + AI #2: AGILE SPRINT BOARD, TASKS & QUALITY GATE ─────────

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MilestoneTaskDto {
        private Long id;
        private Long milestoneId;
        private Long projectId;
        private Long assigneeId;
        private String assigneeName;
        private String assigneeRole;
        private String title;
        private String description;
        private String requiredRole;
        private String priority;
        private BigDecimal estimatedHours;
        private BigDecimal loggedHours;
        private int worklogCount;
        private LocalDate dueDate;
        private String status; // TODO | IN_PROGRESS | IN_REVIEW | DONE
        private String deliverableUrl;
        private String employeeNote;
        private boolean aiGenerated;
        private String aiAssignmentReason;
        private LocalDateTime submittedForReviewAt;
        private Long reviewedBy;
        private String reviewedByName;
        private LocalDateTime reviewedAt;
        private String reviewNote;
        private LocalDateTime createdAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SprintMilestoneDto {
        private Long id;
        private Long sprintId;
        private String title;
        private String description;
        private LocalDate dueDate;
        private String status;
        private Integer weightPercent;
        private Integer completionPercent;
        private long dodTotalCount;
        private long dodCompletedCount;
        private long dodPendingRequiredCount;
        private int totalTasksCount;
        private int doneTasksCount;
        private int inReviewTasksCount;
        private List<MilestoneTaskDto> tasks;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SprintViewDto {
        private Long id;
        private Long projectId;
        private Integer sprintNumber;
        private String sprintCode;
        private String name;
        private String goal;
        private String sprintType; // CORE | CHANGE_REQUEST
        private Long sourceChangeRequestId;
        private String sourceChangeRequestCode;
        private Integer durationWeeks;
        private LocalDate startDate;
        private LocalDate endDate;
        private BigDecimal plannedEffortDays;
        private String status;
        private boolean requiresClientAcceptance;
        private boolean aiGenerated;
        private int progressPercent;
        private int totalWeightPercent;
        private int totalTasksCount;
        private int doneTasksCount;
        private int inReviewTasksCount;
        private String handoverNote;
        private String demoUrl;
        private String handedOverByName;
        private LocalDateTime handedOverAt;
        private String salesAcceptanceNote;
        private String clientAcceptanceEvidence;
        private String acceptedByName;
        private LocalDateTime acceptedAt;
        private Integer reworkCount;
        private List<SprintMilestoneDto> milestones;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ProjectSprintBoardResponse {
        private Long projectId;
        private String projectCode;
        private String projectName;
        private Long salesContractId;
        private boolean canManageAgile; // TECH_LEAD dự án, Trưởng phòng CN, GĐ CN, Admin
        private boolean projectTechLead;
        private int overallProgressPercent;
        private int coreSprintsCount;
        private int crSprintsCount;
        private int acceptedSprintsCount;
        private List<SprintViewDto> sprints;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SuggestedTaskDto {
        private String title;
        private String description;
        private String requiredRole;
        private String priority;
        private BigDecimal estimatedHours;
        private LocalDate dueDate;
        private Long suggestedAssigneeId;
        private String suggestedAssigneeName;
        private String assignmentReason;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AiSuggestTasksResponse {
        private Long milestoneId;
        private String milestoneTitle;
        private String sprintName;
        private boolean generatedByAi;
        private String aiNote;
        private int analyzedDocumentsCount;
        private int analyzedDocumentsChars;
        private int referencedDodCount;
        private List<SuggestedTaskDto> tasks;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SuggestedDodItemDto {
        private String title;
        private String description;
        private Boolean isRequired;
        private String rationale;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AiSuggestDodResponse {
        private Long milestoneId;
        private String milestoneTitle;
        private String sprintName;
        private boolean generatedByAi;
        private String aiNote;
        private int analyzedDocumentsCount;
        private int analyzedDocumentsChars;
        private List<SuggestedDodItemDto> items;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DodItemDraftRequest {
        private String title;
        private String description;
        private Boolean isRequired;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BulkCreateDodRequest {
        private List<DodItemDraftRequest> items;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateSingleTaskRequest {
        private String title;
        private String description;
        private String requiredRole;
        private String priority;
        private BigDecimal estimatedHours;
        private LocalDate dueDate;
        private Long assigneeId;
        private Boolean aiGenerated;
        private String aiAssignmentReason;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BulkCreateTasksRequest {
        private List<CreateSingleTaskRequest> tasks;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MilestoneTaskPlanDto {
        private Long milestoneId;
        private String milestoneTitle;
        private LocalDate milestoneDueDate;
        private Integer weightPercent;
        private int existingTasksCount;
        private int dodCount;
        private String milestoneNote;
        private List<SuggestedTaskDto> tasks;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AiSuggestSprintTasksResponse {
        private Long sprintId;
        private String sprintCode;
        private String sprintName;
        private boolean generatedByAi;
        private String aiNote;
        private int analyzedDocumentsCount;
        private int analyzedDocumentsChars;
        private int referencedDodCount;
        private int skippedMilestonesCount;
        private List<MilestoneTaskPlanDto> milestones;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MilestoneTasksBatchItem {
        private Long milestoneId;
        private List<CreateSingleTaskRequest> tasks;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BulkCreateSprintTasksRequest {
        private List<MilestoneTasksBatchItem> milestones;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpdateTaskStatusRequest {
        private String status; // TODO | IN_PROGRESS | IN_REVIEW | DONE
        private String employeeNote;
        private String deliverableUrl;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReviewTaskRequest {
        private Boolean approved; // true -> DONE, false -> IN_PROGRESS (trả lại sửa)
        private String reviewNote;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpdateSprintRequest {
        private String name;
        private String goal;
        private Integer durationWeeks;
        private LocalDate startDate;
        private LocalDate endDate;
        private BigDecimal plannedEffortDays;
        private Boolean requiresClientAcceptance;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SaveSprintMilestoneRequest {
        private String title;
        private String description;
        private LocalDate dueDate;
        private Integer weightPercent;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateManualSprintRequest {
        private String name;
        private String goal;
        private String sprintType; // CORE | CHANGE_REQUEST
        private Integer durationWeeks;
        private LocalDate startDate;
        private LocalDate endDate;
        private BigDecimal plannedEffortDays;
        private Boolean requiresClientAcceptance;
        private List<MilestoneDraftDto> milestones;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MySprintTaskItemDto {
        private Long id;
        private Long projectId;
        private String projectCode;
        private String projectName;
        private Long sprintId;
        private String sprintCode;
        private String sprintName;
        private String sprintStatus;
        private Long milestoneId;
        private String milestoneTitle;
        private String title;
        private String description;
        private String requiredRole;
        private String priority;
        private BigDecimal estimatedHours;
        private BigDecimal loggedHours;
        private int worklogCount;
        private LocalDate dueDate;
        private String status;
        private String deliverableUrl;
        private String employeeNote;
        private String reviewNote;
        private String reviewedByName;
        private boolean aiGenerated;
        private String aiAssignmentReason;
        private LocalDateTime submittedForReviewAt;
        private LocalDateTime reviewedAt;
    }

    // ─── MODULE S4: SPRINT HANDOVER ACCEPTANCE & BIDIRECTIONAL CR ────────────

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SubmitSprintHandoverRequest {
        private String handoverNote;
        private String demoUrl;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SprintAcceptanceDecisionRequest {
        /** SUBMIT_TO_CLIENT | CLIENT_ACCEPTED | REWORK_REQUIRED */
        private String decision;
        private String note;
        private String clientEvidence;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SalesSprintAcceptanceItemDto {
        private Long sprintId;
        private Long projectId;
        private String projectCode;
        private String projectName;
        private Long contractId;
        private String contractNumber;
        private String customerName;
        private String salesOwnerName;
        private Integer sprintNumber;
        private String sprintCode;
        private String sprintName;
        private String sprintType;
        private LocalDate startDate;
        private LocalDate endDate;
        private BigDecimal plannedEffortDays;
        private String status;
        private int progressPercent;
        private int completedMilestonesCount;
        private int totalMilestonesCount;
        private String handoverNote;
        private String demoUrl;
        private String handedOverByName;
        private LocalDateTime handedOverAt;
        private String salesAcceptanceNote;
        private String clientAcceptanceEvidence;
        private Integer reworkCount;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateChangeRequestDto {
        private Long projectId;
        private Long contractId;
        private Long sourceSprintId;
        private String title;
        private String description;
        private String reasonCategory; // NEW_FEATURE | SCOPE_MODIFICATION | TIMELINE_CHANGE | THIRD_PARTY_INTEGRATION
        private BigDecimal extraEffortDays; // Bắt buộc nếu Tech tạo, tùy chọn nếu Sales tạo
        private Integer scheduleImpactDays;
        private String techAssessmentNote;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TechEstimateChangeRequestDto {
        private BigDecimal extraEffortDays;
        private Integer scheduleImpactDays;
        private String techAssessmentNote;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SalesDecisionChangeRequestDto {
        /** PRICING_QUOTED | CLIENT_APPROVED | CLIENT_REJECTED | REQUEST_SPRINT_PLANNING | CANCELLED */
        private String decision;
        private BigDecimal estimatedExtraFeeVnd;
        private String salesNote;
        private String clientApprovalEvidence;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateCrSprintRequest {
        /** Nếu null -> tạo Sprint CR mới nối tiếp; nếu có -> gộp Milestone của CR vào Sprint CR đã chọn (status PLANNED) */
        private Long mergeIntoSprintId;
        /** Nếu true (và mergeIntoSprintId == null) -> chèn Sprint CR làm ngay sau Sprint khóa cuối cùng & tự lùi lịch các Sprint kế hoạch còn lại */
        private Boolean insertImmediatelyAndShift;
        private String name;
        private String goal;
        private Integer durationWeeks;
        private LocalDate startDate;
        private LocalDate endDate;
        private BigDecimal plannedEffortDays;
        private Boolean aiGenerated;
        private List<MilestoneDraftDto> milestones;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ChangeRequestResponse {
        private Long id;
        private String crCode;
        private Long projectId;
        private String projectCode;
        private String projectName;
        private Long salesContractId;
        private String contractNumber;
        private String customerName;
        private Long sourceSprintId;
        private String sourceSprintCode;
        private Long targetSprintId;
        private String targetSprintCode;
        private String originDept;
        private String title;
        private String description;
        private boolean hasReqDoc;
        private String reqDocFileName;
        private Long reqDocFileSize;
        private int reqDocCharCount;
        private boolean reqDocScannedPdf;
        private String reasonCategory;
        private BigDecimal extraEffortDays;
        private Integer scheduleImpactDays;
        private String techAssessmentNote;
        private BigDecimal estimatedExtraFeeVnd;
        private boolean feeVisible;
        private String status;
        private Long requestedBy;
        private String requestedByName;
        private String techEstimatorName;
        private Long salesOwnerId;
        private String salesOwnerName;
        private String salesNote;
        private String clientApprovalEvidence;
        private boolean appliedToProject;
        private String decidedByName;
        private LocalDateTime decidedAt;
        private LocalDateTime createdAt;
    }

    // ─── MODULE S5: DELIVERY VISIBILITY & 3-PARTY PROJECT MARGIN ─────────────

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DeliveryMilestoneBriefDto {
        private Long id;
        private Long sprintId;
        private String sprintCode;
        private String title;
        private LocalDate dueDate;
        private String status;
        private Integer completionPercent;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ContractDeliveryStatusResponse {
        private Long contractId;
        private String contractNumber;
        private Long projectId;
        private String projectCode;
        private String projectName;
        private String projectStatus;
        private String techLeadName;
        private int teamSize;
        private int actualProgressPercent;
        private int totalSprintsCount;
        private int acceptedSprintsCount;
        private int completedMilestonesCount;
        private int totalMilestonesCount;
        private int overdueMilestonesCount;
        private int dueSoonMilestonesCount;
        private double approvedManDays;
        private BigDecimal estimatedEffortDays;
        private Double effortBurnPercent;
        private String deliveryHealth; // ON_TRACK | AT_RISK | DELAYED | DELIVERED
        private long openChangeRequestsCount;
        private List<DeliveryMilestoneBriefDto> milestones;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ProjectCommercialContextResponse {
        private Long projectId;
        private Long contractId;
        private String contractNumber;
        private String customerName;
        private String salesOwnerName;
        private String salesOwnerEmail;
        private LocalDate signedDate;
        private LocalDate contractEndDate;
        private String scope;
        private String paymentTerms;
        private String contractFileUrl;
        private BigDecimal originalContractValue;
        private BigDecimal approvedCrExtraFeeVnd;
        private BigDecimal totalContractValue;
        private boolean contractValueVisible;
        private BigDecimal estimatedEffortDays;
        private double approvedManDays;
        private List<ChangeRequestResponse> changeRequests;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ProjectMarginResponse {
        private Long projectId;
        private String projectCode;
        private String projectName;
        private String projectStatus;
        private Long contractId;
        private String contractNumber;
        private String clientName;
        private String salesOwnerName;
        private BigDecimal originalContractValueVnd;
        private BigDecimal approvedCrRevenueVnd;
        private BigDecimal totalRevenueVnd;
        private BigDecimal cumulativeLaborCostVnd;
        private BigDecimal grossProfitVnd;
        private Double grossMarginPercent;
        private String marginHealth; // HEALTHY | WARNING | CRITICAL
        private double approvedHours;
        private double approvedManDays;
        private BigDecimal estimatedEffortDays;
        private Double effortBurnPercent;
        private int actualProgressPercent;
    }
}
