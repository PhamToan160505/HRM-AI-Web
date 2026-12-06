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
import com.hrm.tech.dto.AddProjectMemberRequest;
import com.hrm.tech.dto.TechStaffingRequestDtos.*;
import com.hrm.tech.dto.UserSkillResponse;
import com.hrm.tech.entity.*;
import com.hrm.tech.repository.*;
import com.hrm.tech.security.TechAccess;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class TechStaffingRequestService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private static final Map<ProficiencyLevel, Integer> LEVEL_WEIGHTS = Map.of(
            ProficiencyLevel.FRESHER, 1,
            ProficiencyLevel.JUNIOR, 2,
            ProficiencyLevel.MIDDLE, 3,
            ProficiencyLevel.SENIOR, 4,
            ProficiencyLevel.EXPERT, 5
    );

    private static final Map<ProjectRole, String> ROLE_LABELS_VI = Map.of(
            ProjectRole.TECH_LEAD, "Tech Lead",
            ProjectRole.BACKEND_DEV, "Lập trình viên Backend",
            ProjectRole.FRONTEND_DEV, "Lập trình viên Frontend",
            ProjectRole.FULLSTACK_DEV, "Lập trình viên Fullstack",
            ProjectRole.MOBILE_DEV, "Lập trình viên Mobile",
            ProjectRole.QA_TESTER, "Kỹ sư QA / Tester",
            ProjectRole.DEVOPS, "Kỹ sư DevOps / Cloud",
            ProjectRole.UI_UX_DESIGNER, "Thiết kế UI/UX"
    );

    private final TechProjectStaffingRequestRepository staffingRequestRepository;
    private final TechProjectRepository projectRepository;
    private final TechProjectMemberRepository memberRepository;
    private final TechSkillRepository skillRepository;
    private final UserTechSkillRepository userSkillRepository;
    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final TechProjectService techProjectService;
    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    // ─── 1. TECH LEAD TẠO YÊU CẦU XIN CẤP NHÂN SỰ ───────────────────────────

    @Transactional
    public TechStaffingRequestResponse createRequest(Long projectId, CreateStaffingRequestDto req, Long actorId) {
        TechProject project = projectRepository.findById(projectId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy dự án với ID: " + projectId));

        if (project.getStatus() == ProjectStatus.COMPLETED) {
            throw AppException.conflict("Dự án đã hoàn thành — không thể gửi yêu cầu xin cấp nhân sự mới.");
        }

        User requester = userRepository.findById(actorId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy tài khoản người yêu cầu."));

        // Xác nhận đúng là Tech Lead đang active của dự án này (bảo vệ tầng Service)
        boolean isProjectLead = memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(projectId, actorId)
                .map(m -> m.getProjectRole() == ProjectRole.TECH_LEAD)
                .orElse(false);
        if (!isProjectLead) {
            throw AppException.forbidden("Chỉ Tech Lead đang phụ trách dự án này mới có quyền gửi yêu cầu xin cấp nhân sự.");
        }

        if (req == null || req.getRequestedRole() == null) {
            throw AppException.badRequest("Vui lòng chọn vai trò nhân sự cần bổ sung.");
        }
        String cleanReason = req.getReason() != null ? req.getReason().trim() : "";
        if (cleanReason.length() < 5) {
            throw AppException.badRequest("Vui lòng nhập lý do cần bổ sung nhân sự (tối thiểu 5 ký tự).");
        }

        int qty = req.getQuantity() != null ? Math.max(1, Math.min(5, req.getQuantity())) : 1;
        int alloc = req.getAllocationPercent() != null ? Math.max(10, Math.min(100, req.getAllocationPercent())) : 50;
        String urgency = normalizeUrgency(req.getUrgency());

        // Validate "Ngày cần nhận việc" (nếu có nhập): không được ở quá khứ, không vượt quá ngày kết thúc dự án (khi dự án còn hạn) và tối đa +1 năm
        if (req.getNeededByDate() != null) {
            LocalDate today = LocalDate.now(VN_ZONE);
            LocalDate needed = req.getNeededByDate();
            if (needed.isBefore(today)) {
                throw AppException.badRequest("Ngày cần nhận việc không được nằm trong quá khứ (phải từ hôm nay "
                        + formatDateVn(today) + " trở đi).");
            }
            if (project.getEndDate() != null && !project.getEndDate().isBefore(today) && needed.isAfter(project.getEndDate())) {
                throw AppException.badRequest("Ngày cần nhận việc (" + formatDateVn(needed)
                        + ") không được muộn hơn ngày kết thúc dự kiến của dự án (" + formatDateVn(project.getEndDate()) + ").");
            }
            LocalDate maxHorizon = today.plusYears(1);
            if (needed.isAfter(maxHorizon)) {
                throw AppException.badRequest("Ngày cần nhận việc không được vượt quá 1 năm kể từ hôm nay ("
                        + formatDateVn(maxHorizon) + ").");
            }
        }

        List<Long> validSkillIds = List.of();
        if (req.getRequiredSkillIds() != null && !req.getRequiredSkillIds().isEmpty()) {
            Set<Long> distinctIds = new LinkedHashSet<>();
            for (Long sid : req.getRequiredSkillIds()) {
                if (sid != null) distinctIds.add(sid);
            }
            if (!distinctIds.isEmpty()) {
                List<TechSkill> existingSkills = skillRepository.findAllById(distinctIds);
                validSkillIds = existingSkills.stream().map(TechSkill::getId).toList();
            }
        }

        String code = generateRequestCode();
        TechProjectStaffingRequest entity = TechProjectStaffingRequest.builder()
                .requestCode(code)
                .project(project)
                .requesterId(actorId)
                .requestedRole(req.getRequestedRole())
                .quantity(qty)
                .allocationPercent(alloc)
                .minProficiencyLevel(req.getMinProficiencyLevel())
                .requiredSkillIdsJson(writeJson(validSkillIds))
                .urgency(urgency)
                .neededByDate(req.getNeededByDate())
                .reason(cleanReason)
                .status(TechStaffingRequestStatus.PENDING)
                .build();

        TechProjectStaffingRequest saved = staffingRequestRepository.save(entity);
        log.info("[TechStaffing] Tech Lead {} tạo phiếu {} xin {} {} ({}% tải) cho dự án {}",
                requester.getHoTen(), saved.getRequestCode(), qty, req.getRequestedRole(), alloc, project.getProjectCode());

        // Gửi thông báo Realtime tới tất cả Trưởng phòng Công nghệ & Giám đốc Công nghệ
        String roleVi = ROLE_LABELS_VI.getOrDefault(req.getRequestedRole(), req.getRequestedRole().name());
        String notifTitle = "Yêu cầu xin cấp nhân sự: [" + project.getProjectCode() + "] " + roleVi;
        String notifContent = requester.getHoTen() + " (Tech Lead) xin bổ sung " + qty + " " + roleVi
                + " (" + alloc + "% tải) cho dự án " + project.getProjectName()
                + ". Hệ thống đã sẵn sàng danh sách kỹ sư gợi ý phù hợp.";
        String priority = "CRITICAL".equals(urgency) ? "khan_cap" : "HIGH".equals(urgency) ? "cao" : "binh_thuong";

        for (User manager : findTechManagersAndDirectors()) {
            String link = manager.getRole() == Role.GIAM_DOC_PHONG_BAN
                    ? "/director/tech-projects?staffingRequestId=" + saved.getId()
                    : "/manager/tech-projects?staffingRequestId=" + saved.getId();
            sendNotificationSafe(manager.getId(), "TECH_STAFFING_REQUEST_CREATED", notifTitle, notifContent, priority, link);
        }

        broadcastStaffingSync("STAFFING_REQUEST_CREATED", project.getId(), saved.getId(), actorId);
        return mapToResponse(saved);
    }

    // ─── 2. TRA CỨU YÊU CẦU ─────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<TechStaffingRequestResponse> getRequestsForProject(Long projectId) {
        projectRepository.findById(projectId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy dự án với ID: " + projectId));
        return staffingRequestRepository.findByProjectIdOrderByCreatedAtDesc(projectId)
                .stream()
                .map(this::mapToResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TechStaffingRequestResponse> getAllRequests(TechStaffingRequestStatus status) {
        List<TechProjectStaffingRequest> rows = status != null
                ? staffingRequestRepository.findByStatusOrderByCreatedAtDesc(status)
                : staffingRequestRepository.findAllByOrderByCreatedAtDesc();
        return rows.stream().map(this::mapToResponse).toList();
    }

    @Transactional(readOnly = true)
    public long getPendingCount() {
        return staffingRequestRepository.countByStatus(TechStaffingRequestStatus.PENDING);
    }

    // ─── 3. HỆ THỐNG TỰ ĐỘNG GỢI Ý KỸ SƯ PHÙ HỢP ────────────────────────────

    @Transactional(readOnly = true)
    public List<SuggestedEngineerDto> suggestEngineersForRequest(Long requestId) {
        TechProjectStaffingRequest req = staffingRequestRepository.findById(requestId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy yêu cầu xin cấp nhân sự ID: " + requestId));
        TechProject project = req.getProject();

        // Loại bỏ những kỹ sư đã là thành viên active trong dự án này
        Set<Long> existingActiveMemberIds = memberRepository.findByProjectIdAndIsActiveTrue(project.getId())
                .stream()
                .map(TechProjectMember::getUserId)
                .collect(Collectors.toSet());

        List<User> techEngineers = findActiveTechEngineers().stream()
                .filter(u -> !existingActiveMemberIds.contains(u.getId()))
                .toList();
        if (techEngineers.isEmpty()) {
            return List.of();
        }

        List<Long> candidateIds = techEngineers.stream().map(User::getId).toList();
        Map<Long, List<UserTechSkill>> skillsByUser = userSkillRepository.findByUserIdIn(candidateIds)
                .stream()
                .collect(Collectors.groupingBy(UserTechSkill::getUserId));
        Map<Long, List<TechProjectMember>> membershipsByUser = memberRepository
                .findAllByUserIdInWithProjectOrderByActiveDesc(candidateIds)
                .stream()
                .collect(Collectors.groupingBy(TechProjectMember::getUserId));

        List<Long> requiredSkillIds = readLongList(req.getRequiredSkillIdsJson());
        List<String> projectStackTokens = deserializeTechStack(project.getTechStack()).stream()
                .map(TechStaffingRequestService::normalizeText)
                .filter(s -> !s.isBlank())
                .toList();
        Set<SkillCategory> expectedCategories = expectedCategoriesForRole(req.getRequestedRole());
        int minLevelWeight = req.getMinProficiencyLevel() != null
                ? LEVEL_WEIGHTS.getOrDefault(req.getMinProficiencyLevel(), 1)
                : 1;
        int requestedAlloc = req.getAllocationPercent() != null ? req.getAllocationPercent() : 50;

        List<SuggestedEngineerDto> results = new ArrayList<>();

        for (User engineer : techEngineers) {
            List<UserTechSkill> userSkills = skillsByUser.getOrDefault(engineer.getId(), List.of());
            List<TechProjectMember> allMemberships = membershipsByUser.getOrDefault(engineer.getId(), List.of());
            List<TechProjectMember> activeMemberships = allMemberships.stream()
                    .filter(m -> Boolean.TRUE.equals(m.getIsActive())
                            && m.getProject() != null
                            && Set.of(ProjectStatus.PLANNING, ProjectStatus.IN_PROGRESS, ProjectStatus.MAINTENANCE)
                                    .contains(m.getProject().getStatus()))
                    .toList();

            int totalAlloc = activeMemberships.stream()
                    .mapToInt(m -> m.getAllocationPercent() != null ? m.getAllocationPercent() : 0)
                    .sum();
            int availableCapacity = Math.max(0, 100 - totalAlloc);
            boolean wouldOverload = (totalAlloc + requestedAlloc) > 100;

            List<String> activeProjectSummaries = activeMemberships.stream()
                    .map(m -> m.getProject().getProjectCode() + " (" + m.getAllocationPercent() + "%)")
                    .toList();

            List<String> reasons = new ArrayList<>();
            List<UserTechSkill> matchedSkillEntities = new ArrayList<>();

            // --- Điểm 1: Khớp kỹ năng trọng tâm (tối đa 40 điểm) ---
            double skillScore = 0.0;
            if (!requiredSkillIds.isEmpty()) {
                int fullMatchedCount = 0;
                int partialMatchedCount = 0;
                for (Long targetSkillId : requiredSkillIds) {
                    Optional<UserTechSkill> found = userSkills.stream()
                            .filter(us -> us.getSkill() != null && targetSkillId.equals(us.getSkill().getId()))
                            .findFirst();
                    if (found.isPresent()) {
                        UserTechSkill us = found.get();
                        matchedSkillEntities.add(us);
                        int lvlW = LEVEL_WEIGHTS.getOrDefault(us.getProficiencyLevel(), 1);
                        double weightShare = 40.0 / requiredSkillIds.size();
                        if (lvlW >= minLevelWeight) {
                            skillScore += weightShare;
                            fullMatchedCount++;
                        } else {
                            skillScore += weightShare * 0.65;
                            partialMatchedCount++;
                        }
                    }
                }
                if (fullMatchedCount + partialMatchedCount > 0) {
                    String skillList = matchedSkillEntities.stream()
                            .limit(3)
                            .map(us -> us.getSkill().getSkillName() + " (" + us.getProficiencyLevel() + ")")
                            .collect(Collectors.joining(", "));
                    reasons.add("Khớp " + (fullMatchedCount + partialMatchedCount) + "/" + requiredSkillIds.size()
                            + " kỹ năng Tech Lead yêu cầu: " + skillList);
                }
            } else {
                // Tech Lead không chọn kỹ năng cụ thể -> tự động đối chiếu theo nhóm kỹ năng của vai trò + Tech Stack dự án
                List<UserTechSkill> roleSkills = userSkills.stream()
                        .filter(us -> us.getSkill() != null && matchesRoleSkill(req.getRequestedRole(), us.getSkill(), expectedCategories))
                        .toList();
                List<UserTechSkill> stackSkills = userSkills.stream()
                        .filter(us -> us.getSkill() != null && matchesProjectStack(us.getSkill().getSkillName(), projectStackTokens))
                        .toList();

                LinkedHashMap<Long, UserTechSkill> mergedMatched = new LinkedHashMap<>();
                for (UserTechSkill us : roleSkills) mergedMatched.put(us.getId(), us);
                for (UserTechSkill us : stackSkills) mergedMatched.putIfAbsent(us.getId(), us);
                matchedSkillEntities.addAll(mergedMatched.values());

                int strongRoleCount = (int) roleSkills.stream()
                        .filter(us -> LEVEL_WEIGHTS.getOrDefault(us.getProficiencyLevel(), 1) >= minLevelWeight)
                        .count();
                if (!roleSkills.isEmpty()) {
                    skillScore += Math.min(28.0, strongRoleCount * 10.0 + (roleSkills.size() - strongRoleCount) * 6.0);
                }
                if (!stackSkills.isEmpty()) {
                    skillScore += Math.min(12.0, stackSkills.size() * 4.0);
                    String stackNames = stackSkills.stream()
                            .limit(3)
                            .map(us -> us.getSkill().getSkillName())
                            .collect(Collectors.joining(", "));
                    reasons.add("Nắm vững Tech Stack của dự án: " + stackNames);
                }
            }

            // --- Điểm 2: Độ phù hợp Vai trò & Kinh nghiệm thực chiến (tối đa 30 điểm) ---
            double roleScore = 0.0;
            boolean hasRoleHistory = allMemberships.stream()
                    .anyMatch(m -> m.getProjectRole() == req.getRequestedRole()
                            || (req.getRequestedRole() == ProjectRole.BACKEND_DEV && m.getProjectRole() == ProjectRole.FULLSTACK_DEV)
                            || (req.getRequestedRole() == ProjectRole.FRONTEND_DEV && m.getProjectRole() == ProjectRole.FULLSTACK_DEV));
            if (hasRoleHistory) {
                roleScore += 14.0;
                reasons.add("Đã có kinh nghiệm đảm nhận vai trò " + ROLE_LABELS_VI.getOrDefault(req.getRequestedRole(), req.getRequestedRole().name()) + " trong dự án");
            }

            boolean titleMatchesRole = matchesRoleTitle(req.getRequestedRole(), engineer.getChucVu());
            if (titleMatchesRole) {
                roleScore += 8.0;
                if (!hasRoleHistory && engineer.getChucVu() != null && !engineer.getChucVu().isBlank()) {
                    reasons.add("Chức danh phù hợp chuyên môn: " + engineer.getChucVu());
                }
            }

            long roleCategorySkills = userSkills.stream()
                    .filter(us -> us.getSkill() != null && matchesRoleSkill(req.getRequestedRole(), us.getSkill(), expectedCategories))
                    .count();
            if (roleCategorySkills > 0) {
                roleScore += Math.min(8.0, roleCategorySkills * 3.0);
                if (requiredSkillIds.isEmpty()) {
                    String roleSkillStr = userSkills.stream()
                            .filter(us -> us.getSkill() != null && matchesRoleSkill(req.getRequestedRole(), us.getSkill(), expectedCategories))
                            .sorted(Comparator.comparingInt((UserTechSkill u) -> LEVEL_WEIGHTS.getOrDefault(u.getProficiencyLevel(), 0)).reversed())
                            .limit(3)
                            .map(u -> u.getSkill().getSkillName() + " (" + u.getProficiencyLevel() + ")")
                            .collect(Collectors.joining(", "));
                    reasons.add("Chuyên môn đúng nhóm " + ROLE_LABELS_VI.getOrDefault(req.getRequestedRole(), req.getRequestedRole().name()) + ": " + roleSkillStr);
                }
            }

            long verifiedMatchedCount = matchedSkillEntities.stream()
                    .filter(us -> Boolean.TRUE.equals(us.getIsVerified()))
                    .count();
            if (verifiedMatchedCount > 0) {
                roleScore = Math.min(30.0, roleScore + Math.min(4.0, verifiedMatchedCount * 2.0));
            }
            roleScore = Math.min(30.0, roleScore);

            // --- Điểm 3: Công suất còn trống / Bench (tối đa 30 điểm) ---
            double capacityScore;
            if (availableCapacity >= requestedAlloc) {
                capacityScore = 24.0 + Math.min(6.0, ((availableCapacity - requestedAlloc) / 100.0) * 6.0);
                reasons.add("Còn trống " + availableCapacity + "% công suất (đủ đáp ứng " + requestedAlloc + "% tải yêu cầu)");
            } else if (availableCapacity > 0) {
                capacityScore = 10.0 + (availableCapacity * 10.0 / requestedAlloc);
                reasons.add("Còn trống " + availableCapacity + "% công suất (gán " + requestedAlloc + "% sẽ đẩy tổng tải lên " + (totalAlloc + requestedAlloc) + "%)");
            } else {
                capacityScore = 0.0;
                reasons.add("Hiện đã đầy tải (" + totalAlloc + "%) — chỉ nên chọn làm phương án dự phòng hoặc điều chỉnh giảm % tải");
            }

            int finalScore = (int) Math.max(0, Math.min(100, Math.round(skillScore + roleScore + capacityScore)));
            String tier = finalScore >= 75 ? "EXCELLENT"
                    : finalScore >= 55 ? "GOOD"
                    : finalScore >= 35 ? "PARTIAL"
                    : "BACKUP";

            if (reasons.isEmpty()) {
                reasons.add("Thành viên Phòng Công nghệ sẵn sàng xem xét phân bổ bổ sung");
            }

            List<UserSkillResponse> matchedDto = matchedSkillEntities.stream()
                    .map(this::mapUserSkill)
                    .sorted(Comparator.comparingInt((UserSkillResponse s) -> LEVEL_WEIGHTS.getOrDefault(s.getProficiencyLevel(), 0)).reversed())
                    .toList();
            List<UserSkillResponse> allDto = userSkills.stream()
                    .map(this::mapUserSkill)
                    .sorted(Comparator.comparingInt((UserSkillResponse s) -> LEVEL_WEIGHTS.getOrDefault(s.getProficiencyLevel(), 0)).reversed())
                    .toList();

            results.add(SuggestedEngineerDto.builder()
                    .userId(engineer.getId())
                    .hoTen(engineer.getHoTen())
                    .maNhanVien(engineer.getMaNhanVien())
                    .email(engineer.getEmail())
                    .chucVu(engineer.getChucVu())
                    .avatarUrl(engineer.getAvatarUrl())
                    .totalCurrentAllocation(totalAlloc)
                    .availableCapacity(availableCapacity)
                    .wouldOverload(wouldOverload)
                    .matchScore(finalScore)
                    .matchTier(tier)
                    .activeProjectsCount(activeMemberships.size())
                    .activeProjectSummaries(activeProjectSummaries)
                    .matchedSkills(matchedDto)
                    .allSkills(allDto)
                    .recommendationReasons(reasons)
                    .build());
        }

        // Ưu tiên: Không bị quá tải -> Điểm phù hợp cao nhất -> Công suất trống nhiều nhất
        results.sort(Comparator.comparing(SuggestedEngineerDto::getWouldOverload)
                .thenComparing(Comparator.comparingInt(SuggestedEngineerDto::getMatchScore).reversed())
                .thenComparing(Comparator.comparingInt(SuggestedEngineerDto::getAvailableCapacity).reversed())
                .thenComparing(s -> s.getHoTen() != null ? s.getHoTen() : ""));

        return results;
    }

    // ─── 4. TRƯỞNG PHÒNG / GIÁM ĐỐC CÔNG NGHỆ DUYỆT & CẤP NHÂN SỰ ───────────

    @Transactional
    public TechStaffingRequestResponse approveRequest(Long requestId, ApproveStaffingRequestDto req, Long reviewerId) {
        TechProjectStaffingRequest entity = staffingRequestRepository.findById(requestId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy yêu cầu xin cấp nhân sự ID: " + requestId));

        if (entity.getStatus() != TechStaffingRequestStatus.PENDING) {
            throw AppException.conflict("Yêu cầu " + entity.getRequestCode() + " đã được xử lý trước đó (trạng thái: " + entity.getStatus() + ").");
        }

        TechProject project = entity.getProject();
        if (project.getStatus() == ProjectStatus.COMPLETED) {
            throw AppException.conflict("Dự án đã hoàn thành — không thể duyệt cấp thêm nhân sự.");
        }

        if (req == null || req.getAssignments() == null || req.getAssignments().isEmpty()) {
            throw AppException.badRequest("Vui lòng chọn ít nhất 1 kỹ sư phù hợp để duyệt cấp vào dự án.");
        }

        User reviewer = userRepository.findById(reviewerId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy thông tin người duyệt."));

        Set<Long> seenUserIds = new LinkedHashSet<>();
        List<AssignedMemberSummary> assignedSummaries = new ArrayList<>();

        for (AssignedEngineerSelection sel : req.getAssignments()) {
            if (sel == null || sel.getUserId() == null) {
                throw AppException.badRequest("Danh sách kỹ sư được chọn chứa mục không hợp lệ.");
            }
            if (!seenUserIds.add(sel.getUserId())) {
                throw AppException.badRequest("Không được chọn trùng cùng một kỹ sư trong cùng yêu cầu.");
            }
            User engineer = userRepository.findById(sel.getUserId())
                    .orElseThrow(() -> AppException.notFound("Không tìm thấy kỹ sư ID: " + sel.getUserId()));
            if (!Boolean.TRUE.equals(engineer.getActive())) {
                throw AppException.badRequest("Tài khoản kỹ sư " + engineer.getHoTen() + " đã bị vô hiệu hóa.");
            }

            ProjectRole finalRole = sel.getProjectRole() != null ? sel.getProjectRole() : entity.getRequestedRole();
            int finalAlloc = sel.getAllocationPercent() != null
                    ? Math.max(10, Math.min(100, sel.getAllocationPercent()))
                    : entity.getAllocationPercent();

            AddProjectMemberRequest addReq = new AddProjectMemberRequest();
            addReq.setUserId(engineer.getId());
            addReq.setProjectRole(finalRole);
            addReq.setAllocationPercent(finalAlloc);
            addReq.setJoinedAt(LocalDate.now(VN_ZONE));

            // Tái sử dụng trọn vẹn nghiệp vụ addMember (kiểm tra trùng active, lưu DB, gửi thông báo cho kỹ sư mới & broadcast MEMBER_ADDED)
            techProjectService.addMember(project.getId(), addReq);

            assignedSummaries.add(AssignedMemberSummary.builder()
                    .userId(engineer.getId())
                    .hoTen(engineer.getHoTen())
                    .maNhanVien(engineer.getMaNhanVien())
                    .email(engineer.getEmail())
                    .projectRole(finalRole)
                    .allocationPercent(finalAlloc)
                    .build());
        }

        entity.setStatus(TechStaffingRequestStatus.APPROVED);
        entity.setReviewerId(reviewerId);
        entity.setReviewedAt(LocalDateTime.now(VN_ZONE));
        entity.setReviewNote(req.getReviewNote() != null && !req.getReviewNote().isBlank() ? req.getReviewNote().trim() : null);
        entity.setAssignedUserIdsJson(writeJson(assignedSummaries));

        TechProjectStaffingRequest saved = staffingRequestRepository.save(entity);

        String assignedNames = assignedSummaries.stream()
                .map(m -> m.getHoTen() + " (" + ROLE_LABELS_VI.getOrDefault(m.getProjectRole(), m.getProjectRole().name()) + " · " + m.getAllocationPercent() + "%)")
                .collect(Collectors.joining(", "));

        // Gửi thông báo Realtime trực tiếp về Dashboard của Tech Lead!
        sendNotificationSafe(
                entity.getRequesterId(),
                "TECH_STAFFING_REQUEST_APPROVED",
                "Yêu cầu xin cấp nhân sự đã được duyệt (" + entity.getRequestCode() + ")",
                reviewer.getHoTen() + " đã duyệt yêu cầu và bổ sung " + assignedNames
                        + " vào đội ngũ dự án [" + project.getProjectCode() + "] " + project.getProjectName() + ".",
                "binh_thuong",
                "/employee/my-projects/" + project.getId()
        );

        broadcastStaffingSync("STAFFING_REQUEST_APPROVED", project.getId(), saved.getId(), entity.getRequesterId());
        log.info("[TechStaffing] {} đã duyệt phiếu {} — cấp {} kỹ sư vào dự án {}",
                reviewer.getHoTen(), saved.getRequestCode(), assignedSummaries.size(), project.getProjectCode());
        return mapToResponse(saved);
    }

    // ─── 5. TỪ CHỐI / HỦY YÊU CẦU ───────────────────────────────────────────

    @Transactional
    public TechStaffingRequestResponse rejectRequest(Long requestId, RejectStaffingRequestDto req, Long reviewerId) {
        TechProjectStaffingRequest entity = staffingRequestRepository.findById(requestId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy yêu cầu xin cấp nhân sự ID: " + requestId));

        if (entity.getStatus() != TechStaffingRequestStatus.PENDING) {
            throw AppException.conflict("Yêu cầu " + entity.getRequestCode() + " đã được xử lý trước đó.");
        }
        String note = req != null && req.getReviewNote() != null ? req.getReviewNote().trim() : "";
        if (note.length() < 3) {
            throw AppException.badRequest("Vui lòng nhập lý do từ chối yêu cầu (tối thiểu 3 ký tự).");
        }

        User reviewer = userRepository.findById(reviewerId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy thông tin người duyệt."));

        entity.setStatus(TechStaffingRequestStatus.REJECTED);
        entity.setReviewerId(reviewerId);
        entity.setReviewedAt(LocalDateTime.now(VN_ZONE));
        entity.setReviewNote(note);

        TechProjectStaffingRequest saved = staffingRequestRepository.save(entity);
        TechProject project = entity.getProject();

        sendNotificationSafe(
                entity.getRequesterId(),
                "TECH_STAFFING_REQUEST_REJECTED",
                "Yêu cầu xin cấp nhân sự chưa được duyệt (" + entity.getRequestCode() + ")",
                reviewer.getHoTen() + " đã từ chối yêu cầu xin cấp nhân sự cho dự án ["
                        + project.getProjectCode() + "]. Lý do: " + note,
                "binh_thuong",
                "/employee/my-projects/" + project.getId()
        );

        broadcastStaffingSync("STAFFING_REQUEST_REJECTED", project.getId(), saved.getId(), entity.getRequesterId());
        return mapToResponse(saved);
    }

    @Transactional
    public TechStaffingRequestResponse cancelRequest(Long requestId, Long actorId) {
        TechProjectStaffingRequest entity = staffingRequestRepository.findById(requestId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy yêu cầu xin cấp nhân sự ID: " + requestId));

        if (!actorId.equals(entity.getRequesterId())) {
            throw AppException.forbidden("Chỉ Tech Lead đã gửi yêu cầu mới có thể hủy phiếu này.");
        }
        if (entity.getStatus() != TechStaffingRequestStatus.PENDING) {
            throw AppException.conflict("Chỉ có thể hủy yêu cầu đang ở trạng thái Chờ duyệt.");
        }

        entity.setStatus(TechStaffingRequestStatus.CANCELLED);
        TechProjectStaffingRequest saved = staffingRequestRepository.save(entity);
        broadcastStaffingSync("STAFFING_REQUEST_CANCELLED", entity.getProject().getId(), saved.getId(), actorId);
        return mapToResponse(saved);
    }

    // ─── HELPERS ─────────────────────────────────────────────────────────────

    private List<Long> findTechDepartmentIds() {
        return departmentRepository.findAll().stream()
                .filter(d -> TechAccess.isTechDepartmentName(d.getTenPhong()))
                .map(Department::getId)
                .toList();
    }

    private List<User> findTechManagersAndDirectors() {
        List<Long> techDeptIds = findTechDepartmentIds();
        if (techDeptIds.isEmpty()) return List.of();
        List<User> managers = new ArrayList<>();
        for (Long deptId : techDeptIds) {
            List<User> deptUsers = userRepository.findByDepartmentId(deptId);
            if (deptUsers != null) {
                for (User u : deptUsers) {
                    if (Boolean.TRUE.equals(u.getActive())
                            && (u.getRole() == Role.TRUONG_PHONG || u.getRole() == Role.GIAM_DOC_PHONG_BAN)) {
                        managers.add(u);
                    }
                }
            }
        }
        return managers;
    }

    private List<User> findActiveTechEngineers() {
        List<Long> techDeptIds = findTechDepartmentIds();
        if (techDeptIds.isEmpty()) return List.of();
        List<User> engineers = new ArrayList<>();
        for (Long deptId : techDeptIds) {
            List<User> deptUsers = userRepository.findByDepartmentId(deptId);
            if (deptUsers != null) {
                for (User u : deptUsers) {
                    if (Boolean.TRUE.equals(u.getActive()) && u.getRole() == Role.NHAN_VIEN) {
                        engineers.add(u);
                    }
                }
            }
        }
        return engineers;
    }

    private Set<SkillCategory> expectedCategoriesForRole(ProjectRole role) {
        if (role == null) return Set.of();
        return switch (role) {
            case BACKEND_DEV -> Set.of(SkillCategory.BACKEND, SkillCategory.DATABASE, SkillCategory.ARCHITECTURE);
            case FRONTEND_DEV -> Set.of(SkillCategory.FRONTEND);
            case FULLSTACK_DEV -> Set.of(SkillCategory.FRONTEND, SkillCategory.BACKEND, SkillCategory.DATABASE);
            case MOBILE_DEV -> Set.of(SkillCategory.MOBILE);
            case QA_TESTER -> Set.of(SkillCategory.TESTING);
            case DEVOPS -> Set.of(SkillCategory.DEVOPS_CLOUD);
            case UI_UX_DESIGNER -> Set.of(SkillCategory.FRONTEND, SkillCategory.OTHER);
            case TECH_LEAD -> Set.of(SkillCategory.ARCHITECTURE, SkillCategory.BACKEND, SkillCategory.FRONTEND, SkillCategory.DEVOPS_CLOUD);
        };
    }

    private boolean matchesRoleSkill(ProjectRole role, TechSkill skill, Set<SkillCategory> expectedCategories) {
        if (skill == null) return false;
        String nameNorm = normalizeText(skill.getSkillName());
        if (role == ProjectRole.UI_UX_DESIGNER) {
            return nameNorm.contains("figma") || nameNorm.contains("ui") || nameNorm.contains("ux")
                    || nameNorm.contains("design") || nameNorm.contains("tailwind") || nameNorm.contains("css");
        }
        return expectedCategories.contains(skill.getCategory());
    }

    private boolean matchesRoleTitle(ProjectRole role, String chucVu) {
        if (role == null || chucVu == null || chucVu.isBlank()) return false;
        String norm = normalizeText(chucVu);
        return switch (role) {
            case BACKEND_DEV -> norm.contains("backend") || norm.contains("java") || norm.contains("spring") || norm.contains("node") || norm.contains("api");
            case FRONTEND_DEV -> norm.contains("frontend") || norm.contains("react") || norm.contains("vue") || norm.contains("angular") || norm.contains("web");
            case FULLSTACK_DEV -> norm.contains("fullstack") || norm.contains("full stack") || norm.contains("full-stack");
            case MOBILE_DEV -> norm.contains("mobile") || norm.contains("android") || norm.contains("ios") || norm.contains("flutter") || norm.contains("react native");
            case QA_TESTER -> norm.contains("qa") || norm.contains("qc") || norm.contains("test") || norm.contains("kiem thu");
            case DEVOPS -> norm.contains("devops") || norm.contains("cloud") || norm.contains("sre") || norm.contains("ha tang") || norm.contains("system");
            case UI_UX_DESIGNER -> norm.contains("ui") || norm.contains("ux") || norm.contains("design") || norm.contains("thiet ke");
            case TECH_LEAD -> norm.contains("lead") || norm.contains("architect") || norm.contains("senior") || norm.contains("truong nhom");
        };
    }

    private boolean matchesProjectStack(String skillName, List<String> projectStackTokens) {
        if (skillName == null || projectStackTokens.isEmpty()) return false;
        String normSkill = normalizeText(skillName);
        if (normSkill.length() < 2) return false;
        for (String token : projectStackTokens) {
            if (token.contains(normSkill) || normSkill.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeText(String input) {
        if (input == null) return "";
        String lower = input.trim().toLowerCase(Locale.ROOT);
        return Normalizer.normalize(lower, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace('đ', 'd')
                .replaceAll("\\s+", " ")
                .trim();
    }

    private String normalizeUrgency(String raw) {
        if (raw == null) return "NORMAL";
        String u = raw.trim().toUpperCase(Locale.ROOT);
        return Set.of("NORMAL", "HIGH", "CRITICAL").contains(u) ? u : "NORMAL";
    }

    private String generateRequestCode() {
        int year = LocalDate.now(VN_ZONE).getYear();
        long nextSeq = staffingRequestRepository.count() + 1;
        return String.format("SR-%d-%04d", year, nextSeq);
    }

    private String formatDateVn(LocalDate date) {
        if (date == null) return "";
        return String.format("%02d/%02d/%04d", date.getDayOfMonth(), date.getMonthValue(), date.getYear());
    }

    private UserSkillResponse mapUserSkill(UserTechSkill us) {
        return UserSkillResponse.builder()
                .id(us.getId())
                .userId(us.getUserId())
                .skillId(us.getSkill() != null ? us.getSkill().getId() : null)
                .skillName(us.getSkill() != null ? us.getSkill().getSkillName() : null)
                .category(us.getSkill() != null ? us.getSkill().getCategory() : null)
                .proficiencyLevel(us.getProficiencyLevel())
                .yearsOfExperience(us.getYearsOfExperience())
                .isVerified(us.getIsVerified())
                .verifiedBy(us.getVerifiedBy())
                .verifiedAt(us.getVerifiedAt())
                .highlightProject(us.getHighlightProject())
                .iconName(us.getSkill() != null ? us.getSkill().getIconName() : null)
                .build();
    }

    private TechStaffingRequestResponse mapToResponse(TechProjectStaffingRequest e) {
        TechProject proj = e.getProject();
        User requester = e.getRequesterId() != null ? userRepository.findById(e.getRequesterId()).orElse(null) : null;
        User reviewer = e.getReviewerId() != null ? userRepository.findById(e.getReviewerId()).orElse(null) : null;

        List<Long> skillIds = readLongList(e.getRequiredSkillIdsJson());
        List<RequiredSkillBadge> skillBadges = List.of();
        if (!skillIds.isEmpty()) {
            Map<Long, TechSkill> skillMap = skillRepository.findAllById(skillIds).stream()
                    .collect(Collectors.toMap(TechSkill::getId, Function.identity()));
            skillBadges = skillIds.stream()
                    .map(skillMap::get)
                    .filter(Objects::nonNull)
                    .map(s -> RequiredSkillBadge.builder()
                            .id(s.getId())
                            .skillName(s.getSkillName())
                            .category(s.getCategory() != null ? s.getCategory().name() : null)
                            .build())
                    .toList();
        }

        List<AssignedMemberSummary> assignedMembers = readAssignedSummaries(e.getAssignedUserIdsJson());

        return TechStaffingRequestResponse.builder()
                .id(e.getId())
                .requestCode(e.getRequestCode())
                .projectId(proj != null ? proj.getId() : null)
                .projectCode(proj != null ? proj.getProjectCode() : null)
                .projectName(proj != null ? proj.getProjectName() : null)
                .projectTechStack(proj != null ? deserializeTechStack(proj.getTechStack()) : List.of())
                .requesterId(e.getRequesterId())
                .requesterName(requester != null ? requester.getHoTen() : "Tech Lead")
                .requesterMaNhanVien(requester != null ? requester.getMaNhanVien() : null)
                .requestedRole(e.getRequestedRole())
                .quantity(e.getQuantity())
                .allocationPercent(e.getAllocationPercent())
                .minProficiencyLevel(e.getMinProficiencyLevel())
                .requiredSkills(skillBadges)
                .urgency(e.getUrgency())
                .neededByDate(e.getNeededByDate())
                .reason(e.getReason())
                .status(e.getStatus())
                .reviewerId(e.getReviewerId())
                .reviewerName(reviewer != null ? reviewer.getHoTen() : null)
                .reviewedAt(e.getReviewedAt())
                .reviewNote(e.getReviewNote())
                .assignedMembers(assignedMembers)
                .createdAt(e.getCreatedAt())
                .updatedAt(e.getUpdatedAt())
                .build();
    }

    private void sendNotificationSafe(Long userId, String type, String title, String content, String priority, String link) {
        if (notificationService == null || userId == null) return;
        try {
            notificationService.createNotification(userId, type, title, content, priority, link);
        } catch (Exception ex) {
            log.warn("[TechStaffing] Không thể gửi thông báo tới user {}: {}", userId, ex.getMessage());
        }
    }

    private void broadcastStaffingSync(String action, Long projectId, Long requestId, Long requesterId) {
        if (notificationService == null) return;
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("domain", "TECH_STAFFING_REQUEST");
            payload.put("action", action);
            payload.put("projectId", projectId != null ? projectId : 0L);
            payload.put("requestId", requestId != null ? requestId : 0L);
            payload.put("requesterId", requesterId != null ? requesterId : 0L);
            notificationService.broadcastTopic("/topic/tech-updates", payload);
        } catch (Exception ex) {
            log.warn("[TechStaffing] Không thể broadcast WebSocket sync: {}", ex.getMessage());
        }
    }

    private String writeJson(Object value) {
        if (value == null) return null;
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }

    private List<Long> readLongList(String json) {
        if (json == null || json.isBlank() || "[]".equals(json.trim())) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<Long>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<AssignedMemberSummary> readAssignedSummaries(String json) {
        if (json == null || json.isBlank() || "[]".equals(json.trim())) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<AssignedMemberSummary>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<String> deserializeTechStack(String json) {
        if (json == null || json.isBlank() || "[]".equals(json.trim())) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }
}
