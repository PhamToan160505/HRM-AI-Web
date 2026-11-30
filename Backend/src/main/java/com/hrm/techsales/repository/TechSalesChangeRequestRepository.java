package com.hrm.techsales.repository;

import com.hrm.techsales.entity.TechSalesChangeRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface TechSalesChangeRequestRepository extends JpaRepository<TechSalesChangeRequest, Long> {
    List<TechSalesChangeRequest> findAllByOrderByCreatedAtDesc();
    List<TechSalesChangeRequest> findByProjectIdOrderByCreatedAtDesc(Long projectId);
    List<TechSalesChangeRequest> findBySalesContractIdOrderByCreatedAtDesc(Long salesContractId);
    List<TechSalesChangeRequest> findBySalesContractIdInOrderByCreatedAtDesc(Collection<Long> contractIds);
    List<TechSalesChangeRequest> findByStatusInOrderByCreatedAtDesc(Collection<String> statuses);
}
