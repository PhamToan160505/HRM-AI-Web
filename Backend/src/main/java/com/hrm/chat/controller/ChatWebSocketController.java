package com.hrm.chat.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.ai.dto.AiReplyResult;
import com.hrm.ai.service.ChatbotService;
import com.hrm.chat.entity.GroupMessage;
import com.hrm.chat.repository.ChatGroupMemberRepository;
import com.hrm.chat.repository.ChatGroupRepository;
import com.hrm.chat.repository.GroupMessageRepository;
import com.hrm.chat.service.ChatWorkspaceService;
import com.hrm.common.entity.User;
import com.hrm.common.repository.UserRepository;
import com.hrm.config.RedisConfig;
import com.hrm.email.service.EmailService;
import com.hrm.security.CustomUserDetails;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

import java.util.*;
import java.util.regex.Pattern;

@Controller
@RequiredArgsConstructor
@Slf4j
public class ChatWebSocketController {

    private static final Pattern AI_PV_PATTERN = Pattern.compile("(?i)@ai-pv\\b");
    private static final Pattern AI_PL_PATTERN = Pattern.compile("(?i)@ai-pl\\b");
    private static final Pattern AI_GENERIC_PATTERN = Pattern.compile("(?i)@ai(?=\\s|$)");

    private final GroupMessageRepository groupMessageRepository;
    private final ChatbotService chatbotService;
    private final UserRepository userRepository;
    private final RedisTemplate<String, Object> redisTemplate;
    private final ObjectMapper objectMapper;
    private final EmailService emailService;
    private final ChatGroupRepository chatGroupRepository;
    private final ChatGroupMemberRepository chatGroupMemberRepository;
    private final ChatWorkspaceService chatWorkspaceService;

    public record GroupChatMessageRequest(
            Long groupId,
            String content,
            List<Long> taggedUserIds,
            Long replyToMessageId,
            String messageType,
            String attachmentUrl,
            String attachmentName,
            String attachmentType,
            Long attachmentSize
    ) {}

    public record RecallMessageRequest(Long messageId, String mode) {}
    public record TypingRequest(Long groupId, boolean typing) {}

