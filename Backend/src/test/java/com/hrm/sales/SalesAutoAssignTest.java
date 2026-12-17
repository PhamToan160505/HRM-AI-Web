package com.hrm.sales;

import com.hrm.common.entity.Role;
import com.hrm.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.hrm.sales.SalesAccess.Actor;
import static com.hrm.sales.SalesCommands.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SalesAutoAssignTest {

    @Mock private JdbcTemplate jdbc;
    @Mock private SalesAccess access;

    private SalesWorkspaceService workspace;

    @BeforeEach
    void setUp() {
        workspace = new SalesWorkspaceService(jdbc, access);
    }

    private static Map<String, Object> candidate(long id, String name, int active, int max, String lastAssigned) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", id);
        m.put("ho_ten", name);
        m.put("role", "NHAN_VIEN");
        m.put("team_id", 1L);
        m.put("team_name", "B2B");
        m.put("sales_title", "ACCOUNT_EXECUTIVE");
        m.put("max_active_customers", max);
        m.put("active_customers", active);
        m.put("last_assigned_at", lastAssigned);
        return m;
    }

    @Test
    void pickBestOwnerPrefersUnderCapacityLowestUtilizationAndOldestAssigned() {
        when(jdbc.queryForList(contains("FROM users u"), eq(3L), isNull(), isNull()))
                .thenReturn(List.of(
                        candidate(10L, "Nguyễn Overloaded", 22, 20, "2026-01-01 08:00:00"),
                        candidate(11L, "Trần Recent", 4, 20, "2026-12-09 10:00:00"),
                        candidate(12L, "Lê Oldest", 4, 20, "2026-12-01 09:00:00"),
                        candidate(13L, "Phạm Heavy", 10, 20, null)
                ));

        Map<String, Object> best = workspace.pickBestOwner(3L, null);
        assertEquals(12L, ((Number) best.get("id")).longValue());
        assertEquals("Lê Oldest", best.get("ho_ten"));
    }

    @Test
    void regularEmployeeCannotEnableAutoAssign() {
        Actor employee = new Actor(10L, Role.NHAN_VIEN, 3L, "SALES");
        when(access.actor(10L)).thenReturn(employee);

        Customer cmd = new Customer("Công ty XYZ", null, "xyz@example.test", "0901234567",
                "HCM", "Website", null, null, true, 0L, true, null);

        assertThrows(AppException.class, () -> workspace.saveCustomer(10L, null, cmd));
    }

    @Test
    void rebalanceDryRunPlansTransfersWithoutMutatingDatabase() {
        Actor manager = new Actor(1L, Role.TRUONG_PHONG, 3L, "SALES");
        when(access.actor(1L)).thenReturn(manager);
        when(jdbc.queryForList(contains("FROM users u"), eq(3L), isNull(), isNull()))
                .thenReturn(List.of(
                        candidate(10L, "Nguyễn Quá Tải", 3, 2, "2026-12-01 08:00:00"),
                        candidate(11L, "Trần Còn Trống", 0, 2, null)
                ));
        when(jdbc.queryForList(contains("FROM sales_customers c"), eq(3L), eq(10L)))
                .thenReturn(List.of(
                        Map.of("id", 501L, "name", "Khách hàng Mới A", "version", 0L, "has_contract", 0, "in_negotiation", 0)
                ));

        Map<String, Object> result = workspace.rebalanceCustomers(1L, new SalesRebalanceCommand(null, true, 10));

        assertEquals(true, result.get("dryRun"));
        assertEquals(1, result.get("transferCount"));
        verify(jdbc, never()).update(contains("UPDATE sales_customers"), any(), any());
    }

    @Test
    void rebalanceApplyUpdatesOwnerAndWritesAuditEvent() {
        Actor manager = new Actor(1L, Role.TRUONG_PHONG, 3L, "SALES");
        when(access.actor(1L)).thenReturn(manager);
        when(jdbc.queryForList(contains("FROM users u"), eq(3L), isNull(), isNull()))
                .thenReturn(List.of(
                        candidate(10L, "Nguyễn Quá Tải", 3, 2, "2026-12-01 08:00:00"),
                        candidate(11L, "Trần Còn Trống", 0, 2, null)
                ));
        when(jdbc.queryForList(contains("FROM sales_customers c"), eq(3L), eq(10L)))
                .thenReturn(List.of(
                        Map.of("id", 501L, "name", "Khách hàng Mới A", "version", 0L, "has_contract", 0, "in_negotiation", 0)
                ));

        Map<String, Object> result = workspace.rebalanceCustomers(1L, new SalesRebalanceCommand(null, false, 10));

        assertEquals(false, result.get("dryRun"));
        assertEquals(1, result.get("transferCount"));
        verify(jdbc).update(contains("UPDATE sales_customers SET owner_id = ?"), eq(11L), eq(501L));
        verify(jdbc).update(contains("INSERT INTO sales_events"), eq(501L), eq("CUSTOMER"), eq(501L), eq("AUTO_REBALANCED"), eq(1L), contains("Cân bằng tải tự động"));
    }
}
