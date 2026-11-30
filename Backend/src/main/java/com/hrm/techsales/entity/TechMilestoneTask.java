package com.hrm.techsales.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "tech_milestone_tasks")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TechMilestoneTask {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "milestone_id", nullable = false)
    private Long milestoneId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "assignee_id")
    private Long assigneeId;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "required_role", length = 30)
    private String requiredRole;

    /** LOW | MEDIUM | HIGH | CRITICAL */
    @Column(name = "priority", nullable = false, length = 20)
    @Builder.Default
    private String priority = "MEDIUM";

    @Column(name = "estimated_hours", nullable = false, precision = 8, scale = 2)
    @Builder.Default
    private BigDecimal estimatedHours = BigDecimal.valueOf(4);

    @Column(name = "due_date")
    private LocalDate dueDate;

    /** TODO | IN_PROGRESS | IN_REVIEW | DONE */
    @Column(name = "status", nullable = false, length = 25)
    @Builder.Default
    private String status = "TODO";

    @Column(name = "deliverable_url", length = 500)
    private String deliverableUrl;

    @Column(name = "employee_note", length = 1000)
    private String employeeNote;

    @Column(name = "ai_generated", nullable = false)
    @Builder.Default
    private Boolean aiGenerated = false;

    @Column(name = "ai_assignment_reason", length = 500)
    private String aiAssignmentReason;

    @Column(name = "submitted_for_review_at")
    private LocalDateTime submittedForReviewAt;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "review_note", length = 1000)
    private String reviewNote;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
