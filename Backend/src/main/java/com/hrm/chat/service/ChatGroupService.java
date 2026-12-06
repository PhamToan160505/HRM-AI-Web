package com.hrm.chat.service;

import com.hrm.chat.entity.ChatGroup;
import com.hrm.chat.entity.ChatGroupMember;
import com.hrm.chat.entity.ChatGroupType;
import com.hrm.chat.repository.ChatGroupMemberRepository;
import com.hrm.chat.repository.ChatGroupRepository;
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
import com.hrm.tech.repository.TechProjectRepository;
import com.hrm.tech.security.TechAccess;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class ChatGroupService {
    private final ChatGroupRepository chatGroupRepository;
    private final ChatGroupMemberRepository chatGroupMemberRepository;
    private final DepartmentRepository departmentRepository;
    private final UserRepository userRepository;
    private final TechProjectRepository techProjectRepository;
    private final TechProjectMemberRepository techProjectMemberRepository;
    private final NotificationService notificationService;

    @Transactional
    public void seedInitialGroups() {
        log.info("Starting Chat Group Seeder...");

        // 1. Seed Executive Group
        ChatGroup execGroup;
        List<ChatGroup> execGroups = chatGroupRepository.findByType(ChatGroupType.EXECUTIVE);
        if (execGroups.isEmpty()) {
            execGroup = ChatGroup.builder()
                    .name("Ban Giám Đốc")
                    .type(ChatGroupType.EXECUTIVE)
                    .build();
            chatGroupRepository.save(execGroup);
            log.info("Created Executive Chat Group.");
        } else {
            execGroup = execGroups.get(0);
        }

        // Add CEO and Giám Đốc to Executive Group
        List<User> execUsers = userRepository.findAll().stream()
                .filter(u -> u.getRole() == Role.CEO || u.getRole() == Role.GIAM_DOC_PHONG_BAN)
                .toList();
        for (User user : execUsers) {
            addUserToGroupIfNotExists(execGroup.getId(), user.getId());
        }

        // 2. Seed Department Groups
        List<Department> departments = departmentRepository.findAll();
        for (Department dept : departments) {
            ChatGroup deptGroup;
            Optional<ChatGroup> existingDeptGroup = chatGroupRepository.findByDepartmentId(dept.getId());
            if (existingDeptGroup.isEmpty()) {
                deptGroup = ChatGroup.builder()
                        .name("Phòng " + dept.getTenPhong())
                        .type(ChatGroupType.DEPARTMENT)
                        .departmentId(dept.getId())
                        .build();
                chatGroupRepository.save(deptGroup);
                log.info("Created Chat Group for Department: {}", dept.getTenPhong());
            } else {
                deptGroup = existingDeptGroup.get();
            }

            // Add all users of this department to the group
            List<User> deptUsers = userRepository.findByDepartmentId(dept.getId());
            for (User user : deptUsers) {
                addUserToGroupIfNotExists(deptGroup.getId(), user.getId());
            }
        }
        log.info("Chat Group Seeder Finished.");
    }

    @Transactional
    public void handleNewDepartment(Department department) {
        Optional<ChatGroup> existing = chatGroupRepository.findByDepartmentId(department.getId());
        if (existing.isEmpty()) {
            ChatGroup deptGroup = ChatGroup.builder()
                    .name("Phòng " + department.getTenPhong())
                    .type(ChatGroupType.DEPARTMENT)
                    .departmentId(department.getId())
                    .build();
            chatGroupRepository.save(deptGroup);
            log.info("Auto-created Chat Group for New Department: {}", department.getTenPhong());
        }
    }

    @Transactional
    public void handleNewUser(User user) {
        // If user is CEO or Giám Đốc, add to Executive Group
        if (user.getRole() == Role.CEO || user.getRole() == Role.GIAM_DOC_PHONG_BAN) {
            List<ChatGroup> execGroups = chatGroupRepository.findByType(ChatGroupType.EXECUTIVE);
            if (!execGroups.isEmpty()) {
                addUserToGroupIfNotExists(execGroups.get(0).getId(), user.getId());
            }
        }

        // If user belongs to a department, add to Department Group
        if (user.getDepartmentId() != null) {
            Optional<ChatGroup> deptGroup = chatGroupRepository.findByDepartmentId(user.getDepartmentId());
            if (deptGroup.isPresent()) {
                addUserToGroupIfNotExists(deptGroup.get().getId(), user.getId());
            } else {
                Optional<Department> d = departmentRepository.findById(user.getDepartmentId());
                if(d.isPresent()){
                    ChatGroup newGroup = ChatGroup.builder()
                            .name("Phòng " + d.get().getTenPhong())
                            .type(ChatGroupType.DEPARTMENT)
                            .departmentId(user.getDepartmentId())
                            .build();
                    chatGroupRepository.save(newGroup);
                    addUserToGroupIfNotExists(newGroup.getId(), user.getId());
                }
            }
        }
    }

    /**
     * Tech Lead của dự án khởi tạo nhóm thảo luận riêng cho dự án bên Tab Thảo luận.
     * Tự động thêm toàn bộ thành viên hiện tại của dự án cùng Giám đốc Công nghệ và Trưởng phòng Công nghệ để giám sát.
     */
    @Transactional
    public Map<String, Object> createOrSyncProjectGroup(Long projectId, Long actorId) {
        TechProject project = techProjectRepository.findById(projectId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy dự án Công nghệ ID: " + projectId));

        User actor = userRepository.findById(actorId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy tài khoản người thực hiện."));

        boolean isProjectLead = techProjectMemberRepository.findByProjectIdAndUserIdAndIsActiveTrue(projectId, actorId)
                .map(m -> m.getProjectRole() == ProjectRole.TECH_LEAD)
                .orElse(false);
        if (!isProjectLead) {
            throw AppException.forbidden("Chỉ Tech Lead đang phụ trách dự án này mới có quyền tạo nhóm thảo luận dự án.");
        }

        Optional<ChatGroup> existingOpt = chatGroupRepository.findByTechProjectId(projectId);
        boolean alreadyExisted = existingOpt.isPresent();
        ChatGroup group;
        if (alreadyExisted) {
            group = existingOpt.get();
        } else {
            String groupName = "[" + project.getProjectCode() + "] " + project.getProjectName();
            group = chatGroupRepository.save(ChatGroup.builder()
                    .name(groupName)
                    .type(ChatGroupType.PROJECT)
                    .techProjectId(projectId)
                    .build());
            log.info("[TechChat] Tech Lead {} đã khởi tạo nhóm thảo luận dự án '{}' (groupId={})",
                    actor.getHoTen(), groupName, group.getId());
        }

        // 1. Tự động thêm toàn bộ thành viên hiện tại của dự án
        List<TechProjectMember> activeMembers = techProjectMemberRepository.findByProjectIdAndIsActiveTrue(projectId);
        Set<Long> addedUserIds = new LinkedHashSet<>();
        int projectMembersAdded = 0;
        for (TechProjectMember pm : activeMembers) {
            if (pm.getUserId() == null) continue;
            User u = userRepository.findById(pm.getUserId()).orElse(null);
            if (u != null && Boolean.TRUE.equals(u.getActive())) {
                if (addUserToGroupIfNotExists(group.getId(), u.getId())) {
                    addedUserIds.add(u.getId());
                }
                projectMembersAdded++;
            }
        }

        // 2. Tự động thêm Giám đốc Công nghệ và Trưởng phòng Công nghệ để giám sát dự án
        List<User> techSupervisors = findActiveTechSupervisors();
        List<String> supervisorNames = new ArrayList<>();
        for (User sup : techSupervisors) {
            if (addUserToGroupIfNotExists(group.getId(), sup.getId())) {
                addedUserIds.add(sup.getId());
            }
            supervisorNames.add(sup.getHoTen());
        }

        // 3. Gửi thông báo tới các thành viên mới được thêm vào nhóm (trừ chính Tech Lead vừa bấm tạo)
        if (!addedUserIds.isEmpty()) {
            for (Long uid : addedUserIds) {
                if (uid.equals(actorId)) continue;
                User u = userRepository.findById(uid).orElse(null);
                if (u == null) continue;
                String chatLink = resolveChatPathForRole(u.getRole()) + "?groupId=" + group.getId();
                String roleNote = (u.getRole() == Role.GIAM_DOC_PHONG_BAN || u.getRole() == Role.TRUONG_PHONG)
                        ? " với vai trò giám sát dự án."
                        : " cùng đội ngũ dự án và Ban Quản lý Phòng Công nghệ.";
                sendChatNotificationSafe(
                        uid,
                        "TECH_PROJECT_CHAT_CREATED",
                        "Nhóm thảo luận dự án mới: " + group.getName(),
                        actor.getHoTen() + " (Tech Lead) đã tạo nhóm thảo luận cho dự án "
                                + project.getProjectName() + " và thêm bạn vào nhóm" + roleNote,
                        chatLink
                );
            }
        }

        broadcastProjectChatSync("PROJECT_CHAT_CREATED", projectId, group.getId());

        long totalMembers = chatGroupMemberRepository.countByGroupId(group.getId());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", group.getId());
        result.put("name", group.getName());
        result.put("type", group.getType().name());
        result.put("techProjectId", projectId);
        result.put("memberCount", totalMembers);
        result.put("alreadyExisted", alreadyExisted);
        result.put("projectMembersCount", projectMembersAdded);
        result.put("supervisorsCount", techSupervisors.size());
        result.put("supervisorNames", supervisorNames);
        return result;
    }

    /**
     * Tự động đồng bộ thêm thành viên mới vào nhóm thảo luận dự án (nếu dự án đã tạo nhóm chat).
     */
    @Transactional
    public void syncProjectMemberAdded(Long projectId, Long userId) {
        if (projectId == null || userId == null) return;
        chatGroupRepository.findByTechProjectId(projectId).ifPresent(group -> {
            if (addUserToGroupIfNotExists(group.getId(), userId)) {
                log.info("[TechChat] Tự động thêm user {} vào nhóm thảo luận dự án '{}' (groupId={})",
                        userId, group.getName(), group.getId());
                broadcastProjectChatSync("PROJECT_CHAT_MEMBER_ADDED", projectId, group.getId());
            }
        });
    }

    /**
     * Tự động gỡ thành viên khỏi nhóm thảo luận dự án khi rời dự án (giữ nguyên Giám đốc & Trưởng phòng Công nghệ giám sát).
     */
    @Transactional
    public void syncProjectMemberRemoved(Long projectId, Long userId) {
        if (projectId == null || userId == null) return;
        User user = userRepository.findById(userId).orElse(null);
        if (user != null && isTechSupervisor(user)) {
            return; // Luôn giữ Giám đốc & Trưởng phòng Công nghệ trong nhóm để giám sát
        }
        chatGroupRepository.findByTechProjectId(projectId).ifPresent(group -> {
            chatGroupMemberRepository.deleteByGroupIdAndUserId(group.getId(), userId);
            broadcastProjectChatSync("PROJECT_CHAT_MEMBER_REMOVED", projectId, group.getId());
        });
    }

    private List<User> findActiveTechSupervisors() {
        List<Long> techDeptIds = departmentRepository.findAll().stream()
                .filter(d -> TechAccess.isTechDepartmentName(d.getTenPhong()))
                .map(Department::getId)
                .toList();
        if (techDeptIds.isEmpty()) return List.of();
        List<User> result = new ArrayList<>();
        for (Long deptId : techDeptIds) {
            List<User> deptUsers = userRepository.findByDepartmentId(deptId);
            if (deptUsers == null) continue;
            for (User u : deptUsers) {
                if (Boolean.TRUE.equals(u.getActive())
                        && (u.getRole() == Role.GIAM_DOC_PHONG_BAN || u.getRole() == Role.TRUONG_PHONG)) {
                    result.add(u);
                }
            }
        }
        return result;
    }

    private boolean isTechSupervisor(User user) {
        if (user == null || user.getDepartmentId() == null) return false;
        if (user.getRole() != Role.GIAM_DOC_PHONG_BAN && user.getRole() != Role.TRUONG_PHONG) return false;
        return departmentRepository.findById(user.getDepartmentId())
                .map(d -> TechAccess.isTechDepartmentName(d.getTenPhong()))
                .orElse(false);
    }

    private String resolveChatPathForRole(Role role) {
        if (role == null) return "/employee/chat";
        return switch (role) {
            case ADMIN -> "/admin/chat";
            case CEO -> "/ceo/chat";
            case GIAM_DOC_PHONG_BAN -> "/director/chat";
            case TRUONG_PHONG -> "/manager/chat";
            default -> "/employee/chat";
        };
    }

    private void sendChatNotificationSafe(Long userId, String type, String title, String content, String link) {
        if (notificationService == null || userId == null) return;
        try {
            notificationService.createNotification(userId, type, title, content, "binh_thuong", link);
        } catch (Exception e) {
            log.warn("[TechChat] Không thể gửi thông báo tạo nhóm tới user {}: {}", userId, e.getMessage());
        }
    }

    private void broadcastProjectChatSync(String action, Long projectId, Long groupId) {
        if (notificationService == null) return;
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("domain", "TECH_CHAT");
            payload.put("action", action);
            payload.put("projectId", projectId != null ? projectId : 0L);
            payload.put("groupId", groupId != null ? groupId : 0L);
            notificationService.broadcastTopic("/topic/tech-updates", payload);
        } catch (Exception e) {
            log.warn("[TechChat] Không thể broadcast sync nhóm dự án: {}", e.getMessage());
        }
    }

    private boolean addUserToGroupIfNotExists(Long groupId, Long userId) {
        Optional<ChatGroupMember> existing = chatGroupMemberRepository.findByGroupIdAndUserId(groupId, userId);
        if (existing.isEmpty()) {
            ChatGroupMember member = ChatGroupMember.builder()
                    .groupId(groupId)
                    .userId(userId)
                    .build();
            chatGroupMemberRepository.save(member);
            return true;
        }
        return false;
    }
}

