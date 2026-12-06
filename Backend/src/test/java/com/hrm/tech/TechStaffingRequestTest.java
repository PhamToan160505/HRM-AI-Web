package com.hrm.tech;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.entity.User;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.exception.AppException;
import com.hrm.notification.service.NotificationService;
import com.hrm.tech.dto.AddProjectMemberRequest;
import com.hrm.tech.dto.TechProjectMemberResponse;
import com.hrm.tech.dto.TechStaffingRequestDtos.*;
import com.hrm.tech.entity.*;
import com.hrm.tech.repository.*;
import com.hrm.tech.service.TechProjectService;
import com.hrm.tech.service.TechStaffingRequestService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Tech Project Staffing Request: Tech Lead -> Trưởng phòng / Giám đốc Công nghệ + Auto Suggestions + Realtime")
class TechStaffingRequestTest {

    @Mock private TechProjectStaffingRequestRepository staffingRequestRepository;
    @Mock private TechProjectRepository projectRepository;
    @Mock private TechProjectMemberRepository memberRepository;
    @Mock private TechSkillRepository skillRepository;
    @Mock private UserTechSkillRepository userSkillRepository;
    @Mock private UserRepository userRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private TechProjectService techProjectService;
    @Mock private NotificationService notificationService;

    private TechStaffingRequestService service;

    @BeforeEach
    void setUp() {
        service = new TechStaffingRequestService(
                staffingRequestRepository,
                projectRepository,
                memberRepository,
                skillRepository,
                userSkillRepository,
                userRepository,
                departmentRepository,
                techProjectService,
                notificationService,
                new ObjectMapper()
        );
    }

    @Test
    @DisplayName("Tech Lead tạo yêu cầu xin cấp nhân sự -> gửi Realtime thông báo cho Trưởng phòng & Giám đốc CN; chặn thành viên thường")
    void createRequest_onlyProjectTechLeadAllowedAndNotifiesManagersRealtime() {
        TechProject project = TechProject.builder()
                .id(4L).projectCode("PRJ-KD-2026-000001").projectName("Website TMĐT Hoàng Long")
                .status(ProjectStatus.IN_PROGRESS).techStack("[\"Java 17\",\"Spring Boot 3.3\",\"React 18\"]").build();

        Department techDept = new Department();
        techDept.setId(2L);
        techDept.setTenPhong("Phòng Công nghệ");

        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L, "Tech Lead");
        User devMember = buildUser(21L, "Trần Quốc Bảo", Role.NHAN_VIEN, 2L, "Backend Developer");
        User techManager = buildUser(10L, "Lê Minh Quân", Role.TRUONG_PHONG, 2L, "Trưởng phòng CN");
        User techDirector = buildUser(11L, "Phạm Văn Giám Đốc", Role.GIAM_DOC_PHONG_BAN, 2L, "Giám đốc CN");

        when(projectRepository.findById(4L)).thenReturn(Optional.of(project));
        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(userRepository.findById(21L)).thenReturn(Optional.of(devMember));

