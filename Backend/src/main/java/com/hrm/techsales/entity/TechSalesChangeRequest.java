package com.hrm.techsales.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "tech_sales_change_requests")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TechSalesChangeRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "cr_code", nullable = false, unique = true, length = 30)
    private String crCode;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "sales_contract_id", nullable = false)
    private Long salesContractId;

    @Column(name = "source_sprint_id")
    private Long sourceSprintId;

    @Column(name = "target_sprint_id")
    private Long targetSprintId;

    /** SALES | TECH */
    @Column(name = "origin_dept", nullable = false, length = 20)
    @Builder.Default
    private String originDept = "SALES";

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    private String description;

    @Column(name = "req_doc_file_name", length = 255)
    private String reqDocFileName;

    @Column(name = "req_doc_content_type", length = 150)
    private String reqDocContentType;

    @Column(name = "req_doc_file_size")
    private Long reqDocFileSize;

    @Lob
    @Basic(fetch = FetchType.LAZY)
    @Column(name = "req_doc_bytes", columnDefinition = "LONGBLOB")
    private byte[] reqDocBytes;

    @Column(name = "req_doc_extracted_text", columnDefinition = "MEDIUMTEXT")
    private String reqDocExtractedText;

    @Column(name = "req_doc_char_count", nullable = false)
    @Builder.Default
    private Integer reqDocCharCount = 0;

    @Column(name = "req_doc_scanned_pdf", nullable = false)
    @Builder.Default
    private Boolean reqDocScannedPdf = false;

    /** NEW_FEATURE | SCOPE_MODIFICATION | TIMELINE_CHANGE | THIRD_PARTY_INTEGRATION */
    @Column(name = "reason_category", nullable = false, length = 40)
    @Builder.Default
    private String reasonCategory = "NEW_FEATURE";

    @Column(name = "extra_effort_days", precision = 10, scale = 2)
    private BigDecimal extraEffortDays;

    @Column(name = "schedule_impact_days", nullable = false)
    @Builder.Default
    private Integer scheduleImpactDays = 0;

    @Column(name = "tech_assessment_note", length = 2000)
    private String techAssessmentNote;

    @Column(name = "estimated_extra_fee_vnd", precision = 19, scale = 2)
    private BigDecimal estimatedExtraFeeVnd;

    /**
     * PENDING_TECH_ESTIMATE | TECH_ESTIMATED | PRICING_QUOTED
     * | CLIENT_APPROVED | CLIENT_REJECTED | READY_FOR_SPRINT | SCHEDULED_IN_SPRINT | CANCELLED
     */
    @Column(name = "status", nullable = false, length = 35)
    @Builder.Default
    private String status = "PENDING_TECH_ESTIMATE";

    @Column(name = "requested_by", nullable = false)
    private Long requestedBy;

    @Column(name = "tech_estimator_id")
    private Long techEstimatorId;

    @Column(name = "sales_owner_id")
    private Long salesOwnerId;

    @Column(name = "sales_note", length = 2000)
    private String salesNote;

    @Column(name = "client_approval_evidence", length = 1000)
    private String clientApprovalEvidence;

    @Column(name = "applied_to_project", nullable = false)
    @Builder.Default
    private Boolean appliedToProject = false;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