    @MessageMapping("/chat.sendMessage")
    public void sendMessage(@Payload GroupChatMessageRequest request, SimpMessageHeaderAccessor headerAccessor) {
        Authentication auth = (Authentication) headerAccessor.getUser();
        if (auth == null || !auth.isAuthenticated()) {
            log.error("STOMP sendMessage failed: auth is null or not authenticated.");
            return;
        }
        if (request == null || request.groupId() == null) return;

        CustomUserDetails user = (CustomUserDetails) auth.getPrincipal();
        Long senderId = user.getUserId();
        String senderName = user.getHoTen();

        // Bảo mật: xác nhận user vẫn đang là thành viên của nhóm (chặn gửi sau khi bị xóa hoặc rời nhóm)
        var memberOpt = chatGroupMemberRepository.findByGroupIdAndUserId(request.groupId(), senderId);
        if (memberOpt.isEmpty()) {
            log.warn("STOMP sendMessage rejected: user {} is not a member of group {}", senderId, request.groupId());
            return;
        }

        String msgType = (request.messageType() != null && Set.of("TEXT", "IMAGE", "FILE").contains(request.messageType().toUpperCase(Locale.ROOT)))
                ? request.messageType().toUpperCase(Locale.ROOT)
                : "TEXT";
        String rawContent = request.content() != null ? request.content().trim() : "";
        if (rawContent.isEmpty() && (request.attachmentUrl() == null || request.attachmentUrl().isBlank())) {
            return;
        }
        if (rawContent.isEmpty()) {
            rawContent = "IMAGE".equals(msgType)
                    ? "[Hình ảnh]"
                    : (request.attachmentName() != null ? request.attachmentName() : "[Tệp đính kèm]");
        }

        boolean isPrivateAi = AI_PV_PATTERN.matcher(rawContent).find();
        boolean isPublicAi = !isPrivateAi && (AI_PL_PATTERN.matcher(rawContent).find() || AI_GENERIC_PATTERN.matcher(rawContent).find());

        // 1. Lưu tin nhắn vào DB
        GroupMessage message = GroupMessage.builder()
                .groupId(request.groupId())
                .senderId(senderId)
                .isAi(false)
                .messageType(msgType)
                .content(rawContent)
                .replyToMessageId(request.replyToMessageId())
                .attachmentUrl(request.attachmentUrl())
                .attachmentName(request.attachmentName())
                .attachmentType(request.attachmentType())
                .attachmentSize(request.attachmentSize())
                .privateUserId(isPrivateAi ? senderId : null)
                .build();
        final GroupMessage savedMessage = groupMessageRepository.save(message);

        // Cập nhật lastReadMessageId của người gửi
        var member = memberOpt.get();
        if (member.getLastReadMessageId() == null || savedMessage.getId() > member.getLastReadMessageId()) {
            member.setLastReadMessageId(savedMessage.getId());
            chatGroupMemberRepository.save(member);
        }

        // 2. Broadcast tin nhắn đầy đủ (kèm replyTo, attachment, avatar, reactions) qua Redis
        try {
            Map<String, Object> enriched = new LinkedHashMap<>(chatWorkspaceService.enrichSingleMessage(savedMessage, null));
            enriched.put("type", "CHAT");
            String jsonPayload = objectMapper.writeValueAsString(enriched);
            redisTemplate.convertAndSend(RedisConfig.CHAT_TOPIC, jsonPayload);
        } catch (Exception e) {
            log.error("Failed to publish user message to Redis", e);
        }

        // 3. Gửi email thông báo nếu có @Mention thành viên hoặc @All
        if (request.taggedUserIds() != null && !request.taggedUserIds().isEmpty()) {
            List<Long> targets = new ArrayList<>(request.taggedUserIds());
            if (targets.contains(-1L)) {
                targets = chatGroupMemberRepository.findByGroupId(request.groupId()).stream()
                        .map(m -> m.getUserId())
                        .filter(id -> !id.equals(senderId))
                        .collect(java.util.stream.Collectors.toList());
            } else {
                targets.remove(senderId);
            }

            if (!targets.isEmpty()) {
                String groupName = chatGroupRepository.findById(request.groupId())
                        .map(g -> g.getName()).orElse("Nhóm chat");

                for (Long targetId : targets) {
                    User targetUser = userRepository.findById(targetId).orElse(null);
                    if (targetUser != null && targetUser.getEmail() != null) {
                        emailService.sendChatTagNotification(
                                targetUser.getEmail(),
                                targetUser.getHoTen(),
                                senderName,
                                groupName,
                                rawContent
                        );
                    }
                }
            }
        }

        // 4. Kiểm tra gọi trợ lý AI (@AI-pv riêng tư, @AI-pl công khai)
        if (isPrivateAi || isPublicAi) {
            Long privateUserId = isPrivateAi ? senderId : null;
            handleAiResponse(request.groupId(), rawContent, senderId, savedMessage.getId(), privateUserId, isPrivateAi);
        }
    }

    private void handleAiResponse(Long groupId, String userMessage, Long senderId, Long replyToId, Long privateUserId, boolean isPrivate) {
        new Thread(() -> {
            publishAiThinking(groupId, isPrivate, privateUserId, true);
            try {
                String cleanMessage = AI_PV_PATTERN.matcher(userMessage).replaceAll("");
                cleanMessage = AI_PL_PATTERN.matcher(cleanMessage).replaceAll("");
                cleanMessage = AI_GENERIC_PATTERN.matcher(cleanMessage).replaceAll("").trim();

                AiReplyResult reply = chatbotService.handleGroupMessageDetailed(
                        groupId, senderId, cleanMessage, isPrivate, replyToId);
                String aiResponseText = (reply != null && reply.content() != null && !reply.content().isBlank())
                        ? reply.content()
                        : "Hiện trợ lý AI đang tạm gián đoạn. Bạn vui lòng thử lại sau ít phút nhé.";

                GroupMessage aiMessage = GroupMessage.builder()
                        .groupId(groupId)
                        .senderId(null)
                        .isAi(true)
                        .messageType("TEXT")
                        .content(aiResponseText)
                        .replyToMessageId(replyToId)
                        .privateUserId(privateUserId)
                        .build();
                aiMessage = groupMessageRepository.save(aiMessage);

                Map<String, Object> enriched = new LinkedHashMap<>(chatWorkspaceService.enrichSingleMessage(aiMessage, null));
                enriched.put("type", "CHAT");
                enriched.put("aiSource", reply != null ? reply.source() : "FALLBACK");
                enriched.put("aiFallback", reply != null && reply.fallback());
                String jsonPayload = objectMapper.writeValueAsString(enriched);
                redisTemplate.convertAndSend(RedisConfig.CHAT_TOPIC, jsonPayload);
            } catch (Exception e) {
                log.error("Error generating AI response for group chat", e);
                try {
                    GroupMessage fallbackMsg = groupMessageRepository.save(GroupMessage.builder()
                            .groupId(groupId)
                            .senderId(null)
                            .isAi(true)
                            .messageType("TEXT")
                            .content("Trợ lý AI hiện không thể kết nối Google Gemini API. Bạn có thể hỏi các thông tin trực tiếp như *\"Tóm tắt nhóm\"*, *\"Thành viên nhóm\"* hoặc *\"Tiến độ dự án\"* nhé.")
                            .replyToMessageId(replyToId)
                            .privateUserId(privateUserId)
                            .build());
                    Map<String, Object> enriched = new LinkedHashMap<>(chatWorkspaceService.enrichSingleMessage(fallbackMsg, null));
                    enriched.put("type", "CHAT");
                    enriched.put("aiSource", "FALLBACK");
                    enriched.put("aiFallback", true);
                    redisTemplate.convertAndSend(RedisConfig.CHAT_TOPIC, objectMapper.writeValueAsString(enriched));
                } catch (Exception nested) {
                    log.error("Failed to broadcast emergency AI fallback message", nested);
                }
            } finally {
                publishAiThinking(groupId, isPrivate, privateUserId, false);
            }
        }).start();
    }

