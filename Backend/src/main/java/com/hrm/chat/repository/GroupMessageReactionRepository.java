package com.hrm.chat.repository;

import com.hrm.chat.entity.GroupMessageReaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface GroupMessageReactionRepository extends JpaRepository<GroupMessageReaction, Long> {
    List<GroupMessageReaction> findByMessageId(Long messageId);
    List<GroupMessageReaction> findByMessageIdIn(Collection<Long> messageIds);
    Optional<GroupMessageReaction> findByMessageIdAndUserIdAndEmoji(Long messageId, Long userId, String emoji);
    void deleteByMessageIdIn(Collection<Long> messageIds);
}
