package com.hrm.techsales.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.entity.User;
import com.hrm.common.payroll.service.FinanceAccess;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.exception.AppException;
import com.hrm.notification.service.NotificationService;
import com.hrm.sales.SalesAccess;
import com.hrm.tech.dto.TechDodItemResponse;
import com.hrm.tech.dto.TechProjectResponse;
import com.hrm.tech.entity.*;
import com.hrm.tech.repository.*;
import com.hrm.tech.service.TechMilestoneService;
import com.hrm.tech.service.TechProjectService;
import com.hrm.techhr.entity.CrossDeptTaskPriority;
import com.hrm.techhr.entity.CrossDeptTaskType;
import com.hrm.techhr.service.CrossDeptHandoffService;
import com.hrm.techsales.dto.TechSalesDtos.*;
import com.hrm.techsales.entity.TechMilestoneTask;
import com.hrm.techsales.entity.TechProjectSprint;
import com.hrm.techsales.entity.TechSalesChangeRequest;
import com.hrm.techsales.entity.TechSalesHandoverDocument;
import com.hrm.techsales.repository.TechMilestoneTaskRepository;
import com.hrm.techsales.repository.TechProjectSprintRepository;
import com.hrm.techsales.repository.TechSalesChangeRequestRepository;
import com.hrm.techsales.repository.TechSalesHandoverDocumentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class TechSalesIntegrationService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final double STANDARD_HOURS_PER_MONTH = 176.0;
    private static final double STANDARD_MAN_DAYS_PER_MONTH = 22.0;

    private final JdbcTemplate jdbc;
    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final TechProjectRepository projectRepository;
    private final TechProjectMemberRepository memberRepository;
    private final TechProjectMilestoneRepository milestoneRepository;
    private final TechMilestoneDodItemRepository dodItemRepository;
    private final TechWorklogRepository worklogRepository;
    private final UserTechSkillRepository userTechSkillRepository;
    private final TechProjectSprintRepository sprintRepository;
    private final TechMilestoneTaskRepository taskRepository;
    private final TechSalesChangeRequestRepository changeRequestRepository;
    private final TechSalesHandoverDocumentRepository handoverDocumentRepository;
    private final TechAgileAiService agileAiService;

    public record HandoverDocumentDownload(String fileName, String contentType, byte[] bytes) {}
    private final TechProjectService techProjectService;
    private final CrossDeptHandoffService handoffService;
    private final FinanceAccess financeAccess;
    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    // ═══════════════════════════════════════════════════════════════════════════
    // MODULE S1: PRE-SALES CAPACITY ADVISOR & TECH INBOX SUMMARY
    // ═══════════════════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public PreSalesCapacityResponse getPreSalesCapacity(Long quotationId, Long actorId) {
        User actor = requireUser(actorId);
        if (!isTechManager(actor) && actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Chỉ Quản lý Phòng Công nghệ, CEO hoặc Admin mới xem được cố vấn công suất Pre-Sales.");
        }

        String oppTitle = null;
        LocalDate validUntil = null;
        if (quotationId != null) {
            var qRows = jdbc.queryForList(
                    "SELECT opportunity_title, valid_until FROM sales_quotations WHERE id = ?", quotationId);
            if (!qRows.isEmpty()) {
                oppTitle = str(qRows.get(0).get("opportunity_title"));
                validUntil = toLocalDate(qRows.get(0).get("valid_until"));
            }
        }

        Long techDeptId = isTechManager(actor) && actor.getDepartmentId() != null
                ? actor.getDepartmentId()
                : handoffService.findTechDepartmentId();
        List<User> techEngineers = techDeptId == null ? List.of() : userRepository.findByDepartmentId(techDeptId).stream()
                .filter(u -> Boolean.TRUE.equals(u.getActive()))
                .filter(u -> u.getRole() == Role.NHAN_VIEN || u.getRole() == Role.TRUONG_PHONG)
                .sorted(Comparator.comparing(User::getHoTen, Comparator.nullsLast(String::compareTo)))
                .toList();

        List<Long> engIds = techEngineers.stream().map(User::getId).toList();
        Map<Long, List<UserTechSkill>> skillsByUser = engIds.isEmpty() ? Map.of()
                : userTechSkillRepository.findByUserIdIn(engIds).stream()
                        .collect(Collectors.groupingBy(UserTechSkill::getUserId));

        double totalAllocPercent = 0.0;
        List<AvailableEngineerDto> available = new ArrayList<>();
        for (User u : techEngineers) {
            Integer allocObj = memberRepository.getTotalActiveAllocationByUserId(u.getId());
            int alloc = allocObj != null ? allocObj : 0;
            totalAllocPercent += Math.min(alloc, 100);
            int remaining = Math.max(0, 100 - alloc);
            if (remaining > 0) {
                List<String> topSkills = skillsByUser.getOrDefault(u.getId(), List.of()).stream()
                        .sorted(Comparator.comparingInt((UserTechSkill s) -> s.getProficiencyLevel() != null ? s.getProficiencyLevel().ordinal() : 0).reversed())
                        .limit(4)
                        .map(s -> s.getSkill().getSkillName() + (s.getProficiencyLevel() != null ? " (" + s.getProficiencyLevel().name() + ")" : ""))
                        .toList();
                available.add(AvailableEngineerDto.builder()
                        .userId(u.getId())
                        .maNhanVien(u.getMaNhanVien())
                        .hoTen(u.getHoTen())
                        .chucVu(u.getChucVu())
                        .currentAllocationPercent(alloc)
                        .remainingPercent(remaining)
                        .availableManDaysPerMonth(round1((remaining / 100.0) * STANDARD_MAN_DAYS_PER_MONTH))
                        .topSkills(topSkills)
                        .build());
            }
        }
        available.sort(Comparator.comparingInt(AvailableEngineerDto::getRemainingPercent).reversed());

        double totalFte = techEngineers.size();
        double allocatedFte = round2(totalAllocPercent / 100.0);
        double availableFte = round2(Math.max(0.0, totalFte - allocatedFte));
        int pendingTechReviews = queryCount("SELECT COUNT(*) FROM sales_quotations WHERE status = 'PENDING_TECHNICAL'");

        return PreSalesCapacityResponse.builder()
                .quotationId(quotationId)
                .opportunityTitle(oppTitle)
                .validUntil(validUntil)
                .totalActiveEngineers(techEngineers.size())
                .totalFte(totalFte)
                .allocatedFte(allocatedFte)
                .availableFte(availableFte)
                .availableManDaysPerMonth(round1(availableFte * STANDARD_MAN_DAYS_PER_MONTH))
                .pendingTechnicalReviewsCount(pendingTechReviews)
                .availableEngineers(available)
                .build();
    }

    @Transactional(readOnly = true)
    public TechSalesInboxSummaryResponse getTechInboxSummary(Long actorId) {
        User actor = requireUser(actorId);
        Long techDeptId = isTechManager(actor) && actor.getDepartmentId() != null
                ? actor.getDepartmentId()
                : handoffService.findTechDepartmentId();
        long pendingReviews = techDeptId == null ? 0
                : queryCount("SELECT COUNT(*) FROM sales_quotations WHERE status = 'PENDING_TECHNICAL' AND technical_department_id = ?", techDeptId);
        long pendingHandovers = techDeptId == null ? 0
                : queryCount("SELECT COUNT(*) FROM sales_handovers WHERE status = 'PENDING' AND recipient_department_id = ?", techDeptId);
        long readyWithoutProject = techDeptId == null ? 0
                : queryCount("""
                        SELECT COUNT(*) FROM sales_handovers h
                        LEFT JOIN tech_projects p ON p.sales_contract_id = h.contract_id
                        WHERE h.status = 'ACCEPTED' AND h.recipient_department_id = ? AND p.id IS NULL
                        """, techDeptId);
        long pendingTechCr = changeRequestRepository.findByStatusInOrderByCreatedAtDesc(List.of("PENDING_TECH_ESTIMATE")).size();
        long approvedCrAwaitingSprint = changeRequestRepository.findByStatusInOrderByCreatedAtDesc(
                List.of("CLIENT_APPROVED", "READY_FOR_SPRINT")).size();
        long sprintsAwaitingSales = sprintRepository.findByStatusInOrderByUpdatedAtDesc(
                List.of("HANDED_OVER_TO_SALES", "SUBMITTED_TO_CLIENT")).size();

        return TechSalesInboxSummaryResponse.builder()
                .pendingTechnicalReviewsCount(pendingReviews)
                .pendingHandoversCount(pendingHandovers)
                .acceptedHandoversWithoutProjectCount(readyWithoutProject)
                .pendingTechEstimateCrCount(pendingTechCr)
                .approvedCrAwaitingSprintCount(approvedCrAwaitingSprint)
                .sprintsAwaitingSalesAcceptanceCount(sprintsAwaitingSales)
                .build();
    }

    @Transactional(readOnly = true)
    public List<TechnicalReviewHistoryDto> listTechnicalReviewHistory(Long actorId) {
        User actor = requireUser(actorId);
        if (!isTechManager(actor) && actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Chỉ Quản lý Phòng Công nghệ, CEO hoặc Admin mới xem được lịch sử thẩm định kỹ thuật.");
        }
        Long techDeptId = isTechManager(actor) ? actor.getDepartmentId() : handoffService.findTechDepartmentId();
        List<Map<String, Object>> rows;
        if (techDeptId != null) {
            rows = jdbc.queryForList("""
                    SELECT r.id, r.quotation_id, r.approved, r.effort_days, r.feasibility, r.delivery_plan,
                           r.resource_needs, r.requires_executive, r.created_at,
                           q.revision, q.opportunity_title, q.status AS quotation_status, q.valid_until,
                           u.ho_ten AS reviewer_name
                    FROM sales_technical_reviews r
                    JOIN sales_quotations q ON q.id = r.quotation_id
                    JOIN users u ON u.id = r.reviewed_by
                    WHERE q.technical_department_id = ?
                    ORDER BY r.created_at DESC, r.id DESC
                    """, techDeptId);
        } else {
            rows = jdbc.queryForList("""
                    SELECT r.id, r.quotation_id, r.approved, r.effort_days, r.feasibility, r.delivery_plan,
                           r.resource_needs, r.requires_executive, r.created_at,
                           q.revision, q.opportunity_title, q.status AS quotation_status, q.valid_until,
                           u.ho_ten AS reviewer_name
                    FROM sales_technical_reviews r
                    JOIN sales_quotations q ON q.id = r.quotation_id
                    JOIN users u ON u.id = r.reviewed_by
                    ORDER BY r.created_at DESC, r.id DESC
                    """);
        }
        if (rows.isEmpty()) return List.of();

        List<TechnicalReviewHistoryDto> out = new ArrayList<>();
        for (var r : rows) {
            Long qId = toLong(r.get("quotation_id"));
            List<String> scopeItems = qId == null ? List.of() : jdbc.queryForList(
                    "SELECT description, quantity, unit FROM sales_quotation_lines WHERE quotation_id = ? ORDER BY id", qId
            ).stream().map(l -> str(l.get("description")) + " · " + l.get("quantity") + " " + str(l.get("unit"))).toList();

            Object approvedObj = r.get("approved");
            boolean approved = Boolean.TRUE.equals(approvedObj) || (approvedObj instanceof Number n && n.intValue() != 0);
            Object execObj = r.get("requires_executive");
            boolean reqExec = Boolean.TRUE.equals(execObj) || (execObj instanceof Number n && n.intValue() != 0);

            LocalDateTime reviewedAt = null;
            Object ca = r.get("created_at");
            if (ca instanceof LocalDateTime ldt) reviewedAt = ldt;
            else if (ca instanceof java.sql.Timestamp ts) reviewedAt = ts.toLocalDateTime();

            out.add(TechnicalReviewHistoryDto.builder()
                    .id(toLong(r.get("id")))
                    .quotationId(qId)
                    .revision(r.get("revision") instanceof Number n ? n.intValue() : 1)
                    .opportunityTitle(str(r.get("opportunity_title")))
                    .quotationStatus(str(r.get("quotation_status")))
                    .validUntil(toLocalDate(r.get("valid_until")))
                    .approved(approved)
                    .effortDays(toDecimal(r.get("effort_days")))
                    .feasibility(str(r.get("feasibility")))
                    .deliveryPlan(str(r.get("delivery_plan")))
                    .resourceNeeds(str(r.get("resource_needs")))
                    .requiresExecutive(reqExec)
                    .reviewerName(str(r.get("reviewer_name")))
                    .reviewedAt(reviewedAt)
                    .scopeItems(scopeItems)
                    .build());
        }
        return out;
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // MODULE S2 + AI #1: CONTRACT HANDOVER -> SPRINT & MILESTONE PROVISIONING
    // ═══════════════════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public List<HandoverReadyForProjectResponse> listHandoversReadyForProject(Long actorId) {
        User actor = requireUser(actorId);
        if (!isTechManager(actor) && !isSalesMember(actor) && !isFinanceMember(actor)
                && actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Bạn không có quyền xem danh sách hợp đồng bàn giao sang Công nghệ.");
        }

        boolean showContractValue = canViewContractValue(actor);
        var rows = jdbc.queryForList("""
                SELECT h.id AS handover_id, h.contract_id, h.recipient_department_id, d.ten_phong AS recipient_dept_name,
                       k.contract_number, k.signed_date, k.end_date, k.scope, k.milestones, k.payment_terms,
                       k.implementation_notes, q.total_amount, o.title AS opportunity_title, o.requirements AS opportunity_requirements,
                       c.name AS customer_name, u.ho_ten AS sales_owner_name,
                       (SELECT r.effort_days FROM sales_technical_reviews r WHERE r.quotation_id = q.id AND r.approved = TRUE ORDER BY r.id DESC LIMIT 1) AS est_effort_days,
                       p.id AS linked_project_id, p.project_code AS linked_project_code, p.project_name AS linked_project_name
                FROM sales_handovers h
                JOIN departments d ON d.id = h.recipient_department_id
                JOIN sales_contracts k ON k.id = h.contract_id
                JOIN sales_quotations q ON q.id = k.quotation_id
                JOIN sales_opportunities o ON o.id = q.opportunity_id
                JOIN sales_customers c ON c.id = o.customer_id
                JOIN users u ON u.id = c.owner_id
                LEFT JOIN tech_projects p ON p.sales_contract_id = k.id
                WHERE h.status = 'ACCEPTED' AND k.status = 'CONFIRMED'
                ORDER BY p.id IS NOT NULL ASC, h.id DESC
                """);

        List<Long> handoverIds = rows.stream()
                .filter(r -> "TECHNICAL".equals(SalesAccess.kind(str(r.get("recipient_dept_name")))))
                .map(r -> toLong(r.get("handover_id")))
                .filter(Objects::nonNull)
                .toList();
        Map<Long, List<HandoverDocumentDto>> docsByHandover = loadHandoverDocsBatch(handoverIds);

        List<HandoverReadyForProjectResponse> out = new ArrayList<>();
        for (var r : rows) {
            if (!"TECHNICAL".equals(SalesAccess.kind(str(r.get("recipient_dept_name"))))) continue;
            Long hId = toLong(r.get("handover_id"));
            out.add(HandoverReadyForProjectResponse.builder()
                    .handoverId(hId)
                    .contractId(toLong(r.get("contract_id")))
                    .contractNumber(str(r.get("contract_number")))
                    .customerName(str(r.get("customer_name")))
                    .opportunityTitle(str(r.get("opportunity_title")))
                    .opportunityRequirements(str(r.get("opportunity_requirements")))
                    .signedDate(toLocalDate(r.get("signed_date")))
                    .endDate(toLocalDate(r.get("end_date")))
                    .scope(str(r.get("scope")))
                    .milestonesText(str(r.get("milestones")))
                    .paymentTerms(str(r.get("payment_terms")))
                    .implementationNotes(str(r.get("implementation_notes")))
                    .estimatedEffortDays(toDecimal(r.get("est_effort_days")))
                    .contractValue(showContractValue ? toDecimal(r.get("total_amount")) : null)
                    .contractValueVisible(showContractValue)
                    .salesOwnerName(str(r.get("sales_owner_name")))
                    .linkedProjectId(toLong(r.get("linked_project_id")))
                    .linkedProjectCode(str(r.get("linked_project_code")))
                    .linkedProjectName(str(r.get("linked_project_name")))
                    .documents(docsByHandover.getOrDefault(hId, List.of()))
                    .build());
        }
        return out;
    }

    // ─── TÀI LIỆU PHẠM VI / BRD (KINH DOANH) & SRS / KỸ THUẬT (CÔNG NGHỆ) ────

    @Transactional(readOnly = true)
    public List<HandoverDocumentDto> listHandoverDocuments(Long handoverId, Long actorId) {
        User actor = requireUser(actorId);
        if (!isTechMember(actor) && !isSalesMember(actor) && !isFinanceMember(actor)
                && actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Bạn không có quyền xem tài liệu bàn giao dự án này.");
        }
        loadHandoverCore(handoverId);
        List<TechSalesHandoverDocument> docs = handoverDocumentRepository.findByHandoverIdOrderByCreatedAtAsc(handoverId);
        return mapHandoverDocs(docs);
    }

    @Transactional
    public HandoverDocumentDto uploadHandoverDocument(
            Long handoverId, MultipartFile file, String docCategory, String note, Long actorId) {
        User actor = requireUser(actorId);
        boolean canUploadAsSales = isSalesMember(actor) || actor.getRole() == Role.CEO;
        boolean canUploadAsTech = isTechManager(actor) || actor.getRole() == Role.ADMIN;
        if (!canUploadAsSales && !canUploadAsTech) {
            throw AppException.forbidden("Chỉ Phòng Kinh doanh (đính kèm Phụ lục Phạm vi/BRD) hoặc Quản lý Phòng Công nghệ (đính kèm SRS/Đặc tả kỹ thuật) mới được tải lên tài liệu bàn giao.");
        }
        if (file == null || file.isEmpty()) {
            throw AppException.badRequest("Vui lòng chọn tệp tài liệu hợp lệ (.pdf, .docx, .txt, .md).");
        }
        Map<String, Object> h = loadHandoverCore(handoverId);
        Long contractId = toLong(h.get("contract_id"));

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (Exception e) {
            throw AppException.badRequest("Không thể đọc dữ liệu tệp tải lên.");
        }
        TechSalesDocumentExtractor.ExtractionResult extracted =
                TechSalesDocumentExtractor.extract(file.getOriginalFilename(), bytes);

        String originDept = canUploadAsTech && !canUploadAsSales ? "TECHNICAL"
                : (isTechMember(actor) ? "TECHNICAL" : "SALES");
        String category = normalizeDocCategory(docCategory, originDept);
        String cleanNote = (note != null && !note.isBlank()) ? note.trim() : null;
        if (cleanNote != null && cleanNote.length() > 480) cleanNote = cleanNote.substring(0, 480);

        TechSalesHandoverDocument saved = handoverDocumentRepository.save(TechSalesHandoverDocument.builder()
                .handoverId(handoverId)
                .contractId(contractId)
                .originDept(originDept)
                .docCategory(category)
                .fileName(extracted.fileName())
                .contentType(file.getContentType() != null ? file.getContentType() : "application/octet-stream")
                .fileSizeBytes((long) bytes.length)
                .fileBytes(bytes)
                .extractedText(extracted.extractedText())
                .extractedCharCount(extracted.charCount())
                .scannedPdf(extracted.scannedPdf())
                .note(cleanNote)
                .uploadedBy(actorId)
                .build());

        return mapHandoverDocs(List.of(saved)).get(0);
    }

    @Transactional
    public void deleteHandoverDocument(Long handoverId, Long docId, Long actorId) {
        User actor = requireUser(actorId);
        TechSalesHandoverDocument doc = handoverDocumentRepository.findById(docId)
                .filter(d -> Objects.equals(d.getHandoverId(), handoverId))
                .orElseThrow(() -> AppException.notFound("Không tìm thấy tài liệu bàn giao ID: " + docId));
        boolean isOwner = Objects.equals(doc.getUploadedBy(), actorId);
        boolean isTechMgr = isTechManager(actor) && "TECHNICAL".equals(doc.getOriginDept());
        boolean isSalesMgr = isSalesMember(actor) && (actor.getRole() == Role.TRUONG_PHONG || actor.getRole() == Role.GIAM_DOC_PHONG_BAN) && "SALES".equals(doc.getOriginDept());
        if (!isOwner && !isTechMgr && !isSalesMgr && actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Bạn không có quyền xóa tài liệu này.");
        }
        handoverDocumentRepository.delete(doc);
    }

    @Transactional(readOnly = true)
    public HandoverDocumentDownload downloadHandoverDocument(Long handoverId, Long docId, Long actorId) {
        User actor = requireUser(actorId);
        if (!isTechMember(actor) && !isSalesMember(actor) && !isFinanceMember(actor)
                && actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Bạn không có quyền tải tài liệu bàn giao này.");
        }
        TechSalesHandoverDocument doc = handoverDocumentRepository.findById(docId)
                .filter(d -> Objects.equals(d.getHandoverId(), handoverId))
                .orElseThrow(() -> AppException.notFound("Không tìm thấy tài liệu bàn giao ID: " + docId));
        return new HandoverDocumentDownload(
                doc.getFileName(),
                doc.getContentType() != null ? doc.getContentType() : "application/octet-stream",
                doc.getFileBytes()
        );
    }

    @Transactional(readOnly = true)
    public AiSprintPlanResponse aiPlanSprintsForHandover(Long handoverId, AiPlanSprintsRequest req, Long actorId) {
        User actor = requireUser(actorId);
        if (!isTechManager(actor) && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Chỉ Trưởng phòng hoặc Giám đốc Phòng Công nghệ mới có quyền dùng AI lập kế hoạch dự án từ Hợp đồng.");
        }
        Map<String, Object> h = loadAcceptedTechHandover(handoverId);
        LocalDate start = (req != null && req.getStartDate() != null)
                ? req.getStartDate()
                : LocalDate.now(VN_ZONE);
        LocalDate contractEnd = toLocalDate(h.get("end_date"));
        LocalDate end = (contractEnd != null && contractEnd.isAfter(start))
                ? contractEnd : start.plusWeeks(4);
        int durationW = (req != null && req.getSprintDurationWeeks() != null) ? req.getSprintDurationWeeks() : 2;
        String extra = req != null ? req.getExtraGuidance() : null;
        String projectDesc = (req != null && req.getProjectDescription() != null && !req.getProjectDescription().isBlank())
                ? req.getProjectDescription().trim()
                : str(h.get("opportunity_requirements"));

        List<TechSalesHandoverDocument> docs = handoverDocumentRepository != null
                ? handoverDocumentRepository.findByHandoverIdOrderByCreatedAtAsc(handoverId)
                : List.of();
        StringBuilder docsContext = new StringBuilder();
        int docsUsed = 0;
        int totalChars = 0;
        for (TechSalesHandoverDocument doc : docs) {
            String txt = doc.getExtractedText();
            if (txt == null || txt.isBlank()) continue;
            if (docsContext.length() >= 12_000) break;
            String sourceLabel = "SALES".equals(doc.getOriginDept())
                    ? "Phụ lục Phạm vi / BRD từ Phòng Kinh doanh"
                    : "Tài liệu kỹ thuật / SRS từ Phòng Công nghệ";
            String header = "\n--- [" + sourceLabel + " | " + doc.getFileName() + "] ---\n";
            int remain = Math.max(0, 12_000 - docsContext.length() - header.length());
            if (remain <= 0) break;
            String chunk = txt.length() > remain ? txt.substring(0, remain) : txt;
            docsContext.append(header).append(chunk).append('\n');
            docsUsed++;
            totalChars += chunk.length();
        }

        return agileAiService.planSprintsFromContract(
                handoverId,
                toLong(h.get("contract_id")),
                str(h.get("contract_number")),
                str(h.get("customer_name")),
                str(h.get("opportunity_title")),
                str(h.get("scope")),
                str(h.get("milestones")),
                str(h.get("payment_terms")),
                str(h.get("implementation_notes")),
                projectDesc,
                docsContext.toString(),
                docsUsed,
                totalChars,
                start,
                end,
                toDecimal(h.get("est_effort_days")),
                durationW,
                extra
        );
    }

    @Transactional
    public TechProjectResponse provisionProjectFromHandover(Long handoverId, ProvisionProjectRequest req, Long actorId) {
        User actor = requireUser(actorId);
        if (!isTechManager(actor) && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Chỉ Trưởng phòng hoặc Giám đốc Phòng Công nghệ mới có quyền khởi tạo Dự án từ Hợp đồng bàn giao.");
        }
        Map<String, Object> h = loadAcceptedTechHandover(handoverId);
        Long contractId = toLong(h.get("contract_id"));
        if (projectRepository.existsBySalesContractId(contractId)) {
            throw AppException.conflict("Hợp đồng này đã được khởi tạo Dự án Công nghệ rồi! Không cho phép tạo trùng.");
        }

        String code = (req != null && req.getProjectCode() != null && !req.getProjectCode().isBlank())
                ? req.getProjectCode().trim().toUpperCase(Locale.ROOT)
                : ("PRJ-" + str(h.get("contract_number")).toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9-]", ""));
        if (code.length() > 50) code = code.substring(0, 50);
        if (projectRepository.existsByProjectCode(code)) {
            throw AppException.conflict("Mã dự án '" + code + "' đã tồn tại! Vui lòng đặt mã dự án khác.");
        }

        String name = (req != null && req.getProjectName() != null && !req.getProjectName().isBlank())
                ? req.getProjectName().trim()
                : str(h.get("opportunity_title"));
        LocalDate start = (req != null && req.getStartDate() != null) ? req.getStartDate() : LocalDate.now(VN_ZONE);
        LocalDate contractEnd = toLocalDate(h.get("end_date"));
        LocalDate end = (req != null && req.getEndDate() != null) ? req.getEndDate()
                : (contractEnd != null && contractEnd.isAfter(start) ? contractEnd : start.plusMonths(1));
        if (!end.isAfter(start)) {
            throw AppException.badRequest("Ngày kết thúc dự kiến phải sau ngày bắt đầu ít nhất 1 ngày.");
        }

        List<SprintDraftDto> sprintDrafts = (req != null && req.getSprints() != null) ? req.getSprints() : List.of();
        validateSprintDraftsModelB(sprintDrafts);

        BigDecimal contractValue = toDecimal(h.get("total_amount"));
        BigDecimal estEffort = (req != null && req.getEstimatedEffortDays() != null)
                ? req.getEstimatedEffortDays()
                : toDecimal(h.get("est_effort_days"));
        if (estEffort == null && !sprintDrafts.isEmpty()) {
            estEffort = sprintDrafts.stream()
                    .map(s -> s.getPlannedEffortDays() != null ? s.getPlannedEffortDays() : BigDecimal.TEN)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }

        String stackJson = serializeJson(req != null && req.getTechStack() != null ? req.getTechStack() : List.of());
        String desc = (req != null && req.getDescription() != null && !req.getDescription().isBlank())
                ? req.getDescription().trim()
                : ("Hợp đồng " + str(h.get("contract_number")) + " — " + str(h.get("customer_name")) + "\n\n" + str(h.get("scope")));

        TechProject project = TechProject.builder()
                .projectCode(code)
                .projectName(name)
                .projectType(ProjectType.CLIENT)
                .status(ProjectStatus.PLANNING)
                .techStack(stackJson)
                .startDate(start)
                .endDate(end)
                .description(desc)
                .budgetAmount(req != null ? req.getBudgetAmount() : null)
                .salesContractId(contractId)
                .salesHandoverId(handoverId)
                .clientName(str(h.get("customer_name")))
                .contractValue(contractValue)
                .estimatedEffortDays(estEffort)
                .createdBy(actorId)
                .build();
        TechProject savedProject = projectRepository.save(project);

        // Lưu toàn bộ Sprints (CORE) + Milestones bên trong từng Sprint (Mô hình B)
        boolean isAi = req != null && Boolean.TRUE.equals(req.getAiGenerated());
        int seq = 1;
        for (SprintDraftDto sd : sprintDrafts) {
            LocalDate spStart = sd.getStartDate() != null ? sd.getStartDate() : start;
            LocalDate spEnd = (sd.getEndDate() != null && !sd.getEndDate().isBefore(spStart)) ? sd.getEndDate() : end;
            BigDecimal spEffort = (sd.getPlannedEffortDays() != null && sd.getPlannedEffortDays().compareTo(BigDecimal.ZERO) > 0)
                    ? sd.getPlannedEffortDays() : BigDecimal.TEN;
            TechProjectSprint sprint = sprintRepository.save(TechProjectSprint.builder()
                    .projectId(savedProject.getId())
                    .sprintNumber(seq)
                    .sprintCode("SP-" + seq)
                    .name(nonBlank(sd.getName(), "Sprint " + seq))
                    .goal(sd.getGoal())
                    .sprintType("CORE")
                    .durationWeeks(sd.getDurationWeeks() != null ? Math.max(1, Math.min(4, sd.getDurationWeeks())) : 2)
                    .startDate(spStart)
                    .endDate(spEnd)
                    .plannedEffortDays(spEffort)
                    .status(seq == 1 ? "IN_PROGRESS" : "PLANNED")
                    .requiresClientAcceptance(sd.getRequiresClientAcceptance() == null || sd.getRequiresClientAcceptance())
                    .aiGenerated(isAi)
                    .createdBy(actorId)
                    .build());

            if (sd.getMilestones() != null) {
                for (MilestoneDraftDto md : sd.getMilestones()) {
                    if (md.getTitle() == null || md.getTitle().isBlank()) continue;
                    LocalDate mDue = md.getDueDate() != null ? md.getDueDate() : spEnd;
                    milestoneRepository.save(TechProjectMilestone.builder()
                            .project(savedProject)
                            .sprintId(sprint.getId())
                            .title(md.getTitle().trim())
                            .description(md.getDescription() != null ? md.getDescription().trim() : null)
                            .dueDate(mDue)
                            .status(MilestoneStatus.NOT_STARTED)
                            .weightPercent(md.getWeightPercent() != null ? md.getWeightPercent() : 0)
                            .completionPercent(0)
                            .createdBy(actorId)
                            .build());
                }
            }
            seq++;
        }

        // Ghi sự kiện ngược sang sales_events (append-only)
        Long customerId = toLong(h.get("customer_id"));
        try {
            jdbc.update("""
                    INSERT INTO sales_events(customer_id, entity_type, entity_id, action, actor_id, details)
                    VALUES (?, 'CONTRACT', ?, 'PROJECT_PROVISIONED', ?, ?)
                    """, customerId, contractId, actorId,
                    "Phòng Công nghệ đã khởi tạo Dự án " + savedProject.getProjectCode() + " (" + sprintDrafts.size() + " Sprint Agile)");
        } catch (Exception e) {
            log.warn("[Tech-Sales] Không ghi được sales_events PROJECT_PROVISIONED: {}", e.getMessage());
        }

        // Thông báo ngược cho Sales Owner
        Long salesOwnerId = toLong(h.get("sales_owner_id"));
        if (salesOwnerId != null) {
            sendNotification(salesOwnerId, "SALES_DELIVERY_ALERT",
                    "Đã khởi tạo Dự án từ Hợp đồng " + str(h.get("contract_number")),
                    actor.getHoTen() + " đã khởi tạo Dự án " + savedProject.getProjectCode() + " (" + savedProject.getProjectName()
                            + ") với " + sprintDrafts.size() + " Sprint triển khai.",
                    "THONG_TIN", "/sales?tab=contracts");
        }

        // Thông báo Phòng Tài chính đặt ngân sách nếu chưa nhập budgetAmount
        if (savedProject.getBudgetAmount() == null) {
            financeAccess.financeDepartmentId().ifPresent(finDeptId -> {
                for (User fin : userRepository.findByDepartmentId(finDeptId)) {
                    if (Boolean.TRUE.equals(fin.getActive())
                            && (fin.getRole() == Role.TRUONG_PHONG || fin.getRole() == Role.GIAM_DOC_PHONG_BAN)) {
                        sendNotification(fin.getId(), "FINANCE_PROJECT_COST",
                                "Dự án Khách hàng mới cần cấu hình ngân sách: " + savedProject.getProjectCode(),
                                "Dự án " + savedProject.getProjectCode() + " (HĐ " + str(h.get("contract_number"))
                                        + ") vừa được khởi tạo từ Kinh doanh, cần Phòng Tài chính cấu hình ngân sách nhân công.",
                                "THONG_TIN", fin.getRole() == Role.GIAM_DOC_PHONG_BAN ? "/director/finance-tech" : "/manager/finance-tech");
                    }
                }
            });
        }

        broadcastSync("PROJECT_PROVISIONED", savedProject.getId());
        log.info("[Tech-Sales] Khởi tạo dự án {} từ HĐ {} ({} Sprints)", savedProject.getProjectCode(), str(h.get("contract_number")), sprintDrafts.size());
        return techProjectService.getProjectById(savedProject.getId());
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // MODULE S3 + AI #2: AGILE SPRINT BOARD, AI TASK DECOMPOSER & QUALITY GATE
    // ═══════════════════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public ProjectSprintBoardResponse getProjectSprintBoard(Long projectId, Long actorId) {
        User actor = requireUser(actorId);
        TechProject project = requireProject(projectId);
        boolean isMember = memberRepository.existsByProjectIdAndUserIdAndIsActiveTrue(projectId, actorId);
        if (!isMember && !isTechManager(actor) && !isSalesMember(actor) && !isFinanceMember(actor)
                && actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Bạn không có quyền xem bảng Sprint của dự án này.");
        }

        boolean isTechLead = isProjectTechLead(projectId, actorId);
        boolean canManage = isTechLead || isTechManager(actor) || actor.getRole() == Role.ADMIN;

        List<TechProjectSprint> sprints = sprintRepository.findByProjectIdOrderBySprintNumberAsc(projectId);
        List<TechProjectMilestone> allMilestones = milestoneRepository.findByProjectIdOrderByDueDateAscIdAsc(projectId);
        List<TechMilestoneTask> allTasks = taskRepository.findByProjectIdOrderByMilestoneIdAscIdAsc(projectId);
        List<TechSalesChangeRequest> projectCrs = changeRequestRepository.findByProjectIdOrderByCreatedAtDesc(projectId);
        Map<Long, String> crCodeById = projectCrs.stream()
                .collect(Collectors.toMap(TechSalesChangeRequest::getId, TechSalesChangeRequest::getCrCode, (a, b) -> a));

        Set<Long> userIds = new HashSet<>();
        sprints.forEach(s -> {
            if (s.getHandedOverBy() != null) userIds.add(s.getHandedOverBy());
            if (s.getAcceptedBy() != null) userIds.add(s.getAcceptedBy());
        });
        allTasks.forEach(t -> {
            if (t.getAssigneeId() != null) userIds.add(t.getAssigneeId());
            if (t.getReviewedBy() != null) userIds.add(t.getReviewedBy());
        });
        Map<Long, User> userMap = userIds.isEmpty() ? Map.of()
                : userRepository.findAllById(userIds).stream().collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, String> roleInProject = memberRepository.findByProjectIdAndIsActiveTrue(projectId).stream()
                .collect(Collectors.toMap(TechProjectMember::getUserId, m -> m.getProjectRole().name(), (a, b) -> a));
        Map<Long, TaskWorklogStat> worklogStats = loadTaskWorklogStats(
                allTasks.stream().map(TechMilestoneTask::getId).filter(Objects::nonNull).toList());

        Map<Long, List<TechProjectMilestone>> msBySprint = allMilestones.stream()
                .filter(m -> m.getSprintId() != null)
                .collect(Collectors.groupingBy(TechProjectMilestone::getSprintId));
        Map<Long, List<TechMilestoneTask>> tasksByMs = allTasks.stream()
                .collect(Collectors.groupingBy(TechMilestoneTask::getMilestoneId));

        List<SprintViewDto> sprintViews = new ArrayList<>();
        double weightedSum = 0.0;
        double totalEffort = 0.0;
        int coreCount = 0;
        int crCount = 0;
        int acceptedCount = 0;

        for (TechProjectSprint sp : sprints) {
            if ("CHANGE_REQUEST".equals(sp.getSprintType())) crCount++; else coreCount++;
            if ("CLIENT_ACCEPTED".equals(sp.getStatus())) acceptedCount++;

            List<TechProjectMilestone> spMs = msBySprint.getOrDefault(sp.getId(), List.of());
            List<SprintMilestoneDto> msDtos = new ArrayList<>();
            int spTotalTasks = 0, spDoneTasks = 0, spInReviewTasks = 0;
            int spTotalWeight = 0;

            for (TechProjectMilestone m : spMs) {
                spTotalWeight += m.getWeightPercent() != null ? m.getWeightPercent() : 0;
                List<TechMilestoneTask> mTasks = tasksByMs.getOrDefault(m.getId(), List.of());
                int mDone = (int) mTasks.stream().filter(t -> "DONE".equals(t.getStatus())).count();
                int mReview = (int) mTasks.stream().filter(t -> "IN_REVIEW".equals(t.getStatus())).count();
                spTotalTasks += mTasks.size();
                spDoneTasks += mDone;
                spInReviewTasks += mReview;

                List<MilestoneTaskDto> taskDtos = mTasks.stream().map(t -> mapTaskDto(t, userMap, roleInProject, worklogStats)).toList();
                msDtos.add(SprintMilestoneDto.builder()
                        .id(m.getId())
                        .sprintId(sp.getId())
                        .title(m.getTitle())
                        .description(m.getDescription())
                        .dueDate(m.getDueDate())
                        .status(m.getStatus().name())
                        .weightPercent(m.getWeightPercent())
                        .completionPercent(m.getCompletionPercent())
                        .dodTotalCount(dodItemRepository.countByMilestoneId(m.getId()))
                        .dodCompletedCount(dodItemRepository.countByMilestoneIdAndIsCompletedTrue(m.getId()))
                        .dodPendingRequiredCount(dodItemRepository.countByMilestoneIdAndIsRequiredTrueAndIsCompletedFalse(m.getId()))
                        .totalTasksCount(mTasks.size())
                        .doneTasksCount(mDone)
                        .inReviewTasksCount(mReview)
                        .tasks(taskDtos)
                        .build());
            }

            int spProgress = computeSingleSprintProgress(sp, spMs);
            double effort = sp.getPlannedEffortDays() != null && sp.getPlannedEffortDays().doubleValue() > 0
                    ? sp.getPlannedEffortDays().doubleValue() : 10.0;
            weightedSum += spProgress * effort;
            totalEffort += effort;

            sprintViews.add(SprintViewDto.builder()
                    .id(sp.getId())
                    .projectId(projectId)
                    .sprintNumber(sp.getSprintNumber())
                    .sprintCode(sp.getSprintCode())
                    .name(sp.getName())
                    .goal(sp.getGoal())
                    .sprintType(sp.getSprintType())
                    .sourceChangeRequestId(sp.getSourceChangeRequestId())
                    .sourceChangeRequestCode(sp.getSourceChangeRequestId() != null ? crCodeById.get(sp.getSourceChangeRequestId()) : null)
                    .durationWeeks(sp.getDurationWeeks())
                    .startDate(sp.getStartDate())
                    .endDate(sp.getEndDate())
                    .plannedEffortDays(sp.getPlannedEffortDays())
                    .status(sp.getStatus())
                    .requiresClientAcceptance(Boolean.TRUE.equals(sp.getRequiresClientAcceptance()))
                    .aiGenerated(Boolean.TRUE.equals(sp.getAiGenerated()))
                    .progressPercent(spProgress)
                    .totalWeightPercent(spTotalWeight)
                    .totalTasksCount(spTotalTasks)
                    .doneTasksCount(spDoneTasks)
                    .inReviewTasksCount(spInReviewTasks)
                    .handoverNote(sp.getHandoverNote())
                    .demoUrl(sp.getDemoUrl())
                    .handedOverByName(sp.getHandedOverBy() != null && userMap.containsKey(sp.getHandedOverBy()) ? userMap.get(sp.getHandedOverBy()).getHoTen() : null)
                    .handedOverAt(sp.getHandedOverAt())
                    .salesAcceptanceNote(sp.getSalesAcceptanceNote())
                    .clientAcceptanceEvidence(sp.getClientAcceptanceEvidence())
                    .acceptedByName(sp.getAcceptedBy() != null && userMap.containsKey(sp.getAcceptedBy()) ? userMap.get(sp.getAcceptedBy()).getHoTen() : null)
                    .acceptedAt(sp.getAcceptedAt())
                    .reworkCount(sp.getReworkCount())
                    .milestones(msDtos)
                    .build());
        }

        int overallProgress = totalEffort > 0
                ? (int) Math.round(weightedSum / totalEffort)
                : Optional.ofNullable(TechMilestoneService.calculateActualProgressPercent(allMilestones)).orElse(0);

        return ProjectSprintBoardResponse.builder()
                .projectId(projectId)
                .projectCode(project.getProjectCode())
                .projectName(project.getProjectName())
                .salesContractId(project.getSalesContractId())
                .canManageAgile(canManage)
                .projectTechLead(isTechLead)
                .overallProgressPercent(overallProgress)
                .coreSprintsCount(coreCount)
                .crSprintsCount(crCount)
                .acceptedSprintsCount(acceptedCount)
                .sprints(sprintViews)
                .build();
    }

    @Transactional
    public SprintViewDto createManualSprint(Long projectId, CreateManualSprintRequest req, Long actorId) {
        User actor = requireUser(actorId);
        TechProject project = requireProject(projectId);
        requireCanManageAgile(projectId, actor);

        if (req == null || req.getName() == null || req.getName().isBlank()) {
            throw AppException.badRequest("Vui lòng nhập tên Sprint.");
        }
        LocalDate start = req.getStartDate() != null ? req.getStartDate() : LocalDate.now(VN_ZONE);
        int durW = req.getDurationWeeks() != null ? Math.max(1, Math.min(4, req.getDurationWeeks())) : 2;
        LocalDate end = req.getEndDate() != null ? req.getEndDate() : start.plusDays(durW * 7L - 1);
        if (end.isBefore(start)) throw AppException.badRequest("Ngày kết thúc Sprint không được trước ngày bắt đầu.");

        if (req.getMilestones() != null && !req.getMilestones().isEmpty()) {
            int sumW = req.getMilestones().stream().mapToInt(m -> m.getWeightPercent() != null ? m.getWeightPercent() : 0).sum();
            if (sumW > 100) {
                throw AppException.badRequest("Tổng trọng số các mốc trong 1 Sprint không được vượt quá 100% (hiện đang là " + sumW + "%).");
            }
        }

        List<TechProjectSprint> existing = sprintRepository.findByProjectIdOrderBySprintNumberAsc(projectId);
        int nextNum = existing.isEmpty() ? 1 : existing.get(existing.size() - 1).getSprintNumber() + 1;
        String type = "CHANGE_REQUEST".equalsIgnoreCase(req.getSprintType()) ? "CHANGE_REQUEST" : "CORE";
        BigDecimal effort = (req.getPlannedEffortDays() != null && req.getPlannedEffortDays().compareTo(BigDecimal.ZERO) > 0)
                ? req.getPlannedEffortDays() : BigDecimal.valueOf(durW * 5L);

        TechProjectSprint saved = sprintRepository.save(TechProjectSprint.builder()
                .projectId(projectId)
                .sprintNumber(nextNum)
                .sprintCode(("CHANGE_REQUEST".equals(type) ? "CR-SP-" : "SP-") + nextNum)
                .name(req.getName().trim())
                .goal(req.getGoal() != null ? req.getGoal().trim() : null)
                .sprintType(type)
                .durationWeeks(durW)
                .startDate(start)
                .endDate(end)
                .plannedEffortDays(effort)
                .status("PLANNED")
                .requiresClientAcceptance(req.getRequiresClientAcceptance() == null || req.getRequiresClientAcceptance())
                .aiGenerated(false)
                .createdBy(actorId)
                .build());

        if (req.getMilestones() != null) {
            for (MilestoneDraftDto md : req.getMilestones()) {
                if (md.getTitle() == null || md.getTitle().isBlank()) continue;
                milestoneRepository.save(TechProjectMilestone.builder()
                        .project(project)
                        .sprintId(saved.getId())
                        .title(md.getTitle().trim())
                        .description(md.getDescription() != null ? md.getDescription().trim() : null)
                        .dueDate(md.getDueDate() != null ? md.getDueDate() : end)
                        .status(MilestoneStatus.NOT_STARTED)
                        .weightPercent(md.getWeightPercent() != null ? md.getWeightPercent() : 0)
                        .completionPercent(0)
                        .createdBy(actorId)
                        .build());
            }
        }

        broadcastSync("SPRINT_CREATED", projectId);
        return getProjectSprintBoard(projectId, actorId).getSprints().stream()
                .filter(s -> s.getId().equals(saved.getId()))
                .findFirst().orElse(null);
    }

    private void requireSprintEditable(TechProjectSprint sprint, String actionLabel) {
        if (sprint == null) return;
        String st = sprint.getStatus();
        if (st == null || st.isBlank()) return;
        if ("CLIENT_ACCEPTED".equals(st)) {
            throw AppException.conflict("Sprint " + sprint.getSprintCode()
                    + " đang ở trạng thái 'Khách đã nghiệm thu' nên đã khóa cố định — không thể " + actionLabel + ".");
        }
        if ("HANDED_OVER_TO_SALES".equals(st) || "SUBMITTED_TO_CLIENT".equals(st)) {
            throw AppException.conflict("Sprint " + sprint.getSprintCode()
                    + " đang trong quá trình bàn giao / chờ khách hàng nghiệm thu — không thể " + actionLabel + " lúc này.");
        }
    }

    private void requireMilestoneSprintEditable(TechProjectMilestone milestone, String actionLabel) {
        if (milestone == null || milestone.getSprintId() == null) return;
        sprintRepository.findById(milestone.getSprintId())
                .ifPresent(sp -> requireSprintEditable(sp, actionLabel));
    }

    @Transactional
    public SprintViewDto updateSprint(Long sprintId, UpdateSprintRequest req, Long actorId) {
        User actor = requireUser(actorId);
        TechProjectSprint sprint = sprintRepository.findById(sprintId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Sprint ID: " + sprintId));
        TechProject project = requireProject(sprint.getProjectId());
        requireCanManageAgile(project.getId(), actor);
        requireSprintEditable(sprint, "chỉnh sửa Sprint");

        if (req == null || req.getName() == null || req.getName().isBlank()) {
            throw AppException.badRequest("Tên Sprint không được để trống.");
        }
        LocalDate start = req.getStartDate() != null ? req.getStartDate() : sprint.getStartDate();
        LocalDate end = req.getEndDate() != null ? req.getEndDate() : sprint.getEndDate();
        if (start != null && end != null && end.isBefore(start)) {
            throw AppException.badRequest("Ngày kết thúc Sprint không được trước ngày bắt đầu.");
        }
        BigDecimal effort = req.getPlannedEffortDays() != null ? req.getPlannedEffortDays() : sprint.getPlannedEffortDays();
        if (effort == null || effort.compareTo(BigDecimal.ZERO) <= 0) {
            throw AppException.badRequest("Ngày công dự toán của Sprint phải lớn hơn 0.");
        }
        int durW = req.getDurationWeeks() != null
                ? Math.max(1, Math.min(8, req.getDurationWeeks()))
                : (start != null && end != null
                        ? Math.max(1, (int) Math.ceil((ChronoUnit.DAYS.between(start, end) + 1) / 7.0))
                        : (sprint.getDurationWeeks() != null ? sprint.getDurationWeeks() : 2));

        sprint.setName(req.getName().trim());
        sprint.setGoal(req.getGoal() != null ? req.getGoal().trim() : null);
        sprint.setDurationWeeks(durW);
        if (start != null) sprint.setStartDate(start);
        if (end != null) sprint.setEndDate(end);
        sprint.setPlannedEffortDays(effort);
        if (req.getRequiresClientAcceptance() != null) {
            sprint.setRequiresClientAcceptance(req.getRequiresClientAcceptance());
        }
        sprintRepository.save(sprint);

        if (end != null && (project.getEndDate() == null || end.isAfter(project.getEndDate()))) {
            project.setEndDate(end);
            projectRepository.save(project);
        }

        broadcastSync("SPRINT_UPDATED", project.getId());
        return getProjectSprintBoard(project.getId(), actorId).getSprints().stream()
                .filter(s -> s.getId().equals(sprintId))
                .findFirst().orElse(null);
    }

    @Transactional
    public void deleteSprint(Long sprintId, Long actorId) {
        User actor = requireUser(actorId);
        TechProjectSprint sprint = sprintRepository.findById(sprintId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Sprint ID: " + sprintId));
        TechProject project = requireProject(sprint.getProjectId());
        requireCanManageAgile(project.getId(), actor);
        requireSprintEditable(sprint, "xóa Sprint");

        // Nếu có Change Request gắn vào Sprint này -> gỡ liên kết & đưa CR đích về READY_FOR_SPRINT để tạo lại
        List<TechSalesChangeRequest> projectCrs = changeRequestRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());
        if (projectCrs != null) {
            for (TechSalesChangeRequest cr : projectCrs) {
                boolean touched = false;
                if (sprintId.equals(cr.getTargetSprintId())) {
                    cr.setTargetSprintId(null);
                    if ("SCHEDULED_IN_SPRINT".equals(cr.getStatus())) {
                        cr.setStatus("READY_FOR_SPRINT");
                    }
                    touched = true;
                }
                if (sprintId.equals(cr.getSourceSprintId())) {
                    cr.setSourceSprintId(null);
                    touched = true;
                }
                if (touched) {
                    changeRequestRepository.save(cr);
                }
            }
        }

        // Xóa toàn bộ Task, DoD và Milestone thuộc Sprint này (tránh để sót Milestone mồ côi do ON DELETE SET NULL)
        // Worklog đã ghi sẽ tự giữ nguyên lịch sử giờ công & set milestone_id/task_id = NULL theo ràng buộc DB
        List<TechProjectMilestone> spMs = milestoneRepository.findBySprintIdOrderByDueDateAscIdAsc(sprintId);
        if (spMs != null && !spMs.isEmpty()) {
            for (TechProjectMilestone ms : spMs) {
                List<TechMilestoneTask> msTasks = taskRepository.findByMilestoneIdOrderByIdAsc(ms.getId());
                if (msTasks != null && !msTasks.isEmpty()) {
                    taskRepository.deleteAll(msTasks);
                }
                List<TechMilestoneDodItem> msDods = dodItemRepository.findByMilestoneIdOrderByCreatedAtAsc(ms.getId());
                if (msDods != null && !msDods.isEmpty()) {
                    dodItemRepository.deleteAll(msDods);
                }
            }
            milestoneRepository.deleteAll(spMs);
        }

        sprintRepository.delete(sprint);
        broadcastSync("SPRINT_DELETED", project.getId());
    }

    @Transactional
    public SprintViewDto createSprintMilestone(Long sprintId, SaveSprintMilestoneRequest req, Long actorId) {
        User actor = requireUser(actorId);
        TechProjectSprint sprint = sprintRepository.findById(sprintId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Sprint ID: " + sprintId));
        TechProject project = requireProject(sprint.getProjectId());
        requireCanManageAgile(project.getId(), actor);
        requireSprintEditable(sprint, "thêm Milestone");

        if (req == null || req.getTitle() == null || req.getTitle().isBlank()) {
            throw AppException.badRequest("Vui lòng nhập tên Milestone.");
        }
        int weight = req.getWeightPercent() != null ? req.getWeightPercent() : 0;
        if (weight < 0 || weight > 100) {
            throw AppException.badRequest("Trọng số Milestone phải nằm trong khoảng 0% - 100%.");
        }
        Integer curW = milestoneRepository.sumWeightPercentBySprintIdExcluding(sprintId, null);
        int otherW = curW != null ? curW : 0;
        if (otherW + weight > 100) {
            throw AppException.badRequest("Tổng trọng số Milestone trong Sprint " + sprint.getSprintCode()
                    + " không được vượt quá 100% (hiện các mốc khác chiếm " + otherW + "%, chỉ còn tối đa "
                    + Math.max(0, 100 - otherW) + "%).");
        }

        milestoneRepository.save(TechProjectMilestone.builder()
                .project(project)
                .sprintId(sprintId)
                .title(req.getTitle().trim())
                .description(req.getDescription() != null && !req.getDescription().isBlank() ? req.getDescription().trim() : null)
                .dueDate(req.getDueDate() != null ? req.getDueDate() : sprint.getEndDate())
                .status(MilestoneStatus.NOT_STARTED)
                .weightPercent(weight)
                .completionPercent(0)
                .createdBy(actorId)
                .build());

        broadcastSync("MILESTONE_CREATED", project.getId());
        return getProjectSprintBoard(project.getId(), actorId).getSprints().stream()
                .filter(s -> s.getId().equals(sprintId))
                .findFirst().orElse(null);
    }

    @Transactional
    public SprintViewDto updateSprintMilestone(Long milestoneId, SaveSprintMilestoneRequest req, Long actorId) {
        User actor = requireUser(actorId);
        TechProjectMilestone ms = milestoneRepository.findById(milestoneId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Milestone ID: " + milestoneId));
        TechProject project = ms.getProject();
        requireCanManageAgile(project.getId(), actor);
        requireMilestoneSprintEditable(ms, "chỉnh sửa Milestone");

        if (req == null || req.getTitle() == null || req.getTitle().isBlank()) {
            throw AppException.badRequest("Tên Milestone không được để trống.");
        }
        int weight = req.getWeightPercent() != null ? req.getWeightPercent() : (ms.getWeightPercent() != null ? ms.getWeightPercent() : 0);
        if (weight < 0 || weight > 100) {
            throw AppException.badRequest("Trọng số Milestone phải nằm trong khoảng 0% - 100%.");
        }
        if (ms.getSprintId() != null) {
            Integer curW = milestoneRepository.sumWeightPercentBySprintIdExcluding(ms.getSprintId(), milestoneId);
            int otherW = curW != null ? curW : 0;
            if (otherW + weight > 100) {
                throw AppException.badRequest("Tổng trọng số Milestone trong Sprint không được vượt quá 100% (các mốc khác đã chiếm "
                        + otherW + "%, chỉ còn tối đa " + Math.max(0, 100 - otherW) + "%).");
            }
        }

        ms.setTitle(req.getTitle().trim());
        ms.setDescription(req.getDescription() != null && !req.getDescription().isBlank() ? req.getDescription().trim() : null);
        if (req.getDueDate() != null) ms.setDueDate(req.getDueDate());
        ms.setWeightPercent(weight);
        milestoneRepository.save(ms);

        recalculateMilestoneAndSprintProgress(milestoneId);
        broadcastSync("MILESTONE_UPDATED", project.getId());

        Long spId = ms.getSprintId();
        return getProjectSprintBoard(project.getId(), actorId).getSprints().stream()
                .filter(s -> spId != null && s.getId().equals(spId))
                .findFirst().orElse(null);
    }

    @Transactional
    public void deleteSprintMilestone(Long milestoneId, Long actorId) {
        User actor = requireUser(actorId);
        TechProjectMilestone ms = milestoneRepository.findById(milestoneId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Milestone ID: " + milestoneId));
        TechProject project = ms.getProject();
        requireCanManageAgile(project.getId(), actor);
        requireMilestoneSprintEditable(ms, "xóa Milestone");

        List<TechMilestoneTask> msTasks = taskRepository.findByMilestoneIdOrderByIdAsc(milestoneId);
        if (msTasks != null && !msTasks.isEmpty()) {
            taskRepository.deleteAll(msTasks);
        }
        List<TechMilestoneDodItem> msDods = dodItemRepository.findByMilestoneIdOrderByCreatedAtAsc(milestoneId);
        if (msDods != null && !msDods.isEmpty()) {
            dodItemRepository.deleteAll(msDods);
        }
        milestoneRepository.delete(ms);

        broadcastSync("MILESTONE_DELETED", project.getId());
    }

    private record ProjectRichContext(
            String techStackText,
            String projectDescription,
            String contractScope,
            String documentsContext,
            int docsCount,
            int docsChars) {}

    private ProjectRichContext loadProjectRichContext(TechProject project) {
        return loadProjectRichContext(project, null);
    }

    private ProjectRichContext loadProjectRichContext(TechProject project, Long sprintId) {
        String techStackText = "";
        if (project.getTechStack() != null && !project.getTechStack().isBlank()) {
            try {
                List<String> list = objectMapper.readValue(project.getTechStack(),
                        objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
                techStackText = String.join(", ", list);
            } catch (Exception e) {
                techStackText = project.getTechStack().replace("[", "").replace("]", "").replace("\"", "").trim();
            }
        }
        String projectDesc = project.getDescription();
        String contractScope = null;
        StringBuilder docsContext = new StringBuilder();
        int docsUsed = 0;
        int totalChars = 0;

        // Ưu tiên hàng đầu: Nếu Sprint này là Sprint phát sinh (Change Request), bơm toàn văn tài liệu mô tả chi tiết CR lên trước
        if (sprintId != null && sprintRepository != null && changeRequestRepository != null) {
            try {
                var spOpt = sprintRepository.findById(sprintId);
                if (spOpt.isPresent() && spOpt.get().getSourceChangeRequestId() != null) {
                    var crOpt = changeRequestRepository.findById(spOpt.get().getSourceChangeRequestId());
                    if (crOpt.isPresent()) {
                        TechSalesChangeRequest cr = crOpt.get();
                        String crText = (cr.getReqDocExtractedText() != null && !cr.getReqDocExtractedText().isBlank())
                                ? cr.getReqDocExtractedText()
                                : cr.getDescription();
                        if (crText != null && !crText.isBlank()) {
                            String docLabel = (cr.getReqDocFileName() != null && !cr.getReqDocFileName().isBlank())
                                    ? cr.getReqDocFileName()
                                    : "Mô tả Change Request";
                            String header = "\n--- [Tài liệu Mô tả Chi tiết Change Request " + cr.getCrCode()
                                    + " (" + cr.getTitle() + ") | " + docLabel + "] ---\n";
                            String chunk = crText.length() > 6_000 ? crText.substring(0, 6_000) : crText;
                            docsContext.append(header).append(chunk).append('\n');
                            docsUsed++;
                            totalChars += chunk.length();
                        }
                    }
                }
            } catch (Exception ignored) {}
        }

        if (project.getSalesContractId() != null) {
            try {
                var rows = jdbc.queryForList("SELECT scope FROM sales_contracts WHERE id = ?", project.getSalesContractId());
                if (!rows.isEmpty()) contractScope = str(rows.get(0).get("scope"));
            } catch (Exception ignored) {}

            if (handoverDocumentRepository != null) {
                try {
                    List<Long> handoverIds = jdbc.queryForList(
                            "SELECT id FROM sales_handovers WHERE contract_id = ? ORDER BY id DESC",
                            project.getSalesContractId())
                            .stream()
                            .map(r -> toLong(r.get("id")))
                            .filter(Objects::nonNull)
                            .toList();
                    if (!handoverIds.isEmpty()) {
                        List<TechSalesHandoverDocument> docs = handoverDocumentRepository
                                .findByHandoverIdInOrderByCreatedAtAsc(handoverIds);
                        Set<String> seenFile = new HashSet<>();
                        int maxBudget = docsUsed > 0 ? 11_500 : 9_000;
                        for (TechSalesHandoverDocument doc : docs) {
                            String txt = doc.getExtractedText();
                            if (txt == null || txt.isBlank()) continue;
                            String dedupeKey = (doc.getOriginDept() + "|" + doc.getFileName()).toLowerCase(Locale.ROOT);
                            if (!seenFile.add(dedupeKey)) continue;
                            if (docsContext.length() >= maxBudget) break;
                            String sourceLabel = "SALES".equals(doc.getOriginDept())
                                    ? "Phụ lục Phạm vi / BRD từ Phòng Kinh doanh"
                                    : "Tài liệu kỹ thuật / SRS từ Phòng Công nghệ";
                            String header = "\n--- [" + sourceLabel + " | " + doc.getFileName() + "] ---\n";
                            int remain = Math.max(0, maxBudget - docsContext.length() - header.length());
                            if (remain <= 0) break;
                            String chunk = txt.length() > remain ? txt.substring(0, remain) : txt;
                            docsContext.append(header).append(chunk).append('\n');
                            docsUsed++;
                            totalChars += chunk.length();
                        }
                    }
                } catch (Exception ignored) {}
            }
        }

        return new ProjectRichContext(
                techStackText,
                projectDesc,
                contractScope != null ? contractScope : projectDesc,
                docsContext.toString(),
                docsUsed,
                totalChars);
    }

    private List<String> loadSiblingMilestoneTitles(TechProjectMilestone milestone) {
        if (milestone == null || milestone.getSprintId() == null) return List.of();
        return milestoneRepository.findBySprintIdOrderByDueDateAscIdAsc(milestone.getSprintId()).stream()
                .filter(m -> !Objects.equals(m.getId(), milestone.getId()))
                .map(m -> m.getTitle() + (m.getDescription() != null && !m.getDescription().isBlank()
                        ? " — " + m.getDescription() : ""))
                .toList();
    }

    @Transactional(readOnly = true)
    public AiSuggestTasksResponse aiSuggestTasksForMilestone(Long milestoneId, Long actorId) {
        User actor = requireUser(actorId);
        TechProjectMilestone milestone = milestoneRepository.findById(milestoneId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Milestone ID: " + milestoneId));
        TechProject project = milestone.getProject();
        requireCanManageAgile(project.getId(), actor);

        ProjectRichContext richCtx = loadProjectRichContext(project, milestone.getSprintId());

        String sprintName = "Sprint dự án " + project.getProjectCode();
        String sprintGoal = project.getProjectName();
        if (milestone.getSprintId() != null) {
            var spOpt = sprintRepository.findById(milestone.getSprintId());
            if (spOpt.isPresent()) {
                sprintName = spOpt.get().getName();
                sprintGoal = spOpt.get().getGoal() != null ? spOpt.get().getGoal() : sprintName;
            }
        }

        List<String> siblingMilestones = loadSiblingMilestoneTitles(milestone);
        List<String> existingDodLines = dodItemRepository.findByMilestoneIdOrderByCreatedAtAsc(milestoneId).stream()
                .map(d -> "- [" + (Boolean.TRUE.equals(d.getIsRequired()) ? "BẮT BUỘC" : "Khuyến nghị") + "] "
                        + d.getTitle()
                        + (d.getDescription() != null && !d.getDescription().isBlank() ? " — " + d.getDescription() : ""))
                .toList();
        List<String> existingTaskTitles = taskRepository.findByMilestoneIdOrderByIdAsc(milestoneId).stream()
                .map(TechMilestoneTask::getTitle)
                .filter(Objects::nonNull)
                .toList();

        List<TechProjectMember> members = memberRepository.findByProjectIdAndIsActiveTrue(project.getId());
        List<Long> memberUserIds = members.stream().map(TechProjectMember::getUserId).toList();
        Map<Long, User> userMap = memberUserIds.isEmpty() ? Map.of()
                : userRepository.findAllById(memberUserIds).stream().collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, List<UserTechSkill>> skillMap = memberUserIds.isEmpty() ? Map.of()
                : userTechSkillRepository.findByUserIdIn(memberUserIds).stream().collect(Collectors.groupingBy(UserTechSkill::getUserId));

        List<TechAgileAiService.MemberCandidate> candidates = new ArrayList<>();
        for (TechProjectMember m : members) {
            User u = userMap.get(m.getUserId());
            if (u == null || !Boolean.TRUE.equals(u.getActive())) continue;
            double openHours = taskRepository.findByProjectIdAndAssigneeIdAndStatusIn(
                            project.getId(), m.getUserId(), List.of("TODO", "IN_PROGRESS", "IN_REVIEW")).stream()
                    .mapToDouble(t -> t.getEstimatedHours() != null ? t.getEstimatedHours().doubleValue() : 0.0)
                    .sum();
            List<String> skillNames = skillMap.getOrDefault(m.getUserId(), List.of()).stream()
                    .sorted(Comparator.comparingInt((UserTechSkill s) -> s.getProficiencyLevel() != null ? s.getProficiencyLevel().ordinal() : 0).reversed())
                    .limit(5)
                    .map(s -> s.getSkill().getSkillName() + (s.getProficiencyLevel() != null ? "(" + s.getProficiencyLevel().name() + ")" : ""))
                    .toList();
            candidates.add(new TechAgileAiService.MemberCandidate(
                    u.getId(), u.getHoTen(), m.getProjectRole().name(),
                    m.getAllocationPercent() != null ? m.getAllocationPercent() : 0,
                    openHours, skillNames));
        }

        return agileAiService.decomposeMilestoneTasks(
                milestoneId,
                project.getProjectName(),
                richCtx.techStackText(),
                richCtx.projectDescription(),
                richCtx.contractScope(),
                richCtx.documentsContext(),
                richCtx.docsCount(),
                richCtx.docsChars(),
                sprintName,
                sprintGoal,
                milestone.getTitle(),
                milestone.getDescription(),
                milestone.getDueDate(),
                siblingMilestones,
                existingDodLines,
                existingTaskTitles,
                candidates);
    }

    @Transactional(readOnly = true)
    public AiSuggestSprintTasksResponse aiSuggestTasksForSprint(Long sprintId, boolean includeNonEmpty, Long actorId) {
        User actor = requireUser(actorId);
        TechProjectSprint sprint = sprintRepository.findById(sprintId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Sprint ID: " + sprintId));
        TechProject project = requireProject(sprint.getProjectId());
        requireCanManageAgile(project.getId(), actor);

        List<TechProjectMilestone> sprintMilestones = milestoneRepository.findBySprintIdOrderByDueDateAscIdAsc(sprintId);
        if (sprintMilestones.isEmpty()) {
            throw AppException.badRequest("Sprint này chưa có Milestone nào để AI chia Task.");
        }

        ProjectRichContext richCtx = loadProjectRichContext(project, sprintId);

        List<TechAgileAiService.SprintMilestoneInput> allInputs = new ArrayList<>();
        List<TechAgileAiService.SprintMilestoneInput> emptyInputs = new ArrayList<>();
        List<TechAgileAiService.SprintMilestoneInput> nonEmptyInputs = new ArrayList<>();

        for (TechProjectMilestone ms : sprintMilestones) {
            List<String> dodLines = dodItemRepository.findByMilestoneIdOrderByCreatedAtAsc(ms.getId()).stream()
                    .map(d -> "- [" + (Boolean.TRUE.equals(d.getIsRequired()) ? "BẮT BUỘC" : "Khuyến nghị") + "] "
                            + d.getTitle()
                            + (d.getDescription() != null && !d.getDescription().isBlank() ? " — " + d.getDescription() : ""))
                    .toList();
            List<String> existingTasks = taskRepository.findByMilestoneIdOrderByIdAsc(ms.getId()).stream()
                    .map(TechMilestoneTask::getTitle)
                    .filter(Objects::nonNull)
                    .toList();
            var input = new TechAgileAiService.SprintMilestoneInput(
                    ms.getId(), ms.getTitle(), ms.getDescription(), ms.getDueDate(),
                    ms.getWeightPercent(), dodLines, existingTasks);
            allInputs.add(input);
            if (existingTasks.isEmpty()) {
                emptyInputs.add(input);
            } else {
                nonEmptyInputs.add(input);
            }
        }

        List<TechAgileAiService.SprintMilestoneInput> targets;
        List<TechAgileAiService.SprintMilestoneInput> skipped;
        if (!includeNonEmpty && !emptyInputs.isEmpty()) {
            targets = emptyInputs;
            skipped = nonEmptyInputs;
        } else {
            targets = allInputs;
            skipped = List.of();
        }

        List<TechProjectMember> members = memberRepository.findByProjectIdAndIsActiveTrue(project.getId());
        List<Long> memberUserIds = members.stream().map(TechProjectMember::getUserId).toList();
        Map<Long, User> userMap = memberUserIds.isEmpty() ? Map.of()
                : userRepository.findAllById(memberUserIds).stream().collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, List<UserTechSkill>> skillMap = memberUserIds.isEmpty() ? Map.of()
                : userTechSkillRepository.findByUserIdIn(memberUserIds).stream().collect(Collectors.groupingBy(UserTechSkill::getUserId));

        List<TechAgileAiService.MemberCandidate> candidates = new ArrayList<>();
        for (TechProjectMember m : members) {
            User u = userMap.get(m.getUserId());
            if (u == null || !Boolean.TRUE.equals(u.getActive())) continue;
            double openHours = taskRepository.findByProjectIdAndAssigneeIdAndStatusIn(
                            project.getId(), m.getUserId(), List.of("TODO", "IN_PROGRESS", "IN_REVIEW")).stream()
                    .mapToDouble(t -> t.getEstimatedHours() != null ? t.getEstimatedHours().doubleValue() : 0.0)
                    .sum();
            List<String> skillNames = skillMap.getOrDefault(m.getUserId(), List.of()).stream()
                    .sorted(Comparator.comparingInt((UserTechSkill s) -> s.getProficiencyLevel() != null ? s.getProficiencyLevel().ordinal() : 0).reversed())
                    .limit(5)
                    .map(s -> s.getSkill().getSkillName() + (s.getProficiencyLevel() != null ? "(" + s.getProficiencyLevel().name() + ")" : ""))
                    .toList();
            candidates.add(new TechAgileAiService.MemberCandidate(
                    u.getId(), u.getHoTen(), m.getProjectRole().name(),
                    m.getAllocationPercent() != null ? m.getAllocationPercent() : 0,
                    openHours, skillNames));
        }

        return agileAiService.decomposeSprintTasks(
                sprintId,
                sprint.getSprintCode(),
                sprint.getName(),
                sprint.getGoal() != null ? sprint.getGoal() : sprint.getName(),
                sprint.getStartDate(),
                sprint.getEndDate(),
                sprint.getPlannedEffortDays(),
                project.getProjectName(),
                richCtx.techStackText(),
                richCtx.projectDescription(),
                richCtx.contractScope(),
                richCtx.documentsContext(),
                richCtx.docsCount(),
                richCtx.docsChars(),
                targets,
                skipped,
                candidates);
    }

    @Transactional
    public List<MilestoneTaskDto> bulkCreateSprintTasks(Long sprintId, BulkCreateSprintTasksRequest req, Long actorId) {
        User actor = requireUser(actorId);
        TechProjectSprint sprint = sprintRepository.findById(sprintId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Sprint ID: " + sprintId));
        TechProject project = requireProject(sprint.getProjectId());
        requireCanManageAgile(project.getId(), actor);
        requireSprintEditable(sprint, "thêm Task vào Sprint");

        if (req == null || req.getMilestones() == null || req.getMilestones().isEmpty()) {
            throw AppException.badRequest("Danh sách Milestone/Task cần lưu không được để trống.");
        }

        Map<Long, TechProjectMilestone> validMsMap = milestoneRepository.findBySprintIdOrderByDueDateAscIdAsc(sprintId)
                .stream()
                .collect(Collectors.toMap(TechProjectMilestone::getId, Function.identity()));

        List<TechMilestoneTask> createdAll = new ArrayList<>();
        Set<Long> touchedMilestones = new LinkedHashSet<>();
        Map<Long, Integer> taskCountByAssignee = new LinkedHashMap<>();

        for (MilestoneTasksBatchItem batch : req.getMilestones()) {
            if (batch == null || batch.getMilestoneId() == null || batch.getTasks() == null || batch.getTasks().isEmpty()) {
                continue;
            }
            TechProjectMilestone milestone = validMsMap.get(batch.getMilestoneId());
            if (milestone == null) {
                throw AppException.badRequest("Milestone ID " + batch.getMilestoneId() + " không thuộc Sprint " + sprint.getSprintCode() + ".");
            }
            for (CreateSingleTaskRequest item : batch.getTasks()) {
                if (item == null || item.getTitle() == null || item.getTitle().isBlank()) continue;
                BigDecimal hrs = (item.getEstimatedHours() != null && item.getEstimatedHours().compareTo(BigDecimal.ZERO) > 0)
                        ? item.getEstimatedHours() : BigDecimal.valueOf(4);
                TechMilestoneTask saved = taskRepository.save(TechMilestoneTask.builder()
                        .milestoneId(milestone.getId())
                        .projectId(project.getId())
                        .assigneeId(item.getAssigneeId())
                        .title(item.getTitle().trim())
                        .description(item.getDescription() != null ? item.getDescription().trim() : null)
                        .requiredRole(item.getRequiredRole())
                        .priority(nonBlank(item.getPriority(), "MEDIUM"))
                        .estimatedHours(hrs)
                        .dueDate(item.getDueDate() != null ? item.getDueDate() : milestone.getDueDate())
                        .status("TODO")
                        .aiGenerated(Boolean.TRUE.equals(item.getAiGenerated()))
                        .aiAssignmentReason(item.getAiAssignmentReason())
                        .createdBy(actorId)
                        .build());
                createdAll.add(saved);
                touchedMilestones.add(milestone.getId());
                if (saved.getAssigneeId() != null && !saved.getAssigneeId().equals(actorId)) {
                    taskCountByAssignee.merge(saved.getAssigneeId(), 1, Integer::sum);
                }
            }
        }

        if (createdAll.isEmpty()) {
            throw AppException.badRequest("Không có Task hợp lệ nào để lưu cho Sprint này.");
        }

        for (Long msId : touchedMilestones) {
            recalculateMilestoneAndSprintProgress(msId);
        }

        for (var entry : taskCountByAssignee.entrySet()) {
            sendNotification(entry.getKey(), "TECH_TASK_ASSIGNED",
                    "Bạn được giao " + entry.getValue() + " Task mới trong " + sprint.getSprintCode() + " (" + project.getProjectCode() + ")",
                    actor.getHoTen() + " vừa phân công " + entry.getValue() + " nhiệm vụ cho bạn trong " + sprint.getName()
                            + " của dự án " + project.getProjectName() + ".",
                    "THONG_TIN", "/employee/my-projects?tab=tasks");
        }

        broadcastSync("TASKS_CREATED", project.getId());
        return mapTasksForProject(project.getId(), createdAll);
    }

    @Transactional(readOnly = true)
    public AiSuggestDodResponse aiSuggestDodForMilestone(Long milestoneId, Long actorId) {
        User actor = requireUser(actorId);
        TechProjectMilestone milestone = milestoneRepository.findById(milestoneId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Milestone ID: " + milestoneId));
        TechProject project = milestone.getProject();
        requireCanManageAgile(project.getId(), actor);

        ProjectRichContext richCtx = loadProjectRichContext(project, milestone.getSprintId());

        String sprintName = "Sprint dự án " + project.getProjectCode();
        String sprintGoal = project.getProjectName();
        if (milestone.getSprintId() != null) {
            var spOpt = sprintRepository.findById(milestone.getSprintId());
            if (spOpt.isPresent()) {
                sprintName = spOpt.get().getName();
                sprintGoal = spOpt.get().getGoal() != null ? spOpt.get().getGoal() : sprintName;
            }
        }

        List<String> siblingMilestones = loadSiblingMilestoneTitles(milestone);
        List<String> existingDodTitles = dodItemRepository.findByMilestoneIdOrderByCreatedAtAsc(milestoneId).stream()
                .map(TechMilestoneDodItem::getTitle)
                .filter(Objects::nonNull)
                .toList();
        List<String> existingTaskTitles = taskRepository.findByMilestoneIdOrderByIdAsc(milestoneId).stream()
                .map(TechMilestoneTask::getTitle)
                .filter(Objects::nonNull)
                .toList();

        return agileAiService.suggestMilestoneDod(
                milestoneId,
                project.getProjectName(),
                richCtx.techStackText(),
                richCtx.projectDescription(),
                richCtx.contractScope(),
                richCtx.documentsContext(),
                richCtx.docsCount(),
                richCtx.docsChars(),
                sprintName,
                sprintGoal,
                milestone.getTitle(),
                milestone.getDescription(),
                siblingMilestones,
                existingDodTitles,
                existingTaskTitles);
    }

    @Transactional
    public List<TechDodItemResponse> bulkCreateMilestoneDod(Long milestoneId, BulkCreateDodRequest req, Long actorId) {
        User actor = requireUser(actorId);
        TechProjectMilestone milestone = milestoneRepository.findById(milestoneId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Milestone ID: " + milestoneId));
        TechProject project = milestone.getProject();
        requireCanManageAgile(project.getId(), actor);
        requireMilestoneSprintEditable(milestone, "cập nhật Checklist DoD");

        if (req == null || req.getItems() == null || req.getItems().isEmpty()) {
            throw AppException.badRequest("Danh sách tiêu chí DoD không được để trống.");
        }

        List<TechMilestoneDodItem> existing = dodItemRepository.findByMilestoneIdOrderByCreatedAtAsc(milestoneId);
        Set<String> seenTitles = existing.stream()
                .map(TechMilestoneDodItem::getTitle)
                .filter(Objects::nonNull)
                .map(t -> t.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toCollection(HashSet::new));

        List<TechMilestoneDodItem> toSave = new ArrayList<>();
        for (DodItemDraftRequest draft : req.getItems()) {
            if (draft == null || draft.getTitle() == null || draft.getTitle().isBlank()) continue;
            String title = draft.getTitle().trim();
            if (!seenTitles.add(title.toLowerCase(Locale.ROOT))) continue;
            String desc = (draft.getDescription() != null && !draft.getDescription().isBlank())
                    ? draft.getDescription().trim()
                    : null;
            boolean isReq = draft.getIsRequired() == null || Boolean.TRUE.equals(draft.getIsRequired());
            toSave.add(TechMilestoneDodItem.builder()
                    .milestone(milestone)
                    .title(title)
                    .description(desc)
                    .isRequired(isReq)
                    .isCompleted(false)
                    .build());
        }

        if (toSave.isEmpty()) {
            throw AppException.badRequest("Không có tiêu chí DoD hợp lệ mới nào để lưu (có thể bị trùng tiêu đề đã tồn tại).");
        }

        int totalAfter = existing.size() + toSave.size();
        long requiredAfter = existing.stream().filter(d -> Boolean.TRUE.equals(d.getIsRequired())).count()
                + toSave.stream().filter(d -> Boolean.TRUE.equals(d.getIsRequired())).count();

        if (totalAfter < 3) {
            throw AppException.badRequest("Mỗi Milestone cần có tối thiểu 3 tiêu chí DoD (hiện có tổng " + totalAfter + " tiêu chí).");
        }
        if (requiredAfter < 1) {
            throw AppException.badRequest("Mỗi Milestone phải có ít nhất 1 tiêu chí DoD bắt buộc (Hard Gate).");
        }

        dodItemRepository.saveAll(toSave);
        syncProgressAfterDodChange(project.getId(), milestoneId);

        List<TechMilestoneDodItem> allAfter = dodItemRepository.findByMilestoneIdOrderByCreatedAtAsc(milestoneId);
        Set<Long> completerIds = allAfter.stream()
                .map(TechMilestoneDodItem::getCompletedBy)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> completerNames = completerIds.isEmpty() ? Map.of()
                : userRepository.findAllById(completerIds).stream()
                        .collect(Collectors.toMap(User::getId, User::getHoTen, (a, b) -> a));

        return allAfter.stream()
                .map(item -> TechDodItemResponse.builder()
                        .id(item.getId())
                        .milestoneId(milestoneId)
                        .title(item.getTitle())
                        .description(item.getDescription())
                        .isRequired(item.getIsRequired())
                        .isCompleted(item.getIsCompleted())
                        .completedBy(item.getCompletedBy())
                        .completedByName(item.getCompletedBy() != null ? completerNames.get(item.getCompletedBy()) : null)
                        .completedAt(item.getCompletedAt())
                        .notes(item.getNotes())
                        .createdAt(item.getCreatedAt())
                        .build())
                .toList();
    }

    @Transactional
    public List<MilestoneTaskDto> bulkCreateMilestoneTasks(Long milestoneId, BulkCreateTasksRequest req, Long actorId) {
        User actor = requireUser(actorId);
        TechProjectMilestone milestone = milestoneRepository.findById(milestoneId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Milestone ID: " + milestoneId));
        TechProject project = milestone.getProject();
        requireCanManageAgile(project.getId(), actor);
        requireMilestoneSprintEditable(milestone, "thêm Task");

        if (req == null || req.getTasks() == null || req.getTasks().isEmpty()) {
            throw AppException.badRequest("Danh sách Task không được để trống.");
        }

        List<TechMilestoneTask> created = new ArrayList<>();
        Set<Long> notifiedAssignees = new HashSet<>();
        for (CreateSingleTaskRequest item : req.getTasks()) {
            if (item.getTitle() == null || item.getTitle().isBlank()) continue;
            BigDecimal hrs = (item.getEstimatedHours() != null && item.getEstimatedHours().compareTo(BigDecimal.ZERO) > 0)
                    ? item.getEstimatedHours() : BigDecimal.valueOf(4);
            TechMilestoneTask saved = taskRepository.save(TechMilestoneTask.builder()
                    .milestoneId(milestoneId)
                    .projectId(project.getId())
                    .assigneeId(item.getAssigneeId())
                    .title(item.getTitle().trim())
                    .description(item.getDescription() != null ? item.getDescription().trim() : null)
                    .requiredRole(item.getRequiredRole())
                    .priority(nonBlank(item.getPriority(), "MEDIUM"))
                    .estimatedHours(hrs)
                    .dueDate(item.getDueDate() != null ? item.getDueDate() : milestone.getDueDate())
                    .status("TODO")
                    .aiGenerated(Boolean.TRUE.equals(item.getAiGenerated()))
                    .aiAssignmentReason(item.getAiAssignmentReason())
                    .createdBy(actorId)
                    .build());
            created.add(saved);
            if (saved.getAssigneeId() != null && !saved.getAssigneeId().equals(actorId)) {
                notifiedAssignees.add(saved.getAssigneeId());
            }
        }

        if (created.isEmpty()) {
            throw AppException.badRequest("Không có Task hợp lệ nào để lưu.");
        }

        recalculateMilestoneAndSprintProgress(milestoneId);

        for (Long uid : notifiedAssignees) {
            long countForUser = created.stream().filter(t -> uid.equals(t.getAssigneeId())).count();
            sendNotification(uid, "TECH_TASK_ASSIGNED",
                    "Bạn được giao " + countForUser + " Task mới trong " + project.getProjectCode(),
                    actor.getHoTen() + " vừa phân công " + countForUser + " nhiệm vụ thuộc mốc '" + milestone.getTitle()
                            + "' của dự án " + project.getProjectName() + ".",
                    "THONG_TIN", "/employee/my-projects");
        }

        broadcastSync("TASKS_CREATED", project.getId());
        return mapTasksForProject(project.getId(), created);
    }

    @Transactional
    public MilestoneTaskDto updateTaskAssignment(Long taskId, CreateSingleTaskRequest req, Long actorId) {
        User actor = requireUser(actorId);
        TechMilestoneTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Task ID: " + taskId));
        requireCanManageAgile(task.getProjectId(), actor);
        milestoneRepository.findById(task.getMilestoneId())
                .ifPresent(ms -> requireMilestoneSprintEditable(ms, "chỉnh sửa Task"));

        if (req.getTitle() != null && !req.getTitle().isBlank()) task.setTitle(req.getTitle().trim());
        if (req.getDescription() != null) task.setDescription(req.getDescription().trim());
        if (req.getRequiredRole() != null) task.setRequiredRole(req.getRequiredRole());
        if (req.getPriority() != null && !req.getPriority().isBlank()) task.setPriority(req.getPriority().trim().toUpperCase(Locale.ROOT));
        if (req.getEstimatedHours() != null && req.getEstimatedHours().compareTo(BigDecimal.ZERO) > 0) task.setEstimatedHours(req.getEstimatedHours());
        if (req.getDueDate() != null) task.setDueDate(req.getDueDate());
        Long prevAssignee = task.getAssigneeId();
        task.setAssigneeId(req.getAssigneeId());

        TechMilestoneTask saved = taskRepository.save(task);
        recalculateMilestoneAndSprintProgress(saved.getMilestoneId());

        if (saved.getAssigneeId() != null && !saved.getAssigneeId().equals(prevAssignee) && !saved.getAssigneeId().equals(actorId)) {
            TechProject p = requireProject(saved.getProjectId());
            sendNotification(saved.getAssigneeId(), "TECH_TASK_ASSIGNED",
                    "Task mới được giao: " + saved.getTitle(),
                    actor.getHoTen() + " vừa phân công bạn phụ trách task '" + saved.getTitle() + "' trong dự án " + p.getProjectCode() + ".",
                    "THONG_TIN", "/employee/my-projects");
        }
        broadcastSync("TASK_UPDATED", saved.getProjectId());
        return mapTasksForProject(saved.getProjectId(), List.of(saved)).get(0);
    }

    @Transactional
    public void deleteTask(Long taskId, Long actorId) {
        User actor = requireUser(actorId);
        TechMilestoneTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Task ID: " + taskId));
        requireCanManageAgile(task.getProjectId(), actor);
        milestoneRepository.findById(task.getMilestoneId())
                .ifPresent(ms -> requireMilestoneSprintEditable(ms, "xóa Task"));
        Long msId = task.getMilestoneId();
        Long projectId = task.getProjectId();
        taskRepository.delete(task);
        recalculateMilestoneAndSprintProgress(msId);
        broadcastSync("TASK_DELETED", projectId);
    }

    @Transactional(readOnly = true)
    public List<MySprintTaskItemDto> getMySprintTasks(Long actorId) {
        List<TechMilestoneTask> tasks = taskRepository.findByAssigneeIdOrderByDueDateAscIdDesc(actorId);
        if (tasks.isEmpty()) return List.of();

        Set<Long> projectIds = tasks.stream().map(TechMilestoneTask::getProjectId).collect(Collectors.toSet());
        Set<Long> msIds = tasks.stream().map(TechMilestoneTask::getMilestoneId).collect(Collectors.toSet());
        Set<Long> reviewerIds = tasks.stream().map(TechMilestoneTask::getReviewedBy).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, TechProject> projMap = projectRepository.findAllById(projectIds).stream()
                .collect(Collectors.toMap(TechProject::getId, Function.identity()));
        Map<Long, TechProjectMilestone> msMap = milestoneRepository.findAllById(msIds).stream()
                .collect(Collectors.toMap(TechProjectMilestone::getId, Function.identity()));
        Set<Long> sprintIds = msMap.values().stream().map(TechProjectMilestone::getSprintId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, TechProjectSprint> spMap = sprintIds.isEmpty() ? Map.of()
                : sprintRepository.findAllById(sprintIds).stream().collect(Collectors.toMap(TechProjectSprint::getId, Function.identity()));
        Map<Long, User> revMap = reviewerIds.isEmpty() ? Map.of()
                : userRepository.findAllById(reviewerIds).stream().collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, TaskWorklogStat> worklogStats = loadTaskWorklogStats(
                tasks.stream().map(TechMilestoneTask::getId).filter(Objects::nonNull).toList());

        return tasks.stream().map(t -> {
            TechProject p = projMap.get(t.getProjectId());
            TechProjectMilestone m = msMap.get(t.getMilestoneId());
            TechProjectSprint sp = (m != null && m.getSprintId() != null) ? spMap.get(m.getSprintId()) : null;
            TaskWorklogStat stat = t.getId() != null ? worklogStats.get(t.getId()) : null;
            return MySprintTaskItemDto.builder()
                    .id(t.getId())
                    .projectId(t.getProjectId())
                    .projectCode(p != null ? p.getProjectCode() : null)
                    .projectName(p != null ? p.getProjectName() : null)
                    .sprintId(sp != null ? sp.getId() : null)
                    .sprintCode(sp != null ? sp.getSprintCode() : null)
                    .sprintName(sp != null ? sp.getName() : null)
                    .sprintStatus(sp != null ? sp.getStatus() : null)
                    .milestoneId(t.getMilestoneId())
                    .milestoneTitle(m != null ? m.getTitle() : null)
                    .title(t.getTitle())
                    .description(t.getDescription())
                    .requiredRole(t.getRequiredRole())
                    .priority(t.getPriority())
                    .estimatedHours(t.getEstimatedHours())
                    .loggedHours(stat != null ? stat.loggedHours() : BigDecimal.ZERO)
                    .worklogCount(stat != null ? stat.worklogCount() : 0)
                    .dueDate(t.getDueDate())
                    .status(t.getStatus())
                    .deliverableUrl(t.getDeliverableUrl())
                    .employeeNote(t.getEmployeeNote())
                    .reviewNote(t.getReviewNote())
                    .reviewedByName(t.getReviewedBy() != null && revMap.containsKey(t.getReviewedBy()) ? revMap.get(t.getReviewedBy()).getHoTen() : null)
                    .aiGenerated(Boolean.TRUE.equals(t.getAiGenerated()))
                    .aiAssignmentReason(t.getAiAssignmentReason())
                    .submittedForReviewAt(t.getSubmittedForReviewAt())
                    .reviewedAt(t.getReviewedAt())
                    .build();
        }).toList();
    }

    @Transactional
    public MilestoneTaskDto updateMyTaskStatus(Long taskId, UpdateTaskStatusRequest req, Long actorId) {
        User actor = requireUser(actorId);
        TechMilestoneTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Task ID: " + taskId));

        boolean isAssignee = actorId.equals(task.getAssigneeId());
        boolean canManage = canManageAgile(task.getProjectId(), actor);
        if (!isAssignee && !canManage) {
            throw AppException.forbidden("Chỉ kỹ sư được giao Task hoặc Tech Lead / Quản lý mới được cập nhật trạng thái.");
        }
        milestoneRepository.findById(task.getMilestoneId())
                .ifPresent(ms -> requireMilestoneSprintEditable(ms, "cập nhật trạng thái Task"));

        String next = req != null && req.getStatus() != null ? req.getStatus().trim().toUpperCase(Locale.ROOT) : "";
        if (!Set.of("TODO", "IN_PROGRESS", "IN_REVIEW", "DONE").contains(next)) {
            throw AppException.badRequest("Trạng thái Task phải là TODO, IN_PROGRESS, IN_REVIEW hoặc DONE.");
        }
        // Quality Gate: nhân viên thường không tự nhảy sang DONE (phải qua IN_REVIEW để Tech Lead duyệt)
        if ("DONE".equals(next) && !canManage) {
            throw AppException.forbidden("Kỹ sư cần gửi Task sang 'Chờ duyệt (IN_REVIEW)' để Tech Lead hoặc Quản lý xác nhận hoàn tất (Quality Gate).");
        }
        // Nguyên tắc 4 mắt (Segregation of Duties): người thực hiện (kể cả Tech Lead / Trưởng phòng) không tự chốt DONE Task của chính mình
        boolean isTopGovernance = actor.getRole() == Role.ADMIN || actor.getRole() == Role.GIAM_DOC_PHONG_BAN;
        if ("DONE".equals(next) && isAssignee && !isTopGovernance) {
            throw AppException.forbidden("Theo nguyên tắc 4 mắt (Quality Gate), bạn không thể tự duyệt hoàn tất Task do chính mình thực hiện. Vui lòng chờ Trưởng phòng hoặc Giám đốc Công nghệ phê duyệt.");
        }
        // Quy trình 4 bước tuần tự: phải bấm "Bắt đầu làm" (IN_PROGRESS) trước khi gửi duyệt (IN_REVIEW), và phải ở IN_REVIEW mới được DONE
        if ("IN_REVIEW".equals(next) && "TODO".equals(task.getStatus())) {
            throw AppException.badRequest("Vui lòng bấm 'Bắt đầu làm' để chuyển Task sang Đang làm trước khi gửi duyệt.");
        }
        if ("DONE".equals(next) && !"IN_REVIEW".equals(task.getStatus())) {
            throw AppException.conflict("Task cần được kỹ sư gửi duyệt (Chờ duyệt · IN_REVIEW) trước khi xác nhận hoàn tất (DONE).");
        }

        if (req.getEmployeeNote() != null) task.setEmployeeNote(req.getEmployeeNote().trim());
        if (req.getDeliverableUrl() != null) {
            String cleanUrl = validateAndNormalizeHttpUrl(req.getDeliverableUrl(), "Link Pull Request / Kết quả bàn giao");
            if (cleanUrl != null) {
                task.setDeliverableUrl(cleanUrl);
            } else if ("IN_REVIEW".equals(next)) {
                task.setDeliverableUrl(null);
            }
        }
        task.setStatus(next);

        if ("IN_REVIEW".equals(next)) {
            task.setSubmittedForReviewAt(nowVn());
            notifyProjectLeadsAndManagers(task.getProjectId(), actorId, "TECH_TASK_REVIEW",
                    "Task chờ duyệt (Quality Gate): " + task.getTitle(),
                    actor.getHoTen() + " đã hoàn thành và gửi duyệt task '" + task.getTitle() + "'.");
        } else if ("DONE".equals(next)) {
            task.setReviewedBy(actorId);
            task.setReviewedAt(nowVn());
            if (task.getSubmittedForReviewAt() == null) task.setSubmittedForReviewAt(nowVn());
        }

        TechMilestoneTask saved = taskRepository.save(task);
        recalculateMilestoneAndSprintProgress(saved.getMilestoneId());
        broadcastSync("TASK_STATUS_CHANGED", saved.getProjectId());
        return mapTasksForProject(saved.getProjectId(), List.of(saved)).get(0);
    }

    @Transactional
    public MilestoneTaskDto reviewTask(Long taskId, ReviewTaskRequest req, Long actorId) {
        User actor = requireUser(actorId);
        TechMilestoneTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Task ID: " + taskId));
        requireCanManageAgile(task.getProjectId(), actor);
        milestoneRepository.findById(task.getMilestoneId())
                .ifPresent(ms -> requireMilestoneSprintEditable(ms, "duyệt Task"));

        // Nguyên tắc 4 mắt (Quality Gate): Tech Lead / Quản lý không tự duyệt Task do chính mình được phân công
        boolean isTopGovernance = actor.getRole() == Role.ADMIN || actor.getRole() == Role.GIAM_DOC_PHONG_BAN;
        if (actorId.equals(task.getAssigneeId()) && !isTopGovernance) {
            throw AppException.forbidden("Theo nguyên tắc 4 mắt (Quality Gate), bạn không thể tự duyệt Task do chính mình thực hiện. Vui lòng chờ Trưởng phòng hoặc Giám đốc Công nghệ phê duyệt.");
        }

        if (!"IN_REVIEW".equals(task.getStatus())) {
            throw AppException.conflict("Chỉ có thể duyệt Task sau khi kỹ sư đã bấm 'Gửi duyệt' (trạng thái Chờ duyệt · IN_REVIEW).");
        }
        boolean approved = req != null && Boolean.TRUE.equals(req.getApproved());
        String note = req != null && req.getReviewNote() != null ? req.getReviewNote().trim() : "";
        if (!approved && note.length() < 3) {
            throw AppException.badRequest("Vui lòng nhập lý do trả lại chỉnh sửa (ít nhất 3 ký tự).");
        }

        task.setStatus(approved ? "DONE" : "IN_PROGRESS");
        task.setReviewedBy(actorId);
        task.setReviewedAt(nowVn());
        task.setReviewNote(note.isEmpty() ? (approved ? "Đạt yêu cầu kỹ thuật." : null) : note);
        TechMilestoneTask saved = taskRepository.save(task);

        recalculateMilestoneAndSprintProgress(saved.getMilestoneId());

        if (saved.getAssigneeId() != null && !saved.getAssigneeId().equals(actorId)) {
            sendNotification(saved.getAssigneeId(), "TECH_TASK_REVIEW",
                    approved ? ("Task đã được duyệt hoàn tất: " + saved.getTitle())
                            : ("Task cần chỉnh sửa lại: " + saved.getTitle()),
                    approved ? (actor.getHoTen() + " đã xác nhận hoàn tất task '" + saved.getTitle() + "'. Tiến độ Milestone & Sprint đã tự đồng bộ.")
                            : (actor.getHoTen() + " trả lại task '" + saved.getTitle() + "'. Lý do: " + note),
                    approved ? "THONG_TIN" : "CANH_BAO", "/employee/my-projects");
        }

        broadcastSync("TASK_REVIEWED", saved.getProjectId());
        return mapTasksForProject(saved.getProjectId(), List.of(saved)).get(0);
    }

    /**
     * Đồng bộ tiến độ tự động ngay khi thay đổi DoD (tích / bỏ tích / thêm / xóa tiêu chí DoD bắt buộc):
     * Nếu toàn bộ Task của mốc đã DONE và không còn DoD bắt buộc chưa đạt → tự đẩy mốc từ 95% lên 100% (COMPLETED).
     */
    @Transactional
    public void syncProgressAfterDodChange(Long projectId, Long milestoneId) {
        recalculateMilestoneAndSprintProgress(milestoneId);
        broadcastSync("DOD_UPDATED", projectId);
    }

    /**
     * Đồng bộ tiến độ tự động từ dưới lên: Task (DONE) -> Milestone (%) -> Sprint (%) -> Project status.
     */
    @Transactional
    public void recalculateMilestoneAndSprintProgress(Long milestoneId) {
        TechProjectMilestone milestone = milestoneRepository.findById(milestoneId).orElse(null);
        if (milestone == null) return;

        List<TechMilestoneTask> tasks = taskRepository.findByMilestoneIdOrderByIdAsc(milestoneId);
        if (!tasks.isEmpty()) {
            double totalHrs = tasks.stream().mapToDouble(t -> t.getEstimatedHours() != null ? t.getEstimatedHours().doubleValue() : 1.0).sum();
            double doneHrs = tasks.stream().filter(t -> "DONE".equals(t.getStatus()))
                    .mapToDouble(t -> t.getEstimatedHours() != null ? t.getEstimatedHours().doubleValue() : 1.0).sum();
            int pct = totalHrs > 0 ? (int) Math.round((doneHrs / totalHrs) * 100.0) : 0;
            boolean anyStarted = tasks.stream().anyMatch(t -> !"TODO".equals(t.getStatus()));
            long pendingRequiredDod = dodItemRepository.countByMilestoneIdAndIsRequiredTrueAndIsCompletedFalse(milestoneId);

            if (pct >= 100 && pendingRequiredDod == 0) {
                milestone.setCompletionPercent(100);
                milestone.setStatus(MilestoneStatus.COMPLETED);
                if (milestone.getCompletedAt() == null) milestone.setCompletedAt(nowVn());
            } else {
                if (pct >= 100 && pendingRequiredDod > 0) pct = 95;
                milestone.setCompletionPercent(pct);
                milestone.setCompletedAt(null);
                if (milestone.getStatus() == MilestoneStatus.COMPLETED) {
                    milestone.setStatus(MilestoneStatus.IN_PROGRESS);
                } else if (anyStarted && milestone.getStatus() == MilestoneStatus.NOT_STARTED) {
                    milestone.setStatus(MilestoneStatus.IN_PROGRESS);
                }
            }
            milestoneRepository.save(milestone);

            if (anyStarted) {
                if (milestone.getSprintId() != null) {
                    sprintRepository.findById(milestone.getSprintId()).ifPresent(sp -> {
                        if ("PLANNED".equals(sp.getStatus())) {
                            sp.setStatus("IN_PROGRESS");
                            sprintRepository.save(sp);
                        }
                    });
                }
                TechProject proj = milestone.getProject();
                if (proj != null && proj.getStatus() == ProjectStatus.PLANNING) {
                    proj.setStatus(ProjectStatus.IN_PROGRESS);
                    projectRepository.save(proj);
                }
            }
        } else if ((milestone.getCompletionPercent() != null && milestone.getCompletionPercent() > 0)
                || milestone.getStatus() == MilestoneStatus.COMPLETED) {
            milestone.setCompletionPercent(0);
            milestone.setStatus(MilestoneStatus.NOT_STARTED);
            milestone.setCompletedAt(null);
            milestoneRepository.save(milestone);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // MODULE S4: VÒNG LẶP BÀN GIAO NGHIỆM THU SPRINT & CHANGE REQUEST 2 CHIỀU
    // ═══════════════════════════════════════════════════════════════════════════

    @Transactional
    public SprintViewDto submitSprintHandoverToSales(Long sprintId, SubmitSprintHandoverRequest req, Long actorId) {
        User actor = requireUser(actorId);
        TechProjectSprint sprint = sprintRepository.findById(sprintId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Sprint ID: " + sprintId));
        TechProject project = requireProject(sprint.getProjectId());
        requireCanManageAgile(project.getId(), actor);

        if (!Set.of("PLANNED", "IN_PROGRESS", "REWORK_REQUIRED").contains(sprint.getStatus())) {
            throw AppException.conflict("Sprint đang ở trạng thái '" + sprint.getStatus() + "', không thể gửi bàn giao lại lúc này.");
        }

        List<TechProjectMilestone> spMs = milestoneRepository.findBySprintIdOrderByDueDateAscIdAsc(sprintId);
        int progress = computeSingleSprintProgress(sprint, spMs);
        if (progress < 100) {
            throw AppException.badRequest("Sprint hiện mới đạt " + progress + "%. Vui lòng hoàn tất 100% các Milestone/Task trong Sprint trước khi bàn giao sang Phòng Kinh doanh.");
        }

        sprint.setStatus("HANDED_OVER_TO_SALES");
        sprint.setHandoverNote(req != null && req.getHandoverNote() != null && !req.getHandoverNote().isBlank()
                ? req.getHandoverNote().trim()
                : ("Đã hoàn tất 100% các mốc của " + sprint.getName() + ", bàn giao sang Phòng Kinh doanh gửi khách hàng nghiệm thu."));
        sprint.setDemoUrl(req != null && req.getDemoUrl() != null && !req.getDemoUrl().isBlank() ? req.getDemoUrl().trim() : null);
        sprint.setHandedOverBy(actorId);
        sprint.setHandedOverAt(nowVn());
        sprintRepository.save(sprint);

        // Thông báo & tạo Handoff Task sang Phòng Kinh doanh
        if (project.getSalesContractId() != null) {
            Map<String, Object> cInfo = loadContractSalesInfo(project.getSalesContractId());
            Long salesOwnerId = toLong(cInfo.get("owner_id"));
            Long salesDeptId = toLong(cInfo.get("department_id"));
            String contractNo = str(cInfo.get("contract_number"));
            if (salesOwnerId != null) {
                sendNotification(salesOwnerId, "SALES_SPRINT_ACCEPTANCE",
                        "Bàn giao nghiệm thu " + sprint.getSprintCode() + " (" + contractNo + ")",
                        actor.getHoTen() + " đã bàn giao " + sprint.getName() + " (Dự án " + project.getProjectCode()
                                + ") sang Phòng Kinh doanh để gửi khách hàng nghiệm thu.",
                        "THONG_TIN", "/sales?tab=delivery");
            }
            if (salesDeptId != null) {
                handoffService.createTaskIfNotOpen(
                        CrossDeptTaskType.SALES_SPRINT_ACCEPTANCE,
                        handoffService.findTechDepartmentId(),
                        salesDeptId,
                        salesOwnerId,
                        project.getId(),
                        "TECH_PROJECT_SPRINT",
                        sprint.getId(),
                        "Nghiệm thu " + sprint.getName() + " — HĐ " + contractNo,
                        sprint.getHandoverNote(),
                        Map.of("projectCode", project.getProjectCode(), "sprintCode", sprint.getSprintCode(), "contractNumber", contractNo),
                        CrossDeptTaskPriority.HIGH,
                        sprint.getEndDate() != null ? sprint.getEndDate().plusDays(3) : LocalDate.now(VN_ZONE).plusDays(3),
                        actorId
                );
            }
            try {
                jdbc.update("INSERT INTO sales_events(customer_id, entity_type, entity_id, action, actor_id, details) VALUES (?, 'CONTRACT', ?, 'SPRINT_HANDED_OVER', ?, ?)",
                        toLong(cInfo.get("customer_id")), project.getSalesContractId(), actorId,
                        sprint.getSprintCode() + ": " + sprint.getName());
            } catch (Exception ignored) {}
        }

        broadcastSync("SPRINT_HANDED_OVER", project.getId());
        return getProjectSprintBoard(project.getId(), actorId).getSprints().stream()
                .filter(s -> s.getId().equals(sprintId)).findFirst().orElse(null);
    }

    @Transactional(readOnly = true)
    public List<SalesSprintAcceptanceItemDto> listSprintsForSalesAcceptance(Long actorId) {
        User actor = requireUser(actorId);
        if (!isSalesMember(actor) && !isTechManager(actor) && !isFinanceMember(actor)
                && actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Bạn không có quyền xem danh sách nghiệm thu Sprint.");
        }

        List<TechProject> linkedProjects = projectRepository.findBySalesContractIdIsNotNullOrderByCreatedAtDesc();
        if (linkedProjects.isEmpty()) return List.of();

        List<Long> projectIds = linkedProjects.stream().map(TechProject::getId).toList();
        Map<Long, TechProject> projMap = linkedProjects.stream().collect(Collectors.toMap(TechProject::getId, Function.identity()));
        List<TechProjectSprint> sprints = sprintRepository.findByProjectIdInOrderByProjectIdAscSprintNumberAsc(projectIds);

        Map<Long, Map<String, Object>> contractMap = loadContractSalesInfoBatch(
                linkedProjects.stream().map(TechProject::getSalesContractId).collect(Collectors.toSet()));

        boolean isSalesEmployeeOnly = isSalesMember(actor) && actor.getRole() == Role.NHAN_VIEN;
        Set<Long> userIds = sprints.stream().map(TechProjectSprint::getHandedOverBy).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, User> userMap = userIds.isEmpty() ? Map.of()
                : userRepository.findAllById(userIds).stream().collect(Collectors.toMap(User::getId, Function.identity()));

        List<SalesSprintAcceptanceItemDto> out = new ArrayList<>();
        for (TechProjectSprint sp : sprints) {
            TechProject p = projMap.get(sp.getProjectId());
            if (p == null) continue;
            Map<String, Object> cInfo = contractMap.getOrDefault(p.getSalesContractId(), Map.of());
            Long ownerId = toLong(cInfo.get("owner_id"));
            if (isSalesEmployeeOnly && ownerId != null && !ownerId.equals(actorId)) continue;

            List<TechProjectMilestone> spMs = milestoneRepository.findBySprintIdOrderByDueDateAscIdAsc(sp.getId());
            int completedMs = (int) spMs.stream().filter(m -> m.getStatus() == MilestoneStatus.COMPLETED).count();
            out.add(SalesSprintAcceptanceItemDto.builder()
                    .sprintId(sp.getId())
                    .projectId(p.getId())
                    .projectCode(p.getProjectCode())
                    .projectName(p.getProjectName())
                    .contractId(p.getSalesContractId())
                    .contractNumber(str(cInfo.get("contract_number")))
                    .customerName(str(cInfo.get("customer_name")))
                    .salesOwnerName(str(cInfo.get("owner_name")))
                    .sprintNumber(sp.getSprintNumber())
                    .sprintCode(sp.getSprintCode())
                    .sprintName(sp.getName())
                    .sprintType(sp.getSprintType())
                    .startDate(sp.getStartDate())
                    .endDate(sp.getEndDate())
                    .plannedEffortDays(sp.getPlannedEffortDays())
                    .status(sp.getStatus())
                    .progressPercent(computeSingleSprintProgress(sp, spMs))
                    .completedMilestonesCount(completedMs)
                    .totalMilestonesCount(spMs.size())
                    .handoverNote(sp.getHandoverNote())
                    .demoUrl(sp.getDemoUrl())
                    .handedOverByName(sp.getHandedOverBy() != null && userMap.containsKey(sp.getHandedOverBy()) ? userMap.get(sp.getHandedOverBy()).getHoTen() : null)
                    .handedOverAt(sp.getHandedOverAt())
                    .salesAcceptanceNote(sp.getSalesAcceptanceNote())
                    .clientAcceptanceEvidence(sp.getClientAcceptanceEvidence())
                    .reworkCount(sp.getReworkCount())
                    .build());
        }
        out.sort(Comparator.comparingInt((SalesSprintAcceptanceItemDto s) ->
                "HANDED_OVER_TO_SALES".equals(s.getStatus()) ? 0
                        : "SUBMITTED_TO_CLIENT".equals(s.getStatus()) ? 1
                        : "REWORK_REQUIRED".equals(s.getStatus()) ? 2 : 3)
                .thenComparing(SalesSprintAcceptanceItemDto::getSprintNumber));
        return out;
    }

    @Transactional
    public SalesSprintAcceptanceItemDto decideSprintAcceptance(Long sprintId, SprintAcceptanceDecisionRequest req, Long actorId) {
        User actor = requireUser(actorId);
        if (!isSalesMember(actor) && actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Chỉ Phòng Kinh doanh hoặc CEO mới có quyền ghi nhận kết quả nghiệm thu Sprint từ khách hàng.");
        }
        TechProjectSprint sprint = sprintRepository.findById(sprintId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Sprint ID: " + sprintId));
        TechProject project = requireProject(sprint.getProjectId());

        String decision = req != null && req.getDecision() != null ? req.getDecision().trim().toUpperCase(Locale.ROOT) : "";
        String note = req != null && req.getNote() != null ? req.getNote().trim() : "";
        String evidence = req != null && req.getClientEvidence() != null ? req.getClientEvidence().trim() : "";

        if ("SUBMIT_TO_CLIENT".equals(decision)) {
            if (!"HANDED_OVER_TO_SALES".equals(sprint.getStatus())) {
                throw AppException.conflict("Chỉ chuyển 'Đã gửi khách hàng nghiệm thu' cho Sprint đang chờ Kinh doanh tiếp nhận.");
            }
            sprint.setStatus("SUBMITTED_TO_CLIENT");
            if (!note.isEmpty()) sprint.setSalesAcceptanceNote(note);
        } else if ("CLIENT_ACCEPTED".equals(decision)) {
            if (!"SUBMITTED_TO_CLIENT".equals(sprint.getStatus())) {
                throw AppException.conflict("Vui lòng bấm 'Gửi khách hàng' trước khi xác nhận khách hàng chấp nhận nghiệm thu Sprint.");
            }
            String validatedEvidence = validateClientEvidence(evidence, "Căn cứ / Biên bản nghiệm thu của khách");
            sprint.setStatus("CLIENT_ACCEPTED");
            sprint.setSalesAcceptanceNote(note.isEmpty() ? "Khách hàng đã chấp nhận nghiệm thu Sprint." : note);
            sprint.setClientAcceptanceEvidence(validatedEvidence);
            sprint.setAcceptedBy(actorId);
            sprint.setAcceptedAt(nowVn());

            // Nếu còn Sprint kế tiếp ở trạng thái PLANNED -> tự mở sang IN_PROGRESS
            List<TechProjectSprint> allSprints = sprintRepository.findByProjectIdOrderBySprintNumberAsc(project.getId());
            allSprints.stream()
                    .filter(s -> s.getSprintNumber() > sprint.getSprintNumber() && "PLANNED".equals(s.getStatus()))
                    .findFirst()
                    .ifPresent(nextSp -> {
                        nextSp.setStatus("IN_PROGRESS");
                        sprintRepository.save(nextSp);
                    });

            boolean allAccepted = allSprints.stream().allMatch(s -> s.getId().equals(sprintId) || "CLIENT_ACCEPTED".equals(s.getStatus()));
            boolean hasOpenCr = changeRequestRepository.findByProjectIdOrderByCreatedAtDesc(project.getId()).stream()
                    .anyMatch(cr -> !Set.of("CLIENT_REJECTED", "CANCELLED", "SCHEDULED_IN_SPRINT").contains(cr.getStatus()));

            if (allAccepted && !hasOpenCr) {
                project.setStatus(ProjectStatus.COMPLETED);
                projectRepository.save(project);
            }

            notifyProjectLeadsAndManagers(project.getId(), actorId, "SALES_SPRINT_ACCEPTANCE",
                    "Khách hàng đã nghiệm thu " + sprint.getSprintCode() + " (" + project.getProjectCode() + ")",
                    actor.getHoTen() + " xác nhận khách hàng đã chấp nhận nghiệm thu " + sprint.getName()
                            + (allAccepted && !hasOpenCr ? ". Toàn bộ Sprint đã nghiệm thu — Dự án chuyển Hoàn thành!" : "."));
        } else if ("REWORK_REQUIRED".equals(decision)) {
            if (!"SUBMITTED_TO_CLIENT".equals(sprint.getStatus())) {
                throw AppException.conflict("Vui lòng bấm 'Gửi khách hàng' trước khi ghi nhận yêu cầu trả về sửa lỗi (Rework).");
            }
            if (note.length() < 5) {
                throw AppException.badRequest("Vui lòng ghi rõ danh sách lỗi / thiếu sót trong phạm vi hợp đồng cần Phòng Công nghệ chỉnh sửa (>= 5 ký tự).");
            }
            sprint.setStatus("REWORK_REQUIRED");
            sprint.setSalesAcceptanceNote(note);
            sprint.setReworkCount((sprint.getReworkCount() != null ? sprint.getReworkCount() : 0) + 1);
            notifyProjectLeadsAndManagers(project.getId(), actorId, "SALES_SPRINT_ACCEPTANCE",
                    "Yêu cầu sửa lỗi trong phạm vi (Rework) — " + sprint.getSprintCode(),
                    actor.getHoTen() + " trả về " + sprint.getName() + " (" + project.getProjectCode() + "): " + note);
        } else {
            throw AppException.badRequest("Quyết định phải là SUBMIT_TO_CLIENT, CLIENT_ACCEPTED hoặc REWORK_REQUIRED.");
        }

        sprintRepository.save(sprint);
        broadcastSync("SPRINT_ACCEPTANCE_UPDATED", project.getId());
        return listSprintsForSalesAcceptance(actorId).stream()
                .filter(s -> s.getSprintId().equals(sprintId)).findFirst().orElse(null);
    }

    // ─── CHANGE REQUESTS (2 CHIỀU SALES <-> TECH) & TẠO SPRINT CR NỐI TIẾP ───

    @Transactional(readOnly = true)
    public List<ChangeRequestResponse> listChangeRequests(Long projectId, Long contractId, Long actorId) {
        User actor = requireUser(actorId);
        List<TechSalesChangeRequest> list;
        if (projectId != null) {
            list = changeRequestRepository.findByProjectIdOrderByCreatedAtDesc(projectId);
        } else if (contractId != null) {
            list = changeRequestRepository.findBySalesContractIdOrderByCreatedAtDesc(contractId);
        } else {
            list = changeRequestRepository.findAllByOrderByCreatedAtDesc();
        }
        boolean isSalesEmployeeOnly = isSalesMember(actor) && actor.getRole() == Role.NHAN_VIEN;
        if (isSalesEmployeeOnly) {
            list = list.stream().filter(cr -> actorId.equals(cr.getSalesOwnerId()) || actorId.equals(cr.getRequestedBy())).toList();
        }
        return mapChangeRequests(list, actor);
    }

    @Transactional
    public ChangeRequestResponse createChangeRequest(CreateChangeRequestDto req, Long actorId) {
        return createChangeRequestWithDocument(req, null, actorId);
    }

    @Transactional
    public ChangeRequestResponse createChangeRequestWithDocument(
            CreateChangeRequestDto req,
            org.springframework.web.multipart.MultipartFile file,
            Long actorId) {
        User actor = requireUser(actorId);
        boolean fromSales = isSalesMember(actor) || actor.getRole() == Role.CEO;
        boolean fromTech = isTechManager(actor) || (req != null && req.getProjectId() != null && isProjectTechLead(req.getProjectId(), actorId));
        if (!fromSales && !fromTech && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Chỉ Phòng Kinh doanh hoặc Tech Lead / Quản lý Công nghệ mới có quyền tạo Change Request.");
        }
        if (req == null || req.getTitle() == null || req.getTitle().isBlank()) {
            throw AppException.badRequest("Vui lòng nhập đầy đủ tiêu đề yêu cầu thay đổi phạm vi.");
        }

        boolean hasFile = file != null && !file.isEmpty();
        boolean hasTextDesc = req.getDescription() != null && !req.getDescription().isBlank();
        if (!hasFile && !hasTextDesc) {
            throw AppException.badRequest("Vui lòng tải lên tệp tài liệu mô tả chi tiết yêu cầu (.docx, .pdf, .txt, .md) hoặc nhập mô tả chi tiết.");
        }

        String docFileName = null;
        String docContentType = null;
        Long docFileSize = null;
        byte[] docBytes = null;
        String docExtractedText = null;
        int docCharCount = 0;
        boolean docScannedPdf = false;

        if (hasFile) {
            try {
                byte[] rawBytes = file.getBytes();
                TechSalesDocumentExtractor.ExtractionResult extracted =
                        TechSalesDocumentExtractor.extract(file.getOriginalFilename(), rawBytes);
                docFileName = extracted.fileName();
                docContentType = (file.getContentType() != null && !file.getContentType().isBlank())
                        ? file.getContentType()
                        : "application/octet-stream";
                docFileSize = (long) rawBytes.length;
                docBytes = rawBytes;
                docExtractedText = extracted.extractedText();
                docCharCount = extracted.charCount();
                docScannedPdf = extracted.scannedPdf();
            } catch (AppException e) {
                throw e;
            } catch (Exception e) {
                throw AppException.badRequest("Không thể đọc tệp tài liệu mô tả CR: " + e.getMessage());
            }
        }

        String resolvedDescription;
        if (hasTextDesc) {
            resolvedDescription = req.getDescription().trim();
        } else if (docExtractedText != null && !docExtractedText.isBlank()) {
            resolvedDescription = summarizeDocumentPreview(docExtractedText, 480);
        } else {
            resolvedDescription = "Tài liệu mô tả chi tiết đính kèm: " + docFileName;
        }

        TechProject project;
        if (req.getProjectId() != null) {
            project = requireProject(req.getProjectId());
        } else if (req.getContractId() != null) {
            project = projectRepository.findBySalesContractId(req.getContractId())
                    .orElseThrow(() -> AppException.badRequest("Hợp đồng này chưa được khởi tạo Dự án Công nghệ nên chưa thể tạo Change Request."));
        } else {
            throw AppException.badRequest("Cần chọn Dự án hoặc Hợp đồng cho Change Request.");
        }
        if (project.getSalesContractId() == null) {
            throw AppException.badRequest("Change Request chỉ áp dụng cho dự án khách hàng có liên kết Hợp đồng thương mại.");
        }

        Map<String, Object> cInfo = loadContractSalesInfo(project.getSalesContractId());
        Long salesOwnerId = toLong(cInfo.get("owner_id"));
        String origin = (fromTech && !fromSales) ? "TECH" : "SALES";

        String initialStatus;
        BigDecimal effort = req.getExtraEffortDays();
        int schedDays = req.getScheduleImpactDays() != null ? Math.max(0, req.getScheduleImpactDays()) : 0;
        if ("TECH".equals(origin)) {
            if (effort == null || effort.compareTo(BigDecimal.ZERO) <= 0) {
                throw AppException.badRequest("Phòng Công nghệ cần ước lượng số ngày công phát sinh (> 0) khi gửi CR sang Kinh doanh.");
            }
            initialStatus = "TECH_ESTIMATED";
        } else {
            initialStatus = "PENDING_TECH_ESTIMATE";
        }

        String crCode = String.format("CR-%d-%04d", LocalDate.now(VN_ZONE).getYear(), changeRequestRepository.count() + 1);
        TechSalesChangeRequest entity = changeRequestRepository.save(TechSalesChangeRequest.builder()
                .crCode(crCode)
                .projectId(project.getId())
                .salesContractId(project.getSalesContractId())
                .sourceSprintId(req.getSourceSprintId())
                .originDept(origin)
                .title(req.getTitle().trim())
                .description(resolvedDescription)
                .reqDocFileName(docFileName)
                .reqDocContentType(docContentType)
                .reqDocFileSize(docFileSize)
                .reqDocBytes(docBytes)
                .reqDocExtractedText(docExtractedText)
                .reqDocCharCount(docCharCount)
                .reqDocScannedPdf(docScannedPdf)
                .reasonCategory(nonBlank(req.getReasonCategory(), "NEW_FEATURE"))
                .extraEffortDays(effort)
                .scheduleImpactDays(schedDays)
                .techAssessmentNote("TECH".equals(origin) ? req.getTechAssessmentNote() : null)
                .status(initialStatus)
                .requestedBy(actorId)
                .techEstimatorId("TECH".equals(origin) ? actorId : null)
                .salesOwnerId(salesOwnerId)
                .appliedToProject(false)
                .build());

        if ("PENDING_TECH_ESTIMATE".equals(initialStatus)) {
            notifyProjectLeadsAndManagers(project.getId(), actorId, "SALES_CHANGE_REQUEST",
                    "Change Request mới từ Kinh doanh cần thẩm định: " + crCode,
                    actor.getHoTen() + " gửi yêu cầu phát sinh '" + entity.getTitle() + "' (Dự án " + project.getProjectCode()
                            + (docFileName != null ? ", kèm tài liệu " + docFileName : "")
                            + ") — chờ Phòng Công nghệ thẩm định ngày công.");
        } else if (salesOwnerId != null) {
            sendNotification(salesOwnerId, "SALES_CHANGE_REQUEST",
                    "Phát sinh phạm vi mới từ Phòng Công nghệ: " + crCode,
                    actor.getHoTen() + " ghi nhận yêu cầu phát sinh '" + entity.getTitle() + "' (ước tính +" + effort
                            + " ngày công) — chờ Phòng Kinh doanh báo giá phụ lục cho khách hàng.",
                    "THONG_TIN", "/sales?tab=delivery");
        }

        broadcastSync("CR_CREATED", project.getId());
        return mapChangeRequests(List.of(entity), actor).get(0);
    }

    @Transactional(readOnly = true)
    public HandoverDocumentDownload downloadChangeRequestDocument(Long crId, Long actorId) {
        User actor = requireUser(actorId);
        if (!isSalesMember(actor) && !isTechMember(actor) && !isFinanceMember(actor)
                && actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Bạn không có quyền tải tài liệu mô tả Change Request.");
        }
        TechSalesChangeRequest cr = changeRequestRepository.findById(crId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Change Request ID: " + crId));
        if (cr.getReqDocBytes() == null || cr.getReqDocBytes().length == 0 || cr.getReqDocFileName() == null) {
            throw AppException.notFound("Change Request này chưa đính kèm tệp tài liệu mô tả chi tiết.");
        }
        String ct = (cr.getReqDocContentType() != null && !cr.getReqDocContentType().isBlank())
                ? cr.getReqDocContentType()
                : "application/octet-stream";
        return new HandoverDocumentDownload(cr.getReqDocFileName(), ct, cr.getReqDocBytes());
    }

    private static String summarizeDocumentPreview(String extractedText, int maxLen) {
        if (extractedText == null || extractedText.isBlank()) return "";
        String[] lines = extractedText.split("\\r?\\n");
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("---")) continue;
            if (!sb.isEmpty()) sb.append(" · ");
            sb.append(trimmed);
            if (sb.length() >= maxLen) break;
        }
        String out = sb.toString().trim();
        return out.length() > maxLen ? out.substring(0, maxLen - 1).trim() + "…" : out;
    }

    @Transactional
    public ChangeRequestResponse techEstimateChangeRequest(Long crId, TechEstimateChangeRequestDto req, Long actorId) {
        User actor = requireUser(actorId);
        TechSalesChangeRequest cr = changeRequestRepository.findById(crId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Change Request ID: " + crId));
        requireCanManageAgile(cr.getProjectId(), actor);

        if (!"PENDING_TECH_ESTIMATE".equals(cr.getStatus())) {
            throw AppException.conflict("Chỉ thẩm định kỹ thuật cho CR đang chờ Công nghệ ước lượng (PENDING_TECH_ESTIMATE).");
        }
        if (req == null || req.getExtraEffortDays() == null || req.getExtraEffortDays().compareTo(BigDecimal.ZERO) <= 0) {
            throw AppException.badRequest("Số ngày công phát sinh phải lớn hơn 0.");
        }

        cr.setExtraEffortDays(req.getExtraEffortDays());
        cr.setScheduleImpactDays(req.getScheduleImpactDays() != null ? Math.max(0, req.getScheduleImpactDays()) : 0);
        cr.setTechAssessmentNote(req.getTechAssessmentNote() != null ? req.getTechAssessmentNote().trim() : null);
        cr.setTechEstimatorId(actorId);
        cr.setStatus("TECH_ESTIMATED");
        TechSalesChangeRequest saved = changeRequestRepository.save(cr);

        Long notifyTarget = saved.getSalesOwnerId() != null ? saved.getSalesOwnerId() : saved.getRequestedBy();
        if (notifyTarget != null && !notifyTarget.equals(actorId)) {
            sendNotification(notifyTarget, "SALES_CHANGE_REQUEST",
                    "Công nghệ đã thẩm định CR " + saved.getCrCode() + " (+" + saved.getExtraEffortDays() + " ngày công)",
                    actor.getHoTen() + " ước tính " + saved.getCrCode() + " cần +" + saved.getExtraEffortDays()
                            + " ngày công, ảnh hưởng tiến độ +" + saved.getScheduleImpactDays() + " ngày. Mời Kinh doanh báo giá phụ lục khách hàng.",
                    "THONG_TIN", "/sales?tab=delivery");
        }

        broadcastSync("CR_ESTIMATED", saved.getProjectId());
        return mapChangeRequests(List.of(saved), actor).get(0);
    }

    @Transactional
    public ChangeRequestResponse salesDecideChangeRequest(Long crId, SalesDecisionChangeRequestDto req, Long actorId) {
        User actor = requireUser(actorId);
        if (!isSalesMember(actor) && actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Chỉ Phòng Kinh doanh hoặc CEO mới có quyền báo giá & chốt kết quả Change Request với khách hàng.");
        }
        TechSalesChangeRequest cr = changeRequestRepository.findById(crId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Change Request ID: " + crId));

        String decision = req != null && req.getDecision() != null ? req.getDecision().trim().toUpperCase(Locale.ROOT) : "";
        String note = req != null && req.getSalesNote() != null ? req.getSalesNote().trim() : "";
        String evidence = req != null && req.getClientApprovalEvidence() != null ? req.getClientApprovalEvidence().trim() : "";

        if ("PRICING_QUOTED".equals(decision)) {
            if (!"TECH_ESTIMATED".equals(cr.getStatus())) {
                throw AppException.conflict("CR phải được Phòng Công nghệ thẩm định ngày công trước khi gửi báo giá phụ lục.");
            }
            if (req.getEstimatedExtraFeeVnd() != null && req.getEstimatedExtraFeeVnd().compareTo(BigDecimal.ZERO) < 0) {
                throw AppException.badRequest("Chi phí phụ lục không được âm.");
            }
            cr.setEstimatedExtraFeeVnd(req.getEstimatedExtraFeeVnd());
            cr.setSalesNote(note.isEmpty() ? cr.getSalesNote() : note);
            cr.setStatus("PRICING_QUOTED");
        } else if ("CLIENT_APPROVED".equals(decision) || "REQUEST_SPRINT_PLANNING".equals(decision)) {
            if (!Set.of("TECH_ESTIMATED", "PRICING_QUOTED", "CLIENT_APPROVED").contains(cr.getStatus())) {
                throw AppException.conflict("Chỉ chốt khách hàng đồng ý sau khi Công nghệ đã thẩm định ngày công.");
            }
            String effectiveEvidence = !evidence.isEmpty()
                    ? validateClientEvidence(evidence, "Căn cứ khách hàng chấp thuận phụ lục CR")
                    : (cr.getClientApprovalEvidence() != null && !cr.getClientApprovalEvidence().isBlank()
                    ? cr.getClientApprovalEvidence()
                    : validateClientEvidence("", "Căn cứ khách hàng chấp thuận phụ lục CR"));
            if (req.getEstimatedExtraFeeVnd() != null) cr.setEstimatedExtraFeeVnd(req.getEstimatedExtraFeeVnd());
            if (!note.isEmpty()) cr.setSalesNote(note);
            cr.setClientApprovalEvidence(effectiveEvidence);
            cr.setStatus("READY_FOR_SPRINT");
            cr.setDecidedBy(actorId);
            cr.setDecidedAt(nowVn());

            // Cập nhật Baseline Dự án (KHÔNG đụng vào bảng sales_contracts — tôn trọng trigger bất biến!)
            if (!Boolean.TRUE.equals(cr.getAppliedToProject())) {
                TechProject project = requireProject(cr.getProjectId());
                if (cr.getExtraEffortDays() != null && cr.getExtraEffortDays().compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal curEff = project.getEstimatedEffortDays() != null ? project.getEstimatedEffortDays() : BigDecimal.ZERO;
                    project.setEstimatedEffortDays(curEff.add(cr.getExtraEffortDays()));
                }
                if (cr.getEstimatedExtraFeeVnd() != null && cr.getEstimatedExtraFeeVnd().compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal curVal = project.getContractValue() != null ? project.getContractValue() : BigDecimal.ZERO;
                    project.setContractValue(curVal.add(cr.getEstimatedExtraFeeVnd()));
                }
                if (cr.getScheduleImpactDays() != null && cr.getScheduleImpactDays() > 0 && project.getEndDate() != null) {
                    project.setEndDate(project.getEndDate().plusDays(cr.getScheduleImpactDays()));
                }
                if (project.getStatus() == ProjectStatus.COMPLETED) {
                    project.setStatus(ProjectStatus.IN_PROGRESS);
                }
                projectRepository.save(project);
                cr.setAppliedToProject(true);
            }

            notifyProjectLeadsAndManagers(cr.getProjectId(), actorId, "SALES_CHANGE_REQUEST",
                    "Khách đã duyệt CR " + cr.getCrCode() + " — Mời tạo Sprint triển khai nối tiếp!",
                    actor.getHoTen() + " xác nhận khách hàng chấp thuận CR " + cr.getCrCode() + " ('" + cr.getTitle()
                            + "'). Vui lòng vào Chi tiết Dự án để tạo Sprint mới nối tiếp và chia Task cho kỹ sư.");
        } else if ("CLIENT_REJECTED".equals(decision)) {
            if (note.length() < 3) throw AppException.badRequest("Vui lòng nhập lý do khách hàng từ chối CR.");
            cr.setSalesNote(note);
            cr.setStatus("CLIENT_REJECTED");
            cr.setDecidedBy(actorId);
            cr.setDecidedAt(nowVn());
            notifyProjectLeadsAndManagers(cr.getProjectId(), actorId, "SALES_CHANGE_REQUEST",
                    "Khách từ chối CR " + cr.getCrCode() + " — Giữ nguyên phạm vi cũ",
                    actor.getHoTen() + " thông báo khách không triển khai CR " + cr.getCrCode() + ". Lý do: " + note);
        } else if ("CANCELLED".equals(decision)) {
            cr.setStatus("CANCELLED");
            cr.setSalesNote(note);
        } else {
            throw AppException.badRequest("Quyết định CR không hợp lệ.");
        }

        TechSalesChangeRequest saved = changeRequestRepository.save(cr);
        broadcastSync("CR_UPDATED", saved.getProjectId());
        return mapChangeRequests(List.of(saved), actor).get(0);
    }

    private record ShiftableSprintsPlan(
            int insertSprintNumber,
            LocalDate insertStartDate,
            LocalDate insertEndDate,
            String insertAfterSprintCode,
            LocalDate firstShiftableStartDate,
            boolean hasActiveLockedInProgressSprint,
            List<TechProjectSprint> shiftableSprints
    ) {}

    private boolean isSprintShiftable(
            TechProjectSprint sprint,
            Map<Long, List<TechProjectMilestone>> msBySprint,
            Map<Long, List<TechMilestoneTask>> tasksByMilestone) {
        String st = sprint.getStatus() != null ? sprint.getStatus() : "";
        if (!"PLANNED".equals(st) && !"IN_PROGRESS".equals(st)) {
            return false;
        }
        List<TechProjectMilestone> sMs = msBySprint.getOrDefault(sprint.getId(), List.of());
        for (TechProjectMilestone m : sMs) {
            if (m.getStatus() != null && m.getStatus() != MilestoneStatus.NOT_STARTED) {
                return false;
            }
            if (m.getCompletionPercent() != null && m.getCompletionPercent() > 0) {
                return false;
            }
            List<TechMilestoneTask> mTasks = tasksByMilestone.getOrDefault(m.getId(), List.of());
            for (TechMilestoneTask t : mTasks) {
                if (t.getStatus() != null && !"TODO".equals(t.getStatus())) {
                    return false;
                }
            }
        }
        return true;
    }

    private ShiftableSprintsPlan computeShiftableSprintsPlan(
            Long projectId,
            List<TechProjectSprint> existing,
            long spanDaysInclusive) {
        long safeSpan = Math.max(1L, spanDaysInclusive);
        LocalDate today = LocalDate.now(VN_ZONE);

        List<TechProjectMilestone> allMs = milestoneRepository.findByProjectIdOrderByDueDateAscIdAsc(projectId);
        Map<Long, List<TechProjectMilestone>> msBySprint = (allMs != null ? allMs : List.<TechProjectMilestone>of())
                .stream()
                .filter(m -> m.getSprintId() != null)
                .collect(Collectors.groupingBy(TechProjectMilestone::getSprintId));

        List<TechMilestoneTask> allTasks = taskRepository.findByProjectIdOrderByMilestoneIdAscIdAsc(projectId);
        Map<Long, List<TechMilestoneTask>> tasksByMilestone = (allTasks != null ? allTasks : List.<TechMilestoneTask>of())
                .stream()
                .filter(t -> t.getMilestoneId() != null)
                .collect(Collectors.groupingBy(TechMilestoneTask::getMilestoneId));

        int lastLockedIdx = -1;
        for (int i = 0; i < existing.size(); i++) {
            if (!isSprintShiftable(existing.get(i), msBySprint, tasksByMilestone)) {
                lastLockedIdx = i;
            }
        }

        boolean hasActiveLockedInProgress = false;
        for (int i = 0; i <= lastLockedIdx; i++) {
            if ("IN_PROGRESS".equals(existing.get(i).getStatus())) {
                hasActiveLockedInProgress = true;
                break;
            }
        }

        List<TechProjectSprint> shiftable = (lastLockedIdx + 1 < existing.size())
                ? new ArrayList<>(existing.subList(lastLockedIdx + 1, existing.size()))
                : List.of();

        if (shiftable.isEmpty()) {
            int nextNum = existing.isEmpty() ? 1 : existing.get(existing.size() - 1).getSprintNumber() + 1;
            LocalDate start = (existing.isEmpty() || existing.get(existing.size() - 1).getEndDate() == null)
                    ? today
                    : existing.get(existing.size() - 1).getEndDate().plusDays(1);
            if (start.isBefore(today)) start = today;
            LocalDate end = start.plusDays(safeSpan - 1L);
            String afterCode = existing.isEmpty() ? null : existing.get(existing.size() - 1).getSprintCode();
            return new ShiftableSprintsPlan(nextNum, start, end, afterCode, null, hasActiveLockedInProgress, List.of());
        }

        TechProjectSprint firstShiftable = shiftable.get(0);
        int insertNum = firstShiftable.getSprintNumber();
        TechProjectSprint lastLocked = lastLockedIdx >= 0 ? existing.get(lastLockedIdx) : null;
        String afterCode = lastLocked != null ? lastLocked.getSprintCode() : null;

        LocalDate insertStart;
        if (lastLocked != null && lastLocked.getEndDate() != null) {
            insertStart = lastLocked.getEndDate().plusDays(1);
        } else if (firstShiftable.getStartDate() != null) {
            insertStart = firstShiftable.getStartDate();
        } else {
            insertStart = today;
        }
        if (insertStart.isBefore(today)) insertStart = today;
        LocalDate insertEnd = insertStart.plusDays(safeSpan - 1L);

        return new ShiftableSprintsPlan(
                insertNum,
                insertStart,
                insertEnd,
                afterCode,
                firstShiftable.getStartDate(),
                hasActiveLockedInProgress,
                shiftable);
    }

    @Transactional(readOnly = true)
    public SprintDraftDto aiPlanCrSprint(Long crId, Integer durationWeeks, Long actorId) {
        User actor = requireUser(actorId);
        TechSalesChangeRequest cr = changeRequestRepository.findById(crId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Change Request ID: " + crId));
        TechProject project = requireProject(cr.getProjectId());
        requireCanManageAgile(project.getId(), actor);

        List<TechProjectSprint> existing = sprintRepository.findByProjectIdOrderBySprintNumberAsc(project.getId());
        int nextNum = existing.isEmpty() ? 1 : existing.get(existing.size() - 1).getSprintNumber() + 1;
        LocalDate nextStart = existing.isEmpty()
                ? LocalDate.now(VN_ZONE)
                : existing.get(existing.size() - 1).getEndDate().plusDays(1);
        if (nextStart.isBefore(LocalDate.now(VN_ZONE))) nextStart = LocalDate.now(VN_ZONE);

        ProjectRichContext richCtx = loadProjectRichContext(project);
        String existingSprintsSummary = existing.isEmpty()
                ? "Chưa có Sprint nào."
                : existing.stream()
                        .map(s -> "- " + s.getSprintCode() + " (" + s.getSprintType() + "): " + s.getName()
                                + (s.getGoal() != null && !s.getGoal().isBlank() ? " — " + s.getGoal() : ""))
                        .collect(Collectors.joining("\n"));

        int effectiveDurW = durationWeeks != null ? durationWeeks : 2;
        SprintDraftDto draft = agileAiService.planSingleCrSprint(
                nextNum,
                cr.getCrCode(),
                cr.getTitle(),
                cr.getDescription(),
                cr.getReqDocFileName(),
                cr.getReqDocExtractedText(),
                project.getProjectName(),
                richCtx.techStackText(),
                richCtx.projectDescription(),
                existingSprintsSummary,
                richCtx.documentsContext(),
                richCtx.docsCount(),
                richCtx.docsChars(),
                cr.getExtraEffortDays(),
                nextStart,
                effectiveDurW);

        long spanDays = (draft.getStartDate() != null && draft.getEndDate() != null)
                ? Math.max(1L, ChronoUnit.DAYS.between(draft.getStartDate(), draft.getEndDate()) + 1L)
                : Math.max(1, effectiveDurW) * 7L;
        ShiftableSprintsPlan plan = computeShiftableSprintsPlan(project.getId(), existing, spanDays);
        draft.setInsertSprintNumber(plan.insertSprintNumber());
        draft.setInsertStartDate(plan.insertStartDate());
        draft.setInsertEndDate(plan.insertEndDate());
        draft.setInsertAfterSprintCode(plan.insertAfterSprintCode());
        draft.setFirstShiftableStartDate(plan.firstShiftableStartDate());
        draft.setShiftableSprintsCount(plan.shiftableSprints().size());
        draft.setShiftableSprintCodes(plan.shiftableSprints().stream().map(TechProjectSprint::getSprintCode).toList());
        return draft;
    }

    @Transactional
    public SprintViewDto createOrMergeCrSprint(Long crId, CreateCrSprintRequest req, Long actorId) {
        User actor = requireUser(actorId);
        TechSalesChangeRequest cr = changeRequestRepository.findById(crId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy Change Request ID: " + crId));
        TechProject project = requireProject(cr.getProjectId());
        requireCanManageAgile(project.getId(), actor);

        if (!Set.of("CLIENT_APPROVED", "READY_FOR_SPRINT").contains(cr.getStatus())) {
            throw AppException.conflict("Chỉ tạo Sprint triển khai cho CR đã được khách hàng chấp thuận (READY_FOR_SPRINT).");
        }

        TechProjectSprint targetSprint;
        boolean insertedAndShifted = false;
        long appliedShiftDays = 0L;
        List<String> shiftedSprintCodes = List.of();

        if (req != null && req.getMergeIntoSprintId() != null) {
            targetSprint = sprintRepository.findById(req.getMergeIntoSprintId())
                    .orElseThrow(() -> AppException.notFound("Không tìm thấy Sprint đích ID: " + req.getMergeIntoSprintId()));
            if (!targetSprint.getProjectId().equals(project.getId()) || !"CHANGE_REQUEST".equals(targetSprint.getSprintType())
                    || !Set.of("PLANNED", "IN_PROGRESS").contains(targetSprint.getStatus())) {
                throw AppException.badRequest("Chỉ có thể gộp CR vào một Sprint CR đang mở (PLANNED / IN_PROGRESS) của cùng dự án.");
            }
            Integer existingW = milestoneRepository.sumWeightPercentBySprintIdExcluding(targetSprint.getId(), null);
            int curW = existingW != null ? existingW : 0;
            int addW = req.getMilestones() != null
                    ? req.getMilestones().stream().mapToInt(m -> m.getWeightPercent() != null ? m.getWeightPercent() : 0).sum()
                    : 0;
            if (curW + addW > 100) {
                throw AppException.badRequest("Tổng trọng số các mốc trong Sprint gộp vượt quá 100% (" + (curW + addW) + "%).");
            }
            if (cr.getExtraEffortDays() != null) {
                targetSprint.setPlannedEffortDays(targetSprint.getPlannedEffortDays().add(cr.getExtraEffortDays()));
                sprintRepository.save(targetSprint);
            }
        } else {
            List<TechProjectSprint> existing = sprintRepository.findByProjectIdOrderBySprintNumberAsc(project.getId());
            int durW = (req != null && req.getDurationWeeks() != null) ? Math.max(1, Math.min(4, req.getDurationWeeks())) : 2;

            if (req != null && req.getMilestones() != null) {
                int sumW = req.getMilestones().stream().mapToInt(m -> m.getWeightPercent() != null ? m.getWeightPercent() : 0).sum();
                if (sumW > 100) {
                    throw AppException.badRequest("Tổng trọng số Milestone trong Sprint CR không được vượt quá 100% (hiện " + sumW + "%).");
                }
            }

            boolean requestInsert = req != null && Boolean.TRUE.equals(req.getInsertImmediatelyAndShift());
            ShiftableSprintsPlan shiftPlan = requestInsert
                    ? computeShiftableSprintsPlan(project.getId(), existing, durW * 7L)
                    : null;
            boolean doInsertAndShift = shiftPlan != null && !shiftPlan.shiftableSprints().isEmpty();

            LocalDate defaultStart;
            if (doInsertAndShift) {
                defaultStart = shiftPlan.insertStartDate();
            } else {
                defaultStart = existing.isEmpty() || existing.get(existing.size() - 1).getEndDate() == null
                        ? LocalDate.now(VN_ZONE)
                        : existing.get(existing.size() - 1).getEndDate().plusDays(1);
                if (defaultStart.isBefore(LocalDate.now(VN_ZONE))) defaultStart = LocalDate.now(VN_ZONE);
            }

            LocalDate start = (req != null && req.getStartDate() != null) ? req.getStartDate() : defaultStart;
            LocalDate end = (req != null && req.getEndDate() != null) ? req.getEndDate() : start.plusDays(durW * 7L - 1);
            if (end.isBefore(start)) throw AppException.badRequest("Ngày kết thúc Sprint CR không được trước ngày bắt đầu.");

            BigDecimal effort = (req != null && req.getPlannedEffortDays() != null && req.getPlannedEffortDays().compareTo(BigDecimal.ZERO) > 0)
                    ? req.getPlannedEffortDays()
                    : (cr.getExtraEffortDays() != null && cr.getExtraEffortDays().compareTo(BigDecimal.ZERO) > 0 ? cr.getExtraEffortDays() : BigDecimal.TEN);

            int targetSprintNumber;
            String targetSprintCode;
            String targetSprintStatus;
            LocalDate maxOverallEndDate = end;

            if (doInsertAndShift) {
                LocalDate firstShiftableStart = shiftPlan.firstShiftableStartDate();
                long shiftDays = (firstShiftableStart != null)
                        ? Math.max(0L, ChronoUnit.DAYS.between(firstShiftableStart, end.plusDays(1)))
                        : Math.max(1L, ChronoUnit.DAYS.between(start, end) + 1L);

                // Cập nhật sprint_number theo thứ tự GIẢM DẦN & flush ngay từng dòng để không đụng UNIQUE KEY (project_id, sprint_number)
                List<TechProjectSprint> toShiftDesc = new ArrayList<>(shiftPlan.shiftableSprints());
                toShiftDesc.sort(Comparator.comparingInt(TechProjectSprint::getSprintNumber).reversed());
                for (TechProjectSprint sp : toShiftDesc) {
                    sp.setSprintNumber(sp.getSprintNumber() + 1);
                    if (shiftDays > 0) {
                        if (sp.getStartDate() != null) sp.setStartDate(sp.getStartDate().plusDays(shiftDays));
                        if (sp.getEndDate() != null) sp.setEndDate(sp.getEndDate().plusDays(shiftDays));
                    }
                    if ("IN_PROGRESS".equals(sp.getStatus())) {
                        sp.setStatus("PLANNED");
                    }
                    sprintRepository.saveAndFlush(sp);

                    if (sp.getEndDate() != null && sp.getEndDate().isAfter(maxOverallEndDate)) {
                        maxOverallEndDate = sp.getEndDate();
                    }

                    if (shiftDays > 0) {
                        List<TechProjectMilestone> spMs = milestoneRepository.findBySprintIdOrderByDueDateAscIdAsc(sp.getId());
                        if (spMs != null && !spMs.isEmpty()) {
                            for (TechProjectMilestone ms : spMs) {
                                if (ms.getDueDate() != null) {
                                    ms.setDueDate(ms.getDueDate().plusDays(shiftDays));
                                    milestoneRepository.save(ms);
                                }
                                List<TechMilestoneTask> msTasks = taskRepository.findByMilestoneIdOrderByIdAsc(ms.getId());
                                if (msTasks != null) {
                                    for (TechMilestoneTask t : msTasks) {
                                        if (t.getDueDate() != null) {
                                            t.setDueDate(t.getDueDate().plusDays(shiftDays));
                                            taskRepository.save(t);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                targetSprintNumber = shiftPlan.insertSprintNumber();
                long existingCrCount = existing.stream().filter(s -> "CHANGE_REQUEST".equals(s.getSprintType())).count();
                Set<String> usedCodes = existing.stream()
                        .map(TechProjectSprint::getSprintCode)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
                long crSeq = existingCrCount + 1;
                String candidateCode = "CR-SP-" + crSeq;
                while (usedCodes.contains(candidateCode)) {
                    crSeq++;
                    candidateCode = "CR-SP-" + crSeq;
                }
                targetSprintCode = candidateCode;
                targetSprintStatus = shiftPlan.hasActiveLockedInProgressSprint() ? "PLANNED" : "IN_PROGRESS";
                insertedAndShifted = true;
                appliedShiftDays = shiftDays;
                shiftedSprintCodes = shiftPlan.shiftableSprints().stream().map(TechProjectSprint::getSprintCode).toList();
            } else {
                targetSprintNumber = existing.isEmpty() ? 1 : existing.get(existing.size() - 1).getSprintNumber() + 1;
                targetSprintCode = "CR-SP-" + targetSprintNumber;
                targetSprintStatus = "IN_PROGRESS";
            }

            targetSprint = sprintRepository.save(TechProjectSprint.builder()
                    .projectId(project.getId())
                    .sprintNumber(targetSprintNumber)
                    .sprintCode(targetSprintCode)
                    .name(req != null && req.getName() != null && !req.getName().isBlank()
                            ? req.getName().trim() : ("Sprint " + targetSprintNumber + " (" + cr.getCrCode() + "): " + cr.getTitle()))
                    .goal(req != null && req.getGoal() != null ? req.getGoal().trim() : ("Triển khai & bàn giao " + cr.getCrCode()))
                    .sprintType("CHANGE_REQUEST")
                    .sourceChangeRequestId(cr.getId())
                    .durationWeeks(durW)
                    .startDate(start)
                    .endDate(end)
                    .plannedEffortDays(effort)
                    .status(targetSprintStatus)
                    .requiresClientAcceptance(true)
                    .aiGenerated(req != null && Boolean.TRUE.equals(req.getAiGenerated()))
                    .createdBy(actorId)
                    .build());

            if (project.getEndDate() == null || maxOverallEndDate.isAfter(project.getEndDate())) {
                project.setEndDate(maxOverallEndDate);
            }
            if (project.getStatus() == ProjectStatus.COMPLETED) {
                project.setStatus(ProjectStatus.IN_PROGRESS);
            }
            projectRepository.save(project);
        }

        if (req != null && req.getMilestones() != null) {
            for (MilestoneDraftDto md : req.getMilestones()) {
                if (md.getTitle() == null || md.getTitle().isBlank()) continue;
                milestoneRepository.save(TechProjectMilestone.builder()
                        .project(project)
                        .sprintId(targetSprint.getId())
                        .title(md.getTitle().trim())
                        .description(md.getDescription() != null ? md.getDescription().trim() : null)
                        .dueDate(md.getDueDate() != null ? md.getDueDate() : targetSprint.getEndDate())
                        .status(MilestoneStatus.NOT_STARTED)
                        .weightPercent(md.getWeightPercent() != null ? md.getWeightPercent() : 0)
                        .completionPercent(0)
                        .createdBy(actorId)
                        .build());
            }
        }

        cr.setTargetSprintId(targetSprint.getId());
        cr.setStatus("SCHEDULED_IN_SPRINT");
        changeRequestRepository.save(cr);

        if (cr.getSalesOwnerId() != null) {
            String shiftSuffix = insertedAndShifted
                    ? (" Đã chèn làm ngay vào vị trí #" + targetSprint.getSprintNumber()
                            + (appliedShiftDays > 0 ? " và tự lùi lịch +" + appliedShiftDays + " ngày cho " : " trước ")
                            + String.join(", ", shiftedSprintCodes) + ".")
                    : "";
            sendNotification(cr.getSalesOwnerId(), "SALES_CHANGE_REQUEST",
                    "Đã mở " + targetSprint.getSprintCode() + " triển khai CR " + cr.getCrCode(),
                    actor.getHoTen() + " đã khởi tạo " + targetSprint.getName() + " (" + targetSprint.getStartDate()
                            + " → " + targetSprint.getEndDate() + ") để triển khai CR " + cr.getCrCode() + "." + shiftSuffix,
                    "THONG_TIN", "/sales?tab=delivery");
        }

        broadcastSync("CR_SPRINT_CREATED", project.getId());
        Long finalSprintId = targetSprint.getId();
        return getProjectSprintBoard(project.getId(), actorId).getSprints().stream()
                .filter(s -> s.getId().equals(finalSprintId)).findFirst().orElse(null);
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // MODULE S5: LIVE DELIVERY VISIBILITY & 3-PARTY PROJECT MARGIN (B-10)
    // ═══════════════════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public Map<Long, ContractDeliveryStatusResponse> getDeliveryOverviewForSales(Long actorId) {
        User actor = requireUser(actorId);
        if (!isSalesMember(actor) && !isTechManager(actor) && !isFinanceMember(actor)
                && actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Bạn không có quyền xem tiến độ triển khai hợp đồng.");
        }

        List<TechProject> linked = projectRepository.findBySalesContractIdIsNotNullOrderByCreatedAtDesc();
        if (linked.isEmpty()) return Map.of();

        Map<Long, Map<String, Object>> contractMap = loadContractSalesInfoBatch(
                linked.stream().map(TechProject::getSalesContractId).collect(Collectors.toSet()));
        boolean isSalesEmployeeOnly = isSalesMember(actor) && actor.getRole() == Role.NHAN_VIEN;

        Map<Long, ContractDeliveryStatusResponse> result = new LinkedHashMap<>();
        LocalDate today = LocalDate.now(VN_ZONE);

        for (TechProject p : linked) {
            Map<String, Object> cInfo = contractMap.getOrDefault(p.getSalesContractId(), Map.of());
            Long ownerId = toLong(cInfo.get("owner_id"));
            if (isSalesEmployeeOnly && ownerId != null && !ownerId.equals(actorId)) continue;

            List<TechProjectMember> activeMembers = memberRepository.findByProjectIdAndIsActiveTrue(p.getId());
            String techLeadName = activeMembers.stream()
                    .filter(m -> m.getProjectRole() == ProjectRole.TECH_LEAD)
                    .findFirst()
                    .flatMap(m -> userRepository.findById(m.getUserId()).map(User::getHoTen))
                    .orElse("Chưa chỉ định");

            List<TechProjectSprint> sprints = sprintRepository.findByProjectIdOrderBySprintNumberAsc(p.getId());
            Map<Long, String> spCodeMap = sprints.stream().collect(Collectors.toMap(TechProjectSprint::getId, TechProjectSprint::getSprintCode, (a, b) -> a));
            List<TechProjectMilestone> milestones = milestoneRepository.findByProjectIdOrderByDueDateAscIdAsc(p.getId());

            int acceptedSprints = (int) sprints.stream().filter(s -> "CLIENT_ACCEPTED".equals(s.getStatus())).count();
            int completedMs = (int) milestones.stream().filter(m -> m.getStatus() == MilestoneStatus.COMPLETED).count();
            int overdueMs = (int) milestones.stream().filter(m -> TechMilestoneService.isMilestoneOverdue(m, today)).count();
            int dueSoonMs = (int) milestones.stream().filter(m -> TechMilestoneService.isMilestoneDueSoon(m, today)).count();
            int progress = computeOverallProgress(sprints, milestones);

            BigDecimal appHoursBd = worklogRepository.sumHoursByProjectIdAndStatus(p.getId(), WorklogApprovalStatus.APPROVED);
            double approvedHours = appHoursBd != null ? appHoursBd.doubleValue() : 0.0;
            double approvedManDays = round2(approvedHours / 8.0);
            Double burnPct = (p.getEstimatedEffortDays() != null && p.getEstimatedEffortDays().doubleValue() > 0)
                    ? round1((approvedManDays / p.getEstimatedEffortDays().doubleValue()) * 100.0) : null;

            String health;
            if (p.getStatus() == ProjectStatus.COMPLETED || (!sprints.isEmpty() && acceptedSprints == sprints.size())) {
                health = "DELIVERED";
            } else if (overdueMs > 0 || (p.getEndDate() != null && p.getEndDate().isBefore(today))) {
                health = "DELAYED";
            } else if (dueSoonMs > 0 || (burnPct != null && burnPct >= 85.0)) {
                health = "AT_RISK";
            } else {
                health = "ON_TRACK";
            }

            long openCrs = changeRequestRepository.findByProjectIdOrderByCreatedAtDesc(p.getId()).stream()
                    .filter(cr -> !Set.of("CLIENT_REJECTED", "CANCELLED", "SCHEDULED_IN_SPRINT").contains(cr.getStatus()))
                    .count();

            List<DeliveryMilestoneBriefDto> briefMs = milestones.stream().map(m -> DeliveryMilestoneBriefDto.builder()
                    .id(m.getId())
                    .sprintId(m.getSprintId())
                    .sprintCode(m.getSprintId() != null ? spCodeMap.get(m.getSprintId()) : null)
                    .title(m.getTitle())
                    .dueDate(m.getDueDate())
                    .status(m.getStatus().name())
                    .completionPercent(m.getCompletionPercent())
                    .build()).toList();

            result.put(p.getSalesContractId(), ContractDeliveryStatusResponse.builder()
                    .contractId(p.getSalesContractId())
                    .contractNumber(str(cInfo.get("contract_number")))
                    .projectId(p.getId())
                    .projectCode(p.getProjectCode())
                    .projectName(p.getProjectName())
                    .projectStatus(p.getStatus().name())
                    .techLeadName(techLeadName)
                    .teamSize(activeMembers.size())
                    .actualProgressPercent(progress)
                    .totalSprintsCount(sprints.size())
                    .acceptedSprintsCount(acceptedSprints)
                    .completedMilestonesCount(completedMs)
                    .totalMilestonesCount(milestones.size())
                    .overdueMilestonesCount(overdueMs)
                    .dueSoonMilestonesCount(dueSoonMs)
                    .approvedManDays(approvedManDays)
                    .estimatedEffortDays(p.getEstimatedEffortDays())
                    .effortBurnPercent(burnPct)
                    .deliveryHealth(health)
                    .openChangeRequestsCount(openCrs)
                    .milestones(briefMs)
                    .build());
        }
        return result;
    }

    @Transactional(readOnly = true)
    public ProjectCommercialContextResponse getProjectCommercialContext(Long projectId, Long actorId) {
        User actor = requireUser(actorId);
        TechProject project = requireProject(projectId);
        boolean isMember = memberRepository.existsByProjectIdAndUserIdAndIsActiveTrue(projectId, actorId);
        if (!isMember && !isTechMember(actor) && !isSalesMember(actor) && !isFinanceMember(actor)
                && actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN) {
            throw AppException.forbidden("Bạn không có quyền xem thông tin thương mại của dự án này.");
        }
        if (project.getSalesContractId() == null) {
            return null;
        }
        Map<String, Object> cInfo = loadContractSalesInfo(project.getSalesContractId());
        boolean showVal = canViewContractValue(actor);

        List<TechSalesChangeRequest> crs = changeRequestRepository.findByProjectIdOrderByCreatedAtDesc(projectId);
        BigDecimal origVal = toDecimal(cInfo.get("total_amount"));
        BigDecimal approvedCrFee = crs.stream()
                .filter(cr -> Boolean.TRUE.equals(cr.getAppliedToProject()) && cr.getEstimatedExtraFeeVnd() != null)
                .map(TechSalesChangeRequest::getEstimatedExtraFeeVnd)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalVal = (origVal != null ? origVal : BigDecimal.ZERO).add(approvedCrFee);

        BigDecimal appHoursBd = worklogRepository.sumHoursByProjectIdAndStatus(projectId, WorklogApprovalStatus.APPROVED);
        double approvedManDays = round2((appHoursBd != null ? appHoursBd.doubleValue() : 0.0) / 8.0);

        return ProjectCommercialContextResponse.builder()
                .projectId(projectId)
                .contractId(project.getSalesContractId())
                .contractNumber(str(cInfo.get("contract_number")))
                .customerName(str(cInfo.get("customer_name")))
                .salesOwnerName(str(cInfo.get("owner_name")))
                .salesOwnerEmail(str(cInfo.get("owner_email")))
                .signedDate(toLocalDate(cInfo.get("signed_date")))
                .contractEndDate(toLocalDate(cInfo.get("end_date")))
                .scope(str(cInfo.get("scope")))
                .paymentTerms(str(cInfo.get("payment_terms")))
                .contractFileUrl(showVal || isSalesMember(actor) ? str(cInfo.get("file_url")) : null)
                .originalContractValue(showVal ? origVal : null)
                .approvedCrExtraFeeVnd(showVal ? approvedCrFee : null)
                .totalContractValue(showVal ? totalVal : null)
                .contractValueVisible(showVal)
                .estimatedEffortDays(project.getEstimatedEffortDays())
                .approvedManDays(approvedManDays)
                .changeRequests(mapChangeRequests(crs, actor))
                .build();
    }

    @Transactional(readOnly = true)
    public List<ProjectMarginResponse> getProjectMargins(Long actorId) {
        User actor = requireUser(actorId);
        // Bảo mật B-10 nghiêm ngặt: chỉ CEO, Admin, Phòng Tài chính - Kế toán mới xem giá vốn nhân công & Biên Lợi nhuận %
        if (actor.getRole() != Role.CEO && actor.getRole() != Role.ADMIN && !isFinanceMember(actor)) {
            throw AppException.forbidden("Theo chính sách bảo mật B-10, chỉ CEO và Phòng Tài chính - Kế toán mới có quyền xem Báo cáo Biên Lợi nhuận Dự án.");
        }

        List<TechProject> projects = projectRepository.findBySalesContractIdIsNotNullOrderByCreatedAtDesc();
        if (projects.isEmpty()) return List.of();

        Map<Long, Map<String, Object>> contractMap = loadContractSalesInfoBatch(
                projects.stream().map(TechProject::getSalesContractId).collect(Collectors.toSet()));

        List<TechWorklog> allApprovedLogs = worklogRepository.findDepartmentWorklogsWithFilters(
                null, null, WorklogApprovalStatus.APPROVED, null, null);
        Map<Long, List<TechWorklog>> logsByProject = allApprovedLogs.stream()
                .collect(Collectors.groupingBy(w -> w.getProject().getId()));
        Set<Long> engIds = allApprovedLogs.stream().map(TechWorklog::getUserId).collect(Collectors.toSet());
        Map<Long, User> engMap = engIds.isEmpty() ? Map.of()
                : userRepository.findAllById(engIds).stream().collect(Collectors.toMap(User::getId, Function.identity()));

        List<ProjectMarginResponse> out = new ArrayList<>();
        for (TechProject p : projects) {
            Map<String, Object> cInfo = contractMap.getOrDefault(p.getSalesContractId(), Map.of());
            BigDecimal origRev = Optional.ofNullable(toDecimal(cInfo.get("total_amount"))).orElse(BigDecimal.ZERO);
            BigDecimal crRev = changeRequestRepository.findByProjectIdOrderByCreatedAtDesc(p.getId()).stream()
                    .filter(cr -> Boolean.TRUE.equals(cr.getAppliedToProject()) && cr.getEstimatedExtraFeeVnd() != null)
                    .map(TechSalesChangeRequest::getEstimatedExtraFeeVnd)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal totalRev = origRev.add(crRev);

            List<TechWorklog> pLogs = logsByProject.getOrDefault(p.getId(), List.of());
            double totalHours = 0.0;
            BigDecimal laborCost = BigDecimal.ZERO;
            for (TechWorklog w : pLogs) {
                double h = w.getHoursSpent() != null ? w.getHoursSpent().doubleValue() : 0.0;
                totalHours += h;
                User eng = engMap.get(w.getUserId());
                if (eng != null && h > 0) {
                    double monthly = (eng.getBaseSalary() != null ? eng.getBaseSalary() : 0.0)
                            + (eng.getAllowance() != null ? eng.getAllowance() : 0.0);
                    if (monthly > 0) {
                        laborCost = laborCost.add(BigDecimal.valueOf((monthly / STANDARD_HOURS_PER_MONTH) * h));
                    }
                }
            }
            laborCost = laborCost.setScale(0, RoundingMode.HALF_UP);
            BigDecimal grossProfit = totalRev.subtract(laborCost);
            Double marginPct = totalRev.compareTo(BigDecimal.ZERO) > 0
                    ? round1(grossProfit.multiply(BigDecimal.valueOf(100)).divide(totalRev, 2, RoundingMode.HALF_UP).doubleValue())
                    : null;
            String marginHealth = marginPct == null ? "WARNING"
                    : marginPct >= 40.0 ? "HEALTHY" : marginPct >= 20.0 ? "WARNING" : "CRITICAL";

            double manDays = round2(totalHours / 8.0);
            Double burnPct = (p.getEstimatedEffortDays() != null && p.getEstimatedEffortDays().doubleValue() > 0)
                    ? round1((manDays / p.getEstimatedEffortDays().doubleValue()) * 100.0) : null;

            List<TechProjectSprint> sprints = sprintRepository.findByProjectIdOrderBySprintNumberAsc(p.getId());
            List<TechProjectMilestone> milestones = milestoneRepository.findByProjectIdOrderByDueDateAscIdAsc(p.getId());

            out.add(ProjectMarginResponse.builder()
                    .projectId(p.getId())
                    .projectCode(p.getProjectCode())
                    .projectName(p.getProjectName())
                    .projectStatus(p.getStatus().name())
                    .contractId(p.getSalesContractId())
                    .contractNumber(str(cInfo.get("contract_number")))
                    .clientName(p.getClientName() != null ? p.getClientName() : str(cInfo.get("customer_name")))
                    .salesOwnerName(str(cInfo.get("owner_name")))
                    .originalContractValueVnd(origRev)
                    .approvedCrRevenueVnd(crRev)
                    .totalRevenueVnd(totalRev)
                    .cumulativeLaborCostVnd(laborCost)
                    .grossProfitVnd(grossProfit)
                    .grossMarginPercent(marginPct)
                    .marginHealth(marginHealth)
                    .approvedHours(round2(totalHours))
                    .approvedManDays(manDays)
                    .estimatedEffortDays(p.getEstimatedEffortDays())
                    .effortBurnPercent(burnPct)
                    .actualProgressPercent(computeOverallProgress(sprints, milestones))
                    .build());
        }
        return out;
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // INTERNAL HELPERS & AUTHORIZATION
    // ═══════════════════════════════════════════════════════════════════════════

    private Map<String, Object> loadHandoverCore(Long handoverId) {
        var rows = jdbc.queryForList("""
                SELECT h.id AS handover_id, h.contract_id, h.status AS handover_status,
                       d.ten_phong AS recipient_dept_name
                FROM sales_handovers h
                JOIN departments d ON d.id = h.recipient_department_id
                WHERE h.id = ?
                """, handoverId);
        if (rows.isEmpty()) throw AppException.notFound("Không tìm thấy phiếu bàn giao ID: " + handoverId);
        return rows.get(0);
    }

    private Map<Long, List<HandoverDocumentDto>> loadHandoverDocsBatch(List<Long> handoverIds) {
        if (handoverDocumentRepository == null || handoverIds == null || handoverIds.isEmpty()) return Map.of();
        List<TechSalesHandoverDocument> docs = handoverDocumentRepository.findByHandoverIdInOrderByCreatedAtAsc(handoverIds);
        if (docs == null || docs.isEmpty()) return Map.of();
        List<HandoverDocumentDto> mapped = mapHandoverDocs(docs);
        return mapped.stream().collect(Collectors.groupingBy(HandoverDocumentDto::getHandoverId, LinkedHashMap::new, Collectors.toList()));
    }

    private List<HandoverDocumentDto> mapHandoverDocs(List<TechSalesHandoverDocument> docs) {
        if (docs == null || docs.isEmpty()) return List.of();
        Set<Long> uids = docs.stream().map(TechSalesHandoverDocument::getUploadedBy).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, User> userMap = uids.isEmpty() ? Map.of()
                : userRepository.findAllById(uids).stream().collect(Collectors.toMap(User::getId, Function.identity()));
        return docs.stream().map(d -> {
            User uploader = d.getUploadedBy() != null ? userMap.get(d.getUploadedBy()) : null;
            return HandoverDocumentDto.builder()
                    .id(d.getId())
                    .handoverId(d.getHandoverId())
                    .contractId(d.getContractId())
                    .originDept(d.getOriginDept())
                    .docCategory(d.getDocCategory())
                    .fileName(d.getFileName())
                    .contentType(d.getContentType())
                    .fileSizeBytes(d.getFileSizeBytes() != null ? d.getFileSizeBytes() : 0L)
                    .extractedCharCount(d.getExtractedCharCount() != null ? d.getExtractedCharCount() : 0)
                    .scannedPdf(Boolean.TRUE.equals(d.getScannedPdf()))
                    .note(d.getNote())
                    .uploadedBy(d.getUploadedBy())
                    .uploadedByName(uploader != null ? uploader.getHoTen() : null)
                    .createdAt(d.getCreatedAt())
                    .build();
        }).toList();
    }

    private static String normalizeDocCategory(String raw, String originDept) {
        if (raw != null && !raw.isBlank()) {
            String upper = raw.trim().toUpperCase(Locale.ROOT);
            if (Set.of("SCOPE_BRD", "TECH_SRS", "ARCHITECTURE", "OTHER").contains(upper)) {
                return upper;
            }
        }
        return "TECHNICAL".equals(originDept) ? "TECH_SRS" : "SCOPE_BRD";
    }

    private Map<String, Object> loadAcceptedTechHandover(Long handoverId) {
        var rows = jdbc.queryForList("""
                SELECT h.id AS handover_id, h.contract_id, h.status AS handover_status,
                       d.ten_phong AS recipient_dept_name,
                       k.contract_number, k.status AS contract_status, k.signed_date, k.end_date,
                       k.scope, k.milestones, k.payment_terms, k.implementation_notes,
                       q.total_amount, o.title AS opportunity_title, o.requirements AS opportunity_requirements,
                       c.id AS customer_id, c.name AS customer_name, c.owner_id AS sales_owner_id,
                       (SELECT r.effort_days FROM sales_technical_reviews r WHERE r.quotation_id = q.id AND r.approved = TRUE ORDER BY r.id DESC LIMIT 1) AS est_effort_days
                FROM sales_handovers h
                JOIN departments d ON d.id = h.recipient_department_id
                JOIN sales_contracts k ON k.id = h.contract_id
                JOIN sales_quotations q ON q.id = k.quotation_id
                JOIN sales_opportunities o ON o.id = q.opportunity_id
                JOIN sales_customers c ON c.id = o.customer_id
                WHERE h.id = ?
                """, handoverId);
        if (rows.isEmpty()) throw AppException.notFound("Không tìm thấy phiếu bàn giao ID: " + handoverId);
        var h = rows.get(0);
        if (!"TECHNICAL".equals(SalesAccess.kind(str(h.get("recipient_dept_name"))))) {
            throw AppException.badRequest("Phiếu bàn giao này không dành cho Phòng Công nghệ.");
        }
        if (!"ACCEPTED".equals(str(h.get("handover_status")))) {
            throw AppException.conflict("Vui lòng bấm 'Tiếp nhận' phiếu bàn giao trước khi khởi tạo Dự án Công nghệ.");
        }
        if (!"CONFIRMED".equals(str(h.get("contract_status")))) {
            throw AppException.conflict("Chỉ khởi tạo Dự án cho Hợp đồng đã được xác nhận bản ký (CONFIRMED).");
        }
        return h;
    }

    private Map<String, Object> loadContractSalesInfo(Long contractId) {
        var rows = jdbc.queryForList("""
                SELECT k.id, k.contract_number, k.signed_date, k.end_date, k.scope, k.payment_terms, k.file_url,
                       q.total_amount, c.id AS customer_id, c.name AS customer_name, c.department_id, c.owner_id,
                       u.ho_ten AS owner_name, u.email AS owner_email
                FROM sales_contracts k
                JOIN sales_quotations q ON q.id = k.quotation_id
                JOIN sales_opportunities o ON o.id = q.opportunity_id
                JOIN sales_customers c ON c.id = o.customer_id
                JOIN users u ON u.id = c.owner_id
                WHERE k.id = ?
                """, contractId);
        return rows.isEmpty() ? Map.of() : rows.get(0);
    }

    private Map<Long, Map<String, Object>> loadContractSalesInfoBatch(Collection<Long> contractIds) {
        if (contractIds == null || contractIds.isEmpty()) return Map.of();
        String placeholders = contractIds.stream().map(x -> "?").collect(Collectors.joining(","));
        var rows = jdbc.queryForList("""
                SELECT k.id, k.contract_number, k.signed_date, k.end_date, k.scope, k.payment_terms, k.file_url,
                       q.total_amount, c.id AS customer_id, c.name AS customer_name, c.department_id, c.owner_id,
                       u.ho_ten AS owner_name, u.email AS owner_email
                FROM sales_contracts k
                JOIN sales_quotations q ON q.id = k.quotation_id
                JOIN sales_opportunities o ON o.id = q.opportunity_id
                JOIN sales_customers c ON c.id = o.customer_id
                JOIN users u ON u.id = c.owner_id
                WHERE k.id IN (""" + placeholders + ")", contractIds.toArray());
        Map<Long, Map<String, Object>> map = new HashMap<>();
        for (var r : rows) {
            map.put(toLong(r.get("id")), r);
        }
        return map;
    }

    private List<ChangeRequestResponse> mapChangeRequests(List<TechSalesChangeRequest> list, User viewer) {
        if (list.isEmpty()) return List.of();
        boolean showFee = canViewContractValue(viewer) || isSalesMember(viewer);
        Set<Long> projIds = list.stream().map(TechSalesChangeRequest::getProjectId).collect(Collectors.toSet());
        Set<Long> contractIds = list.stream().map(TechSalesChangeRequest::getSalesContractId).collect(Collectors.toSet());
        Set<Long> sprintIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        for (var cr : list) {
            if (cr.getSourceSprintId() != null) sprintIds.add(cr.getSourceSprintId());
            if (cr.getTargetSprintId() != null) sprintIds.add(cr.getTargetSprintId());
            if (cr.getRequestedBy() != null) userIds.add(cr.getRequestedBy());
            if (cr.getTechEstimatorId() != null) userIds.add(cr.getTechEstimatorId());
            if (cr.getSalesOwnerId() != null) userIds.add(cr.getSalesOwnerId());
            if (cr.getDecidedBy() != null) userIds.add(cr.getDecidedBy());
        }
        Map<Long, TechProject> projMap = projectRepository.findAllById(projIds).stream().collect(Collectors.toMap(TechProject::getId, Function.identity()));
        Map<Long, Map<String, Object>> contractMap = loadContractSalesInfoBatch(contractIds);
        Map<Long, TechProjectSprint> spMap = sprintIds.isEmpty() ? Map.of()
                : sprintRepository.findAllById(sprintIds).stream().collect(Collectors.toMap(TechProjectSprint::getId, Function.identity()));
        Map<Long, User> userMap = userIds.isEmpty() ? Map.of()
                : userRepository.findAllById(userIds).stream().collect(Collectors.toMap(User::getId, Function.identity()));

        return list.stream().map(cr -> {
            TechProject p = projMap.get(cr.getProjectId());
            Map<String, Object> cInfo = contractMap.getOrDefault(cr.getSalesContractId(), Map.of());
            return ChangeRequestResponse.builder()
                    .id(cr.getId())
                    .crCode(cr.getCrCode())
                    .projectId(cr.getProjectId())
                    .projectCode(p != null ? p.getProjectCode() : null)
                    .projectName(p != null ? p.getProjectName() : null)
                    .salesContractId(cr.getSalesContractId())
                    .contractNumber(str(cInfo.get("contract_number")))
                    .customerName(str(cInfo.get("customer_name")))
                    .sourceSprintId(cr.getSourceSprintId())
                    .sourceSprintCode(cr.getSourceSprintId() != null && spMap.containsKey(cr.getSourceSprintId()) ? spMap.get(cr.getSourceSprintId()).getSprintCode() : null)
                    .targetSprintId(cr.getTargetSprintId())
                    .targetSprintCode(cr.getTargetSprintId() != null && spMap.containsKey(cr.getTargetSprintId()) ? spMap.get(cr.getTargetSprintId()).getSprintCode() : null)
                    .originDept(cr.getOriginDept())
                    .title(cr.getTitle())
                    .description(cr.getDescription())
                    .hasReqDoc(cr.getReqDocFileName() != null && !cr.getReqDocFileName().isBlank())
                    .reqDocFileName(cr.getReqDocFileName())
                    .reqDocFileSize(cr.getReqDocFileSize())
                    .reqDocCharCount(cr.getReqDocCharCount() != null ? cr.getReqDocCharCount() : 0)
                    .reqDocScannedPdf(Boolean.TRUE.equals(cr.getReqDocScannedPdf()))
                    .reasonCategory(cr.getReasonCategory())
                    .extraEffortDays(cr.getExtraEffortDays())
                    .scheduleImpactDays(cr.getScheduleImpactDays())
                    .techAssessmentNote(cr.getTechAssessmentNote())
                    .estimatedExtraFeeVnd(showFee ? cr.getEstimatedExtraFeeVnd() : null)
                    .feeVisible(showFee)
                    .status(cr.getStatus())
                    .requestedBy(cr.getRequestedBy())
                    .requestedByName(userMap.containsKey(cr.getRequestedBy()) ? userMap.get(cr.getRequestedBy()).getHoTen() : null)
                    .techEstimatorName(cr.getTechEstimatorId() != null && userMap.containsKey(cr.getTechEstimatorId()) ? userMap.get(cr.getTechEstimatorId()).getHoTen() : null)
                    .salesOwnerId(cr.getSalesOwnerId())
                    .salesOwnerName(cr.getSalesOwnerId() != null && userMap.containsKey(cr.getSalesOwnerId()) ? userMap.get(cr.getSalesOwnerId()).getHoTen() : null)
                    .salesNote(cr.getSalesNote())
                    .clientApprovalEvidence(cr.getClientApprovalEvidence())
                    .appliedToProject(Boolean.TRUE.equals(cr.getAppliedToProject()))
                    .decidedByName(cr.getDecidedBy() != null && userMap.containsKey(cr.getDecidedBy()) ? userMap.get(cr.getDecidedBy()).getHoTen() : null)
                    .decidedAt(cr.getDecidedAt())
                    .createdAt(cr.getCreatedAt())
                    .build();
        }).toList();
    }

    private List<MilestoneTaskDto> mapTasksForProject(Long projectId, List<TechMilestoneTask> tasks) {
        Set<Long> uids = new HashSet<>();
        tasks.forEach(t -> {
            if (t.getAssigneeId() != null) uids.add(t.getAssigneeId());
            if (t.getReviewedBy() != null) uids.add(t.getReviewedBy());
        });
        Map<Long, User> userMap = uids.isEmpty() ? Map.of()
                : userRepository.findAllById(uids).stream().collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, String> roleMap = memberRepository.findByProjectIdAndIsActiveTrue(projectId).stream()
                .collect(Collectors.toMap(TechProjectMember::getUserId, m -> m.getProjectRole().name(), (a, b) -> a));
        Map<Long, TaskWorklogStat> worklogStats = loadTaskWorklogStats(
                tasks.stream().map(TechMilestoneTask::getId).filter(Objects::nonNull).toList());
        return tasks.stream().map(t -> mapTaskDto(t, userMap, roleMap, worklogStats)).toList();
    }

    private record TaskWorklogStat(BigDecimal loggedHours, int worklogCount) {}

    private Map<Long, TaskWorklogStat> loadTaskWorklogStats(Collection<Long> taskIds) {
        if (taskIds == null || taskIds.isEmpty()) return Map.of();
        List<Object[]> rows = worklogRepository.summarizeLoggedHoursByTaskIds(taskIds);
        if (rows == null || rows.isEmpty()) return Map.of();
        Map<Long, TaskWorklogStat> stats = new HashMap<>();
        for (Object[] row : rows) {
            if (row == null || row.length < 3 || row[0] == null) continue;
            Long taskId = toLong(row[0]);
            if (taskId == null) continue;
            BigDecimal hrs = toDecimal(row[1]);
            int cnt = row[2] instanceof Number n ? n.intValue() : 0;
            stats.put(taskId, new TaskWorklogStat(hrs != null ? hrs : BigDecimal.ZERO, cnt));
        }
        return stats;
    }

    private MilestoneTaskDto mapTaskDto(TechMilestoneTask t, Map<Long, User> userMap, Map<Long, String> roleInProject,
                                        Map<Long, TaskWorklogStat> worklogStats) {
        User assignee = t.getAssigneeId() != null ? userMap.get(t.getAssigneeId()) : null;
        User reviewer = t.getReviewedBy() != null ? userMap.get(t.getReviewedBy()) : null;
        TaskWorklogStat stat = (t.getId() != null && worklogStats != null) ? worklogStats.get(t.getId()) : null;
        return MilestoneTaskDto.builder()
                .id(t.getId())
                .milestoneId(t.getMilestoneId())
                .projectId(t.getProjectId())
                .assigneeId(t.getAssigneeId())
                .assigneeName(assignee != null ? assignee.getHoTen() : null)
                .assigneeRole(t.getAssigneeId() != null ? roleInProject.get(t.getAssigneeId()) : null)
                .title(t.getTitle())
                .description(t.getDescription())
                .requiredRole(t.getRequiredRole())
                .priority(t.getPriority())
                .estimatedHours(t.getEstimatedHours())
                .loggedHours(stat != null ? stat.loggedHours() : BigDecimal.ZERO)
                .worklogCount(stat != null ? stat.worklogCount() : 0)
                .dueDate(t.getDueDate())
                .status(t.getStatus())
                .deliverableUrl(t.getDeliverableUrl())
                .employeeNote(t.getEmployeeNote())
                .aiGenerated(Boolean.TRUE.equals(t.getAiGenerated()))
                .aiAssignmentReason(t.getAiAssignmentReason())
                .submittedForReviewAt(t.getSubmittedForReviewAt())
                .reviewedBy(t.getReviewedBy())
                .reviewedByName(reviewer != null ? reviewer.getHoTen() : null)
                .reviewedAt(t.getReviewedAt())
                .reviewNote(t.getReviewNote())
                .createdAt(t.getCreatedAt())
                .build();
    }

    private void validateSprintDraftsModelB(List<SprintDraftDto> drafts) {
        for (int i = 0; i < drafts.size(); i++) {
            SprintDraftDto sd = drafts.get(i);
            if (sd.getMilestones() != null) {
                int wSum = sd.getMilestones().stream().mapToInt(m -> m.getWeightPercent() != null ? m.getWeightPercent() : 0).sum();
                if (wSum > 100) {
                    throw AppException.badRequest("Sprint " + (i + 1) + " (" + nonBlank(sd.getName(), "Sprint")
                            + ") có tổng trọng số Milestone bằng " + wSum + "% (vượt quá 100%).");
                }
            }
        }
    }

    public static int computeSingleSprintProgress(TechProjectSprint sp, List<TechProjectMilestone> milestones) {
        if ("CLIENT_ACCEPTED".equals(sp.getStatus())) return 100;
        if (milestones == null || milestones.isEmpty()) return 0;
        Integer p = TechMilestoneService.calculateActualProgressPercent(milestones);
        return p != null ? p : 0;
    }

    public static int computeOverallProgress(List<TechProjectSprint> sprints, List<TechProjectMilestone> allMilestones) {
        if (sprints == null || sprints.isEmpty()) {
            return Optional.ofNullable(TechMilestoneService.calculateActualProgressPercent(allMilestones)).orElse(0);
        }
        Map<Long, List<TechProjectMilestone>> bySprint = allMilestones.stream()
                .filter(m -> m.getSprintId() != null)
                .collect(Collectors.groupingBy(TechProjectMilestone::getSprintId));
        double wSum = 0.0, eSum = 0.0;
        for (TechProjectSprint sp : sprints) {
            double eff = sp.getPlannedEffortDays() != null && sp.getPlannedEffortDays().doubleValue() > 0
                    ? sp.getPlannedEffortDays().doubleValue() : 10.0;
            int p = computeSingleSprintProgress(sp, bySprint.getOrDefault(sp.getId(), List.of()));
            wSum += p * eff;
            eSum += eff;
        }
        return eSum > 0 ? (int) Math.round(wSum / eSum) : 0;
    }

    private boolean isProjectTechLead(Long projectId, Long userId) {
        return memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(projectId, userId)
                .map(m -> m.getProjectRole() == ProjectRole.TECH_LEAD)
                .orElse(false);
    }

    private boolean canManageAgile(Long projectId, User actor) {
        return actor.getRole() == Role.ADMIN || isTechManager(actor) || isProjectTechLead(projectId, actor.getId());
    }

    private void requireCanManageAgile(Long projectId, User actor) {
        if (!canManageAgile(projectId, actor)) {
            throw AppException.forbidden("Chỉ Tech Lead của dự án, Trưởng phòng hoặc Giám đốc Phòng Công nghệ mới được thực hiện thao tác này.");
        }
    }

    private boolean canViewContractValue(User u) {
        if (u.getRole() == Role.CEO || u.getRole() == Role.ADMIN) return true;
        if (isFinanceMember(u)) return true;
        return u.getRole() == Role.GIAM_DOC_PHONG_BAN && isTechMember(u);
    }

    private boolean isTechMember(User u) {
        return u.getDepartmentId() != null && handoffService.isTechDepartment(u.getDepartmentId());
    }

    private boolean isTechManager(User u) {
        return isTechMember(u) && (u.getRole() == Role.TRUONG_PHONG || u.getRole() == Role.GIAM_DOC_PHONG_BAN);
    }

    private boolean isFinanceMember(User u) {
        Long finDeptId = financeAccess.financeDepartmentId().orElse(null);
        return finDeptId != null && finDeptId.equals(u.getDepartmentId());
    }

    private boolean isSalesMember(User u) {
        if (u.getDepartmentId() == null) return false;
        return departmentRepository.findById(u.getDepartmentId())
                .map(d -> "SALES".equals(SalesAccess.kind(d.getTenPhong())))
                .orElse(false);
    }

    private User requireUser(Long id) {
        return userRepository.findById(id).orElseThrow(() -> AppException.notFound("Không tìm thấy người dùng ID: " + id));
    }

    private TechProject requireProject(Long id) {
        return projectRepository.findById(id).orElseThrow(() -> AppException.notFound("Không tìm thấy Dự án Công nghệ ID: " + id));
    }

    private void notifyProjectLeadsAndManagers(Long projectId, Long excludeUserId, String type, String title, String body) {
        Set<Long> targets = new HashSet<>();
        memberRepository.findByProjectIdAndIsActiveTrue(projectId).stream()
                .filter(m -> m.getProjectRole() == ProjectRole.TECH_LEAD)
                .map(TechProjectMember::getUserId)
                .forEach(targets::add);
        Long techDeptId = handoffService.findTechDepartmentId();
        if (techDeptId != null) {
            userRepository.findByDepartmentId(techDeptId).stream()
                    .filter(u -> Boolean.TRUE.equals(u.getActive())
                            && (u.getRole() == Role.TRUONG_PHONG || u.getRole() == Role.GIAM_DOC_PHONG_BAN))
                    .map(User::getId)
                    .forEach(targets::add);
        }
        targets.remove(excludeUserId);
        for (Long uid : targets) {
            User target = userRepository.findById(uid).orElse(null);
            if (target == null) continue;
            String link = target.getRole() == Role.GIAM_DOC_PHONG_BAN ? "/director/tech-projects/" + projectId
                    : target.getRole() == Role.TRUONG_PHONG ? "/manager/tech-projects/" + projectId
                    : "/employee/my-projects/" + projectId;
            sendNotification(uid, type, title, body, "THONG_TIN", link);
        }
    }

    private void sendNotification(Long userId, String type, String title, String content, String level, String link) {
        if (notificationService == null || userId == null) return;
        try {
            notificationService.createNotification(userId, type, title, content, level, link);
        } catch (Exception e) {
            log.warn("[Tech-Sales] Không thể gửi thông báo tới user {}: {}", userId, e.getMessage());
        }
    }

    private void broadcastSync(String action, Long projectId) {
        if (notificationService == null) return;
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("domain", "TECH_SALES");
            payload.put("action", action);
            payload.put("projectId", projectId != null ? projectId : 0L);
            notificationService.broadcastTopic("/topic/tech-updates", payload);
        } catch (Exception ignored) {}
    }

    private int queryCount(String sql, Object... args) {
        try {
            Integer c = jdbc.queryForObject(sql, Integer.class, args);
            return c != null ? c : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private String serializeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "[]";
        }
    }

    private static LocalDateTime nowVn() {
        return LocalDateTime.now(VN_ZONE);
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static Long toLong(Object o) {
        return o instanceof Number n ? n.longValue() : null;
    }

    private static BigDecimal toDecimal(Object o) {
        if (o == null) return null;
        if (o instanceof BigDecimal bd) return bd;
        if (o instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        try { return new BigDecimal(String.valueOf(o)); } catch (Exception e) { return null; }
    }

    private static LocalDate toLocalDate(Object o) {
        if (o == null) return null;
        if (o instanceof LocalDate ld) return ld;
        if (o instanceof java.sql.Date d) return d.toLocalDate();
        try { return LocalDate.parse(String.valueOf(o).substring(0, 10)); } catch (Exception e) { return null; }
    }

    private static String nonBlank(String s, String fallback) {
        return (s != null && !s.isBlank()) ? s.trim() : fallback;
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static final java.util.regex.Pattern VALID_URL_DOMAIN_PATTERN =
            java.util.regex.Pattern.compile("^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,}$", java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern VALID_IPV4_PATTERN =
            java.util.regex.Pattern.compile("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$");

    private static String validateClientEvidence(String raw, String fieldLabel) {
        String clean = raw != null ? raw.trim() : "";
        if (clean.isEmpty()) {
            throw AppException.badRequest("Vui lòng nhập " + fieldLabel + " (đoạn mô tả biên bản/email xác nhận hoặc đường link tài liệu).");
        }
        if (clean.length() < 5) {
            throw AppException.badRequest(fieldLabel + " cần tối thiểu 5 ký tự có nghĩa.");
        }
        if (clean.length() > 1000) {
            throw AppException.badRequest(fieldLabel + " tối đa 1.000 ký tự.");
        }
        long alnumCount = clean.codePoints().filter(Character::isLetterOrDigit).count();
        if (alnumCount < 3) {
            throw AppException.badRequest(fieldLabel + " cần có nội dung chữ hoặc số rõ ràng (không chỉ gồm ký tự đặc biệt).");
        }
        String lower = clean.toLowerCase(Locale.ROOT);
        if ((lower.startsWith("http://") || lower.startsWith("https://"))
                && clean.chars().noneMatch(Character::isWhitespace)) {
            validateAndNormalizeHttpUrl(clean, fieldLabel);
        }
        return clean;
    }

    private static String validateAndNormalizeHttpUrl(String url, String fieldLabel) {
        if (url == null || url.trim().isEmpty()) return null;
        String clean = url.trim();
        String lower = clean.toLowerCase(Locale.ROOT);
        if (clean.length() > 500
                || clean.chars().anyMatch(Character::isWhitespace)
                || !(lower.startsWith("http://") || lower.startsWith("https://"))) {
            throw AppException.badRequest(fieldLabel + " phải là đường link hợp lệ bắt đầu bằng http:// hoặc https:// (VD: https://github.com/..., https://figma.com/...), hoặc để trống.");
        }
        try {
            java.net.URI uri = java.net.URI.create(clean);
            String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
            String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";
            if (!("http".equals(scheme) || "https".equals(scheme)) || host.isBlank()) {
                throw new IllegalArgumentException("invalid host");
            }
            boolean validHost = "localhost".equals(host) || VALID_URL_DOMAIN_PATTERN.matcher(host).matches();
            if (!validHost) {
                java.util.regex.Matcher m = VALID_IPV4_PATTERN.matcher(host);
                if (m.matches()) {
                    validHost = true;
                    for (int i = 1; i <= 4; i++) {
                        int oct = Integer.parseInt(m.group(i));
                        if (oct < 0 || oct > 255) {
                            validHost = false;
                            break;
                        }
                    }
                }
            }
            if (!validHost) {
                throw new IllegalArgumentException("invalid domain");
            }
            return clean;
        } catch (IllegalArgumentException ex) {
            throw AppException.badRequest(fieldLabel + " không đúng định dạng đường link hợp lệ (cần có http:// hoặc https:// và tên miền hợp lệ, VD: https://github.com/...).");
        }
    }
}
