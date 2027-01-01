package com.hrm.tech;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.common.entity.User;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.notification.service.NotificationService;
import com.hrm.tech.dto.TechPageResponse;
import com.hrm.tech.dto.TechProjectResponse;
import com.hrm.tech.entity.ProjectRole;
import com.hrm.tech.entity.ProjectStatus;
import com.hrm.tech.entity.ProjectType;
import com.hrm.tech.entity.TechProject;
import com.hrm.tech.entity.TechProjectMember;
import com.hrm.tech.entity.WorklogApprovalStatus;
import com.hrm.tech.repository.TechProjectMemberRepository;
import com.hrm.tech.repository.TechProjectMilestoneRepository;
import com.hrm.tech.repository.TechProjectRepository;
import com.hrm.tech.repository.TechWorklogRepository;
import com.hrm.tech.service.TechProjectService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TechPaginationServiceTest {

    @Mock private TechProjectRepository projectRepository;
    @Mock private TechProjectMemberRepository memberRepository;
    @Mock private TechProjectMilestoneRepository milestoneRepository;
    @Mock private TechWorklogRepository worklogRepository;
    @Mock private UserRepository userRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private NotificationService notificationService;

    private TechProjectService techProjectService;

    @BeforeEach
    void setUp() {
        techProjectService = new TechProjectService(
                projectRepository,
                memberRepository,
                milestoneRepository,
                worklogRepository,
                userRepository,
                departmentRepository,
                new ObjectMapper(),
                notificationService
        );
    }

    @Test
    @DisplayName("TechPageResponse.of cắt trang chính xác, kẹp page/size hợp lệ và xử lý danh sách rỗng")
    void testTechPageResponseOf() {
        List<String> items = List.of("A", "B", "C", "D", "E");

        TechPageResponse<String> page0 = TechPageResponse.of(items, 0, 2);
        assertEquals(List.of("A", "B"), page0.getContent());
        assertEquals(0, page0.getNumber());
        assertEquals(2, page0.getSize());
        assertEquals(5, page0.getTotalElements());
        assertEquals(3, page0.getTotalPages());
        assertTrue(page0.isFirst());
        assertFalse(page0.isLast());

        TechPageResponse<String> clampedHigh = TechPageResponse.of(items, 99, 2);
        assertEquals(2, clampedHigh.getNumber());
        assertEquals(List.of("E"), clampedHigh.getContent());
        assertFalse(clampedHigh.isFirst());
        assertTrue(clampedHigh.isLast());

        TechPageResponse<String> clampedLow = TechPageResponse.of(items, -5, 0);
        assertEquals(0, clampedLow.getNumber());
        assertEquals(1, clampedLow.getSize());
        assertEquals(List.of("A"), clampedLow.getContent());

        TechPageResponse<String> oversized = TechPageResponse.of(items, 0, 500);
        assertEquals(100, oversized.getSize());
        assertEquals(5, oversized.getContent().size());

        TechPageResponse<String> empty = TechPageResponse.of(Collections.emptyList(), 2, 5);
        assertTrue(empty.getContent().isEmpty());
        assertEquals(0, empty.getNumber());
        assertEquals(0, empty.getTotalElements());
        assertEquals(0, empty.getTotalPages());
        assertTrue(empty.isFirst());
        assertTrue(empty.isLast());
    }

    @Test
    @DisplayName("getProjectsPaginated sắp xếp đúng thứ tự ưu tiên trạng thái và phân trang chính xác")
    void testGetProjectsPaginatedPriorityAndPaging() {
        TechProject completed = buildProject(1L, "PRJ-COMP", "Dự án Hoàn thành", ProjectType.CLIENT, ProjectStatus.COMPLETED, "[\"Java\"]", 1);
        TechProject paused = buildProject(2L, "PRJ-PAUSE", "Dự án Tạm dừng", ProjectType.INTERNAL, ProjectStatus.PAUSED, "[\"Python\"]", 2);
        TechProject maintenance = buildProject(3L, "PRJ-MAINT", "Dự án Bảo trì", ProjectType.CLIENT, ProjectStatus.MAINTENANCE, "[\"Flutter\"]", 3);
        TechProject planning = buildProject(4L, "PRJ-PLAN", "Dự án Kế hoạch", ProjectType.CLIENT, ProjectStatus.PLANNING, "[\"Node.js\"]", 4);
        TechProject inProgress = buildProject(5L, "PRJ-RUN", "Dự án Đang chạy", ProjectType.CLIENT, ProjectStatus.IN_PROGRESS, "[\"Spring Boot\"]", 5);

        when(projectRepository.searchProjects(null, null))
                .thenReturn(List.of(completed, paused, maintenance, planning, inProgress));
        stubCommonProjectLookups();

        TechPageResponse<TechProjectResponse> page0 = techProjectService.getProjectsPaginated(null, null, null, 0, 2);
        assertEquals(5, page0.getTotalElements());
        assertEquals(3, page0.getTotalPages());
        assertEquals(List.of("PRJ-RUN", "PRJ-PLAN"),
                page0.getContent().stream().map(TechProjectResponse::getProjectCode).toList());

        TechPageResponse<TechProjectResponse> page1 = techProjectService.getProjectsPaginated(null, null, null, 1, 2);
        assertEquals(List.of("PRJ-MAINT", "PRJ-PAUSE"),
                page1.getContent().stream().map(TechProjectResponse::getProjectCode).toList());

        TechPageResponse<TechProjectResponse> page2 = techProjectService.getProjectsPaginated(null, null, null, 2, 2);
        assertEquals(List.of("PRJ-COMP"),
                page2.getContent().stream().map(TechProjectResponse::getProjectCode).toList());
    }

    @Test
    @DisplayName("getProjectsPaginated lọc theo projectType, status và keyword khớp techStack hoặc Tech Lead")
    void testGetProjectsPaginatedFiltering() {
        TechProject p1 = buildProject(10L, "PRJ-10", "Cổng Thương mại", ProjectType.CLIENT, ProjectStatus.IN_PROGRESS, "[\"Spring Boot\",\"React\"]", 1);
        TechProject p2 = buildProject(11L, "PRJ-11", "Chatbot Nội bộ", ProjectType.INTERNAL, ProjectStatus.PAUSED, "[\"Python\",\"FastAPI\"]", 2);

        when(projectRepository.searchProjects(null, null)).thenReturn(List.of(p1, p2));
        when(projectRepository.searchProjects(ProjectStatus.PAUSED, null)).thenReturn(List.of(p2));
        stubCommonProjectLookups();

        TechProjectMember leadMember = TechProjectMember.builder()
                .id(100L)
                .project(p1)
                .userId(77L)
                .projectRole(ProjectRole.TECH_LEAD)
                .allocationPercent(50)
                .isActive(true)
                .build();
        User leadUser = new User();
        leadUser.setId(77L);
        leadUser.setHoTen("Nguyễn Hoàng Nam");
        leadUser.setEmail("nam@hrm.vn");
        leadUser.setMaNhanVien("NV077");

        when(memberRepository.findByProjectId(10L)).thenReturn(List.of(leadMember));
        when(memberRepository.getTotalActiveAllocationByUserId(77L)).thenReturn(50);
        when(userRepository.findById(77L)).thenReturn(Optional.of(leadUser));

        // Lọc theo projectType
        TechPageResponse<TechProjectResponse> internalOnly = techProjectService.getProjectsPaginated(null, ProjectType.INTERNAL, null, 0, 4);
        assertEquals(1, internalOnly.getTotalElements());
        assertEquals("PRJ-11", internalOnly.getContent().get(0).getProjectCode());

        // Lọc theo status
        TechPageResponse<TechProjectResponse> pausedOnly = techProjectService.getProjectsPaginated(ProjectStatus.PAUSED, null, null, 0, 4);
        assertEquals(1, pausedOnly.getTotalElements());
        assertEquals("PRJ-11", pausedOnly.getContent().get(0).getProjectCode());

        // Lọc keyword khớp techStack
        TechPageResponse<TechProjectResponse> byTech = techProjectService.getProjectsPaginated(null, null, "spring boot", 0, 4);
        assertEquals(1, byTech.getTotalElements());
        assertEquals("PRJ-10", byTech.getContent().get(0).getProjectCode());

        // Lọc keyword khớp tên Tech Lead
        TechPageResponse<TechProjectResponse> byLead = techProjectService.getProjectsPaginated(null, null, "hoàng nam", 0, 4);
        assertEquals(1, byLead.getTotalElements());
        assertEquals("PRJ-10", byLead.getContent().get(0).getProjectCode());
    }

    private void stubCommonProjectLookups() {
        when(memberRepository.findByProjectId(any())).thenReturn(Collections.emptyList());
        when(milestoneRepository.findByProjectIdOrderByDueDateAscIdAsc(any())).thenReturn(Collections.emptyList());
        when(worklogRepository.sumHoursByProjectIdAndStatus(any(), eq(WorklogApprovalStatus.APPROVED)))
                .thenReturn(BigDecimal.ZERO);
        when(worklogRepository.sumHoursByProjectIdAndStatus(any(), eq(WorklogApprovalStatus.PENDING)))
                .thenReturn(BigDecimal.ZERO);
    }

    private TechProject buildProject(
            Long id,
            String code,
            String name,
            ProjectType type,
            ProjectStatus status,
            String techStackJson,
            int dayOffset
    ) {
        return TechProject.builder()
                .id(id)
                .projectCode(code)
                .projectName(name)
                .projectType(type)
                .status(status)
                .techStack(techStackJson)
                .createdAt(LocalDateTime.of(2026, 12, dayOffset, 9, 0))
                .build();
    }
}
