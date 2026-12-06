package com.hrm.techsales;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.entity.User;
import com.hrm.common.payroll.service.FinanceAccess;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.exception.AppException;
import com.hrm.notification.service.NotificationService;
import com.hrm.tech.entity.*;
import com.hrm.tech.repository.*;
import com.hrm.tech.service.TechProjectService;
import com.hrm.techhr.service.CrossDeptHandoffService;
import com.hrm.techsales.dto.TechSalesDtos.*;
import com.hrm.techsales.entity.TechMilestoneTask;
import com.hrm.techsales.entity.TechProjectSprint;
import com.hrm.techsales.entity.TechSalesChangeRequest;
import com.hrm.techsales.repository.TechMilestoneTaskRepository;
import com.hrm.techsales.repository.TechProjectSprintRepository;
import com.hrm.techsales.repository.TechSalesChangeRequestRepository;
import com.hrm.techsales.repository.TechSalesHandoverDocumentRepository;
import com.hrm.techsales.service.TechAgileAiService;
import com.hrm.techsales.service.TechSalesDocumentExtractor;
import com.hrm.techsales.service.TechSalesIntegrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Tech <-> Sales Integration, Agile Scrum Model B, Quality Gate & AI Copilot Tests")
class TechSalesIntegrationTest {

    @Mock private JdbcTemplate jdbc;
    @Mock private UserRepository userRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private TechProjectRepository projectRepository;
    @Mock private TechProjectMemberRepository memberRepository;
    @Mock private TechProjectMilestoneRepository milestoneRepository;
    @Mock private TechMilestoneDodItemRepository dodItemRepository;
    @Mock private TechWorklogRepository worklogRepository;
    @Mock private UserTechSkillRepository userTechSkillRepository;
    @Mock private TechProjectSprintRepository sprintRepository;
    @Mock private TechMilestoneTaskRepository taskRepository;
    @Mock private TechSalesChangeRequestRepository changeRequestRepository;
    @Mock private TechSalesHandoverDocumentRepository handoverDocumentRepository;
    @Mock private TechProjectService techProjectService;
    @Mock private CrossDeptHandoffService handoffService;
    @Mock private FinanceAccess financeAccess;
    @Mock private NotificationService notificationService;

