package com.hrm.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.configuration.service.ConfigurationService;
import com.hrm.exception.AppException;
import com.hrm.recruitment.controller.RecruitmentController.CriteriaSuggestionRequest;
import com.hrm.recruitment.controller.RecruitmentController.ScreeningCriterionRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiCriteriaSuggestionService {

    private static final Set<String> SENSITIVE_CRITERIA = Set.of(
            "tuoi", "gioi tinh", "hon nhan", "ton giao", "dan toc", "que quan",
            "ngoai hinh", "chieu cao", "can nang", "khuyet tat", "suc khoe",
            "age", "gender", "marital", "religion", "ethnicity", "disability", "appearance");

    private final GeminiClientService geminiClientService;
    private final ConfigurationService configurationService;
    private final ObjectMapper objectMapper;

    public List<ScreeningCriterionRequest> suggest(CriteriaSuggestionRequest request) {
        if (request == null || isBlank(request.title())) {
            throw AppException.badRequest("Vị trí tuyển dụng là bắt buộc để AI đề xuất tiêu chí");
        }
        if (isBlank(request.description()) && isBlank(request.requirements())) {
            throw AppException.badRequest("Cần có mô tả hoặc yêu cầu công việc để AI đề xuất tiêu chí");
        }

        String prompt = """
                Bạn là chuyên gia xây dựng bộ tiêu chí sàng lọc CV có thể kiểm chứng.
                Hãy tạo từ 3 đến 8 tiêu chí khách quan cho vị trí dưới đây.

                Quy tắc bắt buộc:
                - Chỉ trả về một JSON object, không markdown, không giải thích ngoài JSON.
                - Schema: {"criteria":[{"name":"...","type":"MUST|NICE","weight":20,
                  "synonyms":["..."],"evidenceExpected":"..."}]}.
                - name phải ngắn gọn, 1 đến 5 từ, là đúng kỹ năng/nghiệp vụ cần tìm trong CV
                  (ví dụ "Spring Boot", "REST API", "Kế toán thuế"); không viết thành câu như
                  "Kinh nghiệm làm việc với...", mỗi tiêu chí chỉ nói về một kỹ năng/nghiệp vụ.
                - synonyms gồm 3 đến 8 từ khóa ứng viên thường ghi trong CV, có cả tiếng Việt lẫn
                  tiếng Anh và tên viết tắt; không dùng từ chung chung như "kinh nghiệm", "dự án".
                - Tổng weight phải bằng 100; mỗi weight là số nguyên dương.
                - MUST chỉ dùng cho yêu cầu thật sự bắt buộc. NICE dùng cho lợi thế.
                - evidenceExpected phải mô tả bằng chứng cụ thể có thể tìm trong CV như dự án,
                  thời gian, phạm vi, công cụ, chứng chỉ, số liệu hoặc kết quả.
                - Không dùng tuổi, giới tính, hôn nhân, tôn giáo, dân tộc, quê quán, ngoại hình,
                  sức khỏe, khuyết tật hoặc thông tin nhạy cảm làm tiêu chí.
                - Không tự suy diễn phẩm chất cá nhân không có bằng chứng.

                Vị trí: %s
                Cấp bậc: %s
                Hình thức làm việc: %s
                Mô tả công việc:
                %s
                Yêu cầu công việc:
                %s
                """.formatted(
                request.title(), value(request.level()), value(request.workMode()),
                value(request.description()), value(request.requirements()));

        List<DraftCriterion> drafts;
        try {
            String response = geminiClientService.callGemini(
                    prompt,
                    configurationService.requireInteger("ai.timeout_seconds"),
                    configurationService.requireInteger("ai.max_retry")).block();
            String modelText = geminiClientService.extractTextFromGeminiResponse(response);
            JsonNode root = parseJson(modelText);
            JsonNode criteriaNode = root.isArray() ? root : root.path("criteria");
            if (!criteriaNode.isArray() || criteriaNode.size() < 3 || criteriaNode.size() > 8) {
                throw AppException.badRequest("AI phải đề xuất từ 3 đến 8 tiêu chí hợp lệ");
            }

            List<DraftCriterion> parsed = new ArrayList<>();
            for (JsonNode item : criteriaNode) {
                String name = item.path("name").asText("").trim();
                String type = item.path("type").asText("").trim().toUpperCase(Locale.ROOT);
                int weight = item.path("weight").asInt(0);
                String evidenceExpected = item.path("evidenceExpected").asText("").trim();
                if (name.isBlank() || evidenceExpected.isBlank() || weight <= 0
                        || (!"MUST".equals(type) && !"NICE".equals(type))) {
                    throw AppException.badRequest("AI trả về tiêu chí chưa đầy đủ hoặc không hợp lệ");
                }
                List<String> synonyms = new ArrayList<>();
                if (item.path("synonyms").isArray()) {
                    item.path("synonyms").forEach(value -> {
                        String synonym = value.asText("").trim();
                        if (!synonym.isBlank() && synonyms.size() < 10) synonyms.add(synonym);
                    });
                }
                parsed.add(new DraftCriterion(name, type, weight, synonyms, evidenceExpected));
            }
            drafts = parsed;
        } catch (Exception ex) {
            log.warn("[AI Criteria] Gemini tạm gián đoạn hoặc trả về dữ liệu chưa chuẩn ({}), dùng bộ quy tắc dự phòng từ JD/Yêu cầu.",
                    ex.getMessage());
            return buildRuleBasedFallback(request);
        }

        for (DraftCriterion draft : drafts) {
            rejectSensitiveCriterion(draft.name() + " " + draft.evidenceExpected());
        }
        return normalizeWeights(drafts);
    }

    private List<ScreeningCriterionRequest> normalizeWeights(List<DraftCriterion> drafts) {
        int rawTotal = drafts.stream().mapToInt(DraftCriterion::weight).sum();
        List<ScreeningCriterionRequest> normalized = new ArrayList<>();
        int allocated = 0;
        for (int index = 0; index < drafts.size(); index++) {
            DraftCriterion draft = drafts.get(index);
            int remainingItems = drafts.size() - index - 1;
            int weight;
            if (index == drafts.size() - 1) {
                weight = 100 - allocated;
            } else {
                int suggested = Math.max(1, (int) Math.round(draft.weight() * 100.0 / rawTotal));
                weight = Math.min(suggested, 100 - allocated - remainingItems);
            }
            allocated += weight;
            normalized.add(new ScreeningCriterionRequest(
                    "C" + (index + 1), draft.name(), draft.type(), weight,
                    draft.synonyms(), draft.evidenceExpected()));
        }
        return normalized;
    }

    private List<ScreeningCriterionRequest> buildRuleBasedFallback(CriteriaSuggestionRequest request) {
        List<DraftCriterion> drafts = new ArrayList<>();
        String title = value(request.title()).trim();
        String level = value(request.level()).trim();
        String requirements = value(request.requirements());

        // Bóc tách kỹ năng gạch đầu dòng từ phần Yêu cầu (VD: "- Flutter (Tối thiểu: MIDDLE)")
        List<String> extractedBullets = new ArrayList<>();
        for (String line : requirements.split("\\r?\\n")) {
            String clean = line.replaceFirst("^\\s*[-•*+]\\s*", "").trim();
            if (clean.length() >= 3 && clean.length() <= 100
                    && !clean.toLowerCase(Locale.ROOT).startsWith("kỹ năng kỹ thuật bắt buộc")) {
                extractedBullets.add(clean);
            }
        }

        if (!extractedBullets.isEmpty()) {
            String primarySkill = extractedBullets.get(0);
            drafts.add(new DraftCriterion(
                    "Năng lực chuyên môn chính: " + primarySkill,
                    "MUST",
                    40,
                    List.of(title, primarySkill),
                    "Thể hiện rõ kinh nghiệm thực tế, dự án đã triển khai và thời gian làm việc với " + primarySkill + " trong CV."));
            if (extractedBullets.size() >= 2) {
                String secondSkill = extractedBullets.get(1);
                drafts.add(new DraftCriterion(
                        "Kỹ năng kỹ thuật bổ trợ: " + secondSkill,
                        "MUST",
                        25,
                        List.of(secondSkill),
                        "Có dự án thực tế, công cụ hoặc sản phẩm cụ thể chứng minh khả năng áp dụng " + secondSkill + "."));
            }
        } else {
            drafts.add(new DraftCriterion(
                    "Kinh nghiệm chuyên môn vị trí " + title,
                    "MUST",
                    40,
                    List.of(title),
                    "Liệt kê rõ các dự án đã tham gia, vai trò đảm nhiệm và thời gian kinh nghiệm phù hợp với vị trí " + title + "."));
        }

        drafts.add(new DraftCriterion(
                level.isBlank() ? "Mức độ kinh nghiệm & Dự án thực tế" : "Kinh nghiệm phù hợp cấp bậc " + level,
                "MUST",
                25,
                level.isBlank() ? List.of("Kinh nghiệm dự án") : List.of(level, title + " " + level),
                "Mô tả cụ thể quy mô hệ thống, trách nhiệm chính, kết quả định lượng và thời gian đảm nhiệm tương đương cấp bậc "
                        + (level.isBlank() ? "yêu cầu" : level) + "."));

        drafts.add(new DraftCriterion(
                "Chất lượng sản phẩm, kiến trúc & phối hợp nhóm",
                "NICE",
                20,
                List.of("Clean Architecture", "Code Review", "Git", "Agile", "Scrum"),
                "Có bằng chứng về thiết kế kiến trúc, tối ưu hiệu năng, viết test, quy trình Git/CI-CD hoặc chứng chỉ chuyên môn liên quan."));

        return normalizeWeights(drafts);
    }

    private JsonNode parseJson(String raw) {
        try {
            String clean = raw == null ? "" : raw.trim();
            int start = clean.indexOf('{');
            int arrayStart = clean.indexOf('[');
            if (start < 0 || (arrayStart >= 0 && arrayStart < start)) start = arrayStart;
            int objectEnd = clean.lastIndexOf('}');
            int arrayEnd = clean.lastIndexOf(']');
            int end = Math.max(objectEnd, arrayEnd);
            if (start < 0 || end < start) throw new IllegalArgumentException("missing JSON");
            return objectMapper.readTree(clean.substring(start, end + 1));
        } catch (Exception exception) {
            throw AppException.badRequest("AI không trả về bộ tiêu chí JSON hợp lệ");
        }
    }

    private void rejectSensitiveCriterion(String value) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        if (SENSITIVE_CRITERIA.stream().anyMatch(term -> containsWholeTerm(normalized, term))) {
            throw AppException.badRequest("AI đề xuất tiêu chí nhạy cảm; vui lòng chạy lại hoặc tạo thủ công");
        }
    }

    private boolean containsWholeTerm(String value, String term) {
        return java.util.regex.Pattern.compile(
                        "(^|[^a-z0-9])" + java.util.regex.Pattern.quote(term) + "([^a-z0-9]|$)")
                .matcher(value)
                .find();
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String value(String value) {
        return value == null ? "" : value;
    }

    private record DraftCriterion(String name, String type, int weight,
                                  List<String> synonyms, String evidenceExpected) {}
}
