package com.hrm.tech.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "tech_project_staffing_requests")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TechProjectStaffingRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_code", nullable = false, unique = true, length = 30)
    private String requestCode;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private TechProject project;

    @Column(name = "requester_id", nullable = false)
    private Long requesterId;

    @Enumerated(EnumType.STRING)
    @Column(name = "requested_role", nullable = false, length = 30)
    private ProjectRole requestedRole;

    @Column(name = "quantity", nullable = false)
    @Builder.Default
    private Integer quantity = 1;

    @Column(name = "allocation_percent", nullable = false)
    @Builder.Default
    private Integer allocationPercent = 50;

    @Enumerated(EnumType.STRING)
    @Column(name = "min_proficiency_level", length = 20)
    private ProficiencyLevel minProficiencyLevel;

    @Column(name = "required_skill_ids_json", columnDefinition = "TEXT")
    private String requiredSkillIdsJson;

    @Column(name = "urgency", nullable = false, length = 20)
    @Builder.Default
    private String urgency = "NORMAL"; // NORMAL | HIGH | CRITICAL

    @Column(name = "needed_by_date")
    private LocalDate neededByDate;

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    @Builder.Default
    private TechStaffingRequestStatus status = TechStaffingRequestStatus.PENDING;

    @Column(name = "reviewer_id")
    private Long reviewerId;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "review_note", columnDefinition = "TEXT")
    private String reviewNote;

    @Column(name = "assigned_user_ids_json", columnDefinition = "TEXT")
    private String assignedUserIdsJson;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