    private TechAgileAiService agileAiService;
    private TechSalesIntegrationService service;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper();
        // geminiClientService = null -> test deterministic rule-engine fallback reliably offline
        agileAiService = new TechAgileAiService(null, mapper);
        service = new TechSalesIntegrationService(
                jdbc,
                userRepository,
                departmentRepository,
                projectRepository,
                memberRepository,
                milestoneRepository,
                dodItemRepository,
                worklogRepository,
                userTechSkillRepository,
                sprintRepository,
                taskRepository,
                changeRequestRepository,
                handoverDocumentRepository,
                agileAiService,
                techProjectService,
                handoffService,
                financeAccess,
                notificationService,
                mapper
        );
    }

    // ─── 1. MÔ HÌNH B: TỔNG TRỌNG SỐ MỖI SPRINT ĐỘC LẬP & TIẾN ĐỘ THEO EFFORT ───

    @Test
    @DisplayName("Mô hình B: Sprint CORE 100% (10 ngày công) + Sprint CR 0% (30 ngày công) => Dự án 25%")
    void computeOverallProgress_modelB_weightsByPlannedEffortDays() {
        TechProjectSprint coreSprint = TechProjectSprint.builder()
                .id(1L).projectId(10L).sprintNumber(1).sprintType("CORE")
                .plannedEffortDays(BigDecimal.valueOf(10)).status("CLIENT_ACCEPTED").build();
        TechProjectSprint crSprint = TechProjectSprint.builder()
                .id(2L).projectId(10L).sprintNumber(2).sprintType("CHANGE_REQUEST")
                .plannedEffortDays(BigDecimal.valueOf(30)).status("IN_PROGRESS").build();

        TechProjectMilestone m1 = TechProjectMilestone.builder()
                .id(101L).sprintId(1L).weightPercent(100).completionPercent(100).status(MilestoneStatus.COMPLETED).build();
        TechProjectMilestone m2 = TechProjectMilestone.builder()
                .id(102L).sprintId(2L).weightPercent(60).completionPercent(0).status(MilestoneStatus.NOT_STARTED).build();
        TechProjectMilestone m3 = TechProjectMilestone.builder()
                .id(103L).sprintId(2L).weightPercent(40).completionPercent(0).status(MilestoneStatus.NOT_STARTED).build();

        int overall = TechSalesIntegrationService.computeOverallProgress(
                List.of(coreSprint, crSprint), List.of(m1, m2, m3));
        assertThat(overall).isEqualTo(25);

        // Khi Sprint CR hoàn thành 50% (m2 50% * 60 + m3 50% * 40 => 50%) -> (100*10 + 50*30)/40 = 62.5 -> 63%
        m2.setCompletionPercent(50);
        m3.setCompletionPercent(50);
        int overallAfter = TechSalesIntegrationService.computeOverallProgress(
                List.of(coreSprint, crSprint), List.of(m1, m2, m3));
        assertThat(overallAfter).isEqualTo(63);
    }

    @Test
    @DisplayName("Mô hình B: Từ chối khởi tạo Sprint thủ công nếu tổng trọng số Milestone trong Sprint > 100%")
    void createManualSprint_rejectsWeightOver100WithinSingleSprint() {
        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);
        TechProject project = TechProject.builder().id(10L).projectCode("PRJ-01").projectName("HRM").build();

        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(projectRepository.findById(10L)).thenReturn(Optional.of(project));
        when(handoffService.isTechDepartment(2L)).thenReturn(true);
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(10L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));

        CreateManualSprintRequest req = new CreateManualSprintRequest();
        req.setName("Sprint 2");
        req.setDurationWeeks(2);
        req.setMilestones(List.of(
                MilestoneDraftDto.builder().title("M1").weightPercent(70).build(),
                MilestoneDraftDto.builder().title("M2").weightPercent(50).build()
        ));

        assertThatThrownBy(() -> service.createManualSprint(10L, req, 20L))
                .isInstanceOf(AppException.class)
                .hasMessageContaining("vượt quá 100%");
    }

    // ─── 2. AI #1 & AI #2 DETERMINISTIC FALLBACK ─────────────────────────────

    @Test
    @DisplayName("AI #1 Fallback: Chia hợp đồng thành Sprints, mỗi Sprint có tổng trọng số Milestone = 100%")
    void aiPlanSprints_fallbackProducesValidModelBSprints() {
        AiSprintPlanResponse plan = agileAiService.planSprintsFromContract(
                5L, 99L, "HD-2026-0099", "Tập đoàn ABC", "Hệ thống ERP Cloud Java React",
                "Xây dựng backend Spring Boot, frontend React, báo cáo PowerBI và tích hợp ERP",
                "Mốc 1: Thiết kế & Core API\nMốc 2: Giao diện & Báo cáo\nMốc 3: UAT & Go-live",
                "30/40/30", "Ưu tiên bảo mật",
                LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 26),
                BigDecimal.valueOf(60), 2, null
        );

        assertThat(plan.isGeneratedByAi()).isFalse();
        assertThat(plan.getSprints()).hasSizeGreaterThanOrEqualTo(2);
        assertThat(plan.getSuggestedTechStack()).isNotEmpty();
        for (SprintDraftDto sp : plan.getSprints()) {
            int sumWeight = sp.getMilestones().stream().mapToInt(MilestoneDraftDto::getWeightPercent).sum();
            assertThat(sumWeight).isEqualTo(100);
            assertThat(sp.getEndDate()).isAfterOrEqualTo(sp.getStartDate());
        }
    }

    @Test
    @DisplayName("AI #2 Fallback: Chia Milestone thành Task và ưu tiên phân công đúng vai trò + cân bằng tải")
    void aiDecomposeTasks_fallbackAssignsByRoleAndLoad() {
        List<TechAgileAiService.MemberCandidate> team = List.of(
                new TechAgileAiService.MemberCandidate(1L, "Nam (Tech Lead)", "TECH_LEAD", 80, 12.0, List.of("Java(EXPERT)")),
                new TechAgileAiService.MemberCandidate(2L, "Lan (Frontend)", "FRONTEND_DEV", 60, 4.0, List.of("React(EXPERT)")),
                new TechAgileAiService.MemberCandidate(3L, "Hùng (QA)", "QA_TESTER", 50, 2.0, List.of("Playwright(ADVANCED)"))
        );

        AiSuggestTasksResponse res = agileAiService.decomposeMilestoneTasks(
                55L, "Xây dựng cổng thanh toán", "Sprint 1", "Hoàn thiện lõi",
                "Xây dựng API & màn hình quản lý đơn hàng", "Backend API, giao diện và kiểm thử",
                LocalDate.of(2026, 12, 15), team
        );

        assertThat(res.getTasks()).hasSizeGreaterThanOrEqualTo(4);
        assertThat(res.getTasks()).anyMatch(t -> "FRONTEND_DEV".equals(t.getRequiredRole()) && Long.valueOf(2L).equals(t.getSuggestedAssigneeId()));
        assertThat(res.getTasks()).anyMatch(t -> "QA_TESTER".equals(t.getRequiredRole()) && Long.valueOf(3L).equals(t.getSuggestedAssigneeId()));
    }

    // ─── 3. QUALITY GATE 4 BƯỚC & PHÂN QUYỀN TECH_LEAD ───────────────────────

    @Test
    @DisplayName("Quality Gate: Kỹ sư thường bị chặn tự nhảy DONE (403), nhưng được gửi IN_REVIEW; Tech Lead duyệt DONE sẽ đồng bộ Milestone 100%")
    void qualityGate_engineerBlockedFromDirectDone_techLeadApprovesAndSyncsProgress() {
        User engineer = buildUser(30L, "Phạm Hương Lan", Role.NHAN_VIEN, 2L);
        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);

        TechProject project = TechProject.builder().id(10L).projectCode("PRJ-01").status(ProjectStatus.PLANNING).build();
        TechProjectSprint sprint = TechProjectSprint.builder().id(1L).projectId(10L).status("PLANNED").build();
        TechProjectMilestone ms = TechProjectMilestone.builder()
                .id(100L).project(project).sprintId(1L).title("M1").weightPercent(100)
                .completionPercent(0).status(MilestoneStatus.NOT_STARTED).build();
        TechMilestoneTask task = TechMilestoneTask.builder()
                .id(500L).milestoneId(100L).projectId(10L).assigneeId(30L)
                .title("Làm UI Dashboard").estimatedHours(BigDecimal.valueOf(8)).status("IN_PROGRESS").build();

        when(userRepository.findById(30L)).thenReturn(Optional.of(engineer));
        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(handoffService.isTechDepartment(2L)).thenReturn(true);
        when(taskRepository.findById(500L)).thenReturn(Optional.of(task));
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(10L, 30L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(30L).projectRole(ProjectRole.FRONTEND_DEV).isActive(true).build()));
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(10L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));

        // Kỹ sư cố tự chuyển DONE -> bị chặn 403
        UpdateTaskStatusRequest directDone = new UpdateTaskStatusRequest("DONE", "Xong rồi", "https://github.com/org/repo/pull/1");
        assertThatThrownBy(() -> service.updateMyTaskStatus(500L, directDone, 30L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // Kỹ sư nhập chuỗi không phải đường link hợp lệ ở Link Pull Request -> bị chặn 400
        assertThatThrownBy(() -> service.updateMyTaskStatus(500L,
                new UpdateTaskStatusRequest("IN_REVIEW", "Đã xong", "đã làm xong rồi"), 30L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> service.updateMyTaskStatus(500L,
                new UpdateTaskStatusRequest("IN_REVIEW", "Đã xong", "https://khongcodomain"), 30L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        // Kỹ sư không phải Tech Lead cố gọi reviewTask -> bị chặn 403
        assertThatThrownBy(() -> service.reviewTask(500L, new ReviewTaskRequest(true, "Tự duyệt"), 30L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // Task mới ở IN_PROGRESS (kỹ sư chưa bấm Gửi duyệt) -> Tech Lead cũng không được duyệt DONE sớm (409 Conflict)
        assertThatThrownBy(() -> service.reviewTask(500L, new ReviewTaskRequest(true, "Duyệt sớm"), 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.CONFLICT);

        // Kỹ sư gửi IN_REVIEW -> thành công
        when(taskRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(milestoneRepository.findById(100L)).thenReturn(Optional.of(ms));
        when(taskRepository.findByMilestoneIdOrderByIdAsc(100L)).thenReturn(List.of(task));
        when(dodItemRepository.countByMilestoneIdAndIsRequiredTrueAndIsCompletedFalse(100L)).thenReturn(0L);
        when(sprintRepository.findById(1L)).thenReturn(Optional.of(sprint));
        when(memberRepository.findByProjectIdAndIsActiveTrue(10L)).thenReturn(List.of());
        when(userRepository.findAllById(any())).thenReturn(List.of(engineer, techLead));

        MilestoneTaskDto inReviewDto = service.updateMyTaskStatus(500L,
                new UpdateTaskStatusRequest("IN_REVIEW", "Đã push PR", "https://github.com/org/repo/pull/1"), 30L);
        assertThat(inReviewDto.getStatus()).isEqualTo("IN_REVIEW");
        assertThat(ms.getCompletionPercent()).isEqualTo(0); // Chưa duyệt nên % chưa tăng!

        // Tech Lead (role NHAN_VIEN, projectRole TECH_LEAD) duyệt DONE -> đồng bộ Milestone 100% & COMPLETED
        MilestoneTaskDto doneDto = service.reviewTask(500L, new ReviewTaskRequest(true, "Code sạch, pass test"), 20L);
        assertThat(doneDto.getStatus()).isEqualTo("DONE");
        assertThat(ms.getCompletionPercent()).isEqualTo(100);
        assertThat(ms.getStatus()).isEqualTo(MilestoneStatus.COMPLETED);
        assertThat(sprint.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(project.getStatus()).isEqualTo(ProjectStatus.IN_PROGRESS);
    }

    // ─── 4. CHỐNG TẠO TRÙNG DỰ ÁN TỪ CÙNG 1 HỢP ĐỒNG (409 CONFLICT) ──────────

    @Test
    @DisplayName("Provisioning: Chặn khởi tạo trùng Dự án cho cùng 1 Hợp đồng (409 Conflict)")
    void provisionProjectFromHandover_rejectsDuplicateContract() {
        User techManager = buildUser(10L, "Trưởng phòng CN", Role.TRUONG_PHONG, 2L);
        when(userRepository.findById(10L)).thenReturn(Optional.of(techManager));
        when(handoffService.isTechDepartment(2L)).thenReturn(true);

        Map<String, Object> handoverRow = new HashMap<>();
        handoverRow.put("handover_id", 7L);
        handoverRow.put("contract_id", 88L);
        handoverRow.put("handover_status", "ACCEPTED");
        handoverRow.put("recipient_dept_name", "Công nghệ");
        handoverRow.put("contract_status", "CONFIRMED");
        handoverRow.put("contract_number", "HD-88");
        when(jdbc.queryForList(anyString(), eq(7L))).thenReturn(List.of(handoverRow));
        when(projectRepository.existsBySalesContractId(88L)).thenReturn(true);

        assertThatThrownBy(() -> service.provisionProjectFromHandover(7L, new ProvisionProjectRequest(), 10L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    // ─── 5. CHANGE REQUEST CẬP NHẬT BASELINE & BẢO MẬT B-10 BIÊN LỢI NHUẬN ───

    @Test
    @DisplayName("Change Request: Khách chấp thuận CR sẽ cộng dồn công sức, giá trị & ngày kết thúc dự án idempotent (KHÔNG sửa sales_contracts)")
    void salesDecideChangeRequest_clientApproved_updatesProjectBaselineIdempotently() {
        User salesManager = buildUser(40L, "Trưởng phòng KD", Role.TRUONG_PHONG, 5L);
        Department salesDept = new Department();
        salesDept.setId(5L);
        salesDept.setTenPhong("Kinh doanh");

        TechProject project = TechProject.builder()
                .id(10L).projectCode("PRJ-01").projectName("ERP").salesContractId(88L)
                .status(ProjectStatus.COMPLETED)
                .estimatedEffortDays(BigDecimal.valueOf(50))
                .contractValue(BigDecimal.valueOf(500_000_000L))
                .endDate(LocalDate.of(2026, 12, 31))
                .build();
        TechSalesChangeRequest cr = TechSalesChangeRequest.builder()
                .id(1L).crCode("CR-2026-0001").projectId(10L).salesContractId(88L)
                .originDept("SALES").title("Thêm module SSO").description("Tích hợp Azure AD")
                .extraEffortDays(BigDecimal.valueOf(10)).scheduleImpactDays(14)
                .status("PRICING_QUOTED").requestedBy(40L).appliedToProject(false).build();

        when(userRepository.findById(40L)).thenReturn(Optional.of(salesManager));
        when(departmentRepository.findById(5L)).thenReturn(Optional.of(salesDept));
        when(changeRequestRepository.findById(1L)).thenReturn(Optional.of(cr));
        when(projectRepository.findById(10L)).thenReturn(Optional.of(project));
        when(changeRequestRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(projectRepository.findAllById(any())).thenReturn(List.of(project));
        when(userRepository.findAllById(any())).thenReturn(List.of(salesManager));
        when(memberRepository.findByProjectIdAndIsActiveTrue(10L)).thenReturn(List.of());
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        SalesDecisionChangeRequestDto req = new SalesDecisionChangeRequestDto(
                "CLIENT_APPROVED", BigDecimal.valueOf(80_000_000L), "Khách đồng ý phụ lục 01", "Email xác nhận 27/11"
        );
        ChangeRequestResponse res = service.salesDecideChangeRequest(1L, req, 40L);

        assertThat(res.getStatus()).isEqualTo("READY_FOR_SPRINT");
        assertThat(res.isAppliedToProject()).isTrue();
        assertThat(project.getEstimatedEffortDays()).isEqualByComparingTo("60");
        assertThat(project.getContractValue()).isEqualByComparingTo("580000000");
        assertThat(project.getEndDate()).isEqualTo(LocalDate.of(2027, 1, 14));
        assertThat(project.getStatus()).isEqualTo(ProjectStatus.IN_PROGRESS);
        // Đảm bảo không bao giờ UPDATE bảng sales_contracts (bất biến)
        verify(jdbc, never()).update(contains("sales_contracts"), any(Object[].class));
    }

    @Test
    @DisplayName("Bảo mật B-10: Chặn Trưởng phòng Công nghệ & Kinh doanh xem Báo cáo Biên Lợi nhuận (403); cho phép CEO & Tài chính")
    void getProjectMargins_enforcesB10Security() {
        User techManager = buildUser(10L, "Trưởng phòng CN", Role.TRUONG_PHONG, 2L);
        User financeUser = buildUser(50L, "Kế toán trưởng", Role.TRUONG_PHONG, 3L);

        when(userRepository.findById(10L)).thenReturn(Optional.of(techManager));
        when(userRepository.findById(50L)).thenReturn(Optional.of(financeUser));
        when(financeAccess.financeDepartmentId()).thenReturn(Optional.of(3L));
        when(projectRepository.findBySalesContractIdIsNotNullOrderByCreatedAtDesc()).thenReturn(List.of());

        assertThatThrownBy(() -> service.getProjectMargins(10L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.FORBIDDEN);

        assertThat(service.getProjectMargins(50L)).isEmpty();
    }

    @Test
    @DisplayName("Trích xuất tài liệu SOW/BRD/SRS (.txt/.md/.docx) & chặn định dạng không hợp lệ")
    void documentExtractor_extractsTextAndValidatesExtension() throws Exception {
        byte[] mdBytes = "# Phụ lục Phạm vi\n- Module Quản lý đơn hàng\n- Tích hợp SSO OAuth2".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var res = TechSalesDocumentExtractor.extract("PhuLuc_PhamVi_BRD.md", mdBytes);
        assertThat(res.extension()).isEqualTo("md");
        assertThat(res.scannedPdf()).isFalse();
        assertThat(res.extractedText()).contains("Module Quản lý đơn hàng").contains("SSO OAuth2");
        assertThat(res.charCount()).isGreaterThan(20);

        // Kiểm tra trích xuất bảng & đoạn trong file .docx bằng Apache POI
        try (var doc = new org.apache.poi.xwpf.usermodel.XWPFDocument();
             var out = new java.io.ByteArrayOutputStream()) {
            doc.createParagraph().createRun().setText("Đặc tả SRS Hệ thống Thương mại điện tử");
            var tbl = doc.createTable(1, 2);
            tbl.getRow(0).getCell(0).setText("Module 1");
            tbl.getRow(0).getCell(1).setText("Giỏ hàng & Thanh toán VNPay");
            doc.write(out);
            var docxRes = TechSalesDocumentExtractor.extract("SRS_HoangLong.docx", out.toByteArray());
            assertThat(docxRes.extension()).isEqualTo("docx");
            assertThat(docxRes.extractedText()).contains("Đặc tả SRS").contains("Thanh toán VNPay");
        }

        // Chặn đuôi file không cho phép (.exe)
        assertThatThrownBy(() -> TechSalesDocumentExtractor.extract("malware.exe", new byte[]{1, 2, 3}))
                .isInstanceOf(AppException.class);
    }

    @Test
    @DisplayName("AI #1 chia Sprint KHÔNG cần bảng Sprint sẵn trong SRS: tự suy luận theo phụ thuộc kỹ thuật, đủ Java/Spring Boot, ≥ 3 Milestone/Sprint")
    void aiPlanSprints_usesProjectDescriptionAndDocumentsContext() {
        String combinedDocs = """
                --- [Phụ lục Phạm vi / BRD từ Phòng Kinh doanh | PhuLuc_HopDong_PhamVi_BRD_HoangLong_KD-2026-000001.docx] ---
                PHỤ LỤC 01 HỢP ĐỒNG KD-2026-000001
                01 | Cổng thông tin & UI/UX Doanh nghiệp | Thiết kế giao diện Desktop & Mobile responsive | Figma & Frontend hoàn chỉnh
                02 | Hệ quản trị nội dung (CMS) & Tin tức SEO | Quản lý danh mục, soạn thảo Rich Text, sitemap.xml | Lighthouse SEO >= 90
                03 | Danh mục Sản phẩm & Form Liên hệ | Hiển thị sản phẩm đa cấp, tìm kiếm và gửi báo giá | Lead lưu đầy đủ
                04 | Đăng nhập SSO (OAuth2/OIDC) & Phân quyền | Tích hợp OAuth2/OIDC với IdP nội bộ | Đăng nhập 1 chạm
                05 | Dashboard Báo cáo Quản trị & Go-live | Biểu đồ thống kê truy cập, top bài viết, xuất Excel | Báo cáo chính xác
                --- [Tài liệu kỹ thuật / SRS từ Phòng Công nghệ | SRS_DacTa_KyThuat_Website_HoangLong_v2_ThucTe.docx] ---
                Backend API | Java 17, Spring Boot 3.3, Spring Security | REST API
                Frontend Web & CMS | React 18, Vite, Tailwind CSS | Responsive Web
                Cơ sở dữ liệu & Cache | MySQL 8.0 + Redis Cache | Cache trang chủ
                Auth & SSO | sso_user_mappings, admin_roles | GET /api/auth/sso/login, POST /api/auth/sso/callback
                Lõi CMS & SEO | cms_pages, cms_articles | GET/POST/PUT /api/admin/cms/articles
                - Hiệu năng: Thời gian phản hồi API < 200ms với Redis Cache.
                - Bảo mật OWASP: Lọc HTML/XSS và chống spam Rate Limiting.
                - SEO kỹ thuật: Sinh động sitemap.xml, robots.txt và nén ảnh WebP.
                - Kiểm thử tự động E2E (Playwright): Bao phủ luồng đăng nhập SSO, xuất bản CMS và gửi Form Lead.
                - Nghiệm thu UAT & Đào tạo: Chốt biên bản UAT cùng khách hàng và đào tạo biên tập viên.
                - Triển khai Production (Go-live): Cấu hình Docker Compose, Nginx, SSL Let's Encrypt và backup MySQL.
                """;
        AiSprintPlanResponse plan = agileAiService.planSprintsFromContract(
                10L, 20L, "KD-2026-000001", "Hoàng Long", "Website TMĐT",
                "Website doanh nghiệp",
                "Triển khai trong 6 tuần (3 Sprint, mỗi Sprint 2 tuần): Sprint 1 thiết kế UI/UX. Điều kiện: Khách hàng cung cấp nhận diện tuần 1.",
                "40/60", "",
                "Xây dựng cổng TMĐT tích hợp SSO OAuth2 và CMS chuẩn SEO",
                combinedDocs,
                2, 5900,
                LocalDate.of(2026, 11, 29), LocalDate.of(2027, 2, 4),
                BigDecimal.valueOf(48.4), 2, null);

        assertThat(plan.getSprints()).hasSize(4);
        assertThat(plan.getAnalyzedDocumentsCount()).isEqualTo(2);
        assertThat(plan.getAnalyzedDocumentsChars()).isEqualTo(5900);
        assertThat(plan.getSuggestedTechStack()).contains("Java", "Spring Boot", "React", "Tailwind CSS", "MySQL", "Redis");
        assertThat(plan.getSuggestedTechStack()).doesNotContain("React Native");
        for (SprintDraftDto sp : plan.getSprints()) {
            assertThat(sp.getMilestones()).hasSizeGreaterThanOrEqualTo(3);
            int sumW = sp.getMilestones().stream().mapToInt(MilestoneDraftDto::getWeightPercent).sum();
            assertThat(sumW).isEqualTo(100);
            for (MilestoneDraftDto ms : sp.getMilestones()) {
                assertThat(ms.getTitle()).doesNotContainIgnoringCase(".docx");
                assertThat(ms.getTitle()).doesNotContain("---");
                assertThat(ms.getTitle()).doesNotContainIgnoringCase("PHỤ LỤC");
                assertThat(ms.getTitle()).doesNotContainIgnoringCase("Điều kiện:");
            }
        }
    }

    @Test
    @DisplayName("AI DoD: Luôn đề xuất tối thiểu 3 tiêu chí DoD và tối thiểu 1 tiêu chí Bắt buộc bám sát ngữ cảnh Milestone")
    void aiSuggestDod_enforcesMinThreeItemsAndAtLeastOneRequired() {
        AiSuggestDodResponse res = agileAiService.suggestMilestoneDod(
                100L,
                "Thương mại điện tử Hoàng Long",
                "Java 17, Spring Boot 3.3, React 18, MySQL 8.0, Redis, OAuth2/OIDC",
                "Xây dựng cổng TMĐT tích hợp SSO OAuth2 và CMS chuẩn SEO",
                "Website doanh nghiệp Hoàng Long",
                "Auth & SSO | sso_user_mappings, admin_roles | GET /api/auth/sso/login, POST /api/auth/sso/callback",
                2, 5853,
                "Sprint 1: Hạ tầng, Thiết kế UI/UX & Tích hợp SSO",
                "Thiết lập Staging, DB MySQL Flyway và xác thực SSO OAuth2/OIDC",
                "Tích hợp Xác thực SSO (OAuth2/OIDC) & Phân quyền RBAC",
                "Hoàn thiện API /api/auth/* và ánh xạ quyền ADMIN, EDITOR, VIEWER",
                List.of(),
                List.of()
        );

        assertThat(res.getItems()).hasSizeGreaterThanOrEqualTo(3);
        assertThat(res.getItems().stream().filter(i -> Boolean.TRUE.equals(i.getIsRequired())).count())
                .isGreaterThanOrEqualTo(1);
        assertThat(res.getAnalyzedDocumentsCount()).isEqualTo(2);
        assertThat(res.getAnalyzedDocumentsChars()).isEqualTo(5853);
        assertThat(res.getItems().stream().map(SuggestedDodItemDto::getTitle))
                .anyMatch(t -> t.toLowerCase().contains("sso") || t.toLowerCase().contains("rbac"));
    }

    @Test
    @DisplayName("Bulk DoD & Auto-Sync: Chặn < 3 DoD hoặc 0 bắt buộc; khi tick xong DoD bắt buộc cuối cùng tự đẩy Milestone 95% -> 100%")
    void bulkCreateMilestoneDod_validatesMinRulesAndSyncsProgressFrom95To100() {
        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);
        TechProject project = TechProject.builder().id(10L).projectCode("PRJ-01").status(ProjectStatus.IN_PROGRESS).build();
        TechProjectMilestone ms = TechProjectMilestone.builder()
                .id(100L).project(project).sprintId(1L).title("M1 SSO").weightPercent(35)
                .completionPercent(95).status(MilestoneStatus.IN_PROGRESS).build();
        TechMilestoneTask doneTask = TechMilestoneTask.builder()
                .id(501L).milestoneId(100L).projectId(10L).estimatedHours(BigDecimal.valueOf(8)).status("DONE").build();

        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(handoffService.isTechDepartment(2L)).thenReturn(true);
        when(milestoneRepository.findById(100L)).thenReturn(Optional.of(ms));
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(10L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));
        when(dodItemRepository.findByMilestoneIdOrderByCreatedAtAsc(100L)).thenReturn(List.of());

        // Chỉ gửi 2 tiêu chí -> bị từ chối
        BulkCreateDodRequest tooFew = new BulkCreateDodRequest(List.of(
                new DodItemDraftRequest("DoD 1", "Desc 1", true),
                new DodItemDraftRequest("DoD 2", "Desc 2", false)
        ));
        assertThatThrownBy(() -> service.bulkCreateMilestoneDod(100L, tooFew, 20L))
                .isInstanceOf(AppException.class)
                .hasMessageContaining("tối thiểu 3 tiêu chí DoD");

        // Gửi 3 tiêu chí nhưng 0 bắt buộc -> bị từ chối
        BulkCreateDodRequest noRequired = new BulkCreateDodRequest(List.of(
                new DodItemDraftRequest("DoD 1", "Desc 1", false),
                new DodItemDraftRequest("DoD 2", "Desc 2", false),
                new DodItemDraftRequest("DoD 3", "Desc 3", false)
        ));
        assertThatThrownBy(() -> service.bulkCreateMilestoneDod(100L, noRequired, 20L))
                .isInstanceOf(AppException.class)
                .hasMessageContaining("ít nhất 1 tiêu chí DoD bắt buộc");

        // Khi tích hoàn thành toàn bộ DoD bắt buộc trong khi mọi Task đã DONE -> tự bật 95% -> 100% COMPLETED
        when(taskRepository.findByMilestoneIdOrderByIdAsc(100L)).thenReturn(List.of(doneTask));
        when(dodItemRepository.countByMilestoneIdAndIsRequiredTrueAndIsCompletedFalse(100L)).thenReturn(0L);
        when(sprintRepository.findById(1L)).thenReturn(Optional.empty());
        when(milestoneRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.syncProgressAfterDodChange(10L, 100L);
        assertThat(ms.getCompletionPercent()).isEqualTo(100);
        assertThat(ms.getStatus()).isEqualTo(MilestoneStatus.COMPLETED);
    }

    @Test
    @DisplayName("AI #2 Assignment Reason: Tự động làm giàu lý do chung chung bằng Tên kỹ sư, Vai trò, Kỹ năng, % Tải và chuẩn Dev viết Unit Test")
    void aiAssignmentReason_enrichesGenericReasonWithEngineerProfileAndUnitTestRule() {
        var backendDev = new TechAgileAiService.MemberCandidate(
                7L, "TRẦN QUỐC BẢO", "BACKEND_DEV", 50, 0.0, List.of("Java(SENIOR)", "Spring Boot(MIDDLE)"));

        String enrichedUnitTest = TechAgileAiService.buildPersuasiveAssignmentReason(
                "Đảm bảo tiêu chí DoD về độ phủ Unit Test backend cho module xác thực.",
                backendDev, "BACKEND_DEV", "Viết JUnit 5 Unit Test cho Module Xác thực (Đạt >= 80%)");
        assertThat(enrichedUnitTest)
                .contains("TRẦN QUỐC BẢO")
                .contains("Backend Dev")
                .contains("50%")
                .contains("Java(SENIOR)")
                .contains("Unit Test");

        String enrichedFeature = TechAgileAiService.buildPersuasiveAssignmentReason(
                "Thực hiện phân hệ bảo mật và tích hợp SSO cốt lõi trong Milestone.",
                backendDev, "BACKEND_DEV", "Tích hợp xác thực SSO");
        assertThat(enrichedFeature)
                .contains("TRẦN QUỐC BẢO")
                .contains("Backend Dev")
                .contains("50%")
                .contains("0h task tồn");
    }

    @Test
    @DisplayName("AI #2B Sprint: Phân rã tổng hợp tách biệt tuyệt đối giữa các Milestone trong cùng Sprint, không lộn việc & không trùng task")
    void aiDecomposeSprintTasks_keepsMilestonesStrictlySeparatedAndDeduplicated() {
        List<TechAgileAiService.MemberCandidate> team = List.of(
                new TechAgileAiService.MemberCandidate(1L, "Nguyễn Hoàng Nam", "TECH_LEAD", 30, 8.0, List.of("Java(EXPERT)")),
                new TechAgileAiService.MemberCandidate(2L, "Phạm Hương Lan", "FRONTEND_DEV", 50, 28.0, List.of("React(SENIOR)")),
                new TechAgileAiService.MemberCandidate(3L, "TRẦN QUỐC BẢO", "BACKEND_DEV", 50, 16.0, List.of("Java(SENIOR)", "MySQL(SENIOR)")),
                new TechAgileAiService.MemberCandidate(4L, "Đỗ Mạnh Hùng", "QA_TESTER", 50, 8.0, List.of("Playwright(MIDDLE)"))
        );
        var skippedM1 = new TechAgileAiService.SprintMilestoneInput(
                101L, "Thiết kế UI/UX Doanh nghiệp & Khởi tạo dự án", "Figma & khung React/Spring Boot",
                LocalDate.of(2026, 12, 4), 35, List.of(), List.of("Thiết kế Figma 5 phân hệ"));
        var targetM2 = new TechAgileAiService.SprintMilestoneInput(
                102L, "Thiết lập CSDL MySQL & Cấu trúc Migration", "Flyway migration sso_user_mappings, admin_roles và Redis Cache",
                LocalDate.of(2026, 12, 8), 35, List.of("- [BẮT BUỘC] Flyway chạy sạch trên DB trắng"), List.of());
        var targetM3 = new TechAgileAiService.SprintMilestoneInput(
                103L, "Tích hợp Xác thực SSO (OAuth2/OIDC) & Phân quyền RBAC", "API /api/auth/sso/* và RBAC ADMIN/EDITOR/VIEWER",
                LocalDate.of(2026, 12, 12), 30, List.of("- [BẮT BUỘC] Đăng nhập SSO 1 chạm thành công"), List.of());

        AiSuggestSprintTasksResponse res = agileAiService.decomposeSprintTasks(
                1L, "SP-1", "Sprint 1: Hạ tầng, UI/UX & SSO", "Thiết lập nền tảng & SSO",
                LocalDate.of(2026, 11, 29), LocalDate.of(2026, 12, 12), BigDecimal.valueOf(10),
                "Website Hoàng Long", "Java 17, Spring Boot 3.3, React 18, MySQL 8.0, Redis",
                "Cổng TMĐT tích hợp SSO & CMS", "Website doanh nghiệp",
                "Auth & SSO | sso_user_mappings | GET /api/auth/sso/login", 2, 5853,
                List.of(targetM2, targetM3), List.of(skippedM1), team);

        assertThat(res.getSkippedMilestonesCount()).isEqualTo(1);
        assertThat(res.getMilestones()).extracting(MilestoneTaskPlanDto::getMilestoneId).containsExactly(102L, 103L);

        MilestoneTaskPlanDto planM2 = res.getMilestones().get(0);
        MilestoneTaskPlanDto planM3 = res.getMilestones().get(1);

        assertThat(planM2.getTasks()).hasSizeGreaterThanOrEqualTo(3);
        assertThat(planM3.getTasks()).hasSizeGreaterThanOrEqualTo(3);

        // Kiểm tra tách biệt tuyệt đối: M2 là DB/Migration (không lẫn SSO login), M3 là SSO/RBAC (không lẫn Flyway)
        assertThat(planM2.getTasks()).anyMatch(t -> t.getTitle().toLowerCase().contains("migration") || t.getTitle().toLowerCase().contains("erd"));
        assertThat(planM2.getTasks()).noneMatch(t -> t.getTitle().toLowerCase().contains("oauth2"));
        assertThat(planM3.getTasks()).anyMatch(t -> t.getTitle().toLowerCase().contains("sso") || t.getTitle().toLowerCase().contains("rbac"));
        assertThat(planM3.getTasks()).noneMatch(t -> t.getTitle().toLowerCase().contains("flyway"));

        // Kiểm tra không trùng tiêu đề giữa 2 milestone & không vượt dueDate của từng milestone
        Set<String> allTitles = new HashSet<>();
        for (SuggestedTaskDto t : planM2.getTasks()) {
            assertThat(allTitles.add(t.getTitle().toLowerCase())).isTrue();
            assertThat(t.getDueDate()).isBeforeOrEqualTo(targetM2.dueDate());
            assertThat(t.getAssignmentReason()).contains("task tồn");
        }
        for (SuggestedTaskDto t : planM3.getTasks()) {
            assertThat(allTitles.add(t.getTitle().toLowerCase())).isTrue();
            assertThat(t.getDueDate()).isBeforeOrEqualTo(targetM3.dueDate());
            assertThat(t.getAssignmentReason()).contains("task tồn");
        }
    }

    @Test
    @DisplayName("Bulk Save Sprint Tasks: Chặn milestoneId thuộc Sprint khác & lưu đồng bộ nhiều Milestone kèm 1 thông báo gộp/kỹ sư")
    void bulkCreateSprintTasks_validatesSprintOwnershipAndSavesMultipleMilestones() {
        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);
        TechProject project = TechProject.builder().id(10L).projectCode("PRJ-01").projectName("Hoàng Long").status(ProjectStatus.IN_PROGRESS).build();
        TechProjectSprint sprint = TechProjectSprint.builder().id(1L).projectId(10L).sprintCode("SP-1").name("Sprint 1").build();
        TechProjectMilestone ms102 = TechProjectMilestone.builder().id(102L).project(project).sprintId(1L).title("M2 DB").dueDate(LocalDate.of(2026, 12, 8)).build();
        TechProjectMilestone ms103 = TechProjectMilestone.builder().id(103L).project(project).sprintId(1L).title("M3 SSO").dueDate(LocalDate.of(2026, 12, 12)).build();

        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(sprintRepository.findById(1L)).thenReturn(Optional.of(sprint));
        when(projectRepository.findById(10L)).thenReturn(Optional.of(project));
        when(handoffService.isTechDepartment(2L)).thenReturn(true);
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(10L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));
        when(milestoneRepository.findBySprintIdOrderByDueDateAscIdAsc(1L)).thenReturn(List.of(ms102, ms103));

        // Chặn milestoneId lạ (999L không thuộc Sprint 1)
        BulkCreateSprintTasksRequest invalidReq = new BulkCreateSprintTasksRequest(List.of(
                new MilestoneTasksBatchItem(999L, List.of(new CreateSingleTaskRequest("Task lạc", "", "BACKEND_DEV", "HIGH", BigDecimal.valueOf(4), null, 30L, true, null)))
        ));
        assertThatThrownBy(() -> service.bulkCreateSprintTasks(1L, invalidReq, 20L))
                .isInstanceOf(AppException.class)
                .hasMessageContaining("không thuộc Sprint");

        // Lưu hợp lệ cho cả M2 và M3 cùng lúc
        when(taskRepository.save(any())).thenAnswer(inv -> {
            TechMilestoneTask t = inv.getArgument(0);
            t.setId(t.getMilestoneId() * 10);
            return t;
        });
        when(milestoneRepository.findById(102L)).thenReturn(Optional.of(ms102));
        when(milestoneRepository.findById(103L)).thenReturn(Optional.of(ms103));
        when(taskRepository.findByMilestoneIdOrderByIdAsc(anyLong())).thenReturn(List.of());
        when(memberRepository.findByProjectIdAndIsActiveTrue(10L)).thenReturn(List.of());
        when(userRepository.findAllById(any())).thenReturn(List.of());

        BulkCreateSprintTasksRequest validReq = new BulkCreateSprintTasksRequest(List.of(
                new MilestoneTasksBatchItem(102L, List.of(new CreateSingleTaskRequest("Flyway Migration", "Desc", "BACKEND_DEV", "HIGH", BigDecimal.valueOf(8), null, 30L, true, "Reason"))),
                new MilestoneTasksBatchItem(103L, List.of(new CreateSingleTaskRequest("API SSO OAuth2", "Desc", "BACKEND_DEV", "HIGH", BigDecimal.valueOf(10), null, 30L, true, "Reason")))
        ));
        List<MilestoneTaskDto> saved = service.bulkCreateSprintTasks(1L, validReq, 20L);
        assertThat(saved).hasSize(2);
        assertThat(saved).extracting(MilestoneTaskDto::getMilestoneId).containsExactlyInAnyOrder(102L, 103L);
        // Kỹ sư 30L nhận 2 task ở 2 milestone -> chỉ gửi 1 thông báo gộp cho cả Sprint
        verify(notificationService, times(1)).createNotification(eq(30L), eq("TECH_TASK_ASSIGNED"), contains("2 Task mới"), anyString(), eq("THONG_TIN"), eq("/employee/my-projects?tab=tasks"));
    }

    @Test
    @DisplayName("Worklog theo Task: getMySprintTasks tổng hợp chính xác số giờ đã log (loggedHours) và số lần log (worklogCount)")
    void getMySprintTasks_aggregatesLoggedHoursAndCountPerTask() {
        TechProject project = TechProject.builder().id(10L).projectCode("PRJ-01").projectName("Hoàng Long").build();
        TechProjectSprint sprint = TechProjectSprint.builder().id(1L).projectId(10L).sprintCode("SP-1").name("Sprint 1").status("IN_PROGRESS").build();
        TechProjectMilestone ms = TechProjectMilestone.builder().id(100L).project(project).sprintId(1L).title("M1 UI/UX").build();
        TechMilestoneTask t1 = TechMilestoneTask.builder()
                .id(501L).projectId(10L).milestoneId(100L).assigneeId(30L)
                .title("Thiết kế Figma").estimatedHours(BigDecimal.valueOf(16)).status("IN_PROGRESS").build();
        TechMilestoneTask t2 = TechMilestoneTask.builder()
                .id(502L).projectId(10L).milestoneId(100L).assigneeId(30L)
                .title("Khởi tạo React").estimatedHours(BigDecimal.valueOf(12)).status("TODO").build();

        when(taskRepository.findByAssigneeIdOrderByDueDateAscIdDesc(30L)).thenReturn(List.of(t1, t2));
        when(projectRepository.findAllById(any())).thenReturn(List.of(project));
        when(milestoneRepository.findAllById(any())).thenReturn(List.of(ms));
        when(sprintRepository.findAllById(any())).thenReturn(List.of(sprint));
        when(worklogRepository.summarizeLoggedHoursByTaskIds(any()))
                .thenReturn(Collections.singletonList(new Object[]{501L, new BigDecimal("6.50"), 2L}));

        List<MySprintTaskItemDto> items = service.getMySprintTasks(30L);
        assertThat(items).hasSize(2);
        assertThat(items.get(0).getLoggedHours()).isEqualByComparingTo("6.50");
        assertThat(items.get(0).getWorklogCount()).isEqualTo(2);
        assertThat(items.get(1).getLoggedHours()).isEqualByComparingTo("0");
        assertThat(items.get(1).getWorklogCount()).isZero();
    }

    @Test
    @DisplayName("Nguyên tắc 4 mắt (SoD): Tech Lead bị chặn tự duyệt Task của chính mình (403); Trưởng phòng Công nghệ duyệt DONE thành công")
    void reviewTask_blocksTechLeadSelfApproval_allowsTechManagerToApprove() {
        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);
        User techManager = buildUser(10L, "Trưởng phòng Công nghệ", Role.TRUONG_PHONG, 2L);
        TechProject project = TechProject.builder().id(10L).projectCode("PRJ-01").status(ProjectStatus.IN_PROGRESS).build();
        TechProjectMilestone ms = TechProjectMilestone.builder()
                .id(100L).project(project).sprintId(1L).title("M1").weightPercent(100)
                .completionPercent(0).status(MilestoneStatus.IN_PROGRESS).build();
        TechMilestoneTask leadTask = TechMilestoneTask.builder()
                .id(600L).milestoneId(100L).projectId(10L).assigneeId(20L)
                .title("Thiết lập Docker Compose & Staging").estimatedHours(BigDecimal.valueOf(8)).status("IN_REVIEW").build();

        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(userRepository.findById(10L)).thenReturn(Optional.of(techManager));
        when(handoffService.isTechDepartment(2L)).thenReturn(true);
        when(taskRepository.findById(600L)).thenReturn(Optional.of(leadTask));
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(10L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));

        // Tech Lead cố tự duyệt Task của chính mình -> bị chặn 403 Forbidden
        assertThatThrownBy(() -> service.reviewTask(600L, new ReviewTaskRequest(true, "Tự duyệt"), 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // Trưởng phòng Công nghệ duyệt DONE Task của Tech Lead -> thành công
        when(taskRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(milestoneRepository.findById(100L)).thenReturn(Optional.of(ms));
        when(taskRepository.findByMilestoneIdOrderByIdAsc(100L)).thenReturn(List.of(leadTask));
        when(dodItemRepository.countByMilestoneIdAndIsRequiredTrueAndIsCompletedFalse(100L)).thenReturn(0L);
        when(sprintRepository.findById(1L)).thenReturn(Optional.empty());
        when(memberRepository.findByProjectIdAndIsActiveTrue(10L)).thenReturn(List.of());
        when(userRepository.findAllById(any())).thenReturn(List.of(techLead, techManager));

        MilestoneTaskDto approved = service.reviewTask(600L, new ReviewTaskRequest(true, "Cấu hình Staging chuẩn"), 10L);
        assertThat(approved.getStatus()).isEqualTo("DONE");
        assertThat(approved.getReviewedBy()).isEqualTo(10L);
    }

    @Test
    @DisplayName("Nghiệm thu Sprint tuần tự: Chặn xác nhận/Rework khi mới bàn giao (HANDED_OVER_TO_SALES); phải bấm Gửi khách hàng (SUBMIT_TO_CLIENT) trước")
    void decideSprintAcceptance_enforcesSubmitToClientBeforeAcceptOrRework() {
        User salesManager = buildUser(40L, "Trưởng phòng KD", Role.TRUONG_PHONG, 5L);
        Department salesDept = new Department();
        salesDept.setId(5L);
        salesDept.setTenPhong("Kinh doanh");
        TechProject project = TechProject.builder().id(10L).projectCode("PRJ-01").projectName("Hoàng Long").salesContractId(88L).status(ProjectStatus.IN_PROGRESS).build();
        TechProjectSprint sprint = TechProjectSprint.builder().id(1L).projectId(10L).sprintNumber(1).sprintCode("SP-1").name("Sprint 1").status("HANDED_OVER_TO_SALES").build();

        when(userRepository.findById(40L)).thenReturn(Optional.of(salesManager));
        when(departmentRepository.findById(5L)).thenReturn(Optional.of(salesDept));
        when(sprintRepository.findById(1L)).thenReturn(Optional.of(sprint));
        when(projectRepository.findById(10L)).thenReturn(Optional.of(project));

        // Chưa gửi khách hàng -> chặn CLIENT_ACCEPTED & REWORK_REQUIRED (409 Conflict)
        assertThatThrownBy(() -> service.decideSprintAcceptance(1L, new SprintAcceptanceDecisionRequest("CLIENT_ACCEPTED", "OK", "Biên bản"), 40L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThatThrownBy(() -> service.decideSprintAcceptance(1L, new SprintAcceptanceDecisionRequest("REWORK_REQUIRED", "Lỗi giao diện trang chủ", null), 40L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.CONFLICT);

        // Bấm Gửi khách hàng -> chuyển SUBMITTED_TO_CLIENT thành công
        when(sprintRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(projectRepository.findBySalesContractIdIsNotNullOrderByCreatedAtDesc()).thenReturn(List.of());
        service.decideSprintAcceptance(1L, new SprintAcceptanceDecisionRequest("SUBMIT_TO_CLIENT", "Đã gửi khách", null), 40L);
        assertThat(sprint.getStatus()).isEqualTo("SUBMITTED_TO_CLIENT");

        // Khi đã SUBMITTED_TO_CLIENT: chặn căn cứ quá ngắn / toàn ký tự đặc biệt / đường link sai định dạng (400)
        assertThatThrownBy(() -> service.decideSprintAcceptance(1L, new SprintAcceptanceDecisionRequest("CLIENT_ACCEPTED", "", "ok"), 40L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> service.decideSprintAcceptance(1L, new SprintAcceptanceDecisionRequest("CLIENT_ACCEPTED", "", "....."), 40L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> service.decideSprintAcceptance(1L, new SprintAcceptanceDecisionRequest("CLIENT_ACCEPTED", "", "https://khongcodomain"), 40L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        // Chấp nhận đoạn văn bản đa dòng đầy đủ ý nghĩa
        when(sprintRepository.findByProjectIdOrderBySprintNumberAsc(10L)).thenReturn(List.of(sprint));
        when(changeRequestRepository.findByProjectIdOrderByCreatedAtDesc(10L)).thenReturn(List.of());
        when(memberRepository.findByProjectIdAndIsActiveTrue(10L)).thenReturn(List.of());
        service.decideSprintAcceptance(1L, new SprintAcceptanceDecisionRequest(
                "CLIENT_ACCEPTED", "Đạt chuẩn", "Biên bản nghiệm thu UAT Sprint 1 số BB-01 ngày 30/11/2026.\nÔng Nguyễn Văn A đã ký xác nhận."), 40L);
        assertThat(sprint.getStatus()).isEqualTo("CLIENT_ACCEPTED");
        assertThat(sprint.getClientAcceptanceEvidence()).contains("BB-01");
    }

    @Test
    @DisplayName("Change Request kèm tệp .docx: Trích xuất toàn văn từ tệp tải lên và truyền vào AI #1 chia Sprint CR nối tiếp (3 mốc = 100%)")
    void createChangeRequestWithDocument_extractsDocxAndFeedsAiCrSprintPlanner() throws Exception {
        User salesManager = buildUser(40L, "Trưởng phòng KD", Role.TRUONG_PHONG, 5L);
        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);
        Department salesDept = new Department();
        salesDept.setId(5L);
        salesDept.setTenPhong("Kinh doanh");
        TechProject project = TechProject.builder()
                .id(10L).projectCode("PRJ-KD-2026-000001").projectName("Website TMĐT Hoàng Long")
                .salesContractId(88L).techStack("[\"Java 17\",\"Spring Boot 3.3\",\"React 18\",\"MySQL 8.0\",\"Redis\"]")
                .description("Cổng TMĐT Hoàng Long tích hợp SSO nội bộ và CMS SEO")
                .status(ProjectStatus.IN_PROGRESS).build();

        byte[] docxBytes;
        try (var doc = new org.apache.poi.xwpf.usermodel.XWPFDocument();
             var out = new java.io.ByteArrayOutputStream()) {
            doc.createParagraph().createRun().setText("ĐẶC TẢ CHANGE REQUEST: BỔ SUNG ĐĂNG NHẬP SSO AZURE AD (MICROSOFT ENTRA ID)");
            doc.createParagraph().createRun().setText("1. Tích hợp OAuth2/OIDC PKCE với Azure AD: GET /api/auth/azure/login, POST /api/auth/azure/callback");
            doc.createParagraph().createRun().setText("2. Đồng bộ nhóm Microsoft Graph /me/memberOf vào bảng azure_ad_group_role_mappings và RBAC");
            doc.createParagraph().createRun().setText("3. Trang quản trị cấu hình Tenant ID / Client Secret mã hóa AES-256-GCM trên React 18");
            doc.write(out);
            docxBytes = out.toByteArray();
        }
        var mockFile = new org.springframework.mock.web.MockMultipartFile(
                "file",
                "CR_MoTaChiTiet_BoSung_SSO_AzureAD_HoangLong.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                docxBytes);

        when(userRepository.findById(40L)).thenReturn(Optional.of(salesManager));
        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(departmentRepository.findById(5L)).thenReturn(Optional.of(salesDept));
        when(projectRepository.findById(10L)).thenReturn(Optional.of(project));
        when(changeRequestRepository.count()).thenReturn(0L);
        when(changeRequestRepository.save(any())).thenAnswer(inv -> {
            TechSalesChangeRequest e = inv.getArgument(0);
            e.setId(77L);
            return e;
        });
        when(projectRepository.findAllById(any())).thenReturn(List.of(project));
        when(userRepository.findAllById(any())).thenReturn(List.of(salesManager));
        when(memberRepository.findByProjectIdAndIsActiveTrue(10L)).thenReturn(List.of());
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        CreateChangeRequestDto createReq = new CreateChangeRequestDto(
                10L, 88L, 1L, "Bổ sung đăng nhập SSO Azure AD", null, "NEW_FEATURE", null, null, null);
        ChangeRequestResponse created = service.createChangeRequestWithDocument(createReq, mockFile, 40L);

        assertThat(created.isHasReqDoc()).isTrue();
        assertThat(created.getReqDocFileName()).isEqualTo("CR_MoTaChiTiet_BoSung_SSO_AzureAD_HoangLong.docx");
        assertThat(created.getReqDocCharCount()).isGreaterThan(100);
        assertThat(created.getDescription()).contains("SSO AZURE AD");

        // Kiểm tra AI #1 lập kế hoạch Sprint CR đọc được tệp CR đính kèm + ngữ cảnh dự án
        TechSalesChangeRequest storedCr = TechSalesChangeRequest.builder()
                .id(77L).crCode("CR-2026-0001").projectId(10L).salesContractId(88L)
                .title("Bổ sung đăng nhập SSO Azure AD")
                .description(created.getDescription())
                .reqDocFileName(created.getReqDocFileName())
                .reqDocExtractedText("Tích hợp OAuth2/OIDC PKCE Azure AD và Microsoft Graph RBAC")
                .reqDocCharCount(created.getReqDocCharCount())
                .extraEffortDays(BigDecimal.valueOf(10))
                .status("READY_FOR_SPRINT").build();

        when(changeRequestRepository.findById(77L)).thenReturn(Optional.of(storedCr));
        when(handoffService.isTechDepartment(2L)).thenReturn(true);
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(10L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));
        when(sprintRepository.findByProjectIdOrderBySprintNumberAsc(10L)).thenReturn(List.of(
                TechProjectSprint.builder().id(1L).projectId(10L).sprintNumber(1).sprintCode("SP-1").sprintType("CORE")
                        .name("Sprint 1").startDate(LocalDate.of(2026, 11, 29)).endDate(LocalDate.of(2026, 12, 12)).build()));

        SprintDraftDto draft = service.aiPlanCrSprint(77L, 2, 20L);
        assertThat(draft.getSprintNumber()).isEqualTo(2);
        assertThat(draft.getCrDocFileName()).isEqualTo("CR_MoTaChiTiet_BoSung_SSO_AzureAD_HoangLong.docx");
        assertThat(draft.getAnalyzedDocumentsCount()).isGreaterThanOrEqualTo(1);
        assertThat(draft.getMilestones()).hasSize(3);
        int sumWeight = draft.getMilestones().stream().mapToInt(MilestoneDraftDto::getWeightPercent).sum();
        assertThat(sumWeight).isEqualTo(100);
    }

    @Test
    @DisplayName("Sprint CR Chèn làm ngay & Tự lùi lịch: Chèn đúng vào #2 sau SP-1, lùi SP-3 trước SP-2 (giảm dần tránh đụng UNIQUE KEY), dời hạn Milestone/Task +14 ngày và chuyển SP-2 về PLANNED")
    void createOrMergeCrSprint_insertImmediatelyAndShift_shiftsDownwardInDescendingOrder() {
        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);
        TechProject project = TechProject.builder()
                .id(10L).projectCode("PRJ-KD-2026-000001").projectName("Website TMĐT Hoàng Long")
                .salesContractId(88L).status(ProjectStatus.IN_PROGRESS)
                .startDate(LocalDate.of(2026, 11, 29)).endDate(LocalDate.of(2027, 1, 9))
                .build();

        TechProjectSprint sp1 = TechProjectSprint.builder()
                .id(1L).projectId(10L).sprintNumber(1).sprintCode("SP-1").sprintType("CORE")
                .name("Sprint 1: Hạ tầng & SSO").status("CLIENT_ACCEPTED")
                .startDate(LocalDate.of(2026, 11, 29)).endDate(LocalDate.of(2026, 12, 12))
                .plannedEffortDays(BigDecimal.TEN).build();
        // SP-2 vừa tự bật IN_PROGRESS sau khi SP-1 nghiệm thu, nhưng chưa có Milestone/Task nào khởi công
        TechProjectSprint sp2 = TechProjectSprint.builder()
                .id(2L).projectId(10L).sprintNumber(2).sprintCode("SP-2").sprintType("CORE")
                .name("Sprint 2: Lõi CMS").status("IN_PROGRESS")
                .startDate(LocalDate.of(2026, 12, 13)).endDate(LocalDate.of(2026, 12, 26))
                .plannedEffortDays(BigDecimal.TEN).build();
        TechProjectSprint sp3 = TechProjectSprint.builder()
                .id(3L).projectId(10L).sprintNumber(3).sprintCode("SP-3").sprintType("CORE")
                .name("Sprint 3: Danh mục sản phẩm").status("PLANNED")
                .startDate(LocalDate.of(2026, 12, 27)).endDate(LocalDate.of(2027, 1, 9))
                .plannedEffortDays(BigDecimal.TEN).build();

        TechProjectMilestone msSp2 = TechProjectMilestone.builder()
                .id(201L).project(project).sprintId(2L).title("M1 CMS")
                .dueDate(LocalDate.of(2026, 12, 20)).status(MilestoneStatus.NOT_STARTED)
                .weightPercent(100).completionPercent(0).build();
        TechMilestoneTask taskSp2 = TechMilestoneTask.builder()
                .id(301L).projectId(10L).milestoneId(201L).title("T1 CMS")
                .dueDate(LocalDate.of(2026, 12, 19)).status("TODO").build();

        TechSalesChangeRequest cr = TechSalesChangeRequest.builder()
                .id(77L).crCode("CR-2026-0001").projectId(10L).salesContractId(88L)
                .title("Bổ sung đăng nhập SSO Azure AD").description("Tích hợp Microsoft Entra ID")
                .extraEffortDays(BigDecimal.TEN).scheduleImpactDays(14)
                .status("READY_FOR_SPRINT").salesOwnerId(40L).build();

        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(handoffService.isTechDepartment(2L)).thenReturn(true);
        when(changeRequestRepository.findById(77L)).thenReturn(Optional.of(cr));
        when(projectRepository.findById(10L)).thenReturn(Optional.of(project));
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(10L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));
        when(memberRepository.existsByProjectIdAndUserIdAndIsActiveTrue(10L, 20L)).thenReturn(true);
        when(sprintRepository.findByProjectIdOrderBySprintNumberAsc(10L)).thenReturn(List.of(sp1, sp2, sp3));
        when(milestoneRepository.findByProjectIdOrderByDueDateAscIdAsc(10L)).thenReturn(List.of(msSp2));
        when(taskRepository.findByProjectIdOrderByMilestoneIdAscIdAsc(10L)).thenReturn(List.of(taskSp2));
        when(milestoneRepository.findBySprintIdOrderByDueDateAscIdAsc(2L)).thenReturn(List.of(msSp2));
        when(milestoneRepository.findBySprintIdOrderByDueDateAscIdAsc(3L)).thenReturn(List.of());
        when(taskRepository.findByMilestoneIdOrderByIdAsc(201L)).thenReturn(List.of(taskSp2));

        // 1. Kiểm tra aiPlanCrSprint trả đúng thông tin gợi ý chèn làm ngay
        SprintDraftDto draft = service.aiPlanCrSprint(77L, 2, 20L);
        assertThat(draft.getInsertSprintNumber()).isEqualTo(2);
        assertThat(draft.getInsertStartDate()).isEqualTo(LocalDate.of(2026, 12, 13));
        assertThat(draft.getInsertEndDate()).isEqualTo(LocalDate.of(2026, 12, 26));
        assertThat(draft.getInsertAfterSprintCode()).isEqualTo("SP-1");
        assertThat(draft.getShiftableSprintsCount()).isEqualTo(2);
        assertThat(draft.getShiftableSprintCodes()).containsExactly("SP-2", "SP-3");

        // 2. Thực hiện createOrMergeCrSprint với insertImmediatelyAndShift = true
        when(sprintRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(sprintRepository.save(any())).thenAnswer(inv -> {
            TechProjectSprint s = inv.getArgument(0);
            if (s.getId() == null) s.setId(99L);
            return s;
        });
        when(milestoneRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(taskRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(projectRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(changeRequestRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(memberRepository.findByProjectIdAndIsActiveTrue(10L)).thenReturn(List.of());

        CreateCrSprintRequest req = new CreateCrSprintRequest();
        req.setInsertImmediatelyAndShift(true);
        req.setName("Sprint phát sinh (CR-2026-0001): Bổ sung SSO Azure AD");
        req.setGoal("Tích hợp Entra ID & RBAC");
        req.setDurationWeeks(2);
        req.setStartDate(LocalDate.of(2026, 12, 13));
        req.setEndDate(LocalDate.of(2026, 12, 26));
        req.setPlannedEffortDays(BigDecimal.TEN);
        req.setAiGenerated(true);
        req.setMilestones(List.of(
                MilestoneDraftDto.builder().title("M1 Azure OIDC").dueDate(LocalDate.of(2026, 12, 19)).weightPercent(50).build(),
                MilestoneDraftDto.builder().title("M2 Graph RBAC & UAT").dueDate(LocalDate.of(2026, 12, 26)).weightPercent(50).build()
        ));

        service.createOrMergeCrSprint(77L, req, 20L);

        // Xác minh flush giảm dần SP-3 (#3 -> #4) TRƯỚC SP-2 (#2 -> #3) để không bao giờ vi phạm UNIQUE KEY
        var order = inOrder(sprintRepository);
        order.verify(sprintRepository).saveAndFlush(sp3);
        order.verify(sprintRepository).saveAndFlush(sp2);

        assertThat(sp3.getSprintNumber()).isEqualTo(4);
        assertThat(sp3.getStartDate()).isEqualTo(LocalDate.of(2027, 1, 10));
        assertThat(sp3.getEndDate()).isEqualTo(LocalDate.of(2027, 1, 23));

        assertThat(sp2.getSprintNumber()).isEqualTo(3);
        assertThat(sp2.getStatus()).isEqualTo("PLANNED");
        assertThat(sp2.getStartDate()).isEqualTo(LocalDate.of(2026, 12, 27));
        assertThat(sp2.getEndDate()).isEqualTo(LocalDate.of(2027, 1, 9));
        assertThat(msSp2.getDueDate()).isEqualTo(LocalDate.of(2027, 1, 3));
        assertThat(taskSp2.getDueDate()).isEqualTo(LocalDate.of(2027, 1, 2));

        // Xác minh Sprint CR mới được lưu đúng ở #2, mã CR-SP-1, trạng thái IN_PROGRESS & cập nhật hạn dự án
        var crSprintCaptor = org.mockito.ArgumentCaptor.forClass(TechProjectSprint.class);
        verify(sprintRepository).save(crSprintCaptor.capture());
        TechProjectSprint savedCrSprint = crSprintCaptor.getValue();
        assertThat(savedCrSprint.getSprintNumber()).isEqualTo(2);
        assertThat(savedCrSprint.getSprintCode()).isEqualTo("CR-SP-1");
        assertThat(savedCrSprint.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(savedCrSprint.getStartDate()).isEqualTo(LocalDate.of(2026, 12, 13));
        assertThat(savedCrSprint.getEndDate()).isEqualTo(LocalDate.of(2026, 12, 26));
        assertThat(project.getEndDate()).isEqualTo(LocalDate.of(2027, 1, 23));
        assertThat(cr.getStatus()).isEqualTo("SCHEDULED_IN_SPRINT");
    }

    @Test
    @DisplayName("Khóa nghiệm thu (409 Conflict): Chặn tuyệt đối Sửa/Xóa/Cập nhật đối với Sprint, Milestone, Task đã CLIENT_ACCEPTED hoặc HANDED_OVER_TO_SALES")
    void acceptedAndHandedOverSprints_blockAllEditAndDeleteOperations() {
        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);
        User engineer = buildUser(30L, "Trần Quốc Bảo", Role.NHAN_VIEN, 2L);
        TechProject project = TechProject.builder()
                .id(10L).projectCode("PRJ-KD-2026-000001").projectName("Website TMĐT Hoàng Long")
                .status(ProjectStatus.IN_PROGRESS).build();

        TechProjectSprint acceptedSprint = TechProjectSprint.builder()
                .id(1L).projectId(10L).sprintNumber(1).sprintCode("SP-1").sprintType("CORE")
                .name("Sprint 1: Khởi tạo & SSO").status("CLIENT_ACCEPTED")
                .plannedEffortDays(BigDecimal.TEN).build();
        TechProjectSprint handedOverSprint = TechProjectSprint.builder()
                .id(2L).projectId(10L).sprintNumber(2).sprintCode("SP-2").sprintType("CORE")
                .name("Sprint 2: CMS").status("HANDED_OVER_TO_SALES")
                .plannedEffortDays(BigDecimal.TEN).build();

        TechProjectMilestone acceptedMs = TechProjectMilestone.builder()
                .id(101L).project(project).sprintId(1L).title("M1 SSO")
                .weightPercent(100).completionPercent(100).status(MilestoneStatus.COMPLETED).build();
        TechMilestoneTask acceptedTask = TechMilestoneTask.builder()
                .id(501L).projectId(10L).milestoneId(101L).assigneeId(30L)
                .title("API OAuth2 SSO").status("DONE").estimatedHours(BigDecimal.valueOf(8)).build();

        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(userRepository.findById(30L)).thenReturn(Optional.of(engineer));
        when(handoffService.isTechDepartment(2L)).thenReturn(true);
        when(projectRepository.findById(10L)).thenReturn(Optional.of(project));
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(10L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(10L, 30L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(30L).projectRole(ProjectRole.BACKEND_DEV).isActive(true).build()));
        when(sprintRepository.findById(1L)).thenReturn(Optional.of(acceptedSprint));
        when(sprintRepository.findById(2L)).thenReturn(Optional.of(handedOverSprint));
        when(milestoneRepository.findById(101L)).thenReturn(Optional.of(acceptedMs));
        when(taskRepository.findById(501L)).thenReturn(Optional.of(acceptedTask));

        // 1. Chặn Sửa & Xóa Sprint đã CLIENT_ACCEPTED
        UpdateSprintRequest updSprint = new UpdateSprintRequest("Đổi tên SP-1", "Goal", 2,
                LocalDate.of(2026, 11, 29), LocalDate.of(2026, 12, 12), BigDecimal.TEN, true);
        assertThatThrownBy(() -> service.updateSprint(1L, updSprint, 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThatThrownBy(() -> service.deleteSprint(1L, 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);

        // 2. Chặn Sửa & Xóa Sprint đang HANDED_OVER_TO_SALES
        assertThatThrownBy(() -> service.updateSprint(2L, updSprint, 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThatThrownBy(() -> service.deleteSprint(2L, 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);

        // 3. Chặn Thêm / Sửa / Xóa Milestone thuộc Sprint đã CLIENT_ACCEPTED
        SaveSprintMilestoneRequest msReq = new SaveSprintMilestoneRequest("Mốc sửa", "Mô tả", LocalDate.of(2026, 12, 10), 50);
        assertThatThrownBy(() -> service.createSprintMilestone(1L, msReq, 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThatThrownBy(() -> service.updateSprintMilestone(101L, msReq, 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThatThrownBy(() -> service.deleteSprintMilestone(101L, 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);

        // 4. Chặn Sửa / Xóa / Đổi trạng thái / Duyệt Task thuộc Sprint đã CLIENT_ACCEPTED
        CreateSingleTaskRequest taskReq = new CreateSingleTaskRequest();
        taskReq.setTitle("Đổi tên task");
        taskReq.setRequiredRole("BACKEND_DEV");
        taskReq.setPriority("HIGH");
        taskReq.setEstimatedHours(BigDecimal.valueOf(6));
        taskReq.setDueDate(LocalDate.of(2026, 12, 10));
        taskReq.setAssigneeId(30L);
        assertThatThrownBy(() -> service.updateTaskAssignment(501L, taskReq, 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThatThrownBy(() -> service.deleteTask(501L, 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThatThrownBy(() -> service.updateMyTaskStatus(501L, new UpdateTaskStatusRequest("IN_PROGRESS", null, null), 30L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThatThrownBy(() -> service.reviewTask(501L, new ReviewTaskRequest(false, "Trả lại"), 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.CONFLICT);

        verify(sprintRepository, never()).delete(any());
        verify(milestoneRepository, never()).delete(any());
        verify(taskRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Sửa/Xóa Sprint, Milestone, Task ở trạng thái PLANNED/IN_PROGRESS: kiểm tra quỹ trọng số, đồng bộ 0% khi xóa Task DONE cuối và hoàn trạng thái CR khi xóa Sprint CR")
    void editableSprints_allowUpdateAndDeleteWithCascadeCrRollbackAndProgressReset() {
        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);
        TechProject project = TechProject.builder()
                .id(10L).projectCode("PRJ-KD-2026-000001").projectName("Website TMĐT Hoàng Long")
                .status(ProjectStatus.IN_PROGRESS)
                .startDate(LocalDate.of(2026, 11, 29)).endDate(LocalDate.of(2026, 12, 26)).build();

        TechProjectSprint sprint = TechProjectSprint.builder()
                .id(2L).projectId(10L).sprintNumber(2).sprintCode("CR-SP-1").sprintType("CHANGE_REQUEST")
                .name("Sprint 2: Lõi CMS").goal("Goal cũ").status("IN_PROGRESS")
                .durationWeeks(2).startDate(LocalDate.of(2026, 12, 13)).endDate(LocalDate.of(2026, 12, 26))
                .plannedEffortDays(BigDecimal.TEN).build();

        TechProjectMilestone ms = TechProjectMilestone.builder()
                .id(201L).project(project).sprintId(2L).title("M1 CMS")
                .dueDate(LocalDate.of(2026, 12, 20)).weightPercent(40)
                .completionPercent(100).status(MilestoneStatus.COMPLETED).build();
        TechMilestoneTask task = TechMilestoneTask.builder()
                .id(601L).projectId(10L).milestoneId(201L).title("T1 CMS")
                .status("DONE").estimatedHours(BigDecimal.valueOf(8)).build();
        TechMilestoneDodItem dod = TechMilestoneDodItem.builder()
                .id(701L).milestone(ms).title("Unit test pass").isRequired(true).isCompleted(true).build();
        TechSalesChangeRequest cr = TechSalesChangeRequest.builder()
                .id(77L).crCode("CR-2026-0001").projectId(10L).targetSprintId(2L)
                .status("SCHEDULED_IN_SPRINT").build();

        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(handoffService.isTechDepartment(2L)).thenReturn(true);
        when(projectRepository.findById(10L)).thenReturn(Optional.of(project));
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(10L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));
        when(memberRepository.existsByProjectIdAndUserIdAndIsActiveTrue(10L, 20L)).thenReturn(true);
        when(sprintRepository.findById(2L)).thenReturn(Optional.of(sprint));
        when(sprintRepository.findByProjectIdOrderBySprintNumberAsc(10L)).thenReturn(List.of(sprint));
        when(milestoneRepository.findById(201L)).thenReturn(Optional.of(ms));
        when(milestoneRepository.findByProjectIdOrderByDueDateAscIdAsc(10L)).thenReturn(List.of(ms));
        when(taskRepository.findByProjectIdOrderByMilestoneIdAscIdAsc(10L)).thenReturn(List.of());
        when(taskRepository.findByMilestoneIdOrderByIdAsc(201L)).thenReturn(List.of());
        when(changeRequestRepository.findByProjectIdOrderByCreatedAtDesc(10L)).thenReturn(List.of(cr));
        when(sprintRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(projectRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(milestoneRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(changeRequestRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        // 1. Sửa Sprint ở trạng thái IN_PROGRESS -> cập nhật tên, ngày công, dời hạn dự án
        service.updateSprint(2L, new UpdateSprintRequest(
                "Sprint 2: Lõi CMS (Điều chỉnh)", "Goal mới", 3,
                LocalDate.of(2026, 12, 13), LocalDate.of(2027, 1, 2), BigDecimal.valueOf(15), true), 20L);
        assertThat(sprint.getName()).isEqualTo("Sprint 2: Lõi CMS (Điều chỉnh)");
        assertThat(sprint.getPlannedEffortDays()).isEqualByComparingTo("15");
        assertThat(project.getEndDate()).isEqualTo(LocalDate.of(2027, 1, 2));

        // 2. Sửa Milestone vượt quỹ 100% (các mốc khác 70% + mới 40% = 110%) -> 400 Bad Request
        when(milestoneRepository.sumWeightPercentBySprintIdExcluding(2L, 201L)).thenReturn(70);
        assertThatThrownBy(() -> service.updateSprintMilestone(201L,
                new SaveSprintMilestoneRequest("M1 CMS mới", "Desc", LocalDate.of(2026, 12, 22), 40), 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);

        // Sửa Milestone hợp lệ (70% + 30% = 100%) -> thành công
        service.updateSprintMilestone(201L,
                new SaveSprintMilestoneRequest("M1 CMS mới", "Desc", LocalDate.of(2026, 12, 22), 30), 20L);
        assertThat(ms.getTitle()).isEqualTo("M1 CMS mới");
        assertThat(ms.getWeightPercent()).isEqualTo(30);

        // 3. Xóa Task DONE cuối cùng của Milestone -> completionPercent tự reset về 0% và NOT_STARTED
        ms.setCompletionPercent(100);
        ms.setStatus(MilestoneStatus.COMPLETED);
        when(taskRepository.findById(601L)).thenReturn(Optional.of(task));
        service.deleteTask(601L, 20L);
        verify(taskRepository).delete(task);
        assertThat(ms.getCompletionPercent()).isEqualTo(0);
        assertThat(ms.getStatus()).isEqualTo(MilestoneStatus.NOT_STARTED);

        // 4. Xóa Sprint CR -> xóa sạch Task, DoD, Milestone con + trả CR về READY_FOR_SPRINT
        when(milestoneRepository.findBySprintIdOrderByDueDateAscIdAsc(2L)).thenReturn(List.of(ms));
        when(taskRepository.findByMilestoneIdOrderByIdAsc(201L)).thenReturn(List.of(task));
        when(dodItemRepository.findByMilestoneIdOrderByCreatedAtAsc(201L)).thenReturn(List.of(dod));
        service.deleteSprint(2L, 20L);

        verify(taskRepository).deleteAll(List.of(task));
        verify(dodItemRepository).deleteAll(List.of(dod));
        verify(milestoneRepository).deleteAll(List.of(ms));
        verify(sprintRepository).delete(sprint);
        assertThat(cr.getTargetSprintId()).isNull();
        assertThat(cr.getStatus()).isEqualTo("READY_FOR_SPRINT");
    }

    private User buildUser(Long id, String name, Role role, Long deptId) {
        User u = new User();
        u.setId(id);
        u.setHoTen(name);
        u.setRole(role);
        u.setDepartmentId(deptId);
        u.setActive(true);
        return u;
    }
}
