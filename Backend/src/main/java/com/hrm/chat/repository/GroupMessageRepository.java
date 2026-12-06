package com.hrm.chat.repository;

import com.hrm.chat.entity.GroupMessage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface GroupMessageRepository extends JpaRepository<GroupMessage, Long> {

    @Query("SELECT m FROM GroupMessage m WHERE m.groupId = :groupId " +
           "AND (m.privateUserId IS NULL OR m.privateUserId = :userId) " +
           "AND (m.deletedBySender = false OR m.senderId IS NULL OR m.senderId != :userId) " +
           "ORDER BY m.createdAt DESC, m.id DESC")
    Page<GroupMessage> findGroupMessagesForUser(@Param("groupId") Long groupId, @Param("userId") Long userId, Pageable pageable);

    @Query("SELECT m FROM GroupMessage m WHERE m.groupId = :groupId " +
           "AND m.isPinned = true AND m.isRecalled = false " +
           "AND (m.privateUserId IS NULL OR m.privateUserId = :userId) " +
           "ORDER BY m.pinnedAt DESC, m.id DESC")
    List<GroupMessage> findPinnedMessagesForUser(@Param("groupId") Long groupId, @Param("userId") Long userId);

    @Query("SELECT m FROM GroupMessage m WHERE m.groupId = :groupId " +
           "AND m.isRecalled = false " +
           "AND (m.privateUserId IS NULL OR m.privateUserId = :userId) " +
           "AND (m.deletedBySender = false OR m.senderId IS NULL OR m.senderId != :userId) " +
           "AND (LOWER(m.content) LIKE LOWER(CONCAT('%', :keyword, '%')) " +
           "     OR LOWER(COALESCE(m.attachmentName, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))) " +
           "ORDER BY m.createdAt DESC, m.id DESC")
    List<GroupMessage> searchMessagesForUser(@Param("groupId") Long groupId, @Param("userId") Long userId, @Param("keyword") String keyword, Pageable pageable);

    @Query("SELECT m FROM GroupMessage m WHERE m.groupId = :groupId " +
           "AND m.isRecalled = false " +
           "AND (m.privateUserId IS NULL OR m.privateUserId = :userId) " +
           "AND (m.deletedBySender = false OR m.senderId IS NULL OR m.senderId != :userId) " +
           "AND m.messageType IN ('IMAGE', 'FILE', 'TEXT') " +
           "ORDER BY m.createdAt DESC, m.id DESC")
    List<GroupMessage> findMediaCandidateMessages(@Param("groupId") Long groupId, @Param("userId") Long userId, Pageable pageable);

    @Query("SELECT m FROM GroupMessage m WHERE m.groupId = :groupId " +
           "AND (m.privateUserId IS NULL OR m.privateUserId = :userId) " +
           "AND (m.deletedBySender = false OR m.senderId IS NULL OR m.senderId != :userId) " +
           "ORDER BY m.createdAt DESC, m.id DESC")
    List<GroupMessage> findLatestVisibleForUser(@Param("groupId") Long groupId, @Param("userId") Long userId, Pageable pageable);

    @Query("SELECT COUNT(m) FROM GroupMessage m WHERE m.groupId = :groupId " +
           "AND m.id > :lastReadId " +
           "AND (m.privateUserId IS NULL OR m.privateUserId = :userId) " +
           "AND (m.deletedBySender = false OR m.senderId IS NULL OR m.senderId != :userId) " +
           "AND (m.senderId IS NULL OR m.senderId != :userId)")
    long countUnreadForUser(@Param("groupId") Long groupId, @Param("userId") Long userId, @Param("lastReadId") Long lastReadId);

    List<GroupMessage> findByGroupIdOrderByCreatedAtAsc(Long groupId);

    List<GroupMessage> findTop30ByGroupIdOrderByCreatedAtDesc(Long groupId);

    /**
     * Dành cho @AI-pl (Công khai): CHỈ đọc tin nhắn công khai (privateUserId IS NULL) chưa thu hồi,
     * tuyệt đối không đọc tin nhắn riêng tư @AI-pv của bất kỳ thành viên nào.
     */
    @Query("SELECT m FROM GroupMessage m WHERE m.groupId = :groupId " +
           "AND m.privateUserId IS NULL " +
           "AND m.isRecalled = false " +
           "ORDER BY m.createdAt DESC, m.id DESC")
    List<GroupMessage> findRecentPublicMessagesForAi(@Param("groupId") Long groupId, Pageable pageable);

    /**
     * Dành cho @AI-pv (Riêng tư): CHỈ đọc tin nhắn công khai + tin nhắn riêng của CHÍNH người hỏi,
     * tuyệt đối không đọc tin nhắn riêng tư @AI-pv của thành viên khác.
     */
    @Query("SELECT m FROM GroupMessage m WHERE m.groupId = :groupId " +
           "AND (m.privateUserId IS NULL OR m.privateUserId = :userId) " +
           "AND m.isRecalled = false " +
           "AND (m.deletedBySender = false OR m.senderId IS NULL OR m.senderId != :userId) " +
           "ORDER BY m.createdAt DESC, m.id DESC")
    List<GroupMessage> findRecentVisibleMessagesForAi(@Param("groupId") Long groupId, @Param("userId") Long userId, Pageable pageable);

    Optional<GroupMessage> findTopByGroupIdOrderByCreatedAtDesc(Long groupId);

    void deleteByGroupId(Long groupId);
}
