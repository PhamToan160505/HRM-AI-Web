package com.hrm.chat;

import com.hrm.chat.entity.ChatGroup;
import com.hrm.chat.entity.ChatGroupMember;
import com.hrm.chat.entity.ChatGroupType;
import com.hrm.chat.repository.ChatGroupMemberRepository;
import com.hrm.chat.repository.ChatGroupRepository;
import com.hrm.chat.service.ChatGroupService;
import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.entity.User;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.exception.AppException;
import com.hrm.notification.service.NotificationService;
import com.hrm.tech.entity.ProjectRole;
import com.hrm.tech.entity.ProjectStatus;
import com.hrm.tech.entity.TechProject;
import com.hrm.tech.entity.TechProjectMember;
import com.hrm.tech.repository.TechProjectMemberRepository;
import com.hrm.tech.repository.TechProjectRepository;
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
@DisplayName("Project Chat Group: Tech Lead tạo nhóm dự án tự động thêm thành viên + Giám đốc & Trưởng phòng Công nghệ")
class ProjectChatGroupTest {

    @Mock private ChatGroupRepository chatGroupRepository;
    @Mock private ChatGroupMemberRepository chatGroupMemberRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private UserRepository userRepository;
    @Mock private TechProjectRepository techProjectRepository;
    @Mock private TechProjectMemberRepository techProjectMemberRepository;
    @Mock private NotificationService notificationService;

    private ChatGroupService service;

    @BeforeEach
    void setUp() {
        service = new ChatGroupService(
                chatGroupRepository,
                chatGroupMemberRepository,
                departmentRepository,
                userRepository,
                techProjectRepository,
                techProjectMemberRepository,
                notificationService
        );
    }

    @Test
    @DisplayName("Chỉ Tech Lead dự án được tạo nhóm; tự động thêm đủ thành viên dự án + Giám đốc CN + Trưởng phòng CN và gửi thông báo")
    void createOrSyncProjectGroup_addsProjectMembersAndTechSupervisors() {
        Department techDept = new Department();
        techDept.setId(2L);
        techDept.setTenPhong("Phòng Công nghệ");

        TechProject project = TechProject.builder()
                .id(4L).projectCode("PRJ-KD-2026-000001").projectName("Thương mại điện tử Hoàng Long")
                .status(ProjectStatus.IN_PROGRESS).build();

        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);
        User backendDev = buildUser(21L, "Trần Quốc Bảo", Role.NHAN_VIEN, 2L);
        User qaTester = buildUser(22L, "Đỗ Mạnh Hùng", Role.NHAN_VIEN, 2L);
        User techManager = buildUser(10L, "Trần Văn Trưởng Phòng", Role.TRUONG_PHONG, 2L);
        User techDirector = buildUser(11L, "Phạm Văn Giám Đốc", Role.GIAM_DOC_PHONG_BAN, 2L);

        when(techProjectRepository.findById(4L)).thenReturn(Optional.of(project));
        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(userRepository.findById(21L)).thenReturn(Optional.of(backendDev));
        when(userRepository.findById(22L)).thenReturn(Optional.of(qaTester));
        when(userRepository.findById(10L)).thenReturn(Optional.of(techManager));
        when(userRepository.findById(11L)).thenReturn(Optional.of(techDirector));

