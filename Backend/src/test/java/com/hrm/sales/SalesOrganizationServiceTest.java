package com.hrm.sales;

import com.hrm.common.entity.Role;
import com.hrm.employee.service.EmployeeHistoryService;
import com.hrm.exception.AppException;
import com.hrm.notification.service.NotificationService;
import com.hrm.recruitment.entity.JobRequisition;
import com.hrm.recruitment.entity.JobRequisitionStatus;
import com.hrm.recruitment.service.JobRequisitionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.hrm.sales.SalesAccess.Actor;
import static com.hrm.sales.SalesAccess.MemberCapabilities;
import static com.hrm.sales.SalesCommands.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SalesOrganizationServiceTest {

    @Mock private JdbcTemplate jdbc;
    @Mock private SalesAccess access;
    @Mock private SalesWorkspaceService workspace;
    @Mock private NotificationService notifications;
    @Mock private EmployeeHistoryService employeeHistoryService;
    @Mock private JobRequisitionService jobRequisitionService;

    private SalesOrganizationService service;

    @BeforeEach
    void setUp() {
        service = new SalesOrganizationService(
                jdbc, access, workspace, notifications, employeeHistoryService, jobRequisitionService);
    }

    @Test
    void sdrTitleRestrictsQuotationAndContractButAllowsCustomer() {
        SalesAccess realAccess = new SalesAccess(jdbc);
        Actor sdr = new Actor(10L, Role.NHAN_VIEN, 5L, "SALES");
        when(jdbc.queryForList(contains("FROM sales_member_profiles p"), eq(10L)))
                .thenReturn(List.of(Map.of(
                        "sales_title", "SDR",
                        "team_id", 2L,
                        "can_manage_customers", true,
                        "can_create_quotations", false,
                        "can_create_contracts", false,
                        "can_send_handovers", false,
                        "can_assign_tasks", false,
                        "leads_team", false
                )));

        assertDoesNotThrow(() -> realAccess.requireCapability(sdr, "CUSTOMER", "blocked"));
        assertThrows(AppException.class, () -> realAccess.requireCapability(sdr, "QUOTATION", "blocked"));
        assertThrows(AppException.class, () -> realAccess.requireCapability(sdr, "CONTRACT", "blocked"));
        assertThrows(AppException.class, () -> realAccess.requireCapability(sdr, "HANDOVER", "blocked"));
    }

    @Test
    void managerUpdatesMemberProfileAndSyncsUserTitleAndHistory() {
        Actor manager = new Actor(1L, Role.TRUONG_PHONG, 5L, "SALES");
        Actor employee = new Actor(10L, Role.NHAN_VIEN, 5L, "SALES");
        when(access.actor(1L)).thenReturn(manager);
        when(access.actor(10L)).thenReturn(employee);
        when(jdbc.queryForList("SELECT chuc_vu FROM users WHERE id = ?", 10L))
                .thenReturn(List.of(Map.of("chuc_vu", "Nhân viên")));

        SalesMemberProfileCommand cmd = new SalesMemberProfileCommand(
                null, "SDR", new BigDecimal("150000000"), 25,
                true, false, false, false, false);

        service.updateMemberProfile(1L, 10L, cmd);

        verify(jdbc).update(contains("INSERT INTO sales_member_profiles"), eq(10L), eq(5L), isNull(),
                eq("SDR"), eq(new BigDecimal("150000000")), eq(25),
                eq(true), eq(false), eq(false), eq(false), eq(false), eq(1L));
        verify(jdbc).update("UPDATE users SET chuc_vu = ? WHERE id = ?",
                SalesAccess.SalesTitle.SDR.label, 10L);
        verify(employeeHistoryService).logHistory(eq(10L), eq("PROMOTED"), eq("Nhân viên"),
                eq(SalesAccess.SalesTitle.SDR.label), anyString());
    }

    @Test
    void regularEmployeeCannotAssignTaskToAnotherEmployee() {
        Actor employeeA = new Actor(10L, Role.NHAN_VIEN, 5L, "SALES");
        Actor employeeB = new Actor(11L, Role.NHAN_VIEN, 5L, "SALES");
        when(access.actor(10L)).thenReturn(employeeA);
        when(access.actor(11L)).thenReturn(employeeB);
        when(access.capabilities(employeeA)).thenReturn(new MemberCapabilities(
                "ACCOUNT_EXECUTIVE", "AE", 2L, true, true, true, true, false, false));
        when(jdbc.queryForList(contains("FROM sales_member_profiles WHERE user_id"), eq(11L)))
                .thenReturn(List.of(Map.of("team_id", 2L)));
        when(jdbc.queryForList(contains("FROM sales_teams WHERE lead_user_id"), eq(10L)))
                .thenReturn(List.of());

        SalesTaskCommand cmd = new SalesTaskCommand(
                "Gọi khách hàng mới", "Khảo sát nhu cầu", "PROSPECTING", "HIGH",
                11L, null, null, null, LocalDate.now().plusDays(2));

        assertThrows(AppException.class, () -> service.createTask(10L, cmd));
    }

    @Test
    void teamLeadCanAssignTaskToMemberInLedTeam() {
        Actor lead = new Actor(10L, Role.NHAN_VIEN, 5L, "SALES");
        Actor member = new Actor(11L, Role.NHAN_VIEN, 5L, "SALES");
        when(access.actor(10L)).thenReturn(lead);
        when(access.actor(11L)).thenReturn(member);
        when(access.capabilities(lead)).thenReturn(new MemberCapabilities(
                "SALES_TEAM_LEAD", "Team Lead", 2L, true, true, true, true, true, true));
        when(jdbc.queryForList(contains("FROM sales_member_profiles WHERE user_id"), eq(11L)))
                .thenReturn(List.of(Map.of("team_id", 2L)));
        when(jdbc.queryForList(contains("FROM sales_teams WHERE lead_user_id"), eq(10L)))
                .thenReturn(List.of(Map.of("id", 2L)));
        when(workspace.insert(contains("INSERT INTO sales_tasks"), any(Object[].class))).thenReturn(99L);

        SalesTaskCommand cmd = new SalesTaskCommand(
                "Chốt phạm vi báo giá", "Liên hệ khách hàng ABC", "PROPOSAL", "HIGH",
                11L, null, null, null, LocalDate.now().plusDays(3));

        long taskId = service.createTask(10L, cmd);
        assertEquals(99L, taskId);
        verify(notifications).createNotification(eq(11L), eq("SALES_TASK"), contains("Chốt phạm vi báo giá"), anyString(), eq("binh_thuong"), eq("/sales?tab=tasks"));
    }

    @Test
    void employeeCannotSelfApproveSubmittedTask() {
        Actor employee = new Actor(10L, Role.NHAN_VIEN, 5L, "SALES");
        when(access.actor(10L)).thenReturn(employee);
        when(access.capabilities(employee)).thenReturn(new MemberCapabilities(
                "SALES_TEAM_LEAD", "Team Lead", 2L, true, true, true, true, true, true));
        when(jdbc.queryForList(contains("FROM sales_teams WHERE lead_user_id"), eq(10L)))
                .thenReturn(List.of(Map.of("id", 2L)));
        when(workspace.row("SELECT * FROM sales_tasks WHERE id = ? FOR UPDATE", 50L))
                .thenReturn(Map.of(
                        "id", 50L,
                        "department_id", 5L,
                        "team_id", 2L,
                        "status", "IN_REVIEW",
                        "assignee_id", 10L,
                        "created_by", 1L,
                        "title", "Chăm sóc KH",
                        "version", 1L
                ));

        assertThrows(AppException.class, () -> service.transitionTask(10L, 50L,
                new SalesTaskTransitionCommand("APPROVE", "Tự duyệt", 1L)));
    }

    @Test
    void managerConvertsStaffingRequestIntoSubmittedHrRequisition() {
        Actor manager = new Actor(1L, Role.TRUONG_PHONG, 5L, "SALES");
        when(access.actor(1L)).thenReturn(manager);
        when(workspace.row("SELECT * FROM sales_staffing_requests WHERE id = ? FOR UPDATE", 7L))
                .thenReturn(Map.of(
                        "id", 7L,
                        "request_code", "SR-KD-2026-ABC123",
                        "department_id", 5L,
                        "title", "Tuyển thêm 2 Chuyên viên Kinh doanh B2B",
                        "sales_title_needed", "ACCOUNT_EXECUTIVE",
                        "quantity", 2,
                        "reason", "Quá tải 45 khách hàng active",
                        "status", "PENDING",
                        "requested_by", 10L
                ));
        JobRequisition pending = JobRequisition.builder().id(88L).status(JobRequisitionStatus.PENDING_APPROVAL).build();
        when(jobRequisitionService.createRequisition(eq(1L), any(), isNull(), anyString())).thenReturn(pending);

        Map<String, Object> result = service.decideStaffingRequest(1L, 7L, new SalesStaffingDecisionCommand(
                "CONVERT_TO_REQUISITION", "Đồng ý tuyển thêm", "15000000 - 25000000", "Chuyên viên", "Toàn thời gian", true));

        assertEquals("CONVERTED_TO_REQUISITION", result.get("status"));
        assertEquals(88L, result.get("requisitionId"));
        verify(jobRequisitionService).createRequisition(eq(1L), any(), isNull(), anyString());
        verify(jobRequisitionService, never()).submitRequisition(anyLong(), anyLong(), any(), any());
        verify(jdbc).update(contains("SET status = 'CONVERTED_TO_REQUISITION'"), eq(1L), eq("Đồng ý tuyển thêm"), eq(88L), eq(7L));
    }

    @Test
    void managerCreatesDraftHrRequisitionWhenSubmitNowIsFalse() {
        Actor manager = new Actor(1L, Role.TRUONG_PHONG, 5L, "SALES");
        when(access.actor(1L)).thenReturn(manager);
        JobRequisition draft = JobRequisition.builder().id(99L).status(JobRequisitionStatus.DRAFT).build();
        when(jobRequisitionService.createDraftRequisition(eq(1L), any(), isNull(), anyString())).thenReturn(draft);

        JobRequisition created = service.createHrRequisition(1L, new SalesHrRequisitionCommand(
                "Tuyển 1 Presales", "NHAN_VIEN", 1, "Hỗ trợ kỹ thuật báo giá",
                "Có kinh nghiệm presales ERP", "Tư vấn giải pháp và chuẩn bị tài liệu chào giá ERP",
                "18000000 - 25000000", "Chuyên viên", "Toàn thời gian", false));

        assertEquals(JobRequisitionStatus.DRAFT, created.getStatus());
        verify(jobRequisitionService).createDraftRequisition(eq(1L), any(), isNull(), anyString());
        verify(jobRequisitionService, never()).createRequisition(anyLong(), any(), any(), any());
        verify(jobRequisitionService, never()).submitRequisition(anyLong(), anyLong(), any(), any());
    }
}
