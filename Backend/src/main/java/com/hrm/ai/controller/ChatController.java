package com.hrm.ai.controller;

import com.hrm.ai.dto.AiReplyResult;
import com.hrm.ai.entity.ChatMessage;
import com.hrm.ai.service.ChatbotService;
import com.hrm.security.CustomUserDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatbotService chatbotService;

    @GetMapping("/history")
    public ResponseEntity<?> getHistory(@AuthenticationPrincipal CustomUserDetails userDetails) {
        List<ChatMessage> history = chatbotService.getChatHistory(userDetails.getUserId());
        return ResponseEntity.ok(Map.of("success", true, "data", history));
    }

    @PostMapping("/ask")
    public ResponseEntity<?> askChatbot(@AuthenticationPrincipal CustomUserDetails userDetails,
                                        @RequestBody Map<String, String> request) {
        String message = request != null ? request.get("message") : null;
        if (message == null || message.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Message is required"));
        }

        try {
            AiReplyResult result = chatbotService.handleUserMessageDetailed(userDetails, message);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", true);
            body.put("data", result.content());
            body.put("source", result.source());
            body.put("fallback", result.fallback());
            return ResponseEntity.ok(body);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of(
                    "success", false,
                    "message", "Không thể xử lý yêu cầu lúc này. Vui lòng thử lại sau."
            ));
        }
    }

    @DeleteMapping("/history")
    public ResponseEntity<?> clearHistory(@AuthenticationPrincipal CustomUserDetails userDetails) {
        chatbotService.clearHistory(userDetails.getUserId());
        return ResponseEntity.ok(Map.of("success", true, "message", "Chat history cleared"));
    }
}
