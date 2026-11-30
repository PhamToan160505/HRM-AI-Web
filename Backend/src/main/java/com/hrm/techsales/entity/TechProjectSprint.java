package com.hrm.techsales.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "tech_project_sprints")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TechProjectSprint {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "sprint_number", nullable = false)
    private Integer sprintNumber;

    @Column(name = "sprint_code", nullable = false, length = 40)
    private String sprintCode;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "goal", columnDefinition = "TEXT")
    private String goal;

    /** CORE | CHANGE_REQUEST */
    @Column(name = "sprint_type", nullable = false, length = 25)
    @Builder.Default
    private String sprintType = "CORE";

    @Column(name = "source_change_request_id")
    private Long sourceChangeRequestId;

    @Column(name = "duration_weeks", nullable = false)
    @Builder.Default
    private Integer durationWeeks = 2;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "planned_effort_days", nullable = false, precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal plannedEffortDays = BigDecimal.TEN;

    /** PLANNED | IN_PROGRESS | HANDED_OVER_TO_SALES | SUBMITTED_TO_CLIENT | CLIENT_ACCEPTED | REWORK_REQUIRED */
    @Column(name = "status", nullable = false, length = 35)
    @Builder.Default
    private String status = "PLANNED";

    @Column(name = "requires_client_acceptance", nullable = false)
    @Builder.Default
    private Boolean requiresClientAcceptance = true;

    @Column(name = "ai_generated", nullable = false)
    @Builder.Default
    private Boolean aiGenerated = false;

    @Column(name = "handover_note", columnDefinition = "TEXT")
    private String handoverNote;

    @Column(name = "demo_url", length = 500)
    private String demoUrl;

    @Column(name = "handed_over_by")
    private Long handedOverBy;

    @Column(name = "handed_over_at")
    private LocalDateTime handedOverAt;

    @Column(name = "sales_acceptance_note", columnDefinition = "TEXT")
    private String salesAcceptanceNote;

    @Column(name = "client_acceptance_evidence", length = 1000)
    private String clientAcceptanceEvidence;

    @Column(name = "accepted_by")
    private Long acceptedBy;

    @Column(name = "accepted_at")
    private LocalDateTime acceptedAt;

    @Column(name = "rework_count", nullable = false)
    @Builder.Default
    private Integer reworkCount = 0;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
