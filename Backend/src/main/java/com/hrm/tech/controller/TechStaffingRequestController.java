package com.hrm.tech.controller;

import com.hrm.exception.ApiResponse;
import com.hrm.security.CustomUserDetails;
import com.hrm.tech.dto.TechStaffingRequestDtos.*;
import com.hrm.tech.entity.TechStaffingRequestStatus;
import com.hrm.tech.service.TechStaffingRequestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tech")
@RequiredArgsConstructor
public class TechStaffingRequestController {

    private final TechStaffingRequestService staffingRequestService;

    /**
     * Tech Lead của chính dự án gửi yêu cầu xin cấp thêm nhân sự.
     */
    @PostMapping("/projects/{projectId}/staffing-requests")
    @PreAuthorize("@techAccess.isProjectTechLead(#projectId, principal)")
    public ResponseEntity<ApiResponse<TechStaffingRequestResponse>> createRequest(
            @PathVariable Long projectId,
            @Valid @RequestBody CreateStaffingRequestDto request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        TechStaffingRequestResponse created = staffingRequestService.createRequest(projectId, request, userDetails.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(created, "Đã gửi yêu cầu xin cấp nhân sự tới Trưởng phòng & Giám đốc Công nghệ."));
    }

    /**
     * Xem lịch sử yêu cầu xin cấp nhân sự của 1 dự án (Tech Lead, thành viên Tech, Quản lý, CEO, Admin).
     */
    @GetMapping("/projects/{projectId}/staffing-requests")
    @PreAuthorize("hasAnyRole('CEO', 'ADMIN') or @techAccess.isTechMember(principal)")
    public ResponseEntity<ApiResponse<List<TechStaffingRequestResponse>>> getProjectRequests(
            @PathVariable Long projectId) {
        return ResponseEntity.ok(ApiResponse.ok(staffingRequestService.getRequestsForProject(projectId)));
    }

    /**
     * Danh sách toàn bộ yêu cầu xin cấp nhân sự (Trưởng phòng Công nghệ, Giám đốc Công nghệ, Admin).
     */
    @GetMapping("/staffing-requests")
    @PreAuthorize("hasRole('ADMIN') or @techAccess.isTechManager(principal)")
    public ResponseEntity<ApiResponse<List<TechStaffingRequestResponse>>> getAllRequests(
            @RequestParam(required = false) TechStaffingRequestStatus status) {
        return ResponseEntity.ok(ApiResponse.ok(staffingRequestService.getAllRequests(status)));
    }

    /**
     * Đếm số yêu cầu xin cấp nhân sự đang chờ duyệt (badge thông báo cho Quản lý Công nghệ).
     */
    @GetMapping("/staffing-requests/pending-count")
    @PreAuthorize("hasRole('ADMIN') or @techAccess.isTechManager(principal)")
    public ResponseEntity<ApiResponse<Map<String, Long>>> getPendingCount() {
        return ResponseEntity.ok(ApiResponse.ok(Map.of("pendingCount", staffingRequestService.getPendingCount())));
    }

    /**
     * Hệ thống tự động gợi ý danh sách kỹ sư phù hợp nhất cho yêu cầu xin cấp nhân sự.
     */
    @GetMapping("/staffing-requests/{requestId}/suggestions")
    @PreAuthorize("hasRole('ADMIN') or @techAccess.isTechManager(principal)")
    public ResponseEntity<ApiResponse<List<SuggestedEngineerDto>>> suggestEngineers(
            @PathVariable Long requestId) {
        return ResponseEntity.ok(ApiResponse.ok(staffingRequestService.suggestEngineersForRequest(requestId)));
    }

    /**
     * Trưởng phòng Công nghệ / Giám đốc Công nghệ duyệt yêu cầu & tự động bổ sung kỹ sư vào đội ngũ dự án.
     */
    @PostMapping("/staffing-requests/{requestId}/approve")
    @PreAuthorize("hasRole('ADMIN') or @techAccess.isTechManager(principal)")
    public ResponseEntity<ApiResponse<TechStaffingRequestResponse>> approveRequest(
            @PathVariable Long requestId,
            @Valid @RequestBody ApproveStaffingRequestDto request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        TechStaffingRequestResponse approved = staffingRequestService.approveRequest(requestId, request, userDetails.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(approved, "Đã duyệt yêu cầu và bổ sung nhân sự vào dự án."));
    }

    /**
     * Trưởng phòng Công nghệ / Giám đốc Công nghệ từ chối yêu cầu (kèm lý do).
     */
    @PostMapping("/staffing-requests/{requestId}/reject")
    @PreAuthorize("hasRole('ADMIN') or @techAccess.isTechManager(principal)")
    public ResponseEntity<ApiResponse<TechStaffingRequestResponse>> rejectRequest(
            @PathVariable Long requestId,
            @Valid @RequestBody RejectStaffingRequestDto request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        TechStaffingRequestResponse rejected = staffingRequestService.rejectRequest(requestId, request, userDetails.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(rejected, "Đã từ chối yêu cầu xin cấp nhân sự."));
    }

    /**
     * Tech Lead tự hủy phiếu xin cấp nhân sự khi đang ở trạng thái Chờ duyệt.
     */
    @PostMapping("/staffing-requests/{requestId}/cancel")
    @PreAuthorize("@techAccess.isTechMember(principal)")
    public ResponseEntity<ApiResponse<TechStaffingRequestResponse>> cancelRequest(
            @PathVariable Long requestId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        TechStaffingRequestResponse cancelled = staffingRequestService.cancelRequest(requestId, userDetails.getUserId());
        return ResponseEntity.ok(ApiResponse.ok(cancelled, "Đã hủy yêu cầu xin cấp nhân sự."));
    }
}
