package com.hrm.sales;

import com.hrm.common.entity.Role;
import com.hrm.exception.AppException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class SalesAccess {
    private final JdbcTemplate jdbc;

    public enum SalesTitle {
        SDR("Chuyên viên phát triển khách hàng (SDR)", "Tìm kiếm khách hàng mới, tạo cơ hội và chăm sóc ban đầu", true, false, false, false, false),
        ACCOUNT_EXECUTIVE("Chuyên viên Kinh doanh (AE)", "Phụ trách khách hàng, lập báo giá, chốt hợp đồng và bàn giao", true, true, true, true, false),
        KEY_ACCOUNT_MANAGER("Quản lý Khách hàng chiến lược (KAM)", "Phụ trách khách hàng lớn, lập báo giá, hợp đồng và theo dõi nghiệm thu", true, true, true, true, false),
        SALES_OPS("Điều phối Kinh doanh (Sales Ops)", "Hỗ trợ soạn hợp đồng, bàn giao liên phòng ban và theo dõi tiến độ", true, false, true, true, false),
        SALES_TEAM_LEAD("Trưởng nhóm Kinh doanh (Team Lead)", "Điều phối nhóm kinh doanh, giao và duyệt công việc trong nhóm", true, true, true, true, true),
        SALES_MANAGER("Trưởng phòng Kinh doanh", "Quản lý toàn phòng, phân công khách hàng, duyệt báo giá/hợp đồng cấp 1", true, true, true, true, true),
        SALES_DIRECTOR("Giám đốc Phòng Kinh doanh", "Quản lý danh mục giá, duyệt báo giá/hợp đồng cấp 2 và điều phối nhân sự", true, true, true, true, true);

        public final String label;
        public final String description;
        public final boolean defaultManageCustomers;
        public final boolean defaultCreateQuotations;
        public final boolean defaultCreateContracts;
        public final boolean defaultSendHandovers;
        public final boolean defaultAssignTasks;

        SalesTitle(String label, String description, boolean manageCustomers, boolean createQuotations,
                   boolean createContracts, boolean sendHandovers, boolean assignTasks) {
            this.label = label;
            this.description = description;
            this.defaultManageCustomers = manageCustomers;
            this.defaultCreateQuotations = createQuotations;
            this.defaultCreateContracts = createContracts;
            this.defaultSendHandovers = sendHandovers;
            this.defaultAssignTasks = assignTasks;
        }

        public static SalesTitle parse(String value) {
            if (value == null || value.isBlank()) {
                throw AppException.badRequest("Chức danh Kinh doanh là bắt buộc");
            }
            try {
                return SalesTitle.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw AppException.badRequest("Chức danh Kinh doanh không hợp lệ: " + value);
            }
        }

        public static SalesTitle defaultForRole(Role role) {
            if (role == Role.GIAM_DOC_PHONG_BAN) return SALES_DIRECTOR;
            if (role == Role.TRUONG_PHONG) return SALES_MANAGER;
            return ACCOUNT_EXECUTIVE;
        }

        public Map<String, Object> toMetadata() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("code", name());
            map.put("label", label);
            map.put("description", description);
            map.put("canManageCustomers", defaultManageCustomers);
            map.put("canCreateQuotations", defaultCreateQuotations);
            map.put("canCreateContracts", defaultCreateContracts);
            map.put("canSendHandovers", defaultSendHandovers);
            map.put("canAssignTasks", defaultAssignTasks);
            return map;
        }
    }

    public record MemberCapabilities(
            String salesTitle,
            String titleLabel,
            Long teamId,
            boolean canManageCustomers,
            boolean canCreateQuotations,
            boolean canCreateContracts,
            boolean canSendHandovers,
            boolean canAssignTasks,
            boolean teamLead) {
        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("salesTitle", salesTitle);
            map.put("titleLabel", titleLabel);
            map.put("teamId", teamId);
            map.put("canManageCustomers", canManageCustomers);
            map.put("canCreateQuotations", canCreateQuotations);
            map.put("canCreateContracts", canCreateContracts);
            map.put("canSendHandovers", canSendHandovers);
            map.put("canAssignTasks", canAssignTasks);
            map.put("teamLead", teamLead);
            return map;
        }
    }

    public record Actor(long id, Role role, Long departmentId, String departmentKind) {
        public boolean ceo() { return role == Role.CEO; }
        public boolean manager() { return ceo() || role == Role.TRUONG_PHONG || role == Role.GIAM_DOC_PHONG_BAN; }
        public boolean sales() { return ceo() || "SALES".equals(departmentKind); }
        public boolean director() { return ceo() || role == Role.GIAM_DOC_PHONG_BAN; }
        public boolean technicalReviewer() { return "TECHNICAL".equals(departmentKind) && manager(); }
        public int approvalRank() { return ceo() ? 3 : !sales() ? 0 : role == Role.GIAM_DOC_PHONG_BAN ? 2 : role == Role.TRUONG_PHONG ? 1 : 0; }
    }

    public Actor actor(long id) {
        List<Map<String,Object>> rows = jdbc.queryForList("""
                SELECT u.id, u.role, u.department_id, d.ten_phong
                FROM users u LEFT JOIN departments d ON d.id = u.department_id
                WHERE u.id = ? AND u.active = b'1'
                """, id);
        if (rows.isEmpty()) throw AppException.forbidden("Tài khoản không còn hoạt động");
        var row = rows.get(0);
        Role role = Role.valueOf(String.valueOf(row.get("role")));
        if (role == Role.ADMIN) throw AppException.forbidden("Tài khoản quản trị không có quyền nghiệp vụ Kinh doanh");
        return new Actor(id, role, row.get("department_id") == null ? null : ((Number)row.get("department_id")).longValue(),
                kind(String.valueOf(row.get("ten_phong"))));
    }

    public MemberCapabilities capabilities(Actor actor) {
        SalesTitle fallback = SalesTitle.defaultForRole(actor.role());
        if (actor.manager()) {
            Long teamId = null;
            try {
                List<Map<String, Object>> rows = jdbc.queryForList(
                        "SELECT team_id, sales_title FROM sales_member_profiles WHERE user_id = ?", actor.id());
                if (!rows.isEmpty()) {
                    Object tid = rows.get(0).get("team_id");
                    teamId = tid == null ? null : ((Number) tid).longValue();
                    if (rows.get(0).get("sales_title") != null) {
                        fallback = SalesTitle.parse(String.valueOf(rows.get(0).get("sales_title")));
                    }
                }
            } catch (DataAccessException ignored) {
                // Keep manager defaults if table or row is absent in lightweight unit tests
            }
            return new MemberCapabilities(fallback.name(), fallback.label, teamId,
                    true, true, true, true, true, true);
        }
        try {
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT p.sales_title, p.team_id, p.can_manage_customers, p.can_create_quotations,
                           p.can_create_contracts, p.can_send_handovers, p.can_assign_tasks,
                           EXISTS(SELECT 1 FROM sales_teams t WHERE t.lead_user_id = p.user_id AND t.active = TRUE) AS leads_team
                    FROM sales_member_profiles p
                    WHERE p.user_id = ?
                    """, actor.id());
            if (!rows.isEmpty()) {
                Map<String, Object> row = rows.get(0);
                SalesTitle title = SalesTitle.parse(String.valueOf(row.get("sales_title")));
                Long teamId = row.get("team_id") == null ? null : ((Number) row.get("team_id")).longValue();
                boolean leadsTeam = asBool(row.get("leads_team"));
                boolean canAssign = asBool(row.get("can_assign_tasks")) || title == SalesTitle.SALES_TEAM_LEAD || leadsTeam;
                return new MemberCapabilities(
                        title.name(),
                        title.label,
                        teamId,
                        asBool(row.get("can_manage_customers")),
                        asBool(row.get("can_create_quotations")),
                        asBool(row.get("can_create_contracts")),
                        asBool(row.get("can_send_handovers")),
                        canAssign,
                        title == SalesTitle.SALES_TEAM_LEAD || leadsTeam
                );
            }
            List<Map<String, Object>> ledTeams = jdbc.queryForList(
                    "SELECT id FROM sales_teams WHERE lead_user_id = ? AND active = TRUE LIMIT 1", actor.id());
            if (!ledTeams.isEmpty()) {
                Long teamId = ((Number) ledTeams.get(0).get("id")).longValue();
                return new MemberCapabilities(SalesTitle.SALES_TEAM_LEAD.name(), SalesTitle.SALES_TEAM_LEAD.label,
                        teamId, true, true, true, true, true, true);
            }
        } catch (DataAccessException ignored) {
            // Preserve backward-compatible defaults when no profile exists yet
        }
        return new MemberCapabilities(fallback.name(), fallback.label, null,
                true, true, true, true, false, false);
    }

    public void requireCapability(Actor actor, String capability, String errorMessage) {
        requireSales(actor);
        if (actor.manager()) return;
        MemberCapabilities caps = capabilities(actor);
        boolean allowed = switch (capability) {
            case "CUSTOMER" -> caps.canManageCustomers();
            case "QUOTATION" -> caps.canCreateQuotations();
            case "CONTRACT" -> caps.canCreateContracts();
            case "HANDOVER" -> caps.canSendHandovers();
            case "ASSIGN_TASK" -> caps.canAssignTasks();
            default -> false;
        };
        if (!allowed) {
            throw AppException.forbidden(errorMessage);
        }
    }

    private static boolean asBool(Object value) {
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.intValue() != 0;
        return value != null && Boolean.parseBoolean(String.valueOf(value));
    }

    public static String kind(String name) {
        if (name == null) return "OTHER";
        String text = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replace('đ', 'd').replace('Đ', 'D').toLowerCase(java.util.Locale.ROOT)
                .replaceAll("\\s+", " ").trim();
        if (text.equals("kinh doanh") || text.equals("phong kinh doanh")) return "SALES";
        if (text.equals("tai chinh - ke toan") || text.equals("phong tai chinh - ke toan")
                || text.equals("tai chinh ke toan") || text.equals("phong tai chinh ke toan")
                || text.equals("ke toan") || text.equals("phong ke toan")) return "ACCOUNTING";
        if (text.equals("cong nghe") || text.equals("phong cong nghe")
                || text.equals("ky thuat") || text.equals("phong ky thuat")) return "TECHNICAL";
        return "OTHER";
    }

    public void requireSales(Actor actor) {
        if (!actor.sales()) throw AppException.forbidden("Chức năng dành cho phòng Kinh doanh");
    }

    public void requireManager(Actor actor) {
        requireSales(actor);
        if (!actor.manager()) throw AppException.forbidden("Cần quyền quản lý Kinh doanh");
    }

    public void requireDirector(Actor actor) {
        requireSales(actor);
        if (!actor.director()) throw AppException.forbidden("Cần Giám đốc Kinh doanh hoặc CEO quản lý bảng giá");
    }

    public void requireCustomer(Actor actor, Map<String,Object> customer) {
        requireSales(actor);
        if (actor.ceo()) return;
        if (!java.util.Objects.equals(actor.departmentId(), ((Number)customer.get("department_id")).longValue())
                || (!actor.manager() && actor.id() != ((Number)customer.get("owner_id")).longValue())) {
            throw AppException.forbidden("Khách hàng nằm ngoài phạm vi được phân công");
        }
    }
}
