package com.hrm.config;

import com.hrm.common.entity.Department;
import com.hrm.common.entity.User;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.tech.entity.*;
import com.hrm.tech.repository.*;
import com.hrm.techsales.entity.TechMilestoneTask;
import com.hrm.techsales.entity.TechProjectSprint;
import com.hrm.techsales.entity.TechSalesChangeRequest;
import com.hrm.techsales.repository.TechMilestoneTaskRepository;
import com.hrm.techsales.repository.TechProjectSprintRepository;
import com.hrm.techsales.repository.TechSalesChangeRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Seeder dữ liệu chuẩn Agile Scrum (Sprint -> Milestone -> DoD -> Task -> Worklog)
 * cho Phòng Công nghệ — idempotent 100% và tự động tính mốc thời gian tương đối theo
 * ngày hiện tại để mọi thành viên pull code về đều có dữ liệu đồng bộ, không quá hạn.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TechDepartmentDataSeeder {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String PROJECT_CODE = "PRJ-KD-2026-000001";
    private static final String CONTRACT_NUMBER = "KD-2026-000001";
    private static final String CR_CODE = "CR-2026-0001";
    private static final DateTimeFormatter VN_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final JdbcTemplate jdbcTemplate;
    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final TechProjectRepository techProjectRepository;
    private final TechProjectMemberRepository techProjectMemberRepository;
    private final TechProjectMilestoneRepository techProjectMilestoneRepository;
    private final TechMilestoneDodItemRepository techMilestoneDodItemRepository;
    private final TechWorklogRepository techWorklogRepository;
    private final TechProjectSprintRepository techProjectSprintRepository;
    private final TechMilestoneTaskRepository techMilestoneTaskRepository;
    private final TechSalesChangeRequestRepository techSalesChangeRequestRepository;
    private final TechProjectDocumentRepository techProjectDocumentRepository;
    private final TechProjectEnvironmentRepository techProjectEnvironmentRepository;
    private final TechDeploymentLogRepository techDeploymentLogRepository;
    private final TechMentorshipProgramRepository techMentorshipProgramRepository;
    private final TechSkillRepository techSkillRepository;

    /**
     * Dọn sạch các dự án mẫu cũ chưa áp dụng quy trình Sprint (PRJ-HRM-AI, PRJ-ECOMMERCE, PRJ-FINTECH)
     * CHỈ KHI dự án đó không có bất kỳ Sprint nào trong tech_project_sprints.
     */
    @Transactional
    public void cleanupLegacyNonSprintSeedProjects() {
        List<Long> legacyIds = jdbcTemplate.queryForList("""
                SELECT p.id
                FROM tech_projects p
                WHERE p.project_code IN ('PRJ-HRM-AI', 'PRJ-ECOMMERCE', 'PRJ-FINTECH')
                  AND NOT EXISTS (
                      SELECT 1 FROM tech_project_sprints s WHERE s.project_id = p.id
                  )
                """, Long.class);

        if (legacyIds.isEmpty()) {
            return;
        }

        for (Long projectId : legacyIds) {
            jdbcTemplate.update(
                    "DELETE FROM tech_deployment_logs WHERE environment_id IN (SELECT id FROM tech_project_environments WHERE project_id = ?)",
                    projectId);
            jdbcTemplate.update("DELETE FROM tech_project_environments WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tech_project_documents WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tech_project_staffing_requests WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tech_worklogs WHERE project_id = ?", projectId);
            jdbcTemplate.update(
                    "DELETE FROM tech_milestone_dod_items WHERE milestone_id IN (SELECT id FROM tech_project_milestones WHERE project_id = ?)",
                    projectId);
            jdbcTemplate.update("DELETE FROM tech_milestone_tasks WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tech_project_milestones WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tech_project_sprints WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tech_project_members WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tech_sales_change_requests WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM chat_groups WHERE tech_project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tech_projects WHERE id = ?", projectId);
        }

        log.info("[Seed][Tech] Đã dọn {} dự án cũ chưa áp dụng quy trình Sprint (ids={}).", legacyIds.size(), legacyIds);
    }

    /**
     * Đồng bộ dự án chuẩn Agile Scrum PRJ-KD-2026-000001 (Thương mại điện tử Hoàng Long)
     * cùng toàn bộ 6 Sprints, 19 Milestones, 8 DoD, 21 Tasks, 12 Worklogs, 1 Change Request,
     * Tài liệu Kiến trúc, Môi trường Staging, Nhật ký Deploy, Mentorship và Nhóm Thảo luận.
     */
    @Transactional
    public void seedTechAgileDemoData() {
        LocalDate today = LocalDate.now(VN_ZONE);
        LocalDateTime now = LocalDateTime.now(VN_ZONE);

        User tpKt = userRepository.findByEmail("truongphong_kt@hrm.vn")
                .or(() -> userRepository.findByEmail("giamdocphong@hrm.vn"))
                .orElse(null);
        User gdTech = userRepository.findByEmail("giamdocphong@hrm.vn").orElse(tpKt);
        User devNam = userRepository.findByEmail("dev_nam@hrm.vn").orElse(null);
        User devLan = userRepository.findByEmail("dev_lan@hrm.vn").orElse(null);
        User testerHung = userRepository.findByEmail("tester_hung@hrm.vn").orElse(null);
        User devBao = userRepository.findByEmail("lehuutuongpc3467@gmail.com")
                .or(() -> userRepository.findByEmail("dev_bao@hrm.vn"))
                .orElse(devNam);
        User salesMgr = userRepository.findByEmail("manager@sales.example.test").orElse(tpKt);
        User salesEmpA = userRepository.findByEmail("employee-a@sales.example.test").orElse(salesMgr);

        if (tpKt == null || devNam == null || devLan == null || testerHung == null) {
            log.warn("[Seed][Tech] Thiếu tài khoản kỹ thuật mẫu, bỏ qua seed dữ liệu Agile.");
            return;
        }

        Long techDeptId = departmentRepository.findByTenPhong("Công nghệ")
                .or(() -> departmentRepository.findByTenPhong("Kỹ thuật"))
                .map(Department::getId)
                .orElse(tpKt.getDepartmentId());

        // 1. Bảo đảm chuỗi liên kết thương mại Hoàng Long (Báo giá rev 3 -> HĐ KD-2026-000001 -> Bàn giao)
        Long[] contractAndHandover = ensureHoangLongCommercialLinkage(today, now, techDeptId, tpKt, salesMgr, salesEmpA);
        Long salesContractId = contractAndHandover[0];
        Long salesHandoverId = contractAndHandover[1];

        // 2. Tạo dự án PRJ-KD-2026-000001 nếu chưa tồn tại
        TechProject project = techProjectRepository.findByProjectCode(PROJECT_CODE).orElse(null);
        if (project == null) {
            project = createHoangLongProjectWithAgileData(
                    today, now, tpKt, gdTech, devNam, devLan, testerHung, devBao, salesMgr, salesEmpA,
                    salesContractId, salesHandoverId);
        }

        // 3. Dữ liệu bổ trợ idempotent cho dự án (kể cả trên máy đã có sẵn Dự án 4)
        ensureProjectDocuments(project, tpKt.getId());
        ensureProjectStagingEnvironmentAndDeploy(project, devNam.getId(), today, now);
        ensureMentorshipProgram(techDeptId, tpKt.getId(), devNam.getId(), devLan.getId(), today);
        ensureProjectChatGroup(project, techDeptId, devNam, devBao, devLan, testerHung, tpKt, gdTech);
    }

    private Long[] ensureHoangLongCommercialLinkage(
            LocalDate today,
            LocalDateTime now,
            Long techDeptId,
            User tpKt,
            User salesMgr,
            User salesEmpA
    ) {
        try {
            Integer hasSalesContracts = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'sales_contracts'",
                    Integer.class);
            if (hasSalesContracts == null || hasSalesContracts == 0) {
                return new Long[]{null, null};
            }

            List<Long> existingContracts = jdbcTemplate.queryForList(
                    "SELECT id FROM sales_contracts WHERE contract_number = ? LIMIT 1",
                    Long.class, CONTRACT_NUMBER);
            Long contractId = existingContracts.isEmpty() ? null : existingContracts.get(0);

            if (contractId == null) {
                // Tìm cơ hội Hoàng Long
                List<Long> oppIds = jdbcTemplate.queryForList("""
                        SELECT o.id FROM sales_opportunities o
                        JOIN sales_customers c ON c.id = o.customer_id
                        WHERE c.email = 'hoanglong@sales.example.test'
                          AND o.title = '[DEMO-KD] Thương mại điện tử Hoàng Long'
                        LIMIT 1
                        """, Long.class);
                if (!oppIds.isEmpty()) {
                    Long oppId = oppIds.get(0);
                    // Bảo đảm có báo giá revision 3 đã ACCEPTED & thẩm định kỹ thuật APPROVED
                    jdbcTemplate.update("""
                            INSERT INTO sales_quotations(
                                opportunity_id, customer_name, customer_address, customer_tax_code, opportunity_title,
                                revision, status, valid_until, discount_amount, total_amount, terms,
                                created_by, approved_by, decision_note, version, approval_level, routing_reasons,
                                custom_scope, technical_department_id, technical_status
                            )
                            SELECT o.id, c.name, c.address, c.tax_code, o.title,
                                   3, 'ACCEPTED', ?, 0, 60000000,
                                   'Thanh toán 40% khi ký, 60% sau nghiệm thu.',
                                   ?, ?, '[DEMO] Khách hàng đã chấp thuận báo giá Hoàng Long.', 4, 'MANAGER',
                                   'Báo giá chuẩn bàn giao triển khai Agile Scrum cho Phòng Công nghệ.',
                                   1, ?, 'APPROVED'
                            FROM sales_opportunities o
                            JOIN sales_customers c ON c.id = o.customer_id
                            WHERE o.id = ?
                              AND NOT EXISTS (SELECT 1 FROM sales_quotations x WHERE x.opportunity_id = o.id AND x.revision = 3)
                            """,
                            today.plusDays(30),
                            salesEmpA.getId(),
                            salesMgr.getId(),
                            techDeptId,
                            oppId);

                    // Bảo đảm dòng báo giá và lịch sử thẩm định kỹ thuật (48.40 MD) cho báo giá rev 3
                    jdbcTemplate.update("""
                            INSERT INTO sales_quotation_lines(
                                quotation_id, product_id, description, unit, quantity, unit_price,
                                catalog_price, floor_price, product_version, standard_package, standard_scope
                            )
                            SELECT q.id, p.id, p.name, p.unit, 1.00, p.unit_price,
                                   p.unit_price, p.floor_price, p.version, p.standard_package, p.standard_scope
                            FROM sales_quotations q
                            JOIN sales_products p ON p.name = '[DEMO-KD] Website doanh nghiệp'
                            WHERE q.opportunity_id = ? AND q.revision = 3
                              AND NOT EXISTS (SELECT 1 FROM sales_quotation_lines l WHERE l.quotation_id = q.id)
                            """, oppId);

                    jdbcTemplate.update("""
                            INSERT INTO sales_technical_reviews(
                                quotation_id, approved, effort_days, feasibility, delivery_plan,
                                resource_needs, requires_executive, reviewed_by, created_at
                            )
                            SELECT q.id, 1, 48.40,
                                   'Hoàn toàn khả thi về mặt kỹ thuật. Đội ngũ đã có sẵn bộ khung CMS Website doanh nghiệp chuẩn SEO, phần tùy chỉnh đăng nhập SSO (OAuth2/OIDC) và dashboard báo cáo thống kê truy cập có thể triển khai bằng kiến trúc Spring Boot + React hiện có.',
                                   'Triển khai trong 6 tuần (3 Sprint, mỗi Sprint 2 tuần): Sprint 1 thiết kế UI/UX, khởi tạo lõi CMS và tích hợp SSO; Sprint 2 hoàn thiện trang giới thiệu, tin tức, liên hệ và module báo cáo quản trị; Sprint 3 tối ưu SEO, kiểm thử UAT, đào tạo biên tập viên và Go-live.',
                                   'Bố trí 4 kỹ sư (Tech Lead, Backend, Frontend, QA) theo tỷ lệ 160% công suất.',
                                   0, ?, ?
                            FROM sales_quotations q
                            WHERE q.opportunity_id = ? AND q.revision = 3
                              AND NOT EXISTS (SELECT 1 FROM sales_technical_reviews r WHERE r.quotation_id = q.id)
                            """, tpKt.getId(), now.minusDays(20), oppId);

                    jdbcTemplate.update(
                            "UPDATE sales_opportunities SET stage = 'WON' WHERE id = ? AND stage <> 'WON'",
                            oppId);

                    // Tạo hợp đồng KD-2026-000001 qua luồng hợp lệ trigger trg_sales_contract_freeze
                    int insertedContract = jdbcTemplate.update("""
                            INSERT INTO sales_contracts(
                                quotation_id, contract_number, signed_date, end_date, signer, file_url,
                                scope, milestones, payment_terms, implementation_notes,
                                created_by, last_edited_by, reviewed_by, status, version, legacy_record
                            )
                            SELECT q.id, ?, ?, ?, 'Nguyễn Văn A',
                                   'https://example.test/contracts/hoanglong-website-signed.pdf',
                                   '[DEMO-KD] Website doanh nghiệp · 1.00 Gói',
                                   'Triển khai 5 Sprint hợp đồng gốc theo mô hình Agile Scrum.',
                                   'Thanh toán 40% khi ký, 60% sau nghiệm thu.',
                                   'Điều chỉnh lộ trình triển khai trong 2 tháng',
                                   ?, ?, ?, 'SIGNED_PENDING_CONFIRMATION', 0, FALSE
                            FROM sales_quotations q
                            WHERE q.opportunity_id = ? AND q.revision = 3
                              AND NOT EXISTS (SELECT 1 FROM sales_contracts k WHERE k.quotation_id = q.id OR k.contract_number = ?)
                            """,
                            CONTRACT_NUMBER, today.minusDays(18), today.plusDays(68),
                            salesEmpA.getId(), salesEmpA.getId(), salesMgr.getId(), oppId, CONTRACT_NUMBER);

                    existingContracts = jdbcTemplate.queryForList(
                            "SELECT id FROM sales_contracts WHERE contract_number = ? LIMIT 1",
                            Long.class, CONTRACT_NUMBER);
                    contractId = existingContracts.isEmpty() ? null : existingContracts.get(0);

                    if (insertedContract > 0 && contractId != null) {
                        jdbcTemplate.update("""
                                INSERT INTO sales_contract_signatures(
                                    contract_id, signed_date, customer_signer, company_signer, file_url, submitted_by
                                ) VALUES (?, ?, 'Nguyễn Văn A', 'Trịnh Văn Tổng Giám Đốc',
                                          'https://example.test/contracts/hoanglong-website-signed.pdf', ?)
                                """, contractId, today.minusDays(18), salesEmpA.getId());
                        Long sigId = jdbcTemplate.queryForObject(
                                "SELECT id FROM sales_contract_signatures WHERE contract_id = ? ORDER BY id DESC LIMIT 1",
                                Long.class, contractId);
                        jdbcTemplate.update("""
                                UPDATE sales_contracts
                                SET status = 'CONFIRMED', current_signature_id = ?, confirmed_by = ?, confirmed_at = ?, version = 1
                                WHERE id = ? AND status = 'SIGNED_PENDING_CONFIRMATION'
                                """, sigId, salesMgr.getId(), now.minusDays(18), contractId);
                        jdbcTemplate.update("""
                                INSERT INTO sales_contract_history(contract_id, version, action, note, snapshot, actor_id)
                                SELECT ?, 0, 'DRAFT_CREATED', NULL,
                                       JSON_OBJECT('contract_number', ?, 'status', 'SIGNED_PENDING_CONFIRMATION', 'total_amount', 60000000), ?
                                WHERE NOT EXISTS (SELECT 1 FROM sales_contract_history WHERE contract_id = ? AND version = 0)
                                """, contractId, CONTRACT_NUMBER, salesEmpA.getId(), contractId);
                        jdbcTemplate.update("""
                                INSERT INTO sales_contract_history(contract_id, version, action, note, snapshot, actor_id)
                                SELECT ?, 1, 'SIGNED_PENDING_CONFIRMATION_TO_CONFIRMED', NULL,
                                       JSON_OBJECT('contract_number', ?, 'status', 'CONFIRMED', 'total_amount', 60000000), ?
                                WHERE NOT EXISTS (SELECT 1 FROM sales_contract_history WHERE contract_id = ? AND version = 1)
                                """, contractId, CONTRACT_NUMBER, salesMgr.getId(), contractId);
                    }
                }
            }

            Long handoverId = null;
            if (contractId != null && techDeptId != null) {
                jdbcTemplate.update("""
                        INSERT INTO sales_handovers(contract_id, recipient_department_id, status, sent_by, received_by, response_note, responded_at, version)
                        SELECT ?, ?, 'ACCEPTED', ?, ?, NULL, ?, 1
                        WHERE NOT EXISTS (
                            SELECT 1 FROM sales_handovers x WHERE x.contract_id = ? AND x.recipient_department_id = ?
                        )
                        """,
                        contractId, techDeptId, salesMgr.getId(), tpKt.getId(), now.minusDays(18),
                        contractId, techDeptId);

                List<Long> hIds = jdbcTemplate.queryForList(
                        "SELECT id FROM sales_handovers WHERE contract_id = ? AND recipient_department_id = ? LIMIT 1",
                        Long.class, contractId, techDeptId);
                handoverId = hIds.isEmpty() ? null : hIds.get(0);
            }

            return new Long[]{contractId, handoverId};
        } catch (Exception e) {
            log.warn("[Seed][Tech] Bỏ qua liên kết thương mại Hoàng Long do: {}", e.getMessage());
            return new Long[]{null, null};
        }
    }

    private TechProject createHoangLongProjectWithAgileData(
            LocalDate today,
            LocalDateTime now,
            User tpKt,
            User gdTech,
            User devNam,
            User devLan,
            User testerHung,
            User devBao,
            User salesMgr,
            User salesEmpA,
            Long salesContractId,
            Long salesHandoverId
    ) {
        LocalDate start = today.minusDays(18);
        LocalDate end = today.plusDays(68);

        TechProject project = techProjectRepository.save(TechProject.builder()
                .projectCode(PROJECT_CODE)
                .projectName("Thương mại điện tử Hoàng Long")
                .projectType(ProjectType.CLIENT)
                .status(ProjectStatus.IN_PROGRESS)
                .techStack("[\"Java 17\", \"Spring Boot 3.3\", \"Spring Security\", \"JPA/Hibernate\", \"Flyway\", \"OAuth2 / OpenID Connect (OIDC)\", \"React 18\", \"Vite\", \"Tailwind CSS\", \"React Router\", \"Recharts\", \"MySQL 8.0\", \"Redis Cache\", \"Docker Compose\", \"Nginx\", \"Let's Encrypt SSL\", \"JUnit 5\", \"Playwright\"]")
                .startDate(start)
                .endDate(end)
                .description("Danh mục sản phẩm, đặt hàng và quản lý khách mua.\n\nPhạm vi hợp đồng:\n[DEMO-KD] Website doanh nghiệp · 1.00 Gói")
                .clientName("[DEMO-KD] Hoàng Long")
                .contractValue(BigDecimal.valueOf(140_000_000L))
                .estimatedEffortDays(new BigDecimal("58.40"))
                .salesContractId(salesContractId)
                .salesHandoverId(salesHandoverId)
                .createdBy(tpKt.getId())
                .build());

        // Thành viên đội dự án
        techProjectMemberRepository.save(TechProjectMember.builder()
                .project(project).userId(devNam.getId()).projectRole(ProjectRole.TECH_LEAD)
                .allocationPercent(30).joinedAt(start).isActive(true).build());
        techProjectMemberRepository.save(TechProjectMember.builder()
                .project(project).userId(devBao.getId()).projectRole(ProjectRole.BACKEND_DEV)
                .allocationPercent(50).joinedAt(start).isActive(true).build());
        techProjectMemberRepository.save(TechProjectMember.builder()
                .project(project).userId(devLan.getId()).projectRole(ProjectRole.FRONTEND_DEV)
                .allocationPercent(50).joinedAt(start).isActive(true).build());
        techProjectMemberRepository.save(TechProjectMember.builder()
                .project(project).userId(testerHung.getId()).projectRole(ProjectRole.QA_TESTER)
                .allocationPercent(30).joinedAt(start).isActive(true).build());

        // 6 Sprints (SP-1 đã nghiệm thu, SP-2 đang chạy, SP-3..5 kế hoạch, CR-SP-6 phát sinh CR)
        TechProjectSprint sp1 = techProjectSprintRepository.save(TechProjectSprint.builder()
                .projectId(project.getId())
                .sprintNumber(1)
                .sprintCode("SP-1")
                .name("Sprint 1: Hạ tầng, Thiết kế UI/UX & Tích hợp SSO")
                .goal("Thiết lập môi trường Staging, hoàn tất Figma UI/UX, khởi tạo kiến trúc Backend Spring Boot, CSDL MySQL với Flyway và tích hợp xác thực SSO OAuth2/OIDC.")
                .sprintType("CORE")
                .durationWeeks(2)
                .startDate(today.minusDays(18))
                .endDate(today.minusDays(4))
                .plannedEffortDays(new BigDecimal("10.00"))
                .status("CLIENT_ACCEPTED")
                .requiresClientAcceptance(true)
                .aiGenerated(true)
                .handoverNote("Đã hoàn tất 100% các mốc của Sprint 1: Hạ tầng, Thiết kế UI/UX & Tích hợp SSO, sẵn sàng nghiệm thu.")
                .handedOverBy(devNam.getId())
                .handedOverAt(now.minusDays(4).withHour(15).withMinute(30))
                .salesAcceptanceNote("Khách hàng đã chấp nhận nghiệm thu Sprint.")
                .clientAcceptanceEvidence("Email xác nhận nghiệm thu Sprint 1 của anh Nguyễn Văn A (Hoàng Long) ngày " + today.minusDays(4).format(VN_DATE))
                .acceptedBy(salesMgr.getId())
                .acceptedAt(now.minusDays(4).withHour(16).withMinute(45))
                .reworkCount(1)
                .createdBy(tpKt.getId())
                .build());

        TechProjectSprint sp2 = techProjectSprintRepository.save(TechProjectSprint.builder()
                .projectId(project.getId())
                .sprintNumber(2)
                .sprintCode("SP-2")
                .name("Sprint 2: Lõi CMS, Tin tức chuẩn SEO & Phân quyền")
                .goal("Xây dựng phân hệ quản trị nội dung CMS, quản lý bài viết Rich Text, danh mục, media assets và tối ưu SEO on-page.")
                .sprintType("CORE")
                .durationWeeks(2)
                .startDate(today.minusDays(3))
                .endDate(today.plusDays(11))
                .plannedEffortDays(new BigDecimal("10.00"))
                .status("IN_PROGRESS")
                .requiresClientAcceptance(true)
                .aiGenerated(true)
                .createdBy(tpKt.getId())
                .build());

        TechProjectSprint sp3 = techProjectSprintRepository.save(TechProjectSprint.builder()
                .projectId(project.getId())
                .sprintNumber(3)
                .sprintCode("SP-3")
                .name("Sprint 3: Danh mục Sản phẩm & Form Liên hệ / Lead")
                .goal("Phát triển danh mục sản phẩm đa cấp, trang chi tiết thông số kỹ thuật và hệ thống thu thập, quản lý yêu cầu báo giá/liên hệ (Lead Management).")
                .sprintType("CORE")
                .durationWeeks(2)
                .startDate(today.plusDays(12))
                .endDate(today.plusDays(25))
                .plannedEffortDays(new BigDecimal("10.00"))
                .status("PLANNED")
                .requiresClientAcceptance(true)
                .aiGenerated(true)
                .createdBy(tpKt.getId())
                .build());

        TechProjectSprint sp4 = techProjectSprintRepository.save(TechProjectSprint.builder()
                .projectId(project.getId())
                .sprintNumber(4)
                .sprintCode("SP-4")
                .name("Sprint 4: Dashboard Báo cáo, Tối ưu Hiệu năng & Bảo mật")
                .goal("Hoàn thiện Dashboard thống kê quản trị, tích hợp Redis cache tối ưu tốc độ phản hồi API dưới 200ms và áp dụng các tiêu chuẩn bảo mật OWASP.")
                .sprintType("CORE")
                .durationWeeks(2)
                .startDate(today.plusDays(26))
                .endDate(today.plusDays(39))
                .plannedEffortDays(new BigDecimal("9.40"))
                .status("PLANNED")
                .requiresClientAcceptance(true)
                .aiGenerated(true)
                .createdBy(tpKt.getId())
                .build());

        TechProjectSprint sp5 = techProjectSprintRepository.save(TechProjectSprint.builder()
                .projectId(project.getId())
                .sprintNumber(5)
                .sprintCode("SP-5")
                .name("Sprint 5: Kiểm thử E2E, UAT, Đào tạo & Go-live Production")
                .goal("Thực hiện kiểm thử tự động Playwright E2E, kiểm thử UAT cùng khách hàng, đào tạo đội ngũ biên tập viên và chính thức Go-live trên môi trường Production.")
                .sprintType("CORE")
                .durationWeeks(2)
                .startDate(today.plusDays(40))
                .endDate(today.plusDays(53))
                .plannedEffortDays(new BigDecimal("9.00"))
                .status("PLANNED")
                .requiresClientAcceptance(true)
                .aiGenerated(true)
                .createdBy(tpKt.getId())
                .build());

        // Change Request CR-2026-0001 -> gắn với Sprint 6 (CHANGE_REQUEST)
        Long crId = null;
        if (salesContractId != null && techSalesChangeRequestRepository.findByProjectIdOrderByCreatedAtDesc(project.getId()).isEmpty()) {
            TechSalesChangeRequest cr = techSalesChangeRequestRepository.save(TechSalesChangeRequest.builder()
                    .crCode(CR_CODE)
                    .projectId(project.getId())
                    .salesContractId(salesContractId)
                    .sourceSprintId(sp1.getId())
                    .originDept("SALES")
                    .title("Bổ sung đăng nhập SSO Azure AD")
                    .description("Tích hợp hoàn chỉnh Microsoft Entra ID (Azure AD) song song SSO nội bộ, đồng bộ Microsoft Graph API theo phân quyền RBAC (ADMIN/EDITOR/VIEWER), mã hóa Client Secret AES-256-GCM, PKCE S256 và kiểm thử E2E UAT Staging.")
                    .reasonCategory("NEW_FEATURE")
                    .extraEffortDays(new BigDecimal("10.00"))
                    .scheduleImpactDays(14)
                    .estimatedExtraFeeVnd(BigDecimal.valueOf(80_000_000L))
                    .status("SCHEDULED_IN_SPRINT")
                    .requestedBy(salesMgr.getId())
                    .techEstimatorId(tpKt.getId())
                    .salesOwnerId(salesEmpA.getId())
                    .clientApprovalEvidence("khách hàng chấp thuận phụ lục")
                    .appliedToProject(true)
                    .decidedBy(salesMgr.getId())
                    .decidedAt(now.minusDays(6))
                    .build());
            crId = cr.getId();
        }

        TechProjectSprint sp6 = techProjectSprintRepository.save(TechProjectSprint.builder()
                .projectId(project.getId())
                .sprintNumber(6)
                .sprintCode("CR-SP-6")
                .name("Sprint 6 (CR-2026-0001): Bổ sung đăng nhập SSO Azure AD & Ánh xạ RBAC")
                .goal("Tích hợp hoàn chỉnh Microsoft Entra ID (Azure AD) song song SSO nội bộ, tự động đồng bộ Microsoft Graph API theo phân quyền RBAC, mã hóa bảo mật AES-256-GCM và bàn giao Staging chuẩn UAT.")
                .sprintType("CHANGE_REQUEST")
                .sourceChangeRequestId(crId)
                .durationWeeks(2)
                .startDate(today.plusDays(54))
                .endDate(today.plusDays(68))
                .plannedEffortDays(new BigDecimal("10.00"))
                .status("IN_PROGRESS")
                .requiresClientAcceptance(true)
                .aiGenerated(true)
                .createdBy(devNam.getId())
                .build());

        if (crId != null) {
            techSalesChangeRequestRepository.findById(crId).ifPresent(cr -> {
                cr.setTargetSprintId(sp6.getId());
                techSalesChangeRequestRepository.save(cr);
            });
        }

        // 19 Milestones
        // SP-1
        TechProjectMilestone ms8 = saveMilestone(project, sp1.getId(), "Thiết kế UI/UX Doanh nghiệp & Khởi tạo dự án",
                "Chốt thiết kế giao diện Figma (Desktop & Mobile) theo bộ nhận diện Hoàng Long; khởi tạo khung mã nguồn React 18, Vite, Tailwind CSS và Backend Spring Boot 3.3.",
                today.minusDays(12), now.minusDays(12).withHour(16).withMinute(30), MilestoneStatus.COMPLETED, 35, 100, tpKt.getId());
        TechProjectMilestone ms9 = saveMilestone(project, sp1.getId(), "Thiết lập CSDL MySQL & Cấu trúc Migration",
                "Xây dựng schema CSDL cốt lõi gồm các bảng sso_user_mappings, admin_roles, audit_logs sử dụng Flyway migration và cấu hình kết nối Redis Cache.",
                today.minusDays(8), now.minusDays(8).withHour(15).withMinute(45), MilestoneStatus.COMPLETED, 35, 100, tpKt.getId());
        TechProjectMilestone ms10 = saveMilestone(project, sp1.getId(), "Tích hợp Xác thực SSO (OAuth2/OIDC) & Nghiệm thu Sprint 1",
                "Hoàn thiện API xác thực GET/POST /api/auth/*, ánh xạ phân quyền RBAC (ADMIN, EDITOR, VIEWER), kiểm thử tích hợp và demo nghiệm thu cùng khách hàng.",
                today.minusDays(4), now.minusDays(4).withHour(15).withMinute(10), MilestoneStatus.COMPLETED, 30, 100, tpKt.getId());

        // SP-2
        TechProjectMilestone ms11 = saveMilestone(project, sp2.getId(), "Phát triển CSDL & API Lõi CMS",
                "Triển khai các bảng cms_pages, cms_categories, cms_articles, media_assets và xây dựng nhóm Endpoint /api/admin/cms/articles cùng tính năng upload media.",
                today.plusDays(4), null, MilestoneStatus.IN_PROGRESS, 35, 28, tpKt.getId());
        TechProjectMilestone ms12 = saveMilestone(project, sp2.getId(), "Xây dựng Giao diện Biên tập viên & Trình soạn thảo",
                "Hoàn thiện màn hình soạn thảo bài viết Rich Text, thư viện ảnh, đặt lịch xuất bản và phân quyền duyệt bài trên giao diện Admin CMS Dashboard.",
                today.plusDays(8), null, MilestoneStatus.NOT_STARTED, 35, 0, tpKt.getId());
        TechProjectMilestone ms13 = saveMilestone(project, sp2.getId(), "Tối ưu SEO On-page & Nghiệm thu Sprint 2",
                "Cấu hình meta title/description, tự động sinh slug URL, sitemap.xml, OpenGraph, kiểm tra điểm Lighthouse SEO >= 90 và nghiệm thu Sprint 2.",
                today.plusDays(11), null, MilestoneStatus.NOT_STARTED, 30, 0, tpKt.getId());

        // SP-3
        saveMilestone(project, sp3.getId(), "Phát triển CSDL & API Danh mục Sản phẩm",
                "Thiết lập các bảng catalog_categories, catalog_products và xây dựng API GET /api/public/products hỗ trợ tìm kiếm và lọc nhanh thông số kỹ thuật.",
                today.plusDays(16), null, MilestoneStatus.NOT_STARTED, 35, 0, tpKt.getId());
        saveMilestone(project, sp3.getId(), "Xây dựng Giao diện Product Catalog & Trang chi tiết",
                "Hoàn thiện Frontend hiển thị danh mục sản phẩm đa cấp trên Public Portal với thiết kế Responsive hoàn chỉnh cho Desktop và Mobile.",
                today.plusDays(21), null, MilestoneStatus.NOT_STARTED, 35, 0, tpKt.getId());
        saveMilestone(project, sp3.getId(), "Tích hợp Form Liên hệ, Rate Limiting & Nghiệm thu Sprint 3",
                "Phát triển bảng contact_leads, API POST /api/public/leads, cấu hình chống spam Rate Limiting (Bucket4j 5 lượt/phút/IP), tự động gửi email thông báo Sales và nghiệm thu Sprint 3.",
                today.plusDays(25), null, MilestoneStatus.NOT_STARTED, 30, 0, tpKt.getId());

        // SP-4
        saveMilestone(project, sp4.getId(), "Phát triển CSDL & API Dashboard Báo cáo",
                "Xây dựng các bảng analytics_pageviews_daily, analytics_lead_summary và nhóm Endpoint /api/admin/analytics/overview, xuất báo cáo Excel.",
                today.plusDays(30), null, MilestoneStatus.NOT_STARTED, 35, 0, tpKt.getId());
        saveMilestone(project, sp4.getId(), "Tích hợp Recharts & Tối ưu Hiệu năng Redis Cache",
                "Hiển thị biểu đồ thống kê lượt xem, top bài viết/sản phẩm quan tâm, trạng thái Lead; cấu hình Redis Cache cho trang chủ và danh mục sản phẩm (TTL 10 phút).",
                today.plusDays(35), null, MilestoneStatus.NOT_STARTED, 35, 0, tpKt.getId());
        saveMilestone(project, sp4.getId(), "Kiểm tra Bảo mật OWASP & Nghiệm thu Sprint 4",
                "Áp dụng lọc HTML/XSS (DOMPurify/OWASP Sanitizer), bật header bảo mật CSP/HSTS, kiểm tra hiệu năng First Contentful Paint < 1.8s và nghiệm thu Sprint 4.",
                today.plusDays(39), null, MilestoneStatus.NOT_STARTED, 30, 0, tpKt.getId());

        // SP-5
        saveMilestone(project, sp5.getId(), "Kiểm thử Unit Test Backend & Playwright E2E",
                "Đảm bảo độ phủ Unit Test backend >= 80% (JUnit 5) và chạy bộ kiểm thử tự động Playwright E2E bao phủ luồng SSO, CMS và Form liên hệ trên Staging.",
                today.plusDays(44), null, MilestoneStatus.NOT_STARTED, 30, 0, tpKt.getId());
        saveMilestone(project, sp5.getId(), "Nghiệm thu UAT cùng Khách hàng & Xử lý lỗi",
                "Tổ chức kiểm thử UAT cùng đại diện Hoàng Long (Nguyễn Văn A), ghi nhận biên bản đạt 100% kịch bản và xử lý dứt điểm mọi lỗi Critical/High.",
                today.plusDays(49), null, MilestoneStatus.NOT_STARTED, 35, 0, tpKt.getId());
        saveMilestone(project, sp5.getId(), "Đào tạo Biên tập viên, Cấu hình Production & Go-live",
                "Đào tạo đội ngũ vận hành nội dung, cấu hình Docker Compose, Nginx Reverse Proxy, SSL Let's Encrypt, lịch sao lưu MySQL tự động 02:00 hàng ngày và chính thức bàn giao Go-live.",
                today.plusDays(53), null, MilestoneStatus.NOT_STARTED, 35, 0, tpKt.getId());

        // CR-SP-6
        saveMilestone(project, sp6.getId(), "Mở rộng Database Schema & Tích hợp lõi OIDC Azure AD",
                "Chạy Flyway migration tạo bảng azure_ad_tenant_configs, azure_ad_group_role_mappings; mở rộng sso_user_mappings (auth_provider, azure_oid, azure_tid); cấu hình Redis cache lưu JWKS public keys (TTL 6h). Phát triển backend endpoints GET /api/auth/azure/login (PKCE S256, state, nonce) và POST /api/auth/azure/callback.",
                today.plusDays(58), null, MilestoneStatus.NOT_STARTED, 30, 0, devNam.getId());
        saveMilestone(project, sp6.getId(), "Đồng bộ Microsoft Graph API & Ánh xạ RBAC Tự động",
                "Xây dựng AzureGraphSyncService tích hợp GET /v1.0/me và GET /v1.0/me/memberOf (xử lý overage groups > 200 nhóm), cache group claims trên Redis (TTL 5 phút). Thực hiện JIT Provisioning tự động cấp/thu hồi quyền ADMIN, EDITOR, VIEWER dựa trên ánh xạ nhóm và ghi nhận audit_logs.",
                today.plusDays(61), null, MilestoneStatus.NOT_STARTED, 25, 0, devNam.getId());
        saveMilestone(project, sp6.getId(), "Giao diện Đăng nhập React & Màn hình Cấu hình Quản trị Admin",
                "Phát triển nút 'Đăng nhập bằng Microsoft Azure AD' trên màn hình Login (React 18 + Tailwind CSS) và trang callback /auth/azure/callback. Xây dựng phân hệ Quản trị Admin cho phép CRUD cấu hình Tenant, mã hóa AES-256-GCM cho Client Secret và tính năng 'Kiểm tra kết nối Tenant'.",
                today.plusDays(65), null, MilestoneStatus.NOT_STARTED, 25, 0, devNam.getId());
        saveMilestone(project, sp6.getId(), "Kiểm thử tự động JUnit 5 / Playwright & Nghiệm thu UAT Staging",
                "Viết Unit & Integration Test với JUnit 5 đạt độ phủ >= 80% cho luồng JWKS, PKCE, ánh xạ Group-to-Role và mã hóa AES-256-GCM. Thực thi Playwright E2E kiểm thử toàn bộ luồng đăng nhập Azure AD, hồi quy SSO Sprint 1 và chốt biên bản UAT.",
                today.plusDays(68), null, MilestoneStatus.NOT_STARTED, 20, 0, devNam.getId());

        // 8 DoD Items (4 đã đạt của MS 8, 4 chưa đạt của MS 11)
        LocalDateTime ms8DoneTime = now.minusDays(12).withHour(16).withMinute(30);
        saveDod(ms8, "Phê duyệt giao diện UI/UX Figma & Khởi tạo dự án Frontend/Backend thành công",
                "Bản thiết kế Figma Desktop & Mobile của 5 phân hệ đã được đại diện Hoàng Long (Nguyễn Văn A) phê duyệt. Khung mã nguồn React 18, Vite, Tailwind CSS và Spring Boot 3.3 khởi tạo thành công.",
                true, true, devNam.getId(), ms8DoneTime);
        saveDod(ms8, "Tích hợp thành công Xác thực SSO (OAuth2/OIDC) & Phân quyền RBAC 3 vai trò",
                "API GET /api/auth/sso/login và POST /api/auth/sso/callback hoạt động chính xác với IdP doanh nghiệp Hoàng Long. Ánh xạ thành công token sang RBAC nội bộ (ADMIN, EDITOR, VIEWER).",
                true, true, devNam.getId(), ms8DoneTime);
        saveDod(ms8, "Đạt độ phủ Unit Test backend >= 80% cho Module Xác thực & Khởi tạo",
                "Chạy bộ JUnit 5 trên tầng Backend đạt độ phủ tối thiểu 80% cho các logic xác thực SSO, cấu hình Spring Security và khởi tạo CSDL Flyway.",
                true, true, devNam.getId(), ms8DoneTime);
        saveDod(ms8, "Hoàn thiện tài liệu kiến trúc kỹ thuật và hướng dẫn vận hành môi trường Staging",
                "Bàn giao tài liệu thiết kế hệ thống, sơ đồ CSDL, tài liệu cấu hình Docker Compose và hướng dẫn triển khai môi trường Staging.",
                false, true, devNam.getId(), ms8DoneTime);

        saveDod(ms11, "Hoàn tất Flyway Migration và Khởi tạo Bảng CSDL Lõi CMS",
                "Kiểm tra hệ thống Flyway chạy tự động thành công khi khởi động Spring Boot 3.3, tạo chính xác các bảng cms_pages, cms_categories, cms_articles và media_assets trên MySQL 8.0.",
                true, false, null, null);
        saveDod(ms11, "Kiểm thử Nhóm Endpoint REST API /api/admin/cms/articles và Media Upload",
                "Thực hiện kiểm tra các endpoint GET, POST, PUT /api/admin/cms/articles và API upload media trên Postman/Swagger, đảm bảo HTTP Status chuẩn và lưu file media an toàn.",
                true, false, null, null);
        saveDod(ms11, "Đạt độ phủ Unit Test JUnit 5 cho Tầng Service Lõi CMS & Media",
                "Chạy báo cáo JaCoCo xác nhận độ phủ mã nguồn tầng Service của Lõi CMS và Media đạt tối thiểu 80% với JUnit 5.",
                true, false, null, null);
        saveDod(ms11, "Bổ sung Tài liệu Hướng dẫn Tích hợp API Lõi CMS cho Frontend",
                "Cập nhật tài liệu mô tả chi tiết request/response payload, mã lỗi chuẩn và cách gọi API upload media cho đội ngũ Frontend React 18.",
                false, false, null, null);

        // 21 Tasks (11 DONE của SP-1 + 1 DONE & 9 TODO còn hạn của SP-2)
        TechMilestoneTask t1 = saveTask(project, ms8, devLan.getId(), "Thiết kế giao diện UI/UX Figma 5 phân hệ doanh nghiệp Hoàng Long",
                "Hoàn thiện bản thiết kế Figma Desktop & Mobile (Cổng thông tin, CMS, Sản phẩm, SSO, Dashboard) tuân thủ bộ nhận diện thương hiệu Hoàng Long.",
                "FRONTEND_DEV", "HIGH", "16.00", today.minusDays(14), "DONE", "https://github.com/company/hrm-ai/pull/52",
                "Chọn Phạm Hương Lan (FRONTEND_DEV · tải 50%) có kỹ năng React/Tailwind CSS sâu để chuẩn hóa giao diện Figma.",
                devNam.getId(), now.minusDays(13), "Đạt yêu cầu kỹ thuật.", devNam.getId());
        TechMilestoneTask t2 = saveTask(project, ms8, devLan.getId(), "Khởi tạo khung mã nguồn Frontend React 18, Vite và Tailwind CSS",
                "Khởi tạo cấu trúc dự án Frontend với React 18, Vite, Tailwind CSS, React Router, Axios và phân tách rõ Public Portal với Admin CMS Dashboard.",
                "FRONTEND_DEV", "HIGH", "12.00", today.minusDays(12), "DONE", null,
                "Chọn Phạm Hương Lan (FRONTEND_DEV · tải 50%) sở hữu kỹ năng React và Tailwind CSS, phù hợp khởi tạo khung Frontend.",
                devNam.getId(), now.minusDays(12), "Đạt yêu cầu kỹ thuật.", devNam.getId());
        TechMilestoneTask t3 = saveTask(project, ms8, devBao.getId(), "Khởi tạo kiến trúc Layered REST API Backend Spring Boot 3.3",
                "Khởi tạo dự án Spring Boot 3.3, Java 17, thiết lập cấu trúc Layered REST API, chuẩn hóa mã lỗi chung, Spring Security cơ bản và audit log.",
                "BACKEND_DEV", "HIGH", "16.00", today.minusDays(12), "DONE", null,
                "Chọn TRẦN QUỐC BẢO (BACKEND_DEV · tải 50%) với năng lực lập trình Java/Spring Boot thực tế.",
                devNam.getId(), now.minusDays(12), "Đạt yêu cầu kỹ thuật.", devNam.getId());
        TechMilestoneTask t4 = saveTask(project, ms8, devNam.getId(), "Thiết lập cấu hình Docker Compose và kết nối môi trường Staging",
                "Xây dựng tệp Docker Compose cấu hình container cho Spring Boot Backend, MySQL 8.0, Redis Cache và Nginx Reverse Proxy phục vụ Staging.",
                "TECH_LEAD", "MEDIUM", "8.00", today.minusDays(12), "DONE", null,
                "Chọn Nguyễn Hoàng Nam (TECH_LEAD · tải 30%) có kỹ năng Docker và kiến trúc hệ thống.",
                gdTech.getId(), now.minusDays(12), "Đạt yêu cầu kỹ thuật.", devNam.getId());
        TechMilestoneTask t5 = saveTask(project, ms8, testerHung.getId(), "Kiểm thử chất lượng tích hợp và xác thực giao diện khởi tạo dự án",
                "Thực hiện kiểm thử độc lập (Manual/API Testing) đối với cấu trúc khung khởi tạo Frontend, Backend REST API cơ bản và đối chiếu Figma.",
                "QA_TESTER", "HIGH", "8.00", today.minusDays(12), "DONE", null,
                "Chọn Đỗ Mạnh Hùng (QA_TESTER · tải 30%) đảm bảo kiểm thử độc lập đầu ra khởi tạo.",
                devNam.getId(), now.minusDays(12), "Đạt yêu cầu kỹ thuật.", devNam.getId());

        TechMilestoneTask t6 = saveTask(project, ms9, devBao.getId(), "Thiết kế và cấu hình Flyway migration cho schema CSDL cốt lõi",
                "Khởi tạo các bảng sso_user_mappings, admin_roles, audit_logs bằng Flyway migration trên MySQL 8.0.",
                "BACKEND_DEV", "HIGH", "12.00", today.minusDays(10), "DONE", null,
                "Chọn TRẦN QUỐC BẢO (BACKEND_DEV · tải 50%) thực hiện cấu hình Flyway migration CSDL MySQL.",
                devNam.getId(), now.minusDays(9), "Đạt yêu cầu kỹ thuật.", devNam.getId());
        TechMilestoneTask t7 = saveTask(project, ms9, devNam.getId(), "Tích hợp cấu hình Redis Cache cho tầng Backend Spring Boot",
                "Cấu hình kết nối Redis Cache phục vụ lưu trữ cache dữ liệu hệ thống với TTL chuẩn hóa.",
                "TECH_LEAD", "MEDIUM", "8.00", today.minusDays(9), "DONE", null,
                "Chọn Nguyễn Hoàng Nam (TECH_LEAD · tải 30%) thiết lập cấu hình Redis Cache kiến trúc.",
                gdTech.getId(), now.minusDays(9), "Đạt yêu cầu kỹ thuật.", devNam.getId());
        TechMilestoneTask t8 = saveTask(project, ms9, devBao.getId(), "Viết Unit Test cho tầng CSDL và các script migration Flyway",
                "Xây dựng JUnit 5 test cases kiểm tra tính đúng đắn của các script migration và cấu hình kết nối CSDL.",
                "BACKEND_DEV", "MEDIUM", "8.00", today.minusDays(8), "DONE", null,
                "Chọn TRẦN QUỐC BẢO (BACKEND_DEV · tải 50%) thực hiện viết Unit Test JUnit 5 cho module CSDL.",
                devNam.getId(), now.minusDays(8), "Đạt yêu cầu kỹ thuật.", devNam.getId());

        TechMilestoneTask t9 = saveTask(project, ms10, devBao.getId(), "Phát triển nhóm API xác thực SSO OAuth2/OIDC và ánh xạ RBAC",
                "Hoàn thiện API GET/POST /api/auth/* và logic ánh xạ phân quyền 3 vai trò ADMIN, EDITOR, VIEWER.",
                "BACKEND_DEV", "CRITICAL", "16.00", today.minusDays(5), "DONE", null,
                "Chọn TRẦN QUỐC BẢO (BACKEND_DEV · tải 50%) phát triển API xác thực SSO và phân quyền RBAC.",
                devNam.getId(), now.minusDays(5), "Đạt yêu cầu kỹ thuật.", devNam.getId());
        TechMilestoneTask t10 = saveTask(project, ms10, devLan.getId(), "Tích hợp giao diện đăng nhập SSO 1 chạm trên Frontend React",
                "Xây dựng màn hình đăng nhập và xử lý luồng callback OAuth2/OIDC trên ứng dụng React 18 & Vite.",
                "FRONTEND_DEV", "HIGH", "14.00", today.minusDays(5), "DONE", null,
                "Chọn Phạm Hương Lan (FRONTEND_DEV · tải 50%) xây dựng UI tích hợp SSO.",
                devNam.getId(), now.minusDays(5), "Đạt yêu cầu kỹ thuật.", devNam.getId());
        TechMilestoneTask t11 = saveTask(project, ms10, testerHung.getId(), "Kiểm thử độc lập luồng xác thực SSO và tích hợp hệ thống Staging",
                "Thực hiện kiểm thử API và giao diện luồng đăng nhập SSO, báo cáo lỗi và nghiệm thu kỹ thuật Sprint 1.",
                "QA_TESTER", "HIGH", "10.00", today.minusDays(4), "DONE", null,
                "Chọn Đỗ Mạnh Hùng (QA_TESTER · tải 30%) thực hiện kiểm thử độc lập Sprint 1.",
                devNam.getId(), now.minusDays(4), "Đạt yêu cầu kỹ thuật.", devNam.getId());

        // SP-2 (t12 DONE, t13..t21 TODO còn hạn)
        TechMilestoneTask t12 = saveTask(project, ms11, devBao.getId(), "Thiết kế và khởi tạo Flyway migration cho các bảng CMS và Media",
                "Viết script Flyway tạo các bảng cms_pages, cms_categories, cms_articles, media_assets trên MySQL 8.0 kèm index tối ưu hóa truy vấn.",
                "BACKEND_DEV", "HIGH", "10.00", today.minusDays(1), "DONE", null,
                "Chọn TRẦN QUỐC BẢO (BACKEND_DEV · tải 50%) thực hiện thiết kế cơ sở dữ liệu và migration Flyway cho hệ thống CMS.",
                devNam.getId(), now, "Đạt yêu cầu kỹ thuật.", devNam.getId());
        saveTask(project, ms11, devBao.getId(), "Phát triển nhóm Endpoint REST API /api/admin/cms/articles",
                "Xây dựng các API CRUD bài viết CMS, hỗ trợ phân trang, lọc theo danh mục và kiểm soát trạng thái xuất bản.",
                "BACKEND_DEV", "HIGH", "12.00", today.plusDays(2), "TODO", null,
                "Chọn TRẦN QUỐC BẢO (BACKEND_DEV · tải 50%) viết API backend cho quản lý bài viết CMS.",
                null, null, null, devNam.getId());
        saveTask(project, ms11, devBao.getId(), "Xây dựng tính năng upload media assets và xử lý lưu trữ file",
                "Phát triển API POST /api/admin/media/upload tích hợp cơ chế nén ảnh tự động, lưu trữ file an toàn và quản lý thư viện media.",
                "BACKEND_DEV", "MEDIUM", "8.00", today.plusDays(3), "TODO", null,
                "Chọn TRẦN QUỐC BẢO (BACKEND_DEV · tải 50%) phát triển module upload và xử lý tệp media.",
                null, null, null, devNam.getId());
        saveTask(project, ms11, devBao.getId(), "Viết Unit Test cho tầng Service Lõi CMS và Media",
                "Sử dụng JUnit 5 đạt độ phủ >= 80% cho các nghiệp vụ xử lý bài viết CMS và upload media assets.",
                "BACKEND_DEV", "MEDIUM", "6.00", today.plusDays(4), "TODO", null,
                "Chọn TRẦN QUỐC BẢO (BACKEND_DEV · tải 50%) thực hiện viết Unit Test JUnit 5 cho các service CMS.",
                null, null, null, devNam.getId());

        saveTask(project, ms12, devLan.getId(), "Xây dựng màn hình danh sách và quản lý danh mục bài viết CMS trên React",
                "Phát triển giao diện quản lý danh mục, tìm kiếm và phân trang danh sách bài viết sử dụng React 18, Vite và Tailwind CSS.",
                "FRONTEND_DEV", "HIGH", "10.00", today.plusDays(6), "TODO", null,
                "Chọn Phạm Hương Lan (FRONTEND_DEV · tải 50%) để xây dựng UI quản lý danh mục CMS.",
                null, null, null, devNam.getId());
        saveTask(project, ms12, devLan.getId(), "Tích hợp trình soạn thảo Rich Text và quản lý thư viện ảnh media",
                "Hoàn thiện màn hình soạn thảo bài viết với Rich Text Editor, kết nối API upload media và đặt lịch xuất bản bài viết.",
                "FRONTEND_DEV", "HIGH", "12.00", today.plusDays(7), "TODO", null,
                "Chọn Phạm Hương Lan (FRONTEND_DEV · tải 50%) để phát triển trình soạn thảo Rich Text và thư viện media.",
                null, null, null, devNam.getId());
        saveTask(project, ms12, devLan.getId(), "Phân quyền hiển thị giao diện Admin theo vai trò (RBAC)",
                "Cấu hình React Router và bảo mật route phân quyền 3 vai trò (Admin, Editor, Viewer) tương ứng với tài khoản đăng nhập.",
                "FRONTEND_DEV", "MEDIUM", "8.00", today.plusDays(8), "TODO", null,
                "Chọn Phạm Hương Lan (FRONTEND_DEV · tải 50%) xử lý logic phân quyền giao diện người dùng.",
                null, null, null, devNam.getId());

        saveTask(project, ms13, devBao.getId(), "Cấu hình SEO On-page kỹ thuật (Meta, OpenGraph, sitemap.xml)",
                "Triển khai tự động sinh sitemap.xml, Robots.txt, cấu hình meta title/description và OpenGraph cho từng bài viết chuẩn SEO.",
                "BACKEND_DEV", "HIGH", "8.00", today.plusDays(9), "TODO", null,
                "Chọn TRẦN QUỐC BẢO (BACKEND_DEV · tải 50%) phát triển endpoint sinh sitemap.xml và cấu hình dữ liệu SEO.",
                null, null, null, devNam.getId());
        saveTask(project, ms13, testerHung.getId(), "Kiểm thử tự động E2E các luồng CMS và đo lường điểm Lighthouse SEO",
                "Viết kịch bản Playwright kiểm thử luồng tạo, duyệt, xuất bản bài viết CMS và kiểm tra điểm Lighthouse SEO đạt >= 90.",
                "QA_TESTER", "HIGH", "10.00", today.plusDays(10), "TODO", null,
                "Chọn Đỗ Mạnh Hùng (QA_TESTER · tải 30%) thực hiện test E2E với Playwright và kiểm định điểm Lighthouse.",
                null, null, null, devNam.getId());
        saveTask(project, ms13, testerHung.getId(), "Thực hiện kiểm thử tích hợp API CMS & Nghiệm thu Sprint 2",
                "Kiểm tra toàn diện tính năng quản lý nội dung CMS, phân quyền, báo cáo lỗi Bug (nếu có) và chuẩn bị biên bản nghiệm thu Sprint 2.",
                "QA_TESTER", "HIGH", "8.00", today.plusDays(11), "TODO", null,
                "Chọn Đỗ Mạnh Hùng (QA_TESTER · tải 30%) kiểm thử tích hợp và phối hợp nghiệm thu Sprint 2.",
                null, null, null, devNam.getId());

        // 12 Worklogs (11 của SP-1 + 1 của SP-2 Task 12)
        saveWorklog(project, ms8, t1.getId(), devLan.getId(), today.minusDays(8), WorklogType.ARCHITECTURE,
                "Thiết kế giao diện UI/UX Figma 5 phân hệ doanh nghiệp Hoàng Long", "https://github.com/company/hrm-ai/pull/52");
        saveWorklog(project, ms8, t2.getId(), devLan.getId(), today.minusDays(8), WorklogType.DEVELOPMENT,
                "Khởi tạo khung mã nguồn Frontend React 18, Vite và Tailwind CSS", "https://github.com/company/hrm-ai/pull/52");
        saveWorklog(project, ms8, t3.getId(), devBao.getId(), today.minusDays(8), WorklogType.ARCHITECTURE,
                "Khởi tạo kiến trúc Layered REST API Backend Spring Boot 3.3", null);
        saveWorklog(project, ms8, t5.getId(), testerHung.getId(), today.minusDays(8), WorklogType.TESTING_QA,
                "Kiểm thử chất lượng tích hợp và xác thực giao diện khởi tạo dự án", null);
        saveWorklog(project, ms8, t4.getId(), devNam.getId(), today.minusDays(8), WorklogType.DEPLOYMENT,
                "Thiết lập cấu hình Docker Compose và kết nối môi trường Staging", null);

        saveWorklog(project, ms9, t6.getId(), devBao.getId(), today.minusDays(6), WorklogType.ARCHITECTURE,
                "Thiết kế và cấu hình Flyway migration cho schema CSDL cốt lõi", null);
        saveWorklog(project, ms9, t8.getId(), devBao.getId(), today.minusDays(6), WorklogType.TESTING_QA,
                "Viết Unit Test cho tầng CSDL và các script migration Flyway", null);
        saveWorklog(project, ms9, t7.getId(), devNam.getId(), today.minusDays(6), WorklogType.DEVELOPMENT,
                "Tích hợp cấu hình Redis Cache cho tầng Backend Spring Boot", null);

        saveWorklog(project, ms10, t10.getId(), devLan.getId(), today.minusDays(4), WorklogType.DEVELOPMENT,
                "Tích hợp giao diện đăng nhập SSO 1 chạm trên Frontend React", null);
        saveWorklog(project, ms10, t9.getId(), devBao.getId(), today.minusDays(4), WorklogType.DEVELOPMENT,
                "Phát triển nhóm API xác thực SSO OAuth2/OIDC và ánh xạ RBAC", null);
        saveWorklog(project, ms10, t11.getId(), testerHung.getId(), today.minusDays(4), WorklogType.TESTING_QA,
                "Kiểm thử độc lập luồng xác thực SSO và tích hợp hệ thống Staging", null);

        saveWorklog(project, ms11, t12.getId(), devBao.getId(), today, WorklogType.ARCHITECTURE,
                "Thiết kế và khởi tạo Flyway migration cho các bảng CMS và Media", null);

        log.info("[Seed][Tech] Đã khởi tạo dự án chuẩn Agile Scrum {} với 6 Sprints, 19 Milestones, 8 DoD, 21 Tasks, 12 Worklogs.", PROJECT_CODE);
        return project;
    }

    private void ensureProjectDocuments(TechProject project, Long creatorId) {
        if (techProjectDocumentRepository.countByProjectId(project.getId()) > 0) {
            return;
        }
        techProjectDocumentRepository.save(TechProjectDocument.builder()
                .project(project)
                .docType(TechProjectDocumentType.API_SWAGGER)
                .title("API Documentation — Hoàng Long Platform v1.0")
                .url("https://swagger.company.internal/hoanglong/v1/api-docs")
                .description("Đặc tả RESTful API phân hệ SSO OAuth2/OIDC, CMS và Product Catalog cho dự án Hoàng Long.")
                .createdBy(creatorId)
                .build());
        techProjectDocumentRepository.save(TechProjectDocument.builder()
                .project(project)
                .docType(TechProjectDocumentType.ARCHITECTURE_SPEC)
                .title("Tài liệu Kiến trúc & SRS — Thương mại điện tử Hoàng Long")
                .url("https://confluence.company.internal/hoanglong/architecture-srs")
                .description("Sơ đồ kiến trúc Layered Spring Boot 3.3, CSDL MySQL 8.0, Redis Cache và quy trình triển khai Docker Compose.")
                .createdBy(creatorId)
                .build());
    }

    private void ensureProjectStagingEnvironmentAndDeploy(TechProject project, Long ownerId, LocalDate today, LocalDateTime now) {
        if (!techProjectEnvironmentRepository.findByProjectIdOrderByEnvNameAsc(project.getId()).isEmpty()) {
            return;
        }
        TechProjectEnvironment env = techProjectEnvironmentRepository.save(TechProjectEnvironment.builder()
                .project(project)
                .envName("STAGING")
                .displayName("Staging Pre-Release (Hoàng Long)")
                .accessUrl("https://staging-hoanglong.company.vn")
                .gitBranch("staging")
                .serverHost("10.12.0.58 (Docker Compose + Nginx)")
                .status(TechEnvironmentStatus.ONLINE)
                .ownerId(ownerId)
                .notes("Môi trường kiểm thử UAT và demo Sprint cùng đại diện Hoàng Long.")
                .build());

        techDeploymentLogRepository.save(TechDeploymentLog.builder()
                .environment(env)
                .versionTag("v1.0.0-sp1")
                .commitHash("#c4e91a")
                .status(TechDeploymentStatus.SUCCESS)
                .changelog("Triển khai thành công bản nghiệm thu Sprint 1 (Hạ tầng, UI/UX, Flyway CSDL, Redis Cache & SSO OAuth2/OIDC).")
                .deployedBy(ownerId)
                .deployedAt(now.minusDays(4).withHour(14).withMinute(45))
                .build());
    }

    private void ensureMentorshipProgram(Long techDeptId, Long creatorId, Long mentorId, Long menteeId, LocalDate today) {
        if (techDeptId == null || techMentorshipProgramRepository.count() > 0) {
            return;
        }
        TechSkill focusSkill = techSkillRepository.findBySkillNameIgnoreCase("Spring Boot").orElse(null);
        techMentorshipProgramRepository.save(TechMentorshipProgram.builder()
                .departmentId(techDeptId)
                .mentorId(mentorId)
                .menteeId(menteeId)
                .focusSkill(focusSkill)
                .programTitle("Lộ trình Kèm cặp 1-1: Nguyễn Hoàng Nam kèm Phạm Hương Lan")
                .targetGoal("Lộ trình bồi dưỡng Spring Boot Nâng cao & Microservices Q4")
                .startDate(today.minusDays(78))
                .endDate(today.plusDays(14))
                .status(TechMentorshipStatus.COMPLETED)
                .graduationProposed(true)
                .mentorSummary("Mentee Phạm Hương Lan đã làm chủ Clean Architecture, áp dụng tốt Kafka vào dự án thực tế. Đề xuất Trưởng phòng duyệt Tốt nghiệp")
                .finalAssessment("Mentee Phạm Hương Lan đã làm chủ Clean Architecture, áp dụng tốt Kafka vào dự án thực tế. Đề xuất Trưởng phòng duyệt Tốt nghiệp")
                .graduationProposedAt(LocalDateTime.now(VN_ZONE).minusDays(10))
                .createdBy(creatorId)
                .build());
    }

    private void ensureProjectChatGroup(
            TechProject project,
            Long techDeptId,
            User devNam,
            User devBao,
            User devLan,
            User testerHung,
            User tpKt,
            User gdTech
    ) {
        try {
            List<Long> existing = jdbcTemplate.queryForList(
                    "SELECT id FROM chat_groups WHERE tech_project_id = ? LIMIT 1",
                    Long.class, project.getId());
            if (!existing.isEmpty()) {
                return;
            }
            String groupName = "[" + project.getProjectCode() + "] " + project.getProjectName();
            jdbcTemplate.update(
                    "INSERT INTO chat_groups(name, type, department_id, tech_project_id, created_at) VALUES (?, 'PROJECT', ?, ?, NOW())",
                    groupName, techDeptId, project.getId());
            Long groupId = jdbcTemplate.queryForObject(
                    "SELECT id FROM chat_groups WHERE tech_project_id = ? LIMIT 1",
                    Long.class, project.getId());
            if (groupId == null) return;

            for (User u : List.of(devNam, devBao, devLan, testerHung, tpKt, gdTech)) {
                if (u == null) continue;
                jdbcTemplate.update("""
                        INSERT INTO chat_group_members(group_id, user_id, joined_at, is_pinned)
                        SELECT ?, ?, NOW(), 0
                        WHERE NOT EXISTS (SELECT 1 FROM chat_group_members WHERE group_id = ? AND user_id = ?)
                        """, groupId, u.getId(), groupId, u.getId());
            }
        } catch (Exception e) {
            log.warn("[Seed][Tech] Bỏ qua tạo nhóm thảo luận dự án do: {}", e.getMessage());
        }
    }

    private TechProjectMilestone saveMilestone(
            TechProject project,
            Long sprintId,
            String title,
            String description,
            LocalDate dueDate,
            LocalDateTime completedAt,
            MilestoneStatus status,
            int weightPercent,
            int completionPercent,
            Long createdBy
    ) {
        return techProjectMilestoneRepository.save(TechProjectMilestone.builder()
                .project(project)
                .sprintId(sprintId)
                .title(title)
                .description(description)
                .dueDate(dueDate)
                .completedAt(completedAt)
                .status(status)
                .weightPercent(weightPercent)
                .completionPercent(completionPercent)
                .createdBy(createdBy)
                .build());
    }

    private void saveDod(
            TechProjectMilestone ms,
            String title,
            String description,
            boolean required,
            boolean completed,
            Long completedBy,
            LocalDateTime completedAt
    ) {
        techMilestoneDodItemRepository.save(TechMilestoneDodItem.builder()
                .milestone(ms)
                .title(title)
                .description(description)
                .isRequired(required)
                .isCompleted(completed)
                .completedBy(completedBy)
                .completedAt(completedAt)
                .build());
    }

    private TechMilestoneTask saveTask(
            TechProject project,
            TechProjectMilestone ms,
            Long assigneeId,
            String title,
            String description,
            String requiredRole,
            String priority,
            String estHours,
            LocalDate dueDate,
            String status,
            String deliverableUrl,
            String aiReason,
            Long reviewedBy,
            LocalDateTime reviewedAt,
            String reviewNote,
            Long createdBy
    ) {
        return techMilestoneTaskRepository.save(TechMilestoneTask.builder()
                .milestoneId(ms.getId())
                .projectId(project.getId())
                .assigneeId(assigneeId)
                .title(title)
                .description(description)
                .requiredRole(requiredRole)
                .priority(priority)
                .estimatedHours(new BigDecimal(estHours))
                .dueDate(dueDate)
                .status(status)
                .deliverableUrl(deliverableUrl)
                .aiGenerated(true)
                .aiAssignmentReason(aiReason)
                .reviewedBy(reviewedBy)
                .reviewedAt(reviewedAt)
                .reviewNote(reviewNote)
                .createdBy(createdBy)
                .build());
    }

    private void saveWorklog(
            TechProject project,
            TechProjectMilestone ms,
            Long taskId,
            Long userId,
            LocalDate workDate,
            WorklogType workType,
            String taskSummary,
            String referenceUrl
    ) {
        techWorklogRepository.save(TechWorklog.builder()
                .project(project)
                .milestone(ms)
                .taskId(taskId)
                .userId(userId)
                .workDate(workDate)
                .hoursSpent(new BigDecimal("4.00"))
                .workType(workType)
                .isBillable(true)
                .taskSummary(taskSummary)
                .referenceUrl(referenceUrl)
                .approvalStatus(WorklogApprovalStatus.PENDING)
                .build());
    }
}