    private void publishAiThinking(Long groupId, boolean isPrivate, Long privateUserId, boolean thinking) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("type", "AI_THINKING");
            payload.put("groupId", groupId);
            payload.put("isPrivate", isPrivate);
            payload.put("privateUserId", privateUserId);
            payload.put("thinking", thinking);
            payload.put("label", isPrivate ? "@AI-pv (Riêng tư)" : "@AI-pl (Công khai)");
            redisTemplate.convertAndSend(RedisConfig.CHAT_TOPIC, objectMapper.writeValueAsString(payload));
        } catch (Exception e) {
            log.debug("Failed to publish AI_THINKING event", e);
        }
    }

    @MessageMapping("/chat.typing")
    public void sendTyping(@Payload TypingRequest request, SimpMessageHeaderAccessor headerAccessor) {
        Authentication auth = (Authentication) headerAccessor.getUser();
        if (auth == null || !auth.isAuthenticated() || request == null || request.groupId() == null) return;
        CustomUserDetails user = (CustomUserDetails) auth.getPrincipal();
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("type", "TYPING");
            payload.put("groupId", request.groupId());
            payload.put("userId", user.getUserId());
            payload.put("userName", user.getHoTen());
            payload.put("typing", request.typing());
            redisTemplate.convertAndSend(RedisConfig.CHAT_TOPIC, objectMapper.writeValueAsString(payload));
        } catch (Exception e) {
            log.debug("Failed to publish typing event", e);
        }
    }

    @MessageMapping("/chat.recallMessage")
    public void recallMessage(@Payload RecallMessageRequest request, SimpMessageHeaderAccessor headerAccessor) {
        Authentication auth = (Authentication) headerAccessor.getUser();
        if (auth == null || !auth.isAuthenticated() || request == null || request.messageId() == null) return;
        CustomUserDetails user = (CustomUserDetails) auth.getPrincipal();
        Long senderId = user.getUserId();

        GroupMessage message = groupMessageRepository.findById(request.messageId()).orElse(null);
        if (message == null) return;
        if (message.getSenderId() == null || !message.getSenderId().equals(senderId)) return;

        if ("EVERYONE".equals(request.mode())) {
            message.setRecalled(true);
            message.setPinned(false);
            message.setPinnedBy(null);
            message.setPinnedAt(null);
        } else if ("SENDER".equals(request.mode())) {
            message.setDeletedBySender(true);
        }

        groupMessageRepository.save(message);

        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("type", "RECALL");
            payload.put("messageId", message.getId());
            payload.put("groupId", message.getGroupId());
            payload.put("mode", request.mode());
            payload.put("senderId", senderId);

            String jsonPayload = objectMapper.writeValueAsString(payload);
            redisTemplate.convertAndSend(RedisConfig.CHAT_TOPIC, jsonPayload);
        } catch (Exception e) {
            log.error("Failed to publish recall message to Redis", e);
        }
    }
}
