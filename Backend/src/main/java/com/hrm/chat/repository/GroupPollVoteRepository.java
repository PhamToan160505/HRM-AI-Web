package com.hrm.chat.repository;

import com.hrm.chat.entity.GroupPollVote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface GroupPollVoteRepository extends JpaRepository<GroupPollVote, Long> {
    List<GroupPollVote> findByPollId(Long pollId);
    List<GroupPollVote> findByPollIdIn(Collection<Long> pollIds);
    List<GroupPollVote> findByPollIdAndUserId(Long pollId, Long userId);
    Optional<GroupPollVote> findByOptionIdAndUserId(Long optionId, Long userId);
    void deleteByPollIdAndUserId(Long pollId, Long userId);
    void deleteByPollIdIn(Collection<Long> pollIds);
}
