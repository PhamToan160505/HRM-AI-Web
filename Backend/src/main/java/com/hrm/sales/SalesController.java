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
}
