package com.hrm.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.hrm.ai.dto.AiAssistantMode;
import com.hrm.ai.dto.AiReplyResult;
import com.hrm.ai.entity.ChatMessage;
import com.hrm.ai.entity.FaqCache;
import com.hrm.ai.repository.ChatMessageRepository;
import com.hrm.ai.repository.FaqCacheRepository;
import com.hrm.attendance.dto.AttendanceDaySummary;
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
import com.hrm.common.entity.SystemSetting;
import com.hrm.common.entity.User;
import com.hrm.common.payroll.entity.PayrollReport;
import com.hrm.common.payroll.repository.PayrollReportRepository;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.SystemSettingRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.recruitment.entity.ApplicationStatus;
import com.hrm.recruitment.entity.JobRequisition;
import com.hrm.recruitment.entity.JobRequisitionStatus;
import com.hrm.recruitment.repository.ApplicationRepository;
import com.hrm.recruitment.repository.JobRequisitionRepository;
import com.hrm.request.entity.EmployeeRequest;
import com.hrm.request.entity.RequestStatus;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Dịch vụ chuẩn hóa toàn diện cho 3 trợ lý AI trong HRM AI:
 * 1. AI Chatbot (ChatWidget 1-1) -> AiAssistantMode.CHATBOT_PERSONAL
 * 2. @AI-pv trong Tab Thảo luận   -> AiAssistantMode.GROUP_PRIVATE (chỉ người hỏi thấy)
 * 3. @AI-pl trong Tab Thảo luận   -> AiAssistantMode.GROUP_PUBLIC (cả nhóm thấy, khóa chặt bảo mật công khai)
 *
 * Tất cả đều chia sẻ chung luồng kiểm soát quyền hạn (RBAC + B-10), Function Calling mở rộng
 * và cơ chế Fallback cục bộ tự động (HrmAiFallbackService) khi Google Gemini API không khả dụng.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ChatbotService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter GROUP_TIME_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final String DEFAULT_SENSITIVE_KEYWORDS =
            "tôi,của tôi,của mình,lương,phòng ban,duyệt,người,bao nhiêu,nghỉ phép,chấm công,đơn từ,dự án,task,nhiệm vụ,sprint";

    private final GeminiClientService geminiClientService;
    private final HrmAiFallbackService fallbackService;
    private final HrmNavigationGuide navigationGuide;
    private final AiSecurityPolicyGuard securityPolicyGuard;
    private final ChatMessageRepository chatMessageRepository;
    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final PayrollReportRepository payrollReportRepository;
    private final SystemSettingRepository systemSettingRepository;
    private final FaqCacheRepository faqCacheRepository;
    private final ChatGroupRepository chatGroupRepository;
    private final ChatGroupMemberRepository chatGroupMemberRepository;
    private final GroupMessageRepository groupMessageRepository;
    private final AttendanceRepository attendanceRepository;
    private final EmployeeRequestRepository employeeRequestRepository;
    private final TechProjectRepository techProjectRepository;
    private final TechProjectMemberRepository techProjectMemberRepository;
    private final TechProjectSprintRepository sprintRepository;
    private final TechProjectMilestoneRepository milestoneRepository;
    private final TechMilestoneTaskRepository taskRepository;
    private final TechProjectStaffingRequestRepository staffingRequestRepository;
    private final JobRequisitionRepository jobRequisitionRepository;
    private final ApplicationRepository applicationRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public List<ChatMessage> getChatHistory(Long userId) {
        return chatMessageRepository.findByUserIdOrderByCreatedAtAsc(userId);
    }

    @Transactional
    public void clearHistory(Long userId) {
        chatMessageRepository.deleteByUserId(userId);
    }

    // ─── 1. GROUP CHAT AI (@AI-pv & @AI-pl) ──────────────────────────────────

    public String handleGroupMessage(Long groupId, Long senderId, String userMessage) {
        return handleGroupMessageDetailed(groupId, senderId, userMessage, false, null).content();
    }

    public AiReplyResult handleGroupMessageDetailed(
            Long groupId,
            Long senderId,
            String userMessage,
            boolean isPrivate,
            Long triggerMessageId) {
        AiAssistantMode mode = isPrivate ? AiAssistantMode.GROUP_PRIVATE : AiAssistantMode.GROUP_PUBLIC;
        User user = null;
        ChatGroup group = null;
        List<GroupMessage> scopedHistory = List.of();
        try {
            user = userRepository.findById(senderId).orElse(null);
            if (user == null) {
                return AiReplyResult.fallback("Xin lỗi, không tìm thấy thông tin tài khoản người gửi.", "USER_NOT_FOUND");
            }

            group = chatGroupRepository.findById(groupId).orElse(null);
            long memberCount = chatGroupMemberRepository.countByGroupId(groupId);

            // Rào chắn tách bạch lịch sử giữa @AI-pv (riêng tư) và @AI-pl (công khai):
            // - @AI-pl CHỈ đọc tin nhắn công khai (privateUserId IS NULL) -> tuyệt đối không rò rỉ hội thoại @AI-pv
            // - @AI-pv CHỈ đọc tin công khai + tin riêng của CHÍNH senderId -> không đọc @AI-pv của thành viên khác
            List<GroupMessage> rawRecent = isPrivate
                    ? groupMessageRepository.findRecentVisibleMessagesForAi(groupId, senderId, PageRequest.of(0, 30))
                    : groupMessageRepository.findRecentPublicMessagesForAi(groupId, PageRequest.of(0, 30));

            List<GroupMessage> chronological = new ArrayList<>(rawRecent);
            Collections.reverse(chronological);
            scopedHistory = chronological;

            String cleanQuestion = userMessage != null ? userMessage.trim() : "";
            if (cleanQuestion.isEmpty()) {
                return fallbackService.buildFallbackReply(mode, user, "", group, scopedHistory, "EMPTY_PROMPT");
            }

            // Rào chắn phân quyền RBAC & bảo mật B-10 chạy TRƯỚC Gemini và TRƯỚC Fallback
            Optional<AiReplyResult> policyBlock = securityPolicyGuard.evaluate(mode, user, cleanQuestion, group);
            if (policyBlock.isPresent()) {
                return policyBlock.get();
            }

            // Batch-load tên người gửi trong 1 query duy nhất (tránh N+1)
            Set<Long> senderIds = chronological.stream()
                    .map(GroupMessage::getSenderId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            Map<Long, String> senderNames = senderIds.isEmpty() ? Map.of()
                    : userRepository.findAllById(senderIds).stream()
                            .collect(Collectors.toMap(User::getId, u -> u.getHoTen() != null ? u.getHoTen() : "Thành viên", (a, b) -> a));

            List<ChatMessage> history = new ArrayList<>();
            for (GroupMessage gm : chronological) {
                // Tránh gửi trùng tin nhắn vừa kích hoạt (sẽ nối chuẩn hóa ở cuối)
                if (triggerMessageId != null && triggerMessageId.equals(gm.getId())) {
                    continue;
                }
                if (gm.isDeletedBySender() && gm.getSenderId() != null && gm.getSenderId().equals(senderId)) {
                    continue;
                }
                if ("SYSTEM".equalsIgnoreCase(gm.getMessageType())) {
                    continue;
                }
                String role = gm.isAi() ? "model" : "user";
                String content = gm.getContent() != null ? gm.getContent() : "";
                if (!gm.isAi()) {
                    String senderName = gm.getSenderId() != null
                            ? senderNames.getOrDefault(gm.getSenderId(), "Thành viên")
                            : "Thành viên";
                    String timeStr = gm.getCreatedAt() != null ? gm.getCreatedAt().format(GROUP_TIME_FMT) : "N/A";
                    content = "[" + timeStr + "] [" + senderName + "]: " + content;
                }
                history.add(ChatMessage.builder().role(role).content(content).build());
            }

            String currentTimeStr = LocalDateTime.now(VN_ZONE).format(GROUP_TIME_FMT);
            history.add(ChatMessage.builder()
                    .role("user")
                    .content("[" + currentTimeStr + "] [" + user.getHoTen() + "]: " + cleanQuestion)
                    .build());

            String groupSystemPrompt = buildGroupSystemPrompt(mode, user, group, memberCount);
            JsonNode tools = buildToolsDeclaration(mode, user, group);

            return executeMultiTurnGeminiWithFallback(
                    mode, groupSystemPrompt, history, tools, user, cleanQuestion, group, scopedHistory);
        } catch (Exception e) {
            log.error("[Group AI {}] Lỗi bất ngờ, chuyển sang Fallback cục bộ: {}", mode.getDisplayName(), e.getMessage());
            if (user != null) {
                return fallbackService.buildFallbackReply(mode, user, userMessage, group, scopedHistory, e.getMessage());
            }
            return AiReplyResult.fallback(
                    "Hiện trợ lý đang tạm gián đoạn kết nối. Bạn vui lòng thử lại sau ít phút nhé.",
                    e.getMessage());
        }
    }

    // ─── 2. PERSONAL AI CHATBOT (ChatWidget 1-1) ─────────────────────────────

    @Transactional
    public String handleUserMessage(CustomUserDetails userDetails, String messageContent) {
        return handleUserMessageDetailed(userDetails, messageContent).content();
    }

    @Transactional
    public AiReplyResult handleUserMessageDetailed(CustomUserDetails userDetails, String messageContent) {
        User user = userRepository.findById(userDetails.getUserId())
                .orElseThrow(() -> new RuntimeException("Không tìm thấy tài khoản người dùng."));

        String cleanQuestion = messageContent != null ? messageContent.trim() : "";

        // 1. Lưu tin nhắn của user vào DB
        ChatMessage userMsg = ChatMessage.builder()
                .user(user)
                .role("user")
                .content(cleanQuestion)
                .build();
        chatMessageRepository.save(userMsg);

        // 1b. Rào chắn phân quyền RBAC & bảo mật B-10 chạy TRƯỚC FAQ Cache, Gemini và Fallback
        Optional<AiReplyResult> policyBlock = securityPolicyGuard.evaluate(
                AiAssistantMode.CHATBOT_PERSONAL, user, cleanQuestion, null);
        if (policyBlock.isPresent()) {
            AiReplyResult denied = policyBlock.get();
            saveAssistantMessage(user, denied.content());
            return denied;
        }

        // Lấy lịch sử (giới hạn 30 tin nhắn gần nhất để không quá tải token)
        List<ChatMessage> rawHistory = chatMessageRepository.findByUserIdOrderByCreatedAtAsc(user.getId());
        if (rawHistory.size() > 30) {
            rawHistory = rawHistory.subList(rawHistory.size() - 30, rawHistory.size());
        }
        List<ChatMessage> history = new ArrayList<>(rawHistory);

        // 2. Semantic + Local FAQ Cache (chỉ cho câu hỏi kiến thức chung không chứa từ khóa nhạy cảm/động)
        boolean isSensitive = isSensitiveQuery(cleanQuestion);
        String questionEmbedding = null;

        if (!isSensitive) {
            List<FaqCache> allCaches = faqCacheRepository.findAll();

            // 2a. Khớp chính xác chuỗi (0ms, hoạt động cả khi Gemini tắt)
            FaqCache exactMatch = null;
            for (FaqCache cache : allCaches) {
                if (cache.getQuestion() != null && cache.getQuestion().trim().equalsIgnoreCase(cleanQuestion)) {
                    exactMatch = cache;
                    break;
                }
            }
            if (exactMatch != null) {
                log.info("🎯 [Exact Cache Hit] Câu hỏi: {}", exactMatch.getQuestion());
                exactMatch.setHitCount((exactMatch.getHitCount() != null ? exactMatch.getHitCount() : 0) + 1);
                faqCacheRepository.save(exactMatch);
                saveAssistantMessage(user, exactMatch.getAnswer());
                return AiReplyResult.cache(exactMatch.getAnswer());
            }

            // 2b. Semantic Search qua Gemini Embedding (fail-fast 6s nếu Gemini không khả dụng)
            questionEmbedding = geminiClientService.getEmbedding(cleanQuestion);
            if (questionEmbedding != null) {
                float[] queryVector = parseEmbedding(questionEmbedding);
                if (queryVector != null) {
                    FaqCache bestMatch = null;
                    double bestScore = -1.0;
                    int selfHealed = 0;

                    for (FaqCache cache : allCaches) {
                        float[] cacheVector = parseEmbedding(cache.getQuestionEmbedding());
                        if (cacheVector == null && selfHealed < 3 && cache.getQuestion() != null) {
                            String newEmbeddingStr = geminiClientService.getEmbedding(cache.getQuestion());
                            if (newEmbeddingStr != null) {
                                cache.setQuestionEmbedding(newEmbeddingStr);
                                faqCacheRepository.save(cache);
                                cacheVector = parseEmbedding(newEmbeddingStr);
                                selfHealed++;
                            }
                        }
                        if (cacheVector != null) {
                            double score = cosineSimilarity(queryVector, cacheVector);
                            if (score > 0.72 && score > bestScore) {
                                bestScore = score;
                                bestMatch = cache;
                            }
                        }
                    }

                    if (bestMatch != null) {
                        log.info("🎯 [Semantic Cache Hit] Tỉ lệ khớp: {} - Câu hỏi: {}", bestScore, bestMatch.getQuestion());
                        bestMatch.setHitCount((bestMatch.getHitCount() != null ? bestMatch.getHitCount() : 0) + 1);
                        faqCacheRepository.save(bestMatch);
                        saveAssistantMessage(user, bestMatch.getAnswer());
                        return AiReplyResult.cache(bestMatch.getAnswer());
                    }
                }
            } else {
                // 2c. Khi Embedding API không khả dụng -> kiểm tra so khớp từ khóa cục bộ trên FaqCache
                FaqCache localMatch = fallbackService.findBestLocalFaqMatch(cleanQuestion, allCaches);
                if (localMatch != null && localMatch.getAnswer() != null && !localMatch.getAnswer().isBlank()) {
                    log.info("🎯 [Local Fuzzy Cache Hit] Câu hỏi: {}", localMatch.getQuestion());
                    localMatch.setHitCount((localMatch.getHitCount() != null ? localMatch.getHitCount() : 0) + 1);
                    faqCacheRepository.save(localMatch);
                    saveAssistantMessage(user, localMatch.getAnswer());
                    return AiReplyResult.cache(localMatch.getAnswer());
                }
            }
        }

        // 3. Gọi Gemini Multi-Turn kèm Fallback cục bộ tự động
        String systemPrompt = buildPersonalSystemPrompt(user);
        JsonNode tools = buildToolsDeclaration(AiAssistantMode.CHATBOT_PERSONAL, user, null);
        AiReplyResult result = executeMultiTurnGeminiWithFallback(
                AiAssistantMode.CHATBOT_PERSONAL, systemPrompt, history, tools, user, cleanQuestion, null, List.of());

        // 4. Chỉ lưu FAQ Cache khi câu trả lời đến từ Gemini thật (tuyệt đối không lưu câu trả lời fallback/từ chối)
        if (!isSensitive
                && !result.fallback()
                && "GEMINI".equals(result.source())
                && questionEmbedding != null
                && result.content() != null
                && !result.content().isBlank()) {
            String lowerAns = result.content().toLowerCase(Locale.ROOT);
            if (!lowerAns.contains("xin lỗi")
                    && !lowerAns.contains("không thể cung cấp")
                    && !lowerAns.contains("quyền hạn")
                    && !lowerAns.contains("dự phòng cục bộ")) {
                FaqCache newCache = FaqCache.builder()
                        .question(cleanQuestion)
                        .questionEmbedding(questionEmbedding)
                        .answer(result.content())
                        .hitCount(0)
                        .build();
                faqCacheRepository.save(newCache);
                log.info("✅ [Semantic Cache Saved] Đã lưu câu hỏi vào FAQ Cache.");
            }
        }

        // 5. Lưu tin nhắn của Assistant vào DB
        saveAssistantMessage(user, result.content());
        return result;
    }

    private void saveAssistantMessage(User user, String content) {
        ChatMessage assistantMsg = ChatMessage.builder()
                .user(user)
                .role("model")
                .content(content != null ? content : "")
                .build();
        chatMessageRepository.save(assistantMsg);
    }

    private boolean isSensitiveQuery(String messageContent) {
        String sensitiveKeywordsStr = DEFAULT_SENSITIVE_KEYWORDS;
        SystemSetting setting = systemSettingRepository.findByKey("chatbot_sensitive_keywords").orElse(null);
        if (setting != null && setting.getValue() != null && !setting.getValue().isBlank()) {
            sensitiveKeywordsStr = setting.getValue() + "," + DEFAULT_SENSITIVE_KEYWORDS;
        }
        String lowerMsg = messageContent.toLowerCase(Locale.ROOT);
        for (String kw : sensitiveKeywordsStr.split(",")) {
            String cleanKw = kw.trim().toLowerCase(Locale.ROOT);
            if (!cleanKw.isEmpty() && lowerMsg.contains(cleanKw)) {
                return true;
            }
        }
        return false;
    }

    // ─── 3. SYSTEM PROMPTS CHUẨN HÓA (KHỚP CHÍNH XÁC ROLE ENUM & B-10) ───────

    private String buildPersonalSystemPrompt(User user) {
        StringBuilder sb = new StringBuilder();
        sb.append("Bạn là Trợ lý AI thông minh (AI Chatbot) của hệ thống quản trị nhân sự HRM AI.\n");
        sb.append("Nhiệm vụ: hỗ trợ nhân viên giải đáp chính xác, ngắn gọn bằng tiếng Việt (Markdown gọn đẹp) về công ty, nhân sự, chấm công, đơn từ, bảng lương, dự án và quy trình nội bộ.\n");
        sb.append("TUYỆT ĐỐI KHÔNG trả lời các câu hỏi ngoài lề không liên quan đến công ty hoặc hệ thống HRM AI.\n\n");

        appendUserIdentityBlock(sb, user);

        sb.append("\nRÀNG BUỘC QUYỀN HẠN & BẢO MẬT (BẮT BUỘC):\n");
        sb.append("1. Từ chối trả lời nếu người dùng hỏi dữ liệu nội bộ của phòng ban khác (khác Department ID của họ), NGOẠI TRỪ vai trò CEO hoặc ADMIN.\n");
        sb.append("2. Không tiết lộ mức lương cá nhân của người khác hoặc cấp trên (theo quy định bảo mật thông tin lương nội bộ).\n");
        sb.append("3. Với mọi dữ liệu động, BẮT BUỘC gọi đúng function (tools) tương ứng để lấy dữ liệu thật, không tự bịa số liệu:\n");
        sb.append("   - Hỏi tổng số dự án của PHÒNG / CÔNG TY / số dự án đang triển khai / danh mục dự án -> BẮT BUỘC gọi `get_tech_projects_portfolio` (TUYỆT ĐỐI KHÔNG dùng `get_my_projects_and_tasks` cho câu hỏi cấp phòng ban!).\n");
        sb.append("   - Hỏi chi tiết hoặc tiến độ 1 dự án cụ thể (theo tên hoặc mã PRJ-...) -> gọi `get_tech_project_detail`.\n");
        sb.append("   - Hỏi dự án hoặc task Sprint giao riêng cho CÁ NHÂN người hỏi -> gọi `get_my_projects_and_tasks`.\n");
        sb.append("   - Hỏi chấm công toàn phòng hôm nay / đơn chờ duyệt của phòng / yêu cầu tuyển dụng & xin cấp nhân sự -> gọi các hàm cấp phòng ban tương ứng.\n");
        sb.append("4. Nếu tool trả về 'access_denied', hãy xin lỗi lịch sự và giải thích người dùng không có quyền xem dữ liệu đó.\n");
        sb.append("5. PHÂN CẤP ROLE CHÍNH XÁC TRONG HỆ THỐNG: ADMIN > CEO > GIAM_DOC_PHONG_BAN (Giám đốc Phòng ban) > TRUONG_PHONG (Trưởng phòng) > NHAN_VIEN (Nhân viên). Khi trả lời về số lượng 'nhân viên dưới quyền', CHỈ cộng số lượng các Role có cấp bậc thấp hơn Role của người hỏi.\n");
        sb.append(navigationGuide.buildSystemPromptNavigationBlock(user));
        return sb.toString();
    }

    private String buildGroupSystemPrompt(AiAssistantMode mode, User user, ChatGroup group, long memberCount) {
        String groupName = group != null ? group.getName() : "Không xác định";
        String groupTypeLabel = group == null ? "Nhóm thảo luận" : switch (group.getType()) {
            case PROJECT -> "Nhóm Dự án";
            case EXECUTIVE -> "Nhóm Ban Giám Đốc";
            default -> "Nhóm Phòng ban";
        };

        StringBuilder sb = new StringBuilder();
        if (mode == AiAssistantMode.GROUP_PRIVATE) {
            sb.append("Bạn là Trợ lý AI RIÊNG TƯ (@AI-pv) trong nhóm thảo luận công việc của hệ thống HRM AI. ");
            sb.append("CHỈ DUY NHẤT người đang hỏi nhìn thấy câu hỏi và câu trả lời này.\n");
        } else {
            sb.append("Bạn là Trợ lý AI CÔNG KHAI (@AI-pl) trong nhóm thảo luận công việc của hệ thống HRM AI. ");
            sb.append("TOÀN BỘ thành viên trong nhóm đều nhìn thấy câu trả lời của bạn.\n");
        }
        sb.append("Thông tin nhóm: Tên='").append(groupName).append("', Loại=").append(groupTypeLabel)
                .append(", Thành viên=").append(memberCount).append(" người.\n");

        // Ngữ cảnh dự án liên kết (chỉ thông tin vận hành, tuyệt đối không gắn giá trị hợp đồng/ngân sách B-10)
        if (group != null && group.getType() == ChatGroupType.PROJECT && group.getTechProjectId() != null) {
            techProjectRepository.findById(group.getTechProjectId()).ifPresent(p -> {
                sb.append("Dự án liên kết: [").append(p.getProjectCode()).append("] ").append(p.getProjectName())
                        .append(" | Trạng thái: ").append(p.getStatus())
                        .append(" | Lịch trình: ").append(p.getStartDate()).append(" -> ").append(p.getEndDate()).append(".\n");
                List<TechProjectSprint> pSprints = sprintRepository.findByProjectIdOrderBySprintNumberAsc(p.getId());
                if (!pSprints.isEmpty()) {
                    TechProjectSprint currentSp = pickCurrentSprint(pSprints);
                    sb.append("Lộ trình Sprint dự án: Tổng ").append(pSprints.size()).append(" Sprint.");
                    if (currentSp != null) {
                        sb.append(" Sprint hiện tại: ").append(currentSp.getSprintCode())
                                .append(" (Sprint ").append(currentSp.getSprintNumber()).append(" — ")
                                .append(currentSp.getName()).append("), trạng thái: ").append(currentSp.getStatus())
                                .append(", thời gian: ").append(currentSp.getStartDate())
                                .append(" -> hạn chót bàn giao: ").append(currentSp.getEndDate()).append(".");
                    }
                    sb.append("\n");
                }
            });
        }

        sb.append("\nRÀNG BUỘC HOẠT ĐỘNG:\n");
        sb.append("1. CHỈ trả lời các câu hỏi liên quan đến công ty HRM AI, nhân sự, dự án và nội dung trao đổi trong nhóm.\n");
        sb.append("2. TỪ CHỐI các câu hỏi ngoài lề (thời tiết, giải trí, bóng đá, xổ số...): trả lời ngắn gọn 'Xin lỗi, tôi chỉ hỗ trợ các nghiệp vụ liên quan đến công ty và nhóm thảo luận này'.\n");
        if (mode == AiAssistantMode.GROUP_PUBLIC) {
            sb.append("3. BẢO MẬT CÔNG KHAI (@AI-pl): TUYỆT ĐỐI KHÔNG tiết lộ lương cá nhân, chấm công riêng hoặc đơn từ cá nhân lên nhóm công khai. Nếu người dùng hỏi dữ liệu cá nhân nhạy cảm, hãy hướng dẫn họ dùng @AI-pv hoặc AI Chatbot.\n");
            sb.append("4. Không tiết lộ giá trị hợp đồng hoặc ngân sách tài chính dự án (theo quy định bảo mật thông tin tài chính nội bộ).\n");
        } else {
            sb.append("3. QUYỀN RIÊNG TƯ (@AI-pv): Bạn có thể tra cứu dữ liệu cá nhân của CHÍNH người hỏi (chấm công, đơn từ, dự án & task cá nhân) thông qua tools.\n");
        }
        sb.append("5. Trả lời bằng tiếng Việt rõ ràng, súc tích, định dạng Markdown dễ đọc.\n");
        sb.append("6. Khi hỏi tổng số dự án / danh sách dự án của Phòng Công nghệ -> BẮT BUỘC gọi `get_tech_projects_portfolio` (không dùng `get_my_projects_and_tasks`). Khi hỏi tiến độ dự án gắn với nhóm hiện tại -> gọi `get_project_group_overview`.\n\n");

        appendUserIdentityBlock(sb, user);

        sb.append("\nPHÂN CẤP ROLE CHÍNH XÁC: ADMIN > CEO > GIAM_DOC_PHONG_BAN > TRUONG_PHONG > NHAN_VIEN. ");
        sb.append("Từ chối truy vấn nội bộ phòng ban khác (trừ CEO/ADMIN). Khi hỏi 'nhân viên dưới quyền', chỉ đếm các Role thấp hơn Role của người hỏi.\n");
        sb.append(navigationGuide.buildSystemPromptNavigationBlock(user));
        return sb.toString();
    }

    private void appendUserIdentityBlock(StringBuilder sb, User user) {
        sb.append("THÔNG TIN NGƯỜI ĐANG HỎI:\n");
        sb.append("- Họ tên: ").append(user.getHoTen()).append("\n");
        sb.append("- Cấp bậc (Role): ").append(user.getRole().name())
                .append(" (").append(HrmAiFallbackService.formatRoleVi(user.getRole().name())).append(")\n");
        if (user.getDepartmentId() != null) {
            Department dept = departmentRepository.findById(user.getDepartmentId()).orElse(null);
            if (dept != null) {
                sb.append("- Phòng ban (Department ID): ").append(user.getDepartmentId())
                        .append(" (").append(dept.getTenPhong()).append(")\n");
            }
        }
    }

    // ─── 4. FUNCTION CALLING TOOLS CHUẨN HÓA THEO CHẾ ĐỘ AI & PHÂN QUYỀN ────

    private JsonNode buildToolsDeclaration(AiAssistantMode mode, User user, ChatGroup group) {
        ArrayNode tools = objectMapper.createArrayNode();
        ObjectNode toolItem = tools.addObject();
        ArrayNode funcDecls = toolItem.putArray("function_declarations");

        // Tool 1: Số lượng nhân sự phòng ban
        ObjectNode func1 = funcDecls.addObject();
        func1.put("name", "get_department_employee_count");
        func1.put("description", "Truy vấn số lượng nhân sự và phân bổ cấp bậc (Role) của một phòng ban cụ thể.");
        ObjectNode params1 = func1.putObject("parameters");
        params1.put("type", "OBJECT");
        ObjectNode props1 = params1.putObject("properties");
        ObjectNode deptNameProp = props1.putObject("departmentName");
        deptNameProp.put("type", "STRING");
        deptNameProp.put("description", "Tên phòng ban cần tra cứu (VD: Công nghệ, Kỹ thuật, Kinh doanh, Nhân sự, Tài chính...)");
        params1.putArray("required").add("departmentName");

        // Tool 2: Trạng thái báo cáo lương phòng ban
        ObjectNode func2 = funcDecls.addObject();
        func2.put("name", "check_payroll_status");
        func2.put("description", "Kiểm tra trạng thái báo cáo lương cấp phòng ban theo tháng và năm. CEO/ADMIN xem được mọi phòng: truyền departmentName để hỏi một phòng, bỏ trống để xem tất cả.");
        ObjectNode params2 = func2.putObject("parameters");
        params2.put("type", "OBJECT");
        ObjectNode props2 = params2.putObject("properties");
        ObjectNode monthProp = props2.putObject("month");
        monthProp.put("type", "INTEGER");
        monthProp.put("description", "Tháng cần tra cứu (1-12)");
        ObjectNode yearProp = props2.putObject("year");
        yearProp.put("type", "INTEGER");
        yearProp.put("description", "Năm cần tra cứu (VD: 2026)");
        props2.putObject("departmentName").put("type", "STRING").put("description", "Tên phòng ban (chỉ dùng khi hỏi phòng khác phòng của mình)");
        params2.putArray("required").add("month").add("year");

        // Tool 3: Danh sách phòng ban
        ObjectNode func3 = funcDecls.addObject();
        func3.put("name", "get_all_departments");
        func3.put("description", "Truy vấn tổng số và danh sách tất cả các phòng ban trong công ty.");
        ObjectNode params3 = func3.putObject("parameters");
        params3.put("type", "OBJECT");
        params3.putObject("properties");

        // Tool 4 & 5: Danh mục & Chi tiết Dự án Công nghệ (cấp cho Phòng Công nghệ, CEO, ADMIN)
        if (fallbackService.canViewTechPortfolio(user)) {
            ObjectNode funcPortfolio = funcDecls.addObject();
            funcPortfolio.put("name", "get_tech_projects_portfolio");
            funcPortfolio.put("description",
                    "Truy vấn TOÀN BỘ danh mục dự án của Phòng Công nghệ (tổng số dự án, số dự án đang triển khai IN_PROGRESS, lên kế hoạch PLANNING, bảo trì, hoàn thành, tạm dừng, số kỹ sư và Tech Lead từng dự án). BẮT BUỘC gọi hàm này khi người dùng hỏi 'phòng tôi có bao nhiêu dự án', 'có bao nhiêu dự án đang triển khai', 'danh sách dự án công nghệ'.");
            ObjectNode paramsP = funcPortfolio.putObject("parameters");
            paramsP.put("type", "OBJECT");
            paramsP.putObject("properties");

            ObjectNode funcDetail = funcDecls.addObject();
            funcDetail.put("name", "get_tech_project_detail");
            funcDetail.put("description", "Truy vấn tiến độ chi tiết (Sprints, Milestones, Tasks, đội ngũ) của một dự án công nghệ cụ thể theo mã hoặc tên dự án.");
            ObjectNode paramsD = funcDetail.putObject("parameters");
            paramsD.put("type", "OBJECT");
            ObjectNode propsD = paramsD.putObject("properties");
            propsD.putObject("projectQuery").put("type", "STRING").put("description", "Mã dự án (VD: PRJ-HRM-AI) hoặc tên dự án cần xem");
            paramsD.putArray("required").add("projectQuery");
        }

        // Tools quản lý phòng ban / điều hành (TRUONG_PHONG, GIAM_DOC_PHONG_BAN, CEO, ADMIN)
        boolean isMgr = user != null && (user.getRole() == Role.TRUONG_PHONG
                || user.getRole() == Role.GIAM_DOC_PHONG_BAN
                || user.getRole() == Role.CEO
                || user.getRole() == Role.ADMIN);
        if (isMgr) {
            ObjectNode funcDeptAtt = funcDecls.addObject();
            funcDeptAtt.put("name", "get_department_attendance_summary");
            funcDeptAtt.put("description", "Tra cứu tình hình chấm công hôm nay của phòng ban hoặc toàn công ty với CEO/ADMIN (số người đi làm, đi muộn, nghỉ phép, vắng mặt, số ngoại lệ chấm công chờ duyệt).");
            ObjectNode paramsDA = funcDeptAtt.putObject("parameters");
            paramsDA.put("type", "OBJECT");
            paramsDA.putObject("properties");

            ObjectNode funcStaffRec = funcDecls.addObject();
            funcStaffRec.put("name", "get_staffing_and_recruitment_status");
            funcStaffRec.put("description", "Tra cứu tuyển dụng của phòng ban / công ty: số ỨNG VIÊN theo từng giai đoạn (chờ duyệt CV, phỏng vấn, offer), số yêu cầu tuyển dụng và phiếu xin cấp nhân sự dự án đang chờ duyệt.");
            ObjectNode paramsSR = funcStaffRec.putObject("parameters");
            paramsSR.put("type", "OBJECT");
            paramsSR.putObject("properties");

            if (mode.isPersonalDataAllowed()) {
                ObjectNode funcDeptReq = funcDecls.addObject();
                funcDeptReq.put("name", "get_department_pending_requests");
                funcDeptReq.put("description", "Tra cứu số lượng và danh sách đơn từ (nghỉ phép, WFH, tăng ca) đang chờ duyệt trong phòng ban / công ty.");
                ObjectNode paramsDR = funcDeptReq.putObject("parameters");
                paramsDR.put("type", "OBJECT");
                paramsDR.putObject("properties");
            }
        }

        // Tools cá nhân: CHỈ cấp cho AI Chatbot & @AI-pv (tuyệt đối không cấp cho @AI-pl công khai)
        if (mode.isPersonalDataAllowed()) {
            ObjectNode func4 = funcDecls.addObject();
            func4.put("name", "get_my_attendance_summary");
            func4.put("description", "Tra cứu tổng hợp chấm công cá nhân (đúng giờ, đi muộn, nghỉ phép/WFH, thiếu check-out) của chính người đang hỏi.");
            ObjectNode params4 = func4.putObject("parameters");
            params4.put("type", "OBJECT");
            ObjectNode props4 = params4.putObject("properties");
            props4.putObject("month").put("type", "INTEGER").put("description", "Tháng (1-12), bỏ trống sẽ lấy tháng hiện tại");
            props4.putObject("year").put("type", "INTEGER").put("description", "Năm (VD: 2026), bỏ trống sẽ lấy năm hiện tại");

            ObjectNode func5 = funcDecls.addObject();
            func5.put("name", "get_my_requests_summary");
            func5.put("description", "Tra cứu danh sách và trạng thái các đơn từ (nghỉ phép, WFH, tăng ca) của chính người đang hỏi.");
            ObjectNode params5 = func5.putObject("parameters");
            params5.put("type", "OBJECT");
            params5.putObject("properties");

            ObjectNode func6 = funcDecls.addObject();
            func6.put("name", "get_my_projects_and_tasks");
            func6.put("description", "CHỈ dùng khi hỏi các dự án mà CÁ NHÂN người hỏi trực tiếp là thành viên kỹ sư tham gia và các Task Sprint giao cho riêng họ. KHÔNG dùng hàm này khi hỏi tổng số dự án của phòng ban hoặc công ty (dùng get_tech_projects_portfolio).");
            ObjectNode params6 = func6.putObject("parameters");
            params6.put("type", "OBJECT");
            params6.putObject("properties");
        }

        // Tool Nhóm Dự án: cấp cho cả @AI-pv và @AI-pl khi đang ở trong Nhóm Dự án
        if (group != null && group.getType() == ChatGroupType.PROJECT && group.getTechProjectId() != null) {
            ObjectNode func7 = funcDecls.addObject();
            func7.put("name", "get_project_group_overview");
            func7.put("description", "Tra cứu tổng quan tiến độ Sprints, Milestones, Tasks và quy mô đội ngũ của dự án gắn với nhóm chat hiện tại (không chứa thông tin tài chính).");
            ObjectNode params7 = func7.putObject("parameters");
            params7.put("type", "OBJECT");
            params7.putObject("properties");
        }

        return tools;
    }

    // ─── 5. MULTI-TURN GEMINI (TỐI ĐA 2 VÒNG TOOL) KÈM FALLBACK TỰ ĐỘNG ─────

    private AiReplyResult executeMultiTurnGeminiWithFallback(
            AiAssistantMode mode,
            String systemPrompt,
            List<ChatMessage> history,
            JsonNode tools,
            User user,
            String rawQuestion,
            ChatGroup group,
            List<GroupMessage> scopedGroupMessages) {

        String lastFunctionName = null;
        JsonNode lastFunctionResult = null;
        String lastRawResponse = null;

        // Tối đa 2 vòng gọi tool + 1 vòng tổng hợp cuối (hỗ trợ cả câu hỏi đa ý & multi-function calls)
        for (int round = 0; round < 3; round++) {
            JsonNode roundTools = (round < 2) ? tools : null;
            String rawResp;
            try {
                rawResp = geminiClientService.callGeminiChat(systemPrompt, history, roundTools).block();
                if (rawResp == null || rawResp.isBlank()) {
                    if (lastFunctionName != null && lastFunctionResult != null) {
                        return fallbackService.formatToolResultFallback(
                                lastFunctionName, lastFunctionResult, user, mode, "EMPTY_RESPONSE_ROUND_" + (round + 1));
                    }
                    log.warn("[AI {}] Gemini vòng {} trả về rỗng -> chuyển sang Fallback cục bộ", mode.getDisplayName(), round + 1);
                    return fallbackService.buildFallbackReply(mode, user, rawQuestion, group, scopedGroupMessages, "EMPTY_RESPONSE");
                }
                lastRawResponse = rawResp;
            } catch (Exception e) {
                if (lastFunctionName != null && lastFunctionResult != null) {
                    log.warn("[AI {}] Gemini vòng {} lỗi ({}) -> định dạng kết quả Tool cục bộ",
                            mode.getDisplayName(), round + 1, e.getMessage());
                    return fallbackService.formatToolResultFallback(
                            lastFunctionName, lastFunctionResult, user, mode, e.getMessage());
                }
                log.warn("[AI {}] Không gọi được Gemini vòng {} ({}) -> chuyển sang Fallback cục bộ",
                        mode.getDisplayName(), round + 1, e.getMessage());
                return fallbackService.buildFallbackReply(mode, user, rawQuestion, group, scopedGroupMessages, e.getMessage());
            }

            try {
                JsonNode root = objectMapper.readTree(rawResp);
                JsonNode candidates = root.get("candidates");
                if (candidates == null || !candidates.isArray() || candidates.isEmpty()) {
                    break;
                }
                JsonNode contentNode = candidates.get(0).get("content");
                JsonNode parts = contentNode != null ? contentNode.get("parts") : null;
                if (parts == null || !parts.isArray() || parts.isEmpty()) {
                    break;
                }

                List<JsonNode> functionCalls = new ArrayList<>();
                StringBuilder textAccum = new StringBuilder();
                for (JsonNode part : parts) {
                    if (part.has("functionCall")) {
                        functionCalls.add(part.get("functionCall"));
                    } else if (part.has("text") && !part.path("thought").asBoolean(false)) {
                        // Các part là những mảnh liền nhau của cùng câu trả lời, chèn xuống dòng sẽ cắt đôi từ.
                        textAccum.append(part.get("text").asText(""));
                    }
                }

                if (!functionCalls.isEmpty() && round < 2) {
                    StringBuilder calledNames = new StringBuilder();
                    StringBuilder toolOutputs = new StringBuilder();
                    for (JsonNode fc : functionCalls) {
                        String fnName = fc.path("name").asText("");
                        JsonNode args = fc.get("args");
                        log.info("[AI {}] Gemini gọi tool: {} với args: {}", mode.getDisplayName(), fnName, args);
                        JsonNode fnResult = executeFunction(fnName, args, user, mode, group);
                        lastFunctionName = fnName;
                        lastFunctionResult = fnResult;

                        if (!calledNames.isEmpty()) calledNames.append(", ");
                        calledNames.append(fnName);
                        if (!toolOutputs.isEmpty()) toolOutputs.append("\n");
                        toolOutputs.append(String.format("Kết quả truy vấn Database từ hàm '%s': %s", fnName, fnResult.toString()));
                    }

                    history.add(ChatMessage.builder()
                            .role("model")
                            .content("Đã gọi hàm " + calledNames + " để truy vấn dữ liệu hệ thống.")
                            .build());
                    history.add(ChatMessage.builder()
                            .role("user")
                            .content(toolOutputs.toString())
                            .build());
                    continue;
                }

                if (!textAccum.toString().isBlank()) {
                    return AiReplyResult.gemini(textAccum.toString().trim());
                }
                break;
            } catch (Exception e) {
                log.warn("[AI {}] Lỗi parse JSON từ Gemini ({}) -> chuyển sang Fallback cục bộ", mode.getDisplayName(), e.getMessage());
                if (lastFunctionName != null && lastFunctionResult != null) {
                    return fallbackService.formatToolResultFallback(
                            lastFunctionName, lastFunctionResult, user, mode, e.getMessage());
                }
                return fallbackService.buildFallbackReply(mode, user, rawQuestion, group, scopedGroupMessages, e.getMessage());
            }
        }

        String extracted = lastRawResponse != null ? geminiClientService.extractTextFromGeminiResponse(lastRawResponse) : "";
        if (extracted != null && !extracted.isBlank()) {
            return AiReplyResult.gemini(extracted.trim());
        }
        if (lastFunctionName != null && lastFunctionResult != null) {
            return fallbackService.formatToolResultFallback(lastFunctionName, lastFunctionResult, user, mode, "EMPTY_EXTRACTED_TEXT");
        }
        return fallbackService.buildFallbackReply(mode, user, rawQuestion, group, scopedGroupMessages, "EMPTY_EXTRACTED_TEXT");
    }

    // ─── 6. THỰC THI FUNCTION CỤC BỘ (BẢO MẬT RBAC + B-10) ──────────────────

    /** Số ứng viên theo giai đoạn; Nhân sự và CEO/ADMIN xem toàn công ty, phòng khác chỉ xem tin tuyển của mình. */
    private void putCandidateCounts(ObjectNode result, User user) {
        Department dept = user.getDepartmentId() != null
                ? departmentRepository.findById(user.getDepartmentId()).orElse(null) : null;
        boolean companyWide = user.getRole() == Role.CEO || user.getRole() == Role.ADMIN
                || (dept != null && dept.getTenPhong() != null && dept.getTenPhong().toLowerCase().contains("nhân sự"));
        if (!companyWide && user.getDepartmentId() == null) return;
        java.util.function.ToLongFunction<ApplicationStatus> count = status -> companyWide
                ? applicationRepository.countByApprovalStatus(status)
                : applicationRepository.countByApprovalStatusAndJobPosting_DepartmentId(status, user.getDepartmentId());

        long cv = count.applyAsLong(ApplicationStatus.PENDING_HR_CV_REVIEW)
                + count.applyAsLong(ApplicationStatus.PENDING_TECH_CV_REVIEW);
        long interview = count.applyAsLong(ApplicationStatus.PENDING_INTERVIEW_1)
                + count.applyAsLong(ApplicationStatus.PENDING_INTERVIEW_2);
        long offer = count.applyAsLong(ApplicationStatus.PENDING_HR_OFFER)
                + count.applyAsLong(ApplicationStatus.PENDING_OFFER_APPROVAL)
                + count.applyAsLong(ApplicationStatus.OFFER_INTERNALLY_APPROVED);
        ObjectNode node = result.putObject("candidates");
        node.put("scope", companyWide ? "Toàn công ty" : "Tin tuyển dụng của phòng");
        node.put("waitingCvReview", cv);
        node.put("waitingInterview", interview);
        node.put("waitingOffer", offer);
        node.put("totalInProgress", cv + interview + offer);
        node.put("offerSentWaitingReply", count.applyAsLong(ApplicationStatus.OFFER_SENT));
        node.put("note", "Hỏi 'ứng viên đang chờ duyệt' thì trả lời theo các số này, không dùng số yêu cầu tuyển dụng.");
    }

    private JsonNode executeFunction(String functionName, JsonNode args, User user, AiAssistantMode mode, ChatGroup group) {
        ObjectNode result = objectMapper.createObjectNode();
        try {
            switch (functionName) {
                case "get_department_employee_count" -> {
                    String targetDeptName = (args != null && args.has("departmentName"))
                            ? args.get("departmentName").asText("").trim() : "";
                    Department dept = !targetDeptName.isEmpty()
                            ? departmentRepository.findFirstByTenPhongContainingIgnoreCase(targetDeptName).orElse(null)
                            : (user.getDepartmentId() != null ? departmentRepository.findById(user.getDepartmentId()).orElse(null) : null);

                    if (dept == null) {
                        result.put("status", "error");
                        result.put("message", "Không tìm thấy phòng ban phù hợp với từ khóa: " + targetDeptName);
                        return result;
                    }

                    boolean isPrivileged = user.getRole() == Role.ADMIN || user.getRole() == Role.CEO;
                    boolean isSameDept = user.getDepartmentId() != null && user.getDepartmentId().equals(dept.getId());
                    if (!isPrivileged && !isSameDept) {
                        result.put("status", "access_denied");
                        result.put("message", "Người dùng không có quyền xem nhân sự của phòng ban này.");
                        return result;
                    }

                    int count = (int) userRepository.countByDepartmentId(dept.getId());
                    result.put("status", "success");
                    result.put("departmentName", dept.getTenPhong());
                    result.put("employeeCount", count);

                    ObjectNode rolesNode = result.putObject("roleDistribution");
                    List<Object[]> roleDist = userRepository.getRoleDistributionByDepartmentId(dept.getId());
                    for (Object[] row : roleDist) {
                        if (row[0] != null && row[1] != null) {
                            rolesNode.put(row[0].toString(), ((Number) row[1]).longValue());
                        }
                    }
                }
                case "check_payroll_status" -> {
                    YearMonth now = YearMonth.now(VN_ZONE);
                    int month = (args != null && args.has("month")) ? args.get("month").asInt(now.getMonthValue()) : now.getMonthValue();
                    int year = (args != null && args.has("year")) ? args.get("year").asInt(now.getYear()) : now.getYear();
                    boolean companyWide = user.getRole() == Role.CEO || user.getRole() == Role.ADMIN;
                    String askedDept = args != null ? args.path("departmentName").asText("").trim() : "";
                    Department target = askedDept.isEmpty() ? null
                            : departmentRepository.findFirstByTenPhongContainingIgnoreCase(askedDept).orElse(null);
                    if (!askedDept.isEmpty() && target == null) {
                        result.put("status", "error");
                        result.put("message", "Không tìm thấy phòng ban phù hợp với từ khóa: " + askedDept);
                        return result;
                    }
                    if (target != null && !companyWide && !target.getId().equals(user.getDepartmentId())) {
                        result.put("status", "access_denied");
                        result.put("message", "Người dùng không có quyền xem báo cáo lương của phòng ban này.");
                        return result;
                    }
                    if (companyWide && target == null) {
                        result.put("status", "success");
                        result.put("month", month);
                        result.put("year", year);
                        fallbackService.appendCompanyPayrollStatus(result.putArray("departments"), month, year);
                        return result;
                    }
                    Long payrollDeptId = target != null ? target.getId() : user.getDepartmentId();
                    if (payrollDeptId == null) {
                        result.put("status", "error");
                        result.put("message", "Tài khoản chưa gắn phòng ban cụ thể.");
                        return result;
                    }
                    if (target != null) result.put("departmentName", target.getTenPhong());
                    List<PayrollReport> reports = payrollReportRepository
                            .findByDepartmentIdAndMonthAndYearAndReportLevel(payrollDeptId, month, year, "DEPARTMENT");
                    PayrollReport report = reports.isEmpty() ? null : reports.get(0);
                    result.put("status", "success");
                    result.put("month", month);
                    result.put("year", year);
                    result.put("reportStatus", report == null ? "Chưa có báo cáo nào được tạo" : report.getStatus());
                    if (report != null) {
                        result.put("reportStatusVi", HrmAiFallbackService.translatePayrollStatus(report.getStatus()));
                    }
                }
                case "get_all_departments" -> {
                    List<Department> depts = departmentRepository.findAll();
                    result.put("status", "success");
                    result.put("count", depts.size());
                    ArrayNode deptArray = result.putArray("departments");
                    for (Department d : depts) {
                        deptArray.add(d.getTenPhong());
                    }
                }
                case "get_my_attendance_summary" -> {
                    if (!mode.isPersonalDataAllowed()) {
                        result.put("status", "access_denied");
                        result.put("message", "Không thể hiển thị chấm công cá nhân ở chế độ công khai (@AI-pl).");
                        return result;
                    }
                    YearMonth now = YearMonth.now(VN_ZONE);
                    int month = (args != null && args.has("month")) ? args.get("month").asInt(now.getMonthValue()) : now.getMonthValue();
                    int year = (args != null && args.has("year")) ? args.get("year").asInt(now.getYear()) : now.getYear();
                    YearMonth ym = YearMonth.of(year, Math.max(1, Math.min(12, month)));
                    List<Attendance> rows = attendanceRepository.findByEmployeeIdAndDateBetween(
                            user.getId(), ym.atDay(1), ym.atEndOfMonth());
                    result.put("status", "success");
                    result.put("period", String.format("%02d/%d", ym.getMonthValue(), ym.getYear()));
                    result.put("totalDays", rows.size());
                    result.put("presentDays", rows.stream().filter(a -> "PRESENT".equalsIgnoreCase(a.getStatus())).count());
                    result.put("lateDays", rows.stream().filter(a -> "LATE".equalsIgnoreCase(a.getStatus())).count());
                    result.put("absentDays", rows.stream().filter(a -> "ABSENT".equalsIgnoreCase(a.getStatus())).count());
                    result.put("missingCheckoutDays", rows.stream()
                            .filter(a -> a.getTimeIn() != null && a.getTimeOut() == null && !"ABSENT".equalsIgnoreCase(a.getStatus()))
                            .count());
                }
                case "get_my_requests_summary" -> {
                    if (!mode.isPersonalDataAllowed()) {
                        result.put("status", "access_denied");
                        result.put("message", "Không thể hiển thị đơn từ cá nhân ở chế độ công khai (@AI-pl).");
                        return result;
                    }
                    List<EmployeeRequest> reqs = employeeRequestRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
                    result.put("status", "success");
                    result.put("total", reqs.size());
                    result.put("pending", reqs.stream().filter(r -> r.getStatus() == RequestStatus.PENDING || r.getStatus() == RequestStatus.FORWARDED).count());
                    result.put("approved", reqs.stream().filter(r -> r.getStatus() == RequestStatus.APPROVED).count());
                    result.put("rejected", reqs.stream().filter(r -> r.getStatus() == RequestStatus.REJECTED).count());
                }
                case "get_my_projects_and_tasks" -> {
                    if (!mode.isPersonalDataAllowed()) {
                        result.put("status", "access_denied");
                        result.put("message", "Không thể hiển thị nhiệm vụ cá nhân ở chế độ công khai (@AI-pl).");
                        return result;
                    }
                    List<TechProject> projects = techProjectRepository.findProjectsByMemberUserId(user.getId());
                    List<TechMilestoneTask> tasks = taskRepository.findByAssigneeIdOrderByDueDateAscIdDesc(user.getId());
                    result.put("status", "success");
                    result.put("projectCount", projects.size());
                    ArrayNode pArr = result.putArray("projects");
                    projects.stream().limit(5).forEach(p -> pArr.add("[" + p.getProjectCode() + "] " + p.getProjectName() + " (" + p.getStatus() + ")"));
                    result.put("todoTasks", tasks.stream().filter(t -> "TODO".equalsIgnoreCase(t.getStatus())).count());
                    result.put("inProgressTasks", tasks.stream().filter(t -> "IN_PROGRESS".equalsIgnoreCase(t.getStatus())).count());
                    result.put("inReviewTasks", tasks.stream().filter(t -> "IN_REVIEW".equalsIgnoreCase(t.getStatus())).count());
                    result.put("doneTasks", tasks.stream().filter(t -> "DONE".equalsIgnoreCase(t.getStatus())).count());
                    if (projects.isEmpty() && fallbackService.canViewTechPortfolio(user)
                            && (user.getRole() == Role.TRUONG_PHONG || user.getRole() == Role.GIAM_DOC_PHONG_BAN
                                    || user.getRole() == Role.CEO || user.getRole() == Role.ADMIN)) {
                        result.put("hint", "Đây chỉ là dự án gán trực tiếp cho cá nhân. Người dùng là cấp quản lý/điều hành — để xem tổng số dự án của Phòng Công nghệ, HÃY gọi thêm hàm get_tech_projects_portfolio.");
                    }
                }
                case "get_tech_projects_portfolio" -> {
                    if (!fallbackService.canViewTechPortfolio(user)) {
                        result.put("status", "access_denied");
                        result.put("message", "Chỉ nhân sự Phòng Công nghệ, CEO và Admin mới có quyền xem danh mục dự án công nghệ.");
                        return result;
                    }
                    List<TechProject> all = techProjectRepository.findAllByOrderByCreatedAtDesc();
                    result.put("status", "success");
                    result.put("totalProjects", all.size());
                    result.put("inProgressCount", all.stream().filter(p -> p.getStatus() == ProjectStatus.IN_PROGRESS).count());
                    result.put("planningCount", all.stream().filter(p -> p.getStatus() == ProjectStatus.PLANNING).count());
                    result.put("maintenanceCount", all.stream().filter(p -> p.getStatus() == ProjectStatus.MAINTENANCE).count());
                    result.put("completedCount", all.stream().filter(p -> p.getStatus() == ProjectStatus.COMPLETED).count());
                    result.put("pausedCount", all.stream().filter(p -> p.getStatus() == ProjectStatus.PAUSED).count());
                    result.put("clientProjectsCount", all.stream().filter(p -> p.getProjectType() == ProjectType.CLIENT).count());
                    result.put("internalProjectsCount", all.stream().filter(p -> p.getProjectType() == ProjectType.INTERNAL).count());
                    result.put("pendingStaffingRequests", staffingRequestRepository.countByStatus(TechStaffingRequestStatus.PENDING));

                    ArrayNode arr = result.putArray("projects");
                    for (TechProject p : all) {
                        List<TechProjectMember> activeMembers = techProjectMemberRepository.findByProjectIdAndIsActiveTrue(p.getId());
                        String leadName = activeMembers.stream()
                                .filter(m -> m.getProjectRole() == ProjectRole.TECH_LEAD)
                                .findFirst()
                                .flatMap(m -> userRepository.findById(m.getUserId()))
                                .map(User::getHoTen)
                                .orElse("Chưa chỉ định");
                        ObjectNode pNode = arr.addObject();
                        pNode.put("projectCode", p.getProjectCode());
                        pNode.put("projectName", p.getProjectName());
                        pNode.put("status", p.getStatus() != null ? p.getStatus().name() : "");
                        pNode.put("statusVi", switch (p.getStatus() != null ? p.getStatus() : ProjectStatus.PLANNING) {
                            case IN_PROGRESS -> "Đang phát triển / Đang triển khai";
                            case PLANNING -> "Lên kế hoạch";
                            case MAINTENANCE -> "Bảo trì";
                            case COMPLETED -> "Hoàn thành";
                            case PAUSED -> "Tạm dừng";
                        });
                        pNode.put("projectType", p.getProjectType() != null ? p.getProjectType().name() : "");
                        pNode.put("activeMemberCount", activeMembers.size());
                        pNode.put("techLeadName", leadName);
                        if (p.getStartDate() != null) pNode.put("startDate", p.getStartDate().toString());
                        if (p.getEndDate() != null) pNode.put("endDate", p.getEndDate().toString());
                    }
                }
                case "get_tech_project_detail" -> {
                    String query = (args != null && args.has("projectQuery")) ? args.get("projectQuery").asText("").trim() : "";
                    String normQ = HrmAiFallbackService.normalize(query);
                    TechProject target = techProjectRepository.findAllByOrderByCreatedAtDesc().stream()
                            .filter(p -> {
                                String code = HrmAiFallbackService.normalize(p.getProjectCode());
                                String name = HrmAiFallbackService.normalize(p.getProjectName());
                                return (!code.isEmpty() && (code.contains(normQ) || normQ.contains(code)))
                                        || (!name.isEmpty() && (name.contains(normQ) || normQ.contains(name)));
                            })
                            .findFirst()
                            .orElse(null);
                    if (target == null) {
                        result.put("status", "error");
                        result.put("message", "Không tìm thấy dự án phù hợp với từ khóa: " + query);
                        return result;
                    }
                    if (!fallbackService.canViewTechProject(user, target.getId())) {
                        result.put("status", "access_denied");
                        result.put("message", "Bạn không có quyền xem chi tiết dự án này.");
                        return result;
                    }
                    populateProjectOverviewJson(result, target, techProjectMemberRepository.findByProjectIdAndIsActiveTrue(target.getId()).size());
                }
                case "get_department_attendance_summary" -> {
                    boolean isMgr = user.getRole() == Role.TRUONG_PHONG || user.getRole() == Role.GIAM_DOC_PHONG_BAN
                            || user.getRole() == Role.CEO || user.getRole() == Role.ADMIN;
                    if (!isMgr) {
                        result.put("status", "access_denied");
                        result.put("message", "Chỉ cấp Quản lý, Giám đốc hoặc CEO mới xem được tổng hợp chấm công phòng ban.");
                        return result;
                    }
                    LocalDate today = LocalDate.now(VN_ZONE);
                    result.put("status", "success");
                    result.put("date", today.toString());
                    AttendanceDaySummary att = fallbackService.summarizeAttendance(user.getDepartmentId(), today);
                    result.put("scope", user.getDepartmentId() != null ? "Phòng ban của người hỏi" : "Toàn công ty");
                    result.put("isWorkingDay", att.workingDay());
                    result.put("totalEmployees", att.totalEmployees());
                    result.put("presentOrLateCount", att.presentOrLate());
                    result.put("onTimeCount", att.present());
                    result.put("lateCount", att.late());
                    result.put("onLeaveCount", att.onLeave());
                    result.put("absentCount", att.absent());
                    result.put("note", att.note());
                    if (user.getDepartmentId() != null) {
                        result.put("pendingExceptionsCount", attendanceRepository.countByExceptionStatusAndDepartmentId("PENDING", user.getDepartmentId()));
                    }
                }
                case "get_department_pending_requests" -> {
                    boolean isMgr = user.getRole() == Role.TRUONG_PHONG || user.getRole() == Role.GIAM_DOC_PHONG_BAN
                            || user.getRole() == Role.CEO || user.getRole() == Role.ADMIN;
                    if (!isMgr || !mode.isPersonalDataAllowed()) {
                        result.put("status", "access_denied");
                        result.put("message", "Không có quyền xem danh sách đơn từ chờ duyệt ở chế độ này.");
                        return result;
                    }
                    List<EmployeeRequest> pending;
                    if (user.getRole() == Role.CEO || user.getRole() == Role.ADMIN) {
                        pending = employeeRequestRepository.findByStatusWithUser(RequestStatus.PENDING);
                    } else if (user.getDepartmentId() != null) {
                        List<Long> deptUids = userRepository.findByDepartmentId(user.getDepartmentId()).stream().map(User::getId).toList();
                        pending = deptUids.isEmpty() ? List.of()
                                : employeeRequestRepository.findByUserIdInOrderByCreatedAtDesc(deptUids).stream()
                                        .filter(r -> r.getStatus() == RequestStatus.PENDING || r.getStatus() == RequestStatus.FORWARDED)
                                        .toList();
                    } else {
                        pending = List.of();
                    }
                    result.put("status", "success");
                    result.put("pendingCount", pending.size());
                    ArrayNode items = result.putArray("items");
                    for (EmployeeRequest r : pending.stream().limit(5).toList()) {
                        ObjectNode n = items.addObject();
                        n.put("employeeName", r.getUser() != null ? r.getUser().getHoTen() : "Nhân viên");
                        n.put("requestType", r.getRequestType() != null ? r.getRequestType().name() : "");
                        n.put("startDate", r.getStartDate() != null ? r.getStartDate().toString() : "");
                        n.put("endDate", r.getEndDate() != null ? r.getEndDate().toString() : "");
                    }
                }
                case "get_staffing_and_recruitment_status" -> {
                    boolean isMgr = user.getRole() == Role.TRUONG_PHONG || user.getRole() == Role.GIAM_DOC_PHONG_BAN
                            || user.getRole() == Role.CEO || user.getRole() == Role.ADMIN;
                    if (!isMgr) {
                        result.put("status", "access_denied");
                        result.put("message", "Chỉ cấp Quản lý, Giám đốc hoặc CEO mới xem được tổng hợp tuyển dụng & xin cấp nhân sự.");
                        return result;
                    }
                    result.put("status", "success");
                    if (fallbackService.canViewTechPortfolio(user)) {
                        result.put("pendingStaffingRequests", staffingRequestRepository.countByStatus(TechStaffingRequestStatus.PENDING));
                    }
                    List<JobRequisition> reqs = (user.getRole() == Role.CEO || user.getRole() == Role.ADMIN)
                            ? jobRequisitionRepository.findAll()
                            : (user.getDepartmentId() != null ? jobRequisitionRepository.findByDepartmentId(user.getDepartmentId()) : List.of());
                    result.put("totalRequisitions", reqs.size());
                    result.put("pendingRequisitions", reqs.stream().filter(r -> r.getStatus() == JobRequisitionStatus.PENDING_APPROVAL).count());
                    result.put("approvedRequisitions", reqs.stream().filter(r -> r.getStatus() == JobRequisitionStatus.APPROVED).count());
                    putCandidateCounts(result, user);
                }
                case "get_project_group_overview" -> {
                    if (group == null || group.getTechProjectId() == null) {
                        result.put("status", "error");
                        result.put("message", "Nhóm hiện tại không liên kết dự án công nghệ.");
                        return result;
                    }
                    TechProject project = techProjectRepository.findById(group.getTechProjectId()).orElse(null);
                    if (project == null) {
                        result.put("status", "error");
                        result.put("message", "Không tìm thấy dự án liên kết.");
                        return result;
                    }
                    populateProjectOverviewJson(result, project, chatGroupMemberRepository.countByGroupId(group.getId()));
                }
                default -> {
                    result.put("status", "error");
                    result.put("message", "Unknown function: " + functionName);
                }
            }
        } catch (Exception e) {
            result.put("status", "error");
            result.put("message", "Lỗi thực thi truy vấn dữ liệu: " + e.getMessage());
        }
        return result;
    }

    private void populateProjectOverviewJson(ObjectNode result, TechProject project, long memberCount) {
        List<TechProjectSprint> sprints = sprintRepository.findByProjectIdOrderBySprintNumberAsc(project.getId());
        List<TechProjectMilestone> milestones = milestoneRepository.findByProjectIdOrderByDueDateAscIdAsc(project.getId());
        List<TechMilestoneTask> tasks = taskRepository.findByProjectIdOrderByMilestoneIdAscIdAsc(project.getId());
        List<TechProjectMember> activeMembers = techProjectMemberRepository.findByProjectIdAndIsActiveTrue(project.getId());
        String techLeadName = activeMembers.stream()
                .filter(m -> m.getProjectRole() == ProjectRole.TECH_LEAD)
                .findFirst()
                .flatMap(m -> userRepository.findById(m.getUserId()))
                .map(User::getHoTen)
                .orElse("Chưa chỉ định");

        result.put("status", "success");
        result.put("projectCode", project.getProjectCode());
        result.put("projectName", project.getProjectName());
        result.put("projectStatus", project.getStatus() != null ? project.getStatus().name() : "");
        result.put("techLeadName", techLeadName);
        if (project.getStartDate() != null) result.put("projectStartDate", project.getStartDate().toString());
        if (project.getEndDate() != null) result.put("projectEndDate", project.getEndDate().toString());
        result.put("memberCount", memberCount);
        result.put("sprintCount", sprints.size());
        result.put("milestoneCount", milestones.size());
        result.put("completedMilestones", milestones.stream().filter(m -> m.getStatus() == MilestoneStatus.COMPLETED).count());
        result.put("todoTasks", tasks.stream().filter(t -> "TODO".equalsIgnoreCase(t.getStatus())).count());
        result.put("inProgressTasks", tasks.stream().filter(t -> "IN_PROGRESS".equalsIgnoreCase(t.getStatus())).count());
        result.put("inReviewTasks", tasks.stream().filter(t -> "IN_REVIEW".equalsIgnoreCase(t.getStatus())).count());
        result.put("doneTasks", tasks.stream().filter(t -> "DONE".equalsIgnoreCase(t.getStatus())).count());

        // Chi tiết Sprint hiện tại (để trả lời chính xác "đang làm tới Sprint mấy, hạn chót bàn giao ngày nào")
        TechProjectSprint currentSprint = pickCurrentSprint(sprints);
        if (currentSprint != null) {
            ObjectNode curNode = result.putObject("currentSprint");
            curNode.put("sprintNumber", currentSprint.getSprintNumber() != null ? currentSprint.getSprintNumber() : 0);
            curNode.put("sprintCode", currentSprint.getSprintCode() != null ? currentSprint.getSprintCode() : "");
            curNode.put("name", currentSprint.getName() != null ? currentSprint.getName() : "");
            curNode.put("status", currentSprint.getStatus() != null ? currentSprint.getStatus() : "");
            curNode.put("statusVi", HrmAiFallbackService.translateSprintStatus(currentSprint.getStatus()));
            if (currentSprint.getStartDate() != null) curNode.put("startDate", currentSprint.getStartDate().toString());
            if (currentSprint.getEndDate() != null) curNode.put("endDate", currentSprint.getEndDate().toString());
            if (currentSprint.getPlannedEffortDays() != null) curNode.put("plannedEffortDays", currentSprint.getPlannedEffortDays().doubleValue());
        }

        // Danh sách toàn bộ các Sprint trong lộ trình
        ArrayNode sprintArr = result.putArray("sprints");
        for (TechProjectSprint sp : sprints) {
            ObjectNode spNode = sprintArr.addObject();
            spNode.put("sprintNumber", sp.getSprintNumber() != null ? sp.getSprintNumber() : 0);
            spNode.put("sprintCode", sp.getSprintCode() != null ? sp.getSprintCode() : "");
            spNode.put("name", sp.getName() != null ? sp.getName() : "");
            spNode.put("status", sp.getStatus() != null ? sp.getStatus() : "");
            spNode.put("statusVi", HrmAiFallbackService.translateSprintStatus(sp.getStatus()));
            if (sp.getStartDate() != null) spNode.put("startDate", sp.getStartDate().toString());
            if (sp.getEndDate() != null) spNode.put("endDate", sp.getEndDate().toString());
            long spMsTotal = milestones.stream().filter(m -> sp.getId().equals(m.getSprintId())).count();
            long spMsDone = milestones.stream().filter(m -> sp.getId().equals(m.getSprintId()) && m.getStatus() == MilestoneStatus.COMPLETED).count();
            spNode.put("milestoneCompleted", spMsDone);
            spNode.put("milestoneTotal", spMsTotal);
        }

        // Danh sách các Milestone quan trọng (tối đa 10 mốc gần nhất / chưa xong)
        ArrayNode msArr = result.putArray("milestones");
        milestones.stream().limit(10).forEach(m -> {
            ObjectNode mNode = msArr.addObject();
            mNode.put("title", m.getTitle() != null ? m.getTitle() : "");
            mNode.put("status", m.getStatus() != null ? m.getStatus().name() : "");
            mNode.put("completionPercent", m.getCompletionPercent() != null ? m.getCompletionPercent() : 0);
            mNode.put("weightPercent", m.getWeightPercent() != null ? m.getWeightPercent() : 0);
            if (m.getDueDate() != null) mNode.put("dueDate", m.getDueDate().toString());
        });
    }

    private TechProjectSprint pickCurrentSprint(List<TechProjectSprint> sprints) {
        if (sprints == null || sprints.isEmpty()) return null;
        return sprints.stream()
                .filter(s -> "IN_PROGRESS".equalsIgnoreCase(s.getStatus()) || "REWORK_REQUIRED".equalsIgnoreCase(s.getStatus()))
                .findFirst()
                .or(() -> sprints.stream()
                        .filter(s -> "HANDED_OVER_TO_SALES".equalsIgnoreCase(s.getStatus()) || "SUBMITTED_TO_CLIENT".equalsIgnoreCase(s.getStatus()))
                        .findFirst())
                .or(() -> sprints.stream()
                        .filter(s -> "PLANNED".equalsIgnoreCase(s.getStatus()))
                        .findFirst())
                .orElse(sprints.get(sprints.size() - 1));
    }

    private float[] parseEmbedding(String embeddingJsonStr) {
        if (embeddingJsonStr == null || embeddingJsonStr.isEmpty()) return null;
        try {
            JsonNode arrayNode = objectMapper.readTree(embeddingJsonStr);
            if (arrayNode.isArray()) {
                float[] result = new float[arrayNode.size()];
                for (int i = 0; i < arrayNode.size(); i++) {
                    result[i] = (float) arrayNode.get(i).asDouble();
                }
                return result;
            }
        } catch (Exception e) {
            log.debug("Lỗi parse array float từ JSON embedding: {}", e.getMessage());
        }
        return null;
    }

    private double cosineSimilarity(float[] vectorA, float[] vectorB) {
        if (vectorA == null || vectorB == null || vectorA.length != vectorB.length) return 0.0;
        double dotProduct = 0.0;
        double normA = 0.0;
        double normB = 0.0;
        for (int i = 0; i < vectorA.length; i++) {
            dotProduct += vectorA[i] * vectorB[i];
            normA += vectorA[i] * vectorA[i];
            normB += vectorB[i] * vectorB[i];
        }
        if (normA == 0.0 || normB == 0.0) return 0.0;
        return dotProduct / (Math.sqrt(normA) * Math.sqrt(normB));
    }
}
