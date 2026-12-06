package com.hrm.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.chat.entity.*;
import com.hrm.chat.repository.*;
import com.hrm.chat.service.ChatWorkspaceService;
import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.entity.User;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.exception.AppException;
import com.hrm.notification.service.NotificationService;
import com.hrm.tech.entity.ProjectRole;
import com.hrm.tech.entity.TechProject;
import com.hrm.tech.entity.TechProjectMember;
import com.hrm.tech.repository.TechProjectMemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("ChatWorkspaceService (Zalo PC Upgrade): Quản trị thành viên (Thêm/Xóa/Rời/Giải tán), Reaction, Pin & Poll")
class ChatWorkspaceServiceTest {

    @Mock private ChatGroupRepository chatGroupRepository;
    @Mock private ChatGroupMemberRepository chatGroupMemberRepository;
    @Mock private GroupMessageRepository groupMessageRepository;
    @Mock private GroupMessageReactionRepository reactionRepository;
    @Mock private GroupPollRepository pollRepository;
    @Mock private GroupPollOptionRepository pollOptionRepository;
    @Mock private GroupPollVoteRepository pollVoteRepository;
    @Mock private UserRepository userRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private TechProjectMemberRepository techProjectMemberRepository;
    @Mock private NotificationService notificationService;
    @Mock private RedisTemplate<String, Object> redisTemplate;

    private ChatWorkspaceService service;

    @BeforeEach
    void setUp() {
        service = new ChatWorkspaceService(
                chatGroupRepository,
                chatGroupMemberRepository,
                groupMessageRepository,
                reactionRepository,
                pollRepository,
                pollOptionRepository,
                pollVoteRepository,
                userRepository,
                departmentRepository,
                techProjectMemberRepository,
                notificationService,
                redisTemplate,
                new ObjectMapper(),
                null
        );
    }

    @Test
    @DisplayName("Thêm & Xóa thành viên nhóm Dự án: Chỉ Tech Lead, Trưởng phòng CN, Giám đốc CN có quyền; cho phép mời nhân sự toàn công ty (Sales/HR)")
    void addAndRemoveMembers_enforcesStrictGovernanceAndAllowsCompanyWideInvites() {
        Department techDept = buildDept(2L, "Phòng Công nghệ");
        Department salesDept = buildDept(5L, "Phòng Kinh doanh");
        TechProject project = TechProject.builder().id(4L).projectCode("PRJ-1").projectName("TMĐT").build();
        ChatGroup projectGroup = ChatGroup.builder().id(88L).name("[PRJ-1] TMĐT").type(ChatGroupType.PROJECT).techProjectId(4L).build();

        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);
        User normalDev = buildUser(21L, "Trần Quốc Bảo", Role.NHAN_VIEN, 2L);
        User techManager = buildUser(10L, "Trưởng phòng CN", Role.TRUONG_PHONG, 2L);
        User techDirector = buildUser(11L, "Giám đốc CN", Role.GIAM_DOC_PHONG_BAN, 2L);
        User salesStaff = buildUser(40L, "Nhân viên Kinh doanh", Role.NHAN_VIEN, 5L);

        when(chatGroupRepository.findById(88L)).thenReturn(Optional.of(projectGroup));
        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(userRepository.findById(21L)).thenReturn(Optional.of(normalDev));
        when(userRepository.findById(10L)).thenReturn(Optional.of(techManager));
        when(userRepository.findById(11L)).thenReturn(Optional.of(techDirector));
        when(userRepository.findById(40L)).thenReturn(Optional.of(salesStaff));
        when(departmentRepository.findById(2L)).thenReturn(Optional.of(techDept));

        when(techProjectMemberRepository.findByProjectIdAndUserIdAndIsActiveTrue(4L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));
        when(techProjectMemberRepository.findByProjectIdAndUserIdAndIsActiveTrue(4L, 21L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(21L).projectRole(ProjectRole.BACKEND_DEV).isActive(true).build()));

