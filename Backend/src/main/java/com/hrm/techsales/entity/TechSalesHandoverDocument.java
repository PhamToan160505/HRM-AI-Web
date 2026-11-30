package com.hrm.techsales.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "tech_sales_handover_documents")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TechSalesHandoverDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "handover_id", nullable = false)
    private Long handoverId;

    @Column(name = "contract_id", nullable = false)
    private Long contractId;

    @Column(name = "origin_dept", nullable = false, length = 20)
    private String originDept; // SALES | TECHNICAL

    @Column(name = "doc_category", nullable = false, length = 30)
    private String docCategory; // SCOPE_BRD | TECH_SRS | ARCHITECTURE | OTHER

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "content_type", length = 150)
    private String contentType;

    @Column(name = "file_size_bytes", nullable = false)
    private Long fileSizeBytes;

    @Lob
    @Basic(fetch = FetchType.LAZY)
    @Column(name = "file_bytes", nullable = false, columnDefinition = "LONGBLOB")
    private byte[] fileBytes;

    @Column(name = "extracted_text", columnDefinition = "MEDIUMTEXT")
    private String extractedText;

    @Column(name = "extracted_char_count", nullable = false)
    private Integer extractedCharCount;

    @Column(name = "is_scanned_pdf", nullable = false)
    private Boolean scannedPdf;

    @Column(name = "note", length = 500)
    private String note;

    @Column(name = "uploaded_by", nullable = false)
    private Long uploadedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (this.createdAt == null) this.createdAt = LocalDateTime.now();
        if (this.extractedCharCount == null) this.extractedCharCount = 0;
        if (this.scannedPdf == null) this.scannedPdf = false;
        if (this.docCategory == null || this.docCategory.isBlank()) this.docCategory = "SCOPE_BRD";
    }
}
