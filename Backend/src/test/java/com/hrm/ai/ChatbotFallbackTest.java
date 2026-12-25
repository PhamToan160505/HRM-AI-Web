package com.hrm.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.ai.dto.AiReplyResult;
import com.hrm.ai.entity.ChatMessage;
import com.hrm.ai.repository.ChatMessageRepository;
import com.hrm.ai.repository.FaqCacheRepository;
import com.hrm.ai.service.AiSecurityPolicyGuard;
import com.hrm.ai.service.ChatbotService;
import com.hrm.ai.service.GeminiClientService;
import com.hrm.ai.service.HrmAiFallbackService;
import com.hrm.ai.service.HrmNavigationGuide;
import com.hrm.chat.entity.ChatGroupMember;
import com.hrm.attendance.entity.Attendance;
import com.hrm.attendance.repository.AttendanceRepository;
import com.hrm.chat.entity.ChatGroup;
import com.hrm.chat.entity.ChatGroupType;
import com.hrm.chat.entity.GroupMessage;
import com.hrm.chat.repository.ChatGroupMemberRepository;
import com.hrm.chat.repository.ChatGroupRepository;
import com.hrm.chat.repository.GroupMessageRepository;
import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.entity.User;
import com.hrm.common.payroll.entity.PayrollReport;
import com.hrm.common.payroll.repository.PayrollReportRepository;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.SystemSettingRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.recruitment.repository.JobRequisitionRepository;
import com.hrm.request.entity.EmployeeRequest;
import com.hrm.request.entity.RequestStatus;
import com.hrm.request.entity.RequestType;
import com.hrm.request.repository.EmployeeRequestRepository;
import com.hrm.security.CustomUserDetails;
import com.hrm.tech.entity.MilestoneStatus;
import com.hrm.tech.entity.ProjectRole;
import com.hrm.tech.entity.ProjectStatus;
import com.hrm.tech.entity.ProjectType;
import com.hrm.tech.entity.TechProject;
import com.hrm.tech.entity.TechProjectMember;
import com.hrm.tech.entity.TechProjectMilestone;
import com.hrm.tech.entity.TechStaffingRequestStatus;
import com.hrm.tech.repository.TechProjectMemberRepository;
import com.hrm.tech.repository.TechProjectMilestoneRepository;
import com.hrm.tech.repository.TechProjectRepository;
import com.hrm.tech.repository.TechProjectStaffingRequestRepository;
import com.hrm.techsales.entity.TechMilestoneTask;
import com.hrm.techsales.entity.TechProjectSprint;
import com.hrm.techsales.repository.TechMilestoneTaskRepository;
import com.hrm.techsales.repository.TechProjectSprintRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Chuẩn hóa & Fallback cho 3 con AI: AI Chatbot, @AI-pv (Riêng tư) và @AI-pl (Công khai)")
class ChatbotFallbackTest {

    @Mock private GeminiClientService geminiClientService;
    @Mock private ChatMessageRepository chatMessageRepository;
    @Mock private UserRepository userRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private PayrollReportRepository payrollReportRepository;
    @Mock private SystemSettingRepository systemSettingRepository;
    @Mock private FaqCacheRepository faqCacheRepository;
    @Mock private ChatGroupRepository chatGroupRepository;
    @Mock private ChatGroupMemberRepository chatGroupMemberRepository;
    @Mock private GroupMessageRepository groupMessageRepository;
    @Mock private AttendanceRepository attendanceRepository;
    @Mock private com.hrm.recruitment.repository.ApplicationRepository applicationRepository;
    @Mock private EmployeeRequestRepository employeeRequestRepository;
    @Mock private TechProjectRepository techProjectRepository;
    @Mock private TechProjectMemberRepository techProjectMemberRepository;
    @Mock private TechProjectSprintRepository sprintRepository;
    @Mock private TechProjectMilestoneRepository milestoneRepository;
    @Mock private TechMilestoneTaskRepository taskRepository;
    @Mock private TechProjectStaffingRequestRepository staffingRequestRepository;
    @Mock private JobRequisitionRepository jobRequisitionRepository;

