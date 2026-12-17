package com.hrm.sales;

import com.hrm.exception.ApiResponse;
import com.hrm.notification.service.NotificationService;
import com.hrm.security.CustomUserDetails;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static com.hrm.sales.SalesCommands.*;

@RestController
@RequestMapping("/api/sales")
@RequiredArgsConstructor
public class SalesController {
    private final SalesWorkspaceService workspace;
    private final SalesCommercialService commercial;
    private final SalesQuotationPdf pdf;
    private final SalesPricingService pricing;
    private final SalesTechnicalService technical;
    private final SalesContractService contracts;
    private final SalesOrganizationService organization;
    private final NotificationService notificationService;

    private void broadcastSalesSync(String entity, Object entityId, String action, Long actorId, boolean notifyTech) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("entity", entity);
            payload.put("entityId", entityId);
            payload.put("action", action);
            payload.put("actorId", actorId);
            payload.put("timestamp", System.currentTimeMillis());
            notificationService.broadcastTopic("/topic/sales-updates", payload);
            if (notifyTech) {
                notificationService.broadcastTopic("/topic/tech-updates", payload);
            }
        } catch (Exception ignored) {
            // Keep primary sales transaction resilient even if WebSocket broker is unavailable
        }
    }

    @GetMapping("/pricing-policy")
    public ApiResponse<?> policy(@AuthenticationPrincipal CustomUserDetails user) { return ApiResponse.ok(pricing.policy(user.getUserId())); }
    @GetMapping("/pricing-delegates")
    public ApiResponse<?> delegates(@AuthenticationPrincipal CustomUserDetails user) { return ApiResponse.ok(pricing.delegates(user.getUserId())); }
    @PostMapping("/pricing-policy")
    public ApiResponse<?> publishPolicy(@AuthenticationPrincipal CustomUserDetails user,@Valid @RequestBody PricingPolicy command) {
        var result = pricing.publish(user.getUserId(),command);
        broadcastSalesSync("POLICY", null, "PUBLISHED", user.getUserId(), false);
        return ApiResponse.ok(result);
    }
    @GetMapping("/technical-reviews")
    public ApiResponse<?> technicalQueue(@AuthenticationPrincipal CustomUserDetails user) { return ApiResponse.ok(technical.queue(user.getUserId())); }
    @PostMapping("/quotations/{id}/technical-review")
    public ApiResponse<?> technicalReview(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id,@Valid @RequestBody TechnicalReview command) {
        technical.review(user.getUserId(),id,command);
        broadcastSalesSync("TECHNICAL_REVIEW", id, command.approved() ? "APPROVED" : "RETURNED", user.getUserId(), true);
        return ApiResponse.ok(null,"Đã ghi nhận thẩm định từ Phòng Công nghệ");
    }

    @GetMapping("/context")
    public ApiResponse<?> context(@AuthenticationPrincipal CustomUserDetails user) {
        return ApiResponse.ok(workspace.context(user.getUserId()));
    }
    @GetMapping("/customers")
    public ApiResponse<?> customers(@AuthenticationPrincipal CustomUserDetails user,@RequestParam(defaultValue="") String search) {
        return ApiResponse.ok(workspace.customers(user.getUserId(),search));
    }
    @GetMapping("/customers/auto-assign-preview")
    public ApiResponse<?> autoAssignPreview(@AuthenticationPrincipal CustomUserDetails user,
                                            @RequestParam(required = false) Long teamId) {
        return ApiResponse.ok(workspace.autoAssignPreview(user.getUserId(), teamId));
    }
    @PostMapping("/customers/rebalance")
    public ApiResponse<?> rebalanceCustomers(@AuthenticationPrincipal CustomUserDetails user,
                                             @Valid @RequestBody(required = false) SalesRebalanceCommand command) {
        var result = workspace.rebalanceCustomers(user.getUserId(), command);
        if (command != null && Boolean.FALSE.equals(command.dryRun())) {
            broadcastSalesSync("CUSTOMER", null, "REBALANCED", user.getUserId(), false);
        }
        return ApiResponse.ok(result, String.valueOf(result.getOrDefault("message", "Đã xử lý cân bằng tải")));
    }
    @GetMapping("/customers/{id}")
    public ApiResponse<?> customer(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id) {
        return ApiResponse.ok(workspace.customerDetail(user.getUserId(),id));
    }
    @PostMapping("/customers")
    public ApiResponse<?> createCustomer(@AuthenticationPrincipal CustomUserDetails user,@Valid @RequestBody Customer command) {
        var result = workspace.saveCustomer(user.getUserId(),null,command);
        broadcastSalesSync("CUSTOMER", null, "CREATED", user.getUserId(), false);
        return ApiResponse.ok(result);
    }
    @PutMapping("/customers/{id}")
    public ApiResponse<?> updateCustomer(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id,@Valid @RequestBody Customer command) {
        var result = workspace.saveCustomer(user.getUserId(),id,command);
        broadcastSalesSync("CUSTOMER", id, "UPDATED", user.getUserId(), false);
        return ApiResponse.ok(result);
    }
    @PostMapping("/customers/{id}/contacts")
    public ApiResponse<?> addContact(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id,@Valid @RequestBody Contact command) {
        var result = workspace.addContact(user.getUserId(),id,command);
        broadcastSalesSync("CUSTOMER", id, "CONTACT_CREATED", user.getUserId(), false);
        return ApiResponse.ok(result);
    }
    @PutMapping("/customers/{id}/contacts/{contactId}")
    public ApiResponse<?> updateContact(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id,@PathVariable long contactId,@Valid @RequestBody Contact command) {
        workspace.updateContact(user.getUserId(),id,contactId,command);
        broadcastSalesSync("CUSTOMER", id, "CONTACT_UPDATED", user.getUserId(), false);
        return ApiResponse.ok(null,"Đã cập nhật người liên hệ");
    }
    @GetMapping("/opportunities")
    public ApiResponse<?> opportunities(@AuthenticationPrincipal CustomUserDetails user) { return ApiResponse.ok(workspace.opportunities(user.getUserId())); }
    @PostMapping("/opportunities")
    public ApiResponse<?> createOpportunity(@AuthenticationPrincipal CustomUserDetails user,@Valid @RequestBody Opportunity command) {
        var result = workspace.saveOpportunity(user.getUserId(),null,command);
        broadcastSalesSync("OPPORTUNITY", null, "CREATED", user.getUserId(), false);
        return ApiResponse.ok(result);
    }
    @PutMapping("/opportunities/{id}")
    public ApiResponse<?> updateOpportunity(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id,@Valid @RequestBody Opportunity command) {
        var result = workspace.saveOpportunity(user.getUserId(),id,command);
        broadcastSalesSync("OPPORTUNITY", id, "UPDATED", user.getUserId(), false);
        return ApiResponse.ok(result);
    }
    @PostMapping("/opportunities/{id}/transition")
    public ApiResponse<?> transitionOpportunity(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id,@Valid @RequestBody Transition command) {
        workspace.changeOpportunity(user.getUserId(),id,command);
        broadcastSalesSync("OPPORTUNITY", id, command.action(), user.getUserId(), false);
        return ApiResponse.ok(null,"Đã chuyển giai đoạn");
    }
    @GetMapping("/activities")
    public ApiResponse<?> activities(@AuthenticationPrincipal CustomUserDetails user) { return ApiResponse.ok(workspace.activities(user.getUserId())); }
    @PostMapping("/activities")
    public ApiResponse<?> activity(@AuthenticationPrincipal CustomUserDetails user,@Valid @RequestBody Activity command) {
        var result = workspace.addActivity(user.getUserId(),command);
        broadcastSalesSync("ACTIVITY", null, "CREATED", user.getUserId(), false);
        return ApiResponse.ok(result);
    }
    @PostMapping("/activities/{id}/complete")
    public ApiResponse<?> complete(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id) {
        workspace.completeActivity(user.getUserId(),id);
        broadcastSalesSync("ACTIVITY", id, "COMPLETED", user.getUserId(), false);
        return ApiResponse.ok(null,"Đã hoàn tất công việc");
    }
    @GetMapping("/products")
    public ApiResponse<?> products(@AuthenticationPrincipal CustomUserDetails user) { return ApiResponse.ok(workspace.products(user.getUserId())); }
    @PostMapping("/products")
    public ApiResponse<?> product(@AuthenticationPrincipal CustomUserDetails user,@Valid @RequestBody Product command) {
        var result = workspace.saveProduct(user.getUserId(),null,command);
        broadcastSalesSync("PRODUCT", null, "CREATED", user.getUserId(), false);
        return ApiResponse.ok(result);
    }
    @PutMapping("/products/{id}")
    public ApiResponse<?> updateProduct(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id,@Valid @RequestBody Product command) {
        var result = workspace.saveProduct(user.getUserId(),id,command);
        broadcastSalesSync("PRODUCT", id, "UPDATED", user.getUserId(), false);
        return ApiResponse.ok(result);
    }
    @GetMapping("/quotations")
    public ApiResponse<?> quotations(@AuthenticationPrincipal CustomUserDetails user) { return ApiResponse.ok(commercial.quotations(user.getUserId())); }
    @GetMapping("/quotations/{id}")
    public ApiResponse<?> quotation(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id) { return ApiResponse.ok(commercial.quotationDetail(user.getUserId(),id)); }
    @PostMapping("/quotations")
    public ApiResponse<?> createQuotation(@AuthenticationPrincipal CustomUserDetails user,@Valid @RequestBody Quotation command) {
        var result = commercial.createQuotation(user.getUserId(),command);
        broadcastSalesSync("QUOTATION", null, "CREATED", user.getUserId(), false);
        return ApiResponse.ok(result);
    }
    @PostMapping("/quotations/{id}/transition")
    public ApiResponse<?> transitionQuotation(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id,@Valid @RequestBody Transition command) {
        commercial.transitionQuotation(user.getUserId(),id,command);
        broadcastSalesSync("QUOTATION", id, command.action(), user.getUserId(), true);
        return ApiResponse.ok(null,"Đã cập nhật báo giá");
    }
    @GetMapping("/quotations/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id) throws java.io.IOException {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=quotation-"+id+".pdf")
                .body(pdf.generate(user.getUserId(),id));
    }
    @GetMapping("/contracts")
    public ApiResponse<?> contracts(@AuthenticationPrincipal CustomUserDetails user) { return ApiResponse.ok(contracts.list(user.getUserId())); }
    @GetMapping("/contracts/{id}")
    public ApiResponse<?> contractDetail(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id) {
        return ApiResponse.ok(contracts.detail(user.getUserId(),id));
    }
    @PostMapping("/contracts")
    public ApiResponse<?> contract(@AuthenticationPrincipal CustomUserDetails user,@Valid @RequestBody ContractDraft command) {
        var result = contracts.create(user.getUserId(),command);
        broadcastSalesSync("CONTRACT", null, "CREATED", user.getUserId(), false);
        return ApiResponse.ok(result);
    }
    @PutMapping("/contracts/{id}")
    public ApiResponse<?> updateContract(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id,@Valid @RequestBody ContractDraft command) {
        contracts.update(user.getUserId(),id,command);
        broadcastSalesSync("CONTRACT", id, "UPDATED", user.getUserId(), false);
        return ApiResponse.ok(null,"Đã cập nhật nháp hợp đồng");
    }
    @PostMapping("/contracts/{id}/signed-copy")
    public ApiResponse<?> signedContract(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id,@Valid @RequestBody SignedContract command) {
        contracts.submitSigned(user.getUserId(),id,command);
        broadcastSalesSync("CONTRACT", id, "SIGNED_COPY_SUBMITTED", user.getUserId(), false);
        return ApiResponse.ok(null,"Đã nộp bản ký, chờ đối chiếu");
    }
    @PostMapping("/contracts/{id}/transition")
    public ApiResponse<?> transitionContract(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id,@Valid @RequestBody ContractTransition command) {
        contracts.transition(user.getUserId(),id,command);
        broadcastSalesSync("CONTRACT", id, command.action(), user.getUserId(), false);
        return ApiResponse.ok(null,"Đã cập nhật trạng thái hợp đồng");
    }
    @GetMapping("/handovers")
    public ApiResponse<?> handovers(@AuthenticationPrincipal CustomUserDetails user) { return ApiResponse.ok(commercial.handovers(user.getUserId())); }
    @PostMapping("/contracts/{id}/handovers")
    public ApiResponse<?> handover(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id,@Valid @RequestBody Handover command) {
        var result = commercial.sendHandover(user.getUserId(),id,command);
        broadcastSalesSync("HANDOVER", id, "SENT", user.getUserId(), true);
        return ApiResponse.ok(result);
    }
    @PostMapping("/handovers/{id}/transition")
    public ApiResponse<?> respond(@AuthenticationPrincipal CustomUserDetails user,@PathVariable long id,@Valid @RequestBody Transition command) {
        commercial.respondHandover(user.getUserId(),id,command);
        broadcastSalesSync("HANDOVER", id, command.action(), user.getUserId(), true);
        return ApiResponse.ok(null,"Đã cập nhật bàn giao");
    }

    // ─── Tổ chức đội nhóm, chức danh & phân quyền chuyên môn ──────────────────
    @GetMapping("/organization")
    public ApiResponse<?> organization(@AuthenticationPrincipal CustomUserDetails user) {
        return ApiResponse.ok(organization.organization(user.getUserId()));
    }
    @PostMapping("/teams")
    public ApiResponse<?> createTeam(@AuthenticationPrincipal CustomUserDetails user, @Valid @RequestBody SalesTeamCommand command) {
        var id = organization.saveTeam(user.getUserId(), null, command);
        broadcastSalesSync("TEAM", id, "CREATED", user.getUserId(), false);
        return ApiResponse.ok(id, "Đã tạo nhóm Kinh doanh");
    }
    @PutMapping("/teams/{id}")
    public ApiResponse<?> updateTeam(@AuthenticationPrincipal CustomUserDetails user, @PathVariable long id, @Valid @RequestBody SalesTeamCommand command) {
        organization.saveTeam(user.getUserId(), id, command);
        broadcastSalesSync("TEAM", id, "UPDATED", user.getUserId(), false);
        return ApiResponse.ok(id, "Đã cập nhật nhóm Kinh doanh");
    }
    @PutMapping("/members/{userId}/profile")
    public ApiResponse<?> updateMemberProfile(@AuthenticationPrincipal CustomUserDetails user, @PathVariable long userId, @Valid @RequestBody SalesMemberProfileCommand command) {
        organization.updateMemberProfile(user.getUserId(), userId, command);
        broadcastSalesSync("MEMBER_PROFILE", userId, "UPDATED", user.getUserId(), false);
        return ApiResponse.ok(null, "Đã cập nhật chức danh và phân quyền Kinh doanh");
    }

    // ─── Giao việc nội bộ Phòng Kinh doanh ────────────────────────────────────
    @GetMapping("/tasks")
    public ApiResponse<?> tasks(@AuthenticationPrincipal CustomUserDetails user) {
        return ApiResponse.ok(organization.tasks(user.getUserId()));
    }
    @PostMapping("/tasks")
    public ApiResponse<?> createTask(@AuthenticationPrincipal CustomUserDetails user, @Valid @RequestBody SalesTaskCommand command) {
        var id = organization.createTask(user.getUserId(), command);
        broadcastSalesSync("TASK", id, "CREATED", user.getUserId(), false);
        return ApiResponse.ok(id, "Đã giao công việc Kinh doanh");
    }
    @PostMapping("/tasks/{id}/transition")
    public ApiResponse<?> transitionTask(@AuthenticationPrincipal CustomUserDetails user, @PathVariable long id, @Valid @RequestBody SalesTaskTransitionCommand command) {
        organization.transitionTask(user.getUserId(), id, command);
        broadcastSalesSync("TASK", id, command.action(), user.getUserId(), false);
        return ApiResponse.ok(null, "Đã cập nhật trạng thái công việc");
    }

    // ─── Yêu cầu nhân sự nội bộ & Tuyển dụng HR ───────────────────────────────
    @GetMapping("/hr-overview")
    public ApiResponse<?> hrOverview(@AuthenticationPrincipal CustomUserDetails user) {
        return ApiResponse.ok(organization.hrOverview(user.getUserId()));
    }
    @PostMapping("/staffing-requests")
    public ApiResponse<?> createStaffingRequest(@AuthenticationPrincipal CustomUserDetails user, @Valid @RequestBody SalesStaffingRequestCommand command) {
        var id = organization.createStaffingRequest(user.getUserId(), command);
        broadcastSalesSync("STAFFING_REQUEST", id, "CREATED", user.getUserId(), false);
        return ApiResponse.ok(id, "Đã gửi đề xuất bổ sung nhân sự");
    }
    @PostMapping("/staffing-requests/{id}/decision")
    public ApiResponse<?> decideStaffingRequest(@AuthenticationPrincipal CustomUserDetails user, @PathVariable long id, @Valid @RequestBody SalesStaffingDecisionCommand command) {
        var result = organization.decideStaffingRequest(user.getUserId(), id, command);
        broadcastSalesSync("STAFFING_REQUEST", id, command.action(), user.getUserId(), false);
        return ApiResponse.ok(result, "Đã xử lý đề xuất nhân sự");
    }
    @PostMapping("/hr-requisitions")
    public ApiResponse<?> createHrRequisition(@AuthenticationPrincipal CustomUserDetails user, @Valid @RequestBody SalesHrRequisitionCommand command) {
        var created = organization.createHrRequisition(user.getUserId(), command);
        broadcastSalesSync("HR_REQUISITION", created.getId(), "CREATED", user.getUserId(), false);
        return ApiResponse.ok(created, "Đã tạo yêu cầu tuyển dụng gửi Phòng Nhân sự");
    }
    @PostMapping("/hr-requisitions/{id}/submit")
    public ApiResponse<?> submitHrRequisition(@AuthenticationPrincipal CustomUserDetails user, @PathVariable long id) {
        var submitted = organization.submitHrRequisition(user.getUserId(), id);
        broadcastSalesSync("HR_REQUISITION", id, "SUBMITTED", user.getUserId(), false);
        return ApiResponse.ok(submitted, "Đã gửi duyệt yêu cầu tuyển dụng (luồng 3 cấp)");
    }
}
