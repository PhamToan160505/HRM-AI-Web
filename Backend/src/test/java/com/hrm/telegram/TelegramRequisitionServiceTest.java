package com.hrm.telegram;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.ai.service.GeminiClientService;
import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.exception.AppException;
import com.hrm.recruitment.controller.JobRequisitionController.RequisitionRequest;
import com.hrm.recruitment.entity.JobRequisition;
import com.hrm.recruitment.service.JobRequisitionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TelegramRequisitionServiceTest {

    private static final String FULL = """
            {"title":"Kỹ sư phần mềm","departmentName":"phòng Công nghệ","soLuong":2,"capBac":"Nhân viên (Junior)",
             "description":"Phát triển ứng dụng web nội bộ","requirements":"1 năm kinh nghiệm Java",
             "reason":"Mở rộng dự án","salaryMin":15000000,"salaryMax":20000000}""";

    private final JobRequisitionService requisitions = mock(JobRequisitionService.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final GeminiClientService gemini = mock(GeminiClientService.class);
    private final TelegramRequisitionService service = new TelegramRequisitionService(
            requisitions, departments, gemini, new ObjectMapper());

    @BeforeEach
    void setUp() {
        when(departments.findAll()).thenReturn(List.of(department(2L, "Kỹ thuật"), department(11L, "Công nghệ")));
        JobRequisition saved = JobRequisition.builder().id(25L).build();
        saved.setCurrentStepLabel("Tài chính - Kế toán thẩm định ngân sách");
        when(requisitions.createRequisition(any(), any(), any(), any())).thenReturn(saved);
    }

    @Test
    void shortRequestOnlyAsksForDetails() throws Exception {
        String reply = prepare(1L, "{\"title\":\"Kỹ sư phần mềm\",\"departmentName\":\"Công nghệ\"}");

        for (String field : List.of("Số lượng", "Cấp bậc", "Mô tả công việc", "Yêu cầu ứng viên", "Mức lương", "Lý do")) {
            assertTrue(reply.contains(field), field);
        }
        assertTrue(service.handleReply("-1", 1L, "xác nhận").contains("CẦN BỔ SUNG"));
        verifyNoInteractions(requisitions);
    }

    @Test
    void submitsForApprovalOnlyAfterTheAuthorConfirms() throws Exception {
        String summary = prepare(1L, FULL);
        assertTrue(summary.contains("CHƯA được gửi") && summary.contains("15.000.000 - 20.000.000 VNĐ"), summary);
        assertNull(service.handleReply("-1", 1L, "xác nhận nhưng đổi lương 25 triệu"));
        assertNull(service.handleReply("-1", 1L, "không gửi đi"));
        assertNull(service.handleReply("-1", 2L, "xác nhận"), "người khác trong nhóm không xác nhận thay được");
        verifyNoInteractions(requisitions);
        prepare(2L, FULL);

        String reply = service.handleReply("-1", 1L, "Ok, xác nhận nhé!");

        ArgumentCaptor<RequisitionRequest> request = ArgumentCaptor.forClass(RequisitionRequest.class);
        verify(requisitions).createRequisition(eq(1L), request.capture(), isNull(), anyString());
        assertEquals(new RequisitionRequest("Kỹ sư phần mềm", Role.NHAN_VIEN, 11L, 2, "Mở rộng dự án",
                "1 năm kinh nghiệm Java", "Phát triển ứng dụng web nội bộ", "15.000.000 - 20.000.000 VNĐ",
                "Nhân viên (Junior)", "Toàn thời gian (Full-time)"), request.getValue());
        assertTrue(reply.contains("#25") && reply.contains("CHƯA được đăng"), reply);
        assertNull(service.handleReply("-1", 1L, "xác nhận"), "xác nhận lần hai không tạo trùng");
        assertNull(service.handleReply("-1", 2L, "xác nhận"), "bản nháp trùng của người khác bị bỏ");
    }

    @Test
    void mergesDetailsAcrossMessagesButNotAcrossPositions() throws Exception {
        prepare(1L, FULL);
        assertTrue(prepare(1L, "{\"salaryMin\":25,\"salaryMax\":30}").contains("25.000.000 - 30.000.000 VNĐ"));
        assertTrue(prepare(1L, "{\"title\":\"Kế toán viên\"}").contains("CẦN BỔ SUNG"));
    }

    @Test
    void readsLevelFromMessageWhenAiMissesIt() throws Exception {
        String args = FULL.replace("\"capBac\":\"Nhân viên (Junior)\",", "");

        String reply = service.prepare("-1", 1L, new ObjectMapper().readTree(args), "tuyển 2 người, cấp Junior, 15-20 triệu");

        assertTrue(reply.contains("Cấp bậc: Nhân viên (Junior)") && reply.contains("XEM LẠI"), reply);
        assertTrue(prepare(1L, "{\"capBac\":\"Senior\"}").contains("Cấp bậc: Chuyên viên cao cấp (Senior)"));
    }

    @Test
    void writesMissingContentWheneverTheUserAsks() throws Exception {
        when(gemini.callGeminiJson(anyString(), anyInt(), anyInt())).thenReturn(Mono.just("raw"));
        when(gemini.extractTextFromGeminiResponse("raw"))
                .thenReturn("{\"description\":\"- Viết API nội bộ\\n- Sửa lỗi\",\"requirements\":\"- Biết Java\"}");
        var withoutContent = new ObjectMapper().readTree(FULL.replace("\"description\":\"Phát triển ứng dụng web nội bộ\",", "")
                .replace("\"requirements\":\"1 năm kinh nghiệm Java\",", ""));
        int position = 0;
        for (String ask : List.of("mô tả và yêu cầu bạn viết giúp tôi", "viết giúp tôi", "bạn tự viết đi", "soạn hộ mình",
                "nhờ bạn viết phần mô tả", "giúp tôi viết mô tả", "viết mô tả giúp tôi")) {
            String chat = "-" + (100 + position++);
            assertTrue(service.prepare(chat, 1L, withoutContent, "tuyển 2 người").contains("CẦN BỔ SUNG"), ask);
            assertTrue(service.prepare(chat, 1L, withoutContent, ask).contains("- Viết API nội bộ"), ask);
        }
        service.prepare("-9", 1L, withoutContent, "tuyển 2 người");
        assertNull(service.writeIfAsked("-9", 1L, "công ty có bao nhiêu nhân viên?"));
        assertTrue(service.writeIfAsked("-9", 1L, "viết giúp tôi").contains("XEM LẠI"));
    }

    @Test
    void keepsAskingWhenWritingFailsAndNeverOverwritesUserContent() throws Exception {
        when(gemini.callGeminiJson(anyString(), anyInt(), anyInt())).thenReturn(Mono.error(new RuntimeException("429")));
        String args = FULL.replace("\"requirements\":\"1 năm kinh nghiệm Java\",", "");

        String reply = service.prepare("-1", 1L, new ObjectMapper().readTree(args), "viết giúp tôi");

        assertTrue(reply.contains("CẦN BỔ SUNG") && reply.contains("Phát triển ứng dụng web nội bộ"), reply);
    }

    @Test
    void cancelUnknownDepartmentAndUnlinkedAccountCreateNothing() throws Exception {
        assertTrue(prepare(1L, FULL.replace("phòng Công nghệ", "Vũ trụ")).contains("Các phòng hiện có: Kỹ thuật, Công nghệ"));
        prepare(1L, FULL);
        assertTrue(service.handleReply("-1", 1L, "HỦY").contains("Đã hủy"));
        assertNull(service.handleReply("-1", 1L, "xác nhận"));
        assertTrue(prepare(null, FULL).contains("chưa liên kết"));
        verifyNoInteractions(requisitions);
    }

    @Test
    void keepsDraftWhenTheSystemRejectsIt() throws Exception {
        when(requisitions.createRequisition(any(), any(), any(), any()))
                .thenThrow(AppException.badRequest("Phòng ban tuyển dụng đã bị khóa"));
        prepare(1L, FULL);

        assertTrue(service.handleReply("-1", 1L, "xác nhận").contains("Phòng ban tuyển dụng đã bị khóa"));
        assertTrue(service.handleReply("-1", 1L, "hủy").contains("Đã hủy"));
    }

    private String prepare(Long actorId, String args) throws Exception {
        return service.prepare("-1", actorId, new ObjectMapper().readTree(args), "");
    }

    private static Department department(Long id, String name) {
        Department department = new Department();
        department.setId(id);
        department.setTenPhong(name);
        return department;
    }
}