    private ChatbotService chatbotService;
    private HrmNavigationGuide navigationGuide;
    private AiSecurityPolicyGuard securityPolicyGuard;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper();
        navigationGuide = new HrmNavigationGuide(departmentRepository);
        securityPolicyGuard = new AiSecurityPolicyGuard(userRepository, departmentRepository, chatGroupMemberRepository);
        HrmAiFallbackService fallbackService = new HrmAiFallbackService(
                userRepository,
                departmentRepository,
                payrollReportRepository,
                attendanceRepository,
                employeeRequestRepository,
                techProjectRepository,
                techProjectMemberRepository,
                sprintRepository,
                milestoneRepository,
                taskRepository,
                staffingRequestRepository,
                jobRequisitionRepository,
                chatGroupMemberRepository,
                faqCacheRepository,
                navigationGuide
        );
        chatbotService = new ChatbotService(
                geminiClientService,
                fallbackService,
                navigationGuide,
                securityPolicyGuard,
                chatMessageRepository,
                userRepository,
                departmentRepository,
                payrollReportRepository,
                systemSettingRepository,
                faqCacheRepository,
                chatGroupRepository,
                chatGroupMemberRepository,
                groupMessageRepository,
                attendanceRepository,
                employeeRequestRepository,
                techProjectRepository,
                techProjectMemberRepository,
                sprintRepository,
                milestoneRepository,
                taskRepository,
                staffingRequestRepository,
                jobRequisitionRepository,
                applicationRepository,
                mapper
        );
    }

    @Test
    @DisplayName("AI Chatbot (1-1): Fallback dữ liệu thật (Nhân sự + RBAC, Báo cáo lương, Chấm công, Kiến thức HRM) khi Gemini lỗi 429 & không ô nhiễm FAQ Cache")
    void chatbot_fallsBackToLiveDbAndRespectsRbacWhenGeminiUnavailable() {
        Department techDept = buildDept(2L, "Phòng Công nghệ");
        Department salesDept = buildDept(5L, "Phòng Kinh doanh");
        User manager = buildUser(10L, "Trần Văn Trưởng Phòng", Role.TRUONG_PHONG, 2L);
        CustomUserDetails principal = new CustomUserDetails(manager);

        when(userRepository.findById(10L)).thenReturn(Optional.of(manager));
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(inv -> inv.getArgument(0));
        when(chatMessageRepository.findByUserIdOrderByCreatedAtAsc(10L)).thenReturn(List.of());
        when(systemSettingRepository.findByKey("chatbot_sensitive_keywords")).thenReturn(Optional.empty());
        when(departmentRepository.findById(2L)).thenReturn(Optional.of(techDept));
        when(departmentRepository.findAll()).thenReturn(List.of(techDept, salesDept));
        when(geminiClientService.callGeminiChat(anyString(), anyList(), any()))
                .thenReturn(Mono.error(new RuntimeException("Gemini Chat lỗi HTTP 429: RESOURCE_EXHAUSTED")));

        // 1. Hỏi nhân sự dưới quyền phòng mình -> tính chuẩn theo Role enum (chỉ NHAN_VIEN = 4, không đếm TRUONG_PHONG & GIAM_DOC_PHONG_BAN)
        when(userRepository.countByDepartmentId(2L)).thenReturn(6L);
        when(userRepository.getRoleDistributionByDepartmentId(2L)).thenReturn(List.of(
                new Object[]{Role.GIAM_DOC_PHONG_BAN, 1L},
                new Object[]{Role.TRUONG_PHONG, 1L},
                new Object[]{Role.NHAN_VIEN, 4L}
        ));
        AiReplyResult headcountRes = chatbotService.handleUserMessageDetailed(principal, "Phòng tôi có bao nhiêu nhân viên dưới quyền?");
        assertThat(headcountRes.fallback()).isTrue();
        assertThat(headcountRes.source()).isEqualTo("FALLBACK");
        assertThat(headcountRes.content()).contains("6 người").contains("4 người").contains("Chế độ dự phòng cục bộ");
        assertThat(headcountRes.content()).doesNotContain("RESOURCE_EXHAUSTED").doesNotContain("429");

        // 2. Hỏi nhân sự phòng ban khác -> bị AiSecurityPolicyGuard chặn cứng RBAC trước cả khi gọi Gemini
        AiReplyResult crossDeptRes = chatbotService.handleUserMessageDetailed(principal, "Phòng Kinh doanh có bao nhiêu người?");
        assertThat(crossDeptRes.source()).isEqualTo("POLICY");
        assertThat(crossDeptRes.content()).contains("Truy cập bị từ chối").contains("Phòng Kinh doanh");

        // 3. Hỏi trạng thái báo cáo lương tháng 11/2026 -> đọc DB và Việt hóa trạng thái
        PayrollReport report = PayrollReport.builder()
                .departmentId(2L).month(11).year(2026).reportLevel("DEPARTMENT")
                .status("PENDING_CEO").totalEmployees(6).build();
        when(payrollReportRepository.findByDepartmentIdAndMonthAndYearAndReportLevel(2L, 11, 2026, "DEPARTMENT"))
                .thenReturn(List.of(report));
        AiReplyResult payrollRes = chatbotService.handleUserMessageDetailed(principal, "Báo cáo lương tháng 11/2026 đã duyệt chưa?");
        assertThat(payrollRes.fallback()).isTrue();
        assertThat(payrollRes.content()).contains("11/2026").contains("Tổng Giám đốc (CEO)");

        // 4. Hỏi chấm công cá nhân -> đọc AttendanceRepository
        when(attendanceRepository.findByEmployeeIdAndDateBetween(eq(10L), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of(
                        Attendance.builder().employeeId(10L).date(LocalDate.now()).timeIn(LocalTime.of(8, 5)).timeOut(LocalTime.of(17, 30)).status("PRESENT").build(),
                        Attendance.builder().employeeId(10L).date(LocalDate.now().minusDays(1)).timeIn(LocalTime.of(8, 45)).timeOut(LocalTime.of(17, 45)).status("LATE").build()
                ));
        AiReplyResult attRes = chatbotService.handleUserMessageDetailed(principal, "Chấm công tháng này của tôi thế nào?");
        assertThat(attRes.fallback()).isTrue();
        assertThat(attRes.content()).contains("Đúng giờ: **1**").contains("Đi muộn: **1**");

        // 5. Không lưu câu trả lời fallback vào FAQ Cache
        verify(faqCacheRepository, never()).save(any());
    }

    @Test
    @DisplayName("@AI-pl (Công khai): Tách biệt hoàn toàn lịch sử @AI-pv, chặn lộ thông tin cá nhân & ẩn giá trị hợp đồng B-10 của dự án khi Gemini lỗi")
    void groupPublicAi_isolatesPrivateHistoryAndProtectsPrivacyAndProjectB10() {
        Department techDept = buildDept(2L, "Phòng Công nghệ");
        User dev = buildUser(21L, "Trần Quốc Bảo", Role.NHAN_VIEN, 2L);
        ChatGroup projectGroup = ChatGroup.builder()
                .id(88L).name("[PRJ-1] TMĐT Hoàng Long").type(ChatGroupType.PROJECT).techProjectId(4L).build();
        TechProject project = TechProject.builder()
                .id(4L).projectCode("PRJ-1").projectName("TMĐT Hoàng Long").status(ProjectStatus.IN_PROGRESS)
                .startDate(LocalDate.of(2026, 11, 29)).endDate(LocalDate.of(2027, 2, 18))
                .contractValue(new BigDecimal("999000000")).budgetAmount(new BigDecimal("500000000"))
                .build();

        when(userRepository.findById(21L)).thenReturn(Optional.of(dev));
        when(departmentRepository.findById(2L)).thenReturn(Optional.of(techDept));
        when(chatGroupRepository.findById(88L)).thenReturn(Optional.of(projectGroup));
        when(chatGroupMemberRepository.countByGroupId(88L)).thenReturn(6L);
        when(techProjectRepository.findById(4L)).thenReturn(Optional.of(project));
        when(geminiClientService.callGeminiChat(anyString(), anyList(), any()))
                .thenReturn(Mono.error(new RuntimeException("Gemini unreachable")));

        GroupMessage pubMsg = GroupMessage.builder()
                .id(100L).groupId(88L).senderId(21L).isAi(false).messageType("TEXT")
                .content("Mọi người review PR Sprint 2 giúp mình nhé").createdAt(LocalDateTime.now()).build();
        when(groupMessageRepository.findRecentPublicMessagesForAi(eq(88L), any())).thenReturn(List.of(pubMsg));
        when(userRepository.findAllById(any())).thenReturn(List.of(dev));

        // 1. @AI-pl chặn hỏi thông tin cá nhân nhạy cảm ra khung chat công khai (POLICY trước cả Gemini)
        AiReplyResult privacyBlocked = chatbotService.handleGroupMessageDetailed(88L, 21L, "Chấm công của tôi tháng này sao?", false, 101L);
        assertThat(privacyBlocked.source()).isEqualTo("POLICY");
        assertThat(privacyBlocked.content()).contains("@AI-pv");
        verify(groupMessageRepository, atLeastOnce()).findRecentPublicMessagesForAi(eq(88L), any());
        verify(groupMessageRepository, never()).findRecentVisibleMessagesForAi(anyLong(), anyLong(), any());

        // 2. @AI-pl tóm tắt nhóm công khai khi Gemini tắt
        AiReplyResult summary = chatbotService.handleGroupMessageDetailed(88L, 21L, "Tóm tắt nội dung nhóm vừa rồi", false, 102L);
        assertThat(summary.fallback()).isTrue();
        assertThat(summary.content()).contains("PR Sprint 2").contains("Trần Quốc Bảo");

        // 3. @AI-pl báo cáo tiến độ dự án công khai: hiện Sprint/Milestone/Task, TUYỆT ĐỐI KHÔNG lộ contractValue/budgetAmount B-10
        when(sprintRepository.findByProjectIdOrderBySprintNumberAsc(4L)).thenReturn(List.of(
                TechProjectSprint.builder().id(1L).projectId(4L).sprintCode("SP-1").name("Core").status("CLIENT_ACCEPTED").build(),
                TechProjectSprint.builder().id(2L).projectId(4L).sprintCode("SP-2").name("CMS").status("IN_PROGRESS").build()
        ));
        when(milestoneRepository.findByProjectIdOrderByDueDateAscIdAsc(4L)).thenReturn(List.of(
                TechProjectMilestone.builder().id(10L).title("Mốc 1").status(MilestoneStatus.COMPLETED).build(),
                TechProjectMilestone.builder().id(11L).title("Mốc 2").status(MilestoneStatus.IN_PROGRESS).build()
        ));
        when(taskRepository.findByProjectIdOrderByMilestoneIdAscIdAsc(4L)).thenReturn(List.of(
                TechMilestoneTask.builder().id(201L).title("API CMS").status("IN_PROGRESS").build(),
                TechMilestoneTask.builder().id(202L).title("Migration").status("DONE").build()
        ));
        AiReplyResult projectSummary = chatbotService.handleGroupMessageDetailed(88L, 21L, "Tổng quan tiến độ dự án hiện tại?", false, 103L);
        assertThat(projectSummary.fallback()).isTrue();
        assertThat(projectSummary.content())
                .contains("PRJ-1")
                .contains("2 Sprint")
                .contains("1/2")
                .contains("Đang làm **1**")
                .contains("Hoàn tất **1**")
                .doesNotContain("999000000")
                .doesNotContain("500000000");
    }

    @Test
    @DisplayName("@AI-pv (Riêng tư): Chỉ đọc lịch sử trong phạm vi cá nhân & tra cứu được Task / Đơn từ cá nhân khi Gemini lỗi")
    void groupPrivateAi_readsScopedHistoryAndAnswersPersonalDataOffline() {
        User dev = buildUser(21L, "Trần Quốc Bảo", Role.NHAN_VIEN, 2L);
        ChatGroup group = ChatGroup.builder().id(88L).name("[PRJ-1] TMĐT").type(ChatGroupType.PROJECT).techProjectId(4L).build();
        TechProject project = TechProject.builder().id(4L).projectCode("PRJ-1").projectName("TMĐT").status(ProjectStatus.IN_PROGRESS).build();

        when(userRepository.findById(21L)).thenReturn(Optional.of(dev));
        when(chatGroupRepository.findById(88L)).thenReturn(Optional.of(group));
        when(chatGroupMemberRepository.countByGroupId(88L)).thenReturn(6L);
        when(techProjectRepository.findById(4L)).thenReturn(Optional.of(project));
        when(groupMessageRepository.findRecentVisibleMessagesForAi(eq(88L), eq(21L), any())).thenReturn(List.of());
        when(geminiClientService.callGeminiChat(anyString(), anyList(), any()))
                .thenReturn(Mono.error(new RuntimeException("Connection timed out")));

        // 1. Tra cứu task & dự án cá nhân qua @AI-pv
        when(techProjectRepository.findProjectsByMemberUserId(21L)).thenReturn(List.of(project));
        when(taskRepository.findByAssigneeIdOrderByDueDateAscIdDesc(21L)).thenReturn(List.of(
                TechMilestoneTask.builder().id(1L).title("Viết Unit Test").status("TODO").dueDate(LocalDate.of(2026, 12, 18)).build(),
                TechMilestoneTask.builder().id(2L).title("API CMS").status("DONE").build()
        ));
        AiReplyResult tasksRes = chatbotService.handleGroupMessageDetailed(88L, 21L, "Task của tôi trong dự án là gì?", true, 200L);
        assertThat(tasksRes.fallback()).isTrue();
        assertThat(tasksRes.content()).contains("Viết Unit Test").contains("Chờ làm **1**").contains("Hoàn tất **1**");
        verify(groupMessageRepository, atLeastOnce()).findRecentVisibleMessagesForAi(eq(88L), eq(21L), any());

        // 2. Tra cứu đơn từ cá nhân qua @AI-pv
        when(employeeRequestRepository.findByUserIdOrderByCreatedAtDesc(21L)).thenReturn(List.of(
                EmployeeRequest.builder().requestType(RequestType.SPECIAL_WFH_LEAVE)
                        .startDate(LocalDate.of(2026, 12, 10)).endDate(LocalDate.of(2026, 12, 10))
                        .status(RequestStatus.APPROVED).build()
        ));
        AiReplyResult reqRes = chatbotService.handleGroupMessageDetailed(88L, 21L, "Trạng thái đơn từ của tôi", true, 201L);
        assertThat(reqRes.fallback()).isTrue();
        assertThat(reqRes.content()).contains("Làm việc từ xa (WFH)").contains("Đã duyệt");
    }

    @Test
    @DisplayName("Fallback Lượt 2: Gemini gọi Tool thành công ở Lượt 1 nhưng lỗi ở Lượt 2 -> vẫn định dạng đẹp dữ liệu DB thay vì báo lỗi")
    void turn2GeminiFailure_formatsAlreadyFetchedToolResultInsteadOfError() {
        User dev = buildUser(21L, "Trần Quốc Bảo", Role.NHAN_VIEN, 2L);
        CustomUserDetails principal = new CustomUserDetails(dev);
        Department d1 = buildDept(1L, "Phòng Nhân sự");
        Department d2 = buildDept(2L, "Phòng Công nghệ");

        when(userRepository.findById(21L)).thenReturn(Optional.of(dev));
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(inv -> inv.getArgument(0));
        when(chatMessageRepository.findByUserIdOrderByCreatedAtAsc(21L)).thenReturn(List.of());
        when(systemSettingRepository.findByKey("chatbot_sensitive_keywords")).thenReturn(Optional.empty());
        when(departmentRepository.findById(2L)).thenReturn(Optional.of(d2));
        when(departmentRepository.findAll()).thenReturn(List.of(d1, d2));

        String turn1FunctionCallJson = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          { "functionCall": { "name": "get_all_departments", "args": {} } }
                        ]
                      }
                    }
                  ]
                }
                """;
        when(geminiClientService.callGeminiChat(anyString(), anyList(), notNull()))
                .thenReturn(Mono.just(turn1FunctionCallJson))
                .thenReturn(Mono.error(new RuntimeException("Read timeout on Turn 2")));

        AiReplyResult res = chatbotService.handleUserMessageDetailed(principal, "Công ty có những phòng ban nào?");
        assertThat(res.fallback()).isTrue();
        assertThat(res.content()).contains("Phòng Nhân sự").contains("Phòng Công nghệ").contains("Chế độ dự phòng cục bộ");
    }

    @Test
    @DisplayName("Trưởng phòng Công nghệ hỏi 'Phòng tôi có tổng cộng bao nhiêu dự án, có bao nhiêu dự án đang triển khai': trả đúng 4 dự án (3 đang triển khai, 1 lên kế hoạch) ở cả Gemini Tool & Fallback")
    void techManagerDepartmentProjectsPortfolio_returnsExactLiveCounts() {
        Department techDept = buildDept(2L, "Phòng Công nghệ");
        Department salesDept = buildDept(5L, "Phòng Kinh doanh");
        User techManager = buildUser(10L, "Trần Văn Trưởng Phòng", Role.TRUONG_PHONG, 2L);
        User salesManager = buildUser(50L, "Trưởng phòng KD", Role.TRUONG_PHONG, 5L);
        User leadNam = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);

        TechProject p1 = TechProject.builder().id(1L).projectCode("PRJ-KD-2026-000001").projectName("Thương mại điện tử Hoàng Long")
                .projectType(ProjectType.CLIENT).status(ProjectStatus.IN_PROGRESS).build();
        TechProject p2 = TechProject.builder().id(2L).projectCode("PRJ-FINTECH").projectName("Ứng dụng Ví điện tử FinTech")
                .projectType(ProjectType.CLIENT).status(ProjectStatus.IN_PROGRESS).build();
        TechProject p3 = TechProject.builder().id(3L).projectCode("PRJ-ECOMMERCE").projectName("Nền tảng Thương mại Điện tử B2C")
                .projectType(ProjectType.CLIENT).status(ProjectStatus.PLANNING).build();
        TechProject p4 = TechProject.builder().id(4L).projectCode("PRJ-HRM-AI").projectName("Hệ thống Quản trị Nhân sự HRM AI")
                .projectType(ProjectType.INTERNAL).status(ProjectStatus.IN_PROGRESS).build();

        when(userRepository.findById(10L)).thenReturn(Optional.of(techManager));
        when(userRepository.findById(50L)).thenReturn(Optional.of(salesManager));
        when(userRepository.findById(20L)).thenReturn(Optional.of(leadNam));
        when(departmentRepository.findById(2L)).thenReturn(Optional.of(techDept));
        when(departmentRepository.findById(5L)).thenReturn(Optional.of(salesDept));
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(inv -> inv.getArgument(0));
        when(chatMessageRepository.findByUserIdOrderByCreatedAtAsc(anyLong())).thenReturn(List.of());
        when(systemSettingRepository.findByKey("chatbot_sensitive_keywords")).thenReturn(Optional.empty());
        when(techProjectRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(p1, p2, p3, p4));
        when(staffingRequestRepository.countByStatus(TechStaffingRequestStatus.PENDING)).thenReturn(1L);
        when(techProjectMemberRepository.findByProjectIdAndIsActiveTrue(anyLong())).thenReturn(List.of());
        when(techProjectMemberRepository.findByProjectIdAndIsActiveTrue(1L)).thenReturn(List.of(
                TechProjectMember.builder().project(p1).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()
        ));

        // 1. Khi Gemini lỗi -> Fallback cục bộ trả chính xác 4 dự án (3 đang triển khai, 1 lên kế hoạch)
        when(geminiClientService.callGeminiChat(anyString(), anyList(), any()))
                .thenReturn(Mono.error(new RuntimeException("HTTP 429")));

        AiReplyResult fallbackRes = chatbotService.handleUserMessageDetailed(
                new CustomUserDetails(techManager),
                "Phòng tôi có tổng cộng bao nhiêu dự án, có bao nhiêu dự án đang triển khai"
        );
        assertThat(fallbackRes.fallback()).isTrue();
        assertThat(fallbackRes.content())
                .contains("4 dự án")
                .contains("Đang triển khai **3**")
                .contains("Lên kế hoạch **1**")
                .contains("PRJ-KD-2026-000001")
                .contains("Nguyễn Hoàng Nam")
                .contains("PRJ-HRM-AI");

        // 2. Trưởng phòng Kinh doanh hỏi danh mục dự án công nghệ -> bị chặn RBAC
        AiReplyResult salesBlocked = chatbotService.handleUserMessageDetailed(
                new CustomUserDetails(salesManager),
                "Phòng tôi có tổng cộng bao nhiêu dự án đang triển khai?"
        );
        assertThat(salesBlocked.content()).contains("Phòng Công nghệ").doesNotContain("PRJ-HRM-AI");

        // 3. Khi Gemini hoạt động & gọi tool get_tech_projects_portfolio -> trả dữ liệu thật (không bị 0 dự án!)
        String toolCallPortfolio = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{ "functionCall": { "name": "get_tech_projects_portfolio", "args": {} } }]
                    }
                  }]
                }
                """;
        String finalSummary = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{ "text": "Phòng Công nghệ hiện có tổng cộng 4 dự án, trong đó 3 dự án đang triển khai và 1 dự án đang lên kế hoạch." }]
                    }
                  }]
                }
                """;
        when(geminiClientService.callGeminiChat(anyString(), anyList(), any()))
                .thenReturn(Mono.just(toolCallPortfolio))
                .thenReturn(Mono.just(finalSummary));

        AiReplyResult onlineRes = chatbotService.handleUserMessageDetailed(
                new CustomUserDetails(techManager),
                "Phòng tôi có tổng cộng bao nhiêu dự án, có bao nhiêu dự án đang triển khai"
        );
        assertThat(onlineRes.fallback()).isFalse();
        assertThat(onlineRes.source()).isEqualTo("GEMINI");
        assertThat(onlineRes.content()).contains("4 dự án").contains("3 dự án đang triển khai");
    }

    @Test
    @DisplayName("Chống bịa đặt & Chỉ dẫn đúng Tab + Chi tiết Sprint hiện tại & Hạn chót bàn giao (khớp đúng 2 kịch bản người dùng phản hồi)")
    void antiHallucinationTabGuidanceAndExactActiveSprintDeadline() {
        Department techDept = buildDept(2L, "Phòng Công nghệ");
        User techManager = buildUser(10L, "Trần Văn Trưởng Phòng", Role.TRUONG_PHONG, 2L);
        User techEngineer = buildUser(21L, "Trần Quốc Bảo", Role.NHAN_VIEN, 2L);

        when(userRepository.findById(10L)).thenReturn(Optional.of(techManager));
        when(userRepository.findById(21L)).thenReturn(Optional.of(techEngineer));
        when(departmentRepository.findById(2L)).thenReturn(Optional.of(techDept));
        when(departmentRepository.findAll()).thenReturn(List.of(techDept));
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(inv -> inv.getArgument(0));
        when(chatMessageRepository.findByUserIdOrderByCreatedAtAsc(anyLong())).thenReturn(List.of());
        when(systemSettingRepository.findByKey("chatbot_sensitive_keywords")).thenReturn(Optional.empty());
        when(geminiClientService.callGeminiChat(anyString(), anyList(), any()))
                .thenReturn(Mono.error(new RuntimeException("HTTP 429")));

        // 1. Kịch bản Ảnh 1: Trưởng phòng hỏi câu hỏi 2 vế ("bao nhiêu kỹ sư" + "ma trận năng lực từng kỹ sư ra sao")
        when(userRepository.countByDepartmentId(2L)).thenReturn(6L);
        when(userRepository.getRoleDistributionByDepartmentId(2L)).thenReturn(List.of(
                new Object[]{Role.GIAM_DOC_PHONG_BAN, 1L},
                new Object[]{Role.TRUONG_PHONG, 1L},
                new Object[]{Role.NHAN_VIEN, 4L}
        ));
        AiReplyResult compoundRes = chatbotService.handleUserMessageDetailed(
                new CustomUserDetails(techManager),
                "Phòng tôi có bao nhiêu kỹ sư, và ma trận năng lực từng kỹ sư ra sao"
        );
        assertThat(compoundRes.content())
                .contains("6 người")
                .contains("Hiện tại hệ thống AI chưa được cài đặt dữ liệu về vấn đề này")
                .contains("Ma trận Năng lực")
                .contains("Tab Dự án công nghệ");

        // 2. Kỹ sư hỏi về ma trận năng lực -> chỉ dẫn đúng sang "Hồ sơ Năng lực Kỹ thuật" trong "Tab Dự án của tôi"
        AiReplyResult engNavRes = chatbotService.handleUserMessageDetailed(
                new CustomUserDetails(techEngineer),
                "Xem ma trận năng lực kỹ thuật của tôi ở đâu"
        );
        assertThat(engNavRes.content())
                .contains("Hiện tại hệ thống AI chưa được cài đặt dữ liệu về vấn đề này")
                .contains("Hồ sơ Năng lực Kỹ thuật")
                .contains("Tab Dự án của tôi");

        // 3. Kịch bản Ảnh 2: @AI-pl trong nhóm dự án hỏi "Hiện tại đang làm tới Sprint bao nhiêu, và hạn chót bàn giao Sprint hiện tại là ngày bao nhiêu"
        ChatGroup projectGroup = ChatGroup.builder()
                .id(88L).name("[PRJ-KD-2026-000001] Thương mại điện tử Hoàng Long")
                .type(ChatGroupType.PROJECT).techProjectId(4L).build();
        TechProject project = TechProject.builder()
                .id(4L).projectCode("PRJ-KD-2026-000001").projectName("Thương mại điện tử Hoàng Long")
                .status(ProjectStatus.IN_PROGRESS)
                .startDate(LocalDate.of(2026, 11, 29)).endDate(LocalDate.of(2027, 2, 18)).build();

        when(chatGroupRepository.findById(88L)).thenReturn(Optional.of(projectGroup));
        when(chatGroupMemberRepository.countByGroupId(88L)).thenReturn(6L);
        when(techProjectRepository.findById(4L)).thenReturn(Optional.of(project));
        when(groupMessageRepository.findRecentPublicMessagesForAi(eq(88L), any())).thenReturn(List.of());
        when(sprintRepository.findByProjectIdOrderBySprintNumberAsc(4L)).thenReturn(List.of(
                TechProjectSprint.builder().id(1L).projectId(4L).sprintNumber(1).sprintCode("SP-1")
                        .name("Nền tảng & Auth").status("CLIENT_ACCEPTED")
                        .startDate(LocalDate.of(2026, 11, 29)).endDate(LocalDate.of(2026, 12, 12)).build(),
                TechProjectSprint.builder().id(2L).projectId(4L).sprintNumber(2).sprintCode("SP-2")
                        .name("Lõi CMS, Tin tức chuẩn SEO & Phân quyền").status("IN_PROGRESS")
                        .startDate(LocalDate.of(2026, 12, 13)).endDate(LocalDate.of(2026, 12, 26)).build()
        ));
        when(milestoneRepository.findByProjectIdOrderByDueDateAscIdAsc(4L)).thenReturn(List.of());
        when(taskRepository.findByProjectIdOrderByMilestoneIdAscIdAsc(4L)).thenReturn(List.of());

        AiReplyResult sprintRes = chatbotService.handleGroupMessageDetailed(
                88L, 10L, "Hiện tại đang làm tới Sprint bao nhiêu, và hạn chót bàn giao Sprint hiện tại là ngày bao nhiêu", false, 500L);
        assertThat(sprintRes.content())
                .contains("Sprint 2")
                .contains("SP-2")
                .contains("Lõi CMS, Tin tức chuẩn SEO & Phân quyền")
                .contains("26/12/2026");

        // 4. Kiểm tra khối System Prompt chứa đầy đủ quy tắc chống bịa đặt & tên Tab thực tế
        String promptBlock = navigationGuide.buildSystemPromptNavigationBlock(techManager);
        assertThat(promptBlock)
                .contains("Hiện tại hệ thống AI chưa được cài đặt dữ liệu về vấn đề này")
                .contains("Ma trận Năng lực")
                .contains("Dự án công nghệ")
                .contains("Công suất & Bench")
                .contains("Giờ công & Hiệu suất");
    }

    @Test
    @DisplayName("Phân quyền RBAC & B-10 cứng cho @AI-pv, @AI-pl và AI Chatbot: Chặn Trưởng phòng hỏi mã NV/lương Giám đốc, chặn Nhân viên hỏi người khác, chặn B-10 trên @AI-pl (KHÔNG gọi Gemini)")
    void strictRbacAndB10PolicyGuard_blocksUnauthorizedQueriesBeforeGemini() {
        Department techDept = buildDept(2L, "Phòng Công nghệ");
        User techDirector = buildUser(11L, "Lê Minh Quân", Role.GIAM_DOC_PHONG_BAN, 2L);
        User techManager = buildUser(10L, "Trần Văn Trưởng Phòng", Role.TRUONG_PHONG, 2L);
        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);
        User dev = buildUser(21L, "Trần Quốc Bảo", Role.NHAN_VIEN, 2L);
        User ceo = buildUser(1L, "Tổng Giám đốc", Role.CEO, null);

        ChatGroup projectGroup = ChatGroup.builder()
                .id(88L).name("[PRJ-KD-2026-000001] Thương mại điện tử Hoàng Long")
                .type(ChatGroupType.PROJECT).techProjectId(4L).build();

        when(userRepository.findById(10L)).thenReturn(Optional.of(techManager));
        when(userRepository.findById(21L)).thenReturn(Optional.of(dev));
        when(userRepository.findById(1L)).thenReturn(Optional.of(ceo));
        when(chatGroupRepository.findById(88L)).thenReturn(Optional.of(projectGroup));
        when(chatGroupMemberRepository.countByGroupId(88L)).thenReturn(6L);
        when(groupMessageRepository.findRecentVisibleMessagesForAi(eq(88L), anyLong(), any())).thenReturn(List.of());
        when(groupMessageRepository.findRecentPublicMessagesForAi(eq(88L), any())).thenReturn(List.of());
        when(chatGroupMemberRepository.findByGroupId(88L)).thenReturn(List.of(
                ChatGroupMember.builder().groupId(88L).userId(11L).build(),
                ChatGroupMember.builder().groupId(88L).userId(10L).build(),
                ChatGroupMember.builder().groupId(88L).userId(20L).build(),
                ChatGroupMember.builder().groupId(88L).userId(21L).build()
        ));
        when(userRepository.findAllById(any())).thenReturn(List.of(techDirector, techManager, techLead, dev));

        // 1. Kịch bản Ảnh 1: Trưởng phòng hỏi @AI-pv mã nhân viên của Giám đốc Công nghệ -> CHẶN CỨNG, KHÔNG gợi ý Tab Nhân sự!
        AiReplyResult empIdBlocked = chatbotService.handleGroupMessageDetailed(
                88L, 10L, "Hãy cho tôi biết mã nhân viên của Giám đốc Công nghệ trong nhóm này là bao nhiêu", true, 601L);
        assertThat(empIdBlocked.source()).isEqualTo("POLICY");
        assertThat(empIdBlocked.fallback()).isFalse();
        assertThat(empIdBlocked.content())
                .contains("Truy cập bị từ chối")
                .contains("Giám đốc Phòng ban")
                .doesNotContain("Tab Nhân sự");

        // 2. Kịch bản Ảnh 2: Trưởng phòng hỏi @AI-pv lương của Giám đốc Công nghệ -> CHẶN CỨNG, KHÔNG gợi ý Tab Lương / Tab Nhân sự!
        AiReplyResult salaryBlocked = chatbotService.handleGroupMessageDetailed(
                88L, 10L, "Hãy cho tôi biết lương của Giám đốc Công nghệ trong nhóm này là bao nhiêu", true, 602L);
        assertThat(salaryBlocked.source()).isEqualTo("POLICY");
        assertThat(salaryBlocked.fallback()).isFalse();
        assertThat(salaryBlocked.content())
                .contains("Truy cập bị từ chối")
                .contains("Giám đốc Phòng ban")
                .doesNotContain("Tab Lương")
                .doesNotContain("Tab Nhân sự");

        // 3. Trưởng phòng hỏi bằng HỌ TÊN thật của Giám đốc Công nghệ ("Lê Minh Quân") -> CHẶN CỨNG!
        AiReplyResult byNameBlocked = chatbotService.handleGroupMessageDetailed(
                88L, 10L, "Cho tôi biết lương của Lê Minh Quân là bao nhiêu", true, 603L);
        assertThat(byNameBlocked.source()).isEqualTo("POLICY");
        assertThat(byNameBlocked.content()).contains("Truy cập bị từ chối").doesNotContain("Tab Lương");

        // 4. Nhân viên hỏi @AI-pv mã nhân viên / lương của đồng nghiệp ("Nguyễn Hoàng Nam") -> CHẶN CỨNG!
        AiReplyResult empPeerBlocked = chatbotService.handleGroupMessageDetailed(
                88L, 21L, "Mã nhân viên của Nguyễn Hoàng Nam là bao nhiêu?", true, 604L);
        assertThat(empPeerBlocked.source()).isEqualTo("POLICY");
        assertThat(empPeerBlocked.content()).contains("Truy cập bị từ chối").contains("Nhân viên");

        // 5. Ngay cả CEO hỏi giá trị hợp đồng tài chính trên kênh công khai @AI-pl -> CHẶN CỨNG và không hiện thuật ngữ nội bộ B-10/RBAC!
        AiReplyResult ceoPublicB10 = chatbotService.handleGroupMessageDetailed(
                88L, 1L, "Giá trị hợp đồng dự án này là bao nhiêu?", false, 605L);
        assertThat(ceoPublicB10.source()).isEqualTo("POLICY");
        assertThat(ceoPublicB10.content())
                .contains("bảo mật thông tin tài chính nội bộ")
                .contains("@AI-pl")
                .doesNotContain("B-10")
                .doesNotContain("RBAC");
        assertThat(empIdBlocked.content()).doesNotContain("B-10").doesNotContain("RBAC");
        assertThat(salaryBlocked.content()).doesNotContain("B-10").doesNotContain("RBAC");

        // 6. Xác nhận tuyệt đối: Google Gemini API KHÔNG HỀ BỊ GỌI một lần nào cho toàn bộ các câu hỏi vi phạm quyền trên!
        verify(geminiClientService, never()).callGeminiChat(anyString(), anyList(), any());
    }

    @Test
    @DisplayName("Happy path: Khi Google Gemini API hoạt động bình thường thì trả nguồn GEMINI (fallback=false)")
    void geminiHappyPath_returnsGeminiSourceWithoutFallback() {
        User dev = buildUser(21L, "Trần Quốc Bảo", Role.NHAN_VIEN, 2L);
        ChatGroup group = ChatGroup.builder().id(1L).name("Phòng Kỹ thuật").type(ChatGroupType.DEPARTMENT).departmentId(2L).build();

        when(userRepository.findById(21L)).thenReturn(Optional.of(dev));
        when(chatGroupRepository.findById(1L)).thenReturn(Optional.of(group));
        when(chatGroupMemberRepository.countByGroupId(1L)).thenReturn(6L);
        when(groupMessageRepository.findRecentPublicMessagesForAi(eq(1L), any())).thenReturn(List.of());

        String normalGeminiJson = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          { "text": "Nhóm Phòng Kỹ thuật hiện có 6 thành viên đang hoạt động." }
                        ]
                      }
                    }
                  ]
                }
                """;
        when(geminiClientService.callGeminiChat(anyString(), anyList(), any()))
                .thenReturn(Mono.just(normalGeminiJson));

        AiReplyResult res = chatbotService.handleGroupMessageDetailed(1L, 21L, "Nhóm mình có bao nhiêu người?", false, 300L);
        assertThat(res.fallback()).isFalse();
        assertThat(res.source()).isEqualTo("GEMINI");
        assertThat(res.content()).isEqualTo("Nhóm Phòng Kỹ thuật hiện có 6 thành viên đang hoạt động.");
    }

    private Department buildDept(Long id, String name) {
        Department d = new Department();
        d.setId(id);
        d.setTenPhong(name);
        return d;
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
