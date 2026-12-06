package com.hrm.ai.dto;

/**
 * Kết quả trả lời chuẩn hóa cho cả 3 con AI (AI Chatbot, @AI-pv, @AI-pl).
 *
 * @param content        Nội dung trả lời (Markdown sạch, không lộ raw stacktrace)
 * @param source         Nguồn sinh câu trả lời: GEMINI | CACHE | FALLBACK
 * @param fallback       true nếu được sinh bởi bộ dự phòng cục bộ khi không gọi được Gemini API
 * @param fallbackReason Lý do kích hoạt dự phòng (chỉ dùng nội bộ/log, không lộ chi tiết nhạy cảm)
 */
public record AiReplyResult(
        String content,
        String source,
        boolean fallback,
        String fallbackReason
) {
    public static AiReplyResult gemini(String content) {
        return new AiReplyResult(content, "GEMINI", false, null);
    }

    public static AiReplyResult cache(String content) {
        return new AiReplyResult(content, "CACHE", false, null);
    }

    public static AiReplyResult fallback(String content, String reason) {
        return new AiReplyResult(content, "FALLBACK", true, reason);
    }

    public static AiReplyResult policyDenied(String content, String policyCode) {
        return new AiReplyResult(content, "POLICY", false, policyCode);
    }
}
