package com.hrm.chat.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import java.time.LocalDateTime;

@Entity
@Table(name = "group_messages")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GroupMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_id", nullable = false)
    private Long groupId;

    @Column(name = "sender_id")
    private Long senderId;

    @Builder.Default
    @Column(name = "is_ai", nullable = false)
    private boolean isAi = false;

    @Builder.Default
    @Column(name = "message_type", nullable = false, length = 20)
    private String messageType = "TEXT"; // TEXT | IMAGE | FILE | POLL | SYSTEM

    @Column(columnDefinition = "TEXT", nullable = false)
    private String content;

    @Column(name = "reply_to_message_id")
    private Long replyToMessageId;

    @Column(name = "attachment_url", length = 500)
    private String attachmentUrl;

    @Column(name = "attachment_name", length = 255)
    private String attachmentName;

    @Column(name = "attachment_type", length = 120)
    private String attachmentType;

    @Column(name = "attachment_size")
    private Long attachmentSize;

    @Column(name = "private_user_id")
    private Long privateUserId;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Builder.Default
    @Column(name = "is_recalled", nullable = false)
    private boolean isRecalled = false;

    @Builder.Default
    @Column(name = "deleted_by_sender", nullable = false)
    private boolean deletedBySender = false;

    @Builder.Default
    @Column(name = "is_pinned", nullable = false)
    private boolean isPinned = false;

    @Column(name = "pinned_by")
    private Long pinnedBy;

    @Column(name = "pinned_at")
    private LocalDateTime pinnedAt;
}
