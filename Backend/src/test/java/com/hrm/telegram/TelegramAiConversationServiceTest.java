package com.hrm.telegram;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.ai.entity.ChatMessage;
import com.hrm.ai.service.GeminiClientService;
import com.hrm.attendance.repository.AttendanceRepository;
import com.hrm.common.payroll.repository.PayrollRepository;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.recruitment.repository.ApplicationRepository;
import com.hrm.recruitment.repository.JobPostingRepository;
import com.hrm.request.repository.EmployeeRequestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TelegramAiConversationServiceTest {

    private final GeminiClientService gemini = mock(GeminiClientService.class);
    private final AttendanceRepository attendance = mock(AttendanceRepository.class);
    private final TelegramRequisitionService requisitions = mock(TelegramRequisitionService.class);
    private final List<List<String>> prompts = new ArrayList<>();
    private TelegramAiConversationService service;

    @BeforeEach
    void setUp() {
        service = new TelegramAiConversationService(gemini, mock(UserRepository.class), attendance,
                mock(PayrollRepository.class), mock(JobPostingRepository.class), mock(ApplicationRepository.class),
                mock(EmployeeRequestRepository.class), mock(DepartmentRepository.class),
                requisitions, new ObjectMapper());
        when(gemini.extractTextFromGeminiResponse(anyString())).thenReturn("câu trả lời");
    }

    @Test
    void failedQuestionDoesNotLeakIntoNextOne() {
        replies(Mono.error(new RuntimeException("429")), Mono.just(text("ok")));

        assertTrue(service.chat("1", "a", "câu hỏi cũ", 1L).contains("quá tải"));
        assertEquals("câu trả lời", service.chat("1", "a", "câu hỏi mới", 1L));

        assertEquals(List.of("câu hỏi mới"), prompts.get(1));
    }

    @Test
    void requisitionDraftIsShownVerbatimAndConfirmationSkipsAi() {
        replies(Mono.just("""
                {"candidates":[{"content":{"parts":[
                  {"functionCall":{"name":"prepare_job_requisition","args":{"title":"Kỹ sư"}}}]}}]}"""));
        when(requisitions.prepare(eq("1"), eq(1L), any(), eq("đăng tuyển kỹ sư"))).thenReturn("bản xem lại");
        when(requisitions.handleReply("1", 1L, "xác nhận")).thenReturn("đã gửi duyệt");

        assertEquals("bản xem lại", service.chat("1", "a", "đăng tuyển kỹ sư", 1L));
        assertEquals("đã gửi duyệt", service.chat("1", "a", "xác nhận", 1L));

        assertEquals(1, prompts.size());
    }

    @Test
    void runsEveryRequestedFunctionAndKeepsHistoryClean() {
        replies(Mono.just("""
                {"candidates":[{"content":{"parts":[
                  {"functionCall":{"name":"get_today_attendance","args":{}}},
                  {"functionCall":{"name":"get_recruitment_detail","args":{}}}]}}]}"""),
                Mono.just(text("ok")), Mono.just(text("ok")));

        service.chat("1", "a", "chấm công và tuyển dụng?", 1L);
        String toolResult = prompts.get(1).get(2);
        assertTrue(toolResult.contains("get_today_attendance") && toolResult.contains("get_recruitment_detail"));

        service.chat("1", "a", "câu tiếp", 1L);
        assertEquals(List.of("chấm công và tuyển dụng?", "câu trả lời", "câu tiếp"), prompts.get(2));
    }

    @SafeVarargs
    private void replies(Mono<String>... answers) {
        var queue = new ArrayList<>(List.of(answers));
        when(gemini.callGeminiChat(anyString(), anyList(), any())).thenAnswer(call -> {
            List<ChatMessage> history = call.getArgument(1);
            prompts.add(history.stream().map(ChatMessage::getContent).toList());
            return queue.remove(0);
        });
    }

    private String text(String value) {
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + value + "\"}]}}]}";
    }
}
