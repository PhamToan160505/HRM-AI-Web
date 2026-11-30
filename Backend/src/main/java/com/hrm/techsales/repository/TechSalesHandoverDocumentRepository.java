package com.hrm.techsales.repository;

import com.hrm.techsales.entity.TechSalesHandoverDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface TechSalesHandoverDocumentRepository extends JpaRepository<TechSalesHandoverDocument, Long> {
    List<TechSalesHandoverDocument> findByHandoverIdOrderByCreatedAtAsc(Long handoverId);
    List<TechSalesHandoverDocument> findByHandoverIdInOrderByCreatedAtAsc(Collection<Long> handoverIds);
    long countByHandoverId(Long handoverId);
}