        // 1. Nhân viên thường (BACKEND_DEV) KHÔNG được thêm hoặc xóa thành viên -> 403
        assertThatThrownBy(() -> service.addMembersToGroup(88L, List.of(40L), 21L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThatThrownBy(() -> service.removeMemberFromGroup(88L, 40L, 21L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.FORBIDDEN);

        // 2. Tech Lead được mời nhân sự phòng Kinh doanh (Sales) vào phối hợp trong nhóm Dự án
        when(chatGroupMemberRepository.findByGroupIdAndUserId(88L, 40L)).thenReturn(Optional.empty());
        when(chatGroupMemberRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(chatGroupMemberRepository.countByGroupId(88L)).thenReturn(5L);
        when(groupMessageRepository.save(any(GroupMessage.class))).thenAnswer(inv -> {
            GroupMessage m = inv.getArgument(0);
            m.setId(900L);
            return m;
        });
        when(reactionRepository.findByMessageIdIn(any())).thenReturn(List.of());
        when(pollRepository.findByMessageIdIn(any())).thenReturn(List.of());

        Map<String, Object> added = service.addMembersToGroup(88L, List.of(40L), 20L);
        assertThat(added.get("addedCount")).isEqualTo(1);
        verify(chatGroupMemberRepository).save(argThat(m -> m.getGroupId().equals(88L) && m.getUserId().equals(40L)));

        // 3. Tech Lead KHÔNG được xóa Giám đốc Công nghệ đang giám sát -> 403
        ChatGroupMember dirMember = ChatGroupMember.builder().id(501L).groupId(88L).userId(11L).build();
        when(chatGroupMemberRepository.findByGroupIdAndUserId(88L, 11L)).thenReturn(Optional.of(dirMember));
        assertThatThrownBy(() -> service.removeMemberFromGroup(88L, 11L, 20L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.FORBIDDEN);

        // 4. Trưởng phòng Công nghệ xóa nhân sự Sales đã hết phối hợp -> thành công
        ChatGroupMember salesMember = ChatGroupMember.builder().id(502L).groupId(88L).userId(40L).build();
        when(chatGroupMemberRepository.findByGroupIdAndUserId(88L, 40L)).thenReturn(Optional.of(salesMember));
        when(techProjectMemberRepository.findByProjectIdAndUserIdAndIsActiveTrue(4L, 10L)).thenReturn(Optional.empty());
        service.removeMemberFromGroup(88L, 40L, 10L);
        verify(chatGroupMemberRepository).delete(salesMember);
    }

    @Test
    @DisplayName("Rời nhóm (ai cũng làm được trên nhóm Dự án, chặn trên nhóm Phòng ban) & Giải tán nhóm (DUY NHẤT Tech Lead dự án)")
    void leaveGroupAndDisbandGroup_enforceExactPermissions() {
        TechProject project = TechProject.builder().id(4L).projectCode("PRJ-1").projectName("TMĐT").build();
        ChatGroup projectGroup = ChatGroup.builder().id(88L).name("[PRJ-1] TMĐT").type(ChatGroupType.PROJECT).techProjectId(4L).build();
        ChatGroup deptGroup = ChatGroup.builder().id(1L).name("Phòng Kỹ thuật").type(ChatGroupType.DEPARTMENT).departmentId(2L).build();

        User techLead = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);
        User normalDev = buildUser(21L, "Trần Quốc Bảo", Role.NHAN_VIEN, 2L);
        User techDirector = buildUser(11L, "Giám đốc CN", Role.GIAM_DOC_PHONG_BAN, 2L);

        when(chatGroupRepository.findById(88L)).thenReturn(Optional.of(projectGroup));
        when(chatGroupRepository.findById(1L)).thenReturn(Optional.of(deptGroup));
        when(userRepository.findById(20L)).thenReturn(Optional.of(techLead));
        when(userRepository.findById(21L)).thenReturn(Optional.of(normalDev));
        when(userRepository.findById(11L)).thenReturn(Optional.of(techDirector));

        // 1. Không thể rời nhóm mặc định của Phòng ban -> 400
        assertThatThrownBy(() -> service.leaveGroup(1L, 21L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);

        // 2. Nhân viên thường rời Nhóm Dự án -> thành công
        ChatGroupMember devMembership = ChatGroupMember.builder().id(601L).groupId(88L).userId(21L).build();
        when(chatGroupMemberRepository.findByGroupIdAndUserId(88L, 21L)).thenReturn(Optional.of(devMembership));
        when(groupMessageRepository.save(any(GroupMessage.class))).thenAnswer(inv -> {
            GroupMessage m = inv.getArgument(0);
            m.setId(901L);
            return m;
        });
        when(reactionRepository.findByMessageIdIn(any())).thenReturn(List.of());
        when(pollRepository.findByMessageIdIn(any())).thenReturn(List.of());

        service.leaveGroup(88L, 21L);
        verify(chatGroupMemberRepository).delete(devMembership);

        // 3. Giải tán nhóm: Giám đốc CN hoặc nhân viên thường đều bị chặn 403 (DUY NHẤT Tech Lead dự án được phép!)
        when(techProjectMemberRepository.findByProjectIdAndUserIdAndIsActiveTrue(4L, 11L)).thenReturn(Optional.empty());
        when(techProjectMemberRepository.findByProjectIdAndUserIdAndIsActiveTrue(4L, 21L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(21L).projectRole(ProjectRole.BACKEND_DEV).isActive(true).build()));
        assertThatThrownBy(() -> service.disbandGroup(88L, 11L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThatThrownBy(() -> service.disbandGroup(88L, 21L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.FORBIDDEN);

        // 4. Tech Lead giải tán nhóm -> xóa sạch nhóm + members + messages + thông báo cho thành viên còn lại
        when(techProjectMemberRepository.findByProjectIdAndUserIdAndIsActiveTrue(4L, 20L))
                .thenReturn(Optional.of(TechProjectMember.builder().project(project).userId(20L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));
        when(chatGroupMemberRepository.findByGroupId(88L)).thenReturn(List.of(
                ChatGroupMember.builder().groupId(88L).userId(20L).build(),
                ChatGroupMember.builder().groupId(88L).userId(11L).build()
        ));
        when(pollRepository.findByGroupIdOrderByCreatedAtDesc(88L)).thenReturn(List.of());
        when(groupMessageRepository.findByGroupIdOrderByCreatedAtAsc(88L)).thenReturn(List.of());

        service.disbandGroup(88L, 20L);
        verify(chatGroupMemberRepository).deleteByGroupId(88L);
        verify(chatGroupRepository).delete(projectGroup);
        verify(notificationService).createNotification(eq(11L), eq("TECH_PROJECT_CHAT_DISBANDED"), anyString(), contains("giải tán"), anyString(), eq("/director/chat"));
    }

    @Test
    @DisplayName("Tương tác tin nhắn Zalo PC: thả/gỡ Reaction, Ghim tin nhắn và Bình chọn (Poll) hoạt động chính xác")
    void reactionsPinAndPoll_workCorrectly() {
        User dev = buildUser(21L, "Trần Quốc Bảo", Role.NHAN_VIEN, 2L);
        GroupMessage msg = GroupMessage.builder().id(50L).groupId(88L).senderId(21L).content("Đã deploy staging!").messageType("TEXT").build();
        GroupPoll poll = GroupPoll.builder().id(7L).groupId(88L).messageId(51L).question("Họp lúc mấy giờ?").createdBy(21L).allowMultiple(false).isClosed(false).build();
        GroupPollOption opt1 = GroupPollOption.builder().id(71L).pollId(7L).optionText("14:00").sortOrder(0).build();
        GroupPollOption opt2 = GroupPollOption.builder().id(72L).pollId(7L).optionText("15:30").sortOrder(1).build();

        when(chatGroupMemberRepository.findByGroupIdAndUserId(88L, 21L))
                .thenReturn(Optional.of(ChatGroupMember.builder().groupId(88L).userId(21L).build()));
        when(groupMessageRepository.findById(50L)).thenReturn(Optional.of(msg));
        when(userRepository.findById(21L)).thenReturn(Optional.of(dev));
        when(userRepository.findAllById(any())).thenReturn(List.of(dev));

        // 1. Reaction toggle
        when(reactionRepository.findByMessageIdAndUserIdAndEmoji(50L, 21L, "👍")).thenReturn(Optional.empty());
        when(reactionRepository.findByMessageId(50L))
                .thenReturn(List.of(GroupMessageReaction.builder().messageId(50L).userId(21L).emoji("👍").build()));
        List<Map<String, Object>> reactions = service.toggleReaction(88L, 50L, 21L, "👍");
        assertThat(reactions).hasSize(1);
        assertThat(reactions.get(0).get("emoji")).isEqualTo("👍");
        assertThat(reactions.get(0).get("count")).isEqualTo(1);
        assertThat(reactions.get(0).get("reactedByMe")).isEqualTo(true);

        // 2. Pin toggle
        when(groupMessageRepository.save(any(GroupMessage.class))).thenAnswer(inv -> {
            GroupMessage m = inv.getArgument(0);
            if (m.getId() == null) m.setId(999L);
            return m;
        });
        when(reactionRepository.findByMessageIdIn(any())).thenReturn(List.of());
        when(pollRepository.findByMessageIdIn(any())).thenReturn(List.of());
        Map<String, Object> pinned = service.togglePinMessage(88L, 50L, 21L);
        assertThat(pinned.get("isPinned")).isEqualTo(true);

        // 3. Poll single-choice vote
        when(pollRepository.findById(7L)).thenReturn(Optional.of(poll));
        when(pollOptionRepository.findByPollIdOrderBySortOrderAscIdAsc(7L)).thenReturn(List.of(opt1, opt2));
        when(pollVoteRepository.findByOptionIdAndUserId(71L, 21L)).thenReturn(Optional.empty());
        when(pollVoteRepository.findByPollId(7L)).thenReturn(List.of(GroupPollVote.builder().pollId(7L).optionId(71L).userId(21L).build()));
        Map<String, Object> pollDto = service.votePoll(88L, 7L, 71L, 21L);
        assertThat(pollDto.get("totalVotes")).isEqualTo(1);
        verify(pollVoteRepository).deleteByPollIdAndUserId(7L, 21L);
        verify(pollVoteRepository).save(argThat(v -> v.getOptionId().equals(71L) && v.getUserId().equals(21L)));
    }

    @Test
    @DisplayName("Ghim nhóm cá nhân: có thể ghim bất kỳ nhóm nào, hiển thị lên đầu chỉ trên Dashboard cá nhân và không ảnh hưởng người khác")
    void pinGroup_isStrictlyPersonalAndSortsPinnedFirst() {
        User userA = buildUser(20L, "Nguyễn Hoàng Nam", Role.NHAN_VIEN, 2L);
        User userB = buildUser(21L, "Trần Quốc Bảo", Role.NHAN_VIEN, 2L);

        ChatGroup deptGroup = ChatGroup.builder()
                .id(1L).name("Phòng Kỹ thuật").type(ChatGroupType.DEPARTMENT).departmentId(2L)
                .createdAt(LocalDateTime.of(2026, 9, 15, 8, 0)).build();
        ChatGroup projectGroup = ChatGroup.builder()
                .id(88L).name("[PRJ-1] TMĐT").type(ChatGroupType.PROJECT).techProjectId(4L)
                .createdAt(LocalDateTime.of(2026, 12, 5, 20, 16)).build();

        ChatGroupMember memberA1 = ChatGroupMember.builder().id(101L).groupId(1L).userId(20L).isPinned(false).build();
        ChatGroupMember memberA2 = ChatGroupMember.builder().id(102L).groupId(88L).userId(20L).isPinned(false).build();
        ChatGroupMember memberB1 = ChatGroupMember.builder().id(201L).groupId(1L).userId(21L).isPinned(false).build();
        ChatGroupMember memberB2 = ChatGroupMember.builder().id(202L).groupId(88L).userId(21L).isPinned(false).build();

        when(chatGroupRepository.findById(1L)).thenReturn(Optional.of(deptGroup));
        when(chatGroupMemberRepository.findByGroupIdAndUserId(1L, 20L)).thenReturn(Optional.of(memberA1));
        when(chatGroupMemberRepository.findByGroupIdAndUserId(1L, 999L)).thenReturn(Optional.empty());
        when(chatGroupMemberRepository.save(any(ChatGroupMember.class))).thenAnswer(inv -> inv.getArgument(0));

        // 1. Người không thuộc nhóm không thể ghim -> 403
        assertThatThrownBy(() -> service.togglePinGroup(1L, 999L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(HttpStatus.FORBIDDEN);

        // 2. User A ghim nhóm Phòng Kỹ thuật (vốn cũ hơn nhóm Dự án)
        Map<String, Object> pinRes = service.togglePinGroup(1L, 20L);
        assertThat(pinRes.get("isPinned")).isEqualTo(true);
        assertThat(pinRes.get("pinnedAt")).isNotNull();
        assertThat(memberA1.isPinned()).isTrue();
        assertThat(memberB1.isPinned()).isFalse();

        // Không phát bất kỳ sự kiện WebSocket hay tin nhắn hệ thống nào tới người khác
        verify(redisTemplate, never()).convertAndSend(anyString(), any());
        verify(groupMessageRepository, never()).save(any());

        // 3. Kiểm tra danh sách của User A vs User B
        when(userRepository.findById(20L)).thenReturn(Optional.of(userA));
        when(userRepository.findById(21L)).thenReturn(Optional.of(userB));
        when(chatGroupMemberRepository.findByUserId(20L)).thenReturn(List.of(memberA1, memberA2));
        when(chatGroupMemberRepository.findByUserId(21L)).thenReturn(List.of(memberB1, memberB2));
        when(chatGroupRepository.findAllById(any())).thenReturn(List.of(deptGroup, projectGroup));
        when(chatGroupMemberRepository.countByGroupId(anyLong())).thenReturn(6L);
        when(groupMessageRepository.findLatestVisibleForUser(anyLong(), anyLong(), any())).thenReturn(List.of());
        when(techProjectMemberRepository.findByProjectIdAndUserIdAndIsActiveTrue(eq(4L), anyLong())).thenReturn(Optional.empty());

        List<Map<String, Object>> listA = service.getMyGroupsEnriched(20L);
        assertThat(listA).extracting(m -> m.get("id")).containsExactly(1L, 88L);
        assertThat(listA.get(0).get("isPinned")).isEqualTo(true);
        assertThat(listA.get(1).get("isPinned")).isEqualTo(false);

        List<Map<String, Object>> listB = service.getMyGroupsEnriched(21L);
        assertThat(listB).extracting(m -> m.get("id")).containsExactly(88L, 1L);
        assertThat(listB.get(0).get("isPinned")).isEqualTo(false);
        assertThat(listB.get(1).get("isPinned")).isEqualTo(false);

        // 4. User A bỏ ghim -> thứ tự quay về theo hoạt động mới nhất
        Map<String, Object> unpinRes = service.togglePinGroup(1L, 20L);
        assertThat(unpinRes.get("isPinned")).isEqualTo(false);
        assertThat(unpinRes.get("pinnedAt")).isNull();
        List<Map<String, Object>> listAAfterUnpin = service.getMyGroupsEnriched(20L);
        assertThat(listAAfterUnpin).extracting(m -> m.get("id")).containsExactly(88L, 1L);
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
