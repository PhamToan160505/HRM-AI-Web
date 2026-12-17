package com.hrm.sales;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class SalesCommands {
    private SalesCommands() {}

    public record Customer(@NotBlank @Size(max=200) String name,
            @Size(max=30) String taxCode, @Email @Size(max=150) String email,
            @Size(max=30) String phone, @Size(max=500) String address,
            @Size(max=150) String source, @Size(max=10000) String notes,
            Long ownerId, @NotNull Boolean active, @NotNull Long version,
            Boolean autoAssign, Long assignTeamId) {
        public Customer(String name, String taxCode, String email, String phone, String address,
                String source, String notes, Long ownerId, Boolean active, Long version) {
            this(name, taxCode, email, phone, address, source, notes, ownerId, active, version, false, null);
        }
    }

    public record Contact(@NotBlank @Size(max=150) String name,
            @Size(max=150) String jobTitle, @Email @Size(max=150) String email,
            @Size(max=30) String phone) {}

    public record Opportunity(@NotNull Long customerId, @NotBlank @Size(max=200) String title,
            @NotBlank @Size(max=10000) String requirements,
            @NotNull @DecimalMin("0") @Digits(integer=15, fraction=2) BigDecimal expectedValue,
            @NotNull LocalDate expectedClose, @NotNull Long version) {}

    public record Transition(@NotBlank String action, @Size(max=1000) String note, @NotNull Long version) {}

    public record Activity(@NotNull Long customerId, Long opportunityId,
            @NotBlank @Size(max=200) String subject, @Size(max=10000) String notes,
            @NotNull LocalDateTime dueAt) {}

    public record Product(@NotBlank @Size(max=200) String name, @NotBlank @Size(max=50) String unit,
            @NotNull @DecimalMin("0") @Digits(integer=15, fraction=2) BigDecimal unitPrice,
            @NotNull Boolean active, @NotNull Long version,
            @NotNull @DecimalMin("0") @Digits(integer=15, fraction=2) BigDecimal floorPrice,
            boolean standardPackage, @NotBlank @Size(max=500) String standardScope) {
        public Product(String name,String unit,BigDecimal price,Boolean active,Long version) {
            this(name,unit,price,active,version,price,false,name);
        }
    }

    public record QuoteLine(@NotNull Long productId, @NotBlank @Size(max=500) String description,
            @NotNull @DecimalMin("0.01") @Digits(integer=8, fraction=2) BigDecimal quantity,
            @NotNull @DecimalMin("0") @Digits(integer=15, fraction=2) BigDecimal unitPrice) {}

    public record Quotation(@NotNull Long opportunityId, @NotNull LocalDate validUntil,
            @NotNull @DecimalMin("0") @Digits(integer=15, fraction=2) BigDecimal discountAmount,
            @NotBlank @Size(max=10000) String terms,
            @NotEmpty @Size(max=100) List<@Valid QuoteLine> lines,
            boolean customScope, boolean newTechnology, boolean resourceException,
            boolean exclusiveRights, boolean strategicException,
            @Size(max=2000) String exceptionNote, Long technicalDepartmentId) {
        public Quotation(Long opportunityId,LocalDate validUntil,BigDecimal discount,String terms,List<QuoteLine> lines) {
            this(opportunityId,validUntil,discount,terms,lines,false,false,false,false,false,null,null);
        }
    }

    public record PricingPolicy(@NotNull Long version, boolean enabled,
            @NotNull @DecimalMin("0") @Digits(integer=15,fraction=2) BigDecimal standardMax,
            @NotNull @DecimalMin("0") @Digits(integer=15,fraction=2) BigDecimal managerMax,
            @NotNull @DecimalMin("0") @Digits(integer=15,fraction=2) BigDecimal directorMax,
            @NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer=3,fraction=2) BigDecimal managerDiscount,
            @NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer=3,fraction=2) BigDecimal directorDiscount,
            @Size(max=10000) String standardTerms, Long ceoDelegateId,
            @NotBlank @Size(max=1000) String changeReason) {}

    public record TechnicalReview(@NotNull Long version, boolean approved,
            @NotNull @DecimalMin("0.01") @Digits(integer=8,fraction=2) BigDecimal effortDays,
            @NotBlank @Size(max=1000) String feasibility,
            @NotBlank @Size(max=2000) String deliveryPlan,
            @NotBlank @Size(max=2000) String resourceNeeds, boolean requiresExecutive) {}

    public record ContractDraft(@NotNull Long quotationId, @NotNull LocalDate endDate,
            @NotBlank @Size(max=150) String signer, @Size(max=5000) String implementationNotes,
            @NotNull Long version) {}

    public record SignedContract(@NotNull Long version, @NotNull LocalDate signedDate,
            @NotBlank @Size(max=150) String customerSigner, @NotBlank @Size(max=150) String companySigner,
            @NotBlank @Size(max=1000) String fileUrl) {}

    public record ContractTransition(@NotBlank String action, @NotNull Long version,
            @Size(max=1000) String note, boolean matchesApprovedContent,
            boolean signerAuthorityConfirmed, boolean signedCopyVerified) {}

    public record Handover(@NotNull Long recipientDepartmentId) {}

    public record SalesTeamCommand(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 150) String name,
            Long leadUserId,
            @Size(max = 1000) String description,
            @NotNull Boolean active) {}

    public record SalesMemberProfileCommand(
            Long teamId,
            @NotBlank @Size(max = 40) String salesTitle,
            @NotNull @DecimalMin("0") @Digits(integer = 15, fraction = 2) BigDecimal monthlyRevenueTarget,
            @NotNull @Min(1) @Max(500) Integer maxActiveCustomers,
            Boolean canManageCustomers,
            Boolean canCreateQuotations,
            Boolean canCreateContracts,
            Boolean canSendHandovers,
            Boolean canAssignTasks) {}

    public record SalesTaskCommand(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 5000) String description,
            @NotBlank @Size(max = 30) String taskType,
            @NotBlank @Size(max = 20) String priority,
            @NotNull Long assigneeId,
            Long teamId,
            Long customerId,
            Long opportunityId,
            @NotNull LocalDate dueDate) {}

    public record SalesTaskTransitionCommand(
            @NotBlank String action,
            @Size(max = 2000) String note,
            @NotNull Long version) {}

    public record SalesStaffingRequestCommand(
            @NotBlank @Size(max = 200) String title,
            Long teamId,
            @NotBlank @Size(max = 40) String salesTitleNeeded,
            @NotNull @Min(1) @Max(50) Integer quantity,
            @NotBlank @Size(max = 20) String urgency,
            @NotBlank @Size(max = 3000) String reason) {}

    public record SalesStaffingDecisionCommand(
            @NotBlank String action,
            @Size(max = 1000) String note,
            String budget,
            String capBac,
            String hinhThucLamViec,
            Boolean submitNow) {}

    public record SalesHrRequisitionCommand(
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 40) String targetRole,
            @NotNull @Min(1) @Max(50) Integer soLuong,
            @NotBlank @Size(max = 2000) String reason,
            @NotBlank @Size(max = 4000) String requirements,
            @NotBlank @Size(max = 4000) String description,
            @Size(max = 100) String budget,
            @NotBlank @Size(max = 80) String capBac,
            @Size(max = 80) String hinhThucLamViec,
            Boolean submitNow) {}

    public record SalesRebalanceCommand(
            Long teamId,
            Boolean dryRun,
            @Min(1) @Max(200) Integer maxTransfers) {}
}
