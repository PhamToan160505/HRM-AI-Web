package com.hrm.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.chat.entity.*;
import com.hrm.chat.repository.*;
import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.entity.User;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.config.RedisConfig;
import com.hrm.exception.AppException;
import com.hrm.notification.service.NotificationService;
import com.hrm.recruitment.service.CloudinaryService;
import com.hrm.tech.entity.ProjectRole;
import com.hrm.tech.entity.TechProjectMember;
import com.hrm.tech.repository.TechProjectMemberRepository;
import com.hrm.tech.security.TechAccess;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ChatWorkspaceService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    public static final long MAX_ATTACHMENT_SIZE = 15L * 1024L * 1024L; // 15 MB

    private static final Set<String> IMAGE_EXTS = Set.of("png", "jpg", "jpeg", "gif", "webp");
    private static final Set<String> FILE_EXTS = Set.of(
            "pdf", "doc", "docx", "xls", "xlsx", "csv", "ppt", "pptx",
            "txt", "md", "json", "yaml", "yml", "sql", "zip", "rar", "7z"
    );
    private static final Set<String> BLOCKED_EXTS = Set.of(
            "exe", "bat", "cmd", "sh", "ps1", "js", "mjs", "jsp", "php", "jar", "war", "msi", "dll", "vbs", "com"
    );
    private static final Pattern URL_PATTERN = Pattern.compile("(https?://[^\\s<>\"')]+)", Pattern.CASE_INSENSITIVE);

    private final ChatGroupRepository chatGroupRepository;
    private final ChatGroupMemberRepository chatGroupMemberRepository;
    private final GroupMessageRepository groupMessageRepository;
    private final GroupMessageReactionRepository reactionRepository;
    private final GroupPollRepository pollRepository;
    private final GroupPollOptionRepository pollOptionRepository;
    private final GroupPollVoteRepository pollVoteRepository;
    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final TechProjectMemberRepository techProjectMemberRepository;
    private final NotificationService notificationService;
    private final RedisTemplate<String, Object> redisTemplate;
    private final ObjectMapper objectMapper;
    private final CloudinaryService cloudinaryService;

    @Autowired
    public ChatWorkspaceService(
            ChatGroupRepository chatGroupRepository,
            ChatGroupMemberRepository chatGroupMemberRepository,
            GroupMessageRepository groupMessageRepository,
            GroupMessageReactionRepository reactionRepository,
            GroupPollRepository pollRepository,
            GroupPollOptionRepository pollOptionRepository,
            GroupPollVoteRepository pollVoteRepository,
            UserRepository userRepository,
            DepartmentRepository departmentRepository,
            TechProjectMemberRepository techProjectMemberRepository,
            NotificationService notificationService,
            @Autowired(required = false) RedisTemplate<String, Object> redisTemplate,
            ObjectMapper objectMapper,
            @Autowired(required = false) CloudinaryService cloudinaryService) {
        this.chatGroupRepository = chatGroupRepository;
        this.chatGroupMemberRepository = chatGroupMemberRepository;
        this.groupMessageRepository = groupMessageRepository;
        this.reactionRepository = reactionRepository;
        this.pollRepository = pollRepository;
        this.pollOptionRepository = pollOptionRepository;
        this.pollVoteRepository = pollVoteRepository;
        this.userRepository = userRepository;
        this.departmentRepository = departmentRepository;
        this.techProjectMemberRepository = techProjectMemberRepository;
        this.notificationService = notificationService;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.cloudinaryService = cloudinaryService;
    }

    // ─── 1. PHÂN QUYỀN QUẢN TRỊ NHÓM DỰ ÁN ─────────────────────────────────

    public boolean isProjectTechLead(Long techProjectId, Long userId) {
        if (techProjectId == null || userId == null) return false;
        return techProjectMemberRepository.findByProjectIdAndUserIdAndIsActiveTrue(techProjectId, userId)
                .map(m -> m.getProjectRole() == ProjectRole.TECH_LEAD)
                .orElse(false);
    }

    public boolean isTechManagerOrDirector(User user) {
        if (user == null || !Boolean.TRUE.equals(user.getActive()) || user.getDepartmentId() == null) {
            return false;
        }
        if (user.getRole() != Role.TRUONG_PHONG && user.getRole() != Role.GIAM_DOC_PHONG_BAN) {
            return false;
        }
        return departmentRepository.findById(user.getDepartmentId())
                .map(d -> TechAccess.isTechDepartmentName(d.getTenPhong()))
                .orElse(false);
    }

    /**
     * Thêm / Xóa thành viên trên Nhóm Dự án:
     * CHỈ Tech Lead của chính dự án đó, Trưởng phòng Công nghệ, hoặc Giám đốc Công nghệ.
     */
    public boolean canManageGroupMembers(ChatGroup group, User actor) {
        if (group == null || actor == null || group.getType() != ChatGroupType.PROJECT) {
            return false;
        }
        return isProjectTechLead(group.getTechProjectId(), actor.getId()) || isTechManagerOrDirector(actor);
    }

    /**
     * Giải tán nhóm trên Nhóm Dự án:
     * CHỈ Tech Lead của chính dự án đó.
     */
    public boolean canDisbandGroup(ChatGroup group, Long userId) {
        if (group == null || userId == null || group.getType() != ChatGroupType.PROJECT) {
            return false;
        }
        return isProjectTechLead(group.getTechProjectId(), userId);
    }

    // ─── 2. DANH SÁCH NHÓM GIÀU THÔNG TIN (ZALO LEFT PANE) ──────────────────

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getMyGroupsEnriched(Long userId) {
        User currentUser = userRepository.findById(userId).orElse(null);
        List<ChatGroupMember> memberships = chatGroupMemberRepository.findByUserId(userId);
        if (memberships.isEmpty()) return List.of();

        Map<Long, ChatGroupMember> memberByGroup = memberships.stream()
                .collect(Collectors.toMap(ChatGroupMember::getGroupId, Function.identity(), (a, b) -> a));
        List<ChatGroup> groups = chatGroupRepository.findAllById(memberByGroup.keySet());

        List<Map<String, Object>> result = new ArrayList<>();
        for (ChatGroup g : groups) {
            long memberCount = chatGroupMemberRepository.countByGroupId(g.getId());
            ChatGroupMember myMember = memberByGroup.get(g.getId());
            Long lastReadId = myMember != null ? myMember.getLastReadMessageId() : null;

            List<GroupMessage> latestList = groupMessageRepository.findLatestVisibleForUser(
                    g.getId(), userId, PageRequest.of(0, 1));
            GroupMessage latestMsg = latestList.isEmpty() ? null : latestList.get(0);

            long unreadCount = 0L;
            if (latestMsg != null) {
                long effectiveLastRead = lastReadId != null ? lastReadId : 0L;
                unreadCount = groupMessageRepository.countUnreadForUser(g.getId(), userId, effectiveLastRead);
            }

            String latestSenderName = null;
            String latestPreview = null;
            if (latestMsg != null) {
                if (latestMsg.isAi()) {
                    latestSenderName = "Trợ lý AI";
                } else if ("SYSTEM".equalsIgnoreCase(latestMsg.getMessageType())) {
                    latestSenderName = "";
                } else if (latestMsg.getSenderId() != null) {
                    latestSenderName = userRepository.findById(latestMsg.getSenderId())
                            .map(User::getHoTen).orElse("Thành viên");
                }
                latestPreview = buildMessagePreview(latestMsg);
            }

            boolean isPinned = myMember != null && myMember.isPinned();
            String pinnedAtStr = (isPinned && myMember.getPinnedAt() != null)
                    ? myMember.getPinnedAt().toString()
                    : null;

            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", g.getId());
            dto.put("name", g.getName());
            dto.put("type", g.getType().name());
            dto.put("techProjectId", g.getTechProjectId());
            dto.put("memberCount", memberCount);
            dto.put("lastReadMessageId", lastReadId != null ? lastReadId : -1L);
            dto.put("latestMessageId", latestMsg != null ? latestMsg.getId() : -1L);
            dto.put("latestMessageContent", latestPreview);
            dto.put("latestMessageSenderName", latestSenderName);
            dto.put("latestMessageType", latestMsg != null ? latestMsg.getMessageType() : null);
            dto.put("latestMessageAt", latestMsg != null && latestMsg.getCreatedAt() != null
                    ? latestMsg.getCreatedAt().toString()
                    : (g.getCreatedAt() != null ? g.getCreatedAt().toString() : null));
            dto.put("unreadCount", unreadCount);
            dto.put("isPinned", isPinned);
            dto.put("pinnedAt", pinnedAtStr);
            dto.put("canManageMembers", canManageGroupMembers(g, currentUser));
            dto.put("canDisband", canDisbandGroup(g, userId));
            dto.put("canLeave", g.getType() == ChatGroupType.PROJECT);
            result.add(dto);
        }

        // Sắp xếp: Nhóm cá nhân đã ghim luôn lên đầu (mới ghim nhất trước), tiếp theo là nhóm có hoạt động gần nhất
        result.sort((a, b) -> {
            boolean pa = Boolean.TRUE.equals(a.get("isPinned"));
            boolean pb = Boolean.TRUE.equals(b.get("isPinned"));
            if (pa != pb) {
                return pa ? -1 : 1;
            }
            if (pa) {
                String pinA = a.get("pinnedAt") != null ? String.valueOf(a.get("pinnedAt")) : "";
                String pinB = b.get("pinnedAt") != null ? String.valueOf(b.get("pinnedAt")) : "";
                int pinCmp = pinB.compareTo(pinA);
                if (pinCmp != 0) return pinCmp;
            }
            String ta = a.get("latestMessageAt") != null ? String.valueOf(a.get("latestMessageAt")) : "";
            String tb = b.get("latestMessageAt") != null ? String.valueOf(b.get("latestMessageAt")) : "";
            return tb.compareTo(ta);
        });
        return result;
    }

    /**
     * Ghim / Bỏ ghim một nhóm thảo luận trên Dashboard của RIÊNG cá nhân người dùng.
     * Chỉ lưu trên bản ghi chat_group_members của (groupId, userId), không ảnh hưởng bất kỳ thành viên nào khác.
     */
    @Transactional
    public Map<String, Object> togglePinGroup(Long groupId, Long userId) {
        requireGroup(groupId);
        ChatGroupMember member = requireMember(groupId, userId);

        boolean nextPinned = !member.isPinned();
        member.setPinned(nextPinned);
        member.setPinnedAt(nextPinned ? LocalDateTime.now(VN_ZONE) : null);
        chatGroupMemberRepository.save(member);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("groupId", groupId);
        res.put("isPinned", nextPinned);
        res.put("pinnedAt", member.getPinnedAt() != null ? member.getPinnedAt().toString() : null);
        return res;
    }

    // ─── 3. TIN NHẮN GIÀU DỮ LIỆU (REPLY, REACTIONS, POLL, PIN, MEDIA) ──────

    @Transactional(readOnly = true)
    public Page<Map<String, Object>> getEnrichedMessagesPage(Long groupId, Long userId, int page, int size) {
        requireMember(groupId, userId);
        Page<GroupMessage> pageRes = groupMessageRepository.findGroupMessagesForUser(
                groupId, userId, PageRequest.of(page, size));
        List<Map<String, Object>> enriched = enrichMessages(pageRes.getContent(), userId);
        Map<Long, Map<String, Object>> byId = enriched.stream()
                .collect(Collectors.toMap(m -> ((Number) m.get("id")).longValue(), Function.identity(), (a, b) -> a));
        return pageRes.map(m -> byId.get(m.getId()));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getPinnedMessages(Long groupId, Long userId) {
        requireMember(groupId, userId);
        List<GroupMessage> pinned = groupMessageRepository.findPinnedMessagesForUser(groupId, userId);
        return enrichMessages(pinned, userId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> searchMessages(Long groupId, Long userId, String keyword) {
        requireMember(groupId, userId);
        if (keyword == null || keyword.trim().isEmpty()) return List.of();
        List<GroupMessage> found = groupMessageRepository.searchMessagesForUser(
                groupId, userId, keyword.trim(), PageRequest.of(0, 40));
        return enrichMessages(found, userId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getGroupMedia(Long groupId, Long userId) {
        requireMember(groupId, userId);
        List<GroupMessage> candidates = groupMessageRepository.findMediaCandidateMessages(
                groupId, userId, PageRequest.of(0, 300));

        Set<Long> senderIds = candidates.stream()
                .map(GroupMessage::getSenderId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> senderNames = senderIds.isEmpty() ? Map.of()
                : userRepository.findAllById(senderIds).stream()
                        .collect(Collectors.toMap(User::getId, User::getHoTen));

        List<Map<String, Object>> images = new ArrayList<>();
        List<Map<String, Object>> files = new ArrayList<>();
        List<Map<String, Object>> links = new ArrayList<>();

        for (GroupMessage m : candidates) {
            String senderName = m.getSenderId() != null
                    ? senderNames.getOrDefault(m.getSenderId(), "Thành viên")
                    : (m.isAi() ? "Trợ lý AI" : "Hệ thống");
            String createdAt = m.getCreatedAt() != null ? m.getCreatedAt().toString() : null;

            if ("IMAGE".equalsIgnoreCase(m.getMessageType()) && m.getAttachmentUrl() != null) {
                Map<String, Object> img = new LinkedHashMap<>();
                img.put("messageId", m.getId());
                img.put("url", m.getAttachmentUrl());
                img.put("name", m.getAttachmentName() != null ? m.getAttachmentName() : "image");
                img.put("size", m.getAttachmentSize());
                img.put("senderName", senderName);
                img.put("createdAt", createdAt);
                images.add(img);
            } else if ("FILE".equalsIgnoreCase(m.getMessageType()) && m.getAttachmentUrl() != null) {
                Map<String, Object> f = new LinkedHashMap<>();
                f.put("messageId", m.getId());
                f.put("url", m.getAttachmentUrl());
                f.put("name", m.getAttachmentName() != null ? m.getAttachmentName() : "file");
                f.put("type", m.getAttachmentType());
                f.put("size", m.getAttachmentSize());
                f.put("senderName", senderName);
                f.put("createdAt", createdAt);
                files.add(f);
            }

            if (m.getContent() != null && !m.getContent().isBlank()) {
                Matcher matcher = URL_PATTERN.matcher(m.getContent());
                while (matcher.find()) {
                    String rawUrl = matcher.group(1).replaceAll("[.,;!?]+$", "");
                    Map<String, Object> lk = new LinkedHashMap<>();
                    lk.put("messageId", m.getId());
                    lk.put("url", rawUrl);
                    lk.put("senderName", senderName);
                    lk.put("createdAt", createdAt);
                    links.add(lk);
                }
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("images", images);
        res.put("files", files);
        res.put("links", links);
        return res;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> enrichSingleMessage(GroupMessage msg, Long viewerId) {
        List<Map<String, Object>> list = enrichMessages(List.of(msg), viewerId);
        return list.isEmpty() ? Map.of() : list.get(0);
    }

    public List<Map<String, Object>> enrichMessages(List<GroupMessage> messages, Long viewerId) {
        if (messages == null || messages.isEmpty()) return List.of();

        List<Long> msgIds = messages.stream().map(GroupMessage::getId).filter(Objects::nonNull).toList();
        Set<Long> replyIds = messages.stream().map(GroupMessage::getReplyToMessageId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, GroupMessage> replyMap = replyIds.isEmpty() ? Map.of()
                : groupMessageRepository.findAllById(replyIds).stream()
                        .collect(Collectors.toMap(GroupMessage::getId, Function.identity()));

        List<GroupMessageReaction> allReactions = msgIds.isEmpty() ? List.of() : reactionRepository.findByMessageIdIn(msgIds);
        Map<Long, List<GroupMessageReaction>> reactionsByMsg = allReactions.stream()
                .collect(Collectors.groupingBy(GroupMessageReaction::getMessageId));

        List<GroupPoll> polls = msgIds.isEmpty() ? List.of() : pollRepository.findByMessageIdIn(msgIds);
        Map<Long, GroupPoll> pollByMsgId = polls.stream()
                .collect(Collectors.toMap(GroupPoll::getMessageId, Function.identity(), (a, b) -> a));
        List<Long> pollIds = polls.stream().map(GroupPoll::getId).toList();
        Map<Long, List<GroupPollOption>> optionsByPoll = pollIds.isEmpty() ? Map.of()
                : pollOptionRepository.findByPollIdInOrderBySortOrderAscIdAsc(pollIds).stream()
                        .collect(Collectors.groupingBy(GroupPollOption::getPollId));
        Map<Long, List<GroupPollVote>> votesByPoll = pollIds.isEmpty() ? Map.of()
                : pollVoteRepository.findByPollIdIn(pollIds).stream()
                        .collect(Collectors.groupingBy(GroupPollVote::getPollId));

        // Gom toàn bộ userId cần lookup 1 lần
        Set<Long> userIds = new HashSet<>();
        for (GroupMessage m : messages) {
            if (m.getSenderId() != null) userIds.add(m.getSenderId());
            if (m.getPinnedBy() != null) userIds.add(m.getPinnedBy());
        }
        for (GroupMessage rm : replyMap.values()) {
            if (rm.getSenderId() != null) userIds.add(rm.getSenderId());
        }
        for (GroupMessageReaction r : allReactions) userIds.add(r.getUserId());
        for (GroupPoll p : polls) userIds.add(p.getCreatedBy());
        for (List<GroupPollVote> vs : votesByPoll.values()) {
            for (GroupPollVote v : vs) userIds.add(v.getUserId());
        }

        Map<Long, User> userMap = userIds.isEmpty() ? Map.of()
                : userRepository.findAllById(userIds).stream().collect(Collectors.toMap(User::getId, Function.identity()));
        Set<Long> deptIds = userMap.values().stream().map(User::getDepartmentId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> deptMap = deptIds.isEmpty() ? Map.of()
                : departmentRepository.findAllById(deptIds).stream().collect(Collectors.toMap(Department::getId, Department::getTenPhong));

        List<Map<String, Object>> result = new ArrayList<>();
        for (GroupMessage m : messages) {
            User sender = m.getSenderId() != null ? userMap.get(m.getSenderId()) : null;
            User pinner = m.getPinnedBy() != null ? userMap.get(m.getPinnedBy()) : null;
            String senderRoleDisplay = sender != null ? formatUserRoleDisplay(sender, deptMap) : (m.isAi() ? "AI Assistant" : "");

            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", m.getId());
            dto.put("groupId", m.getGroupId());
            dto.put("senderId", m.getSenderId() != null ? m.getSenderId() : -1L);
            dto.put("senderName", sender != null ? sender.getHoTen()
                    : (m.isAi() ? "Trợ lý AI" : ("SYSTEM".equalsIgnoreCase(m.getMessageType()) ? "Hệ thống" : "Thành viên")));
            dto.put("senderRole", senderRoleDisplay);
            dto.put("senderAvatar", sender != null && sender.getAvatarUrl() != null ? sender.getAvatarUrl() : "");
            dto.put("privateUserId", m.getPrivateUserId() != null ? m.getPrivateUserId() : -1L);
            dto.put("isAi", m.isAi());
            dto.put("messageType", m.getMessageType() != null ? m.getMessageType() : "TEXT");
            dto.put("isRecalled", m.isRecalled());
            dto.put("content", m.isRecalled() ? "Tin nhắn đã bị thu hồi" : m.getContent());
            dto.put("attachmentUrl", m.isRecalled() ? null : m.getAttachmentUrl());
            dto.put("attachmentName", m.isRecalled() ? null : m.getAttachmentName());
            dto.put("attachmentType", m.isRecalled() ? null : m.getAttachmentType());
            dto.put("attachmentSize", m.isRecalled() ? null : m.getAttachmentSize());
            dto.put("isPinned", !m.isRecalled() && m.isPinned());
            dto.put("pinnedBy", m.getPinnedBy());
            dto.put("pinnedByName", pinner != null ? pinner.getHoTen() : null);
            dto.put("pinnedAt", m.getPinnedAt() != null ? m.getPinnedAt().toString() : null);
            dto.put("createdAt", m.getCreatedAt() != null ? m.getCreatedAt().toString() : null);

            if (m.getReplyToMessageId() != null && replyMap.containsKey(m.getReplyToMessageId())) {
                GroupMessage rMsg = replyMap.get(m.getReplyToMessageId());
                User rSender = rMsg.getSenderId() != null ? userMap.get(rMsg.getSenderId()) : null;
                Map<String, Object> replyDto = new LinkedHashMap<>();
                replyDto.put("id", rMsg.getId());
                replyDto.put("senderId", rMsg.getSenderId() != null ? rMsg.getSenderId() : -1L);
                replyDto.put("senderName", rSender != null ? rSender.getHoTen() : (rMsg.isAi() ? "Trợ lý AI" : "Thành viên"));
                replyDto.put("messageType", rMsg.getMessageType());
                replyDto.put("isRecalled", rMsg.isRecalled());
                replyDto.put("content", rMsg.isRecalled() ? "Tin nhắn đã bị thu hồi" : buildMessagePreview(rMsg));
                dto.put("replyTo", replyDto);
            } else {
                dto.put("replyTo", null);
            }

            dto.put("reactions", buildReactionsDto(reactionsByMsg.getOrDefault(m.getId(), List.of()), userMap, viewerId));

            GroupPoll poll = pollByMsgId.get(m.getId());
            if (poll != null) {
                dto.put("poll", buildPollDto(
                        poll,
                        optionsByPoll.getOrDefault(poll.getId(), List.of()),
                        votesByPoll.getOrDefault(poll.getId(), List.of()),
                        userMap,
                        viewerId
                ));
            } else {
                dto.put("poll", null);
            }

            result.add(dto);
        }
        return result;
    }

    // ─── 4. UPLOAD ẢNH / TỆP ĐÍNH KÈM AN TOÀN ───────────────────────────────

    public Map<String, Object> uploadAttachment(Long groupId, Long userId, MultipartFile file) {
        requireMember(groupId, userId);
        if (file == null || file.isEmpty()) {
            throw AppException.badRequest("Vui lòng chọn ảnh hoặc tệp tin cần gửi.");
        }
        if (file.getSize() > MAX_ATTACHMENT_SIZE) {
            throw AppException.badRequest("Dung lượng tệp vượt quá giới hạn tối đa 15MB.");
        }

        String originalName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "attachment";
        String ext = "";
        int dot = originalName.lastIndexOf('.');
        if (dot > 0 && dot < originalName.length() - 1) {
            ext = originalName.substring(dot + 1).toLowerCase(Locale.ROOT);
        }
        if (BLOCKED_EXTS.contains(ext)) {
            throw AppException.badRequest("Định dạng tệp ." + ext + " bị cấm tải lên vì lý do an toàn hệ thống.");
        }
        boolean isImage = IMAGE_EXTS.contains(ext)
                || (file.getContentType() != null && file.getContentType().toLowerCase(Locale.ROOT).startsWith("image/") && !ext.equals("svg"));
        if (!isImage && !FILE_EXTS.contains(ext)) {
            throw AppException.badRequest("Định dạng tệp ." + ext + " chưa được hỗ trợ (hỗ trợ ảnh PNG/JPG/WEBP/GIF và tài liệu PDF/DOCX/XLSX/PPTX/ZIP/TXT/MD...).");
        }

        String fileUrl = null;
        try {
            if (cloudinaryService != null) {
                fileUrl = cloudinaryService.uploadFile(file, "chat-attachments");
            }
        } catch (Exception e) {
            log.warn("[ChatUpload] Cloudinary thất bại ({}), lưu cục bộ: {}", e.getMessage(), originalName);
        }

        if (fileUrl == null || fileUrl.isBlank()) {
            try {
                Path uploadDir = Paths.get("uploads", "chat-attachments");
                if (!Files.exists(uploadDir)) Files.createDirectories(uploadDir);
                String safeName = originalName.replaceAll("[^a-zA-Z0-9._-]", "_");
                String storedName = System.currentTimeMillis() + "_" + safeName;
                Files.write(uploadDir.resolve(storedName), file.getBytes());
                fileUrl = "/uploads/chat-attachments/" + storedName;
            } catch (IOException ex) {
                log.error("[ChatUpload] Lưu tệp cục bộ thất bại", ex);
                throw new AppException(HttpStatus.INTERNAL_SERVER_ERROR, "Không thể lưu tệp đính kèm trên máy chủ.");
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("url", fileUrl);
        out.put("name", originalName);
        out.put("contentType", file.getContentType() != null ? file.getContentType() : "application/octet-stream");
        out.put("size", file.getSize());
        out.put("messageType", isImage ? "IMAGE" : "FILE");
        return out;
    }

    // ─── 5. THẢ CẢM XÚC (REACTIONS) & GHIM TIN NHẮN (PIN) ───────────────────

    @Transactional
    public List<Map<String, Object>> toggleReaction(Long groupId, Long messageId, Long userId, String rawEmoji) {
        requireMember(groupId, userId);
        GroupMessage msg = groupMessageRepository.findById(messageId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy tin nhắn."));
        if (!groupId.equals(msg.getGroupId())) {
            throw AppException.badRequest("Tin nhắn không thuộc nhóm này.");
        }
        if (msg.isRecalled()) {
            throw AppException.conflict("Không thể thả cảm xúc cho tin nhắn đã thu hồi.");
        }
        String emoji = rawEmoji != null ? rawEmoji.trim() : "";
        if (emoji.isEmpty() || emoji.length() > 16) {
            throw AppException.badRequest("Biểu cảm không hợp lệ.");
        }

        Optional<GroupMessageReaction> existing = reactionRepository.findByMessageIdAndUserIdAndEmoji(messageId, userId, emoji);
        if (existing.isPresent()) {
            reactionRepository.delete(existing.get());
        } else {
            reactionRepository.save(GroupMessageReaction.builder()
                    .messageId(messageId)
                    .userId(userId)
                    .emoji(emoji)
                    .build());
        }

        List<GroupMessageReaction> current = reactionRepository.findByMessageId(messageId);
        Set<Long> uids = current.stream().map(GroupMessageReaction::getUserId).collect(Collectors.toSet());
        Map<Long, User> userMap = uids.isEmpty() ? Map.of()
                : userRepository.findAllById(uids).stream().collect(Collectors.toMap(User::getId, Function.identity()));
        List<Map<String, Object>> groupedForBroadcast = buildReactionsDto(current, userMap, null);

        Map<String, Object> wsPayload = new LinkedHashMap<>();
        wsPayload.put("type", "REACTION");
        wsPayload.put("groupId", groupId);
        wsPayload.put("messageId", messageId);
        wsPayload.put("reactions", groupedForBroadcast);
        publishRedisChatEvent(wsPayload);

        return buildReactionsDto(current, userMap, userId);
    }

    @Transactional
    public Map<String, Object> togglePinMessage(Long groupId, Long messageId, Long userId) {
        requireMember(groupId, userId);
        User actor = userRepository.findById(userId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy tài khoản."));
        GroupMessage msg = groupMessageRepository.findById(messageId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy tin nhắn."));
        if (!groupId.equals(msg.getGroupId())) {
            throw AppException.badRequest("Tin nhắn không thuộc nhóm này.");
        }
        if (msg.isRecalled() || msg.getPrivateUserId() != null) {
            throw AppException.conflict("Không thể ghim tin nhắn riêng tư hoặc đã thu hồi.");
        }

        boolean nextPinned = !msg.isPinned();
        msg.setPinned(nextPinned);
        msg.setPinnedBy(nextPinned ? userId : null);
        msg.setPinnedAt(nextPinned ? LocalDateTime.now(VN_ZONE) : null);
        groupMessageRepository.save(msg);

        Map<String, Object> wsPin = new LinkedHashMap<>();
        wsPin.put("type", "PIN");
        wsPin.put("groupId", groupId);
        wsPin.put("messageId", messageId);
        wsPin.put("isPinned", nextPinned);
        wsPin.put("pinnedBy", nextPinned ? userId : null);
        wsPin.put("pinnedByName", nextPinned ? actor.getHoTen() : null);
        wsPin.put("pinnedAt", msg.getPinnedAt() != null ? msg.getPinnedAt().toString() : null);
        publishRedisChatEvent(wsPin);

        postSystemMessage(groupId, actor.getHoTen() + (nextPinned ? " đã ghim một tin nhắn quan trọng." : " đã bỏ ghim một tin nhắn."));
        return enrichSingleMessage(msg, userId);
    }

    // ─── 6. BÌNH CHỌN (POLL) REALTIME TRONG NHÓM ────────────────────────────

    @Transactional
    public Map<String, Object> createPoll(Long groupId, Long userId, String question, List<String> options, boolean allowMultiple) {
        requireMember(groupId, userId);
        String cleanQ = question != null ? question.trim() : "";
        if (cleanQ.length() < 3) {
            throw AppException.badRequest("Vui lòng nhập câu hỏi bình chọn (tối thiểu 3 ký tự).");
        }
        List<String> cleanOpts = options == null ? List.of() : options.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
        if (cleanOpts.size() < 2 || cleanOpts.size() > 10) {
            throw AppException.badRequest("Bình chọn cần từ 2 đến 10 lựa chọn hợp lệ.");
        }

        GroupMessage msg = groupMessageRepository.save(GroupMessage.builder()
                .groupId(groupId)
                .senderId(userId)
                .isAi(false)
                .messageType("POLL")
                .content("Bình chọn: " + cleanQ)
                .build());

        GroupPoll poll = pollRepository.save(GroupPoll.builder()
                .groupId(groupId)
                .messageId(msg.getId())
                .question(cleanQ)
                .createdBy(userId)
                .allowMultiple(allowMultiple)
                .isClosed(false)
                .build());

        int idx = 0;
        for (String optText : cleanOpts) {
            pollOptionRepository.save(GroupPollOption.builder()
                    .pollId(poll.getId())
                    .optionText(optText)
                    .sortOrder(idx++)
                    .build());
        }

        // Cập nhật lastRead cho người tạo
        updateMemberReadPointer(groupId, userId, msg.getId());

        Map<String, Object> enriched = enrichSingleMessage(msg, null);
        Map<String, Object> wsPayload = new LinkedHashMap<>(enriched);
        wsPayload.put("type", "CHAT");
        publishRedisChatEvent(wsPayload);

        return enrichSingleMessage(msg, userId);
    }

    @Transactional
    public Map<String, Object> votePoll(Long groupId, Long pollId, Long optionId, Long userId) {
        requireMember(groupId, userId);
        GroupPoll poll = pollRepository.findById(pollId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy cuộc bình chọn."));
        if (!groupId.equals(poll.getGroupId())) {
            throw AppException.badRequest("Bình chọn không thuộc nhóm này.");
        }
        if (poll.isClosed()) {
            throw AppException.conflict("Cuộc bình chọn này đã kết thúc.");
        }

        List<GroupPollOption> options = pollOptionRepository.findByPollIdOrderBySortOrderAscIdAsc(pollId);
        boolean validOpt = options.stream().anyMatch(o -> o.getId().equals(optionId));
        if (!validOpt) {
            throw AppException.badRequest("Lựa chọn không thuộc cuộc bình chọn này.");
        }

        Optional<GroupPollVote> existing = pollVoteRepository.findByOptionIdAndUserId(optionId, userId);
        if (existing.isPresent()) {
            pollVoteRepository.delete(existing.get());
        } else {
            if (!poll.isAllowMultiple()) {
                pollVoteRepository.deleteByPollIdAndUserId(pollId, userId);
            }
            pollVoteRepository.save(GroupPollVote.builder()
                    .pollId(pollId)
                    .optionId(optionId)
                    .userId(userId)
                    .build());
        }

        return broadcastPollUpdate(poll, userId);
    }

    @Transactional
    public Map<String, Object> closePoll(Long groupId, Long pollId, Long userId) {
        requireMember(groupId, userId);
        ChatGroup group = requireGroup(groupId);
        User actor = userRepository.findById(userId).orElseThrow(() -> AppException.notFound("Không tìm thấy tài khoản."));
        GroupPoll poll = pollRepository.findById(pollId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy cuộc bình chọn."));
        if (!groupId.equals(poll.getGroupId())) {
            throw AppException.badRequest("Bình chọn không thuộc nhóm này.");
        }
        if (!userId.equals(poll.getCreatedBy()) && !canManageGroupMembers(group, actor)) {
            throw AppException.forbidden("Chỉ người tạo bình chọn hoặc Quản trị nhóm mới có thể đóng bình chọn.");
        }

        poll.setClosed(true);
        poll.setClosedAt(LocalDateTime.now(VN_ZONE));
        pollRepository.save(poll);
        return broadcastPollUpdate(poll, userId);
    }

    private Map<String, Object> broadcastPollUpdate(GroupPoll poll, Long viewerId) {
        List<GroupPollOption> options = pollOptionRepository.findByPollIdOrderBySortOrderAscIdAsc(poll.getId());
        List<GroupPollVote> votes = pollVoteRepository.findByPollId(poll.getId());
        Set<Long> uids = new HashSet<>();
        uids.add(poll.getCreatedBy());
        for (GroupPollVote v : votes) uids.add(v.getUserId());
        Map<Long, User> userMap = userRepository.findAllById(uids).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        Map<String, Object> broadcastPoll = buildPollDto(poll, options, votes, userMap, null);
        Map<String, Object> ws = new LinkedHashMap<>();
        ws.put("type", "POLL_UPDATED");
        ws.put("groupId", poll.getGroupId());
        ws.put("messageId", poll.getMessageId());
        ws.put("poll", broadcastPoll);
        publishRedisChatEvent(ws);

        return buildPollDto(poll, options, votes, userMap, viewerId);
    }

    // ─── 7. QUẢN TRỊ THÀNH VIÊN: THÊM, XÓA, RỜI NHÓM, GIẢI TÁN NHÓM ────────

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getGroupMembersEnriched(Long groupId, Long viewerId) {
        requireMember(groupId, viewerId);
        ChatGroup group = requireGroup(groupId);
        User viewer = userRepository.findById(viewerId).orElse(null);
        boolean viewerCanManage = canManageGroupMembers(group, viewer);
        boolean viewerIsTechMgr = isTechManagerOrDirector(viewer);

        List<ChatGroupMember> rows = chatGroupMemberRepository.findByGroupId(groupId);
        Set<Long> uids = rows.stream().map(ChatGroupMember::getUserId).collect(Collectors.toSet());
        Map<Long, User> userMap = uids.isEmpty() ? Map.of()
                : userRepository.findAllById(uids).stream().collect(Collectors.toMap(User::getId, Function.identity()));
        Set<Long> deptIds = userMap.values().stream().map(User::getDepartmentId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> deptMap = deptIds.isEmpty() ? Map.of()
                : departmentRepository.findAllById(deptIds).stream().collect(Collectors.toMap(Department::getId, Department::getTenPhong));

        Map<Long, ProjectRole> projectRoleByUser = (group.getType() == ChatGroupType.PROJECT && group.getTechProjectId() != null)
                ? techProjectMemberRepository.findByProjectIdAndIsActiveTrue(group.getTechProjectId()).stream()
                        .collect(Collectors.toMap(TechProjectMember::getUserId, TechProjectMember::getProjectRole, (a, b) -> a))
                : Map.of();

        List<Map<String, Object>> list = new ArrayList<>();
        for (ChatGroupMember m : rows) {
            User u = userMap.get(m.getUserId());
            if (u == null) continue;
            ProjectRole pRole = projectRoleByUser.get(u.getId());
            boolean isLead = pRole == ProjectRole.TECH_LEAD;
            boolean isSup = group.getType() == ChatGroupType.PROJECT && isTechManagerOrDirector(u);
            String deptName = u.getDepartmentId() != null ? deptMap.getOrDefault(u.getDepartmentId(), "") : "";

            String roleDisplay;
            if (group.getType() == ChatGroupType.PROJECT) {
                if (u.getRole() == Role.GIAM_DOC_PHONG_BAN && isSup) {
                    roleDisplay = "Giám đốc Công nghệ • Giám sát";
                } else if (u.getRole() == Role.TRUONG_PHONG && isSup) {
                    roleDisplay = "Trưởng phòng Công nghệ • Giám sát";
                } else if (pRole != null) {
                    roleDisplay = switch (pRole) {
                        case TECH_LEAD -> "Tech Lead dự án";
                        case BACKEND_DEV -> "Backend Developer";
                        case FRONTEND_DEV -> "Frontend Developer";
                        case FULLSTACK_DEV -> "Fullstack Developer";
                        case MOBILE_DEV -> "Mobile Developer";
                        case QA_TESTER -> "QA / Tester";
                        case DEVOPS -> "DevOps Engineer";
                        case UI_UX_DESIGNER -> "UI/UX Designer";
                    };
                } else {
                    roleDisplay = formatUserRoleDisplay(u, deptMap);
                }
            } else {
                roleDisplay = formatUserRoleDisplay(u, deptMap);
            }

            boolean canRemove = viewerCanManage
                    && !u.getId().equals(viewerId)
                    && (!isSup || viewerIsTechMgr)
                    && (!isLead || viewerIsTechMgr);

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("userId", u.getId());
            item.put("hoTen", u.getHoTen());
            item.put("maNhanVien", u.getMaNhanVien());
            item.put("email", u.getEmail());
            item.put("departmentName", deptName);
            item.put("role", roleDisplay);
            item.put("avatarUrl", u.getAvatarUrl() != null ? u.getAvatarUrl() : "");
            item.put("lastReadMessageId", m.getLastReadMessageId() != null ? m.getLastReadMessageId() : -1L);
            item.put("isTechLead", isLead);
            item.put("isSupervisor", isSup);
            item.put("canBeRemoved", canRemove);
            list.add(item);
        }

        // Sắp xếp: Tech Lead -> Giám sát CN -> Thành viên khác
        list.sort(Comparator.comparing((Map<String, Object> m) -> !Boolean.TRUE.equals(m.get("isTechLead")))
                .thenComparing(m -> !Boolean.TRUE.equals(m.get("isSupervisor")))
                .thenComparing(m -> String.valueOf(m.get("hoTen"))));
        return list;
    }

    /**
     * Danh sách TẤT CẢ nhân sự đang hoạt động trong toàn công ty chưa có trong nhóm (cho phép mời Sales/HR/Kế toán/Tech).
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAddableCandidates(Long groupId, Long actorId, String keyword) {
        ChatGroup group = requireGroup(groupId);
        User actor = userRepository.findById(actorId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy tài khoản."));
        if (!canManageGroupMembers(group, actor)) {
            throw AppException.forbidden("Chỉ Tech Lead dự án, Trưởng phòng Công nghệ hoặc Giám đốc Công nghệ mới có quyền thêm thành viên vào nhóm dự án.");
        }

        Set<Long> existingMemberIds = chatGroupMemberRepository.findByGroupId(groupId).stream()
                .map(ChatGroupMember::getUserId).collect(Collectors.toSet());
        Map<Long, String> deptMap = departmentRepository.findAll().stream()
                .collect(Collectors.toMap(Department::getId, Department::getTenPhong));
        String q = keyword != null ? keyword.trim().toLowerCase(Locale.ROOT) : "";

        return userRepository.findAll().stream()
                .filter(u -> Boolean.TRUE.equals(u.getActive()))
                .filter(u -> !existingMemberIds.contains(u.getId()))
                .filter(u -> {
                    if (q.isEmpty()) return true;
                    String deptName = u.getDepartmentId() != null ? deptMap.getOrDefault(u.getDepartmentId(), "") : "";
                    return (u.getHoTen() != null && u.getHoTen().toLowerCase(Locale.ROOT).contains(q))
                            || (u.getMaNhanVien() != null && u.getMaNhanVien().toLowerCase(Locale.ROOT).contains(q))
                            || (u.getEmail() != null && u.getEmail().toLowerCase(Locale.ROOT).contains(q))
                            || deptName.toLowerCase(Locale.ROOT).contains(q);
                })
                .sorted(Comparator.comparing((User u) -> u.getDepartmentId() != null ? deptMap.getOrDefault(u.getDepartmentId(), "zzz") : "zzz")
                        .thenComparing(u -> u.getHoTen() != null ? u.getHoTen() : ""))
                .map(u -> {
                    Map<String, Object> dto = new LinkedHashMap<>();
                    dto.put("userId", u.getId());
                    dto.put("hoTen", u.getHoTen());
                    dto.put("maNhanVien", u.getMaNhanVien());
                    dto.put("email", u.getEmail());
                    dto.put("chucVu", u.getChucVu());
                    dto.put("role", formatUserRoleDisplay(u, deptMap));
                    dto.put("departmentId", u.getDepartmentId());
                    dto.put("departmentName", u.getDepartmentId() != null ? deptMap.getOrDefault(u.getDepartmentId(), "Khác") : "Ban Điều hành");
                    dto.put("avatarUrl", u.getAvatarUrl() != null ? u.getAvatarUrl() : "");
                    return dto;
                })
                .toList();
    }

    @Transactional
    public Map<String, Object> addMembersToGroup(Long groupId, List<Long> userIds, Long actorId) {
        ChatGroup group = requireGroup(groupId);
        User actor = userRepository.findById(actorId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy tài khoản."));
        if (!canManageGroupMembers(group, actor)) {
            throw AppException.forbidden("Chỉ Tech Lead dự án, Trưởng phòng Công nghệ hoặc Giám đốc Công nghệ mới có quyền thêm thành viên.");
        }
        if (userIds == null || userIds.isEmpty()) {
            throw AppException.badRequest("Vui lòng chọn ít nhất 1 nhân sự để thêm vào nhóm.");
        }

        List<User> addedUsers = new ArrayList<>();
        for (Long uid : new LinkedHashSet<>(userIds)) {
            if (uid == null) continue;
            User target = userRepository.findById(uid).orElse(null);
            if (target == null || !Boolean.TRUE.equals(target.getActive())) continue;
            if (chatGroupMemberRepository.findByGroupIdAndUserId(groupId, uid).isEmpty()) {
                chatGroupMemberRepository.save(ChatGroupMember.builder()
                        .groupId(groupId)
                        .userId(uid)
                        .build());
                addedUsers.add(target);
            }
        }

        if (addedUsers.isEmpty()) {
            throw AppException.conflict("Các nhân sự được chọn đã là thành viên của nhóm này.");
        }

        String names = addedUsers.stream().map(User::getHoTen).collect(Collectors.joining(", "));
        postSystemMessage(groupId, actor.getHoTen() + " đã thêm " + names + " vào nhóm.");

        for (User u : addedUsers) {
            sendNotificationSafe(
                    u.getId(),
                    "TECH_PROJECT_CHAT_ADDED",
                    "Bạn được thêm vào nhóm thảo luận: " + group.getName(),
                    actor.getHoTen() + " đã thêm bạn vào nhóm thảo luận " + group.getName() + ".",
                    resolveChatPathForRole(u.getRole()) + "?groupId=" + groupId
            );
        }

        Map<String, Object> ws = new LinkedHashMap<>();
        ws.put("type", "MEMBERS_UPDATED");
        ws.put("groupId", groupId);
        ws.put("action", "ADDED");
        ws.put("memberCount", chatGroupMemberRepository.countByGroupId(groupId));
        publishRedisChatEvent(ws);
        broadcastTechChatTopic("PROJECT_CHAT_MEMBERS_UPDATED", group.getTechProjectId(), groupId);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("addedCount", addedUsers.size());
        res.put("memberCount", chatGroupMemberRepository.countByGroupId(groupId));
        return res;
    }

    @Transactional
    public void removeMemberFromGroup(Long groupId, Long targetUserId, Long actorId) {
        ChatGroup group = requireGroup(groupId);
        User actor = userRepository.findById(actorId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy tài khoản."));
        if (!canManageGroupMembers(group, actor)) {
            throw AppException.forbidden("Chỉ Tech Lead dự án, Trưởng phòng Công nghệ hoặc Giám đốc Công nghệ mới có quyền xóa thành viên khỏi nhóm.");
        }
        if (actorId.equals(targetUserId)) {
            throw AppException.badRequest("Không thể tự xóa chính mình — vui lòng sử dụng nút 'Rời nhóm'.");
        }

        ChatGroupMember targetMember = chatGroupMemberRepository.findByGroupIdAndUserId(groupId, targetUserId)
                .orElseThrow(() -> AppException.notFound("Người dùng này không phải thành viên của nhóm."));
        User target = userRepository.findById(targetUserId).orElse(null);

        boolean actorIsTechMgr = isTechManagerOrDirector(actor);
        if (!actorIsTechMgr && target != null && isTechManagerOrDirector(target)) {
            throw AppException.forbidden("Không thể xóa Giám đốc Công nghệ hoặc Trưởng phòng Công nghệ đang giám sát nhóm.");
        }
        if (!actorIsTechMgr && isProjectTechLead(group.getTechProjectId(), targetUserId)) {
            throw AppException.forbidden("Không thể xóa Tech Lead phụ trách dự án.");
        }

        chatGroupMemberRepository.delete(targetMember);

        String targetName = target != null ? target.getHoTen() : ("Thành viên #" + targetUserId);
        postSystemMessage(groupId, actor.getHoTen() + " đã xóa " + targetName + " khỏi nhóm.");

        if (target != null) {
            sendNotificationSafe(
                    target.getId(),
                    "TECH_PROJECT_CHAT_REMOVED",
                    "Bạn đã được gỡ khỏi nhóm thảo luận: " + group.getName(),
                    actor.getHoTen() + " đã gỡ bạn khỏi nhóm thảo luận " + group.getName() + ".",
                    resolveChatPathForRole(target.getRole())
            );
        }

        Map<String, Object> ws = new LinkedHashMap<>();
        ws.put("type", "MEMBER_REMOVED");
        ws.put("groupId", groupId);
        ws.put("targetUserId", targetUserId);
        ws.put("memberCount", chatGroupMemberRepository.countByGroupId(groupId));
        publishRedisChatEvent(ws);
        broadcastTechChatTopic("PROJECT_CHAT_MEMBERS_UPDATED", group.getTechProjectId(), groupId);
    }

    @Transactional
    public void leaveGroup(Long groupId, Long actorId) {
        ChatGroup group = requireGroup(groupId);
        if (group.getType() != ChatGroupType.PROJECT) {
            throw AppException.badRequest("Không thể rời khỏi nhóm mặc định của Phòng ban hoặc Ban Giám Đốc.");
        }
        ChatGroupMember member = chatGroupMemberRepository.findByGroupIdAndUserId(groupId, actorId)
                .orElseThrow(() -> AppException.notFound("Bạn không phải thành viên của nhóm này."));
        User actor = userRepository.findById(actorId).orElse(null);

        chatGroupMemberRepository.delete(member);

        String actorName = actor != null ? actor.getHoTen() : "Một thành viên";
        postSystemMessage(groupId, actorName + " đã rời khỏi nhóm.");

        Map<String, Object> ws = new LinkedHashMap<>();
        ws.put("type", "MEMBER_LEFT");
        ws.put("groupId", groupId);
        ws.put("userId", actorId);
        ws.put("memberCount", chatGroupMemberRepository.countByGroupId(groupId));
        publishRedisChatEvent(ws);
        broadcastTechChatTopic("PROJECT_CHAT_MEMBERS_UPDATED", group.getTechProjectId(), groupId);
    }

    @Transactional
    public void disbandGroup(Long groupId, Long actorId) {
        ChatGroup group = requireGroup(groupId);
        if (!canDisbandGroup(group, actorId)) {
            throw AppException.forbidden("Chỉ Tech Lead đang phụ trách dự án mới có quyền giải tán nhóm thảo luận dự án này.");
        }
        User actor = userRepository.findById(actorId).orElse(null);
        String actorName = actor != null ? actor.getHoTen() : "Tech Lead";
        Long techProjectId = group.getTechProjectId();
        String groupName = group.getName();

        List<ChatGroupMember> members = chatGroupMemberRepository.findByGroupId(groupId);

        // Phát tín hiệu giải tán nhóm trước để client đang mở thoát ngay
        Map<String, Object> ws = new LinkedHashMap<>();
        ws.put("type", "GROUP_DISBANDED");
        ws.put("groupId", groupId);
        ws.put("groupName", groupName);
        ws.put("disbandedBy", actorName);
        publishRedisChatEvent(ws);

        // Xóa sạch dữ liệu liên quan theo thứ tự an toàn (votes -> options -> polls -> reactions -> messages -> members -> group)
        List<GroupPoll> polls = pollRepository.findByGroupIdOrderByCreatedAtDesc(groupId);
        if (!polls.isEmpty()) {
            List<Long> pollIds = polls.stream().map(GroupPoll::getId).toList();
            pollVoteRepository.deleteByPollIdIn(pollIds);
            pollOptionRepository.deleteByPollIdIn(pollIds);
            pollRepository.deleteByGroupId(groupId);
        }
        List<GroupMessage> msgs = groupMessageRepository.findByGroupIdOrderByCreatedAtAsc(groupId);
        if (!msgs.isEmpty()) {
            reactionRepository.deleteByMessageIdIn(msgs.stream().map(GroupMessage::getId).toList());
            groupMessageRepository.deleteByGroupId(groupId);
        }
        chatGroupMemberRepository.deleteByGroupId(groupId);
        chatGroupRepository.delete(group);

        // Gửi thông báo tới các thành viên khác
        for (ChatGroupMember m : members) {
            if (m.getUserId().equals(actorId)) continue;
            User u = userRepository.findById(m.getUserId()).orElse(null);
            if (u == null) continue;
            sendNotificationSafe(
                    u.getId(),
                    "TECH_PROJECT_CHAT_DISBANDED",
                    "Nhóm thảo luận đã được giải tán: " + groupName,
                    actorName + " (Tech Lead) đã giải tán nhóm thảo luận dự án " + groupName + ".",
                    resolveChatPathForRole(u.getRole())
            );
        }

        broadcastTechChatTopic("PROJECT_CHAT_DISBANDED", techProjectId, groupId);
        log.info("[TechChat] Tech Lead {} đã giải tán nhóm thảo luận '{}' (groupId={})", actorName, groupName, groupId);
    }

    @Transactional
    public void markAsReadAndBroadcast(Long groupId, Long userId, Long messageId) {
        if (messageId == null) throw AppException.badRequest("Thiếu messageId.");
        ChatGroupMember member = requireMember(groupId, userId);
        if (member.getLastReadMessageId() == null || messageId > member.getLastReadMessageId()) {
            member.setLastReadMessageId(messageId);
            chatGroupMemberRepository.save(member);

            Map<String, Object> ws = new LinkedHashMap<>();
            ws.put("type", "READ");
            ws.put("groupId", groupId);
            ws.put("userId", userId);
            ws.put("lastReadMessageId", messageId);
            publishRedisChatEvent(ws);
        }
    }

    // ─── HELPERS ─────────────────────────────────────────────────────────────

    private ChatGroup requireGroup(Long groupId) {
        return chatGroupRepository.findById(groupId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy nhóm thảo luận ID: " + groupId));
    }

    private ChatGroupMember requireMember(Long groupId, Long userId) {
        return chatGroupMemberRepository.findByGroupIdAndUserId(groupId, userId)
                .orElseThrow(() -> AppException.forbidden("Bạn không phải thành viên của nhóm thảo luận này."));
    }

    private void updateMemberReadPointer(Long groupId, Long userId, Long messageId) {
        chatGroupMemberRepository.findByGroupIdAndUserId(groupId, userId).ifPresent(m -> {
            if (m.getLastReadMessageId() == null || messageId > m.getLastReadMessageId()) {
                m.setLastReadMessageId(messageId);
                chatGroupMemberRepository.save(m);
            }
        });
    }

    private void postSystemMessage(Long groupId, String text) {
        GroupMessage sys = groupMessageRepository.save(GroupMessage.builder()
                .groupId(groupId)
                .senderId(null)
                .isAi(false)
                .messageType("SYSTEM")
                .content(text)
                .build());
        Map<String, Object> ws = new LinkedHashMap<>(enrichSingleMessage(sys, null));
        ws.put("type", "CHAT");
        publishRedisChatEvent(ws);
    }

    private List<Map<String, Object>> buildReactionsDto(List<GroupMessageReaction> list, Map<Long, User> userMap, Long viewerId) {
        if (list == null || list.isEmpty()) return List.of();
        Map<String, List<GroupMessageReaction>> byEmoji = new LinkedHashMap<>();
        for (GroupMessageReaction r : list) {
            byEmoji.computeIfAbsent(r.getEmoji(), k -> new ArrayList<>()).add(r);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<String, List<GroupMessageReaction>> e : byEmoji.entrySet()) {
            List<Long> uids = e.getValue().stream().map(GroupMessageReaction::getUserId).toList();
            List<String> names = uids.stream()
                    .map(id -> userMap.containsKey(id) ? userMap.get(id).getHoTen() : "Thành viên")
                    .toList();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("emoji", e.getKey());
            item.put("count", uids.size());
            item.put("userIds", uids);
            item.put("userNames", names);
            item.put("reactedByMe", viewerId != null && uids.contains(viewerId));
            out.add(item);
        }
        return out;
    }

    private Map<String, Object> buildPollDto(
            GroupPoll poll,
            List<GroupPollOption> options,
            List<GroupPollVote> votes,
            Map<Long, User> userMap,
            Long viewerId) {
        Map<Long, List<GroupPollVote>> votesByOption = votes.stream()
                .collect(Collectors.groupingBy(GroupPollVote::getOptionId));
        Set<Long> distinctVoters = votes.stream().map(GroupPollVote::getUserId).collect(Collectors.toSet());
        int totalVotes = votes.size();

        List<Map<String, Object>> optDtos = new ArrayList<>();
        for (GroupPollOption opt : options) {
            List<GroupPollVote> ov = votesByOption.getOrDefault(opt.getId(), List.of());
            List<Long> voterIds = ov.stream().map(GroupPollVote::getUserId).toList();
            List<String> voterNames = voterIds.stream()
                    .map(id -> userMap.containsKey(id) ? userMap.get(id).getHoTen() : "Thành viên")
                    .toList();
            int pct = totalVotes > 0 ? (int) Math.round((ov.size() * 100.0) / totalVotes) : 0;

            Map<String, Object> od = new LinkedHashMap<>();
            od.put("id", opt.getId());
            od.put("optionText", opt.getOptionText());
            od.put("voteCount", ov.size());
            od.put("percent", pct);
            od.put("voterIds", voterIds);
            od.put("voterNames", voterNames);
            od.put("votedByMe", viewerId != null && voterIds.contains(viewerId));
            optDtos.add(od);
        }

        User creator = userMap.get(poll.getCreatedBy());
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", poll.getId());
        dto.put("messageId", poll.getMessageId());
        dto.put("question", poll.getQuestion());
        dto.put("allowMultiple", poll.isAllowMultiple());
        dto.put("isClosed", poll.isClosed());
        dto.put("createdBy", poll.getCreatedBy());
        dto.put("createdByName", creator != null ? creator.getHoTen() : "Thành viên");
        dto.put("totalVotes", totalVotes);
        dto.put("totalVoters", distinctVoters.size());
        dto.put("options", optDtos);
        return dto;
    }

    private String buildMessagePreview(GroupMessage m) {
        if (m == null) return "";
        if (m.isRecalled()) return "Tin nhắn đã bị thu hồi";
        String type = m.getMessageType() != null ? m.getMessageType().toUpperCase(Locale.ROOT) : "TEXT";
        return switch (type) {
            case "IMAGE" -> (m.getContent() != null && !m.getContent().isBlank() && !m.getContent().equals("[Ảnh]"))
                    ? "[Hình ảnh] " + m.getContent()
                    : "[Hình ảnh]";
            case "FILE" -> "[Tệp] " + (m.getAttachmentName() != null ? m.getAttachmentName() : "Tệp đính kèm");
            case "POLL" -> m.getContent() != null ? m.getContent() : "[Bình chọn]";
            default -> m.getContent() != null ? m.getContent() : "";
        };
    }

    private String formatUserRoleDisplay(User u, Map<Long, String> deptMap) {
        if (u == null || u.getRole() == null) return "";
        String roleStr = switch (u.getRole().name()) {
            case "CEO" -> "CEO";
            case "GIAM_DOC_PHONG_BAN" -> "Giám đốc";
            case "TRUONG_PHONG" -> "Trưởng phòng";
            case "NHAN_VIEN" -> "Nhân viên";
            default -> "Quản trị viên";
        };
        String deptName = u.getDepartmentId() != null ? deptMap.getOrDefault(u.getDepartmentId(), "") : "";
        if (!deptName.isEmpty() && !roleStr.equals("CEO")) {
            return roleStr + " " + deptName;
        }
        return roleStr;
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

    private void sendNotificationSafe(Long userId, String type, String title, String content, String link) {
        if (notificationService == null || userId == null) return;
        try {
            notificationService.createNotification(userId, type, title, content, "binh_thuong", link);
        } catch (Exception e) {
            log.warn("[ChatWorkspace] Không thể gửi thông báo tới user {}: {}", userId, e.getMessage());
        }
    }

    private void publishRedisChatEvent(Map<String, Object> payload) {
        if (redisTemplate == null || objectMapper == null) return;
        try {
            String json = objectMapper.writeValueAsString(payload);
            redisTemplate.convertAndSend(RedisConfig.CHAT_TOPIC, json);
        } catch (Exception e) {
            log.error("[ChatWorkspace] Lỗi publish sự kiện chat lên Redis", e);
        }
    }

    private void broadcastTechChatTopic(String action, Long projectId, Long groupId) {
        if (notificationService == null) return;
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("domain", "TECH_CHAT");
            payload.put("action", action);
            payload.put("projectId", projectId != null ? projectId : 0L);
            payload.put("groupId", groupId != null ? groupId : 0L);
            notificationService.broadcastTopic("/topic/tech-updates", payload);
        } catch (Exception e) {
            log.warn("[ChatWorkspace] Lỗi broadcast /topic/tech-updates: {}", e.getMessage());
        }
    }
}
