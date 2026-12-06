package com.hrm.ai.dto;

/**
 * Chuẩn hóa 3 chế độ hoạt động của Trợ lý AI trong HRM AI:
 * - CHATBOT_PERSONAL: AI Chatbot 1-1 góc phải màn hình (ChatWidget)
 * - GROUP_PRIVATE:    @AI-pv trong Tab Thảo luận (chỉ người hỏi thấy câu hỏi & câu trả lời)
 * - GROUP_PUBLIC:     @AI-pl trong Tab Thảo luận (cả nhóm cùng thấy — tuân thủ nghiêm bảo mật công khai)
 */
public enum AiAssistantMode {
    CHATBOT_PERSONAL("AI Chatbot", true, false),
    GROUP_PRIVATE("@AI-pv (Riêng tư)", true, true),
    GROUP_PUBLIC("@AI-pl (Công khai)", false, true);

    private final String displayName;
    private final boolean personalDataAllowed;
    private final boolean groupContext;

    AiAssistantMode(String displayName, boolean personalDataAllowed, boolean groupContext) {
        this.displayName = displayName;
        this.personalDataAllowed = personalDataAllowed;
        this.groupContext = groupContext;
    }

    public String getDisplayName() {
        return displayName;
    }

    public boolean isPersonalDataAllowed() {
        return personalDataAllowed;
    }

    public boolean isGroupContext() {
        return groupContext;
    }
}