        // 1. Thành viên thường (BACKEND_DEV) bấm tạo nhóm -> bị chặn 403
        when(techProjectMemberRepository.findByProjectIdAndUserIdAndIsActiveTrue(4L, 21L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(21L).projectRole(ProjectRole.BACKEND_DEV).isActive(true).build()));
        assertThatThrownBy(() -> service.createOrSyncProjectGroup(4L, 21L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // 2. Tech Lead của dự án tạo nhóm -> tạo ChatGroupType.PROJECT + thêm 3 thành viên dự án + 2 quản lý giám sát
        when(techProjectMemberRepository.findByProjectIdAndUserIdAndIsActiveTrue(4L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));
        when(chatGroupRepository.findByTechProjectId(4L)).thenReturn(Optional.empty());
        when(chatGroupRepository.save(any(ChatGroup.class))).thenAnswer(inv -> {
            ChatGroup g = inv.getArgument(0);
            g.setId(88L);
            return g;
        });
        when(techProjectMemberRepository.findByProjectIdAndIsActiveTrue(4L)).thenReturn(List.of(
                TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build(),
                TechProjectMember.builder().project(project).userId(21L).projectRole(ProjectRole.BACKEND_DEV).isActive(true).build(),
                TechProjectMember.builder().project(project).userId(22L).projectRole(ProjectRole.QA_TESTER).isActive(true).build()
        ));
        when(departmentRepository.findAll()).thenReturn(List.of(techDept));
        when(userRepository.findByDepartmentId(2L)).thenReturn(List.of(techLead, backendDev, qaTester, techManager, techDirector));
        when(chatGroupMemberRepository.findByGroupIdAndUserId(eq(88L), anyLong())).thenReturn(Optional.empty());
        when(chatGroupMemberRepository.countByGroupId(88L)).thenReturn(5L);

        Map<String, Object> result = service.createOrSyncProjectGroup(4L, 20L);

        assertThat(result.get("id")).isEqualTo(88L);
        assertThat(result.get("type")).isEqualTo("PROJECT");
        assertThat(result.get("name")).isEqualTo("[PRJ-KD-2026-000001] Thương mại điện tử Hoàng Long");
        assertThat(result.get("alreadyExisted")).isEqualTo(false);
        assertThat(result.get("projectMembersCount")).isEqualTo(3);
        assertThat(result.get("supervisorsCount")).isEqualTo(2);
        assertThat(result.get("memberCount")).isEqualTo(5L);

        ArgumentCaptor<ChatGroupMember> memCaptor = ArgumentCaptor.forClass(ChatGroupMember.class);
        verify(chatGroupMemberRepository, times(5)).save(memCaptor.capture());
        assertThat(memCaptor.getAllValues()).extracting(ChatGroupMember::getUserId)
                .containsExactlyInAnyOrder(20L, 21L, 22L, 10L, 11L);

        // Kiểm tra gửi thông báo đúng link Thảo luận cho từng vai trò (trừ chính Tech Lead 20L)
        verify(notificationService).createNotification(eq(21L), eq("TECH_PROJECT_CHAT_CREATED"), anyString(), anyString(), anyString(), eq("/employee/chat?groupId=88"));
        verify(notificationService).createNotification(eq(10L), eq("TECH_PROJECT_CHAT_CREATED"), anyString(), contains("giám sát"), anyString(), eq("/manager/chat?groupId=88"));
        verify(notificationService).createNotification(eq(11L), eq("TECH_PROJECT_CHAT_CREATED"), anyString(), contains("giám sát"), anyString(), eq("/director/chat?groupId=88"));
        verify(notificationService, never()).createNotification(eq(20L), anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("Tự đồng bộ thành viên: thêm thành viên mới vào nhóm dự án, rút dev khỏi nhóm nhưng luôn giữ Giám đốc & Trưởng phòng CN")
    void syncProjectMemberAddedAndRemoved_keepsTechSupervisorsInGroup() {
        Department techDept = new Department();
        techDept.setId(2L);
        techDept.setTenPhong("Phòng Công nghệ");

        ChatGroup group = ChatGroup.builder().id(88L).name("[PRJ-1] Demo").type(ChatGroupType.PROJECT).techProjectId(4L).build();
        User dev = buildUser(31L, "Kỹ sư Mới", Role.NHAN_VIEN, 2L);
        User director = buildUser(11L, "Giám đốc CN", Role.GIAM_DOC_PHONG_BAN, 2L);

        when(chatGroupRepository.findByTechProjectId(4L)).thenReturn(Optional.of(group));
        when(chatGroupMemberRepository.findByGroupIdAndUserId(88L, 31L)).thenReturn(Optional.empty());

        // Thêm thành viên mới -> tự động vào nhóm chat
        service.syncProjectMemberAdded(4L, 31L);
        verify(chatGroupMemberRepository).save(argThat(m -> m.getGroupId().equals(88L) && m.getUserId().equals(31L)));

        // Gỡ dev khỏi dự án -> gỡ khỏi nhóm chat
        when(userRepository.findById(31L)).thenReturn(Optional.of(dev));
        service.syncProjectMemberRemoved(4L, 31L);
        verify(chatGroupMemberRepository).deleteByGroupIdAndUserId(88L, 31L);

        // Nếu gọi gỡ Giám đốc Công nghệ -> KHÔNG xóa khỏi nhóm (luôn ở lại giám sát)
        when(userRepository.findById(11L)).thenReturn(Optional.of(director));
        when(departmentRepository.findById(2L)).thenReturn(Optional.of(techDept));
        service.syncProjectMemberRemoved(4L, 11L);
        verify(chatGroupMemberRepository, never()).deleteByGroupIdAndUserId(88L, 11L);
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
