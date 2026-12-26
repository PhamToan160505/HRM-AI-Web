package com.hrm.telegram;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.ai.service.GeminiClientService;
import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.recruitment.controller.JobRequisitionController.RequisitionRequest;
import com.hrm.recruitment.entity.JobRequisition;
import com.hrm.recruitment.service.JobRequisitionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Tạo yêu cầu tuyển dụng qua Telegram: thu thập đủ thông tin, cho người dùng xem lại, chỉ gửi khi họ xác nhận.
 *
 * <p>AI chỉ được soạn bản nháp ({@link #prepare}). Việc gửi nằm ngoài tầm với của AI: phải có tin nhắn xác nhận
 * của chính người soạn ({@link #handleReply}). Yêu cầu đi đúng quy trình duyệt trên web, bot không đăng tin thẳng.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TelegramRequisitionService {

    private static final Duration DRAFT_TTL = Duration.ofMinutes(60);
    private static final int MIN_DESCRIPTION_LENGTH = 10;
    private static final int WRITE_TIMEOUT_SECONDS = 20;
    private static final String DEFAULT_WORK_TYPE = "Toàn thời gian (Full-time)";
    private static final Pattern CONFIRM = Pattern.compile(
            "((da|vang|u|ok|oke|okay|dung roi) ?)?((toi|minh|em) )?(xac nhan|dong y|gui duyet|gui di|gui luon)( (di|luon|nhe|nha|giup toi|a))*");
    /** "bạn viết giúp tôi", "soạn hộ", "tự viết đi"... */
    private static final Pattern ASK_TO_WRITE = Pattern.compile(
            "\\b(viet|soan|goi y) (\\w+ ){0,2}?(giup|ho|dum|luon|di|cho)\\b|\\b(tu|nho \\w+) (viet|soan)\\b|\\b(giup|ho) (\\w+ )?(viet|soan)\\b");
    private static final Pattern CANCEL = Pattern.compile("(huy|huy bo|thoi khong gui|khong gui nua)( (di|nhe|nha|yeu cau|giup toi|a))*");

    private final JobRequisitionService jobRequisitionService;
    private final DepartmentRepository departmentRepository;
    private final GeminiClientService geminiClientService;
    private final ObjectMapper objectMapper;

    private final Map<String, Draft> drafts = new ConcurrentHashMap<>();

    private static final class Draft {
        private final String idempotencyKey = "telegram-requisition-" + UUID.randomUUID();
        private Instant updatedAt = Instant.now();
        private boolean ready;
        private String title;
        private Department department;
        private Integer quantity;
        private String capBac;
        private Role targetRole = Role.NHAN_VIEN;
        private String description;
        private String requirements;
        private String reason;
        private Long salaryMin;
        private Long salaryMax;
        private boolean negotiable;
        private String workType = DEFAULT_WORK_TYPE;
    }

    /** AI chuyển thông tin người dùng đã cung cấp. Trả về nội dung gửi thẳng cho người dùng. */
    public String prepare(String chatId, Long actorId, JsonNode args, String message) {
        if (actorId == null) {
            return "⛔ Tài khoản Telegram của bạn chưa liên kết với tài khoản HRM nên chưa tạo được yêu cầu tuyển dụng. "
                    + "Liên hệ quản trị viên để thiết lập user-id-map.";
        }
        String key = key(chatId, actorId);
        String title = text(args, "title");
        Draft draft = current(key);
        // Vị trí khác nghĩa là yêu cầu mới, không kéo theo thông tin của bản nháp cũ.
        if (draft == null || (title != null && draft.title != null && !title.equalsIgnoreCase(draft.title))) {
            draft = new Draft();
        }
        String departmentError = apply(draft, title, args);
        // AI hay bỏ sót "cấp junior" khi tin nhắn dài, nên đọc trực tiếp từ tin nhắn.
        if (draft.capBac == null) draft.capBac = levelIn(message);
        writeMissingContent(draft, message);
        return save(key, draft, departmentError);
    }

    /**
     * Người dùng nhờ viết giúp nhưng AI chỉ trả lời chữ mà không soạn vào bản nháp.
     * Trả về null nếu không có bản nháp nào cần viết.
     */
    public String writeIfAsked(String chatId, Long actorId, String message) {
        if (actorId == null) return null;
        String key = key(chatId, actorId);
        Draft draft = current(key);
        return draft != null && writeMissingContent(draft, message) ? save(key, draft, null) : null;
    }

    private String save(String key, Draft draft, String departmentError) {
        draft.updatedAt = Instant.now();
        List<String> missing = missingFields(draft);
        draft.ready = missing.isEmpty() && departmentError == null;
        drafts.put(key, draft);
        return draft.ready ? summary(draft) : askForMissing(draft, missing, departmentError);
    }

    /** Xử lý tin nhắn xác nhận/hủy bản nháp. Trả về null nếu tin nhắn không phải xác nhận hay hủy. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public String handleReply(String chatId, Long actorId, String message) {
        if (actorId == null) return null;
        String key = key(chatId, actorId);
        Draft draft = current(key);
        if (draft == null) return null;

        String reply = normalize(message);
        if (CANCEL.matcher(reply).matches()) {
            drafts.remove(key);
            return "🗑️ Đã hủy bản nháp yêu cầu tuyển dụng \"" + draft.title + "\". Chưa có gì được gửi đi.";
        }
        if (!CONFIRM.matcher(reply).matches()) return null;
        if (!draft.ready) return askForMissing(draft, missingFields(draft), null);

        // Lấy ra trước khi gửi để hai lần xác nhận liên tiếp không tạo trùng.
        if (!drafts.remove(key, draft)) return null;
        try {
            JobRequisition saved = jobRequisitionService.createRequisition(
                    actorId, toRequest(draft), null, draft.idempotencyKey);
            // Người khác trong nhóm có thể đang giữ bản nháp cho cùng vị trí: bỏ đi để không gửi trùng.
            drafts.entrySet().removeIf(e -> e.getKey().startsWith(chatId + ":")
                    && draft.title.equalsIgnoreCase(e.getValue().title));
            String step = saved.getCurrentStepLabel();
            return "✅ Đã gửi yêu cầu tuyển dụng #" + saved.getId() + " - " + draft.title + " để duyệt.\n"
                    + (step == null || step.isBlank() ? "" : "Đang chờ: " + step + "\n")
                    + "\nTin tuyển dụng CHƯA được đăng. Sau khi yêu cầu được duyệt hết các cấp, phòng Nhân sự sẽ tạo "
                    + "chiến dịch tuyển dụng trên web.";
        } catch (Exception e) {
            log.warn("[TelegramAI] Không tạo được yêu cầu tuyển dụng của user {}: {}", actorId, e.getMessage());
            drafts.putIfAbsent(key, draft);
            return "❌ Chưa gửi được yêu cầu tuyển dụng: " + e.getMessage()
                    + "\nBản nháp vẫn được giữ, bạn có thể sửa rồi xác nhận lại hoặc nhắn HỦY.";
        }
    }

    public void clear(String chatId) {
        drafts.keySet().removeIf(key -> key.startsWith(chatId + ":"));
    }

    private Draft current(String key) {
        Draft draft = drafts.get(key);
        if (draft != null && draft.updatedAt.plus(DRAFT_TTL).isBefore(Instant.now())) {
            drafts.remove(key, draft);
            return null;
        }
        return draft;
    }

    private String apply(Draft draft, String title, JsonNode args) {
        if (title != null) draft.title = limit(title, 150);
        String level = text(args, "capBac");
        if (level != null) {
            // "Junior" -> "Nhân viên (Junior)" cho khớp danh mục cấp bậc trên web.
            String standard = levelIn(level);
            draft.capBac = standard != null ? standard : limit(level, 100);
        }
        if (text(args, "description") != null) draft.description = text(args, "description");
        if (text(args, "requirements") != null) draft.requirements = text(args, "requirements");
        if (text(args, "reason") != null) draft.reason = text(args, "reason");
        if (text(args, "hinhThucLamViec") != null) draft.workType = limit(text(args, "hinhThucLamViec"), 100);
        if (args != null && args.path("soLuong").asInt() > 0) draft.quantity = args.path("soLuong").asInt();
        if (text(args, "targetRole") != null) {
            try {
                Role role = Role.valueOf(text(args, "targetRole").toUpperCase(Locale.ROOT));
                if (role != Role.CEO && role != Role.ADMIN) draft.targetRole = role;
            } catch (IllegalArgumentException ignored) {
                // Giá trị lạ từ AI: giữ chức vụ hiện tại, người dùng vẫn thấy trong bản xem lại.
            }
        }
        applySalary(draft, args);

        String departmentName = text(args, "departmentName");
        if (departmentName == null) return null;
        Department department = findDepartment(departmentName);
        if (department == null) {
            draft.department = null;
            return "Không có phòng ban \"" + departmentName + "\". Các phòng hiện có: "
                    + departmentRepository.findAll().stream().map(Department::getTenPhong).collect(Collectors.joining(", ")) + ".";
        }
        draft.department = department;
        return null;
    }

    private void applySalary(Draft draft, JsonNode args) {
        if (args == null) return;
        long min = money(args.path("salaryMin").asLong());
        long max = money(args.path("salaryMax").asLong());
        if (min > 0 || max > 0) {
            draft.salaryMin = Math.min(min > 0 ? min : max, max > 0 ? max : min);
            draft.salaryMax = Math.max(min, max);
            draft.negotiable = false;
        } else if (args.path("salaryNegotiable").asBoolean()) {
            draft.salaryMin = null;
            draft.salaryMax = null;
            draft.negotiable = true;
        }
    }

    /** "20" nghĩa là 20 triệu. */
    private static long money(long value) {
        return value > 0 && value < 1000 ? value * 1_000_000 : value;
    }

    /** Viết mô tả/yêu cầu ứng viên còn thiếu khi người dùng nhờ; lỗi AI thì bỏ qua và bot hỏi lại như thường. */
    private boolean writeMissingContent(Draft draft, String message) {
        boolean needDescription = !hasDescription(draft);
        boolean needRequirements = draft.requirements == null;
        if (draft.title == null || !(needDescription || needRequirements)
                || !ASK_TO_WRITE.matcher(normalize(message)).find()) {
            return false;
        }
        String prompt = """
                Viết nội dung tuyển dụng bằng tiếng Việt có dấu cho vị trí dưới đây. Chỉ trả về một JSON object:
                {"description":"mô tả công việc","requirements":"yêu cầu ứng viên"}
                Mỗi trường là một chuỗi gồm 3-4 ý ngắn, mỗi ý một dòng bắt đầu bằng "- ". Phù hợp với cấp bậc.
                Không nêu mức lương, số lượng tuyển, tên công ty; không yêu cầu về giới tính, tuổi, ngoại hình, quê quán.

                Thông tin đã có:
                %s
                """.formatted(known(draft));
        try {
            JsonNode content = objectMapper.readTree(geminiClientService.extractTextFromGeminiResponse(
                    geminiClientService.callGeminiJson(prompt, WRITE_TIMEOUT_SECONDS, 1).block()));
            if (needDescription && text(content, "description") != null) draft.description = text(content, "description");
            if (needRequirements && text(content, "requirements") != null) draft.requirements = text(content, "requirements");
            return true;
        } catch (Exception e) {
            log.warn("[TelegramAI] Không viết được nội dung tuyển dụng: {}", e.getMessage());
            return false;
        }
    }

    private static boolean hasDescription(Draft draft) {
        return draft.description != null && draft.description.replaceAll("\\s", "").length() >= MIN_DESCRIPTION_LENGTH;
    }

    private static String levelIn(String message) {
        String words = " " + normalize(message) + " ";
        if (words.contains(" intern ") || words.contains(" thuc tap sinh ")) return "Thực tập sinh (Intern)";
        if (words.contains(" junior ")) return "Nhân viên (Junior)";
        if (words.contains(" middle ") || words.contains(" mid level ")) return "Chuyên viên (Mid-level)";
        if (words.contains(" senior ")) return "Chuyên viên cao cấp (Senior)";
        return null;
    }

    private Department findDepartment(String name) {
        String wanted = normalize(name).replaceFirst("^(phong ban|phong) ", "");
        if (wanted.isBlank()) return null;
        List<Department> all = departmentRepository.findAll();
        return all.stream().filter(d -> normalize(d.getTenPhong()).equals(wanted)).findFirst()
                .orElseGet(() -> {
                    List<Department> close = all.stream().filter(d -> normalize(d.getTenPhong()).contains(wanted)).toList();
                    return close.size() == 1 ? close.get(0) : null;
                });
    }

    private List<String> missingFields(Draft d) {
        List<String> missing = new ArrayList<>();
        if (d.title == null) missing.add("Vị trí cần tuyển");
        if (d.department == null) missing.add("Phòng ban cần tuyển");
        if (d.quantity == null) missing.add("Số lượng cần tuyển");
        if (d.capBac == null) missing.add("Cấp bậc (Thực tập sinh, Junior, Mid-level, Senior, Quản lý...)");
        if (!hasDescription(d)) {
            missing.add("Mô tả công việc (ít nhất " + MIN_DESCRIPTION_LENGTH + " ký tự)");
        }
        if (d.requirements == null) missing.add("Yêu cầu ứng viên (kinh nghiệm, kỹ năng, bằng cấp)");
        if (d.salaryMin == null && !d.negotiable) missing.add("Mức lương dự kiến (ví dụ 15 - 20 triệu, hoặc \"thỏa thuận\")");
        if (d.reason == null) missing.add("Lý do tuyển dụng");
        return missing;
    }

    private String askForMissing(Draft draft, List<String> missing, String departmentError) {
        StringBuilder sb = new StringBuilder("📝 YÊU CẦU TUYỂN DỤNG - CẦN BỔ SUNG THÔNG TIN\n━━━━━━━━━━━━━━━━━━━━━━\n");
        if (departmentError != null) sb.append("⚠️ ").append(departmentError).append("\n");
        Map<String, String> known = known(draft);
        if (!known.isEmpty()) {
            sb.append("Đã có:\n");
            known.forEach((label, value) -> sb.append("✅ ").append(label).append(": ").append(value).append("\n"));
        }
        sb.append("\nBạn cho mình xin thêm:\n");
        for (int i = 0; i < missing.size(); i++) sb.append(i + 1).append(". ").append(missing.get(i)).append("\n");
        if (!hasDescription(draft) || draft.requirements == null) {
            sb.append("\n✍️ Nhắn \"viết giúp tôi\" nếu muốn mình soạn phần mô tả và yêu cầu ứng viên.");
        }
        return sb.append("\nBạn có thể trả lời gộp trong một tin nhắn. Khi đủ thông tin, mình sẽ gửi bản xem lại trước khi trình duyệt.")
                .toString();
    }

    private String summary(Draft draft) {
        StringBuilder sb = new StringBuilder("📋 XEM LẠI YÊU CẦU TUYỂN DỤNG\n━━━━━━━━━━━━━━━━━━━━━━\n");
        known(draft).forEach((label, value) -> sb.append(label).append(": ").append(value).append("\n"));
        return sb.append("\n⚠️ Yêu cầu CHƯA được gửi.\n")
                .append("👉 Nhắn XÁC NHẬN để gửi duyệt, nhắn phần cần sửa để chỉnh lại, hoặc nhắn HỦY.").toString();
    }

    private Map<String, String> known(Draft d) {
        Map<String, String> known = new LinkedHashMap<>();
        if (d.title != null) known.put("Vị trí", d.title);
        if (d.department != null) known.put("Phòng ban", d.department.getTenPhong());
        if (d.quantity != null) known.put("Số lượng", d.quantity + " người");
        if (d.capBac != null) known.put("Cấp bậc", d.capBac);
        if (d.targetRole != Role.NHAN_VIEN) {
            known.put("Chức vụ", d.targetRole == Role.TRUONG_PHONG ? "Trưởng phòng" : "Giám đốc phòng ban");
        }
        if (d.title != null) known.put("Hình thức làm việc", d.workType);
        if (d.salaryMin != null) known.put("Mức lương dự kiến", budget(d));
        else if (d.negotiable) known.put("Mức lương dự kiến", "Thỏa thuận");
        if (d.description != null) known.put("Mô tả công việc", block(d.description));
        if (d.requirements != null) known.put("Yêu cầu ứng viên", block(d.requirements));
        if (d.reason != null) known.put("Lý do tuyển", d.reason);
        return known;
    }

    private static String block(String value) {
        return value.contains("\n") ? "\n" + value : value;
    }

    private RequisitionRequest toRequest(Draft d) {
        return new RequisitionRequest(d.title, d.targetRole, d.department.getId(), d.quantity, d.reason,
                d.requirements, d.description, d.salaryMin == null ? "" : budget(d), d.capBac, d.workType);
    }

    private static String budget(Draft d) {
        return String.format(Locale.GERMANY, "%,d - %,d VNĐ", d.salaryMin, d.salaryMax);
    }

    private static String key(String chatId, Long actorId) {
        return chatId + ":" + actorId;
    }

    private static String text(JsonNode args, String field) {
        String value = args == null ? "" : args.path(field).asText("").trim();
        return value.isEmpty() || "null".equalsIgnoreCase(value) ? null : value;
    }

    private static String limit(String value, int max) {
        return value.length() > max ? value.substring(0, max) : value;
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replace('đ', 'd').replace('Đ', 'D')
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }
}
