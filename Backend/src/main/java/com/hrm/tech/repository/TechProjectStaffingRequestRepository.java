package com.hrm.tech.repository;

import com.hrm.tech.entity.TechProjectStaffingRequest;
import com.hrm.tech.entity.TechStaffingRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TechProjectStaffingRequestRepository extends JpaRepository<TechProjectStaffingRequest, Long> {

    List<TechProjectStaffingRequest> findByProjectIdOrderByCreatedAtDesc(Long projectId);

    List<TechProjectStaffingRequest> findByStatusOrderByCreatedAtDesc(TechStaffingRequestStatus status);

    List<TechProjectStaffingRequest> findAllByOrderByCreatedAtDesc();

    long countByStatus(TechStaffingRequestStatus status);

    long countByProjectIdAndStatus(Long projectId, TechStaffingRequestStatus status);
}
