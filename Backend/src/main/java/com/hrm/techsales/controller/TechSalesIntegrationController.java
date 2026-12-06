package com.hrm.techsales.controller;

import com.hrm.exception.ApiResponse;
import com.hrm.notification.service.NotificationService;
import com.hrm.security.CustomUserDetails;
import com.hrm.tech.dto.TechDodItemResponse;
import com.hrm.tech.dto.TechProjectResponse;
import com.hrm.techsales.dto.TechSalesDtos.*;
import com.hrm.techsales.service.TechSalesIntegrationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tech-sales")
@RequiredArgsConstructor
public class TechSalesIntegrationController {

    private final TechSalesIntegrationService techSalesService;
    private final NotificationService notificationService;

    private void broadcastCrossDeptSync(String entity, Object entityId, String action, Long actorId) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("entity", entity);
            payload.put("entityId", entityId);
            payload.put("action", action);
            payload.put("actorId", actorId);
            payload.put("timestamp", System.currentTimeMillis());
            notificationService.broadcastTopic("/topic/sales-updates", payload);
            notificationService.broadcastTopic("/topic/tech-updates", payload);
        } catch (Exception ignored) {
            // Keep main transaction resilient even if WebSocket broker is unavailable
        }
    }

    // ─── MODULE S1: PRE-SALES CAPACITY & TECH INBOX ──────────────────────────

    @GetMapping("/presales-capacity")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'ADMIN')")
    public ResponseEntity<ApiResponse<PreSalesCapacityResponse>> getPreSalesCapacity(
            @RequestParam(required = false) Long quotationId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.getPreSalesCapacity(quotationId, currentUser.getUserId())));
    }

    @GetMapping("/tech-inbox-summary")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<TechSalesInboxSummaryResponse>> getTechInboxSummary(
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.getTechInboxSummary(currentUser.getUserId())));
    }

    @GetMapping("/technical-reviews/history")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'ADMIN')")
    public ResponseEntity<ApiResponse<List<TechnicalReviewHistoryDto>>> listTechnicalReviewHistory(
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.listTechnicalReviewHistory(currentUser.getUserId())));
    }

    // ─── MODULE S2 + AI #1: CONTRACT HANDOVER -> SPRINT & PROJECT ────────────

    @GetMapping("/handovers/ready-for-project")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<List<HandoverReadyForProjectResponse>>> listHandoversReadyForProject(
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.listHandoversReadyForProject(currentUser.getUserId())));
    }

    @GetMapping("/handovers/{handoverId}/documents")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<List<HandoverDocumentDto>>> listHandoverDocuments(
            @PathVariable Long handoverId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.listHandoverDocuments(handoverId, currentUser.getUserId())));
    }

    @PostMapping(value = "/handovers/{handoverId}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<HandoverDocumentDto>> uploadHandoverDocument(
            @PathVariable Long handoverId,
            @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) String docCategory,
            @RequestParam(required = false) String note,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        HandoverDocumentDto dto = techSalesService.uploadHandoverDocument(
                handoverId, file, docCategory, note, currentUser.getUserId());
        broadcastCrossDeptSync("HANDOVER_DOCUMENT", handoverId, "UPLOADED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(dto, "Đã tải lên tài liệu phạm vi / đặc tả dự án"));
    }

    @DeleteMapping("/handovers/{handoverId}/documents/{docId}")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<Void>> deleteHandoverDocument(
            @PathVariable Long handoverId,
            @PathVariable Long docId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        techSalesService.deleteHandoverDocument(handoverId, docId, currentUser.getUserId());
        broadcastCrossDeptSync("HANDOVER_DOCUMENT", handoverId, "DELETED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(null, "Đã xóa tài liệu đính kèm"));
    }

    @GetMapping("/handovers/{handoverId}/documents/{docId}/download")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<byte[]> downloadHandoverDocument(
            @PathVariable Long handoverId,
            @PathVariable Long docId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        TechSalesIntegrationService.HandoverDocumentDownload dl =
                techSalesService.downloadHandoverDocument(handoverId, docId, currentUser.getUserId());
        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(dl.contentType());
        } catch (Exception e) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(dl.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(dl.bytes());
    }

    @PostMapping("/handovers/{handoverId}/ai-plan-sprints")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'ADMIN')")
    public ResponseEntity<ApiResponse<AiSprintPlanResponse>> aiPlanSprintsForHandover(
            @PathVariable Long handoverId,
            @RequestBody(required = false) AiPlanSprintsRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.aiPlanSprintsForHandover(handoverId, req, currentUser.getUserId()),
                "AI đã phân tích Hợp đồng và đề xuất lộ trình Sprint & Milestones"));
    }

    @PostMapping("/handovers/{handoverId}/provision-project")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'ADMIN')")
    public ResponseEntity<ApiResponse<TechProjectResponse>> provisionProjectFromHandover(
            @PathVariable Long handoverId,
            @RequestBody ProvisionProjectRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        TechProjectResponse res = techSalesService.provisionProjectFromHandover(handoverId, req, currentUser.getUserId());
        broadcastCrossDeptSync("PROJECT", res != null ? res.getId() : handoverId, "PROVISIONED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã khởi tạo Dự án Công nghệ kèm lộ trình Sprint & Milestones thành công"));
    }

    // ─── MODULE S3 + AI #2: AGILE SPRINTS, AI TASK DECOMPOSER & QUALITY GATE ─

    @GetMapping("/projects/{projectId}/sprints")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<ProjectSprintBoardResponse>> getProjectSprintBoard(
            @PathVariable Long projectId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.getProjectSprintBoard(projectId, currentUser.getUserId())));
    }

    @PostMapping("/projects/{projectId}/sprints")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<SprintViewDto>> createManualSprint(
            @PathVariable Long projectId,
            @RequestBody CreateManualSprintRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        SprintViewDto res = techSalesService.createManualSprint(projectId, req, currentUser.getUserId());
        broadcastCrossDeptSync("SPRINT", projectId, "CREATED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã khởi tạo Sprint mới thành công"));
    }

    @PutMapping("/sprints/{sprintId}")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<SprintViewDto>> updateSprint(
            @PathVariable Long sprintId,
            @RequestBody UpdateSprintRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        SprintViewDto res = techSalesService.updateSprint(sprintId, req, currentUser.getUserId());
        broadcastCrossDeptSync("SPRINT", sprintId, "UPDATED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(res, "Đã cập nhật thông tin Sprint"));
    }

    @DeleteMapping("/sprints/{sprintId}")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<Void>> deleteSprint(
            @PathVariable Long sprintId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        techSalesService.deleteSprint(sprintId, currentUser.getUserId());
        broadcastCrossDeptSync("SPRINT", sprintId, "DELETED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(null, "Đã xóa Sprint khỏi lộ trình dự án"));
    }

    @PostMapping("/sprints/{sprintId}/milestones")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<SprintViewDto>> createSprintMilestone(
            @PathVariable Long sprintId,
            @RequestBody SaveSprintMilestoneRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        SprintViewDto res = techSalesService.createSprintMilestone(sprintId, req, currentUser.getUserId());
        broadcastCrossDeptSync("MILESTONE", sprintId, "CREATED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(res, "Đã thêm Milestone mới vào Sprint"));
    }

    @PutMapping("/milestones/{milestoneId}")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<SprintViewDto>> updateSprintMilestone(
            @PathVariable Long milestoneId,
            @RequestBody SaveSprintMilestoneRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        SprintViewDto res = techSalesService.updateSprintMilestone(milestoneId, req, currentUser.getUserId());
        broadcastCrossDeptSync("MILESTONE", milestoneId, "UPDATED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(res, "Đã cập nhật thông tin Milestone"));
    }

    @DeleteMapping("/milestones/{milestoneId}")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<Void>> deleteSprintMilestone(
            @PathVariable Long milestoneId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        techSalesService.deleteSprintMilestone(milestoneId, currentUser.getUserId());
        broadcastCrossDeptSync("MILESTONE", milestoneId, "DELETED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(null, "Đã xóa Milestone khỏi Sprint"));
    }

    @PostMapping("/sprints/{sprintId}/ai-suggest-tasks")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<AiSuggestSprintTasksResponse>> aiSuggestTasksForSprint(
            @PathVariable Long sprintId,
            @RequestParam(defaultValue = "false") boolean includeNonEmpty,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.aiSuggestTasksForSprint(sprintId, includeNonEmpty, currentUser.getUserId()),
                "AI đã phân rã Task tách biệt theo từng Milestone và cân bằng tải toàn Sprint"));
    }

    @PostMapping("/sprints/{sprintId}/tasks/bulk-create")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<List<MilestoneTaskDto>>> bulkCreateSprintTasks(
            @PathVariable Long sprintId,
            @RequestBody BulkCreateSprintTasksRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        List<MilestoneTaskDto> res = techSalesService.bulkCreateSprintTasks(sprintId, req, currentUser.getUserId());
        broadcastCrossDeptSync("TASK", sprintId, "SPRINT_BULK_CREATED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã lưu và phân công toàn bộ Task cho các Milestone của Sprint thành công"));
    }

    @PostMapping("/milestones/{milestoneId}/ai-suggest-tasks")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<AiSuggestTasksResponse>> aiSuggestTasksForMilestone(
            @PathVariable Long milestoneId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.aiSuggestTasksForMilestone(milestoneId, currentUser.getUserId()),
                "AI đã chia Milestone thành các Task con và gợi ý phân công nhân sự"));
    }

    @PostMapping("/milestones/{milestoneId}/ai-suggest-dod")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<AiSuggestDodResponse>> aiSuggestDodForMilestone(
            @PathVariable Long milestoneId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.aiSuggestDodForMilestone(milestoneId, currentUser.getUserId()),
                "AI đã đề xuất Checklist Nghiệm thu Mốc (DoD) theo ngữ cảnh dự án"));
    }

    @PostMapping("/milestones/{milestoneId}/dod/bulk-create")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<List<TechDodItemResponse>>> bulkCreateMilestoneDod(
            @PathVariable Long milestoneId,
            @RequestBody BulkCreateDodRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        List<TechDodItemResponse> res = techSalesService.bulkCreateMilestoneDod(milestoneId, req, currentUser.getUserId());
        broadcastCrossDeptSync("DOD", milestoneId, "BULK_CREATED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã lưu Checklist Nghiệm thu Mốc (DoD) thành công"));
    }

    @PostMapping("/milestones/{milestoneId}/tasks/bulk-create")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<List<MilestoneTaskDto>>> bulkCreateMilestoneTasks(
            @PathVariable Long milestoneId,
            @RequestBody BulkCreateTasksRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        List<MilestoneTaskDto> res = techSalesService.bulkCreateMilestoneTasks(milestoneId, req, currentUser.getUserId());
        broadcastCrossDeptSync("TASK", milestoneId, "BULK_CREATED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã lưu và phân công danh sách Task thành công"));
    }

    @PutMapping("/tasks/{taskId}")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<MilestoneTaskDto>> updateTaskAssignment(
            @PathVariable Long taskId,
            @RequestBody CreateSingleTaskRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        MilestoneTaskDto res = techSalesService.updateTaskAssignment(taskId, req, currentUser.getUserId());
        broadcastCrossDeptSync("TASK", taskId, "UPDATED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã cập nhật thông tin Task"));
    }

    @DeleteMapping("/tasks/{taskId}")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<Void>> deleteTask(
            @PathVariable Long taskId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        techSalesService.deleteTask(taskId, currentUser.getUserId());
        broadcastCrossDeptSync("TASK", taskId, "DELETED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(null, "Đã xóa Task"));
    }

    @GetMapping("/my-tasks")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<List<MySprintTaskItemDto>>> getMySprintTasks(
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.getMySprintTasks(currentUser.getUserId())));
    }

    @PutMapping("/tasks/{taskId}/status")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<MilestoneTaskDto>> updateMyTaskStatus(
            @PathVariable Long taskId,
            @RequestBody UpdateTaskStatusRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        MilestoneTaskDto res = techSalesService.updateMyTaskStatus(taskId, req, currentUser.getUserId());
        broadcastCrossDeptSync("TASK", taskId, "STATUS_CHANGED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã cập nhật trạng thái nhiệm vụ"));
    }

    @PutMapping("/tasks/{taskId}/review")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<MilestoneTaskDto>> reviewTask(
            @PathVariable Long taskId,
            @RequestBody ReviewTaskRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        MilestoneTaskDto res = techSalesService.reviewTask(taskId, req, currentUser.getUserId());
        broadcastCrossDeptSync("TASK", taskId, "REVIEWED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã ghi nhận kết quả duyệt Task (Quality Gate)"));
    }

    // ─── MODULE S4: SPRINT HANDOVER ACCEPTANCE & BIDIRECTIONAL CR ────────────

    @PostMapping("/sprints/{sprintId}/submit-handover")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<SprintViewDto>> submitSprintHandover(
            @PathVariable Long sprintId,
            @RequestBody(required = false) SubmitSprintHandoverRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        SprintViewDto res = techSalesService.submitSprintHandoverToSales(sprintId, req, currentUser.getUserId());
        broadcastCrossDeptSync("SPRINT", sprintId, "HANDED_OVER_TO_SALES", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã bàn giao kết quả Sprint sang Phòng Kinh doanh"));
    }

    @GetMapping("/sales/sprint-acceptances")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<List<SalesSprintAcceptanceItemDto>>> listSprintsForSalesAcceptance(
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.listSprintsForSalesAcceptance(currentUser.getUserId())));
    }

    @PutMapping("/sprints/{sprintId}/acceptance")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<SalesSprintAcceptanceItemDto>> decideSprintAcceptance(
            @PathVariable Long sprintId,
            @RequestBody SprintAcceptanceDecisionRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        SalesSprintAcceptanceItemDto res = techSalesService.decideSprintAcceptance(sprintId, req, currentUser.getUserId());
        broadcastCrossDeptSync("SPRINT", sprintId, req != null ? req.getDecision() : "ACCEPTED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã cập nhật kết quả nghiệm thu Sprint"));
    }

    @GetMapping("/change-requests")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<List<ChangeRequestResponse>>> listChangeRequests(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long contractId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.listChangeRequests(projectId, contractId, currentUser.getUserId())));
    }

    @PostMapping("/change-requests")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<ChangeRequestResponse>> createChangeRequest(
            @RequestBody CreateChangeRequestDto req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        ChangeRequestResponse res = techSalesService.createChangeRequest(req, currentUser.getUserId());
        broadcastCrossDeptSync("CHANGE_REQUEST", res != null ? res.getId() : null, "CREATED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã tạo Yêu cầu Thay đổi Phạm vi (Change Request)"));
    }

    @PostMapping(value = "/change-requests/with-document", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<ChangeRequestResponse>> createChangeRequestWithDocument(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long contractId,
            @RequestParam(required = false) Long sourceSprintId,
            @RequestParam String title,
            @RequestParam(required = false) String reasonCategory,
            @RequestParam(required = false) String description,
            @RequestParam(required = false) java.math.BigDecimal extraEffortDays,
            @RequestParam(required = false) Integer scheduleImpactDays,
            @RequestParam(required = false) String techAssessmentNote,
            @RequestPart(value = "file", required = false) MultipartFile file,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        CreateChangeRequestDto req = new CreateChangeRequestDto(
                projectId, contractId, sourceSprintId, title, description,
                reasonCategory, extraEffortDays, scheduleImpactDays, techAssessmentNote);
        ChangeRequestResponse res = techSalesService.createChangeRequestWithDocument(req, file, currentUser.getUserId());
        broadcastCrossDeptSync("CHANGE_REQUEST", res != null ? res.getId() : null, "CREATED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã tạo Yêu cầu Thay đổi Phạm vi kèm tài liệu mô tả chi tiết"));
    }

    @GetMapping("/change-requests/{crId}/document/download")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<byte[]> downloadChangeRequestDocument(
            @PathVariable Long crId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        TechSalesIntegrationService.HandoverDocumentDownload dl =
                techSalesService.downloadChangeRequestDocument(crId, currentUser.getUserId());
        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(dl.contentType());
        } catch (Exception e) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(dl.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(dl.bytes());
    }

    @PutMapping("/change-requests/{crId}/tech-estimate")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<ChangeRequestResponse>> techEstimateChangeRequest(
            @PathVariable Long crId,
            @RequestBody TechEstimateChangeRequestDto req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        ChangeRequestResponse res = techSalesService.techEstimateChangeRequest(crId, req, currentUser.getUserId());
        broadcastCrossDeptSync("CHANGE_REQUEST", crId, "TECH_ESTIMATED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã gửi thẩm định ngày công CR sang Phòng Kinh doanh"));
    }

    @PutMapping("/change-requests/{crId}/sales-decision")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<ChangeRequestResponse>> salesDecideChangeRequest(
            @PathVariable Long crId,
            @RequestBody SalesDecisionChangeRequestDto req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        ChangeRequestResponse res = techSalesService.salesDecideChangeRequest(crId, req, currentUser.getUserId());
        broadcastCrossDeptSync("CHANGE_REQUEST", crId, req != null ? req.getDecision() : "DECIDED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã cập nhật kết quả thương mại Change Request"));
    }

    @PostMapping("/change-requests/{crId}/ai-plan-sprint")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<SprintDraftDto>> aiPlanCrSprint(
            @PathVariable Long crId,
            @RequestParam(required = false, defaultValue = "2") Integer durationWeeks,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.aiPlanCrSprint(crId, durationWeeks, currentUser.getUserId()),
                "AI đã đề xuất Sprint nối tiếp cho Change Request"));
    }

    @PostMapping("/change-requests/{crId}/create-sprint")
    @PreAuthorize("hasAnyRole('GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<SprintViewDto>> createOrMergeCrSprint(
            @PathVariable Long crId,
            @RequestBody CreateCrSprintRequest req,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        SprintViewDto res = techSalesService.createOrMergeCrSprint(crId, req, currentUser.getUserId());
        broadcastCrossDeptSync("CHANGE_REQUEST", crId, "SPRINT_CREATED", currentUser.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                "Đã khởi tạo Sprint triển khai Change Request thành công"));
    }

    // ─── MODULE S5: DELIVERY VISIBILITY & 3-PARTY PROJECT MARGIN (B-10) ──────

    @GetMapping("/delivery-overview")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<Map<Long, ContractDeliveryStatusResponse>>> getDeliveryOverview(
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.getDeliveryOverviewForSales(currentUser.getUserId())));
    }

    @GetMapping("/projects/{projectId}/commercial-context")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<ProjectCommercialContextResponse>> getProjectCommercialContext(
            @PathVariable Long projectId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.getProjectCommercialContext(projectId, currentUser.getUserId())));
    }

    @GetMapping("/project-margins")
    @PreAuthorize("hasAnyRole('CEO', 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN', 'ADMIN')")
    public ResponseEntity<ApiResponse<List<ProjectMarginResponse>>> getProjectMargins(
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return ResponseEntity.ok(ApiResponse.ok(
                techSalesService.getProjectMargins(currentUser.getUserId())));
    }
}
