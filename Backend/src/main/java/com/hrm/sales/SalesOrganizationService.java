package com.hrm.sales;

import com.hrm.common.entity.Role;
import com.hrm.employee.service.EmployeeHistoryService;
import com.hrm.exception.AppException;
import com.hrm.notification.service.NotificationService;
import com.hrm.recruitment.controller.JobRequisitionController.RequisitionRequest;
import com.hrm.recruitment.entity.JobRequisition;
import com.hrm.recruitment.service.JobRequisitionService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

import static com.hrm.sales.SalesAccess.SalesTitle;
import static com.hrm.sales.SalesCommands.*;
import static com.hrm.sales.SalesWorkspaceService.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SalesOrganizationService {
    private static final Set<String> VALID_TASK_TYPES = Set.of(
            "PROSPECTING", "FOLLOW_UP", "PROPOSAL", "NEGOTIATION", "CONTRACT", "HANDOVER", "OTHER");
    private static final Set<String> VALID_PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH", "URGENT");
    private static final Set<String> VALID_URGENCIES = Set.of("LOW", "NORMAL", "HIGH", "CRITICAL");

    private final JdbcTemplate jdbc;
    private final SalesAccess access;
    private final SalesWorkspaceService workspace;
    private final NotificationService notifications;
    private final EmployeeHistoryService employeeHistoryService;
    private final JobRequisitionService jobRequisitionService;

    // =========================================================================
    // 1. TỔ CHỨC ĐỘI NHÓM, CHỨC DANH CHUYÊN MÔN & KPI TẢI CÔNG VIỆC
    // =========================================================================

    public Map<String, Object> organization(long actorId) {
        var actor = access.actor(actorId);
        access.requireSales(actor);
        Long salesDeptId = resolveSalesDepartmentId(actor);

        List<Map<String, Object>> teams = salesDeptId == null ? List.of() : jdbc.queryForList("""
                SELECT t.*, u.ho_ten AS lead_name,
                       (SELECT COUNT(*) FROM sales_member_profiles p WHERE p.team_id = t.id) AS member_count,
                       (SELECT COUNT(*) FROM sales_tasks st WHERE st.team_id = t.id AND st.status IN ('TODO', 'IN_PROGRESS', 'IN_REVIEW')) AS open_task_count
                FROM sales_teams t
                LEFT JOIN users u ON u.id = t.lead_user_id
                WHERE t.department_id = ?
                ORDER BY t.active DESC, t.name ASC
                """, salesDeptId);

        YearMonth currentMonth = YearMonth.now();
        LocalDate monthStart = currentMonth.atDay(1);
        LocalDate monthEnd = currentMonth.atEndOfMonth();

        List<Map<String, Object>> rawMembers = salesDeptId == null ? List.of() : jdbc.queryForList("""
                SELECT u.id, u.ma_nhan_vien, u.ho_ten, u.email, u.role, u.chuc_vu, u.department_id,
                       p.team_id, t.name AS team_name, p.sales_title,
                       COALESCE(p.monthly_revenue_target, 0) AS monthly_revenue_target,
                       COALESCE(p.max_active_customers, 20) AS max_active_customers,
                       p.can_manage_customers, p.can_create_quotations, p.can_create_contracts,
                       p.can_send_handovers, p.can_assign_tasks,
                       (SELECT COUNT(*) FROM sales_customers c WHERE c.owner_id = u.id AND c.active = TRUE) AS active_customers,
                       (SELECT COUNT(*) FROM sales_opportunities o JOIN sales_customers c ON c.id = o.customer_id
                        WHERE c.owner_id = u.id AND o.stage NOT IN ('WON', 'LOST')) AS open_opportunities,
                       (SELECT COALESCE(SUM(o.expected_value), 0) FROM sales_opportunities o JOIN sales_customers c ON c.id = o.customer_id
                        WHERE c.owner_id = u.id AND o.stage NOT IN ('WON', 'LOST')) AS pipeline_value,
                       (SELECT COALESCE(SUM(q.total_amount), 0) FROM sales_contracts k
                        JOIN sales_quotations q ON q.id = k.quotation_id
                        JOIN sales_opportunities o ON o.id = q.opportunity_id
                        JOIN sales_customers c ON c.id = o.customer_id
                        WHERE c.owner_id = u.id AND k.status = 'CONFIRMED'
                          AND k.signed_date BETWEEN ? AND ?) AS monthly_revenue,
                       (SELECT COUNT(*) FROM sales_tasks st WHERE st.assignee_id = u.id AND st.status IN ('TODO', 'IN_PROGRESS', 'IN_REVIEW')) AS open_tasks,
                       (SELECT COUNT(*) FROM sales_tasks st WHERE st.assignee_id = u.id AND st.status IN ('TODO', 'IN_PROGRESS', 'IN_REVIEW') AND st.due_date < CURDATE()) AS overdue_tasks,
                       (SELECT COUNT(*) FROM sales_tasks st WHERE st.assignee_id = u.id AND st.status = 'DONE') AS completed_tasks
                FROM users u
                LEFT JOIN sales_member_profiles p ON p.user_id = u.id
                LEFT JOIN sales_teams t ON t.id = p.team_id
                WHERE u.active = b'1'
                  AND u.department_id = ?
                  AND u.role IN ('NHAN_VIEN', 'TRUONG_PHONG', 'GIAM_DOC_PHONG_BAN')
                ORDER BY FIELD(u.role, 'GIAM_DOC_PHONG_BAN', 'TRUONG_PHONG', 'NHAN_VIEN'), u.ho_ten ASC
                """, monthStart, monthEnd, salesDeptId);

        List<Map<String, Object>> members = new ArrayList<>();
        int overloadedCount = 0;
        for (Map<String, Object> row : rawMembers) {
            Map<String, Object> item = new LinkedHashMap<>(row);
            Role memberRole = Role.valueOf(String.valueOf(row.get("role")));
            SalesTitle title = row.get("sales_title") != null
                    ? SalesTitle.parse(String.valueOf(row.get("sales_title")))
                    : SalesTitle.defaultForRole(memberRole);
            boolean isMgr = memberRole == Role.TRUONG_PHONG || memberRole == Role.GIAM_DOC_PHONG_BAN;
            item.put("sales_title", title.name());
            item.put("sales_title_label", title.label);
            item.put("can_manage_customers", isMgr || boolOr(row.get("can_manage_customers"), true));
            item.put("can_create_quotations", isMgr || boolOr(row.get("can_create_quotations"), true));
            item.put("can_create_contracts", isMgr || boolOr(row.get("can_create_contracts"), true));
            item.put("can_send_handovers", isMgr || boolOr(row.get("can_send_handovers"), true));
            item.put("can_assign_tasks", isMgr || boolOr(row.get("can_assign_tasks"), title == SalesTitle.SALES_TEAM_LEAD));

            long activeCustomers = ((Number) row.get("active_customers")).longValue();
            int maxCustomers = ((Number) row.get("max_active_customers")).intValue();
            boolean overloaded = maxCustomers > 0 && activeCustomers > maxCustomers;
            if (overloaded) overloadedCount++;
            item.put("overloaded", overloaded);

            BigDecimal target = toDecimal(row.get("monthly_revenue_target"));
            BigDecimal actual = toDecimal(row.get("monthly_revenue"));
            BigDecimal kpiPercent = target.signum() > 0
                    ? actual.multiply(BigDecimal.valueOf(100)).divide(target, 1, RoundingMode.HALF_UP)
                    : null;
            item.put("kpi_percent", kpiPercent);
            members.add(item);
        }

        List<Map<String, Object>> titleDefinitions = Arrays.stream(SalesTitle.values())
                .map(SalesTitle::toMetadata)
                .toList();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("departmentId", salesDeptId);
        summary.put("month", currentMonth.toString());
        summary.put("totalMembers", members.size());
        summary.put("activeTeams", teams.stream().filter(t -> boolOr(t.get("active"), false)).count());
        summary.put("overloadedMembers", overloadedCount);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", summary);
        result.put("teams", teams);
        result.put("members", members);
        result.put("titleDefinitions", titleDefinitions);
        return result;
    }

    @Transactional
    public long saveTeam(long actorId, Long id, SalesTeamCommand command) {
        var actor = access.actor(actorId);
        access.requireManager(actor);
        Long salesDeptId = resolveSalesDepartmentId(actor);
        if (salesDeptId == null) {
            throw AppException.badRequest("Chưa có phòng Kinh doanh trong hệ thống");
        }
        String code = command.code().trim().toUpperCase(Locale.ROOT);
        String name = command.name().trim();
        if (command.leadUserId() != null) {
            var lead = access.actor(command.leadUserId());
            if (!Objects.equals(lead.departmentId(), salesDeptId)) {
                throw AppException.badRequest("Trưởng nhóm phải thuộc phòng Kinh doanh");
            }
        }
        Long dup = jdbc.queryForObject("""
                SELECT COUNT(*) FROM sales_teams
                WHERE department_id = ? AND id <> ?
                  AND (UPPER(code) = ? OR LOWER(TRIM(name)) = LOWER(?))
                """, Long.class, salesDeptId, id == null ? 0L : id, code, name);
        if (dup != null && dup > 0) {
            throw AppException.conflict("Mã nhóm hoặc tên nhóm Kinh doanh đã tồn tại");
        }

        long teamId;
        if (id == null) {
            teamId = workspace.insert("""
                    INSERT INTO sales_teams(department_id, code, name, lead_user_id, description, active, created_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, salesDeptId, code, name, command.leadUserId(), clean(command.description()), command.active(), actorId);
        } else {
            var existing = workspace.row("SELECT * FROM sales_teams WHERE id = ?", id);
            if (!Objects.equals(number(existing, "department_id"), salesDeptId)) {
                throw AppException.forbidden("Nhóm không thuộc phạm vi phòng Kinh doanh");
            }
            teamId = id;
            jdbc.update("""
                    UPDATE sales_teams
                    SET code = ?, name = ?, lead_user_id = ?, description = ?, active = ?, updated_at = NOW(6)
                    WHERE id = ?
                    """, code, name, command.leadUserId(), clean(command.description()), command.active(), id);
        }

        if (command.leadUserId() != null) {
            ensureLeadProfile(command.leadUserId(), salesDeptId, teamId, actorId);
            safeNotify(command.leadUserId(), "SALES_TEAM",
                    "Phân công Trưởng nhóm Kinh doanh: " + name,
                    "Bạn được phân công phụ trách nhóm " + name + " (" + code + ").",
                    "binh_thuong", "/sales?tab=organization");
        }
        return teamId;
    }

    @Transactional
    public void updateMemberProfile(long actorId, long targetUserId, SalesMemberProfileCommand command) {
        var actor = access.actor(actorId);
        access.requireManager(actor);
        Long salesDeptId = resolveSalesDepartmentId(actor);
        var target = access.actor(targetUserId);
        if (salesDeptId == null || !Objects.equals(target.departmentId(), salesDeptId)) {
            throw AppException.forbidden("Chỉ được cập nhật chức danh và phân quyền cho nhân sự thuộc phòng Kinh doanh");
        }
        if (actor.role() == Role.TRUONG_PHONG && target.role() != Role.NHAN_VIEN && actor.id() != target.id()) {
            throw AppException.forbidden("Trưởng phòng chỉ được phân quyền cho nhân viên cấp dưới trong phòng");
        }

        SalesTitle title = SalesTitle.parse(command.salesTitle());
        if (command.teamId() != null) {
            var team = workspace.row("SELECT * FROM sales_teams WHERE id = ?", command.teamId());
            if (!Objects.equals(number(team, "department_id"), salesDeptId)) {
                throw AppException.badRequest("Nhóm được chọn không thuộc phòng Kinh doanh");
            }
        }

        boolean isMgr = target.role() == Role.TRUONG_PHONG || target.role() == Role.GIAM_DOC_PHONG_BAN;
        boolean canCustomers = isMgr || (command.canManageCustomers() != null ? command.canManageCustomers() : title.defaultManageCustomers);
        boolean canQuotes = isMgr || (command.canCreateQuotations() != null ? command.canCreateQuotations() : title.defaultCreateQuotations);
        boolean canContracts = isMgr || (command.canCreateContracts() != null ? command.canCreateContracts() : title.defaultCreateContracts);
        boolean canHandovers = isMgr || (command.canSendHandovers() != null ? command.canSendHandovers() : title.defaultSendHandovers);
        boolean canAssign = isMgr || (command.canAssignTasks() != null ? command.canAssignTasks() : title.defaultAssignTasks);

        jdbc.update("""
                INSERT INTO sales_member_profiles(
                    user_id, department_id, team_id, sales_title, monthly_revenue_target, max_active_customers,
                    can_manage_customers, can_create_quotations, can_create_contracts, can_send_handovers,
                    can_assign_tasks, updated_by, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(6))
                ON DUPLICATE KEY UPDATE
                    department_id = VALUES(department_id),
                    team_id = VALUES(team_id),
                    sales_title = VALUES(sales_title),
                    monthly_revenue_target = VALUES(monthly_revenue_target),
                    max_active_customers = VALUES(max_active_customers),
                    can_manage_customers = VALUES(can_manage_customers),
                    can_create_quotations = VALUES(can_create_quotations),
                    can_create_contracts = VALUES(can_create_contracts),
                    can_send_handovers = VALUES(can_send_handovers),
                    can_assign_tasks = VALUES(can_assign_tasks),
                    updated_by = VALUES(updated_by),
                    updated_at = NOW(6)
                """, targetUserId, salesDeptId, command.teamId(), title.name(),
                command.monthlyRevenueTarget(), command.maxActiveCustomers(),
                canCustomers, canQuotes, canContracts, canHandovers, canAssign, actorId);

        // Đồng bộ chức vụ sang hồ sơ nhân sự (users.chuc_vu) và ghi lịch sử thăng tiến/điều chuyển
        List<Map<String, Object>> userRows = jdbc.queryForList("SELECT chuc_vu FROM users WHERE id = ?", targetUserId);
        String oldTitle = userRows.isEmpty() ? null : text(userRows.get(0), "chuc_vu");
        if (!Objects.equals(oldTitle, title.label)) {
            jdbc.update("UPDATE users SET chuc_vu = ? WHERE id = ?", title.label, targetUserId);
            employeeHistoryService.logHistory(targetUserId, "PROMOTED", oldTitle, title.label,
                    "Cập nhật chức danh chuyên môn Kinh doanh");
        }

        safeNotify(targetUserId, "SALES_PROFILE",
                "Cập nhật chức danh & phân quyền Kinh doanh",
                "Chức danh của bạn được cập nhật thành " + title.label
                        + " (chỉ tiêu tháng: " + command.monthlyRevenueTarget().toPlainString() + " VNĐ).",
                "binh_thuong", "/sales?tab=organization");
    }

    // =========================================================================
    // 2. GIAO VIỆC & THEO DÕI CÔNG VIỆC NỘI BỘ PHÒNG KINH DOANH
    // =========================================================================

    public List<Map<String, Object>> tasks(long actorId) {
        var actor = access.actor(actorId);
        access.requireSales(actor);
        Long salesDeptId = resolveSalesDepartmentId(actor);
        if (salesDeptId == null) return List.of();

        var caps = access.capabilities(actor);
        Set<Long> ledTeamIds = findLedTeamIds(actorId);
        boolean canSeeAll = actor.manager();

        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT t.*,
                       assignee.ho_ten AS assignee_name,
                       creator.ho_ten AS creator_name,
                       reviewer.ho_ten AS reviewer_name,
                       tm.name AS team_name,
                       c.name AS customer_name,
                       o.title AS opportunity_title
                FROM sales_tasks t
                JOIN users assignee ON assignee.id = t.assignee_id
                JOIN users creator ON creator.id = t.created_by
                LEFT JOIN users reviewer ON reviewer.id = t.reviewed_by
                LEFT JOIN sales_teams tm ON tm.id = t.team_id
                LEFT JOIN sales_customers c ON c.id = t.customer_id
                LEFT JOIN sales_opportunities o ON o.id = t.opportunity_id
                WHERE t.department_id = ?
                ORDER BY FIELD(t.status, 'IN_REVIEW', 'IN_PROGRESS', 'TODO', 'DONE', 'CANCELLED'),
                         t.due_date ASC, t.id DESC
                """, salesDeptId);

        List<Map<String, Object>> visible = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            long assigneeId = number(row, "assignee_id");
            long createdBy = number(row, "created_by");
            Long teamId = row.get("team_id") == null ? null : number(row, "team_id");
            boolean inLedTeam = teamId != null && ledTeamIds.contains(teamId);
            if (!canSeeAll && actor.id() != assigneeId && actor.id() != createdBy && !inLedTeam) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>(row);
            String status = text(row, "status");
            boolean canReview = (actor.manager() || (caps.canAssignTasks() && inLedTeam))
                    && (actor.id() != assigneeId || (actor.manager() && actor.id() == createdBy));
            item.put("can_start", "TODO".equals(status) && (actor.id() == assigneeId || actor.manager()));
            item.put("can_submit", Set.of("TODO", "IN_PROGRESS").contains(status) && (actor.id() == assigneeId || actor.manager()));
            item.put("can_review", "IN_REVIEW".equals(status) && canReview);
            item.put("can_cancel", Set.of("TODO", "IN_PROGRESS", "IN_REVIEW").contains(status) && (actor.manager() || actor.id() == createdBy));
            visible.add(item);
        }
        return visible;
    }

    @Transactional
    public long createTask(long actorId, SalesTaskCommand command) {
        var actor = access.actor(actorId);
        access.requireSales(actor);
        Long salesDeptId = resolveSalesDepartmentId(actor);
        if (salesDeptId == null) throw AppException.badRequest("Chưa xác định được phòng Kinh doanh");

        String taskType = normalizeChoice(command.taskType(), VALID_TASK_TYPES, "Loại công việc không hợp lệ");
        String priority = normalizeChoice(command.priority(), VALID_PRIORITIES, "Mức ưu tiên không hợp lệ");

        var assignee = access.actor(command.assigneeId());
        if (!Objects.equals(assignee.departmentId(), salesDeptId)) {
            throw AppException.badRequest("Người được giao việc phải thuộc phòng Kinh doanh");
        }

        var actorCaps = access.capabilities(actor);
        Long resolvedTeamId = command.teamId();
        if (resolvedTeamId == null) {
            resolvedTeamId = findMemberTeamId(command.assigneeId());
        } else {
            var team = workspace.row("SELECT * FROM sales_teams WHERE id = ?", resolvedTeamId);
            if (!Objects.equals(number(team, "department_id"), salesDeptId)) {
                throw AppException.badRequest("Nhóm được chọn không thuộc phòng Kinh doanh");
            }
        }

        if (!actor.manager() && actor.id() != command.assigneeId()) {
            Set<Long> ledTeamIds = findLedTeamIds(actorId);
            Long assigneeTeamId = findMemberTeamId(command.assigneeId());
            boolean allowedTeamLead = actorCaps.canAssignTasks()
                    && (assigneeTeamId != null && ledTeamIds.contains(assigneeTeamId)
                        || (resolvedTeamId != null && ledTeamIds.contains(resolvedTeamId)));
            if (!allowedTeamLead) {
                throw AppException.forbidden("Chỉ quản lý Kinh doanh hoặc Trưởng nhóm mới được giao việc cho người khác");
            }
        }

        Long customerId = command.customerId();
        Long opportunityId = command.opportunityId();
        if (opportunityId != null) {
            var opp = workspace.opportunity(actorId, opportunityId, false);
            long oppCustomerId = number(opp, "customer_id");
            if (customerId != null && customerId != oppCustomerId) {
                throw AppException.badRequest("Cơ hội không thuộc khách hàng đã chọn");
            }
            customerId = oppCustomerId;
        } else if (customerId != null) {
            workspace.customer(actorId, customerId, false);
        }

        long id = workspace.insert("""
                INSERT INTO sales_tasks(
                    department_id, team_id, customer_id, opportunity_id, title, description,
                    task_type, priority, status, assignee_id, created_by, due_date
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'TODO', ?, ?, ?)
                """, salesDeptId, resolvedTeamId, customerId, opportunityId,
                command.title().trim(), clean(command.description()),
                taskType, priority, command.assigneeId(), actorId, command.dueDate());

        if (command.assigneeId() != actorId) {
            safeNotify(command.assigneeId(), "SALES_TASK",
                    "Công việc Kinh doanh mới: " + command.title().trim(),
                    "Hạn hoàn thành: " + command.dueDate() + " · Ưu tiên: " + priority,
                    "URGENT".equals(priority) ? "khan_cap" : "binh_thuong",
                    "/sales?tab=tasks");
        }
        return id;
    }

    @Transactional
    public void transitionTask(long actorId, long taskId, SalesTaskTransitionCommand command) {
        var actor = access.actor(actorId);
        access.requireSales(actor);
        var task = workspace.row("SELECT * FROM sales_tasks WHERE id = ? FOR UPDATE", taskId);
        Long salesDeptId = resolveSalesDepartmentId(actor);
        if (!actor.ceo() && !Objects.equals(number(task, "department_id"), salesDeptId)) {
            throw AppException.forbidden("Công việc nằm ngoài phạm vi phòng Kinh doanh");
        }
        version(task, command.version());

        String current = text(task, "status");
        String action = command.action().trim().toUpperCase(Locale.ROOT);
        long assigneeId = number(task, "assignee_id");
        long createdBy = number(task, "created_by");
        Long teamId = task.get("team_id") == null ? null : number(task, "team_id");
        boolean isTeamLeadOfTask = access.capabilities(actor).canAssignTasks()
                && teamId != null && findLedTeamIds(actorId).contains(teamId);

        switch (action) {
            case "START" -> {
                if (!"TODO".equals(current)) throw AppException.conflict("Chỉ bắt đầu công việc đang ở trạng thái Chờ làm");
                if (actor.id() != assigneeId && !actor.manager()) {
                    throw AppException.forbidden("Chỉ người được giao hoặc quản lý mới được bắt đầu công việc");
                }
                jdbc.update("UPDATE sales_tasks SET status = 'IN_PROGRESS', version = version + 1, updated_at = NOW(6) WHERE id = ?", taskId);
            }
            case "SUBMIT" -> {
                if (!Set.of("TODO", "IN_PROGRESS").contains(current)) {
                    throw AppException.conflict("Chỉ nộp kết quả khi công việc đang thực hiện");
                }
                if (actor.id() != assigneeId && !actor.manager()) {
                    throw AppException.forbidden("Chỉ người được giao mới được nộp kết quả công việc");
                }
                String resultNote = clean(command.note());
                if (resultNote == null) throw AppException.badRequest("Nhập kết quả thực hiện trước khi nộp duyệt");
                jdbc.update("UPDATE sales_tasks SET status = 'IN_REVIEW', result_note = ?, version = version + 1, updated_at = NOW(6) WHERE id = ?",
                        resultNote, taskId);
                if (createdBy != actorId) {
                    safeNotify(createdBy, "SALES_TASK",
                            "Công việc chờ duyệt: " + text(task, "title"),
                            resultNote, "binh_thuong", "/sales?tab=tasks");
                }
            }
            case "APPROVE" -> {
                if (!"IN_REVIEW".equals(current)) throw AppException.conflict("Chỉ duyệt công việc đang chờ nghiệm thu");
                boolean reviewer = actor.manager() || isTeamLeadOfTask;
                if (!reviewer) throw AppException.forbidden("Chỉ quản lý Kinh doanh hoặc Trưởng nhóm mới được duyệt công việc");
                if (actor.id() == assigneeId && !(actor.manager() && actor.id() == createdBy)) {
                    throw AppException.forbidden("Người thực hiện không tự duyệt công việc do người khác giao");
                }
                jdbc.update("""
                        UPDATE sales_tasks
                        SET status = 'DONE', review_note = ?, reviewed_by = ?, completed_at = NOW(6),
                            version = version + 1, updated_at = NOW(6)
                        WHERE id = ?
                        """, clean(command.note()), actorId, taskId);
                if (assigneeId != actorId) {
                    safeNotify(assigneeId, "SALES_TASK",
                            "Công việc đã được duyệt hoàn thành: " + text(task, "title"),
                            clean(command.note()) != null ? clean(command.note()) : "Công việc đạt yêu cầu.",
                            "binh_thuong", "/sales?tab=tasks");
                }
            }
            case "REWORK" -> {
                if (!"IN_REVIEW".equals(current)) throw AppException.conflict("Chỉ trả lại công việc đang chờ duyệt");
                boolean reviewer = actor.manager() || isTeamLeadOfTask;
                if (!reviewer) throw AppException.forbidden("Chỉ quản lý Kinh doanh hoặc Trưởng nhóm mới được yêu cầu làm lại");
                String reviewNote = clean(command.note());
                if (reviewNote == null) throw AppException.badRequest("Nhập lý do yêu cầu làm lại");
                jdbc.update("""
                        UPDATE sales_tasks
                        SET status = 'IN_PROGRESS', review_note = ?, reviewed_by = ?,
                            version = version + 1, updated_at = NOW(6)
                        WHERE id = ?
                        """, reviewNote, actorId, taskId);
                safeNotify(assigneeId, "SALES_TASK",
                        "Yêu cầu bổ sung công việc: " + text(task, "title"),
                        reviewNote, "binh_thuong", "/sales?tab=tasks");
            }
            case "CANCEL" -> {
                if (!Set.of("TODO", "IN_PROGRESS", "IN_REVIEW").contains(current)) {
                    throw AppException.conflict("Không thể hủy công việc đã kết thúc");
                }
                if (!actor.manager() && actor.id() != createdBy) {
                    throw AppException.forbidden("Chỉ quản lý hoặc người tạo mới được hủy công việc");
                }
                jdbc.update("""
                        UPDATE sales_tasks
                        SET status = 'CANCELLED', review_note = ?, reviewed_by = ?,
                            version = version + 1, updated_at = NOW(6)
                        WHERE id = ?
                        """, clean(command.note()), actorId, taskId);
            }
            default -> throw AppException.badRequest("Thao tác công việc không hợp lệ: " + action);
        }
    }

    // =========================================================================
    // 3. YÊU CẦU NHÂN SỰ NỘI BỘ & LIÊN KẾT TUYỂN DỤNG HR (DUYỆT 3 CẤP)
    // =========================================================================

    public Map<String, Object> hrOverview(long actorId) {
        var actor = access.actor(actorId);
        access.requireSales(actor);
        Long salesDeptId = resolveSalesDepartmentId(actor);
        if (salesDeptId == null) {
            return Map.of("staffingRequests", List.of(), "requisitions", List.of(), "summary", Map.of());
        }

        List<Map<String, Object>> staffingRequests = jdbc.queryForList("""
                SELECT r.*, tm.name AS team_name, req.ho_ten AS requester_name, decider.ho_ten AS decider_name,
                       jr.status AS linked_requisition_status, jr.title AS linked_requisition_title
                FROM sales_staffing_requests r
                LEFT JOIN sales_teams tm ON tm.id = r.team_id
                JOIN users req ON req.id = r.requested_by
                LEFT JOIN users decider ON decider.id = r.decided_by
                LEFT JOIN job_requisitions jr ON jr.id = r.linked_requisition_id
                WHERE r.department_id = ?
                  AND (? = TRUE OR r.requested_by = ?)
                ORDER BY FIELD(r.status, 'PENDING', 'APPROVED', 'CONVERTED_TO_REQUISITION', 'REJECTED'), r.id DESC
                """, salesDeptId, actor.manager(), actor.id());

        List<Map<String, Object>> staffingWithLabels = new ArrayList<>();
        for (Map<String, Object> row : staffingRequests) {
            Map<String, Object> item = new LinkedHashMap<>(row);
            SalesTitle title = SalesTitle.parse(String.valueOf(row.get("sales_title_needed")));
            item.put("sales_title_label", title.label);
            item.put("can_decide", actor.manager() && "PENDING".equals(text(row, "status")));
            staffingWithLabels.add(item);
        }

        List<JobRequisition> requisitions = actor.manager()
                ? jobRequisitionService.getRequisitionsByDepartment(salesDeptId)
                : List.of();

        Long openOpportunities = jdbc.queryForObject("""
                SELECT COUNT(*) FROM sales_opportunities o
                JOIN sales_customers c ON c.id = o.customer_id
                WHERE c.department_id = ? AND o.stage NOT IN ('WON', 'LOST')
                """, Long.class, salesDeptId);
        Long pendingStaffing = staffingWithLabels.stream()
                .filter(r -> "PENDING".equals(text(r, "status")))
                .count();
        long activeRequisitions = requisitions.stream()
                .filter(r -> r.getStatus() != null && !Set.of("REJECTED", "CLOSED", "CANCELLED").contains(r.getStatus().name()))
                .count();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("departmentId", salesDeptId);
        summary.put("pendingStaffingRequests", pendingStaffing);
        summary.put("activeRequisitions", activeRequisitions);
        summary.put("openOpportunities", openOpportunities == null ? 0L : openOpportunities);
        summary.put("canCreateRequisition", actor.manager());

        return Map.of(
                "summary", summary,
                "staffingRequests", staffingWithLabels,
                "requisitions", requisitions
        );
    }

    @Transactional
    public long createStaffingRequest(long actorId, SalesStaffingRequestCommand command) {
        var actor = access.actor(actorId);
        access.requireSales(actor);
        Long salesDeptId = resolveSalesDepartmentId(actor);
        if (salesDeptId == null) throw AppException.badRequest("Chưa có phòng Kinh doanh");

        SalesTitle titleNeeded = SalesTitle.parse(command.salesTitleNeeded());
        String urgency = normalizeChoice(command.urgency(), VALID_URGENCIES, "Mức độ khẩn cấp không hợp lệ");
        if (command.teamId() != null) {
            var team = workspace.row("SELECT * FROM sales_teams WHERE id = ?", command.teamId());
            if (!Objects.equals(number(team, "department_id"), salesDeptId)) {
                throw AppException.badRequest("Nhóm không thuộc phòng Kinh doanh");
            }
        }

        String code = "SR-KD-" + LocalDate.now().getYear() + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT);
        long id = workspace.insert("""
                INSERT INTO sales_staffing_requests(
                    request_code, department_id, team_id, title, sales_title_needed,
                    quantity, urgency, reason, status, requested_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?)
                """, code, salesDeptId, command.teamId(), command.title().trim(),
                titleNeeded.name(), command.quantity(), urgency, command.reason().trim(), actorId);

        notifySalesManagers(salesDeptId, actorId,
                "Đề xuất bổ sung nhân sự Kinh doanh: " + command.title().trim(),
                "Cần " + command.quantity() + " " + titleNeeded.label + " (" + urgency + ") · " + command.reason().trim(),
                "CRITICAL".equals(urgency) || "HIGH".equals(urgency) ? "khan_cap" : "binh_thuong");
        return id;
    }

    @Transactional
    public Map<String, Object> decideStaffingRequest(long actorId, long id, SalesStaffingDecisionCommand command) {
        var actor = access.actor(actorId);
        access.requireManager(actor);
        Long salesDeptId = resolveSalesDepartmentId(actor);
        var req = workspace.row("SELECT * FROM sales_staffing_requests WHERE id = ? FOR UPDATE", id);
        if (!actor.ceo() && !Objects.equals(number(req, "department_id"), salesDeptId)) {
            throw AppException.forbidden("Phiếu yêu cầu không thuộc phòng Kinh doanh");
        }
        if (!"PENDING".equals(text(req, "status"))) {
            throw AppException.conflict("Phiếu yêu cầu nhân sự đã được xử lý trước đó");
        }

        String action = command.action().trim().toUpperCase(Locale.ROOT);
        long requesterId = number(req, "requested_by");

        switch (action) {
            case "APPROVE" -> {
                jdbc.update("""
                        UPDATE sales_staffing_requests
                        SET status = 'APPROVED', decided_by = ?, decision_note = ?, decided_at = NOW(6), updated_at = NOW(6)
                        WHERE id = ?
                        """, actorId, clean(command.note()), id);
                safeNotify(requesterId, "SALES_STAFFING",
                        "Đã duyệt điều phối nhân sự: " + text(req, "title"),
                        clean(command.note()) != null ? clean(command.note()) : "Quản lý đã phê duyệt điều phối nội bộ.",
                        "binh_thuong", "/sales?tab=hr");
                return Map.of("status", "APPROVED");
            }
            case "REJECT" -> {
                String note = clean(command.note());
                if (note == null) throw AppException.badRequest("Nhập lý do từ chối phiếu yêu cầu nhân sự");
                jdbc.update("""
                        UPDATE sales_staffing_requests
                        SET status = 'REJECTED', decided_by = ?, decision_note = ?, decided_at = NOW(6), updated_at = NOW(6)
                        WHERE id = ?
                        """, actorId, note, id);
                safeNotify(requesterId, "SALES_STAFFING",
                        "Từ chối đề xuất nhân sự: " + text(req, "title"),
                        note, "binh_thuong", "/sales?tab=hr");
                return Map.of("status", "REJECTED");
            }
            case "CONVERT_TO_REQUISITION" -> {
                SalesTitle needed = SalesTitle.parse(String.valueOf(req.get("sales_title_needed")));
                Role targetRole = needed == SalesTitle.SALES_MANAGER ? Role.TRUONG_PHONG
                        : needed == SalesTitle.SALES_DIRECTOR ? Role.GIAM_DOC_PHONG_BAN : Role.NHAN_VIEN;
                String description = "Tuyển dụng vị trí " + needed.label + " cho Phòng Kinh doanh theo đề xuất "
                        + text(req, "request_code") + ". Lý do: " + text(req, "reason");
                String requirements = "Đáp ứng năng lực chuyên môn vị trí " + needed.label
                        + ", kỹ năng tư vấn khách hàng, quản lý cơ hội bán hàng và phối hợp liên phòng ban.";
                SalesHrRequisitionCommand hrCommand = new SalesHrRequisitionCommand(
                        text(req, "title"),
                        targetRole.name(),
                        ((Number) req.get("quantity")).intValue(),
                        text(req, "reason"),
                        requirements,
                        description,
                        clean(command.budget()),
                        clean(command.capBac()) != null ? clean(command.capBac()) : "Chuyên viên",
                        clean(command.hinhThucLamViec()) != null ? clean(command.hinhThucLamViec()) : "Toàn thời gian",
                        Boolean.TRUE.equals(command.submitNow())
                );
                JobRequisition created = createHrRequisition(actorId, hrCommand);
                jdbc.update("""
                        UPDATE sales_staffing_requests
                        SET status = 'CONVERTED_TO_REQUISITION', decided_by = ?, decision_note = ?,
                            linked_requisition_id = ?, decided_at = NOW(6), updated_at = NOW(6)
                        WHERE id = ?
                        """, actorId,
                        clean(command.note()) != null ? clean(command.note()) : "Đã chuyển sang Yêu cầu tuyển dụng #" + created.getId(),
                        created.getId(), id);
                safeNotify(requesterId, "SALES_STAFFING",
                        "Đã chuyển thành Yêu cầu Tuyển dụng HR #" + created.getId(),
                        "Đề xuất " + text(req, "request_code") + " đã tạo phiếu tuyển dụng chính thức.",
                        "binh_thuong", "/sales?tab=hr");
                return Map.of("status", "CONVERTED_TO_REQUISITION", "requisitionId", created.getId());
            }
            default -> throw AppException.badRequest("Hành động xử lý không hợp lệ: " + action);
        }
    }

    @Transactional
    public JobRequisition createHrRequisition(long actorId, SalesHrRequisitionCommand command) {
        var actor = access.actor(actorId);
        access.requireManager(actor);
        Long salesDeptId = resolveSalesDepartmentId(actor);
        if (salesDeptId == null) throw AppException.badRequest("Chưa có phòng Kinh doanh trong hệ thống");

        Role targetRole;
        try {
            targetRole = Role.valueOf(command.targetRole().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw AppException.badRequest("Vai trò tuyển dụng không hợp lệ");
        }
        String key = "sales-hr-" + UUID.randomUUID();
        RequisitionRequest coreReq = new RequisitionRequest(
                command.title().trim(),
                targetRole,
                salesDeptId,
                command.soLuong(),
                command.reason().trim(),
                command.requirements().trim(),
                command.description().trim(),
                clean(command.budget()),
                command.capBac().trim(),
                clean(command.hinhThucLamViec()) != null ? clean(command.hinhThucLamViec()) : "Toàn thời gian"
        );
        if (Boolean.TRUE.equals(command.submitNow())) {
            return jobRequisitionService.createRequisition(actorId, coreReq, null, key);
        }
        return jobRequisitionService.createDraftRequisition(actorId, coreReq, null, key);
    }

    @Transactional
    public JobRequisition submitHrRequisition(long actorId, long requisitionId) {
        var actor = access.actor(actorId);
        access.requireManager(actor);
        return jobRequisitionService.submitRequisition(requisitionId, actorId, null, "sales-hr-submit-" + UUID.randomUUID());
    }

    // =========================================================================
    // HELPERS
    // =========================================================================

    private Long resolveSalesDepartmentId(SalesAccess.Actor actor) {
        if ("SALES".equals(actor.departmentKind()) && actor.departmentId() != null) {
            return actor.departmentId();
        }
        List<Map<String, Object>> departments = jdbc.queryForList("SELECT id, ten_phong FROM departments ORDER BY id");
        for (Map<String, Object> d : departments) {
            if ("SALES".equals(SalesAccess.kind(text(d, "ten_phong")))) {
                return number(d, "id");
            }
        }
        return null;
    }

    private void ensureLeadProfile(long leadUserId, long deptId, long teamId, long actorId) {
        List<Map<String, Object>> existing = jdbc.queryForList(
                "SELECT user_id FROM sales_member_profiles WHERE user_id = ?", leadUserId);
        if (existing.isEmpty()) {
            jdbc.update("""
                    INSERT INTO sales_member_profiles(
                        user_id, department_id, team_id, sales_title, monthly_revenue_target, max_active_customers,
                        can_manage_customers, can_create_quotations, can_create_contracts, can_send_handovers,
                        can_assign_tasks, updated_by, updated_at
                    ) VALUES (?, ?, ?, 'SALES_TEAM_LEAD', 0, 20, TRUE, TRUE, TRUE, TRUE, TRUE, ?, NOW(6))
                    """, leadUserId, deptId, teamId, actorId);
        } else {
            jdbc.update("""
                    UPDATE sales_member_profiles
                    SET team_id = ?, can_assign_tasks = TRUE, updated_by = ?, updated_at = NOW(6)
                    WHERE user_id = ?
                    """, teamId, actorId, leadUserId);
        }
    }

    private Set<Long> findLedTeamIds(long userId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id FROM sales_teams WHERE lead_user_id = ? AND active = TRUE", userId);
        Set<Long> ids = new HashSet<>();
        for (Map<String, Object> row : rows) ids.add(number(row, "id"));
        return ids;
    }

    private Long findMemberTeamId(long userId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT team_id FROM sales_member_profiles WHERE user_id = ?", userId);
        if (rows.isEmpty() || rows.get(0).get("team_id") == null) return null;
        return number(rows.get(0), "team_id");
    }

    private void notifySalesManagers(long salesDeptId, long excludeUserId, String title, String content, String level) {
        List<Map<String, Object>> managers = jdbc.queryForList("""
                SELECT id FROM users
                WHERE active = b'1' AND (
                    (department_id = ? AND role IN ('TRUONG_PHONG', 'GIAM_DOC_PHONG_BAN'))
                    OR role = 'CEO'
                )
                """, salesDeptId);
        for (Map<String, Object> m : managers) {
            long uid = number(m, "id");
            if (uid != excludeUserId) {
                safeNotify(uid, "SALES_STAFFING", title, content, level, "/sales?tab=hr");
            }
        }
    }

    private void safeNotify(long userId, String type, String title, String content, String level, String link) {
        try {
            notifications.createNotification(userId, type, title, content, level, link);
        } catch (Exception ignored) {
            // Keep business transaction resilient if notification channel fails
        }
    }

    private static String normalizeChoice(String value, Set<String> allowed, String error) {
        if (value == null || value.isBlank()) throw AppException.badRequest(error);
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(normalized)) throw AppException.badRequest(error);
        return normalized;
    }

    private static boolean boolOr(Object value, boolean fallback) {
        if (value == null) return fallback;
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.intValue() != 0;
        return Boolean.parseBoolean(String.valueOf(value));
    }

    private static BigDecimal toDecimal(Object value) {
        if (value == null) return BigDecimal.ZERO;
        if (value instanceof BigDecimal bd) return bd;
        return new BigDecimal(String.valueOf(value));
    }
}
