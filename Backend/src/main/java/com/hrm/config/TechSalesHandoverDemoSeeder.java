package com.hrm.config;

import com.hrm.common.entity.Department;
import com.hrm.common.entity.User;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.tech.entity.*;
import com.hrm.tech.repository.*;
import com.hrm.techsales.entity.TechMilestoneTask;
import com.hrm.techsales.entity.TechProjectSprint;
import com.hrm.techsales.repository.TechMilestoneTaskRepository;
import com.hrm.techsales.repository.TechProjectSprintRepository;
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

/**
 * Seeder mở rộng đồng bộ toàn bộ dữ liệu demo Tab Dự án Công nghệ (4 dự án ở 4 trạng thái
 * PLANNING, MAINTENANCE, COMPLETED, PAUSED) và Tab Bàn giao Kinh doanh (chuỗi 1-1
 * Báo giá -> Thẩm định kỹ thuật -> Hợp đồng CONFIRMED + Chữ ký + Lịch sử -> Phiếu bàn giao ACCEPTED
 * + 1 Báo giá chờ thẩm định kỹ thuật còn hạn).
 *
 * Idempotent 100%, dùng mốc ngày tương đối theo LocalDate.now(Asia/Ho_Chi_Minh) và tuân thủ
 * tuyệt đối các trigger immutable trg_sales_* trên MySQL.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TechSalesHandoverDemoSeeder {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter VN_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static final String PRJ_ERP = "PRJ-ERP-2027-001";
    private static final String PRJ_MOB = "PRJ-MOB-2026-002";
    private static final String PRJ_SAAS = "PRJ-SAAS-2026-003";
    private static final String PRJ_AI = "PRJ-AI-2026-004";

    private static final String CONTRACT_ERP = "KD-2026-000002";
    private static final String CONTRACT_MOB = "KD-2026-000003";
    private static final String CONTRACT_SAAS = "KD-2026-000004";

    private final JdbcTemplate jdbc;
    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final TechProjectRepository projectRepository;
    private final TechProjectMemberRepository memberRepository;
    private final TechProjectMilestoneRepository milestoneRepository;
    private final TechMilestoneDodItemRepository dodRepository;
    private final TechWorklogRepository worklogRepository;
    private final TechProjectSprintRepository sprintRepository;
    private final TechMilestoneTaskRepository taskRepository;
    private final TechProjectDocumentRepository documentRepository;
    private final TechProjectEnvironmentRepository environmentRepository;
    private final TechDeploymentLogRepository deploymentLogRepository;

    private record QuoteLineSpec(String productName, String description, String unit, BigDecimal qty, BigDecimal unitPrice) {}

    @Transactional
    public void seedExtendedTechAndSalesDemoData() {
        LocalDate today = LocalDate.now(VN_ZONE);
        LocalDateTime now = LocalDateTime.now(VN_ZONE);

        User tpKt = userRepository.findByEmail("truongphong_kt@hrm.vn")
                .or(() -> userRepository.findByEmail("giamdocphong@hrm.vn")).orElse(null);
        User gdTech = userRepository.findByEmail("giamdocphong@hrm.vn").orElse(tpKt);
        User devNam = userRepository.findByEmail("dev_nam@hrm.vn").orElse(null);
        User devLan = userRepository.findByEmail("dev_lan@hrm.vn").orElse(null);
        User testerHung = userRepository.findByEmail("tester_hung@hrm.vn").orElse(null);
        User devBao = userRepository.findByEmail("lehuutuongpc3467@gmail.com")
                .or(() -> userRepository.findByEmail("dev_bao@hrm.vn")).orElse(devNam);
        User devQuan = userRepository.findByEmail("dev_quan@hrm.vn").orElse(null);
        User mobileVy = userRepository.findByEmail("mobile_vy@hrm.vn").orElse(null);
        User devopsTuan = userRepository.findByEmail("devops_tuan@hrm.vn").orElse(null);
        User designKhanh = userRepository.findByEmail("design_khanh@hrm.vn").orElse(null);
        User devNgocAnh = userRepository.findByEmail("dev_ngocanh@hrm.vn").orElse(null);
        User salesDir = userRepository.findByEmail("director@sales.example.test").orElse(tpKt);
        User salesMgr = userRepository.findByEmail("manager@sales.example.test").orElse(tpKt);
        User salesEmpA = userRepository.findByEmail("employee-a@sales.example.test").orElse(salesMgr);

        if (tpKt == null || devNam == null || devLan == null || testerHung == null
                || devQuan == null || mobileVy == null || devopsTuan == null || designKhanh == null) {
            log.warn("[Seed][TechSales] Thiếu tài khoản kỹ sư mẫu, bỏ qua seed mở rộng.");
            return;
        }

        Long techDeptId = departmentRepository.findByTenPhong("Công nghệ")
                .or(() -> departmentRepository.findByTenPhong("Kỹ thuật"))
                .map(Department::getId)
                .orElse(tpKt.getDepartmentId());

        // 1. Bảo đảm 5 kỹ sư mới có trong nhóm chat Phòng Công nghệ
        ensureNewEngineersInTechChatGroup(techDeptId, List.of(devQuan, mobileVy, devopsTuan, designKhanh, devNgocAnh));

        boolean hasSales = hasTable("sales_contracts") && hasTable("sales_quotations")
                && hasTable("sales_handovers") && hasTable("sales_technical_reviews");

        // 2. Dự án 1: PRJ-ERP-2027-001 (CLIENT, PLANNING) <-> KD-2026-000002
        Long[] erpLink = hasSales
                ? ensureErpSalesChain(today, now, techDeptId, tpKt, salesDir, salesMgr, salesEmpA)
                : new Long[]{null, null};
        TechProject erpProject = ensureErpProject(today, tpKt, devQuan, devopsTuan, designKhanh, testerHung, erpLink);
        linkSalesIfMissing(erpProject, erpLink);

        // 3. Dự án 2: PRJ-MOB-2026-002 (CLIENT, MAINTENANCE) <-> KD-2026-000003
        Long[] mobLink = hasSales
                ? ensureMobileSalesChain(today, now, techDeptId, tpKt, salesDir, salesMgr, salesEmpA)
                : new Long[]{null, null};
        TechProject mobProject = ensureMobileProject(today, now, tpKt, devNam, mobileVy, devopsTuan, testerHung, salesMgr, mobLink);
        linkSalesIfMissing(mobProject, mobLink);

        // 4. Dự án 3: PRJ-SAAS-2026-003 (CLIENT, COMPLETED) <-> KD-2026-000004
        Long[] saasLink = hasSales
                ? ensureSaasSalesChain(today, now, techDeptId, gdTech, salesMgr, salesEmpA)
                : new Long[]{null, null};
        TechProject saasProject = ensureSaasProject(today, now, tpKt, gdTech, devNam, devBao, devLan, salesMgr, saasLink);
        linkSalesIfMissing(saasProject, saasLink);

        // 5. Dự án 4: PRJ-AI-2026-004 (INTERNAL, PAUSED — không liên kết Sales)
        ensureAiChatbotProject(today, now, tpKt, gdTech, devQuan, devLan, mobileVy);

        // 6. 1 Báo giá chờ thẩm định kỹ thuật (PENDING_TECHNICAL) còn hạn 30 ngày
        if (hasSales) {
            ensurePendingTechnicalQuotation(today, now, techDeptId, salesEmpA);
            ensureContractSequence(2026, 5);
            if (today.getYear() != 2026) {
                ensureContractSequence(today.getYear(), 5);
            }
        }

        log.info("[Seed][TechSales] Hoàn tất đồng bộ dữ liệu demo mở rộng Tab Dự án Công nghệ & Tab Bàn giao Kinh doanh.");
    }

    // =========================================================================
    // DỮ LIỆU THƯƠNG MẠI & BÀN GIAO (SALES -> TECH)
    // =========================================================================

    private Long[] ensureErpSalesChain(
            LocalDate today, LocalDateTime now, Long techDeptId,
            User tpKt, User salesDir, User salesMgr, User salesEmpA
    ) {
        try {
            Long oppId = ensureSalesOpportunity(
                    "minhtam@sales.example.test",
                    "[DEMO-KD] ERP Minh Tâm",
                    "Tích hợp kho, kế toán và báo cáo theo phòng ban.",
                    BigDecimal.valueOf(240_000_000L),
                    today.minusDays(4),
                    "WON");
            if (oppId == null) return new Long[]{null, null};

            Long quoteId = ensureApprovedQuotationWithReview(
                    oppId, "[DEMO-KD] Minh Tâm", "Hà Nội", "DEMO-KD-002", "[DEMO-KD] ERP Minh Tâm",
                    2, today.plusDays(19), BigDecimal.valueOf(240_000_000L),
                    "Thanh toán 40% khi ký hợp đồng, 30% sau nghiệm thu Sprint 2, 30% khi bàn giao Go-live. Bảo hành kỹ thuật 12 tháng.",
                    salesEmpA.getId(), salesDir.getId(),
                    "Khách hàng xác nhận chấp thuận phương án triển khai ERP theo phiên bản 2.",
                    "DIRECTOR",
                    "Phạm vi tùy chỉnh tích hợp kho bãi - mua hàng - vận tải và áp dụng kiến trúc Kubernetes mới; chuyển Phòng Công nghệ thẩm định trước khi duyệt.",
                    true, true,
                    "Hệ thống ERP đa kho theo thời gian thực yêu cầu thiết kế kiến trúc phân tán trên Kubernetes & PostgreSQL.",
                    techDeptId, now.minusDays(7),
                    List.of(
                            new QuoteLineSpec("[DEMO-KD] Phát triển module riêng", "[DEMO-KD] Phát triển module riêng (Kho bãi, Mua hàng, Vận tải & Báo cáo điều hành)", "Module", new BigDecimal("2.00"), BigDecimal.valueOf(80_000_000L)),
                            new QuoteLineSpec("[DEMO-KD] Triển khai phần mềm", "[DEMO-KD] Triển khai phần mềm, thiết lập hạ tầng K8s, UAT & đào tạo vận hành", "Gói", new BigDecimal("4.00"), BigDecimal.valueOf(20_000_000L))
                    ),
                    new BigDecimal("45.00"),
                    "Khả thi về mặt kỹ thuật. Đội ngũ có sẵn năng lực Node.js/NestJS, Next.js, PostgreSQL và Redis để triển khai hệ thống ERP chuỗi cung ứng theo lộ trình 12 tuần.",
                    "Lộ trình dự kiến gồm Sprint 1: Khảo sát nghiệp vụ, Kiến trúc & Prototype Figma (12 ngày công); Sprint 2: Khởi tạo Hạ tầng K8s & Module Quản lý Kho (14 ngày công); các Sprint tiếp theo hoàn thiện Mua hàng, Vận tải, Báo cáo điều hành & Go-live.",
                    "Bố trí 4 kỹ sư (Tech Lead, Backend, DevOps, UI/UX) phân bổ tổng 110% công suất trong giai đoạn lập kế hoạch và khởi tạo.",
                    tpKt.getId(), now.minusDays(6)
            );
            if (quoteId == null) return new Long[]{null, null};

            return ensureConfirmedContractAndHandover(
                    oppId, quoteId, CONTRACT_ERP,
                    today.minusDays(4), today.plusDays(88),
                    "Ông Trần Minh Tâm",
                    "https://example.test/contracts/minhtam-erp-signed.pdf",
                    "[DEMO-KD] Phát triển module riêng (Kho bãi, Mua hàng, Vận tải & Báo cáo điều hành) · 2.00 Module\n[DEMO-KD] Triển khai phần mềm, thiết lập hạ tầng K8s, UAT & đào tạo vận hành · 4.00 Gói",
                    "SP-1: Khảo sát nghiệp vụ, Kiến trúc & Prototype Figma; SP-2: Khởi tạo Hạ tầng K8s & Module Quản lý Kho; Hoàn tất triển khai & bàn giao theo kế hoạch dự án.",
                    "Thanh toán 40% khi ký hợp đồng, 30% sau nghiệm thu Sprint 2, 30% khi bàn giao Go-live. Bảo hành kỹ thuật 12 tháng.",
                    "Khởi động kickoff kỹ thuật theo kế hoạch Sprint 1.",
                    salesEmpA.getId(), salesMgr.getId(), salesDir.getId(),
                    techDeptId, salesMgr.getId(), tpKt.getId(),
                    "Đã tiếp nhận hồ sơ hợp đồng và khởi tạo dự án " + PRJ_ERP + " (đang lên kế hoạch Sprint 1 & 2).",
                    PRJ_ERP, BigDecimal.valueOf(240_000_000L), now.minusDays(3)
            );
        } catch (Exception e) {
            log.warn("[Seed][TechSales] Bỏ qua chuỗi Sales ERP Minh Tâm: {}", e.getMessage());
            return new Long[]{null, null};
        }
    }

    private Long[] ensureMobileSalesChain(
            LocalDate today, LocalDateTime now, Long techDeptId,
            User tpKt, User salesDir, User salesMgr, User salesEmpA
    ) {
        try {
            Long oppId = ensureSalesOpportunity(
                    "anphat@sales.example.test",
                    "[DEMO-KD] Mobile Banking & Ví điện tử An Phát",
                    "Xây dựng ứng dụng ngân hàng số & ví điện tử iOS/Android: chuyển tiền QR, thanh toán hóa đơn, sinh trắc học và gói bảo trì nâng cấp định kỳ.",
                    BigDecimal.valueOf(185_000_000L),
                    today.minusDays(81),
                    "WON");
            if (oppId == null) return new Long[]{null, null};

            Long quoteId = ensureApprovedQuotationWithReview(
                    oppId, "[DEMO-KD] An Phát", "TP. Hồ Chí Minh", "DEMO-KD-001", "[DEMO-KD] Mobile Banking & Ví điện tử An Phát",
                    1, today.minusDays(63), BigDecimal.valueOf(185_000_000L),
                    "Thanh toán 50% khi ký hợp đồng, 30% sau nghiệm thu v2.1, 20% khi chuyển sang giai đoạn bảo trì Q1/2027.",
                    salesEmpA.getId(), salesDir.getId(),
                    "Khách hàng xác nhận phê duyệt báo giá và kế hoạch bảo mật sinh trắc học.",
                    "DIRECTOR",
                    "Ứng dụng ví điện tử tích hợp sinh trắc học & cảnh báo gian lận đòi hỏi thẩm định bảo mật di động từ Phòng Công nghệ.",
                    true, true,
                    "Tích hợp xác thực sinh trắc học đa nền tảng iOS/Android và tối ưu hạ tầng AWS.",
                    techDeptId, now.minusDays(88),
                    List.of(
                            new QuoteLineSpec("[DEMO-KD] Phát triển module riêng", "[DEMO-KD] Phát triển module riêng (Chuyển tiền QR, Thanh toán hóa đơn & Xác thực sinh trắc học)", "Module", new BigDecimal("2.00"), BigDecimal.valueOf(80_000_000L)),
                            new QuoteLineSpec("[DEMO-KD] Triển khai phần mềm", "[DEMO-KD] Triển khai phần mềm & gói bảo trì nâng cấp định kỳ", "Gói", new BigDecimal("1.00"), BigDecimal.valueOf(20_000_000L)),
                            new QuoteLineSpec("[DEMO-KD] Đào tạo sử dụng", "[DEMO-KD] Đào tạo sử dụng & chuyển giao vận hành cho đội IT An Phát", "Buổi", new BigDecimal("1.00"), BigDecimal.valueOf(5_000_000L))
                    ),
                    new BigDecimal("40.00"),
                    "Khả thi. Nhóm Mobile (Flutter/React Native) kết hợp Backend Java 17/Spring Boot và DevOps AWS đáp ứng tốt yêu cầu hiệu năng và bảo mật giao dịch.",
                    "SP-1: Nâng cấp bảo mật sinh trắc học & Vá lỗi v2.1 (15 ngày công); SP-2: Bảo trì Q1/2027, Cảnh báo gian lận & Tối ưu AWS (12 ngày công); duy trì SLA hỗ trợ định kỳ.",
                    "Cần 1 Mobile Engineer chuyên sâu sinh trắc học, 1 Backend Senior và 1 DevOps AWS.",
                    tpKt.getId(), now.minusDays(85)
            );
            if (quoteId == null) return new Long[]{null, null};

            return ensureConfirmedContractAndHandover(
                    oppId, quoteId, CONTRACT_MOB,
                    today.minusDays(81), today.plusDays(73),
                    "Bà Nguyễn Thị An Phát",
                    "https://example.test/contracts/anphat-mobilebanking-signed.pdf",
                    "[DEMO-KD] Phát triển module riêng (Chuyển tiền QR, Thanh toán hóa đơn & Xác thực sinh trắc học) · 2.00 Module\n[DEMO-KD] Triển khai phần mềm & gói bảo trì nâng cấp định kỳ · 1.00 Gói\n[DEMO-KD] Đào tạo sử dụng & chuyển giao vận hành cho đội IT An Phát · 1.00 Buổi",
                    "SP-1: Nâng cấp bảo mật sinh trắc học & Vá lỗi v2.1; SP-2: Bảo trì Q1/2027, Cảnh báo gian lận & Tối ưu AWS.",
                    "Thanh toán 50% khi ký hợp đồng, 30% sau nghiệm thu v2.1, 20% khi chuyển sang giai đoạn bảo trì Q1/2027.",
                    "Ưu tiên kiểm thử bảo mật sinh trắc học trên cả iOS và Android.",
                    salesEmpA.getId(), salesMgr.getId(), salesDir.getId(),
                    techDeptId, salesMgr.getId(), tpKt.getId(),
                    "Đã tiếp nhận và liên kết dự án " + PRJ_MOB + " (SP-1 đã nghiệm thu, đang bảo trì SP-2).",
                    PRJ_MOB, BigDecimal.valueOf(185_000_000L), now.minusDays(80)
            );
        } catch (Exception e) {
            log.warn("[Seed][TechSales] Bỏ qua chuỗi Sales Mobile Banking An Phát: {}", e.getMessage());
            return new Long[]{null, null};
        }
    }

    private Long[] ensureSaasSalesChain(
            LocalDate today, LocalDateTime now, Long techDeptId,
            User gdTech, User salesMgr, User salesEmpA
    ) {
        try {
            Long oppId = ensureSalesOpportunity(
                    "greentech@sales.example.test",
                    "[DEMO-KD] Cổng SaaS Quản lý Năng lượng GreenTech",
                    "Nền tảng SaaS giám sát chỉ số điện năng tiêu thụ theo nhà máy, cảnh báo vượt ngưỡng và xuất báo cáo ESG định kỳ cho GreenTech.",
                    BigDecimal.valueOf(120_000_000L),
                    today.minusDays(95),
                    "WON");
            if (oppId == null) return new Long[]{null, null};

            Long quoteId = ensureApprovedQuotationWithReview(
                    oppId, "[DEMO-KD] GreenTech", "Bình Dương", "DEMO-KD-004", "[DEMO-KD] Cổng SaaS Quản lý Năng lượng GreenTech",
                    1, today.minusDays(78), BigDecimal.valueOf(120_000_000L),
                    "Thanh toán 40% khi ký, 60% sau khi nghiệm thu toàn bộ và Go-live nền tảng ESG.",
                    salesEmpA.getId(), salesMgr.getId(),
                    "Khách hàng xác nhận chấp thuận báo giá qua email.",
                    "MANAGER",
                    "Tích hợp thu thập dữ liệu cảm biến IoT điện năng & báo cáo ESG tự động; cần thẩm định kỹ thuật.",
                    true, false,
                    "Xây dựng kiến trúc multi-tenant cho nhiều nhà máy GreenTech.",
                    techDeptId, now.minusDays(101),
                    List.of(
                            new QuoteLineSpec("[DEMO-KD] Phát triển module riêng", "[DEMO-KD] Phát triển module riêng (Multi-tenant CSDL, Thu thập IoT & Dashboard ESG)", "Module", new BigDecimal("1.00"), BigDecimal.valueOf(80_000_000L)),
                            new QuoteLineSpec("[DEMO-KD] Triển khai phần mềm", "[DEMO-KD] Triển khai phần mềm, xuất báo cáo ESG tự động & Go-live", "Gói", new BigDecimal("2.00"), BigDecimal.valueOf(20_000_000L))
                    ),
                    new BigDecimal("28.00"),
                    "Khả thi cao. Kiến trúc Java 17/Spring Boot, React/TypeScript và MySQL đáp ứng tốt yêu cầu báo cáo ESG định kỳ và tách biệt dữ liệu đa nhà máy.",
                    "SP-1: Multi-tenant CSDL & Thu thập dữ liệu IoT (14 ngày công); SP-2: Dashboard ESG, Xuất báo cáo & Go-live (14 ngày công).",
                    "Bố trí đội ngũ gọn 2-3 kỹ sư Fullstack & QA kiểm thử số liệu năng lượng.",
                    gdTech.getId(), now.minusDays(99)
            );
            if (quoteId == null) return new Long[]{null, null};

            return ensureConfirmedContractAndHandover(
                    oppId, quoteId, CONTRACT_SAAS,
                    today.minusDays(95), today.minusDays(10),
                    "Ông Lê Quốc GreenTech",
                    "https://example.test/contracts/greentech-esg-saas-signed.pdf",
                    "[DEMO-KD] Phát triển module riêng (Multi-tenant CSDL, Thu thập IoT & Dashboard ESG) · 1.00 Module\n[DEMO-KD] Triển khai phần mềm, xuất báo cáo ESG tự động & Go-live · 2.00 Gói",
                    "SP-1: Multi-tenant CSDL & Thu thập dữ liệu IoT; SP-2: Dashboard ESG, Xuất báo cáo & Go-live.",
                    "Thanh toán 40% khi ký, 60% sau khi nghiệm thu toàn bộ và Go-live nền tảng ESG.",
                    "Nghiệm thu đủ 2 Sprint theo chỉ tiêu xuất báo cáo ESG.",
                    salesEmpA.getId(), salesMgr.getId(), salesMgr.getId(),
                    techDeptId, salesMgr.getId(), gdTech.getId(),
                    "Đã tiếp nhận, hoàn tất triển khai và nghiệm thu toàn bộ dự án " + PRJ_SAAS + ".",
                    PRJ_SAAS, BigDecimal.valueOf(120_000_000L), now.minusDays(94)
            );
        } catch (Exception e) {
            log.warn("[Seed][TechSales] Bỏ qua chuỗi Sales SaaS GreenTech: {}", e.getMessage());
            return new Long[]{null, null};
        }
    }

    private void ensurePendingTechnicalQuotation(LocalDate today, LocalDateTime now, Long techDeptId, User salesEmpA) {
        try {
            List<Long> oppIds = jdbc.queryForList("""
                    SELECT o.id FROM sales_opportunities o
                    JOIN sales_customers c ON c.id = o.customer_id
                    WHERE c.email = 'anphat@sales.example.test' AND o.title = '[DEMO-KD] CRM An Phát'
                    LIMIT 1
                    """, Long.class);
            if (oppIds.isEmpty()) return;
            Long oppId = oppIds.get(0);

            List<Long> existing = jdbc.queryForList(
                    "SELECT id FROM sales_quotations WHERE opportunity_id = ? AND revision = 2 LIMIT 1",
                    Long.class, oppId);
            if (!existing.isEmpty()) return;

            jdbc.update("""
                    INSERT INTO sales_quotations (
                        opportunity_id, customer_name, customer_address, customer_tax_code,
                        opportunity_title, revision, status, valid_until, discount_amount, total_amount,
                        terms, created_by, approved_by, decision_note, version, created_at,
                        approval_level, routing_reasons, custom_scope, new_technology, resource_exception,
                        exclusive_rights, strategic_exception, exception_note, technical_department_id, technical_status
                    ) VALUES (
                        ?, '[DEMO-KD] An Phát', 'TP. Hồ Chí Minh', 'DEMO-KD-001',
                        '[DEMO-KD] CRM An Phát', 2, 'PENDING_TECHNICAL', ?, 0.00, 145000000.00,
                        'Thanh toán 40% khi ký, 60% sau nghiệm thu. Giá trị báo giá đã bao gồm đào tạo đội ngũ bán hàng.',
                        ?, NULL, NULL, 1, ?,
                        'DIRECTOR', 'Phạm vi tùy chỉnh tích hợp tổng đài VoIP ghi âm tự động và xuất hóa đơn điện tử thời gian thực; chờ Phòng Công nghệ thẩm định công sức.',
                        1, 1, 0, 0, 0,
                        'Khách hàng yêu cầu tích hợp tổng đài VoIP hai chiều và đồng bộ hóa đơn điện tử realtime ngay trong CRM.',
                        ?, 'PENDING'
                    )
                    """, oppId, today.plusDays(30), salesEmpA.getId(), now.minusDays(2), techDeptId);

            Long quoteId = jdbc.queryForObject(
                    "SELECT id FROM sales_quotations WHERE opportunity_id = ? AND revision = 2 LIMIT 1",
                    Long.class, oppId);
            if (quoteId == null) return;

            insertQuotationLines(quoteId, List.of(
                    new QuoteLineSpec("[DEMO-KD] Bản quyền CRM", "[DEMO-KD] Bản quyền CRM (20 nhân viên bán hàng)", "Gói", new BigDecimal("1.00"), BigDecimal.valueOf(80_000_000L)),
                    new QuoteLineSpec("[DEMO-KD] Triển khai phần mềm", "[DEMO-KD] Triển khai phần mềm & chuyển đổi dữ liệu khách hàng", "Gói", new BigDecimal("1.00"), BigDecimal.valueOf(20_000_000L)),
                    new QuoteLineSpec("[DEMO-KD] Đào tạo sử dụng", "[DEMO-KD] Đào tạo sử dụng đội ngũ kinh doanh", "Buổi", new BigDecimal("1.00"), BigDecimal.valueOf(5_000_000L)),
                    new QuoteLineSpec("[DEMO-KD] Phát triển module riêng", "[DEMO-KD] Phát triển module tích hợp VoIP & hóa đơn điện tử thời gian thực", "Module", new BigDecimal("0.50"), BigDecimal.valueOf(80_000_000L))
            ));

            List<Long> custIds = jdbc.queryForList("SELECT id FROM sales_customers WHERE email = 'anphat@sales.example.test' LIMIT 1", Long.class);
            if (!custIds.isEmpty()) {
                jdbc.update("""
                        INSERT INTO sales_events (customer_id, entity_type, entity_id, action, actor_id, details, created_at)
                        VALUES (?, 'QUOTATION', ?, 'SUBMITTED_TECHNICAL', ?, ?, ?)
                        """, custIds.get(0), quoteId, salesEmpA.getId(),
                        "Gửi báo giá [DEMO-KD] CRM An Phát v2 sang Phòng Công nghệ thẩm định tích hợp VoIP & hóa đơn điện tử.",
                        now.minusDays(2));
            }
        } catch (Exception e) {
            log.warn("[Seed][TechSales] Bỏ qua báo giá chờ thẩm định CRM An Phát v2: {}", e.getMessage());
        }
    }

    // =========================================================================
    // 4 DỰ ÁN MỞ RỘNG (PLANNING, MAINTENANCE, COMPLETED, PAUSED)
    // =========================================================================

    private TechProject ensureErpProject(
            LocalDate today, User tpKt, User devQuan, User devopsTuan, User designKhanh, User testerHung, Long[] link
    ) {
        TechProject existing = projectRepository.findByProjectCode(PRJ_ERP).orElse(null);
        if (existing != null) return existing;

        LocalDate start = today.plusDays(4);
        LocalDate end = today.plusDays(88);
        TechProject p = projectRepository.save(TechProject.builder()
                .projectCode(PRJ_ERP)
                .projectName("Hệ thống ERP Quản trị Chuỗi cung ứng Minh Tâm")
                .projectType(ProjectType.CLIENT)
                .status(ProjectStatus.PLANNING)
                .techStack("[\"Node.js\", \"NestJS\", \"Next.js\", \"PostgreSQL\", \"Redis\", \"Docker\", \"Kubernetes\", \"Tailwind CSS\"]")
                .startDate(start)
                .endDate(end)
                .gitRepoUrl("https://github.com/company/minhtam-erp")
                .jiraUrl("https://jira.company.com/browse/MTERP")
                .figmaUrl("https://figma.com/file/minhtam-erp-ui")
                .description("Hệ thống hoạch định nguồn lực doanh nghiệp tích hợp quản lý kho bãi, mua hàng, vận tải và báo cáo điều hành thời gian thực cho Minh Tâm.")
                .clientName("[DEMO-KD] Minh Tâm")
                .contractValue(BigDecimal.valueOf(240_000_000L))
                .estimatedEffortDays(new BigDecimal("45.00"))
                .salesContractId(link[0])
                .salesHandoverId(link[1])
                .createdBy(tpKt.getId())
                .build());

        saveMember(p, devQuan.getId(), ProjectRole.TECH_LEAD, 40, start, null, true);
        saveMember(p, devopsTuan.getId(), ProjectRole.DEVOPS, 30, start, null, true);
        saveMember(p, designKhanh.getId(), ProjectRole.UI_UX_DESIGNER, 20, start, null, true);
        saveMember(p, testerHung.getId(), ProjectRole.QA_TESTER, 20, start, null, true);

        TechProjectSprint sp1 = sprintRepository.save(TechProjectSprint.builder()
                .projectId(p.getId()).sprintNumber(1).sprintCode("SP-1")
                .name("Sprint 1: Khảo sát nghiệp vụ, Kiến trúc & Prototype Figma")
                .goal("Chốt đặc tả SRS chuỗi cung ứng, thiết kế schema PostgreSQL đa kho và dựng bản mẫu Figma cho phân hệ Kho & Mua hàng.")
                .sprintType("CORE").durationWeeks(2)
                .startDate(today.plusDays(4)).endDate(today.plusDays(18))
                .plannedEffortDays(new BigDecimal("12.00")).status("PLANNED")
                .requiresClientAcceptance(true).aiGenerated(true).createdBy(devQuan.getId()).build());
        TechProjectSprint sp2 = sprintRepository.save(TechProjectSprint.builder()
                .projectId(p.getId()).sprintNumber(2).sprintCode("SP-2")
                .name("Sprint 2: Khởi tạo Hạ tầng K8s & Module Quản lý Kho")
                .goal("Thiết lập môi trường Dev/Staging trên Kubernetes và xây dựng API nhập/xuất/tồn kho đa chi nhánh.")
                .sprintType("CORE").durationWeeks(2)
                .startDate(today.plusDays(19)).endDate(today.plusDays(33))
                .plannedEffortDays(new BigDecimal("14.00")).status("PLANNED")
                .requiresClientAcceptance(true).aiGenerated(true).createdBy(devQuan.getId()).build());

        TechProjectMilestone ms1 = saveMs(p, sp1.getId(), "Chốt kiến trúc NestJS, ERD PostgreSQL & Tài liệu SRS",
                "Phê duyệt mô hình dữ liệu kho hàng, phiếu nhập xuất, luồng duyệt mua hàng và đặc tả API v1.",
                today.plusDays(11), null, MilestoneStatus.NOT_STARTED, 50, 0, devQuan.getId());
        TechProjectMilestone ms2 = saveMs(p, sp1.getId(), "Hoàn tất Design System & Wireframe Figma ERP",
                "Xây dựng bộ UI Kit chuẩn doanh nghiệp và prototype tương tác 8 màn hình quản lý kho & nhà cung cấp.",
                today.plusDays(18), null, MilestoneStatus.NOT_STARTED, 50, 0, devQuan.getId());
        TechProjectMilestone ms3 = saveMs(p, sp2.getId(), "Triển khai Cluster Kubernetes & CI/CD Pipeline",
                "Cấu hình Helm chart, tự động build/deploy qua GitHub Actions và giám sát log tập trung.",
                today.plusDays(26), null, MilestoneStatus.NOT_STARTED, 50, 0, devQuan.getId());
        TechProjectMilestone ms4 = saveMs(p, sp2.getId(), "Phát triển Core API Nhập/Xuất/Tồn kho",
                "Xây dựng endpoint kiểm kê, luân chuyển kho nội bộ và cảnh báo tồn kho tối thiểu.",
                today.plusDays(33), null, MilestoneStatus.NOT_STARTED, 50, 0, devQuan.getId());

        saveDod(ms1, "Đại diện Minh Tâm ký xác nhận tài liệu SRS & luồng kho bãi", "Phạm vi nghiệp vụ quản lý kho, PO, GRN và đối soát tồn kho được phê duyệt chính thức.", true, false, null, null);
        saveDod(ms1, "Hoàn thiện ERD PostgreSQL có index tối ưu truy vấn báo cáo", "Đảm bảo khóa ngoại, audit columns và chuẩn hóa phân vùng dữ liệu giao dịch kho.", true, false, null, null);
        saveDod(ms1, "Chốt tài liệu quy ước REST API & mã lỗi dùng chung", "Đồng thuận format response, phân trang, mã lỗi HTTP giữa Backend và Frontend.", false, false, null, null);

        saveTask(p, ms1, devQuan.getId(), "Thiết kế kiến trúc Modular Monolith NestJS & Schema PostgreSQL", "Phân tách module Inventory, Purchasing, Supplier và cấu hình migration.", "TECH_LEAD", "HIGH", "14.00", today.plusDays(9), "TODO", null, null, "Lê Minh Quân có thế mạnh NestJS & PostgreSQL SENIOR.", null, null, null, null, devQuan.getId());
        saveTask(p, ms1, testerHung.getId(), "Soạn kế hoạch kiểm thử tổng thể (Master Test Plan)", "Xác định ma trận rủi ro, kịch bản kiểm thử tích hợp chuỗi cung ứng và tiêu chí UAT.", "QA_TESTER", "MEDIUM", "8.00", today.plusDays(11), "TODO", null, null, "Đỗ Mạnh Hùng có kinh nghiệm lập kế hoạch QA & UAT.", null, null, null, null, devQuan.getId());
        saveTask(p, ms2, designKhanh.getId(), "Thiết kế Design System & Token màu sắc ERP Minh Tâm", "Chuẩn hóa component table mật độ cao, form nhập liệu kho và bộ icon nghiệp vụ.", "UI_UX_DESIGNER", "HIGH", "12.00", today.plusDays(14), "TODO", null, null, "Hoàng Gia Khánh chuyên sâu UI/UX & Tailwind CSS SENIOR.", null, null, null, null, devQuan.getId());
        saveTask(p, ms2, designKhanh.getId(), "Dựng Prototype Figma 8 màn hình Kho & Mua hàng", "Tạo clickable prototype luồng tạo PO -> duyệt -> nhập kho để lấy feedback khách hàng.", "UI_UX_DESIGNER", "HIGH", "10.00", today.plusDays(18), "TODO", null, null, "Hoàng Gia Khánh phụ trách toàn bộ trải nghiệm người dùng ERP.", null, null, null, null, devQuan.getId());
        saveTask(p, ms3, devopsTuan.getId(), "Khởi tạo hạ tầng Kubernetes Dev/Staging & CI/CD", "Thiết lập namespace, ingress TLS, pipeline tự động build Docker image và scan bảo mật.", "DEVOPS", "HIGH", "12.00", today.plusDays(25), "TODO", null, null, "Bùi Anh Tuấn đạt CKA & SENIOR Kubernetes/AWS.", null, null, null, null, devQuan.getId());
        saveTask(p, ms4, devQuan.getId(), "Xây dựng API Nhập/Xuất/Chuyển kho đa chi nhánh", "Triển khai CRUD phiếu kho đảm bảo toàn vẹn transaction và lịch sử biến động tồn kho.", "TECH_LEAD", "HIGH", "16.00", today.plusDays(32), "TODO", null, null, "Lê Minh Quân nắm vững kiến trúc giao dịch chuỗi cung ứng.", null, null, null, null, devQuan.getId());

        documentRepository.save(TechProjectDocument.builder()
                .project(p).docType(TechProjectDocumentType.ARCHITECTURE_SPEC)
                .title("Đề xuất Kiến trúc & SRS — ERP Minh Tâm v0.9")
                .url("https://confluence.company.internal/minhtam/erp-architecture-srs")
                .description("Tài liệu khảo sát nghiệp vụ, sơ đồ ngữ cảnh và kế hoạch triển khai 4 phân hệ lõi ERP.")
                .createdBy(devQuan.getId()).build());
        environmentRepository.save(TechProjectEnvironment.builder()
                .project(p).envName("DEV").displayName("Development Sandbox (Minh Tâm ERP)")
                .accessUrl("https://dev-erp.company.vn").gitBranch("develop").serverHost("k8s-dev-cluster.internal")
                .status(TechEnvironmentStatus.ONLINE).ownerId(devopsTuan.getId())
                .notes("Môi trường sandbox phục vụ khởi tạo Sprint 1.").build());

        return p;
    }

    private TechProject ensureMobileProject(
            LocalDate today, LocalDateTime now, User tpKt, User devNam, User mobileVy,
            User devopsTuan, User testerHung, User salesMgr, Long[] link
    ) {
        TechProject existing = projectRepository.findByProjectCode(PRJ_MOB).orElse(null);
        if (existing != null) return existing;

        LocalDate start = today.minusDays(78);
        LocalDate end = today.plusDays(73);
        TechProject p = projectRepository.save(TechProject.builder()
                .projectCode(PRJ_MOB)
                .projectName("Ứng dụng Mobile Banking & Ví điện tử An Phát")
                .projectType(ProjectType.CLIENT)
                .status(ProjectStatus.MAINTENANCE)
                .techStack("[\"Flutter\", \"React Native\", \"Java 17\", \"Spring Boot\", \"Redis\", \"Docker\", \"AWS\", \"CI/CD\"]")
                .startDate(start).endDate(end)
                .gitRepoUrl("https://github.com/company/anphat-mobile-wallet")
                .jiraUrl("https://jira.company.com/browse/APMOB")
                .figmaUrl("https://figma.com/file/anphat-mobile")
                .description("Ứng dụng ngân hàng số & ví điện tử trên iOS/Android: chuyển tiền QR, thanh toán hóa đơn, xác thực sinh trắc học và gói bảo trì nâng cấp định kỳ.")
                .clientName("[DEMO-KD] An Phát")
                .contractValue(BigDecimal.valueOf(185_000_000L))
                .estimatedEffortDays(new BigDecimal("40.00"))
                .salesContractId(link[0]).salesHandoverId(link[1])
                .createdBy(tpKt.getId()).build());

        saveMember(p, devNam.getId(), ProjectRole.TECH_LEAD, 30, start, null, true);
        saveMember(p, mobileVy.getId(), ProjectRole.MOBILE_DEV, 60, start, null, true);
        saveMember(p, devopsTuan.getId(), ProjectRole.DEVOPS, 30, start, null, true);
        saveMember(p, testerHung.getId(), ProjectRole.QA_TESTER, 20, start, null, true);

        TechProjectSprint sp1 = sprintRepository.save(TechProjectSprint.builder()
                .projectId(p.getId()).sprintNumber(1).sprintCode("SP-1")
                .name("Sprint 1: Nâng cấp bảo mật sinh trắc học & Vá lỗi v2.1")
                .goal("Nâng cấp FaceID/Biometric Auth, tối ưu tốc độ quét VietQR và khắc phục toàn bộ bug ưu tiên cao từ Production.")
                .sprintType("CORE").durationWeeks(3)
                .startDate(today.minusDays(61)).endDate(today.minusDays(42))
                .plannedEffortDays(new BigDecimal("15.00")).status("CLIENT_ACCEPTED")
                .requiresClientAcceptance(true).aiGenerated(true)
                .handoverNote("Đã hoàn tất 100% gói bảo trì đợt 1 và phát hành bản v2.1 lên Store.")
                .handedOverBy(devNam.getId()).handedOverAt(now.minusDays(42).withHour(15).withMinute(0))
                .salesAcceptanceNote("Khách hàng hài lòng với tốc độ quét QR mới.")
                .clientAcceptanceEvidence("Biên bản nghiệm thu bảo trì đợt 1 ngày " + today.minusDays(42).format(VN_DATE) + ".")
                .acceptedBy(salesMgr.getId()).acceptedAt(now.minusDays(42).withHour(17).withMinute(0))
                .createdBy(tpKt.getId()).build());

        TechProjectSprint sp2 = sprintRepository.save(TechProjectSprint.builder()
                .projectId(p.getId()).sprintNumber(2).sprintCode("SP-2")
                .name("Sprint 2: Bảo trì Q1/2027, Cảnh báo gian lận & Tối ưu AWS")
                .goal("Bổ sung cảnh báo đăng nhập thiết bị lạ, nâng cấp AWS Auto-Scaling giờ cao điểm và hoàn thiện kiểm thử hồi quy.")
                .sprintType("CORE").durationWeeks(3)
                .startDate(today.minusDays(6)).endDate(today.plusDays(13))
                .plannedEffortDays(new BigDecimal("12.00")).status("IN_PROGRESS")
                .requiresClientAcceptance(true).aiGenerated(true).createdBy(devNam.getId()).build());

        TechProjectMilestone ms1 = saveMs(p, sp1.getId(), "Nâng cấp SDK Sinh trắc học & Quét mã VietQR",
                "Cập nhật thư viện camera Flutter, hỗ trợ xác thực vân tay/FaceID chuẩn bảo mật ngân hàng.",
                today.minusDays(50), now.minusDays(50).withHour(16).withMinute(0), MilestoneStatus.COMPLETED, 50, 100, devNam.getId());
        TechProjectMilestone ms2 = saveMs(p, sp1.getId(), "Kiểm thử hồi quy & Phát hành Store v2.1",
                "Hoàn tất smoke test iOS/Android và phát hành bản cập nhật v2.1 ổn định.",
                today.minusDays(42), now.minusDays(42).withHour(14).withMinute(30), MilestoneStatus.COMPLETED, 50, 100, devNam.getId());
        TechProjectMilestone ms3 = saveMs(p, sp2.getId(), "Cảnh báo Thiết bị lạ & Tối ưu Push Notification",
                "Gửi cảnh báo FCM/APNs tức thì khi phát hiện đăng nhập từ thiết bị mới và tối ưu tỷ lệ gửi thành công.",
                today.plusDays(6), null, MilestoneStatus.IN_PROGRESS, 50, 33, devNam.getId());
        TechProjectMilestone ms4 = saveMs(p, sp2.getId(), "Tối ưu Chi phí AWS & Kiểm thử Tải Cao điểm",
                "Cấu hình Auto-Scaling ECS/EKS giờ cao điểm và stress test 3.000 TPS.",
                today.plusDays(13), null, MilestoneStatus.NOT_STARTED, 50, 0, devNam.getId());

        saveDod(ms1, "Pass kiểm thử sinh trắc học trên 5 dòng máy iOS/Android", "Xác thực FaceID/TouchID/Fingerprint hoạt động mượt ở cả bản release.", true, true, devNam.getId(), now.minusDays(50));
        saveDod(ms1, "Thời gian nhận diện mã VietQR trung bình < 400ms", "Đo kiểm trên ánh sáng yếu và màn hình điện thoại khác.", true, true, devNam.getId(), now.minusDays(50));
        saveDod(ms2, "App Store & CH Play duyệt phát hành bản v2.1", "Không có crash mới ghi nhận trên Firebase Crashlytics sau 24h.", true, true, devNam.getId(), now.minusDays(42));
        saveDod(ms3, "Gửi push notification cảnh báo thiết bị lạ < 3 giây", "Kiểm tra đồng thời trên FCM (Android) và APNs (iOS).", true, true, devNam.getId(), now.minusDays(2));
        saveDod(ms3, "Hoàn tất kiểm thử bảo mật chống bypass OTP", "Đảm bảo rate limit và khóa tạm khi nhập sai OTP quá 5 lần.", true, false, null, null);
        saveDod(ms4, "Cấu hình cảnh báo CloudWatch CPU/Memory > 75%", "Tự động bắn webhook về nhóm vận hành khi vượt ngưỡng.", false, true, devopsTuan.getId(), now.minusDays(1));
        saveDod(ms4, "Đạt bài stress test k6 3.000 TPS không lỗi 5xx", "Độ trễ p95 API chuyển tiền nội bộ giữ dưới 250ms.", true, false, null, null);

        TechMilestoneTask td1 = saveTask(p, ms1, mobileVy.getId(), "Tích hợp SDK FaceID & Fingerprint trên Flutter", "Hoàn thiện luồng bật/tắt đăng nhập sinh trắc học kèm mã hóa Keystore/Keychain.", "MOBILE_DEV", "HIGH", "12.00", today.minusDays(54), "DONE", null, null, null, null, devNam.getId(), now.minusDays(54), "Đạt chuẩn bảo mật mobile.", devNam.getId());
        TechMilestoneTask td2 = saveTask(p, ms1, mobileVy.getId(), "Tối ưu bộ giải mã ảnh VietQR khi thiếu sáng", "Giảm thời gian nhận diện QR từ 1.1s xuống dưới 400ms.", "MOBILE_DEV", "HIGH", "10.00", today.minusDays(50), "DONE", null, null, null, null, devNam.getId(), now.minusDays(50), "Test thực tế rất nhạy.", devNam.getId());
        TechMilestoneTask td3 = saveTask(p, ms2, testerHung.getId(), "Chạy bộ kiểm thử hồi quy iOS/Android v2.1", "Kiểm tra toàn bộ luồng nạp/rút/chuyển tiền trên thiết bị thật.", "QA_TESTER", "HIGH", "10.00", today.minusDays(45), "DONE", null, null, null, null, devNam.getId(), now.minusDays(45), "Không còn lỗi Blocker/Critical.", devNam.getId());
        saveTask(p, ms2, devopsTuan.getId(), "Tự động phát hành Fastlane lên TestFlight & CH Play", "Chuẩn hóa pipeline ký app và release track nội bộ/production.", "DEVOPS", "MEDIUM", "8.00", today.minusDays(42), "DONE", null, null, null, null, devNam.getId(), now.minusDays(42), "Pipeline chạy trơn tru.", devNam.getId());

        // SP-2: đủ 4 cột Trello (1 DONE, 2 IN_REVIEW, 1 IN_PROGRESS, 2 TODO)
        TechMilestoneTask td4 = saveTask(p, ms3, devopsTuan.getId(), "Đồng bộ chứng chỉ APNs/FCM & cấu hình topic cảnh báo", "Cập nhật key P8 mới cho Apple Push Notification và tích hợp retry hàng đợi.", "DEVOPS", "HIGH", "8.00", today.minusDays(2), "DONE", "https://github.com/company/anphat-mobile-wallet/pull/208", "Đã deploy Staging và xác nhận gửi nhận ổn định.", null, null, devNam.getId(), now.minusDays(2), "Đạt yêu cầu kỹ thuật.", devNam.getId());
        TechMilestoneTask tr1 = saveTask(p, ms3, mobileVy.getId(), "Xây dựng màn hình cảnh báo & khóa phiên thiết bị lạ", "Hiển thị chi tiết vị trí, thiết bị đăng nhập mới kèm nút Khóa tài khoản khẩn cấp 1 chạm.", "MOBILE_DEV", "CRITICAL", "10.00", today.plusDays(3), "IN_REVIEW", "https://github.com/company/anphat-mobile-wallet/pull/214", "Đã hoàn thiện UI Flutter và test trên iPhone 15 & Pixel 8. Nhờ Tech Lead duyệt giúp!", null, now, null, null, null, devNam.getId());
        TechMilestoneTask tr2 = saveTask(p, ms3, devNam.getId(), "Phát triển API phát hiện đăng nhập bất thường & thu hồi token", "So khớp device fingerprint + IP geo với Redis, tự động phát cảnh báo và revoke refresh token.", "TECH_LEAD", "HIGH", "10.00", today.plusDays(4), "IN_REVIEW", "https://github.com/company/anphat-mobile-wallet/pull/216", "Đã pass JUnit 5 (91% coverage). Kính trình Trưởng phòng / Giám đốc Công nghệ duyệt theo nguyên tắc 4 mắt.", null, now, null, null, null, tpKt.getId());
        saveTask(p, ms4, devopsTuan.getId(), "Cấu hình AWS Auto-Scaling & tối ưu Spot Instances", "Giảm 25% chi phí AWS ban đêm nhưng vẫn đảm bảo tự giãn tải khi lưu lượng tăng đột biến.", "DEVOPS", "HIGH", "10.00", today.plusDays(8), "IN_PROGRESS", null, null, null, null, null, null, null, devNam.getId());
        saveTask(p, ms4, testerHung.getId(), "Thực thi stress test k6 3.000 TPS cho API chuyển tiền", "Chạy kịch bản tải cao điểm mô phỏng giờ trưa và lập báo cáo p95/p99 latency.", "QA_TESTER", "HIGH", "8.00", today.plusDays(11), "TODO", null, null, null, null, null, null, null, devNam.getId());
        saveTask(p, ms4, mobileVy.getId(), "Cập nhật tài liệu Runbook xử lý sự cố ứng dụng v2.2", "Ghi chú mã lỗi thường gặp, quy trình rollback khẩn cấp và liên hệ trực ca.", "MOBILE_DEV", "LOW", "4.00", today.plusDays(13), "TODO", null, null, null, null, null, null, null, devNam.getId());

        // Worklogs (4 APPROVED + 2 PENDING ngày today)
        saveWorklog(p, ms1, td1.getId(), mobileVy.getId(), today.minusDays(54), "6.50", WorklogType.DEVELOPMENT, true, "Hoàn thiện tích hợp FaceID/Fingerprint & lưu khóa an toàn", "https://github.com/company/anphat-mobile-wallet/pull/182", WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(53));
        saveWorklog(p, ms1, td2.getId(), mobileVy.getId(), today.minusDays(50), "5.50", WorklogType.DEVELOPMENT, true, "Tối ưu giải mã ảnh VietQR trong điều kiện thiếu sáng", null, WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(49));
        saveWorklog(p, ms2, td3.getId(), testerHung.getId(), today.minusDays(45), "6.00", WorklogType.TESTING_QA, true, "Kiểm thử hồi quy bản v2.1 trên 6 thiết bị thật", null, WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(44));
        saveWorklog(p, ms3, td4.getId(), devopsTuan.getId(), today.minusDays(2), "6.00", WorklogType.DEPLOYMENT, true, "Cập nhật chứng chỉ APNs P8 & retry hàng đợi FCM", "https://github.com/company/anphat-mobile-wallet/pull/208", WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(1));
        saveWorklog(p, ms3, tr1.getId(), mobileVy.getId(), today, "6.00", WorklogType.DEVELOPMENT, true, "Hoàn thiện màn hình cảnh báo & khóa phiên thiết bị lạ", "https://github.com/company/anphat-mobile-wallet/pull/214", WorklogApprovalStatus.PENDING, null, null);
        saveWorklog(p, ms3, tr2.getId(), devNam.getId(), today, "7.00", WorklogType.DEVELOPMENT, true, "Phát triển API phát hiện đăng nhập bất thường & revoke token", "https://github.com/company/anphat-mobile-wallet/pull/216", WorklogApprovalStatus.PENDING, null, null);

        documentRepository.save(TechProjectDocument.builder().project(p).docType(TechProjectDocumentType.API_SWAGGER)
                .title("OpenAPI Spec — An Phát Mobile Banking v2.2").url("https://swagger.company.internal/anphat/v2.2/api-docs")
                .description("Đặc tả API ví điện tử, sinh trắc học và cảnh báo thiết bị lạ.").createdBy(devNam.getId()).build());
        documentRepository.save(TechProjectDocument.builder().project(p).docType(TechProjectDocumentType.RUNBOOK_GUIDE)
                .title("Runbook Trực ca & Xử lý Sự cố 24/7 — An Phát").url("https://confluence.company.internal/anphat/runbook-ops")
                .description("Hướng dẫn xử lý cảnh báo lỗi thanh toán, rollback bản mobile và SLA hỗ trợ.").createdBy(devopsTuan.getId()).build());

        TechProjectEnvironment prod = environmentRepository.save(TechProjectEnvironment.builder()
                .project(p).envName("PRODUCTION").displayName("Production (An Phát Live)")
                .accessUrl("https://api-banking.anphat.vn").gitBranch("main").serverHost("AWS EKS ap-southeast-1")
                .status(TechEnvironmentStatus.ONLINE).ownerId(devopsTuan.getId())
                .notes("Cụm production phục vụ người dùng thực tế 24/7.").build());
        TechProjectEnvironment stg = environmentRepository.save(TechProjectEnvironment.builder()
                .project(p).envName("STAGING").displayName("Staging UAT (An Phát)")
                .accessUrl("https://stg-banking.anphat.company.vn").gitBranch("release/v2.2").serverHost("AWS ECS Staging")
                .status(TechEnvironmentStatus.ONLINE).ownerId(devopsTuan.getId())
                .notes("Môi trường kiểm thử gói bảo trì Q1/2027.").build());
        deploymentLogRepository.save(TechDeploymentLog.builder().environment(prod).versionTag("v2.1.0").commitHash("#8f2c11")
                .status(TechDeploymentStatus.SUCCESS).changelog("Phát hành bản bảo trì FaceID/Biometric & VietQR siêu tốc.")
                .deployedBy(devopsTuan.getId()).deployedAt(now.minusDays(42)).build());
        deploymentLogRepository.save(TechDeploymentLog.builder().environment(stg).versionTag("v2.2.0-rc1").commitHash("#b44d2a")
                .status(TechDeploymentStatus.SUCCESS).changelog("Deploy bản kiểm thử cảnh báo thiết bị lạ & APNs P8 mới.")
                .deployedBy(devopsTuan.getId()).deployedAt(now.minusDays(2)).build());

        return p;
    }

    private TechProject ensureSaasProject(
            LocalDate today, LocalDateTime now, User tpKt, User gdTech,
            User devNam, User devBao, User devLan, User salesMgr, Long[] link
    ) {
        TechProject existing = projectRepository.findByProjectCode(PRJ_SAAS).orElse(null);
        if (existing != null) return existing;

        LocalDate start = today.minusDays(92);
        LocalDate end = today.minusDays(10);
        TechProject p = projectRepository.save(TechProject.builder()
                .projectCode(PRJ_SAAS)
                .projectName("Cổng SaaS Quản lý Năng lượng GreenTech")
                .projectType(ProjectType.CLIENT)
                .status(ProjectStatus.COMPLETED)
                .techStack("[\"Java 17\", \"Spring Boot\", \"React\", \"TypeScript\", \"MySQL\", \"Redis\", \"Docker\", \"Nginx\"]")
                .startDate(start).endDate(end)
                .gitRepoUrl("https://github.com/company/greentech-saas")
                .jiraUrl("https://jira.company.com/browse/GTS")
                .description("Nền tảng SaaS giám sát chỉ số điện năng tiêu thụ theo nhà máy, cảnh báo vượt ngưỡng và xuất báo cáo ESG định kỳ cho GreenTech.")
                .clientName("[DEMO-KD] GreenTech")
                .contractValue(BigDecimal.valueOf(120_000_000L))
                .estimatedEffortDays(new BigDecimal("28.00"))
                .salesContractId(link[0]).salesHandoverId(link[1])
                .createdBy(tpKt.getId()).build());

        // Thành viên cũ đã rời dự án sau nghiệm thu (isActive = false)
        saveMember(p, devNam.getId(), ProjectRole.TECH_LEAD, 30, start, end, false);
        saveMember(p, devBao.getId(), ProjectRole.BACKEND_DEV, 50, start, end, false);
        saveMember(p, devLan.getId(), ProjectRole.FRONTEND_DEV, 50, start, end, false);

        TechProjectSprint sp1 = sprintRepository.save(TechProjectSprint.builder()
                .projectId(p.getId()).sprintNumber(1).sprintCode("SP-1")
                .name("Sprint 1: Multi-tenant CSDL & Thu thập dữ liệu IoT")
                .goal("Xây dựng lõi đa doanh nghiệp (multi-tenant) và API tiếp nhận dữ liệu công tơ điện thời gian thực.")
                .sprintType("CORE").durationWeeks(5).startDate(start).endDate(today.minusDays(57))
                .plannedEffortDays(new BigDecimal("14.00")).status("CLIENT_ACCEPTED")
                .requiresClientAcceptance(true).aiGenerated(true)
                .handoverNote("Hoàn tất 100% lõi thu thập IoT và lưu trữ time-series.")
                .handedOverBy(devNam.getId()).handedOverAt(now.minusDays(57))
                .salesAcceptanceNote("Đã nghiệm thu kỹ thuật Sprint 1.")
                .clientAcceptanceEvidence("Email xác nhận từ Vũ Minh (GreenTech) ngày " + today.minusDays(57).format(VN_DATE) + ".")
                .acceptedBy(salesMgr.getId()).acceptedAt(now.minusDays(57)).createdBy(tpKt.getId()).build());
        TechProjectSprint sp2 = sprintRepository.save(TechProjectSprint.builder()
                .projectId(p.getId()).sprintNumber(2).sprintCode("SP-2")
                .name("Sprint 2: Dashboard ESG, Xuất báo cáo & Go-live")
                .goal("Hoàn thiện biểu đồ tiêu thụ điện năng, xuất báo cáo PDF/Excel và chính thức bàn giao Production.")
                .sprintType("CORE").durationWeeks(6).startDate(today.minusDays(56)).endDate(end)
                .plannedEffortDays(new BigDecimal("14.00")).status("CLIENT_ACCEPTED")
                .requiresClientAcceptance(true).aiGenerated(true)
                .handoverNote("Đã bàn giao toàn bộ hệ thống SaaS GreenTech v2.0 lên Production.")
                .handedOverBy(devNam.getId()).handedOverAt(now.minusDays(10))
                .salesAcceptanceNote("Hoàn thành toàn bộ dự án, khách hàng nghiệm thu 100%.")
                .clientAcceptanceEvidence("Biên bản bàn giao thanh lý HĐ ngày " + end.format(VN_DATE) + ".")
                .acceptedBy(salesMgr.getId()).acceptedAt(now.minusDays(10)).createdBy(tpKt.getId()).build());

        TechProjectMilestone ms1 = saveMs(p, sp1.getId(), "Kiến trúc Multi-tenant & Schema Năng lượng", "Phân tách dữ liệu độc lập theo từng doanh nghiệp thuê bao.", today.minusDays(75), now.minusDays(75), MilestoneStatus.COMPLETED, 50, 100, devNam.getId());
        TechProjectMilestone ms2 = saveMs(p, sp1.getId(), "API Tiếp nhận Dữ liệu Công tơ IoT", "Endpoint ingestion hỗ trợ batch và cache Redis kiểm tra ngưỡng.", today.minusDays(57), now.minusDays(57), MilestoneStatus.COMPLETED, 50, 100, devNam.getId());
        TechProjectMilestone ms3 = saveMs(p, sp2.getId(), "Dashboard Giám sát & Báo cáo ESG", "Hiển thị biểu đồ điện năng thời gian thực và xuất file Excel/PDF chuẩn ESG.", today.minusDays(24), now.minusDays(24), MilestoneStatus.COMPLETED, 50, 100, devNam.getId());
        TechProjectMilestone ms4 = saveMs(p, sp2.getId(), "UAT, Đào tạo & Go-live Production", "Triển khai cụm Production Docker/Nginx/SSL và đào tạo vận hành khách hàng.", end, now.minusDays(10), MilestoneStatus.COMPLETED, 50, 100, devNam.getId());

        saveDod(ms1, "Kiểm thử cô lập dữ liệu chéo giữa các tenant", null, true, true, devNam.getId(), now.minusDays(75));
        saveDod(ms3, "Xuất đúng định dạng báo cáo ESG hàng quý", null, true, true, devNam.getId(), now.minusDays(24));
        saveDod(ms4, "Đại diện GreenTech ký biên bản nghiệm thu Production", null, true, true, devNam.getId(), now.minusDays(10));

        saveTask(p, ms1, devNam.getId(), "Thiết kế cơ chế tenant resolver & schema MySQL", null, "TECH_LEAD", "HIGH", "10.00", today.minusDays(81), "DONE", null, null, null, null, gdTech.getId(), now.minusDays(81), "Đạt chuẩn bảo mật tenant.", devNam.getId());
        saveTask(p, ms1, devBao.getId(), "Cấu hình Flyway & bảng chỉ số điện năng", null, "BACKEND_DEV", "HIGH", "8.00", today.minusDays(75), "DONE", null, null, null, null, devNam.getId(), now.minusDays(75), "Hoàn thành tốt.", devNam.getId());
        saveTask(p, ms2, devBao.getId(), "Xây dựng API batch ingestion IoT & cảnh báo ngưỡng", null, "BACKEND_DEV", "HIGH", "12.00", today.minusDays(64), "DONE", null, null, null, null, devNam.getId(), now.minusDays(64), "Throughput ổn định.", devNam.getId());
        saveTask(p, ms2, devNam.getId(), "Tối ưu bộ nhớ Redis cache thống kê theo giờ", null, "TECH_LEAD", "MEDIUM", "8.00", today.minusDays(57), "DONE", null, null, null, null, gdTech.getId(), now.minusDays(57), "Giảm tải DB 60%.", devNam.getId());
        saveTask(p, ms3, devLan.getId(), "Xây dựng Dashboard biểu đồ điện năng theo nhà máy", null, "FRONTEND_DEV", "HIGH", "14.00", today.minusDays(34), "DONE", null, null, null, null, devNam.getId(), now.minusDays(34), "Giao diện rõ nét, trực quan.", devNam.getId());
        saveTask(p, ms3, devBao.getId(), "Phát triển API xuất báo cáo Excel/PDF định kỳ ESG", null, "BACKEND_DEV", "MEDIUM", "10.00", today.minusDays(24), "DONE", null, null, null, null, devNam.getId(), now.minusDays(24), "Báo cáo chuẩn mẫu khách hàng.", devNam.getId());
        saveTask(p, ms4, devLan.getId(), "Tài liệu hướng dẫn sử dụng & đào tạo GreenTech", null, "FRONTEND_DEV", "MEDIUM", "6.00", today.minusDays(15), "DONE", null, null, null, null, devNam.getId(), now.minusDays(15), "Khách hàng phản hồi tích cực.", devNam.getId());
        saveTask(p, ms4, devNam.getId(), "Go-live Production & bàn giao vận hành", null, "TECH_LEAD", "HIGH", "6.00", end, "DONE", null, null, null, null, gdTech.getId(), now.minusDays(10), "Bàn giao thành công 100%.", devNam.getId());

        saveWorklog(p, ms1, null, devNam.getId(), today.minusDays(81), "4.00", WorklogType.ARCHITECTURE, true, "Thiết kế kiến trúc multi-tenant GreenTech SaaS", null, WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(80));
        saveWorklog(p, ms1, null, devBao.getId(), today.minusDays(75), "4.00", WorklogType.DEVELOPMENT, true, "Hoàn thiện schema Flyway & index time-series", null, WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(74));
        saveWorklog(p, ms2, null, devBao.getId(), today.minusDays(64), "4.00", WorklogType.DEVELOPMENT, true, "API ingestion dữ liệu công tơ IoT", null, WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(63));
        saveWorklog(p, ms2, null, devNam.getId(), today.minusDays(57), "4.00", WorklogType.ARCHITECTURE, true, "Tối ưu Redis cache thống kê điện năng theo giờ", null, WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(56));
        saveWorklog(p, ms3, null, devLan.getId(), today.minusDays(34), "4.00", WorklogType.DEVELOPMENT, true, "Xây dựng Dashboard biểu đồ điện năng Recharts", null, WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(33));
        saveWorklog(p, ms3, null, devBao.getId(), today.minusDays(24), "4.00", WorklogType.DEVELOPMENT, true, "Xuất báo cáo Excel/PDF định kỳ ESG", null, WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(23));
        saveWorklog(p, ms4, null, devLan.getId(), today.minusDays(15), "4.00", WorklogType.MEETING, true, "Đào tạo vận hành và bàn giao tài liệu GreenTech", null, WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(14));
        saveWorklog(p, ms4, null, devNam.getId(), end, "4.00", WorklogType.DEPLOYMENT, true, "Go-live Production SaaS GreenTech v2.0.0-final", null, WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(9));

        documentRepository.save(TechProjectDocument.builder().project(p).docType(TechProjectDocumentType.ARCHITECTURE_SPEC)
                .title("Tài liệu Kiến trúc & Bàn giao — GreenTech SaaS").url("https://confluence.company.internal/greentech/final-architecture")
                .description("Hồ sơ kiến trúc hoàn chỉnh phục vụ bàn giao vận hành.").createdBy(devNam.getId()).build());
        documentRepository.save(TechProjectDocument.builder().project(p).docType(TechProjectDocumentType.RUNBOOK_GUIDE)
                .title("Hướng dẫn Vận hành & Sao lưu — GreenTech").url("https://confluence.company.internal/greentech/runbook")
                .description("Quy trình sao lưu tự động và giám sát hệ thống sau Go-live.").createdBy(devNam.getId()).build());

        TechProjectEnvironment prod = environmentRepository.save(TechProjectEnvironment.builder()
                .project(p).envName("PRODUCTION").displayName("Production (GreenTech SaaS)")
                .accessUrl("https://portal.greentech.vn").gitBranch("main").serverHost("10.20.0.15 (Docker + Nginx SSL)")
                .status(TechEnvironmentStatus.ONLINE).ownerId(devNam.getId())
                .notes("Đã bàn giao chính thức ngày " + end.format(VN_DATE) + ".").build());
        deploymentLogRepository.save(TechDeploymentLog.builder().environment(prod).versionTag("v2.0.0-final").commitHash("#2e9a77")
                .status(TechDeploymentStatus.SUCCESS).changelog("Phát hành bản hoàn tất 100% và ký biên bản thanh lý với GreenTech.")
                .deployedBy(devNam.getId()).deployedAt(now.minusDays(10)).build());

        return p;
    }

    private void ensureAiChatbotProject(
            LocalDate today, LocalDateTime now, User tpKt, User gdTech,
            User devQuan, User devLan, User mobileVy
    ) {
        if (projectRepository.findByProjectCode(PRJ_AI).isPresent()) return;

        LocalDate start = today.minusDays(42);
        LocalDate end = today.plusDays(58);
        TechProject p = projectRepository.save(TechProject.builder()
                .projectCode(PRJ_AI)
                .projectName("Nền tảng Chatbot CSKH Đa kênh Bản Việt")
                .projectType(ProjectType.INTERNAL)
                .status(ProjectStatus.PAUSED)
                .techStack("[\"Python\", \"Go (Golang)\", \"Next.js\", \"PostgreSQL\", \"Redis\", \"Docker\"]")
                .startDate(start).endDate(end)
                .gitRepoUrl("https://github.com/company/banviet-ai-chatbot")
                .jiraUrl("https://jira.company.com/browse/BVBOT")
                .description("Nền tảng trợ lý AI chăm sóc khách hàng đa kênh (Web, Zalo, Facebook). Đang tạm dừng Sprint 2 chờ chốt ngân sách GPU/API và chính sách dữ liệu khách hàng.")
                .budgetAmount(BigDecimal.valueOf(95_000_000L))
                .estimatedEffortDays(new BigDecimal("32.00"))
                .createdBy(tpKt.getId()).build());

        saveMember(p, devQuan.getId(), ProjectRole.TECH_LEAD, 20, start, null, true);
        saveMember(p, devLan.getId(), ProjectRole.FRONTEND_DEV, 20, start, null, true);
        saveMember(p, mobileVy.getId(), ProjectRole.FULLSTACK_DEV, 20, start, null, true);

        TechProjectSprint sp1 = sprintRepository.save(TechProjectSprint.builder()
                .projectId(p.getId()).sprintNumber(1).sprintCode("SP-1")
                .name("Sprint 1: Prototype RAG & Widget Chat nội bộ")
                .goal("Hoàn thành POC tìm kiếm tri thức RAG trên tài liệu FAQ và nhúng thử nghiệm widget chat.")
                .sprintType("CORE").durationWeeks(3).startDate(start).endDate(today.minusDays(22))
                .plannedEffortDays(new BigDecimal("10.00")).status("CLIENT_ACCEPTED")
                .requiresClientAcceptance(true).aiGenerated(true)
                .handoverNote("POC đạt độ chính xác trả lời 86% trên tập dữ liệu nội bộ.")
                .handedOverBy(devQuan.getId()).handedOverAt(now.minusDays(22))
                .salesAcceptanceNote("Ban điều hành đã duyệt POC Sprint 1.")
                .clientAcceptanceEvidence("Biên bản họp review POC nội bộ ngày " + today.minusDays(22).format(VN_DATE) + ".")
                .acceptedBy(gdTech.getId()).acceptedAt(now.minusDays(22)).createdBy(tpKt.getId()).build());
        TechProjectSprint sp2 = sprintRepository.save(TechProjectSprint.builder()
                .projectId(p.getId()).sprintNumber(2).sprintCode("SP-2")
                .name("Sprint 2: Kết nối Zalo OA, Facebook & Chuyển tiếp CSKH")
                .goal("Tạm hoãn khởi động Sprint 2 cho tới khi được cấp ngân sách hạ tầng LLM & phê duyệt chính sách bảo mật dữ liệu.")
                .sprintType("CORE").durationWeeks(4).startDate(today.minusDays(17)).endDate(today.plusDays(24))
                .plannedEffortDays(new BigDecimal("14.00")).status("PLANNED")
                .requiresClientAcceptance(true).aiGenerated(true).createdBy(devQuan.getId()).build());

        TechProjectMilestone ms1 = saveMs(p, sp1.getId(), "Pipeline Embedding & Vector Store POC", "Xây dựng bộ nạp tài liệu FAQ và tìm kiếm ngữ nghĩa nội bộ.", today.minusDays(30), now.minusDays(30), MilestoneStatus.COMPLETED, 50, 100, devQuan.getId());
        TechProjectMilestone ms2 = saveMs(p, sp1.getId(), "Web Chat Widget Demo & Đánh giá POC", "Hoàn thiện giao diện bong bóng chat nhúng thử lên portal nội bộ.", today.minusDays(22), now.minusDays(22), MilestoneStatus.COMPLETED, 50, 100, devQuan.getId());
        TechProjectMilestone ms3 = saveMs(p, sp2.getId(), "Tích hợp Webhook Zalo OA & Messenger", "Kết nối hai chiều tin nhắn khách hàng từ Zalo OA và Facebook Page.", today.plusDays(14), null, MilestoneStatus.NOT_STARTED, 50, 0, devQuan.getId());
        TechProjectMilestone ms4 = saveMs(p, sp2.getId(), "Cơ chế Chuyển tiếp Nhân viên CSKH & Giám sát", "Tự động bàn giao hội thoại sang chuyên viên khi độ tin cậy AI thấp.", today.plusDays(24), null, MilestoneStatus.NOT_STARTED, 50, 0, devQuan.getId());

        saveDod(ms1, "Độ chính xác truy hồi FAQ đạt tối thiểu 85%", null, true, true, devQuan.getId(), now.minusDays(30));
        saveDod(ms2, "Demo trực tiếp widget POC với Ban điều hành", null, true, true, devQuan.getId(), now.minusDays(22));

        saveTask(p, ms1, devQuan.getId(), "Thiết kế kiến trúc RAG & chỉ mục vector FAQ", null, "TECH_LEAD", "HIGH", "10.00", today.minusDays(34), "DONE", null, null, null, null, gdTech.getId(), now.minusDays(34), "Kiến trúc gọn, dễ mở rộng.", devQuan.getId());
        saveTask(p, ms1, mobileVy.getId(), "Viết dịch vụ nạp dữ liệu & đánh giá độ chính xác POC", null, "FULLSTACK_DEV", "MEDIUM", "8.00", today.minusDays(30), "DONE", null, null, null, null, devQuan.getId(), now.minusDays(30), "Đạt 86% accuracy.", devQuan.getId());
        saveTask(p, ms2, devLan.getId(), "Xây dựng Web Chat Widget responsive Next.js", null, "FRONTEND_DEV", "HIGH", "10.00", today.minusDays(22), "DONE", null, null, null, null, devQuan.getId(), now.minusDays(22), "UI mượt trên cả mobile.", devQuan.getId());
        saveTask(p, ms3, mobileVy.getId(), "Kết nối Webhook Zalo OA nhận & gửi tin nhắn", null, "FULLSTACK_DEV", "HIGH", "12.00", today.plusDays(11), "TODO", null, null, null, null, null, null, null, devQuan.getId());
        saveTask(p, ms3, devQuan.getId(), "Tích hợp Facebook Messenger Webhook & kiểm tra chữ ký", null, "TECH_LEAD", "MEDIUM", "10.00", today.plusDays(14), "TODO", null, null, null, null, null, null, null, devQuan.getId());
        saveTask(p, ms4, devLan.getId(), "Xây dựng màn hình hộp thư tiếp nhận CSKH trực tuyến", null, "FRONTEND_DEV", "HIGH", "12.00", today.plusDays(20), "TODO", null, null, null, null, null, null, null, devQuan.getId());
        saveTask(p, ms4, devQuan.getId(), "Cấu hình luật chuyển tiếp tự động & đo độ hài lòng CSAT", null, "TECH_LEAD", "MEDIUM", "8.00", today.plusDays(24), "TODO", null, null, null, null, null, null, null, devQuan.getId());

        saveWorklog(p, ms1, null, devQuan.getId(), today.minusDays(34), "4.00", WorklogType.ARCHITECTURE, false, "Thiết kế POC kiến trúc RAG nội bộ", null, WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(33));
        saveWorklog(p, ms1, null, mobileVy.getId(), today.minusDays(30), "4.00", WorklogType.DEVELOPMENT, false, "Pipeline embedding tài liệu FAQ & benchmark", null, WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(29));
        saveWorklog(p, ms2, null, devLan.getId(), today.minusDays(22), "4.00", WorklogType.DEVELOPMENT, false, "Hoàn thiện UI widget chat POC", null, WorklogApprovalStatus.APPROVED, tpKt.getId(), now.minusDays(21));

        documentRepository.save(TechProjectDocument.builder().project(p).docType(TechProjectDocumentType.ARCHITECTURE_SPEC)
                .title("Báo cáo POC RAG & Đề xuất Hạ tầng — Chatbot Bản Việt").url("https://confluence.company.internal/banviet/ai-chatbot-poc")
                .description("Kết quả thử nghiệm POC 86% accuracy và dự toán chi phí LLM/GPU.").createdBy(devQuan.getId()).build());
        environmentRepository.save(TechProjectEnvironment.builder()
                .project(p).envName("STAGING").displayName("Staging POC (Chatbot Bản Việt)")
                .accessUrl("https://poc-chatbot.company.vn").gitBranch("staging").serverHost("gpu-sandbox.internal")
                .status(TechEnvironmentStatus.MAINTENANCE).ownerId(devQuan.getId())
                .notes("Đang tạm dừng chờ cấp ngân sách triển khai Sprint 2.").build());
    }

    // =========================================================================
    // HELPER METHODS
    // =========================================================================

    private boolean hasTable(String tableName) {
        Integer cnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = ?",
                Integer.class, tableName);
        return cnt != null && cnt > 0;
    }

    private void ensureNewEngineersInTechChatGroup(Long techDeptId, List<User> engineers) {
        if (techDeptId == null || !hasTable("chat_groups") || !hasTable("chat_group_members")) return;
        try {
            List<Long> groupIds = jdbc.queryForList(
                    "SELECT id FROM chat_groups WHERE type = 'DEPARTMENT' AND department_id = ? LIMIT 1",
                    Long.class, techDeptId);
            if (groupIds.isEmpty()) return;
            Long groupId = groupIds.get(0);
            for (User u : engineers) {
                if (u == null) continue;
                jdbc.update("""
                        INSERT INTO chat_group_members(group_id, user_id, joined_at, is_pinned)
                        SELECT ?, ?, NOW(), b'0'
                        WHERE NOT EXISTS (SELECT 1 FROM chat_group_members WHERE group_id = ? AND user_id = ?)
                        """, groupId, u.getId(), groupId, u.getId());
            }
        } catch (Exception e) {
            log.warn("[Seed][TechSales] Bỏ qua thêm 5 kỹ sư vào chat nhóm Công nghệ: {}", e.getMessage());
        }
    }

    private Long ensureSalesOpportunity(
            String customerEmail, String title, String requirements,
            BigDecimal expectedValue, LocalDate expectedClose, String stage
    ) {
        List<Long> custIds = jdbc.queryForList("SELECT id FROM sales_customers WHERE email = ? LIMIT 1", Long.class, customerEmail);
        if (custIds.isEmpty()) return null;
        Long customerId = custIds.get(0);

        List<Long> existing = jdbc.queryForList(
                "SELECT id FROM sales_opportunities WHERE customer_id = ? AND title = ? LIMIT 1",
                Long.class, customerId, title);
        if (!existing.isEmpty()) {
            Long oppId = existing.get(0);
            jdbc.update("UPDATE sales_opportunities SET stage = ? WHERE id = ? AND stage <> ?", stage, oppId, stage);
            return oppId;
        }
        jdbc.update("""
                INSERT INTO sales_opportunities (customer_id, title, requirements, expected_value, expected_close, stage, loss_reason, version)
                VALUES (?, ?, ?, ?, ?, ?, NULL, 1)
                """, customerId, title, requirements, expectedValue, expectedClose, stage);
        List<Long> created = jdbc.queryForList(
                "SELECT id FROM sales_opportunities WHERE customer_id = ? AND title = ? LIMIT 1",
                Long.class, customerId, title);
        return created.isEmpty() ? null : created.get(0);
    }

    private Long ensureApprovedQuotationWithReview(
            Long oppId, String customerName, String customerAddress, String taxCode, String oppTitle,
            int revision, LocalDate validUntil, BigDecimal totalAmount, String terms,
            Long createdBy, Long approvedBy, String decisionNote, String approvalLevel, String routingReasons,
            boolean customScope, boolean newTech, String exceptionNote, Long techDeptId, LocalDateTime quoteCreatedAt,
            List<QuoteLineSpec> lines, BigDecimal effortDays, String feasibility, String deliveryPlan,
            String resourceNeeds, Long reviewedBy, LocalDateTime reviewedAt
    ) {
        List<Long> existing = jdbc.queryForList(
                "SELECT id FROM sales_quotations WHERE opportunity_id = ? AND revision = ? LIMIT 1",
                Long.class, oppId, revision);
        Long quoteId;
        if (existing.isEmpty()) {
            jdbc.update("""
                    INSERT INTO sales_quotations (
                        opportunity_id, customer_name, customer_address, customer_tax_code,
                        opportunity_title, revision, status, valid_until, discount_amount, total_amount,
                        terms, created_by, approved_by, decision_note, version, created_at,
                        approval_level, routing_reasons, custom_scope, new_technology, resource_exception,
                        exclusive_rights, strategic_exception, exception_note, technical_department_id, technical_status
                    ) VALUES (
                        ?, ?, ?, ?, ?, ?, 'ACCEPTED', ?, 0.00, ?,
                        ?, ?, ?, ?, 4, ?,
                        ?, ?, ?, ?, 0, 0, 0, ?, ?, 'APPROVED'
                    )
                    """,
                    oppId, customerName, customerAddress, taxCode, oppTitle, revision, validUntil, totalAmount,
                    terms, createdBy, approvedBy, decisionNote, quoteCreatedAt,
                    approvalLevel, routingReasons, customScope ? 1 : 0, newTech ? 1 : 0, exceptionNote, techDeptId);
            quoteId = jdbc.queryForObject(
                    "SELECT id FROM sales_quotations WHERE opportunity_id = ? AND revision = ? LIMIT 1",
                    Long.class, oppId, revision);
        } else {
            quoteId = existing.get(0);
        }
        if (quoteId == null) return null;

        Integer lineCount = jdbc.queryForObject("SELECT COUNT(*) FROM sales_quotation_lines WHERE quotation_id = ?", Integer.class, quoteId);
        if (lineCount == null || lineCount == 0) {
            insertQuotationLines(quoteId, lines);
        }

        Integer revCount = jdbc.queryForObject("SELECT COUNT(*) FROM sales_technical_reviews WHERE quotation_id = ?", Integer.class, quoteId);
        if (revCount == null || revCount == 0) {
            jdbc.update("""
                    INSERT INTO sales_technical_reviews (
                        quotation_id, approved, effort_days, feasibility, delivery_plan,
                        resource_needs, requires_executive, reviewed_by, created_at
                    ) VALUES (?, 1, ?, ?, ?, ?, 0, ?, ?)
                    """, quoteId, effortDays, feasibility, deliveryPlan, resourceNeeds, reviewedBy, reviewedAt);
        }
        return quoteId;
    }

    private void insertQuotationLines(Long quoteId, List<QuoteLineSpec> lines) {
        for (QuoteLineSpec l : lines) {
            jdbc.update("""
                    INSERT INTO sales_quotation_lines (
                        quotation_id, product_id, description, unit, quantity, unit_price,
                        catalog_price, floor_price, product_version, standard_package, standard_scope
                    )
                    SELECT ?, p.id, ?, ?, ?, ?, p.unit_price, p.floor_price, p.version, p.standard_package, p.standard_scope
                    FROM sales_products p
                    WHERE p.name = ?
                    LIMIT 1
                    """, quoteId, l.description(), l.unit(), l.qty(), l.unitPrice(), l.productName());
        }
    }

    private Long[] ensureConfirmedContractAndHandover(
            Long oppId, Long quoteId, String contractNumber,
            LocalDate signedDate, LocalDate endDate, String signer, String fileUrl,
            String scope, String milestones, String paymentTerms, String implNotes,
            Long createdBy, Long reviewedBy, Long confirmedBy,
            Long techDeptId, Long sentBy, Long receivedBy, String handoverNote,
            String projectCode, BigDecimal totalAmount, LocalDateTime handoverTime
    ) {
        Long customerId = jdbc.queryForObject(
                "SELECT customer_id FROM sales_opportunities WHERE id = ?",
                Long.class, oppId);
        List<Long> existingContracts = jdbc.queryForList(
                "SELECT id FROM sales_contracts WHERE contract_number = ? LIMIT 1",
                Long.class, contractNumber);
        Long contractId;
        if (existingContracts.isEmpty()) {
            jdbc.update("""
                    INSERT INTO sales_contracts (
                        quotation_id, contract_number, signed_date, end_date, signer, file_url,
                        scope, milestones, payment_terms, created_by, status, version,
                        implementation_notes, last_edited_by, reviewed_by, legacy_record
                    ) VALUES (
                        ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SIGNED_PENDING_CONFIRMATION', 0, ?, ?, ?, FALSE
                    )
                    """, quoteId, contractNumber, signedDate, endDate, signer, fileUrl,
                    scope, milestones, paymentTerms, createdBy, implNotes, createdBy, reviewedBy);
            contractId = jdbc.queryForObject(
                    "SELECT id FROM sales_contracts WHERE contract_number = ? LIMIT 1",
                    Long.class, contractNumber);
            if (contractId == null) return new Long[]{null, null};

            jdbc.update("""
                    INSERT INTO sales_contract_signatures (
                        contract_id, signed_date, customer_signer, company_signer, file_url, submitted_by
                    ) VALUES (?, ?, ?, 'Trịnh Văn Tổng Giám Đốc', ?, ?)
                    """, contractId, signedDate, signer, fileUrl, createdBy);
            Long sigId = jdbc.queryForObject(
                    "SELECT id FROM sales_contract_signatures WHERE contract_id = ? ORDER BY id DESC LIMIT 1",
                    Long.class, contractId);

            // Chuyển sang CONFIRMED hợp lệ với trigger trg_sales_contract_freeze
            jdbc.update("""
                    UPDATE sales_contracts
                    SET status = 'CONFIRMED', current_signature_id = ?, confirmed_by = ?, confirmed_at = ?, version = 1
                    WHERE id = ? AND status = 'SIGNED_PENDING_CONFIRMATION'
                    """, sigId, confirmedBy, handoverTime.minusHours(4), contractId);

            jdbc.update("""
                    INSERT INTO sales_contract_history (contract_id, version, action, note, snapshot, actor_id)
                    VALUES (?, 0, 'DRAFT_CREATED', NULL,
                            JSON_OBJECT('contract_number', ?, 'status', 'SIGNED_PENDING_CONFIRMATION', 'total_amount', ?), ?),
                           (?, 1, 'SIGNED_PENDING_CONFIRMATION_TO_CONFIRMED', ?,
                            JSON_OBJECT('contract_number', ?, 'status', 'CONFIRMED', 'total_amount', ?), ?)
                    """,
                    contractId, contractNumber, totalAmount, createdBy,
                    contractId, "Đã đối chiếu bản ký gốc hợp đồng " + contractNumber + ".", contractNumber, totalAmount, confirmedBy);

            jdbc.update("""
                    INSERT INTO sales_events (customer_id, entity_type, entity_id, action, actor_id, details)
                    VALUES (?, 'CONTRACT', ?, 'SIGNED_PENDING_CONFIRMATION_TO_CONFIRMED', ?, ?),
                           (?, 'OPPORTUNITY', ?, 'WON', ?, ?)
                    """,
                    customerId, contractId, confirmedBy, "Hợp đồng " + contractNumber + " đã xác nhận bản ký.",
                    customerId, oppId, confirmedBy, "Hợp đồng " + contractNumber + " đã đối chiếu bản ký.");
        } else {
            contractId = existingContracts.get(0);
        }

        List<Long> existingHandovers = jdbc.queryForList(
                "SELECT id FROM sales_handovers WHERE contract_id = ? AND recipient_department_id = ? LIMIT 1",
                Long.class, contractId, techDeptId);
        Long handoverId;
        if (existingHandovers.isEmpty()) {
            jdbc.update("""
                    INSERT INTO sales_handovers (
                        contract_id, recipient_department_id, status, sent_by, received_by,
                        response_note, created_at, responded_at, version
                    ) VALUES (?, ?, 'ACCEPTED', ?, ?, ?, ?, ?, 1)
                    """, contractId, techDeptId, sentBy, receivedBy, handoverNote, handoverTime, handoverTime.plusHours(1));
            handoverId = jdbc.queryForObject(
                    "SELECT id FROM sales_handovers WHERE contract_id = ? AND recipient_department_id = ? LIMIT 1",
                    Long.class, contractId, techDeptId);
            if (handoverId != null) {
                jdbc.update("""
                        INSERT INTO sales_events (customer_id, entity_type, entity_id, action, actor_id, details)
                        VALUES (?, 'HANDOVER', ?, 'SENT', ?, 'Công nghệ'),
                               (?, 'HANDOVER', ?, 'ACCEPT', ?, ?),
                               (?, 'CONTRACT', ?, 'PROJECT_PROVISIONED', ?, ?)
                        """,
                        customerId, handoverId, sentBy,
                        customerId, handoverId, receivedBy, "Đã tiếp nhận và liên kết dự án " + projectCode + ".",
                        customerId, contractId, receivedBy, "Phòng Công nghệ đã đồng bộ Dự án " + projectCode + ".");
            }
        } else {
            handoverId = existingHandovers.get(0);
        }
        return new Long[]{contractId, handoverId};
    }

    private void ensureContractSequence(int period, long minNextValue) {
        jdbc.update("INSERT INTO sales_contract_sequences (period, next_value) VALUES (?, ?) ON DUPLICATE KEY UPDATE next_value = GREATEST(next_value, ?)",
                period, minNextValue, minNextValue);
    }

    private void linkSalesIfMissing(TechProject project, Long[] link) {
        if (project == null || link[0] == null) return;
        if (project.getSalesContractId() == null || project.getSalesHandoverId() == null) {
            project.setSalesContractId(link[0]);
            project.setSalesHandoverId(link[1]);
            projectRepository.save(project);
        }
    }

    private void saveMember(TechProject p, Long userId, ProjectRole role, int alloc, LocalDate joinedAt, LocalDate leftAt, boolean active) {
        memberRepository.save(TechProjectMember.builder()
                .project(p).userId(userId).projectRole(role).allocationPercent(alloc)
                .joinedAt(joinedAt).leftAt(leftAt).isActive(active).build());
    }

    private TechProjectMilestone saveMs(
            TechProject p, Long sprintId, String title, String description,
            LocalDate dueDate, LocalDateTime completedAt, MilestoneStatus status,
            int weight, int completion, Long createdBy
    ) {
        return milestoneRepository.save(TechProjectMilestone.builder()
                .project(p).sprintId(sprintId).title(title).description(description)
                .dueDate(dueDate).completedAt(completedAt).status(status)
                .weightPercent(weight).completionPercent(completion).createdBy(createdBy).build());
    }

    private void saveDod(
            TechProjectMilestone ms, String title, String description,
            boolean required, boolean completed, Long completedBy, LocalDateTime completedAt
    ) {
        dodRepository.save(TechMilestoneDodItem.builder()
                .milestone(ms).title(title).description(description)
                .isRequired(required).isCompleted(completed)
                .completedBy(completedBy).completedAt(completedAt).build());
    }

    private TechMilestoneTask saveTask(
            TechProject p, TechProjectMilestone ms, Long assigneeId, String title, String description,
            String requiredRole, String priority, String estHours, LocalDate dueDate, String status,
            String deliverableUrl, String employeeNote, String aiReason, LocalDateTime submittedAt,
            Long reviewedBy, LocalDateTime reviewedAt, String reviewNote, Long createdBy
    ) {
        return taskRepository.save(TechMilestoneTask.builder()
                .milestoneId(ms.getId()).projectId(p.getId()).assigneeId(assigneeId)
                .title(title).description(description).requiredRole(requiredRole)
                .priority(priority).estimatedHours(new BigDecimal(estHours)).dueDate(dueDate)
                .status(status).deliverableUrl(deliverableUrl).employeeNote(employeeNote)
                .aiGenerated(true).aiAssignmentReason(aiReason).submittedForReviewAt(submittedAt)
                .reviewedBy(reviewedBy).reviewedAt(reviewedAt).reviewNote(reviewNote)
                .createdBy(createdBy).build());
    }

    private void saveWorklog(
            TechProject p, TechProjectMilestone ms, Long taskId, Long userId, LocalDate workDate,
            String hours, WorklogType workType, boolean billable, String summary, String refUrl,
            WorklogApprovalStatus status, Long approvedBy, LocalDateTime approvedAt
    ) {
        worklogRepository.save(TechWorklog.builder()
                .project(p).milestone(ms).taskId(taskId).userId(userId).workDate(workDate)
                .hoursSpent(new BigDecimal(hours)).workType(workType).isBillable(billable)
                .taskSummary(summary).referenceUrl(refUrl).approvalStatus(status)
                .approvedBy(approvedBy).approvedAt(approvedAt).build());
    }
}
