package com.hrm.techsales.repository;

import com.hrm.techsales.entity.TechMilestoneTask;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface TechMilestoneTaskRepository extends JpaRepository<TechMilestoneTask, Long> {
    List<TechMilestoneTask> findByMilestoneIdOrderByIdAsc(Long milestoneId);
    List<TechMilestoneTask> findByProjectIdOrderByMilestoneIdAscIdAsc(Long projectId);
    List<TechMilestoneTask> findByAssigneeIdOrderByDueDateAscIdDesc(Long assigneeId);
    List<TechMilestoneTask> findByProjectIdAndAssigneeIdAndStatusIn(Long projectId, Long assigneeId, Collection<String> statuses);
    List<TechMilestoneTask> findByMilestoneIdInOrderByIdAsc(Collection<Long> milestoneIds);
}
