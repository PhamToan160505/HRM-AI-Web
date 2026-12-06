package com.hrm.chat.repository;

import com.hrm.chat.entity.GroupPollOption;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface GroupPollOptionRepository extends JpaRepository<GroupPollOption, Long> {
    List<GroupPollOption> findByPollIdOrderBySortOrderAscIdAsc(Long pollId);
    List<GroupPollOption> findByPollIdInOrderBySortOrderAscIdAsc(Collection<Long> pollIds);
    void deleteByPollIdIn(Collection<Long> pollIds);
}
