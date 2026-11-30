package com.hrm.techsales.repository;

import com.hrm.techsales.entity.TechProjectSprint;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface TechProjectSprintRepository extends JpaRepository<TechProjectSprint, Long> {
    List<TechProjectSprint> findByProjectIdOrderBySprintNumberAsc(Long projectId);
    List<TechProjectSprint> findByProjectIdInOrderByProjectIdAscSprintNumberAsc(Collection<Long> projectIds);
    List<TechProjectSprint> findByStatusInOrderByUpdatedAtDesc(Collection<String> statuses);
    long countByProjectId(Long projectId);
}