        // 1. Thành viên thường (BACKEND_DEV) không thể xin cấp nhân sự -> 403
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(4L, 21L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(21L).projectRole(ProjectRole.BACKEND_DEV).isActive(true).build()));
        CreateStaffingRequestDto dto = CreateStaffingRequestDto.builder()
                .requestedRole(ProjectRole.BACKEND_DEV)
                .quantity(1)
                .allocationPercent(50)
                .urgency("HIGH")
                .reason("Sprint 2 tăng khối lượng API CMS cần thêm 1 Backend hỗ trợ.")
                .build();

        assertThatThrownBy(() -> service.createRequest(4L, dto, 21L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // 2. Tech Lead của dự án gửi yêu cầu -> Lưu DB + Thông báo tới cả Trưởng phòng & Giám đốc + Broadcast WebSocket
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(4L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));
        when(staffingRequestRepository.count()).thenReturn(0L);
        when(staffingRequestRepository.save(any())).thenAnswer(inv -> {
            TechProjectStaffingRequest e = inv.getArgument(0);
            e.setId(100L);
            return e;
        });
        when(departmentRepository.findAll()).thenReturn(List.of(techDept));
        when(userRepository.findByDepartmentId(2L)).thenReturn(List.of(techLead, devMember, techManager, techDirector));

        TechStaffingRequestResponse res = service.createRequest(4L, dto, 20L);
        assertThat(res.getId()).isEqualTo(100L);
        assertThat(res.getRequestCode()).startsWith("SR-");
        assertThat(res.getStatus()).isEqualTo(TechStaffingRequestStatus.PENDING);
        assertThat(res.getRequestedRole()).isEqualTo(ProjectRole.BACKEND_DEV);

        verify(notificationService).createNotification(
                eq(10L), eq("TECH_STAFFING_REQUEST_CREATED"), contains("PRJ-KD-2026-000001"),
                contains("Nguyễn Hoàng Nam"), eq("cao"), eq("/manager/tech-projects?staffingRequestId=100"));
        verify(notificationService).createNotification(
                eq(11L), eq("TECH_STAFFING_REQUEST_CREATED"), contains("PRJ-KD-2026-000001"),
                contains("Nguyễn Hoàng Nam"), eq("cao"), eq("/director/tech-projects?staffingRequestId=100"));
        verify(notificationService).broadcastTopic(eq("/topic/tech-updates"), argThat((Map<String, Object> m) ->
                "TECH_STAFFING_REQUEST".equals(m.get("domain")) && "STAFFING_REQUEST_CREATED".equals(m.get("action"))));
    }

    @Test
    @DisplayName("Tự động gợi ý kỹ sư: loại thành viên đã trong dự án, ưu tiên kỹ sư đúng kỹ năng + vai trò + còn công suất trống")
    void suggestEngineers_excludesExistingMembersAndRanksBestFitFirst() {
        TechProject project = TechProject.builder()
                .id(4L).projectCode("PRJ-KD-2026-000001").projectName("Website TMĐT")
                .status(ProjectStatus.IN_PROGRESS).techStack("[\"Java 17\",\"Spring Boot 3.3\",\"MySQL\"]").build();
        TechProject otherProject = TechProject.builder()
                .id(9L).projectCode("PRJ-INT-01").projectName("Hệ thống nội bộ")
                .status(ProjectStatus.IN_PROGRESS).build();

        Department techDept = new Department();
        techDept.setId(2L);
        techDept.setTenPhong("Phòng Công nghệ");

        User alreadyInProject = buildUser(21L, "Đã Trong Dự Án", Role.NHAN_VIEN, 2L, "Backend Developer");
        User bestCandidate = buildUser(31L, "Nguyễn Văn Giỏi", Role.NHAN_VIEN, 2L, "Senior Backend Developer");
        User overloadedCandidate = buildUser(32L, "Trần Quá Tải", Role.NHAN_VIEN, 2L, "Backend Developer");
        User frontendCandidate = buildUser(33L, "Lê Frontend", Role.NHAN_VIEN, 2L, "Frontend Developer");

        TechSkill javaSkill = TechSkill.builder().id(1L).skillName("Java 17").category(SkillCategory.BACKEND).build();
        TechSkill reactSkill = TechSkill.builder().id(2L).skillName("React 18").category(SkillCategory.FRONTEND).build();

        TechProjectStaffingRequest req = TechProjectStaffingRequest.builder()
                .id(100L).requestCode("SR-2026-0001").project(project).requesterId(20L)
                .requestedRole(ProjectRole.BACKEND_DEV).quantity(1).allocationPercent(50)
                .minProficiencyLevel(ProficiencyLevel.MIDDLE).requiredSkillIdsJson("[1]")
                .status(TechStaffingRequestStatus.PENDING).build();

        when(staffingRequestRepository.findById(100L)).thenReturn(Optional.of(req));
        when(memberRepository.findByProjectIdAndIsActiveTrue(4L))
                .thenReturn(List.of(TechProjectMember.builder().project(project).userId(21L).projectRole(ProjectRole.BACKEND_DEV).isActive(true).build()));
        when(departmentRepository.findAll()).thenReturn(List.of(techDept));
        when(userRepository.findByDepartmentId(2L)).thenReturn(List.of(alreadyInProject, bestCandidate, overloadedCandidate, frontendCandidate));

        when(userSkillRepository.findByUserIdIn(anyList())).thenReturn(List.of(
                UserTechSkill.builder().id(1L).userId(31L).skill(javaSkill).proficiencyLevel(ProficiencyLevel.SENIOR).isVerified(true).build(),
                UserTechSkill.builder().id(2L).userId(32L).skill(javaSkill).proficiencyLevel(ProficiencyLevel.EXPERT).isVerified(true).build(),
                UserTechSkill.builder().id(3L).userId(33L).skill(reactSkill).proficiencyLevel(ProficiencyLevel.SENIOR).isVerified(true).build()
        ));
        when(memberRepository.findAllByUserIdInWithProjectOrderByActiveDesc(anyList())).thenReturn(List.of(
                // bestCandidate đang chạy 30% -> còn 70% trống (đủ 50%)
                TechProjectMember.builder().id(1L).project(otherProject).userId(31L).projectRole(ProjectRole.BACKEND_DEV).allocationPercent(30).isActive(true).build(),
                // overloadedCandidate đang chạy 80% -> gán 50% sẽ quá tải 130%
                TechProjectMember.builder().id(2L).project(otherProject).userId(32L).projectRole(ProjectRole.BACKEND_DEV).allocationPercent(80).isActive(true).build()
        ));

        List<SuggestedEngineerDto> suggestions = service.suggestEngineersForRequest(100L);
        assertThat(suggestions).extracting(SuggestedEngineerDto::getUserId)
                .doesNotContain(21L)
                .containsExactly(31L, 33L, 32L); // 31 (top fit, no overload) -> 33 (no overload) -> 32 (overloaded pushed below)
        assertThat(suggestions.get(0).getMatchScore()).isGreaterThanOrEqualTo(85);
        assertThat(suggestions.get(0).getWouldOverload()).isFalse();
        assertThat(suggestions.get(0).getRecommendationReasons()).isNotEmpty();
        assertThat(suggestions.get(2).getWouldOverload()).isTrue();
    }

    @Test
    @DisplayName("Trưởng phòng / Giám đốc duyệt yêu cầu -> gọi addMember cấp nhân sự ngay, thông báo Tech Lead & chặn duyệt lặp 409")
    void approveRequest_addsSelectedEngineerNotifiesTechLeadAndBlocksDoubleApproval() {
        TechProject project = TechProject.builder()
                .id(4L).projectCode("PRJ-KD-2026-000001").projectName("Website TMĐT Hoàng Long")
                .status(ProjectStatus.IN_PROGRESS).build();
        User reviewer = buildUser(10L, "Lê Minh Quân", Role.TRUONG_PHONG, 2L, "Trưởng phòng CN");
        User selectedEngineer = buildUser(31L, "Nguyễn Văn Giỏi", Role.NHAN_VIEN, 2L, "Senior Backend Developer");
        User requester = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L, "Tech Lead");

        TechProjectStaffingRequest req = TechProjectStaffingRequest.builder()
                .id(100L).requestCode("SR-2026-0001").project(project).requesterId(20L)
                .requestedRole(ProjectRole.BACKEND_DEV).quantity(1).allocationPercent(50)
                .reason("Cần bổ sung Backend cho Sprint 2").status(TechStaffingRequestStatus.PENDING).build();

        when(staffingRequestRepository.findById(100L)).thenReturn(Optional.of(req));
        when(userRepository.findById(10L)).thenReturn(Optional.of(reviewer));
        when(userRepository.findById(31L)).thenReturn(Optional.of(selectedEngineer));
        when(userRepository.findById(20L)).thenReturn(Optional.of(requester));
        when(techProjectService.addMember(eq(4L), any(AddProjectMemberRequest.class)))
                .thenReturn(TechProjectMemberResponse.builder().id(500L).userId(31L).projectRole(ProjectRole.BACKEND_DEV).allocationPercent(50).build());
        when(staffingRequestRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        ApproveStaffingRequestDto approveDto = ApproveStaffingRequestDto.builder()
                .assignments(List.of(AssignedEngineerSelection.builder()
                        .userId(31L).projectRole(ProjectRole.BACKEND_DEV).allocationPercent(50).build()))
                .reviewNote("Đồng ý bổ sung anh Giỏi hỗ trợ Sprint 2.")
                .build();

        TechStaffingRequestResponse res = service.approveRequest(100L, approveDto, 10L);

        assertThat(res.getStatus()).isEqualTo(TechStaffingRequestStatus.APPROVED);
        assertThat(res.getReviewerName()).isEqualTo("Lê Minh Quân");
        assertThat(res.getAssignedMembers()).hasSize(1);
        assertThat(res.getAssignedMembers().get(0).getHoTen()).isEqualTo("Nguyễn Văn Giỏi");

        // Xác nhận đã gọi addMember đưa kỹ sư vào dự án
        ArgumentCaptor<AddProjectMemberRequest> addCap = ArgumentCaptor.forClass(AddProjectMemberRequest.class);
        verify(techProjectService).addMember(eq(4L), addCap.capture());
        assertThat(addCap.getValue().getUserId()).isEqualTo(31L);
        assertThat(addCap.getValue().getProjectRole()).isEqualTo(ProjectRole.BACKEND_DEV);
        assertThat(addCap.getValue().getAllocationPercent()).isEqualTo(50);

        // Xác nhận thông báo Realtime gửi về cho Tech Lead + broadcast WebSocket
        verify(notificationService).createNotification(
                eq(20L), eq("TECH_STAFFING_REQUEST_APPROVED"), contains("SR-2026-0001"),
                contains("Nguyễn Văn Giỏi"), eq("binh_thuong"), eq("/employee/my-projects/4"));
        verify(notificationService).broadcastTopic(eq("/topic/tech-updates"), argThat((Map<String, Object> m) ->
                "TECH_STAFFING_REQUEST".equals(m.get("domain")) && "STAFFING_REQUEST_APPROVED".equals(m.get("action"))));

        // Duyệt lặp lần 2 -> 409 Conflict
        assertThatThrownBy(() -> service.approveRequest(100L, approveDto, 10L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("Validate Ngày cần nhận việc: chặn ngày trong quá khứ và ngày vượt quá hạn kết thúc dự án (400 Bad Request)")
    void createRequest_validatesNeededByDateAgainstTodayAndProjectEndDate() {
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        TechProject project = TechProject.builder()
                .id(4L).projectCode("PRJ-KD-2026-000001").projectName("Website TMĐT")
                .status(ProjectStatus.IN_PROGRESS).endDate(today.plusDays(30)).build();
        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L, "Tech Lead");

        when(projectRepository.findById(4L)).thenReturn(Optional.of(project));
        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(4L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));

        // 1. Chọn ngày quá khứ -> 400
        CreateStaffingRequestDto pastDateDto = CreateStaffingRequestDto.builder()
                .requestedRole(ProjectRole.BACKEND_DEV).quantity(1).allocationPercent(50)
                .neededByDate(today.minusDays(1))
                .reason("Cần bổ sung nhân sự Backend gấp cho Sprint 2.").build();
        assertThatThrownBy(() -> service.createRequest(4L, pastDateDto, 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);

        // 2. Chọn ngày muộn hơn project.endDate -> 400
        CreateStaffingRequestDto afterEndDto = CreateStaffingRequestDto.builder()
                .requestedRole(ProjectRole.BACKEND_DEV).quantity(1).allocationPercent(50)
                .neededByDate(today.plusDays(45))
                .reason("Cần bổ sung nhân sự Backend gấp cho Sprint 2.").build();
        assertThatThrownBy(() -> service.createRequest(4L, afterEndDto, 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private User buildUser(Long id, String name, Role role, Long deptId, String chucVu) {
        User u = new User();
        u.setId(id);
        u.setHoTen(name);
        u.setRole(role);
        u.setDepartmentId(deptId);
        u.setChucVu(chucVu);
        u.setMaNhanVien("NV-" + id);
        u.setEmail("u" + id + "@hrm.vn");
        u.setActive(true);
        return u;
    }
}
