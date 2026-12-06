package com.hrm.chat.controller;

import com.hrm.chat.service.ChatGroupService;
import com.hrm.chat.service.ChatWorkspaceService;
import com.hrm.exception.ApiResponse;
import com.hrm.security.CustomUserDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/chat/groups")
@RequiredArgsConstructor
public class ChatGroupController {

    private final ChatGroupService chatGroupService;
    private final ChatWorkspaceService chatWorkspaceService;

    public record ReactionRequest(String emoji) {}
    public record CreatePollRequest(String question, List<String> options, Boolean allowMultiple) {}
    public record VotePollRequest(Long optionId) {}
    public record AddMembersRequest(List<Long> userIds) {}

    @GetMapping
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getMyGroups(Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.getMyGroupsEnriched(userId),
                "Lấy danh sách nhóm chat thành công"));
    }

    @PostMapping("/project/{projectId}")
    @PreAuthorize("@techAccess.isProjectTechLead(#projectId, principal)")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createProjectChatGroup(
            @PathVariable Long projectId,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        Map<String, Object> result = chatGroupService.createOrSyncProjectGroup(projectId, userId);
        boolean existed = Boolean.TRUE.equals(result.get("alreadyExisted"));
        String msg = existed
                ? "Nhóm thảo luận dự án đã tồn tại và vừa được đồng bộ lại thành viên."
                : "Đã tạo nhóm thảo luận dự án thành công.";
        return ResponseEntity.ok(ApiResponse.ok(result, msg));
    }

    @GetMapping("/{groupId}/messages")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getGroupMessages(
            @PathVariable Long groupId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.getEnrichedMessagesPage(groupId, userId, page, size),
                "Lấy danh sách tin nhắn thành công"));
    }

    @GetMapping("/{groupId}/members")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getGroupMembers(
            @PathVariable Long groupId,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.getGroupMembersEnriched(groupId, userId),
                "Lấy danh sách thành viên thành công"));
    }

    @PostMapping("/{groupId}/read")
    public ResponseEntity<ApiResponse<Void>> markAsRead(
            @PathVariable Long groupId,
            @RequestBody Map<String, Long> payload,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        chatWorkspaceService.markAsReadAndBroadcast(groupId, userId, payload.get("messageId"));
        return ResponseEntity.ok(ApiResponse.ok(null, "Đã cập nhật trạng thái đã xem"));
    }

    @PostMapping("/{groupId}/pin")
    public ResponseEntity<ApiResponse<Map<String, Object>>> togglePinGroup(
            @PathVariable Long groupId,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        Map<String, Object> res = chatWorkspaceService.togglePinGroup(groupId, userId);
        boolean pinned = Boolean.TRUE.equals(res.get("isPinned"));
        return ResponseEntity.ok(ApiResponse.ok(
                res,
                pinned ? "Đã ghim nhóm lên đầu danh sách" : "Đã bỏ ghim nhóm"));
    }

    // ─── Đính kèm Ảnh / File ────────────────────────────────────────────────

    @PostMapping(value = "/{groupId}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<Map<String, Object>>> uploadAttachment(
            @PathVariable Long groupId,
            @RequestParam("file") MultipartFile file,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.uploadAttachment(groupId, userId, file),
                "Tải tệp đính kèm thành công"));
    }

    // ─── Reactions, Ghim, Tìm kiếm & Kho Media ──────────────────────────────

    @PostMapping("/{groupId}/messages/{messageId}/reactions")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> toggleReaction(
            @PathVariable Long groupId,
            @PathVariable Long messageId,
            @RequestBody ReactionRequest request,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.toggleReaction(groupId, messageId, userId, request != null ? request.emoji() : null),
                "Đã cập nhật cảm xúc"));
    }

    @PostMapping("/{groupId}/messages/{messageId}/pin")
    public ResponseEntity<ApiResponse<Map<String, Object>>> togglePin(
            @PathVariable Long groupId,
            @PathVariable Long messageId,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.togglePinMessage(groupId, messageId, userId),
                "Đã cập nhật trạng thái ghim tin nhắn"));
    }

    @GetMapping("/{groupId}/pinned")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getPinnedMessages(
            @PathVariable Long groupId,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.getPinnedMessages(groupId, userId),
                "Lấy danh sách tin nhắn đã ghim thành công"));
    }

    @GetMapping("/{groupId}/search")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> searchMessages(
            @PathVariable Long groupId,
            @RequestParam(defaultValue = "") String q,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.searchMessages(groupId, userId, q),
                "Tìm kiếm tin nhắn thành công"));
    }

    @GetMapping("/{groupId}/media")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getGroupMedia(
            @PathVariable Long groupId,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.getGroupMedia(groupId, userId),
                "Lấy kho lưu trữ Ảnh / File / Link thành công"));
    }

    // ─── Bình chọn (Poll) ───────────────────────────────────────────────────

    @PostMapping("/{groupId}/polls")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createPoll(
            @PathVariable Long groupId,
            @RequestBody CreatePollRequest request,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.createPoll(
                        groupId,
                        userId,
                        request != null ? request.question() : null,
                        request != null ? request.options() : null,
                        request != null && Boolean.TRUE.equals(request.allowMultiple())
                ),
                "Đã tạo cuộc bình chọn mới"));
    }

    @PostMapping("/{groupId}/polls/{pollId}/vote")
    public ResponseEntity<ApiResponse<Map<String, Object>>> votePoll(
            @PathVariable Long groupId,
            @PathVariable Long pollId,
            @RequestBody VotePollRequest request,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.votePoll(groupId, pollId, request != null ? request.optionId() : null, userId),
                "Đã cập nhật bình chọn"));
    }

    @PostMapping("/{groupId}/polls/{pollId}/close")
    public ResponseEntity<ApiResponse<Map<String, Object>>> closePoll(
            @PathVariable Long groupId,
            @PathVariable Long pollId,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.closePoll(groupId, pollId, userId),
                "Đã đóng cuộc bình chọn"));
    }

    // ─── Quản trị thành viên: Thêm / Xóa / Rời nhóm / Giải tán nhóm ────────

    @GetMapping("/{groupId}/candidates")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getAddableCandidates(
            @PathVariable Long groupId,
            @RequestParam(required = false, defaultValue = "") String q,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.getAddableCandidates(groupId, userId, q),
                "Lấy danh sách nhân sự có thể thêm thành công"));
    }

    @PostMapping("/{groupId}/members")
    public ResponseEntity<ApiResponse<Map<String, Object>>> addMembers(
            @PathVariable Long groupId,
            @RequestBody AddMembersRequest request,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatWorkspaceService.addMembersToGroup(groupId, request != null ? request.userIds() : List.of(), userId),
                "Đã thêm thành viên vào nhóm"));
    }

    @DeleteMapping("/{groupId}/members/{targetUserId}")
    public ResponseEntity<ApiResponse<Void>> removeMember(
            @PathVariable Long groupId,
            @PathVariable Long targetUserId,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        chatWorkspaceService.removeMemberFromGroup(groupId, targetUserId, userId);
        return ResponseEntity.ok(ApiResponse.ok(null, "Đã xóa thành viên khỏi nhóm"));
    }

    @PostMapping("/{groupId}/leave")
    public ResponseEntity<ApiResponse<Void>> leaveGroup(
            @PathVariable Long groupId,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        chatWorkspaceService.leaveGroup(groupId, userId);
        return ResponseEntity.ok(ApiResponse.ok(null, "Bạn đã rời khỏi nhóm thảo luận"));
    }

    @DeleteMapping("/{groupId}")
    public ResponseEntity<ApiResponse<Void>> disbandGroup(
            @PathVariable Long groupId,
            Authentication authentication) {
        Long userId = currentUserId(authentication);
        chatWorkspaceService.disbandGroup(groupId, userId);
        return ResponseEntity.ok(ApiResponse.ok(null, "Đã giải tán nhóm thảo luận dự án"));
    }

    private Long currentUserId(Authentication authentication) {
        CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
        return userDetails.getUserId();
    }
}
