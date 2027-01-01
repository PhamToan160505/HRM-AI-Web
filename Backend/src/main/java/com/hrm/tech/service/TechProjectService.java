package com.hrm.tech.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.entity.User;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.exception.AppException;
import com.hrm.notification.service.NotificationService;
import com.hrm.tech.dto.*;
import com.hrm.tech.entity.ProjectRole;
import com.hrm.tech.entity.ProjectStatus;
import com.hrm.tech.entity.ProjectType;
import com.hrm.tech.entity.TechProject;
import com.hrm.tech.entity.TechProjectMember;
import com.hrm.tech.entity.TechProjectMilestone;
import com.hrm.tech.entity.WorklogApprovalStatus;
import com.hrm.tech.repository.TechProjectMemberRepository;
import com.hrm.tech.repository.TechProjectMilestoneRepository;
import com.hrm.tech.repository.TechProjectRepository;
import com.hrm.tech.repository.TechWorklogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class TechProjectService {

    private final TechProjectRepository projectRepository;
    private final TechProjectMemberRepository memberRepository;
    private final TechProjectMilestoneRepository milestoneRepository;
    private final TechWorklogRepository worklogRepository;
    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final ObjectMapper objectMapper;
    private final NotificationService notificationService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.hrm.chat.repository.ChatGroupRepository chatGroupRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.hrm.chat.service.ChatGroupService chatGroupService;

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static final Comparator<TechProject> PROJECT_PRIORITY_COMPARATOR = Comparator
            .comparingInt((TechProject p) -> statusSortRank(p.getStatus()))
            .thenComparing(TechProject::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(TechProject::getId, Comparator.nullsLast(Comparator.reverseOrder()));

    private static int statusSortRank(ProjectStatus status) {
        if (status == null) return 99;
        return switch (status) {
            case IN_PROGRESS -> 0;
            case PLANNING -> 1;
            case MAINTENANCE -> 2;
            case PAUSED -> 3;
            case COMPLETED -> 4;
        };
    }

    @Transactional(readOnly = true)
    public List<TechProjectResponse> getAllProjects(ProjectStatus status, String keyword) {
        List<TechProject> projects = new ArrayList<>(projectRepository.searchProjects(status, keyword));
        projects.sort(PROJECT_PRIORITY_COMPARATOR);
        return projects.stream().map(this::mapToProjectResponse).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public TechPageResponse<TechProjectResponse> getProjectsPaginated(
            ProjectStatus status,
            ProjectType projectType,
            String keyword,
            int page,
            int size
    ) {
        String kw = keyword != null ? keyword.trim().toLowerCase() : "";
        List<TechProjectResponse> all = getAllProjects(status, null);
        List<TechProjectResponse> filtered = all.stream().filter(p -> {
            if (projectType != null && p.getProjectType() != projectType) {
                return false;
            }
            if (kw.isEmpty()) {
                return true;
            }
            boolean matchName = p.getProjectName() != null && p.getProjectName().toLowerCase().contains(kw);
            boolean matchCode = p.getProjectCode() != null && p.getProjectCode().toLowerCase().contains(kw);
            boolean matchLead = p.getTechLeadName() != null && p.getTechLeadName().toLowerCase().contains(kw);
            boolean matchTech = p.getTechStack() != null
                    && p.getTechStack().stream().anyMatch(t -> t != null && t.toLowerCase().contains(kw));
            return matchName || matchCode || matchLead || matchTech;
        }).collect(Collectors.toList());
        return TechPageResponse.of(filtered, page, size);
    }

    @Transactional(readOnly = true)
    public TechPageResponse<TechBenchUserResponse> getBenchEngineersPaginated(
            Long departmentId,
            String capacityFilter,
            String keyword,
            int page,
            int size
    ) {
        String filter = capacityFilter != null ? capacityFilter.trim().toLowerCase() : "";
        String kw = keyword != null ? keyword.trim().toLowerCase() : "";
        List<TechBenchUserResponse> all = getBenchEngineers(departmentId);
        List<TechBenchUserResponse> filtered = all.stream().filter(u -> {
            int alloc = u.getTotalAllocation() != null ? u.getTotalAllocation() : 0;
            int avail = u.getAvailableCapacity() != null ? u.getAvailableCapacity() : 0;
            boolean overloaded = alloc > 100 || Boolean.TRUE.equals(u.getIsOverloaded());
            if ("bench".equals(filter) && avail <= 0) return false;
            if ("full".equals(filter) && alloc != 100) return false;
            if ("overloaded".equals(filter) && !overloaded) return false;
            if (kw.isEmpty()) return true;
            boolean matchName = u.getHoTen() != null && u.getHoTen().toLowerCase().contains(kw);
            boolean matchEmail = u.getEmail() != null && u.getEmail().toLowerCase().contains(kw);
            boolean matchRole = u.getChucVu() != null && u.getChucVu().toLowerCase().contains(kw);
            boolean matchCode = u.getMaNhanVien() != null && u.getMaNhanVien().toLowerCase().contains(kw);
            boolean matchProj = u.getActiveProjectNames() != null
                    && u.getActiveProjectNames().stream().anyMatch(p -> p != null && p.toLowerCase().contains(kw));
            return matchName || matchEmail || matchRole || matchCode || matchProj;
        }).collect(Collectors.toList());
        return TechPageResponse.of(filtered, page, size);
    }

    @Transactional(readOnly = true)
    public TechProjectResponse getProjectById(Long id) {
        TechProject project = projectRepository.findById(id)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy dự án với ID: " + id));
        return mapToProjectResponse(project);
    }

    @Transactional
    public TechProjectResponse createProject(CreateProjectRequest req, Long currentUserId) {
        String code = req.getProjectCode();
        if (code == null || code.trim().isEmpty()) {
            code = "PRJ-" + System.currentTimeMillis() % 1000000;
        } else {
            code = code.trim().toUpperCase();
            if (projectRepository.existsByProjectCode(code)) {
                throw AppException.conflict("Mã dự án '" + code + "' đã tồn tại! Không cho phép tạo trùng.");
            }
        }

        LocalDate today = LocalDate.now();
        LocalDate startDate = req.getStartDate() != null ? req.getStartDate() : today;

        if (startDate.isBefore(today)) {
            throw AppException.badRequest("Ngày bắt đầu không được chọn ngày trong quá khứ (phải từ ngày " + today.format(DATE_FMT) + " trở đi)!");
        }

        if (req.getEndDate() == null) {
            throw AppException.badRequest("Vui lòng chọn ngày kết thúc dự kiến!");
        }

        if (req.getEndDate().isBefore(today)) {
            throw AppException.badRequest("Ngày kết thúc không được chọn ngày trong quá khứ (phải từ ngày " + today.format(DATE_FMT) + " trở đi)!");
        }

        LocalDate minEndDate = startDate.plusDays(1);
        if (req.getEndDate().isBefore(minEndDate)) {
            throw AppException.badRequest("Ngày kết thúc dự kiến phải sau ngày bắt đầu ít nhất 24 giờ (phải từ ngày " + minEndDate.format(DATE_FMT) + " trở đi)!");
        }

        String techStackJson = serializeTechStack(req.getTechStack());

        TechProject project = TechProject.builder()
                .projectCode(code)
                .projectName(req.getProjectName())
                .projectType(req.getProjectType())
                .status(req.getStatus() != null ? req.getStatus() : ProjectStatus.PLANNING)
                .techStack(techStackJson)
                .startDate(startDate)
                .endDate(req.getEndDate())
                .gitRepoUrl(req.getGitRepoUrl())
                .jiraUrl(req.getJiraUrl())
                .figmaUrl(req.getFigmaUrl())
                .description(req.getDescription())
                .createdBy(currentUserId)
                .build();

        TechProject saved = projectRepository.save(project);
        broadcastProjectSync("CREATED", saved.getId());
        log.info("[Tech] Tạo dự án mới thành công: {} ({}) bởi user {}", saved.getProjectName(), saved.getProjectCode(), currentUserId);
        return mapToProjectResponse(saved);
    }

    @Transactional
    public TechProjectResponse updateProject(Long id, UpdateProjectRequest req) {
        TechProject project = projectRepository.findById(id)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy dự án với ID: " + id));

        if (req.getProjectCode() != null && !req.getProjectCode().trim().equalsIgnoreCase(project.getProjectCode())) {
            String newCode = req.getProjectCode().trim().toUpperCase();
            if (projectRepository.existsByProjectCode(newCode)) {
                throw AppException.conflict("Mã dự án '" + newCode + "' đã tồn tại! Không cho phép tạo trùng.");
            }
            project.setProjectCode(newCode);
        }

        project.setProjectName(req.getProjectName());
        if (req.getProjectType() != null) project.setProjectType(req.getProjectType());

        ProjectStatus oldStatus = project.getStatus();
        if (req.getStatus() != null) {
            project.setStatus(req.getStatus());
            // Nếu dự án chuyển sang COMPLETED, giải phóng tất cả thành viên về Bench
            if (req.getStatus() == ProjectStatus.COMPLETED && oldStatus != ProjectStatus.COMPLETED) {
                List<TechProjectMember> activeMembers = memberRepository.findByProjectIdAndIsActiveTrue(project.getId());
                LocalDate now = LocalDate.now();
                for (TechProjectMember m : activeMembers) {
                    m.setIsActive(false);
                    if (m.getLeftAt() == null) {
                        m.setLeftAt(now);
                    }
                }
                memberRepository.saveAll(activeMembers);
                log.info("[Tech] Dự án {} đã hoàn thành. Đã giải phóng {} nhân sự về Bench", project.getProjectCode(), activeMembers.size());
            }
        }

        if (req.getTechStack() != null) {
            project.setTechStack(serializeTechStack(req.getTechStack()));
        }
        // Quy tắc khi sửa: Ngày bắt đầu KHÔNG được phép thay đổi (giữ nguyên project.getStartDate())
        // Ngày kết thúc không được chọn ngày trong quá khứ và phải sau ngày bắt đầu ít nhất 24 giờ
        if (req.getEndDate() != null) {
            LocalDate today = LocalDate.now();
            if (req.getEndDate().isBefore(today)) {
                throw AppException.badRequest("Ngày kết thúc không được chọn ngày trong quá khứ (phải từ ngày " + today.format(DATE_FMT) + " trở đi)!");
            }
            if (project.getStartDate() != null) {
                LocalDate minEndDate = project.getStartDate().plusDays(1);
                if (req.getEndDate().isBefore(minEndDate)) {
                    throw AppException.badRequest("Ngày kết thúc dự kiến phải sau ngày bắt đầu ít nhất 24 giờ (phải từ ngày " + minEndDate.format(DATE_FMT) + " trở đi)!");
                }
            }
            project.setEndDate(req.getEndDate());
        }
        project.setGitRepoUrl(req.getGitRepoUrl());
        project.setJiraUrl(req.getJiraUrl());
        project.setFigmaUrl(req.getFigmaUrl());
        project.setDescription(req.getDescription());

        TechProject updated = projectRepository.save(project);
        broadcastProjectSync("UPDATED", updated.getId());
        return mapToProjectResponse(updated);
    }

    @Transactional
    public void deleteProject(Long id) {
        TechProject project = projectRepository.findById(id)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy dự án với ID: " + id));
        projectRepository.delete(project);
        broadcastProjectSync("DELETED", id);
        log.info("[Tech] Đã xóa dự án ID: {}", id);
    }

    @Transactional
    public TechProjectMemberResponse addMember(Long projectId, AddProjectMemberRequest req) {
        TechProject project = projectRepository.findById(projectId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy dự án với ID: " + projectId));

        User user = userRepository.findById(req.getUserId())
                .orElseThrow(() -> AppException.notFound("Không tìm thấy nhân viên ID: " + req.getUserId()));

        Optional<TechProjectMember> existingActive = memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(projectId, req.getUserId());
        if (existingActive.isPresent()) {
            throw AppException.conflict("Nhân viên " + user.getHoTen() + " đã là thành viên đang hoạt động trong dự án này!");
        }

        Integer currentTotal = memberRepository.getTotalActiveAllocationByUserId(req.getUserId());
        int newTotal = currentTotal + req.getAllocationPercent();
        if (newTotal > 100) {
            log.warn("[Tech] Cảnh báo: Gán nhân viên {} vào dự án {} khiến tổng tải đạt {}% (Quá tải)",
                    user.getHoTen(), project.getProjectCode(), newTotal);
        }

        TechProjectMember member = TechProjectMember.builder()
                .project(project)
                .userId(req.getUserId())
                .projectRole(req.getProjectRole())
                .allocationPercent(req.getAllocationPercent())
                .joinedAt(req.getJoinedAt() != null ? req.getJoinedAt() : LocalDate.now())
                .isActive(true)
                .build();

        TechProjectMember saved = memberRepository.save(member);
        sendTechNotification(
                req.getUserId(),
                "TECH_PROJECT_ASSIGNED",
                "Bạn vừa được phân bổ vào dự án mới",
                "Bạn được gán vào dự án [" + project.getProjectCode() + "] " + project.getProjectName()
                        + " với vai trò " + req.getProjectRole() + " (" + req.getAllocationPercent() + "% tải).",
                "/employee/my-projects?tab=projects&projectId=" + project.getId()
        );
        broadcastProjectSync("MEMBER_ADDED", project.getId());
        if (chatGroupService != null) {
            chatGroupService.syncProjectMemberAdded(project.getId(), req.getUserId());
        }
        return mapToMemberResponse(saved, user, newTotal);
    }

    @Transactional
    public TechProjectMemberResponse updateMember(Long projectId, Long memberId, UpdateProjectMemberRequest req) {
        TechProjectMember member = memberRepository.findById(memberId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy bản ghi thành viên với ID: " + memberId));

        if (!member.getProject().getId().equals(projectId)) {
            throw AppException.badRequest("Thành viên không thuộc dự án này");
        }

        Boolean wasActive = member.getIsActive();
        Integer oldPercent = member.getAllocationPercent();
        ProjectRole oldRole = member.getProjectRole();

        if (req.getProjectRole() != null) {
            member.setProjectRole(req.getProjectRole());
        }
        if (req.getAllocationPercent() != null) {
            member.setAllocationPercent(req.getAllocationPercent());
        }
        if (req.getIsActive() != null) {
            member.setIsActive(req.getIsActive());
            if (!req.getIsActive() && member.getLeftAt() == null) {
                member.setLeftAt(LocalDate.now());
            }
        }

        TechProjectMember updated = memberRepository.save(member);
        TechProject project = updated.getProject();
        if (Boolean.TRUE.equals(wasActive) && Boolean.FALSE.equals(updated.getIsActive())) {
            sendTechNotification(
                    updated.getUserId(),
                    "TECH_PROJECT_REMOVED",
                    "Điều chuyển nhân sự khỏi dự án",
                    "Bạn đã kết thúc tham gia dự án [" + project.getProjectCode() + "] " + project.getProjectName()
                            + ". Công suất cá nhân đã được hoàn trả về ghế chờ.",
                    "/employee/my-projects?tab=projects"
            );
            if (chatGroupService != null) {
                chatGroupService.syncProjectMemberRemoved(project.getId(), updated.getUserId());
            }
        } else if (!Objects.equals(oldPercent, updated.getAllocationPercent()) || !Objects.equals(oldRole, updated.getProjectRole())) {
            sendTechNotification(
                    updated.getUserId(),
                    "TECH_PROJECT_UPDATED",
                    "Cập nhật phân bổ công suất dự án",
                    "Phân bổ của bạn tại dự án [" + project.getProjectCode() + "] " + project.getProjectName()
                            + " đã điều chỉnh thành " + updated.getProjectRole() + " (" + updated.getAllocationPercent() + "% tải).",
                    "/employee/my-projects?tab=projects&projectId=" + project.getId()
            );
        }
        broadcastProjectSync("MEMBER_UPDATED", project.getId());

        User user = userRepository.findById(updated.getUserId()).orElse(null);
        Integer totalAllocation = memberRepository.getTotalActiveAllocationByUserId(updated.getUserId());
        return mapToMemberResponse(updated, user, totalAllocation);
    }

    @Transactional
    public void removeMember(Long projectId, Long memberId) {
        TechProjectMember member = memberRepository.findById(memberId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy bản ghi thành viên với ID: " + memberId));

        if (!member.getProject().getId().equals(projectId)) {
            throw AppException.badRequest("Thành viên không thuộc dự án này");
        }

        member.setIsActive(false);
        member.setLeftAt(LocalDate.now());
        memberRepository.save(member);
        TechProject project = member.getProject();
        sendTechNotification(
                member.getUserId(),
                "TECH_PROJECT_REMOVED",
                "Kết thúc phân bổ dự án công nghệ",
                "Bạn đã được rút khỏi dự án [" + project.getProjectCode() + "] " + project.getProjectName()
                        + ". Tải công việc đã được cập nhật.",
                "/employee/my-projects?tab=projects"
        );
        broadcastProjectSync("MEMBER_REMOVED", project.getId());
        if (chatGroupService != null) {
            chatGroupService.syncProjectMemberRemoved(project.getId(), member.getUserId());
        }
        log.info("[Tech] Đã cho nhân sự ID {} rời khỏi dự án {}", member.getUserId(), projectId);
    }

    @Transactional(readOnly = true)
    public List<TechProjectResponse> getMyProjects(Long currentUserId) {
        List<TechProject> projects = new ArrayList<>(projectRepository.findProjectsByMemberUserId(currentUserId));
        projects.sort(PROJECT_PRIORITY_COMPARATOR);
        return projects.stream().map(this::mapToProjectResponse).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<TechBenchUserResponse> getBenchEngineers(Long departmentId) {
        List<User> candidates;
        if (departmentId != null) {
            candidates = userRepository.findByDepartmentId(departmentId);
        } else {
            // Lấy theo phòng Kỹ thuật hoặc tất cả user
            Optional<Department> techDept = departmentRepository.findByTenPhong("Kỹ thuật");
            if (techDept.isEmpty()) {
                techDept = departmentRepository.findByTenPhong("Công nghệ");
            }
            if (techDept.isPresent()) {
                candidates = userRepository.findByDepartmentId(techDept.get().getId());
            } else {
                candidates = userRepository.findAll();
            }
        }

        List<TechBenchUserResponse> benchList = new ArrayList<>();
        for (User user : candidates) {
            if (Boolean.FALSE.equals(user.getActive())) continue;
            // Chỉ quản lý ghế chờ (Bench) và điều phối dự án cho kỹ sư thực thi (NHAN_VIEN), loại trừ cấp quản lý (GIAM_DOC, TRUONG_PHONG, CEO, ADMIN)
            if (user.getRole() != Role.NHAN_VIEN) continue;

            List<TechProjectMember> activeMemberships = memberRepository.findActiveMembershipsWithProject(user.getId());
            int totalAlloc = activeMemberships.stream().mapToInt(TechProjectMember::getAllocationPercent).sum();
            List<String> projectNames = activeMemberships.stream()
                    .map(m -> m.getProject().getProjectName() + " (" + m.getAllocationPercent() + "%)")
                    .collect(Collectors.toList());

            Department dept = user.getDepartmentId() != null ? departmentRepository.findById(user.getDepartmentId()).orElse(null) : null;

            benchList.add(TechBenchUserResponse.builder()
                    .userId(user.getId())
                    .hoTen(user.getHoTen())
                    .email(user.getEmail())
                    .maNhanVien(user.getMaNhanVien())
                    .chucVu(user.getChucVu())
                    .avatarUrl(user.getAvatarUrl())
                    .departmentName(dept != null ? dept.getTenPhong() : "Chưa phân phòng")
                    .totalAllocation(totalAlloc)
                    .availableCapacity(Math.max(0, 100 - totalAlloc))
                    .activeProjectsCount(activeMemberships.size())
                    .isOverloaded(totalAlloc > 100)
                    .activeProjectNames(projectNames)
                    .build());
        }

        // Sắp xếp: Ưu tiên ai rảnh nhiều nhất (% available cao nhất) lên đầu
        benchList.sort((a, b) -> b.getAvailableCapacity().compareTo(a.getAvailableCapacity()));
        return benchList;
    }

    @Transactional(readOnly = true)
    public List<TechBenchUserResponse> getDepartmentEngineers(Long departmentId) {
        return getBenchEngineers(departmentId);
    }

    // ── Helper Mappers ──────────────────────────────────────────────────────────

    private TechProjectResponse mapToProjectResponse(TechProject project) {
        List<TechProjectMember> members = memberRepository.findByProjectId(project.getId());
        List<TechProjectMemberResponse> memberResponses = new ArrayList<>();
        String techLeadName = null;
        int totalAlloc = 0;

        for (TechProjectMember m : members) {
            User u = userRepository.findById(m.getUserId()).orElse(null);
            Integer currentTotal = memberRepository.getTotalActiveAllocationByUserId(m.getUserId());
            TechProjectMemberResponse mr = mapToMemberResponse(m, u, currentTotal);
            memberResponses.add(mr);

            if (Boolean.TRUE.equals(m.getIsActive())) {
                totalAlloc += m.getAllocationPercent();
                if (m.getProjectRole() == ProjectRole.TECH_LEAD && techLeadName == null && u != null) {
                    techLeadName = u.getHoTen();
                }
            }
        }

        String createdByName = null;
        if (project.getCreatedBy() != null) {
            createdByName = userRepository.findById(project.getCreatedBy()).map(User::getHoTen).orElse(null);
        }

        List<String> stackList = deserializeTechStack(project.getTechStack());

        List<TechProjectMilestone> milestones = milestoneRepository != null
                ? milestoneRepository.findByProjectIdOrderByDueDateAscIdAsc(project.getId())
                : Collections.emptyList();
        LocalDate today = LocalDate.now();
        Integer actualProgressPercent = computeProjectProgressModelB(project.getId(), milestones);
        int milestonesCount = milestones.size();
        int completedMilestonesCount = (int) milestones.stream()
                .filter(m -> m.getStatus() == com.hrm.tech.entity.MilestoneStatus.COMPLETED)
                .count();
        int overdueMilestonesCount = (int) milestones.stream()
                .filter(m -> TechMilestoneService.isMilestoneOverdue(m, today))
                .count();
        int dueSoonMilestonesCount = (int) milestones.stream()
                .filter(m -> TechMilestoneService.isMilestoneDueSoon(m, today))
                .count();

        double approvedHours = 0.0;
        double pendingHours = 0.0;
        if (worklogRepository != null) {
            BigDecimal appBd = worklogRepository.sumHoursByProjectIdAndStatus(project.getId(), WorklogApprovalStatus.APPROVED);
            BigDecimal penBd = worklogRepository.sumHoursByProjectIdAndStatus(project.getId(), WorklogApprovalStatus.PENDING);
            approvedHours = appBd != null ? Math.round(appBd.doubleValue() * 100.0) / 100.0 : 0.0;
            pendingHours = penBd != null ? Math.round(penBd.doubleValue() * 100.0) / 100.0 : 0.0;
        }

        Long chatGroupId = (chatGroupRepository != null && project.getId() != null)
                ? chatGroupRepository.findByTechProjectId(project.getId()).map(com.hrm.chat.entity.ChatGroup::getId).orElse(null)
                : null;

        return TechProjectResponse.builder()
                .id(project.getId())
                .projectCode(project.getProjectCode())
                .projectName(project.getProjectName())
                .projectType(project.getProjectType())
                .status(project.getStatus())
                .techStack(stackList)
                .startDate(project.getStartDate())
                .endDate(project.getEndDate())
                .gitRepoUrl(project.getGitRepoUrl())
                .jiraUrl(project.getJiraUrl())
                .figmaUrl(project.getFigmaUrl())
                .description(project.getDescription())
                .budgetAmount(project.getBudgetAmount())
                .salesContractId(project.getSalesContractId())
                .salesHandoverId(project.getSalesHandoverId())
                .clientName(project.getClientName())
                .contractValue(project.getContractValue())
                .estimatedEffortDays(project.getEstimatedEffortDays())
                .createdBy(project.getCreatedBy())
                .createdByName(createdByName)
                .createdAt(project.getCreatedAt())
                .updatedAt(project.getUpdatedAt())
                .members(memberResponses)
                .techLeadName(techLeadName != null ? techLeadName : "Chưa chỉ định")
                .totalMembersCount((int) memberResponses.stream().filter(m -> Boolean.TRUE.equals(m.getIsActive())).count())
                .totalAllocationSum(totalAlloc)
                .actualProgressPercent(actualProgressPercent)
                .milestonesCount(milestonesCount)
                .completedMilestonesCount(completedMilestonesCount)
                .overdueMilestonesCount(overdueMilestonesCount)
                .dueSoonMilestonesCount(dueSoonMilestonesCount)
                .totalApprovedHours(approvedHours)
                .totalPendingHours(pendingHours)
                .chatGroupId(chatGroupId)
                .build();
    }

    /**
     * Mô hình B: nếu dự án có Sprint (tech_project_sprints), tính tiến độ từng Sprint (<= 100%)
     * rồi cộng trọng số theo planned_effort_days của từng Sprint. Dự án cũ không có Sprint giữ công thức cũ.
     */
    private Integer computeProjectProgressModelB(Long projectId, List<TechProjectMilestone> milestones) {
        if (jdbcTemplate != null && projectId != null) {
            try {
                List<Map<String, Object>> sprints = jdbcTemplate.queryForList(
                        "SELECT id, planned_effort_days, status FROM tech_project_sprints WHERE project_id = ? ORDER BY sprint_number ASC",
                        projectId);
                if (!sprints.isEmpty()) {
                    Map<Long, List<TechProjectMilestone>> bySprint = milestones.stream()
                            .filter(m -> m.getSprintId() != null)
                            .collect(Collectors.groupingBy(TechProjectMilestone::getSprintId));
                    double weightedSum = 0.0;
                    double totalEffort = 0.0;
                    for (Map<String, Object> sp : sprints) {
                        Long sid = sp.get("id") instanceof Number n ? n.longValue() : null;
                        double effort = sp.get("planned_effort_days") instanceof Number n ? n.doubleValue() : 10.0;
                        if (effort <= 0) effort = 1.0;
                        String st = String.valueOf(sp.get("status"));
                        List<TechProjectMilestone> spMs = sid != null ? bySprint.getOrDefault(sid, List.of()) : List.of();
                        double spProgress;
                        if ("CLIENT_ACCEPTED".equals(st)) {
                            spProgress = 100.0;
                        } else if (!spMs.isEmpty()) {
                            Integer p = TechMilestoneService.calculateActualProgressPercent(spMs);
                            spProgress = p != null ? p : 0.0;
                        } else {
                            spProgress = 0.0;
                        }
                        weightedSum += spProgress * effort;
                        totalEffort += effort;
                    }
                    if (totalEffort > 0) {
                        return (int) Math.round(weightedSum / totalEffort);
                    }
                }
            } catch (Exception ignored) {
                // Bảng tech_project_sprints chưa tồn tại ở môi trường test cũ -> dùng công thức gốc
            }
        }
        return TechMilestoneService.calculateActualProgressPercent(milestones);
    }

    private void sendTechNotification(Long userId, String type, String title, String content, String link) {
        if (notificationService == null || userId == null) return;
        try {
            notificationService.createNotification(userId, type, title, content, "binh_thuong", link);
        } catch (Exception e) {
            log.warn("[Tech] Không thể gửi thông báo tới user {}: {}", userId, e.getMessage());
        }
    }

    private void broadcastProjectSync(String action, Long projectId) {
        if (notificationService == null) return;
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("domain", "TECH_PROJECT");
            payload.put("action", action);
            payload.put("projectId", projectId != null ? projectId : 0L);
            notificationService.broadcastTopic("/topic/tech-updates", payload);
        } catch (Exception e) {
            log.warn("[Tech] Không thể broadcast sync project: {}", e.getMessage());
        }
    }

    private TechProjectMemberResponse mapToMemberResponse(TechProjectMember member, User user, Integer totalAllocation) {
        int alloc = totalAllocation != null ? totalAllocation : member.getAllocationPercent();
        return TechProjectMemberResponse.builder()
                .id(member.getId())
                .projectId(member.getProject().getId())
                .userId(member.getUserId())
                .userName(user != null ? user.getHoTen() : "N/A")
                .userEmail(user != null ? user.getEmail() : "N/A")
                .userMaNhanVien(user != null ? user.getMaNhanVien() : "N/A")
                .userAvatarUrl(user != null ? user.getAvatarUrl() : null)
                .userChucVu(user != null ? user.getChucVu() : null)
                .projectRole(member.getProjectRole())
                .allocationPercent(member.getAllocationPercent())
                .joinedAt(member.getJoinedAt())
                .leftAt(member.getLeftAt())
                .isActive(member.getIsActive())
                .totalCurrentAllocation(alloc)
                .isOverloaded(alloc > 100)
                .build();
    }

    private String serializeTechStack(List<String> stack) {
        if (stack == null || stack.isEmpty()) return "[]";
        try {
            return objectMapper.writeValueAsString(stack);
        } catch (Exception e) {
            log.warn("Không thể serialize techStack: {}", e.getMessage());
            return "[]";
        }
    }

    private List<String> deserializeTechStack(String json) {
        if (json == null || json.trim().isEmpty() || json.equals("[]")) return new ArrayList<>();
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            log.warn("Không thể deserialize techStack: {}", e.getMessage());
            return Collections.singletonList(json);
        }
    }
}

