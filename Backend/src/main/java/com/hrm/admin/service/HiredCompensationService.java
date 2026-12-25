package com.hrm.admin.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.common.entity.User;
import com.hrm.common.payroll.entity.SalaryHistory;
import com.hrm.common.payroll.repository.SalaryHistoryRepository;
import com.hrm.common.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * Chuyển mức lương đã chốt trong offer (compensation_records) sang tài khoản người dùng.
 * Bảng lương đọc lương từ tài khoản, nên thiếu bước này thì nhân viên mới bị tính 0 đồng.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HiredCompensationService {

    private final JdbcTemplate jdbcTemplate;
    private final UserRepository userRepository;
    private final SalaryHistoryRepository salaryHistoryRepository;
    private final ObjectMapper objectMapper;

    /** Chỉ điền khi tài khoản chưa có lương, không ghi đè mức lương đã được điều chỉnh. */
    public void applyToAccount(User user, Long employeeId) {
        if (user.getBaseSalary() != null && user.getBaseSalary() > 0) return;

        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT salary_type, base_salary, allowances_json
                FROM compensation_records
                WHERE employee_id = ? AND record_status = 'CURRENT'
                ORDER BY id DESC LIMIT 1
                """, employeeId);
        if (rows.isEmpty() || rows.get(0).get("base_salary") == null) {
            log.warn("Employee {} chưa có mức lương hiệu lực, tài khoản {} cần nhập lương thủ công",
                    employeeId, user.getId());
            return;
        }

        Map<String, Object> row = rows.get(0);
        Double oldBase = user.getBaseSalary();
        Double oldAllowance = user.getAllowance();
        double base = ((BigDecimal) row.get("base_salary")).doubleValue();
        double allowance = monthlyAllowance(row.get("allowances_json"));
        user.setBaseSalary(base);
        user.setAllowance(allowance);
        userRepository.save(user);

        salaryHistoryRepository.save(SalaryHistory.builder()
                .employeeId(user.getId())
                .oldBaseSalary(oldBase)
                .newBaseSalary(base)
                .oldAllowance(oldAllowance)
                .newAllowance(allowance)
                .reason("PROBATION".equals(row.get("salary_type"))
                        ? "Lương thử việc theo offer đã ký"
                        : "Lương chính thức theo offer đã ký")
                .changeDate(LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")))
                .build());
    }

    /** Hỗ trợ các dạng đã lưu: {"items":[...]}, mảng khoản phụ cấp, hoặc {"allowance": số}. */
    double monthlyAllowance(Object rawJson) {
        if (rawJson == null) return 0;
        try {
            JsonNode root = objectMapper.readTree(rawJson.toString());
            if (root.isTextual()) root = objectMapper.readTree(root.asText());
            if (root.has("allowance")) return amount(root.get("allowance"));
            JsonNode items = root.isArray() ? root : root.path("items");
            double total = 0;
            for (JsonNode item : items) {
                String type = item.path("type").asText("ALLOWANCE");
                String unit = item.path("unit").asText("VND_MONTH");
                if ("ALLOWANCE".equals(type) && "VND_MONTH".equals(unit)) total += amount(item.path("amount"));
            }
            return total;
        } catch (Exception exception) {
            log.warn("Không đọc được phụ cấp trong offer: {}", exception.getMessage());
            return 0;
        }
    }

    /** Giao diện có thể gửi số tiền dạng chuỗi "1.500.000". */
    private double amount(JsonNode value) {
        if (value.isNumber()) return value.asDouble();
        String digits = value.asText("").replaceAll("\\D", "");
        return digits.isEmpty() ? 0 : Double.parseDouble(digits);
    }
}
