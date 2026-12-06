package com.hrm.chat.repository;

import com.hrm.chat.entity.GroupPoll;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface GroupPollRepository extends JpaRepository<GroupPoll, Long> {
    List<GroupPoll> findByGroupIdOrderByCreatedAtDesc(Long groupId);
    Optional<GroupPoll> findByMessageId(Long messageId);
    List<GroupPoll> findByMessageIdIn(Collection<Long> messageIds);
    void deleteByGroupId(Long groupId);
}
