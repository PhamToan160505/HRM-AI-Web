package com.hrm.techsales.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.ai.service.GeminiClientService;
import com.hrm.techsales.dto.TechSalesDtos.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Bộ đôi AI Copilot cho quy trình Agile Scrum Phòng Công nghệ <-> Phòng Kinh
 * doanh:
 * - AI #1: Phân tích Hợp đồng / Change Request -> đề xuất danh sách Sprints
 * (1-4 tuần) & Milestones (mỗi Sprint <= 100%).
 * - AI #2: Phân tích Hợp đồng + Sprint + Milestone + thành viên dự án (vai trò,
 * Ma trận kỹ năng, % tải, giờ task mở)
 * -> chia Milestone thành các Task con & gợi ý phân công hợp lý.
 * Luôn có cơ chế Deterministic Rule-based Fallback khi Gemini hết quota hoặc
 * timeout.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TechAgileAiService {

    private final GeminiClientService geminiClientService;
    private final ObjectMapper objectMapper;

    public record MemberCandidate(
            Long userId,
            String hoTen,
            String projectRole,
            int allocationPercent,
            double openTaskHours,
            List<String> skills) {
    }

    public record SprintMilestoneInput(
            Long milestoneId,
            String title,
            String description,
            LocalDate dueDate,
            Integer weightPercent,
            List<String> existingDodLines,
            List<String> existingTaskTitles) {
    }

    // ─── AI #1: CHIA HỢP ĐỒNG -> SPRINTS & MILESTONES ────────────────────────

    public AiSprintPlanResponse planSprintsFromContract(
            Long handoverId,
            Long contractId,
            String contractNumber,
            String customerName,
            String opportunityTitle,
            String scope,
            String milestonesText,
            String paymentTerms,
            String implementationNotes,
            LocalDate startDate,
            LocalDate endDate,
            BigDecimal estimatedEffortDays,
            int sprintDurationWeeks,
            String extraGuidance) {
        return planSprintsFromContract(
                handoverId, contractId, contractNumber, customerName, opportunityTitle,
                scope, milestonesText, paymentTerms, implementationNotes,
                null, null, 0, 0,
                startDate, endDate, estimatedEffortDays, sprintDurationWeeks, extraGuidance);
    }

    public AiSprintPlanResponse planSprintsFromContract(
            Long handoverId,
            Long contractId,
            String contractNumber,
            String customerName,
            String opportunityTitle,
            String scope,
            String milestonesText,
            String paymentTerms,
            String implementationNotes,
            String projectDescription,
            String documentsContext,
            int analyzedDocsCount,
            int analyzedDocsChars,
            LocalDate startDate,
            LocalDate endDate,
            BigDecimal estimatedEffortDays,
            int sprintDurationWeeks,
            String extraGuidance) {

        int durationW = Math.max(1, Math.min(4, sprintDurationWeeks > 0 ? sprintDurationWeeks : 2));
        LocalDate effectiveStart = startDate != null ? startDate : LocalDate.now();
        LocalDate effectiveEnd = (endDate != null && endDate.isAfter(effectiveStart.plusDays(6)))
                ? endDate
                : effectiveStart.plusWeeks(durationW * 2L);

        long totalDays = Math.max(7, ChronoUnit.DAYS.between(effectiveStart, effectiveEnd));
        int recommendedSprints = (int) Math.max(1, Math.min(8, Math.round((double) totalDays / (durationW * 7.0))));
        BigDecimal totalEffort = (estimatedEffortDays != null && estimatedEffortDays.compareTo(BigDecimal.ZERO) > 0)
                ? estimatedEffortDays
                : BigDecimal.valueOf(recommendedSprints * durationW * 8L);

        String suggestedCode = buildProjectCode(contractNumber, contractId);
        String suggestedName = (opportunityTitle != null && !opportunityTitle.isBlank())
                ? opportunityTitle.replaceFirst("^\\[DEMO-KD\\]\\s*", "").trim()
                : ("Dự án " + (customerName != null ? customerName : contractNumber));
        String effectiveDescription = (projectDescription != null && !projectDescription.isBlank())
                ? projectDescription.trim()
                : safe(scope);
        String docsBlock = (documentsContext != null && !documentsContext.isBlank())
                ? truncate(documentsContext.trim(), 12000)
                : "(Không có tài liệu đính kèm bổ sung)";

        String prompt = """
                Bạn là Agile Delivery Director Copilot cho công ty phần mềm quy mô vừa (tiếng Việt chuẩn nghiệp vụ, súc tích).
                Hãy phân tích Hợp đồng, Mô tả dự án và Tài liệu Phụ lục Phạm vi / BRD / SRS đính kèm sau để chia thành lộ trình Agile Scrum gồm %d Sprint (mỗi Sprint %d tuần) trong khung thời gian %s đến %s:
                - Số hợp đồng: %s | Khách hàng: %s | Tên dự án/cơ hội: %s
                - Phạm vi hợp đồng: %s
                - Mô tả dự án & yêu cầu kỹ thuật chi tiết: %s
                - Mốc triển khai & điều kiện đã cam kết: %s
                - Điều khoản nghiệm thu / thanh toán: %s
                - Ghi chú phối hợp: %s
                - Tổng ngày công dự kiến: %s ngày công
                - Yêu cầu bổ sung từ Trưởng phòng Công nghệ: %s
                - NỘI DUNG TRÍCH XUẤT TỪ TÀI LIỆU PHẠM VI / BRD / SRS ĐÍNH KÈM (%d tài liệu):
                %s

                QUY TẮC BẮT BUỘC (CHUẨN DOANH NGHIỆP PHẦN MỀM THỰC TẾ):
                1. TỰ SUY LUẬN THỨ TỰ PHỤ THUỘC KỸ THUẬT (Dependency-driven Agile Planning): Tài liệu BRD/SRS thực tế không có sẵn bảng Sprint — bạn phải đọc kỹ Phân hệ nghiệp vụ (BRD), Kiến trúc/Bảng CSDL/API, Yêu cầu phi chức năng (NFR) và Chiến lược QA/UAT/Go-live (SRS) để tự sắp xếp khoa học:
                   - Sprint đầu: Hạ tầng, Thiết kế UI/UX, Khung mã nguồn, CSDL lõi & Xác thực/Phân quyền (SSO/RBAC).
                   - Các Sprint giữa: Phát triển các phân hệ nghiệp vụ cốt lõi & tích hợp API/DB (CMS, Sản phẩm, Form Lead, v.v.).
                   - Sprint áp chót: Báo cáo quản trị, Cache/Tối ưu hiệu năng, SEO kỹ thuật & Bảo mật (OWASP/XSS/Rate-limit).
                   - Sprint cuối: Kiểm thử tự động QA/E2E, UAT cùng khách hàng, Đào tạo & Triển khai Go-live Production.
                2. TRUY VẾT ĐẶC TẢ (Traceability): Mỗi Milestone phải nêu cụ thể phân hệ, bảng DB/nhóm API hoặc tiêu chí nghiệm thu thực tế từ BRD/SRS (tuyệt đối KHÔNG viết chung chung kiểu "Nghiệp vụ lõi giai đoạn 2", KHÔNG copy tên file .docx/.pdf hay tiêu đề phụ lục làm tên Milestone).
                3. Mỗi Sprint BẮT BUỘC có từ 3 đến 4 Milestone cụ thể (tuyệt đối KHÔNG ít hơn 3 Milestone mỗi Sprint). Tổng weightPercent của các Milestone TRONG CÙNG 1 SPRINT phải bằng đúng 100.
                4. PHÂN BỔ CÔNG SỨC THỰC TẾ: Tổng plannedEffortDays của tất cả các Sprint phải xấp xỉ bằng tổng ngày công thẩm định (%s ngày công), phân bổ hợp lý theo độ phức tạp kỹ thuật của từng Sprint.
                5. Trích xuất ĐẦY ĐỦ các ngôn ngữ & công nghệ thực tế được nêu trong SRS/BRD vào suggestedTechStack (ví dụ: Java, Spring Boot, React, Tailwind CSS, MySQL, Redis, OAuth2/OIDC, Docker...); KHÔNG tự bịa React Native nếu tài liệu chỉ nói giao diện Web Desktop & Mobile responsive.
                6. Các ngày startDate, endDate, dueDate theo định dạng YYYY-MM-DD, nối tiếp nhau chặt chẽ từ %s đến %s.
                7. BẢO MẬT B-10: Chỉ trích xuất phạm vi kỹ thuật, chức năng, tích hợp và mốc bàn giao — TUYỆT ĐỐI KHÔNG đưa số tiền, giá trị hợp đồng hay đơn giá thương mại vào tên/mô tả Sprint và Milestone.
                8. Trả về DUY NHẤT 1 JSON object hợp lệ (không markdown, không văn bản thừa) theo đúng cấu trúc:
                {
                  "suggestedTechStack": ["Java", "Spring Boot", "React", "Tailwind CSS", "MySQL"],
                  "aiNote": "1 câu giải thích chiến lược sắp xếp phụ thuộc kỹ thuật và phân bổ Sprint bám sát BRD/SRS",
                  "sprints": [
                    {
                      "sprintNumber": 1,
                      "name": "Sprint 1: Khởi tạo & Kiến trúc lõi",
                      "goal": "Mục tiêu giao hàng cụ thể của Sprint",
                      "startDate": "YYYY-MM-DD",
                      "endDate": "YYYY-MM-DD",
                      "plannedEffortDays": 12,
                      "requiresClientAcceptance": true,
                      "milestones": [
                        {
                          "title": "Thiết kế kiến trúc hệ thống & giao diện UI/UX chuẩn nhận diện",
                          "description": "Chốt thiết kế Figma, khởi tạo khung mã nguồn Backend/Frontend, DB migration và môi trường Staging.",
                          "dueDate": "YYYY-MM-DD",
                          "weightPercent": 35
                        },
                        {
                          "title": "Phát triển lõi nghiệp vụ & tích hợp xác thực phân quyền",
                          "description": "Hoàn thiện các API cốt lõi và phân quyền truy cập theo tài liệu đặc tả.",
                          "dueDate": "YYYY-MM-DD",
                          "weightPercent": 35
                        },
                        {
                          "title": "Kiểm thử tích hợp QA & Bàn giao nghiệm thu Sprint 1",
                          "description": "Chạy kiểm thử chức năng, khắc phục lỗi và demo nghiệm thu cùng Phòng Kinh doanh.",
                          "dueDate": "YYYY-MM-DD",
                          "weightPercent": 30
                        }
                      ]
                    }
                  ]
                }
                """
                .formatted(
                        recommendedSprints, durationW, effectiveStart, effectiveEnd,
                        safe(contractNumber), safe(customerName), safe(opportunityTitle),
                        safe(scope), effectiveDescription, safe(milestonesText), safe(paymentTerms),
                        safe(implementationNotes),
                        totalEffort.toPlainString(), safe(extraGuidance),
                        analyzedDocsCount, docsBlock,
                        totalEffort.toPlainString(),
                        effectiveStart, effectiveEnd);

        String fullContextForStack = String.join("\n",
                safe(scope), effectiveDescription, safe(milestonesText), safe(documentsContext));

        try {
            if (geminiClientService != null) {
                String raw = geminiClientService.callGeminiJson(prompt, 60, 1).block();
                String text = geminiClientService.extractTextFromGeminiResponse(raw);
                AiSprintPlanResponse parsed = parseSprintPlanJson(
                        text, handoverId, contractId, suggestedCode, suggestedName,
                        customerName, effectiveDescription, fullContextForStack,
                        effectiveStart, effectiveEnd, totalEffort, durationW);
                if (parsed != null && parsed.getSprints() != null && !parsed.getSprints().isEmpty()) {
                    parsed.setAnalyzedDocumentsCount(analyzedDocsCount);
                    parsed.setAnalyzedDocumentsChars(analyzedDocsChars);
                    return parsed;
                }
            }
        } catch (Exception e) {
            log.warn("[Tech-Sales AI #1] Fallback sang Rule Engine chia Sprint cho HĐ {}: {}", contractNumber,
                    e.getMessage());
        }

        return buildFallbackSprintPlan(
                handoverId, contractId, suggestedCode, suggestedName,
                customerName, effectiveDescription, milestonesText, documentsContext,
                effectiveStart, effectiveEnd, totalEffort, durationW, recommendedSprints,
                analyzedDocsCount, analyzedDocsChars);
    }

    public SprintDraftDto planSingleCrSprint(
            int nextSprintNumber,
            String crCode,
            String crTitle,
            String crDescription,
            BigDecimal extraEffortDays,
            LocalDate suggestedStart,
            int durationWeeks) {
        return planSingleCrSprint(
                nextSprintNumber, crCode, crTitle, crDescription, null, null,
                null, null, null, null, null, 0, 0,
                extraEffortDays, suggestedStart, durationWeeks);
    }

    public SprintDraftDto planSingleCrSprint(
            int nextSprintNumber,
            String crCode,
            String crTitle,
            String crDescription,
            String crDocFileName,
            String crDocExtractedText,
            String projectName,
            String techStackText,
            String projectDescription,
            String existingSprintsSummary,
            String projectDocsContext,
            int projectDocsCount,
            int projectDocsChars,
            BigDecimal extraEffortDays,
            LocalDate suggestedStart,
            int durationWeeks) {

        int durationW = Math.max(1, Math.min(4, durationWeeks > 0 ? durationWeeks : 2));
        LocalDate start = suggestedStart != null ? suggestedStart : LocalDate.now();
        LocalDate end = start.plusDays(durationW * 7L - 1);
        BigDecimal effort = (extraEffortDays != null && extraEffortDays.compareTo(BigDecimal.ZERO) > 0)
                ? extraEffortDays
                : BigDecimal.valueOf(durationW * 5L);

        boolean hasCrDoc = crDocExtractedText != null && !crDocExtractedText.isBlank();
        int crDocChars = hasCrDoc ? crDocExtractedText.length() : 0;
        int totalDocsCount = projectDocsCount + (hasCrDoc ? 1 : 0);
        int totalDocsChars = projectDocsChars + crDocChars;

        String crSpecBlock = hasCrDoc
                ? truncate(crDocExtractedText, 6500)
                : safe(crDescription);
        String projectDocsSnippet = (projectDocsContext != null && !projectDocsContext.isBlank())
                ? truncate(projectDocsContext, 3000)
                : "Chưa có tài liệu BRD/SRS gốc đính kèm.";

        String prompt = """
                Bạn là Agile Scrum Master & Principal Solutions Architect Copilot (tiếng Việt kỹ thuật chuẩn mực, súc tích).
                Hãy thiết kế 1 Sprint phát sinh (Change Request) nối tiếp dự án từ yêu cầu đã được khách hàng chấp thuận, ĐỌC KỸ cả tài liệu mô tả chi tiết CR lẫn ngữ cảnh kiến trúc dự án hiện tại.

                === NGỮ CẢNH DỰ ÁN HIỆN TẠI ===
                - Tên dự án: %s
                - Tech Stack đang dùng: %s
                - Mô tả tổng quan dự án: %s
                - Các Sprint đã có (KHÔNG lặp lại phần đã làm):
                %s
                - Tóm tắt tài liệu gốc (BRD/SRS) của dự án:
                %s

                === YÊU CẦU PHÁT SINH (CHANGE REQUEST) ===
                - Mã CR: %s | Tiêu đề: %s
                - Tệp đặc tả chi tiết CR: %s
                - Nội dung chi tiết yêu cầu CR:
                %s
                - Công sức thẩm định: %s ngày công | Khung thời gian Sprint %d: %s đến %s (%d tuần)

                === QUY TẮC BẮT BUỘC ===
                1. Chia Sprint CR thành 3 đến 4 Milestone kỹ thuật độc lập, tuần tự theo phụ thuộc (VD: Schema/Tích hợp lõi -> API/Đồng bộ quyền & Bảo mật -> Giao diện Frontend/Cấu hình Admin -> Kiểm thử tự động & UAT/Staging), TỔNG weightPercent = 100.
                2. Tên và mô tả từng Milestone PHẢI bám sát đúng Tech Stack hiện tại của dự án và các đầu mục/API/bảng DB/yêu cầu cụ thể trong tài liệu CR (tuyệt đối không viết chung chung, không sao chép tên tệp .docx/.pdf làm tên Milestone).
                3. Ngày hạn (dueDate) của các Milestone tăng dần trong khoảng %s đến %s.

                Trả về DUY NHẤT 1 JSON object hợp lệ (không markdown):
                {
                  "name": "Sprint %d (%s): ...",
                  "goal": "Mục tiêu kỹ thuật & nghiệm thu cụ thể cho CR",
                  "aiNote": "Tóm tắt 1 câu chiến lược triển khai dựa trên tài liệu CR và kiến trúc dự án",
                  "milestones": [
                    { "title": "...", "description": "Chi tiết API/DB/UI/Test cụ thể...", "dueDate": "YYYY-MM-DD", "weightPercent": 35 }
                  ]
                }
                """
                .formatted(
                        safe(projectName),
                        safe(techStackText),
                        safe(projectDescription),
                        safe(existingSprintsSummary),
                        projectDocsSnippet,
                        crCode,
                        safe(crTitle),
                        hasCrDoc ? crDocFileName : "Mô tả trực tiếp",
                        crSpecBlock,
                        effort.toPlainString(),
                        nextSprintNumber,
                        start,
                        end,
                        durationW,
                        start,
                        end,
                        nextSprintNumber,
                        crCode);

        try {
            if (geminiClientService != null) {
                String raw = geminiClientService.callGeminiJson(prompt, 40, 1).block();
                String text = geminiClientService.extractTextFromGeminiResponse(raw);
                JsonNode root = parseCleanJson(text);
                if (root != null && root.has("milestones") && root.get("milestones").isArray()
                        && root.get("milestones").size() > 0) {
                    List<MilestoneDraftDto> msList = parseMilestonesArray(root.get("milestones"), start, end);
                    if (!msList.isEmpty()) {
                        return SprintDraftDto.builder()
                                .sprintNumber(nextSprintNumber)
                                .name(nonBlank(root.path("name").asText(""),
                                        "Sprint " + nextSprintNumber + " (" + crCode + "): " + crTitle))
                                .goal(nonBlank(root.path("goal").asText(""),
                                        "Triển khai & bàn giao yêu cầu phát sinh " + crCode))
                                .durationWeeks(durationW)
                                .startDate(start)
                                .endDate(end)
                                .plannedEffortDays(effort)
                                .requiresClientAcceptance(true)
                                .generatedByAi(true)
                                .aiNote(nonBlank(root.path("aiNote").asText(""),
                                        hasCrDoc
                                                ? "AI Gemini đã đọc tài liệu đặc tả CR (" + crDocFileName + ") cùng ngữ cảnh dự án để đề xuất lộ trình Sprint CR."
                                                : "AI Gemini đã phân tích yêu cầu CR cùng ngữ cảnh dự án."))
                                .analyzedDocumentsCount(totalDocsCount)
                                .analyzedDocumentsChars(totalDocsChars)
                                .crDocFileName(crDocFileName)
                                .milestones(msList)
                                .build();
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[Tech-Sales AI #1 CR] Fallback chia Sprint CR {}: {}", crCode, e.getMessage());
        }

        // Deterministic fallback thông minh bám theo tài liệu CR & ngữ cảnh dự án (3 mốc tổng = 100%)
        long spanDays = Math.max(2, ChronoUnit.DAYS.between(start, end));
        LocalDate d1 = start.plusDays(Math.max(1, Math.round(spanDays * 0.40)));
        LocalDate d2 = start.plusDays(Math.max(2, Math.round(spanDays * 0.75)));
        if (d2.isAfter(end)) d2 = end;
        if (d1.isAfter(d2)) d1 = d2;

        String lowerCtx = ((crTitle != null ? crTitle : "") + " " + crSpecBlock).toLowerCase(Locale.ROOT);
        boolean isSsoAuthCr = lowerCtx.contains("sso") || lowerCtx.contains("azure") || lowerCtx.contains("oidc")
                || lowerCtx.contains("oauth") || lowerCtx.contains("entra");

        List<MilestoneDraftDto> fallbackMilestones = isSsoAuthCr
                ? List.of(
                        MilestoneDraftDto.builder()
                                .title("Mở rộng Schema CSDL & Tích hợp lõi xác thực " + truncate(crTitle, 60))
                                .description("Bổ sung migration CSDL, tích hợp luồng OAuth2/OIDC (PKCE, JWKS) và đồng bộ ánh xạ người dùng/RBAC tương thích ngược với hệ thống hiện tại.")
                                .dueDate(d1)
                                .weightPercent(40)
                                .build(),
                        MilestoneDraftDto.builder()
                                .title("Giao diện Frontend & Màn hình Cấu hình Quản trị " + crCode)
                                .description("Cập nhật giao diện đăng nhập, trang cấu hình quản trị, lưu nhật ký kiểm toán và đồng bộ trạng thái phiên làm việc trên Frontend.")
                                .dueDate(d2)
                                .weightPercent(35)
                                .build(),
                        MilestoneDraftDto.builder()
                                .title("Kiểm thử tự động (Unit/E2E), Bảo mật & Nghiệm thu UAT " + crCode)
                                .description("Viết Unit Test Backend, kiểm thử E2E hồi quy trên Staging, đảm bảo không ảnh hưởng luồng hiện hữu và bàn giao nghiệm thu khách hàng.")
                                .dueDate(end)
                                .weightPercent(25)
                                .build())
                : List.of(
                        MilestoneDraftDto.builder()
                                .title("Thiết kế kỹ thuật, CSDL & Backend API cho " + truncate(crTitle, 60))
                                .description(truncate(hasCrDoc ? crDocExtractedText : crDescription, 280))
                                .dueDate(d1)
                                .weightPercent(40)
                                .build(),
                        MilestoneDraftDto.builder()
                                .title("Hoàn thiện Giao diện Frontend & Tích hợp end-to-end " + crCode)
                                .description("Xây dựng giao diện người dùng, cấu hình quản trị và kết nối đầy đủ API mới trên hệ thống hiện hữu.")
                                .dueDate(d2)
                                .weightPercent(35)
                                .build(),
                        MilestoneDraftDto.builder()
                                .title("Kiểm thử hồi quy, UAT Staging & Bàn giao " + crCode)
                                .description("Viết Unit/Integration Test, rà soát bảo mật, triển khai Staging và bàn giao sang Phòng Kinh doanh nghiệm thu.")
                                .dueDate(end)
                                .weightPercent(25)
                                .build());

        return SprintDraftDto.builder()
                .sprintNumber(nextSprintNumber)
                .name("Sprint " + nextSprintNumber + " (" + crCode + "): " + truncate(crTitle, 90))
                .goal("Hoàn thiện, kiểm thử và bàn giao hạng mục phát sinh " + crCode + " cho khách hàng nghiệm thu.")
                .durationWeeks(durationW)
                .startDate(start)
                .endDate(end)
                .plannedEffortDays(effort)
                .requiresClientAcceptance(true)
                .generatedByAi(false)
                .aiNote(hasCrDoc
                        ? "Đã tổng hợp từ tài liệu CR (" + crDocFileName + ", " + crDocChars + " ký tự) và ngữ cảnh dự án."
                        : "Đã lập lộ trình Sprint CR theo ngữ cảnh dự án.")
                .analyzedDocumentsCount(totalDocsCount)
                .analyzedDocumentsChars(totalDocsChars)
                .crDocFileName(crDocFileName)
                .milestones(fallbackMilestones)
                .build();
    }

    // ─── AI #2: CHIA MILESTONE -> TASKS & GỢI Ý PHÂN CÔNG ────────────────────

    public AiSuggestTasksResponse decomposeMilestoneTasks(
            Long milestoneId,
            String contractScope,
            String sprintName,
            String sprintGoal,
            String milestoneTitle,
            String milestoneDescription,
            LocalDate milestoneDueDate,
            List<MemberCandidate> members) {
        return decomposeMilestoneTasks(
                milestoneId, null, null, null, contractScope, null, 0, 0,
                sprintName, sprintGoal, milestoneTitle, milestoneDescription, milestoneDueDate,
                List.of(), List.of(), List.of(), members);
    }

    public AiSuggestTasksResponse decomposeMilestoneTasks(
            Long milestoneId,
            String projectName,
            String techStackText,
            String projectDescription,
            String contractScope,
            String documentsContext,
            int docsCount,
            int docsChars,
            String sprintName,
            String sprintGoal,
            String milestoneTitle,
            String milestoneDescription,
            LocalDate milestoneDueDate,
            List<String> existingDodLines,
            List<String> existingTaskTitles,
            List<MemberCandidate> members) {
        return decomposeMilestoneTasks(
                milestoneId, projectName, techStackText, projectDescription, contractScope,
                documentsContext, docsCount, docsChars, sprintName, sprintGoal,
                milestoneTitle, milestoneDescription, milestoneDueDate,
                List.of(), existingDodLines, existingTaskTitles, members);
    }

    public AiSuggestTasksResponse decomposeMilestoneTasks(
            Long milestoneId,
            String projectName,
            String techStackText,
            String projectDescription,
            String contractScope,
            String documentsContext,
            int docsCount,
            int docsChars,
            String sprintName,
            String sprintGoal,
            String milestoneTitle,
            String milestoneDescription,
            LocalDate milestoneDueDate,
            List<String> siblingMilestoneLines,
            List<String> existingDodLines,
            List<String> existingTaskTitles,
            List<MemberCandidate> members) {

        LocalDate due = milestoneDueDate != null ? milestoneDueDate : LocalDate.now().plusDays(7);
        String membersCatalog = (members == null || members.isEmpty())
                ? "Chưa có thành viên nào được phân bổ vào dự án."
                : members.stream()
                        .map(m -> String.format(
                                "- userId=%d | %s | Vai trò=%s | Tải dự án=%d%% | Giờ task tồn=%.1fh | Kỹ năng=[%s]",
                                m.userId(), m.hoTen(), m.projectRole(), m.allocationPercent(), m.openTaskHours(),
                                String.join(", ", m.skills())))
                        .reduce((a, b) -> a + "\n" + b)
                        .orElse("");

        String siblingSection = (siblingMilestoneLines == null || siblingMilestoneLines.isEmpty())
                ? "Không có milestone khác trong cùng Sprint."
                : siblingMilestoneLines.stream().map(s -> "- " + s).reduce((a, b) -> a + "\n" + b).orElse("");

        String dodSection = (existingDodLines == null || existingDodLines.isEmpty())
                ? "Chưa có tiêu chí DoD cố định."
                : String.join("\n", existingDodLines);

        String existingTasksSection = (existingTaskTitles == null || existingTaskTitles.isEmpty())
                ? "Chưa có task nào."
                : existingTaskTitles.stream().map(t -> "- " + t).reduce((a, b) -> a + "\n" + b).orElse("");

        String docsExcerpt = (documentsContext != null && !documentsContext.isBlank())
                ? truncate(documentsContext, 7500)
                : "Không có tài liệu đính kèm.";

        String prompt = """
                Bạn là Technical Lead AI Copilot (tiếng Việt chuyên nghiệp, sát thực tế công ty phần mềm).
                Hãy chia nhỏ DUY NHẤT Milestone mục tiêu dưới đây thành 4-6 Task kỹ thuật cụ thể, hành động được và gợi ý phân công hợp lý cho thành viên dự án dựa trên vai trò, kỹ năng và tải hiện tại (ưu tiên cân bằng giờ task tồn).

                === NGỮ CẢNH DỰ ÁN ===
                - Dự án: %s
                - Tech Stack: %s
                - Mô tả dự án: %s
                - Phạm vi hợp đồng: %s
                - Trích xuất Tài liệu BRD/SOW & Đặc tả kỹ thuật SRS:
                %s

                === SPRINT & MILESTONE MỤC TIÊU ===
                - Sprint: %s (Mục tiêu chung của cả Sprint: %s)
                - MILESTONE MỤC TIÊU CẦN CHIA TASK: %s | Hạn chót: %s
                - Mô tả Milestone mục tiêu: %s
                - CÁC MILESTONE KHÁC TRONG CÙNG SPRINT (TUYỆT ĐỐI KHÔNG LẤN PHẠM VI — không tạo task cho các đầu việc đã thuộc các Milestone khác này):
                %s
                - Tiêu chí nghiệm thu DoD của Milestone mục tiêu (Task tạo ra PHẢI bao phủ đầy đủ các tiêu chí BẮT BUỘC này):
                %s
                - Các Task đã tồn tại trong Milestone (KHÔNG tạo trùng các đầu việc này):
                %s

                === ĐỘI NGŨ THÀNH VIÊN DỰ ÁN ===
                %s

                === YÊU CẦU CHẤT LƯỢNG BẮT BUỘC ===
                1. RANH GIỚI PHẠM VI CHẶT CHẼ: Chỉ tạo Task nằm đúng trong phạm vi của Milestone mục tiêu "%s" và các DoD của riêng mốc này. TUYỆT ĐỐI KHÔNG kéo đầu việc của các Milestone khác cùng Sprint (ví dụ không kéo việc CSDL/Migration hoặc SSO sang mốc UI/UX nếu đã có Milestone riêng cho CSDL/SSO).
                2. Bám sát đúng Tech Stack, tên bảng DB, endpoint API, màn hình UI và yêu cầu NFR trong tài liệu BRD/SRS (liên quan đến Milestone mục tiêu) và DoD hiện có.
                3. Mỗi Task có giờ ước tính thực tế (2–24 giờ), dueDate <= %s, mô tả rõ đầu ra cần kiểm chứng.
                4. PHÂN CÔNG & LÝ DO THUYẾT PHỤC ("assignmentReason"):
                   - PHẢI giải thích TẠI SAO CHỌN ĐÚNG KỸ SƯ ĐÓ, nêu rõ: Họ tên kỹ sư, vai trò dự án, kỹ năng cụ thể trong Ma trận kỹ năng khớp với Task, và %% tải / số giờ task tồn (viết dạng "0h task tồn" hoặc "12h task tồn").
                   - TUYỆT ĐỐI KHÔNG viết câu chung chung mô tả mục đích của Task (như "Thực hiện phân hệ..." hay "Đảm bảo tiêu chí DoD...").
                   - Theo chuẩn thực tế doanh nghiệp (Testing Pyramid): Unit Test (JUnit/Jest/Vitest) giao cho Developer (BACKEND_DEV/FRONTEND_DEV) phát triển module đó và giải thích rõ trong assignmentReason; còn QA_TESTER phụ trách kiểm thử độc lập API/UI/Integration/E2E/UAT.

                Trả về DUY NHẤT 1 JSON object hợp lệ (không markdown):
                {
                  "aiNote": "1 câu giải thích chiến lược chia task bám sát phạm vi riêng của Milestone, DoD và cân bằng tải",
                  "tasks": [
                    {
                      "title": "Tên task rõ ràng, hành động được",
                      "description": "Đầu ra kỹ thuật & tiêu chí hoàn thành ngắn gọn",
                      "requiredRole": "BACKEND_DEV",
                      "priority": "HIGH",
                      "estimatedHours": 8,
                      "dueDate": "YYYY-MM-DD",
                      "suggestedAssigneeId": 12,
                      "assignmentReason": "Chọn Trần Văn A (BACKEND_DEV · tải 50%%, 0h task tồn) vì có kỹ năng Java/Spring Boot khớp yêu cầu cài đặt khung Backend."
                    }
                  ]
                }
                Lưu ý: requiredRole thuộc [TECH_LEAD, BACKEND_DEV, FRONTEND_DEV, FULLSTACK_DEV, MOBILE_DEV, QA_TESTER, DEVOPS, UI_UX_DESIGNER]. priority thuộc [LOW, MEDIUM, HIGH, CRITICAL]. suggestedAssigneeId phải lấy đúng từ userId trong danh sách thành viên (hoặc null nếu chưa có thành viên).
                """
                .formatted(
                        safe(projectName), safe(techStackText), safe(projectDescription), safe(contractScope),
                        docsExcerpt, safe(sprintName), safe(sprintGoal),
                        safe(milestoneTitle), due, safe(milestoneDescription),
                        siblingSection, dodSection, existingTasksSection, membersCatalog,
                        safe(milestoneTitle), due);

        Map<Long, MemberCandidate> memberMap = new LinkedHashMap<>();
        if (members != null) {
            members.forEach(m -> memberMap.put(m.userId(), m));
        }
        int dodCount = existingDodLines != null ? existingDodLines.size() : 0;

        try {
            if (geminiClientService != null) {
                String raw = geminiClientService.callGeminiJson(prompt, 50, 1).block();
                String text = geminiClientService.extractTextFromGeminiResponse(raw);
                JsonNode root = parseCleanJson(text);
                if (root != null && root.has("tasks") && root.get("tasks").isArray() && root.get("tasks").size() > 0) {
                    List<SuggestedTaskDto> parsed = new ArrayList<>();
                    for (JsonNode n : root.get("tasks")) {
                        String title = n.path("title").asText("").trim();
                        if (title.isEmpty())
                            continue;
                        String role = normalizeRole(n.path("requiredRole").asText("BACKEND_DEV"));
                        String priority = normalizePriority(n.path("priority").asText("MEDIUM"));
                        BigDecimal hours = BigDecimal
                                .valueOf(Math.max(1.0, Math.min(80.0, n.path("estimatedHours").asDouble(6.0))))
                                .setScale(1, RoundingMode.HALF_UP);
                        LocalDate taskDue = parseDateOrDefault(n.path("dueDate").asText(""), due);
                        if (taskDue.isAfter(due))
                            taskDue = due;

                        Long assigneeId = n.path("suggestedAssigneeId").isNumber()
                                ? n.path("suggestedAssigneeId").asLong()
                                : null;
                        if (assigneeId != null && !memberMap.containsKey(assigneeId)) {
                            assigneeId = pickBestMember(role, members, Map.of());
                        }
                        MemberCandidate chosen = assigneeId != null ? memberMap.get(assigneeId) : null;
                        String reason = buildPersuasiveAssignmentReason(
                                n.path("assignmentReason").asText(""), chosen, role, title);
                        parsed.add(SuggestedTaskDto.builder()
                                .title(truncate(title, 190))
                                .description(truncate(n.path("description").asText(""), 1000))
                                .requiredRole(role)
                                .priority(priority)
                                .estimatedHours(hours)
                                .dueDate(taskDue)
                                .suggestedAssigneeId(chosen != null ? chosen.userId() : null)
                                .suggestedAssigneeName(chosen != null ? chosen.hoTen() : null)
                                .assignmentReason(truncate(reason, 480))
                                .build());
                    }
                    if (!parsed.isEmpty()) {
                        return AiSuggestTasksResponse.builder()
                                .milestoneId(milestoneId)
                                .milestoneTitle(milestoneTitle)
                                .sprintName(sprintName)
                                .generatedByAi(true)
                                .analyzedDocumentsCount(docsCount)
                                .analyzedDocumentsChars(docsChars)
                                .referencedDodCount(dodCount)
                                .aiNote(nonBlank(root.path("aiNote").asText(""),
                                        "AI Gemini đã phân rã Milestone bám sát Tech Stack, tài liệu BRD/SRS, DoD và cân bằng tải đội ngũ."))
                                .tasks(parsed)
                                .build();
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[Tech-Sales AI #2] Fallback sang Rule Engine chia Task cho milestone #{}: {}", milestoneId,
                    e.getMessage());
        }

        AiSuggestTasksResponse fallback = buildFallbackTasks(milestoneId, milestoneTitle, milestoneDescription,
                sprintName, due, members, memberMap);
        fallback.setAnalyzedDocumentsCount(docsCount);
        fallback.setAnalyzedDocumentsChars(docsChars);
        fallback.setReferencedDodCount(dodCount);
        return fallback;
    }

    // ─── AI #2B: CHIA TASK & PHÂN CÔNG TỔNG HỢP CHO CẢ SPRINT (THEO TỪNG MILESTONE) ─

    public AiSuggestSprintTasksResponse decomposeSprintTasks(
            Long sprintId,
            String sprintCode,
            String sprintName,
            String sprintGoal,
            LocalDate sprintStart,
            LocalDate sprintEnd,
            BigDecimal plannedEffortDays,
            String projectName,
            String techStackText,
            String projectDescription,
            String contractScope,
            String documentsContext,
            int docsCount,
            int docsChars,
            List<SprintMilestoneInput> targetMilestones,
            List<SprintMilestoneInput> skippedMilestones,
            List<MemberCandidate> members) {

        if (targetMilestones == null || targetMilestones.isEmpty()) {
            return AiSuggestSprintTasksResponse.builder()
                    .sprintId(sprintId)
                    .sprintCode(sprintCode)
                    .sprintName(sprintName)
                    .generatedByAi(false)
                    .analyzedDocumentsCount(docsCount)
                    .analyzedDocumentsChars(docsChars)
                    .referencedDodCount(0)
                    .skippedMilestonesCount(skippedMilestones != null ? skippedMilestones.size() : 0)
                    .aiNote("Không có Milestone nào cần chia Task trong Sprint này.")
                    .milestones(List.of())
                    .build();
        }

        Map<Long, MemberCandidate> memberMap = new LinkedHashMap<>();
        if (members != null) {
            members.forEach(m -> memberMap.put(m.userId(), m));
        }

        Map<Long, SprintMilestoneInput> targetMap = new LinkedHashMap<>();
        int totalDodCount = 0;
        Set<String> globalSeenTitles = new HashSet<>();
        for (SprintMilestoneInput ms : targetMilestones) {
            targetMap.put(ms.milestoneId(), ms);
            totalDodCount += ms.existingDodLines() != null ? ms.existingDodLines().size() : 0;
            if (ms.existingTaskTitles() != null) {
                ms.existingTaskTitles().forEach(t -> globalSeenTitles.add(t.trim().toLowerCase(Locale.ROOT)));
            }
        }
        if (skippedMilestones != null) {
            for (SprintMilestoneInput sk : skippedMilestones) {
                if (sk.existingTaskTitles() != null) {
                    sk.existingTaskTitles().forEach(t -> globalSeenTitles.add(t.trim().toLowerCase(Locale.ROOT)));
                }
            }
        }

        String membersCatalog = (members == null || members.isEmpty())
                ? "Chưa có thành viên nào được phân bổ vào dự án."
                : members.stream()
                        .map(m -> String.format(
                                "- userId=%d | %s | Vai trò=%s | Tải dự án=%d%% | Giờ task tồn=%.1fh | Kỹ năng=[%s]",
                                m.userId(), m.hoTen(), m.projectRole(), m.allocationPercent(), m.openTaskHours(),
                                String.join(", ", m.skills())))
                        .reduce((a, b) -> a + "\n" + b)
                        .orElse("");

        StringBuilder skippedSection = new StringBuilder();
        if (skippedMilestones != null && !skippedMilestones.isEmpty()) {
            for (SprintMilestoneInput sk : skippedMilestones) {
                skippedSection.append("- [ĐÃ CHIA TASK — KHÔNG TẠO LẠI] ")
                        .append(sk.title());
                if (sk.description() != null && !sk.description().isBlank()) {
                    skippedSection.append(" — ").append(truncate(sk.description(), 180));
                }
                if (sk.existingTaskTitles() != null && !sk.existingTaskTitles().isEmpty()) {
                    skippedSection.append(" | Task đã có: ")
                            .append(String.join("; ", sk.existingTaskTitles().stream().limit(6).toList()));
                }
                skippedSection.append('\n');
            }
        } else {
            skippedSection.append("Không có.\n");
        }

        StringBuilder targetSection = new StringBuilder();
        int msOrder = 1;
        for (SprintMilestoneInput ms : targetMilestones) {
            LocalDate msDue = ms.dueDate() != null ? ms.dueDate() : (sprintEnd != null ? sprintEnd : LocalDate.now().plusDays(14));
            targetSection.append(String.format("[MILESTONE #%d | milestoneId=%d]\n", msOrder++, ms.milestoneId()));
            targetSection.append("- Tên mốc: ").append(safe(ms.title())).append('\n');
            targetSection.append("- Mô tả phạm vi RIÊNG của mốc này: ").append(safe(ms.description())).append('\n');
            targetSection.append("- Trọng số: ").append(ms.weightPercent() != null ? ms.weightPercent() : 0)
                    .append("% | Hạn chót: ").append(msDue).append('\n');
            if (ms.existingDodLines() != null && !ms.existingDodLines().isEmpty()) {
                targetSection.append("- Tiêu chí DoD của RIÊNG mốc này (Task tạo ra cho mốc này PHẢI bao phủ hết các mục BẮT BUỘC):\n");
                for (String d : ms.existingDodLines()) {
                    targetSection.append("  ").append(d).append('\n');
                }
            } else {
                targetSection.append("- Tiêu chí DoD của riêng mốc này: Chưa thiết lập.\n");
            }
            if (ms.existingTaskTitles() != null && !ms.existingTaskTitles().isEmpty()) {
                targetSection.append("- Task đã có trong mốc này (KHÔNG tạo trùng): ")
                        .append(String.join("; ", ms.existingTaskTitles())).append('\n');
            }
            targetSection.append('\n');
        }

        String docsExcerpt = (documentsContext != null && !documentsContext.isBlank())
                ? truncate(documentsContext, 7500)
                : "Không có tài liệu đính kèm.";

        String prompt = """
                Bạn là Technical Lead AI Copilot (tiếng Việt chuyên nghiệp, chuẩn quy trình Agile Scrum doanh nghiệp phần mềm).
                Hãy lập kế hoạch chia Task & phân công nhân sự TỔNG HỢP cho toàn bộ các Milestone mục tiêu của Sprint dưới đây trong 1 lượt duy nhất.

                === NGỮ CẢNH DỰ ÁN ===
                - Dự án: %s
                - Tech Stack: %s
                - Mô tả dự án: %s
                - Phạm vi hợp đồng: %s
                - Trích xuất Tài liệu BRD/SOW & Đặc tả kỹ thuật SRS:
                %s

                === THÔNG TIN SPRINT ===
                - Sprint: %s — %s (%s -> %s | Dự toán: %s ngày công)
                - Mục tiêu Sprint: %s

                === CÁC MILESTONE ĐÃ CÓ TASK TRONG SPRINT (CHỈ THAM KHẢO RANH GIỚI — TUYỆT ĐỐI KHÔNG TẠO TASK CHO CÁC MỐC NÀY) ===
                %s
                === DANH SÁCH MILESTONE MỤC TIÊU CẦN CHIA TASK (PHẢI PHÂN BIỆT NGHIÊM NGẶT THEO TỪNG milestoneId) ===
                %s
                === ĐỘI NGŨ THÀNH VIÊN DỰ ÁN ===
                %s

                === 6 QUY TẮC BẮT BUỘC ===
                1. PHÂN BIỆT TUYỆT ĐỐI GIỮA CÁC MILESTONE:
                   - Mảng "milestonePlans" PHẢI có đủ đúng từng "milestoneId" (số nguyên chính xác) trong danh sách Milestone mục tiêu ở trên.
                   - Mỗi Task gắn vào milestoneId nào PHẢI nằm 100%% trong phạm vi kỹ thuật, bảng DB, API, giao diện và DoD của RIÊNG Milestone đó.
                   - TUYỆT ĐỐI KHÔNG để lộn việc giữa các Milestone (ví dụ không đưa việc SSO vào mốc CSDL, không đưa việc tạo bảng DB vào mốc UI/UX) và KHÔNG tạo trùng cùng 1 task ở 2 Milestone khác nhau.
                2. SỐ LƯỢNG & ĐẦU RA: Mỗi Milestone mục tiêu chia 3–5 Task kỹ thuật cụ thể, hành động được, bao phủ đầy đủ DoD [BẮT BUỘC] của mốc đó; mỗi Task có estimatedHours thực tế (2–20h) và dueDate <= Hạn chót của chính Milestone đó.
                3. CÂN BẰNG TẢI XUYÊN SUỐT CẢ SPRINT: Tính tổng giờ phân công cho từng kỹ sư trên TẤT CẢ các Milestone mục tiêu (cộng thêm giờ task tồn) để phân bổ công việc đồng đều, hợp lý theo %% tải dự án và Ma trận kỹ năng.
                4. CHUẨN KIỂM THỬ DOANH NGHIỆP (Testing Pyramid): Unit Test (JUnit/Jest/Vitest) giao cho Developer (BACKEND_DEV/FRONTEND_DEV) phát triển module đó; QA_TESTER phụ trách kiểm thử độc lập API/UI/Integration/E2E/UAT.
                5. LÝ DO PHÂN CÔNG THUYẾT PHỤC ("assignmentReason"): PHẢI nêu rõ Họ tên kỹ sư, vai trò dự án, kỹ năng khớp trong Ma trận, và %% tải / số giờ task tồn (viết dạng "0h task tồn", "16h task tồn"). TUYỆT ĐỐI KHÔNG viết câu chung chung mô tả mục đích Task.
                6. requiredRole thuộc [TECH_LEAD, BACKEND_DEV, FRONTEND_DEV, FULLSTACK_DEV, MOBILE_DEV, QA_TESTER, DEVOPS, UI_UX_DESIGNER]. priority thuộc [LOW, MEDIUM, HIGH, CRITICAL]. suggestedAssigneeId phải lấy đúng userId trong danh sách thành viên (hoặc null nếu chưa có).

                Trả về DUY NHẤT 1 JSON object hợp lệ (không markdown):
                {
                  "aiNote": "1-2 câu giải thích chiến lược phân tách ranh giới rõ ràng giữa các Milestone và cân bằng tải toàn Sprint",
                  "milestonePlans": [
                    {
                      "milestoneId": 102,
                      "milestoneNote": "1 câu ngắn tóm tắt trọng tâm riêng của mốc này",
                      "tasks": [
                        {
                          "title": "Tên task rõ ràng, chỉ thuộc riêng mốc 102",
                          "description": "Đầu ra kỹ thuật & tiêu chí kiểm chứng ngắn gọn",
                          "requiredRole": "BACKEND_DEV",
                          "priority": "HIGH",
                          "estimatedHours": 8,
                          "dueDate": "YYYY-MM-DD",
                          "suggestedAssigneeId": 7,
                          "assignmentReason": "Chọn Trần Quốc Bảo (BACKEND_DEV · tải 50%%, 16h task tồn) vì có kỹ năng Java/MySQL khớp yêu cầu thiết kế migration."
                        }
                      ]
                    }
                  ]
                }
                """
                .formatted(
                        safe(projectName), safe(techStackText), safe(projectDescription), safe(contractScope),
                        docsExcerpt, safe(sprintCode), safe(sprintName),
                        sprintStart != null ? sprintStart : "N/A",
                        sprintEnd != null ? sprintEnd : "N/A",
                        plannedEffortDays != null ? plannedEffortDays.stripTrailingZeros().toPlainString() : "10",
                        safe(sprintGoal),
                        skippedSection.toString(),
                        targetSection.toString(),
                        membersCatalog);

        Map<Long, MilestoneTaskPlanDto> parsedByMsId = new LinkedHashMap<>();
        String aiNote = null;
        boolean usedGemini = false;
        Map<Long, Double> runningExtraHours = new HashMap<>();

        try {
            if (geminiClientService != null) {
                String raw = geminiClientService.callGeminiJson(prompt, 65, 1).block();
                String text = geminiClientService.extractTextFromGeminiResponse(raw);
                JsonNode root = parseCleanJson(text);
                if (root != null && root.has("milestonePlans") && root.get("milestonePlans").isArray()) {
                    aiNote = root.path("aiNote").asText("").trim();
                    for (JsonNode mp : root.get("milestonePlans")) {
                        if (!mp.path("milestoneId").isNumber()) continue;
                        long msId = mp.path("milestoneId").asLong();
                        SprintMilestoneInput msInput = targetMap.get(msId);
                        if (msInput == null) continue; // Chặn tuyệt đối milestoneId lạ

                        LocalDate msDue = msInput.dueDate() != null ? msInput.dueDate()
                                : (sprintEnd != null ? sprintEnd : LocalDate.now().plusDays(14));
                        List<SuggestedTaskDto> msTasks = new ArrayList<>();
                        JsonNode arr = mp.path("tasks");
                        if (arr.isArray()) {
                            for (JsonNode n : arr) {
                                String title = n.path("title").asText("").trim();
                                if (title.isEmpty()) continue;
                                String dedupeKey = title.toLowerCase(Locale.ROOT);
                                if (!globalSeenTitles.add(dedupeKey)) continue; // Chống lặp task giữa các Milestone!

                                String role = normalizeRole(n.path("requiredRole").asText("BACKEND_DEV"));
                                String priority = normalizePriority(n.path("priority").asText("MEDIUM"));
                                BigDecimal hours = BigDecimal
                                        .valueOf(Math.max(1.0, Math.min(80.0, n.path("estimatedHours").asDouble(6.0))))
                                        .setScale(1, RoundingMode.HALF_UP);
                                LocalDate taskDue = parseDateOrDefault(n.path("dueDate").asText(""), msDue);
                                if (taskDue.isAfter(msDue)) taskDue = msDue;

                                Long assigneeId = n.path("suggestedAssigneeId").isNumber()
                                        ? n.path("suggestedAssigneeId").asLong()
                                        : null;
                                if (assigneeId == null || !memberMap.containsKey(assigneeId)) {
                                    assigneeId = pickBestMember(role, members, runningExtraHours);
                                }
                                MemberCandidate chosen = assigneeId != null ? memberMap.get(assigneeId) : null;
                                if (chosen != null) {
                                    runningExtraHours.merge(chosen.userId(), hours.doubleValue(), Double::sum);
                                }
                                String reason = buildPersuasiveAssignmentReason(
                                        n.path("assignmentReason").asText(""), chosen, role, title);
                                msTasks.add(SuggestedTaskDto.builder()
                                        .title(truncate(title, 190))
                                        .description(truncate(n.path("description").asText(""), 1000))
                                        .requiredRole(role)
                                        .priority(priority)
                                        .estimatedHours(hours)
                                        .dueDate(taskDue)
                                        .suggestedAssigneeId(chosen != null ? chosen.userId() : null)
                                        .suggestedAssigneeName(chosen != null ? chosen.hoTen() : null)
                                        .assignmentReason(truncate(reason, 480))
                                        .build());
                            }
                        }
                        if (!msTasks.isEmpty()) {
                            usedGemini = true;
                            parsedByMsId.put(msId, MilestoneTaskPlanDto.builder()
                                    .milestoneId(msId)
                                    .milestoneTitle(msInput.title())
                                    .milestoneDueDate(msDue)
                                    .weightPercent(msInput.weightPercent())
                                    .existingTasksCount(msInput.existingTaskTitles() != null ? msInput.existingTaskTitles().size() : 0)
                                    .dodCount(msInput.existingDodLines() != null ? msInput.existingDodLines().size() : 0)
                                    .milestoneNote(nonBlank(mp.path("milestoneNote").asText(""),
                                            "Các task bám sát phạm vi riêng và DoD của mốc " + truncate(msInput.title(), 70) + "."))
                                    .tasks(msTasks)
                                    .build());
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[Tech-Sales AI #2B Sprint] Fallback sang Rule Engine chia Task toàn Sprint #{}: {}", sprintId,
                    e.getMessage());
        }

        // Đảm bảo ĐỦ 100% các Milestone mục tiêu theo đúng thứ tự gốc (bù fallback nếu Gemini bỏ sót 1 mốc)
        List<MilestoneTaskPlanDto> orderedPlans = new ArrayList<>();
        for (SprintMilestoneInput ms : targetMilestones) {
            MilestoneTaskPlanDto existingPlan = parsedByMsId.get(ms.milestoneId());
            if (existingPlan != null && existingPlan.getTasks() != null && !existingPlan.getTasks().isEmpty()) {
                orderedPlans.add(existingPlan);
            } else {
                LocalDate msDue = ms.dueDate() != null ? ms.dueDate()
                        : (sprintEnd != null ? sprintEnd : LocalDate.now().plusDays(14));
                List<SuggestedTaskDto> fbTasks = buildMilestoneScopedFallbackTasks(
                        ms.title(), ms.description(), msDue, members, memberMap, runningExtraHours, globalSeenTitles);
                orderedPlans.add(MilestoneTaskPlanDto.builder()
                        .milestoneId(ms.milestoneId())
                        .milestoneTitle(ms.title())
                        .milestoneDueDate(msDue)
                        .weightPercent(ms.weightPercent())
                        .existingTasksCount(ms.existingTaskTitles() != null ? ms.existingTaskTitles().size() : 0)
                        .dodCount(ms.existingDodLines() != null ? ms.existingDodLines().size() : 0)
                        .milestoneNote("Đề xuất task tách biệt riêng theo phạm vi mốc " + truncate(ms.title(), 70) + ".")
                        .tasks(fbTasks)
                        .build());
            }
        }

        return AiSuggestSprintTasksResponse.builder()
                .sprintId(sprintId)
                .sprintCode(sprintCode)
                .sprintName(sprintName)
                .generatedByAi(usedGemini)
                .analyzedDocumentsCount(docsCount)
                .analyzedDocumentsChars(docsChars)
                .referencedDodCount(totalDodCount)
                .skippedMilestonesCount(skippedMilestones != null ? skippedMilestones.size() : 0)
                .aiNote(nonBlank(aiNote,
                        usedGemini
                                ? "AI Gemini đã phân rã tách biệt cho từng Milestone trong Sprint và cân bằng tổng giờ công toàn đội ngũ."
                                : "Đề xuất tự động tách biệt theo từng Milestone & cân bằng tải toàn Sprint (Fallback khi chưa dùng Gemini)."))
                .milestones(orderedPlans)
                .build();
    }

    // ─── AI #3: ĐỀ XUẤT CHECKLIST NGHIỆM THU MỐC (DoD) THEO NGỮ CẢNH ─────────

    public AiSuggestDodResponse suggestMilestoneDod(
            Long milestoneId,
            String projectName,
            String techStackText,
            String projectDescription,
            String contractScope,
            String documentsContext,
            int docsCount,
            int docsChars,
            String sprintName,
            String sprintGoal,
            String milestoneTitle,
            String milestoneDescription,
            List<String> existingDodTitles,
            List<String> existingTaskTitles) {
        return suggestMilestoneDod(
                milestoneId, projectName, techStackText, projectDescription, contractScope,
                documentsContext, docsCount, docsChars, sprintName, sprintGoal,
                milestoneTitle, milestoneDescription, List.of(), existingDodTitles, existingTaskTitles);
    }

    public AiSuggestDodResponse suggestMilestoneDod(
            Long milestoneId,
            String projectName,
            String techStackText,
            String projectDescription,
            String contractScope,
            String documentsContext,
            int docsCount,
            int docsChars,
            String sprintName,
            String sprintGoal,
            String milestoneTitle,
            String milestoneDescription,
            List<String> siblingMilestoneLines,
            List<String> existingDodTitles,
            List<String> existingTaskTitles) {

        String siblingSection = (siblingMilestoneLines == null || siblingMilestoneLines.isEmpty())
                ? "Không có milestone khác trong cùng Sprint."
                : siblingMilestoneLines.stream().map(s -> "- " + s).reduce((a, b) -> a + "\n" + b).orElse("");

        String existingDodSection = (existingDodTitles == null || existingDodTitles.isEmpty())
                ? "Chưa có tiêu chí DoD nào."
                : existingDodTitles.stream().map(t -> "- " + t).reduce((a, b) -> a + "\n" + b).orElse("");

        String existingTasksSection = (existingTaskTitles == null || existingTaskTitles.isEmpty())
                ? "Chưa chia Task."
                : existingTaskTitles.stream().map(t -> "- " + t).reduce((a, b) -> a + "\n" + b).orElse("");

        String docsExcerpt = (documentsContext != null && !documentsContext.isBlank())
                ? truncate(documentsContext, 7500)
                : "Không có tài liệu đính kèm.";

        String prompt = """
                Bạn là QA Lead & Technical Architect AI Copilot (tiếng Việt chuyên nghiệp, chuẩn quy trình Agile Scrum doanh nghiệp phần mềm).
                Hãy xây dựng Checklist Nghiệm thu Mốc (Definition of Done - DoD) bám sát tuyệt đối vào phạm vi riêng của Milestone mục tiêu dưới đây.

                === NGỮ CẢNH DỰ ÁN ===
                - Dự án: %s
                - Tech Stack: %s
                - Mô tả dự án: %s
                - Phạm vi hợp đồng: %s
                - Trích xuất Tài liệu BRD/SOW & Đặc tả kỹ thuật SRS:
                %s

                === SPRINT & MILESTONE MỤC TIÊU ===
                - Sprint: %s (Mục tiêu chung của cả Sprint: %s)
                - MILESTONE MỤC TIÊU: %s
                - Mô tả Milestone mục tiêu: %s
                - CÁC MILESTONE KHÁC TRONG CÙNG SPRINT (KHÔNG LẤN PHẠM VI — tuyệt đối không đặt DoD cho hạng mục đã thuộc các Milestone khác này):
                %s
                - Các Task đã có trong Milestone:
                %s
                - Các tiêu chí DoD đã tồn tại (KHÔNG tạo trùng):
                %s

                === QUY TẮC BẮT BUỘC ===
                1. RANH GIỚI PHẠM VI CHẶT CHẼ: Chỉ tạo DoD kiểm chứng đầu ra của RIÊNG Milestone mục tiêu "%s". Không kéo hạng mục thuộc các Milestone khác cùng Sprint (như CSDL/Migration hoặc SSO nếu đó là Milestone riêng).
                2. Phải đề xuất TỪ 3 ĐẾN 5 tiêu chí DoD cụ thể, kiểm chứng/đo lường được (KHÔNG viết câu chung chung sáo rỗng).
                3. PHẢI có ít nhất 1 tiêu chí Bắt buộc (isRequired = true). Khuyến nghị thực tế: 2–3 tiêu chí Bắt buộc (Hard Gate về chức năng lõi, test/bảo mật, build/chạy ổn) và 1–2 tiêu chí Khuyến nghị (isRequired = false về tối ưu phụ/tài liệu bổ sung).
                4. Gọi đích danh công nghệ, màn hình, bảng DB, API, công cụ test đã xuất hiện trong ngữ cảnh & SRS (CHỈ những gì thuộc phạm vi Milestone mục tiêu này).

                Trả về DUY NHẤT 1 JSON object hợp lệ (không markdown):
                {
                  "aiNote": "1 câu tóm tắt trọng tâm kiểm soát chất lượng (Quality Gate) của Milestone này",
                  "items": [
                    {
                      "title": "Tên tiêu chí DoD rõ ràng, đo lường được (tối đa 160 ký tự)",
                      "description": "Cách kiểm tra và bằng chứng nghiệm thu cụ thể",
                      "isRequired": true,
                      "rationale": "Lý do ngắn gọn tại sao tiêu chí này là Bắt buộc hoặc Khuyến nghị"
                    }
                  ]
                }
                """
                .formatted(
                        safe(projectName), safe(techStackText), safe(projectDescription), safe(contractScope),
                        docsExcerpt, safe(sprintName), safe(sprintGoal),
                        safe(milestoneTitle), safe(milestoneDescription), siblingSection,
                        existingTasksSection, existingDodSection, safe(milestoneTitle));

        try {
            if (geminiClientService != null) {
                String raw = geminiClientService.callGeminiJson(prompt, 45, 1).block();
                String text = geminiClientService.extractTextFromGeminiResponse(raw);
                JsonNode root = parseCleanJson(text);
                if (root != null && root.has("items") && root.get("items").isArray() && root.get("items").size() > 0) {
                    List<SuggestedDodItemDto> parsed = new ArrayList<>();
                    Set<String> seen = new HashSet<>();
                    if (existingDodTitles != null) {
                        existingDodTitles.forEach(t -> seen.add(t.trim().toLowerCase(Locale.ROOT)));
                    }
                    for (JsonNode n : root.get("items")) {
                        String title = n.path("title").asText("").trim();
                        if (title.isEmpty()) continue;
                        String key = title.toLowerCase(Locale.ROOT);
                        if (!seen.add(key)) continue;
                        boolean req = n.has("isRequired") ? n.path("isRequired").asBoolean(true) : true;
                        parsed.add(SuggestedDodItemDto.builder()
                                .title(truncate(title, 180))
                                .description(truncate(n.path("description").asText(""), 800))
                                .isRequired(req)
                                .rationale(truncate(n.path("rationale").asText(""), 300))
                                .build());
                        if (parsed.size() >= 5) break;
                    }
                    ensureValidDodDrafts(parsed, milestoneTitle, milestoneDescription, techStackText, seen);
                    if (!parsed.isEmpty()) {
                        return AiSuggestDodResponse.builder()
                                .milestoneId(milestoneId)
                                .milestoneTitle(milestoneTitle)
                                .sprintName(sprintName)
                                .generatedByAi(true)
                                .analyzedDocumentsCount(docsCount)
                                .analyzedDocumentsChars(docsChars)
                                .aiNote(nonBlank(root.path("aiNote").asText(""),
                                        "AI Gemini đã đề xuất Checklist DoD bám sát ngữ cảnh Milestone, Tech Stack và tài liệu SRS/BRD."))
                                .items(parsed)
                                .build();
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[Tech-Sales AI DoD] Fallback sang Rule Engine đề xuất DoD cho milestone #{}: {}", milestoneId,
                    e.getMessage());
        }

        return buildFallbackDodItems(milestoneId, milestoneTitle, milestoneDescription, techStackText,
                sprintName, docsCount, docsChars, existingDodTitles);
    }

    // ─── PARSING & DETERMINISTIC FALLBACK HELPERS ────────────────────────────

    private AiSprintPlanResponse parseSprintPlanJson(
            String rawText, Long handoverId, Long contractId,
            String suggestedCode, String suggestedName, String customerName,
            String scope, String fullContextForStack,
            LocalDate start, LocalDate end, BigDecimal totalEffort, int durationW) {
        JsonNode root = parseCleanJson(rawText);
        if (root == null || !root.has("sprints") || !root.get("sprints").isArray())
            return null;

        LinkedHashSet<String> techSet = new LinkedHashSet<>();
        if (root.has("suggestedTechStack") && root.get("suggestedTechStack").isArray()) {
            root.get("suggestedTechStack").forEach(x -> {
                String t = x.asText("").trim();
                if (!t.isEmpty())
                    techSet.add(t);
            });
        }
        // Đảm bảo không bỏ sót ngôn ngữ/công nghệ lõi đã nêu rõ trong SRS/BRD
        for (String inferred : inferTechStack(fullContextForStack)) {
            if (techSet.size() >= 8)
                break;
            boolean alreadyCovered = techSet.stream()
                    .anyMatch(existing -> existing.toLowerCase(Locale.ROOT).contains(inferred.toLowerCase(Locale.ROOT))
                            || inferred.toLowerCase(Locale.ROOT).contains(existing.toLowerCase(Locale.ROOT)));
            if (!alreadyCovered)
                techSet.add(inferred);
        }
        List<String> techStack = new ArrayList<>(techSet);

        List<SprintDraftDto> sprints = new ArrayList<>();
        int idx = 1;
        for (JsonNode s : root.get("sprints")) {
            LocalDate spStart = parseDateOrDefault(s.path("startDate").asText(""),
                    start.plusWeeks((long) (idx - 1) * durationW));
            LocalDate spEnd = parseDateOrDefault(s.path("endDate").asText(""), spStart.plusDays(durationW * 7L - 1));
            if (spEnd.isBefore(spStart))
                spEnd = spStart.plusDays(6);
            BigDecimal effort = BigDecimal.valueOf(Math.max(2.0, s.path("plannedEffortDays").asDouble(10.0)))
                    .setScale(1, RoundingMode.HALF_UP);
            String sprintName = truncate(nonBlank(s.path("name").asText(""), "Sprint " + idx), 140);
            List<MilestoneDraftDto> msList = parseMilestonesArray(s.path("milestones"), spStart, spEnd);
            ensureAtLeastThreeMilestones(msList, idx, sprintName, spStart, spEnd);
            sprints.add(SprintDraftDto.builder()
                    .sprintNumber(idx)
                    .name(sprintName)
                    .goal(nonBlank(s.path("goal").asText(""), "Hoàn tất các mốc cam kết của Sprint " + idx))
                    .durationWeeks(durationW)
                    .startDate(spStart)
                    .endDate(spEnd)
                    .plannedEffortDays(effort)
                    .requiresClientAcceptance(s.path("requiresClientAcceptance").asBoolean(true))
                    .milestones(msList)
                    .build());
            idx++;
        }
        if (sprints.isEmpty())
            return null;

        return AiSprintPlanResponse.builder()
                .handoverId(handoverId)
                .contractId(contractId)
                .suggestedProjectCode(suggestedCode)
                .suggestedProjectName(truncate(suggestedName, 145))
                .clientName(customerName)
                .suggestedDescription(scope)
                .suggestedTechStack(techStack)
                .startDate(start)
                .endDate(end)
                .estimatedEffortDays(totalEffort)
                .generatedByAi(true)
                .aiNote(nonBlank(root.path("aiNote").asText(""),
                        "AI Gemini đã phân tích phạm vi hợp đồng & tài liệu đính kèm, chia thành " + sprints.size()
                                + " Sprint Agile Scrum (mỗi Sprint ≥ 3 Milestone, tổng 100%)."))
                .sprints(sprints)
                .build();
    }

    private record ParsedDocSprint(String focusTitle, List<String> deliverables) {
    }

    private record ParsedModule(String name, String description, String acceptance) {
    }

    private AiSprintPlanResponse buildFallbackSprintPlan(
            Long handoverId, Long contractId, String suggestedCode, String suggestedName,
            String customerName, String scope, String milestonesText, String documentsContext,
            LocalDate start, LocalDate end, BigDecimal totalEffort, int durationW, int sprintCount,
            int analyzedDocsCount, int analyzedDocsChars) {

        String fullContext = String.join("\n",
                safe(scope), safe(milestonesText), safe(documentsContext));

        // 1. Trích xuất thông minh từ BRD + SRS (KHÔNG cần bảng Sprint có sẵn!)
        List<ParsedDocSprint> explicitSprints = extractExplicitDocSprints(documentsContext, milestonesText);
        List<ParsedModule> parsedModules = extractStructuredModules(documentsContext, scope);
        List<ParsedModule> apiModules = extractTechnicalApiModules(documentsContext);
        List<String> nfrItems = extractNfrHighlights(documentsContext);
        List<String> qaGoLiveItems = extractQaGoLiveHighlights(documentsContext);

        // Nếu tài liệu SRS không có bảng Sprint tường minh nhưng có bảng Phân hệ BRD / API SRS / NFR / QA,
        // tự suy luận lộ trình theo phụ thuộc kỹ thuật (Foundation -> Core Business -> Analytics/SEO/Security -> QA/UAT/Go-live)
        boolean hasTableExplicitSprintInDocs = documentsContext != null
                && java.util.regex.Pattern.compile("(?im)^Sprint\\s*\\d+.*\\|").matcher(documentsContext).find();
        if (!hasTableExplicitSprintInDocs && (!parsedModules.isEmpty() || !apiModules.isEmpty() || !nfrItems.isEmpty())) {
            explicitSprints = synthesizeDependencyDrivenSprints(parsedModules, apiModules, nfrItems, qaGoLiveItems, sprintCount);
        }

        // Nếu số Sprint trích xuất/suy luận sát với khung thời gian (chênh <= 1), ưu tiên bám theo lộ trình hợp lý
        int count = Math.max(1, Math.min(6, sprintCount));
        if (!explicitSprints.isEmpty() && explicitSprints.size() >= 2 && explicitSprints.size() <= 6
                && Math.abs(explicitSprints.size() - count) <= 1) {
            count = explicitSprints.size();
        }

        long totalDays = Math.max(count * 7L, ChronoUnit.DAYS.between(start, end) + 1);
        long daysPerSprint = Math.max(7L, totalDays / count);

        String[] defaultPhaseNames = {
                "Khởi tạo Hạ tầng, Thiết kế UI/UX & Lõi Hệ thống",
                "Phát triển Nghiệp vụ cốt lõi & Quản trị dữ liệu",
                "Hoàn thiện Tích hợp, Báo cáo & Tối ưu hệ thống",
                "Kiểm thử QA/UAT, Đào tạo & Bàn giao Go-live",
                "Tối ưu Hiệu năng, Bảo mật & Ổn định vận hành",
                "Nghiệm thu Tổng thể & Chuyển giao vận hành"
        };

        List<SprintDraftDto> sprints = new ArrayList<>();
        BigDecimal perSprintEffort = totalEffort.divide(BigDecimal.valueOf(count), 1, RoundingMode.HALF_UP);
        LocalDate cursor = start;

        for (int i = 0; i < count; i++) {
            LocalDate spStart = cursor;
            LocalDate spEnd = (i == count - 1) ? (end.isAfter(spStart) ? end : spStart.plusDays(daysPerSprint - 1))
                    : spStart.plusDays(daysPerSprint - 1);
            cursor = spEnd.plusDays(1);

            ParsedDocSprint docSp = i < explicitSprints.size() ? explicitSprints.get(i) : null;
            String sprintTopic = (docSp != null && !docSp.focusTitle().isBlank())
                    ? docSp.focusTitle()
                    : defaultPhaseNames[Math.min(i, defaultPhaseNames.length - 1)];

            List<MilestoneDraftDto> milestones = buildRichSprintMilestones(
                    i, count, sprintTopic, docSp, parsedModules, nfrItems, spStart, spEnd);
            ensureAtLeastThreeMilestones(milestones, i + 1, sprintTopic, spStart, spEnd);

            sprints.add(SprintDraftDto.builder()
                    .sprintNumber(i + 1)
                    .name("Sprint " + (i + 1) + ": " + truncate(sprintTopic, 125))
                    .goal("Hoàn tất và nghiệm thu đầy đủ các hạng mục: " + truncate(sprintTopic, 180) + ".")
                    .durationWeeks(durationW)
                    .startDate(spStart)
                    .endDate(spEnd)
                    .plannedEffortDays(perSprintEffort.max(BigDecimal.valueOf(3)))
                    .requiresClientAcceptance(true)
                    .milestones(milestones)
                    .build());
        }

        String docNote = analyzedDocsCount > 0
                ? String.format(" (đã phân tích %d tài liệu SOW/SRS · %d ký tự)", analyzedDocsCount, analyzedDocsChars)
                : "";
        return AiSprintPlanResponse.builder()
                .handoverId(handoverId)
                .contractId(contractId)
                .suggestedProjectCode(suggestedCode)
                .suggestedProjectName(truncate(suggestedName, 145))
                .clientName(customerName)
                .suggestedDescription(scope)
                .suggestedTechStack(inferTechStack(fullContext))
                .startDate(start)
                .endDate(end)
                .estimatedEffortDays(totalEffort)
                .generatedByAi(false)
                .analyzedDocumentsCount(analyzedDocsCount)
                .analyzedDocumentsChars(analyzedDocsChars)
                .aiNote("Đề xuất tự động bám sát Phân hệ nghiệp vụ, Đặc tả kỹ thuật & Công nghệ từ tài liệu" + docNote
                        + " — mỗi Sprint gồm ≥ 3 Milestone chuẩn Mô hình B (tổng 100%).")
                .sprints(sprints)
                .build();
    }

    private List<MilestoneDraftDto> buildRichSprintMilestones(
            int sprintIndex, int totalSprints, String sprintTopic,
            ParsedDocSprint docSp, List<ParsedModule> parsedModules, List<String> nfrItems,
            LocalDate spStart, LocalDate spEnd) {
        List<MilestoneDraftDto> list = new ArrayList<>();
        long span = Math.max(3, ChronoUnit.DAYS.between(spStart, spEnd));
        LocalDate d1 = spStart.plusDays(Math.max(1, Math.round(span * 0.35)));
        LocalDate d2 = spStart.plusDays(Math.max(2, Math.round(span * 0.72)));
        if (d1.isAfter(spEnd))
            d1 = spEnd;
        if (d2.isAfter(spEnd))
            d2 = spEnd;

        // Ưu tiên 1: Các mốc M1, M2, ... trích xuất trực tiếp từ bảng Sprint trong SRS
        if (docSp != null && !docSp.deliverables().isEmpty()) {
            List<String> delivs = docSp.deliverables();
            for (int j = 0; j < Math.min(3, delivs.size()); j++) {
                String title = cleanMilestoneTitle(delivs.get(j));
                if (title.isBlank())
                    continue;
                LocalDate due = j == 0 ? d1 : (j == 1 ? d2 : spEnd);
                list.add(MilestoneDraftDto.builder()
                        .title(truncate(title, 160))
                        .description("Triển khai hoàn chỉnh hạng mục \"" + truncate(title, 110)
                                + "\" bám sát đặc tả kỹ thuật SRS & phụ lục phạm vi BRD.")
                        .dueDate(due)
                        .weightPercent(35)
                        .build());
            }
        }

        // Bổ sung thêm các phân hệ BRD tương ứng với giai đoạn Sprint hiện tại nếu chưa
        // đủ 2 milestone nghiệp vụ
        if (list.size() < 2 && !parsedModules.isEmpty()) {
            int startMod = (sprintIndex * parsedModules.size()) / Math.max(1, totalSprints);
            int endMod = Math.max(startMod + 1, ((sprintIndex + 1) * parsedModules.size()) / Math.max(1, totalSprints));
            for (int m = startMod; m < Math.min(parsedModules.size(), endMod) && list.size() < 3; m++) {
                ParsedModule pm = parsedModules.get(m);
                boolean dup = list.stream().anyMatch(
                        x -> x.getTitle().toLowerCase(Locale.ROOT).contains(pm.name().toLowerCase(Locale.ROOT)));
                if (dup)
                    continue;
                list.add(MilestoneDraftDto.builder()
                        .title(truncate("Phát triển phân hệ: " + pm.name(), 160))
                        .description(truncate(
                                pm.description()
                                        + (pm.acceptance().isBlank() ? "" : " Tiêu chí nghiệm thu: " + pm.acceptance()),
                                380))
                        .dueDate(list.isEmpty() ? d1 : d2)
                        .weightPercent(35)
                        .build());
            }
        }

        // Chèn mốc NFR (Hiệu năng / Bảo mật / SEO) ở Sprint cận cuối nếu còn thiếu
        if (list.size() < 3 && !nfrItems.isEmpty() && sprintIndex >= Math.max(1, totalSprints - 2)) {
            String nfr = nfrItems.get(Math.min(sprintIndex - Math.max(1, totalSprints - 2), nfrItems.size() - 1));
            list.add(MilestoneDraftDto.builder()
                    .title(truncate("Tối ưu chất lượng & " + extractShortTopic(nfr), 160))
                    .description(truncate(nfr, 380))
                    .dueDate(d2)
                    .weightPercent(30)
                    .build());
        }

        // Luôn có mốc Kiểm thử QA & Demo nghiệm thu ở cuối Sprint
        boolean hasQa = list.stream().anyMatch(m -> m.getTitle().toLowerCase(Locale.ROOT).contains("kiểm thử")
                || m.getTitle().toLowerCase(Locale.ROOT).contains("nghiệm thu")
                || m.getTitle().toLowerCase(Locale.ROOT).contains("go-live"));
        if (!hasQa) {
            String qaTitle = (sprintIndex == totalSprints - 1)
                    ? "Nghiệm thu UAT tổng thể, Đào tạo & Bàn giao Go-live"
                    : "Kiểm thử tích hợp QA & Bàn giao nghiệm thu Sprint " + (sprintIndex + 1);
            String qaDesc = (sprintIndex == totalSprints - 1)
                    ? "Hoàn tất kiểm thử hồi quy, chốt biên bản UAT với khách hàng, triển khai Production SSL và bàn giao tài liệu vận hành."
                    : "Thực thi kịch bản kiểm thử chức năng/hồi quy, xử lý lỗi phát sinh trên Staging và demo nghiệm thu cùng Phòng Kinh doanh.";
            list.add(MilestoneDraftDto.builder()
                    .title(qaTitle)
                    .description(qaDesc)
                    .dueDate(spEnd)
                    .weightPercent(30)
                    .build());
        }

        ensureAtLeastThreeMilestones(list, sprintIndex + 1, sprintTopic, spStart, spEnd);
        // Đưa mốc Nghiệm thu / Go-live (nếu có) về cuối Sprint và rải đều hạn chót đến
        // đúng ngày kết thúc Sprint
        int finalIdx = -1;
        for (int k = 0; k < list.size(); k++) {
            String tl = list.get(k).getTitle().toLowerCase(Locale.ROOT);
            if (tl.contains("nghiệm thu") || tl.contains("go-live") || tl.contains("deploy production")) {
                finalIdx = k;
            }
        }
        if (finalIdx >= 0 && finalIdx < list.size() - 1) {
            MilestoneDraftDto finalMs = list.remove(finalIdx);
            list.add(finalMs);
        }
        int mCount = list.size();
        for (int k = 0; k < mCount; k++) {
            LocalDate due = (k == mCount - 1)
                    ? spEnd
                    : spStart.plusDays(Math.max(1, Math.round((double) span * (k + 1) / mCount)));
            if (due.isAfter(spEnd))
                due = spEnd;
            list.get(k).setDueDate(due);
        }
        normalizeWeightsTo100(list);
        return list;
    }

    private void ensureAtLeastThreeMilestones(
            List<MilestoneDraftDto> list, int sprintNumber, String sprintTopic,
            LocalDate spStart, LocalDate spEnd) {
        long span = Math.max(3, ChronoUnit.DAYS.between(spStart, spEnd));
        LocalDate d1 = spStart.plusDays(Math.max(1, Math.round(span * 0.33)));
        LocalDate d2 = spStart.plusDays(Math.max(2, Math.round(span * 0.68)));
        if (d1.isAfter(spEnd))
            d1 = spEnd;
        if (d2.isAfter(spEnd))
            d2 = spEnd;

        String cleanTopic = truncate(sprintTopic.replaceFirst("^Sprint\\s*\\d+\\s*[:\\-]?\\s*", "").trim(), 90);
        if (list.isEmpty()) {
            list.add(MilestoneDraftDto.builder()
                    .title("Phân tích thiết kế kỹ thuật & API/DB cho " + cleanTopic)
                    .description("Chốt thiết kế chi tiết, cấu trúc cơ sở dữ liệu và API contract trước khi phát triển.")
                    .dueDate(d1)
                    .weightPercent(30)
                    .build());
        }
        if (list.size() == 1) {
            list.add(MilestoneDraftDto.builder()
                    .title("Phát triển Backend & Frontend cho " + cleanTopic)
                    .description("Hoàn thiện mã nguồn nghiệp vụ, tích hợp giao diện responsive và viết unit test.")
                    .dueDate(d2)
                    .weightPercent(40)
                    .build());
        }
        if (list.size() == 2) {
            boolean lastIsQa = list.get(1).getTitle().toLowerCase(Locale.ROOT).contains("kiểm thử")
                    || list.get(1).getTitle().toLowerCase(Locale.ROOT).contains("nghiệm thu");
            MilestoneDraftDto mid = MilestoneDraftDto.builder()
                    .title(lastIsQa
                            ? ("Tích hợp API, Rà soát chất lượng mã nguồn & Tài liệu Sprint " + sprintNumber)
                            : ("Kiểm thử tích hợp QA & Bàn giao nghiệm thu Sprint " + sprintNumber))
                    .description(lastIsQa
                            ? "Kết nối đồng bộ Frontend – Backend, review code, kiểm tra bảo mật/hiệu năng và triển khai lên môi trường Staging."
                            : "Chạy bộ kiểm thử tích hợp, khắc phục lỗi và bàn giao demo Sprint " + sprintNumber
                                    + " sang Phòng Kinh doanh.")
                    .dueDate(lastIsQa ? d2 : spEnd)
                    .weightPercent(30)
                    .build();
            if (lastIsQa) {
                list.add(1, mid);
            } else {
                list.add(mid);
            }
        }
        normalizeWeightsTo100(list);
    }

    private List<ParsedDocSprint> extractExplicitDocSprints(String documentsContext, String milestonesText) {
        List<ParsedDocSprint> out = new ArrayList<>();
        if (documentsContext != null && !documentsContext.isBlank()) {
            for (String rawLine : documentsContext.split("\\r?\\n")) {
                String line = rawLine.trim();
                if (isNoiseDocLine(line))
                    continue;
                if (line.matches("(?i)^Sprint\\s*\\d+.*\\|.*")) {
                    String[] cols = line.split("\\|");
                    if (cols.length >= 2) {
                        String focus = cols[1].trim();
                        List<String> delivs = new ArrayList<>();
                        if (cols.length >= 3) {
                            for (String part : cols[2].split(";")) {
                                String cleaned = part.replaceFirst("(?i)^M\\d+\\s*[:\\-]\\s*", "").trim();
                                if (cleaned.length() >= 8)
                                    delivs.add(cleaned);
                            }
                        }
                        if (delivs.isEmpty() && focus.length() >= 8) {
                            for (String part : focus.split("[,;]")) {
                                String cleaned = part.trim();
                                if (cleaned.length() >= 8)
                                    delivs.add(cleaned);
                            }
                        }
                        out.add(new ParsedDocSprint(focus, delivs));
                    }
                }
            }
        }
        if (out.isEmpty() && milestonesText != null && !milestonesText.isBlank()) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(?i)Sprint\\s*(\\d+)\\s*[:\\-]?\\s*([^;\\.]+)")
                    .matcher(milestonesText);
            while (m.find()) {
                String content = m.group(2).trim();
                if (content.length() < 10 || content.toLowerCase(Locale.ROOT).startsWith("tuần"))
                    continue;
                List<String> delivs = new ArrayList<>();
                for (String p : content.split(",|\\bvà\\b")) {
                    String c = p.trim();
                    if (c.length() >= 6)
                        delivs.add(c);
                }
                out.add(new ParsedDocSprint(content, delivs));
            }
        }
        return out;
    }

    private List<ParsedModule> extractStructuredModules(String documentsContext, String scope) {
        List<ParsedModule> out = new ArrayList<>();
        if (documentsContext != null && !documentsContext.isBlank()) {
            for (String rawLine : documentsContext.split("\\r?\\n")) {
                String line = rawLine.trim();
                if (isNoiseDocLine(line))
                    continue;
                if (line.matches("^0?\\d{1,2}\\s*\\|.+\\|.+")) {
                    String[] cols = line.split("\\|");
                    if (cols.length >= 3) {
                        String name = cols[1].trim();
                        String desc = cols[2].trim();
                        String acc = cols.length >= 4 ? cols[3].trim() : "";
                        if (name.length() >= 4 && !name.equalsIgnoreCase("Phân hệ nghiệp vụ")) {
                            out.add(new ParsedModule(name, desc, acc));
                        }
                    }
                }
            }
        }
        return out;
    }

    private List<String> extractNfrHighlights(String documentsContext) {
        List<String> out = new ArrayList<>();
        if (documentsContext == null || documentsContext.isBlank())
            return out;
        for (String rawLine : documentsContext.split("\\r?\\n")) {
            String line = rawLine.trim().replaceFirst("^[\\-•*]\\s*", "");
            if (isNoiseDocLine(line))
                continue;
            if (line.matches("(?i)^(Hiệu năng|Bảo mật|SEO|An toàn|Khả năng mở rộng)[^:]{0,25}:.*")) {
                out.add(line);
            }
        }
        return out;
    }

    private List<String> extractQaGoLiveHighlights(String documentsContext) {
        List<String> out = new ArrayList<>();
        if (documentsContext == null || documentsContext.isBlank())
            return out;
        for (String rawLine : documentsContext.split("\\r?\\n")) {
            String line = rawLine.trim().replaceFirst("^[\\-•*]\\s*", "");
            if (isNoiseDocLine(line))
                continue;
            if (line.matches("(?i)^(Kiểm thử|Nghiệm thu|Triển khai Production|Đào tạo|Go-live|Bàn giao)[^:]{0,35}:.*")) {
                out.add(line);
            }
        }
        return out;
    }

    private List<ParsedModule> extractTechnicalApiModules(String documentsContext) {
        List<ParsedModule> out = new ArrayList<>();
        if (documentsContext == null || documentsContext.isBlank())
            return out;
        for (String rawLine : documentsContext.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (isNoiseDocLine(line) || line.matches("^0?\\d{1,2}\\s*\\|.*"))
                continue;
            String[] cols = line.split("\\|");
            if (cols.length >= 3) {
                String modName = cols[0].trim();
                String tables = cols[1].trim();
                String endpoints = cols[2].trim();
                if ((endpoints.contains("/api/") || endpoints.contains("GET ") || endpoints.contains("POST "))
                        && modName.length() >= 3 && !modName.equalsIgnoreCase("Module kỹ thuật")) {
                    out.add(new ParsedModule(modName, "CSDL: " + tables + " · API: " + endpoints, ""));
                }
            }
        }
        return out;
    }

    /**
     * Suy luận lộ trình Agile Scrum theo phụ thuộc kỹ thuật thực tế khi SRS KHÔNG có bảng Sprint sẵn:
     * Wave 1: Hạ tầng, UI/UX & Xác thực/Phân quyền (SSO/RBAC)
     * Wave 2: Các phân hệ nghiệp vụ cốt lõi (CMS, Sản phẩm, Lead, CRUD...)
     * Wave 3: Dashboard Báo cáo, Tối ưu Hiệu năng (Cache), SEO kỹ thuật & Bảo mật OWASP
     * Wave 4: Kiểm thử QA Automation (Unit/E2E), Nghiệm thu UAT, Đào tạo & Go-live Production
     */
    private List<ParsedDocSprint> synthesizeDependencyDrivenSprints(
            List<ParsedModule> brdModules, List<ParsedModule> apiModules,
            List<String> nfrItems, List<String> qaGoLiveItems, int targetSprintCount) {
        List<String> wave1 = new ArrayList<>();
        List<String> wave2 = new ArrayList<>();
        List<String> wave3 = new ArrayList<>();
        List<String> wave4 = new ArrayList<>();

        for (ParsedModule m : brdModules) {
            String l = (m.name() + " " + m.description()).toLowerCase(Locale.ROOT);
            if (l.contains("sso") || l.contains("oauth") || l.contains("phân quyền") || l.contains("đăng nhập")
                    || l.contains("ui/ux") || l.contains("cổng thông tin") || l.contains("nhận diện")) {
                wave1.add("Phát triển phân hệ " + m.name());
            } else if (l.contains("dashboard") || l.contains("báo cáo") || l.contains("thống kê")) {
                wave3.add("Xây dựng phân hệ " + m.name());
            } else {
                wave2.add("Phát triển phân hệ " + m.name());
            }
        }
        for (ParsedModule api : apiModules) {
            String l = (api.name() + " " + api.description()).toLowerCase(Locale.ROOT);
            if (l.contains("auth") || l.contains("sso")) {
                if (wave1.size() < 3) wave1.add("Thiết kế CSDL & API " + api.name() + " (" + truncate(api.description(), 75) + ")");
            } else if (l.contains("báo cáo") || l.contains("analytics")) {
                if (wave3.size() < 3) wave3.add("Hoàn thiện CSDL & API " + api.name());
            } else {
                if (wave2.size() < 3) wave2.add("Hoàn thiện CSDL & API " + api.name());
            }
        }
        for (String nfr : nfrItems) {
            wave3.add("Tối ưu " + extractShortTopic(nfr) + " theo chuẩn SRS");
        }
        for (String qa : qaGoLiveItems) {
            wave4.add(extractShortTopic(qa) + ": " + truncate(qa.substring(Math.min(qa.length(), qa.indexOf(':') + 1)).trim(), 90));
        }

        if (wave1.isEmpty()) wave1.add("Khởi tạo hạ tầng, thiết kế kiến trúc CSDL & khung giao diện UI/UX");
        if (wave2.isEmpty()) wave2.add("Phát triển các phân hệ nghiệp vụ chính & tích hợp API/Frontend");
        if (wave3.isEmpty()) wave3.add("Hoàn thiện Dashboard báo cáo, tối ưu hiệu năng & bảo mật hệ thống");
        if (wave4.isEmpty()) {
            wave4.add("Kiểm thử tự động QA (Unit/E2E) & khắc phục lỗi hồi quy trên Staging");
            wave4.add("Nghiệm thu UAT cùng khách hàng & đào tạo vận hành");
            wave4.add("Triển khai Production (SSL/Backup) & bàn giao đóng dự án");
        }

        List<ParsedDocSprint> waves = new ArrayList<>();
        waves.add(new ParsedDocSprint("Khởi tạo Hạ tầng, Thiết kế UI/UX & Xác thực phân quyền (SSO/RBAC)", wave1));
        waves.add(new ParsedDocSprint("Phát triển Nghiệp vụ cốt lõi (CMS, Danh mục & Tương tác khách hàng)", wave2));
        waves.add(new ParsedDocSprint("Báo cáo Quản trị, Tối ưu Hiệu năng, SEO & Bảo mật OWASP", wave3));
        waves.add(new ParsedDocSprint("Kiểm thử QA Automation, Nghiệm thu UAT, Đào tạo & Go-live Production", wave4));

        int desired = Math.max(2, Math.min(4, targetSprintCount));
        if (desired == 2) {
            List<String> firstHalf = new ArrayList<>(wave1);
            firstHalf.addAll(wave2);
            List<String> secondHalf = new ArrayList<>(wave3);
            secondHalf.addAll(wave4);
            return List.of(
                    new ParsedDocSprint("Hạ tầng, UI/UX, Xác thực & Nghiệp vụ cốt lõi", firstHalf),
                    new ParsedDocSprint("Báo cáo, Tối ưu bảo mật/SEO, Kiểm thử UAT & Go-live", secondHalf));
        }
        if (desired == 3) {
            List<String> mid = new ArrayList<>(wave2);
            mid.addAll(wave3);
            return List.of(
                    waves.get(0),
                    new ParsedDocSprint("Nghiệp vụ cốt lõi, Báo cáo Quản trị & Tối ưu SEO/Bảo mật", mid),
                    waves.get(3));
        }
        return waves;
    }

    private boolean isNoiseDocLine(String line) {
        if (line == null || line.length() < 6)
            return true;
        String lower = line.toLowerCase(Locale.ROOT);
        if (line.startsWith("---") || line.endsWith("---") || lower.contains(".docx") || lower.contains(".pdf")
                || lower.contains(".txt"))
            return true;
        if (lower.startsWith("[phụ lục") || lower.startsWith("[tài liệu") || lower.startsWith("phụ lục ")
                || lower.startsWith("tài liệu đặc tả"))
            return true;
        if (lower.startsWith("điều kiện:") || lower.startsWith("triển khai trong ") || lower.startsWith("hạng mục |")
                || lower.startsWith("stt |"))
            return true;
        if (lower.startsWith("tầng hệ thống |") || lower.startsWith("module kỹ thuật |")
                || lower.startsWith("sprint |"))
            return true;
        if (lower.startsWith("số hợp đồng |") || lower.startsWith("khách hàng |")
                || lower.startsWith("đại diện ký kết |") || lower.startsWith("ngày ký"))
            return true;
        return false;
    }

    private String cleanMilestoneTitle(String raw) {
        if (raw == null)
            return "";
        String t = raw.replaceFirst("(?i)^(M\\d+|Bước\\s*\\d+)\\s*[:\\-]\\s*", "")
                .replaceAll("\\s+", " ")
                .replaceAll("[\\.;]+$", "")
                .trim();
        if (t.isEmpty())
            return "";
        return Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    private String extractShortTopic(String nfrLine) {
        int colon = nfrLine.indexOf(':');
        if (colon > 0 && colon < 40) {
            return nfrLine.substring(0, colon).trim();
        }
        return truncate(nfrLine, 50);
    }

    private AiSuggestTasksResponse buildFallbackTasks(
            Long milestoneId, String milestoneTitle, String milestoneDescription,
            String sprintName, LocalDate due, List<MemberCandidate> members,
            Map<Long, MemberCandidate> memberMap) {

        String[][] blueprints = {
                { "Thiết kế giải pháp kỹ thuật & mô hình dữ liệu cho: " + truncate(milestoneTitle, 90),
                        "Chốt API contract, schema DB và tiêu chí nghiệm thu kỹ thuật trước khi code.", "TECH_LEAD",
                        "HIGH", "6" },
                { "Phát triển Backend API & xử lý nghiệp vụ: " + truncate(milestoneTitle, 90),
                        "Cài đặt service, validation, phân quyền và unit test cho nghiệp vụ của mốc.", "BACKEND_DEV",
                        "HIGH", "12" },
                { "Xây dựng giao diện Frontend & tích hợp API: " + truncate(milestoneTitle, 90),
                        "Hoàn thiện UI responsive, kiểm tra form và luồng người dùng end-to-end.", "FRONTEND_DEV",
                        "MEDIUM", "10" },
                { "Viết test case QA, kiểm thử hồi quy & chuẩn bị bản demo UAT",
                        "Kiểm thử chức năng, edge-case và ghi nhận biên bản bàn giao Sprint.", "QA_TESTER", "HIGH",
                        "8" }
        };

        Map<Long, Double> assignedExtraHours = new HashMap<>();
        List<SuggestedTaskDto> result = new ArrayList<>();
        LocalDate baseDue = due != null ? due : LocalDate.now().plusDays(7);

        for (int i = 0; i < blueprints.length; i++) {
            String[] bp = blueprints[i];
            String role = bp[2];
            BigDecimal hours = new BigDecimal(bp[4]);
            Long assigneeId = pickBestMember(role, members, assignedExtraHours);
            MemberCandidate chosen = assigneeId != null ? memberMap.get(assigneeId) : null;
            if (chosen != null) {
                assignedExtraHours.merge(chosen.userId(), hours.doubleValue(), Double::sum);
            }
            LocalDate taskDue = i == 0 ? baseDue.minusDays(Math.min(3, 2))
                    : i < 3 ? baseDue.minusDays(1) : baseDue;
            if (taskDue.isBefore(LocalDate.now()))
                taskDue = baseDue;

            String reason = chosen == null
                    ? "Dự án chưa có thành viên được gán — Tech Lead tự chọn người phụ trách."
                    : String.format("Khớp vai trò %s%s · tải dự án %d%% · %.0fh task tồn.",
                            chosen.projectRole(),
                            chosen.skills().isEmpty() ? ""
                                    : (" (kỹ năng: "
                                            + String.join(", ",
                                                    chosen.skills().subList(0, Math.min(2, chosen.skills().size())))
                                            + ")"),
                            chosen.allocationPercent(),
                            chosen.openTaskHours());

            result.add(SuggestedTaskDto.builder()
                    .title(truncate(bp[0], 190))
                    .description(bp[1] + (milestoneDescription != null && !milestoneDescription.isBlank()
                            ? " Tham chiếu: " + truncate(milestoneDescription, 180)
                            : ""))
                    .requiredRole(role)
                    .priority(bp[3])
                    .estimatedHours(hours)
                    .dueDate(taskDue)
                    .suggestedAssigneeId(chosen != null ? chosen.userId() : null)
                    .suggestedAssigneeName(chosen != null ? chosen.hoTen() : null)
                    .assignmentReason(truncate(reason, 480))
                    .build());
        }

        return AiSuggestTasksResponse.builder()
                .milestoneId(milestoneId)
                .milestoneTitle(milestoneTitle)
                .sprintName(sprintName)
                .generatedByAi(false)
                .aiNote("Đề xuất tự động từ bộ quy tắc cân bằng tải & vai trò thành viên trong dự án (Fallback khi chưa dùng Gemini).")
                .tasks(result)
                .build();
    }

    private List<SuggestedTaskDto> buildMilestoneScopedFallbackTasks(
            String milestoneTitle,
            String milestoneDescription,
            LocalDate due,
            List<MemberCandidate> members,
            Map<Long, MemberCandidate> memberMap,
            Map<Long, Double> runningExtraHours,
            Set<String> globalSeenTitles) {

        String shortMs = truncate(milestoneTitle != null ? milestoneTitle : "Milestone", 80);
        String lower = ((milestoneTitle != null ? milestoneTitle : "") + " "
                + (milestoneDescription != null ? milestoneDescription : "")).toLowerCase(Locale.ROOT);

        List<String[]> blueprints = new ArrayList<>();
        if (lower.contains("csdl") || lower.contains("mysql") || lower.contains("postgres")
                || lower.contains("migration") || lower.contains("flyway") || lower.contains("redis")) {
            blueprints.add(new String[] {
                    "Thiết kế ERD, chuẩn hóa bảng & chỉ mục cho: " + shortMs,
                    "Rà soát quan hệ khóa ngoại, chỉ mục truy vấn và kịch bản rollback migration.", "TECH_LEAD", "HIGH", "6" });
            blueprints.add(new String[] {
                    "Viết script Flyway Migration & cấu hình kết nối DB/Cache: " + shortMs,
                    "Khởi tạo migration version mới, cấu hình connection pool và kiểm tra chạy sạch trên DB trắng.", "BACKEND_DEV", "HIGH", "10" });
            blueprints.add(new String[] {
                    "Kiểm thử toàn vẹn schema, dữ liệu mẫu & hiệu năng truy vấn: " + shortMs,
                    "Xác minh script migration không lỗi, kiểm tra dữ liệu seed và kết nối trên Staging.", "QA_TESTER", "MEDIUM", "6" });
        } else if (lower.contains("sso") || lower.contains("oauth") || lower.contains("oidc")
                || lower.contains("rbac") || lower.contains("xác thực") || lower.contains("đăng nhập")) {
            blueprints.add(new String[] {
                    "Cài đặt API xác thực SSO (OAuth2/OIDC) & ánh xạ RBAC: " + shortMs,
                    "Triển khai luồng login/callback, giải mã token và phân quyền chi tiết theo vai trò.", "BACKEND_DEV", "CRITICAL", "12" });
            blueprints.add(new String[] {
                    "Tích hợp luồng đăng nhập SSO & xử lý phiên trên Frontend: " + shortMs,
                    "Kết nối callback UI, lưu trạng thái phiên an toàn và bảo vệ route theo vai trò.", "FRONTEND_DEV", "HIGH", "8" });
            blueprints.add(new String[] {
                    "Viết Unit Test cho phân hệ xác thực & phân quyền: " + shortMs,
                    "Viết test JUnit/Mockito bao phủ các luồng đăng nhập hợp lệ, hết hạn token và chặn 403.", "BACKEND_DEV", "HIGH", "6" });
            blueprints.add(new String[] {
                    "Kiểm thử API SSO, ma trận phân quyền RBAC & nghiệm thu: " + shortMs,
                    "Kiểm thử độc lập qua Postman/UI toàn bộ kịch bản quyền truy cập và bảo mật phiên.", "QA_TESTER", "HIGH", "6" });
        } else if (lower.contains("ui/ux") || lower.contains("figma") || lower.contains("giao diện")
                || lower.contains("khởi tạo")) {
            blueprints.add(new String[] {
                    "Chốt thiết kế UI/UX responsive & dựng khung Frontend: " + shortMs,
                    "Hoàn thiện layout responsive Desktop/Mobile, bộ component nền và cấu trúc định tuyến.", "FRONTEND_DEV", "HIGH", "10" });
            blueprints.add(new String[] {
                    "Khởi tạo kiến trúc khung dự án Backend & cấu hình chuẩn: " + shortMs,
                    "Dựng cấu trúc phân tầng chuẩn, cấu hình môi trường, logging và xử lý ngoại lệ chung.", "BACKEND_DEV", "HIGH", "10" });
            blueprints.add(new String[] {
                    "Thiết lập môi trường Staging & rà soát kiến trúc nền: " + shortMs,
                    "Chuẩn hóa cấu hình build/deploy và kiểm tra khả năng chạy đồng bộ FE + BE.", "TECH_LEAD", "MEDIUM", "6" });
            blueprints.add(new String[] {
                    "Rà soát giao diện Figma & kiểm thử smoke test dựng khung: " + shortMs,
                    "Kiểm tra hiển thị đa màn hình và xác nhận hệ thống khởi chạy ổn định.", "QA_TESTER", "MEDIUM", "6" });
        } else {
            blueprints.add(new String[] {
                    "Phân tích kỹ thuật & chốt đặc tả chi tiết cho: " + shortMs,
                    "Chốt hợp đồng API, luồng dữ liệu và tiêu chí nghiệm thu kỹ thuật của riêng mốc này.", "TECH_LEAD", "HIGH", "6" });
            blueprints.add(new String[] {
                    "Phát triển Backend API & Unit Test nghiệp vụ: " + shortMs,
                    "Cài đặt service, validation, bảo mật và viết Unit Test cho logic cốt lõi của mốc.", "BACKEND_DEV", "HIGH", "10" });
            blueprints.add(new String[] {
                    "Xây dựng giao diện Frontend & tích hợp API: " + shortMs,
                    "Hoàn thiện UI responsive, kết nối API và xử lý trạng thái tải/lỗi đầu-cuối.", "FRONTEND_DEV", "MEDIUM", "8" });
            blueprints.add(new String[] {
                    "Kiểm thử chức năng, hồi quy & chuẩn bị nghiệm thu: " + shortMs,
                    "Thực thi test case QA độc lập, kiểm tra edge-case và đối chiếu DoD của mốc.", "QA_TESTER", "HIGH", "6" });
        }

        List<SuggestedTaskDto> result = new ArrayList<>();
        LocalDate baseDue = due != null ? due : LocalDate.now().plusDays(7);
        for (int i = 0; i < blueprints.size(); i++) {
            String[] bp = blueprints.get(i);
            String title = truncate(bp[0], 190);
            if (!globalSeenTitles.add(title.toLowerCase(Locale.ROOT))) continue;

            String role = bp[2];
            BigDecimal hours = new BigDecimal(bp[4]);
            Long assigneeId = pickBestMember(role, members, runningExtraHours);
            MemberCandidate chosen = assigneeId != null ? memberMap.get(assigneeId) : null;
            if (chosen != null) {
                runningExtraHours.merge(chosen.userId(), hours.doubleValue(), Double::sum);
            }
            LocalDate taskDue = i == 0 ? baseDue.minusDays(2)
                    : i < blueprints.size() - 1 ? baseDue.minusDays(1) : baseDue;
            if (taskDue.isBefore(LocalDate.now())) taskDue = baseDue;

            String reason = buildPersuasiveAssignmentReason("", chosen, role, title);
            result.add(SuggestedTaskDto.builder()
                    .title(title)
                    .description(bp[1] + (milestoneDescription != null && !milestoneDescription.isBlank()
                            ? " Tham chiếu mốc: " + truncate(milestoneDescription, 160) : ""))
                    .requiredRole(role)
                    .priority(bp[3])
                    .estimatedHours(hours)
                    .dueDate(taskDue)
                    .suggestedAssigneeId(chosen != null ? chosen.userId() : null)
                    .suggestedAssigneeName(chosen != null ? chosen.hoTen() : null)
                    .assignmentReason(truncate(reason, 480))
                    .build());
        }
        return result;
    }

    private void ensureValidDodDrafts(
            List<SuggestedDodItemDto> items,
            String milestoneTitle,
            String milestoneDescription,
            String techStackText,
            Set<String> seen) {
        String combined = ((milestoneTitle != null ? milestoneTitle : "") + " "
                + (milestoneDescription != null ? milestoneDescription : "") + " "
                + (techStackText != null ? techStackText : "")).toLowerCase(Locale.ROOT);

        List<SuggestedDodItemDto> pool = buildContextAwareDodPool(milestoneTitle, combined);
        for (SuggestedDodItemDto candidate : pool) {
            if (items.size() >= 3) break;
            String key = candidate.getTitle().toLowerCase(Locale.ROOT);
            if (seen.add(key)) {
                items.add(candidate);
            }
        }
        // Đảm bảo tuyệt đối tối thiểu 3 tiêu chí DoD
        int padIdx = 1;
        while (items.size() < 3) {
            String title = "Hoàn tất nghiệm thu tiêu chí kỹ thuật #" + padIdx + " cho " + truncate(milestoneTitle, 90);
            if (seen.add(title.toLowerCase(Locale.ROOT))) {
                items.add(SuggestedDodItemDto.builder()
                        .title(title)
                        .description("Được Tech Lead rà soát mã nguồn (PR Approved), kiểm thử không lỗi blocker và sẵn sàng demo Sprint.")
                        .isRequired(padIdx == 1)
                        .rationale("Đảm bảo mốc đạt tối thiểu 3 tiêu chí kiểm soát chất lượng DoD.")
                        .build());
            }
            padIdx++;
        }
        // Đảm bảo tuyệt đối tối thiểu 1 tiêu chí Bắt buộc (isRequired = true)
        boolean hasRequired = items.stream().anyMatch(i -> Boolean.TRUE.equals(i.getIsRequired()));
        if (!hasRequired && !items.isEmpty()) {
            items.get(0).setIsRequired(true);
        }
    }

    private AiSuggestDodResponse buildFallbackDodItems(
            Long milestoneId,
            String milestoneTitle,
            String milestoneDescription,
            String techStackText,
            String sprintName,
            int docsCount,
            int docsChars,
            List<String> existingDodTitles) {

        Set<String> seen = new HashSet<>();
        if (existingDodTitles != null) {
            existingDodTitles.forEach(t -> seen.add(t.trim().toLowerCase(Locale.ROOT)));
        }
        String combined = ((milestoneTitle != null ? milestoneTitle : "") + " "
                + (milestoneDescription != null ? milestoneDescription : "") + " "
                + (techStackText != null ? techStackText : "")).toLowerCase(Locale.ROOT);

        List<SuggestedDodItemDto> pool = buildContextAwareDodPool(milestoneTitle, combined);
        List<SuggestedDodItemDto> items = new ArrayList<>();
        for (SuggestedDodItemDto candidate : pool) {
            if (items.size() >= 4) break;
            if (seen.add(candidate.getTitle().toLowerCase(Locale.ROOT))) {
                items.add(candidate);
            }
        }
        ensureValidDodDrafts(items, milestoneTitle, milestoneDescription, techStackText, seen);

        return AiSuggestDodResponse.builder()
                .milestoneId(milestoneId)
                .milestoneTitle(milestoneTitle)
                .sprintName(sprintName)
                .generatedByAi(false)
                .analyzedDocumentsCount(docsCount)
                .analyzedDocumentsChars(docsChars)
                .aiNote("Đề xuất Checklist DoD theo ngữ cảnh kỹ thuật của Milestone (Fallback khi chưa gọi được Gemini — tối thiểu 3 DoD, có tiêu chí bắt buộc).")
                .items(items)
                .build();
    }

    private List<SuggestedDodItemDto> buildContextAwareDodPool(String milestoneTitle, String lowerContext) {
        String shortMs = truncate(milestoneTitle != null ? milestoneTitle : "Milestone", 80);
        List<SuggestedDodItemDto> pool = new ArrayList<>();

        if (lowerContext.contains("ui/ux") || lowerContext.contains("figma") || lowerContext.contains("giao diện")
                || lowerContext.contains("khởi tạo")) {
            pool.add(SuggestedDodItemDto.builder()
                    .title("Chốt thiết kế UI/UX responsive (Desktop & Mobile) & dựng khung mã nguồn chạy sạch")
                    .description("Toàn bộ màn hình của " + shortMs + " bám đúng bộ nhận diện, hiển thị chuẩn trên Desktop/Mobile và build production không lỗi.")
                    .isRequired(true)
                    .rationale("Tiêu chí bắt buộc đảm bảo nền tảng giao diện & source code sẵn sàng cho các bước phát triển kế tiếp.")
                    .build());
            pool.add(SuggestedDodItemDto.builder()
                    .title("Mã nguồn pass lint/build và được Tech Lead review PR trên nhánh chính")
                    .description("Không còn lỗi console/TypeScript/ESLint nghiêm trọng, cấu trúc thư mục và quy ước đặt tên đúng chuẩn dự án.")
                    .isRequired(true)
                    .rationale("Hard Gate ngăn nợ kỹ thuật ngay từ giai đoạn dựng khung.")
                    .build());
        }
        if (lowerContext.contains("csdl") || lowerContext.contains("mysql") || lowerContext.contains("postgres")
                || lowerContext.contains("migration") || lowerContext.contains("flyway") || lowerContext.contains("schema")) {
            pool.add(SuggestedDodItemDto.builder()
                    .title("Script Migration CSDL (Flyway) chạy sạch từ đầu và không lỗi khóa ngoại/index")
                    .description("Áp dụng thành công trên DB trắng và DB Staging, đầy đủ khóa chính, ràng buộc toàn vẹn và chỉ mục cho các truy vấn chính.")
                    .isRequired(true)
                    .rationale("Hard Gate bắt buộc để tránh lỗi triển khai CSDL giữa các môi trường.")
                    .build());
            pool.add(SuggestedDodItemDto.builder()
                    .title("Xác minh kết nối & cấu hình tầng dữ liệu/cache hoạt động ổn định trên Staging")
                    .description("Kiểm tra kết nối CSDL/Redis (nếu có), seed dữ liệu mẫu kiểm thử và không rò rỉ thông tin nhạy cảm trong cấu hình.")
                    .isRequired(true)
                    .rationale("Đảm bảo hạ tầng dữ liệu ổn định trước khi viết nghiệp vụ.")
                    .build());
        }
        if (lowerContext.contains("sso") || lowerContext.contains("oauth") || lowerContext.contains("oidc")
                || lowerContext.contains("rbac") || lowerContext.contains("đăng nhập") || lowerContext.contains("xác thực")) {
            pool.add(SuggestedDodItemDto.builder()
                    .title("Luồng xác thực SSO (OAuth2/OIDC) & phân quyền RBAC hoạt động đúng trên mọi vai trò")
                    .description("Đăng nhập 1 chạm thành công, token được xác thực an toàn và kiểm tra chặn truy cập trái phép (401/403) cho từng nhóm quyền.")
                    .isRequired(true)
                    .rationale("Hard Gate bảo mật cốt lõi của phân hệ xác thực.")
                    .build());
            pool.add(SuggestedDodItemDto.builder()
                    .title("Hoàn tất kiểm thử tích hợp API xác thực & xử lý phiên hết hạn không lỗi")
                    .description("Pass 100% test case tích hợp cho login, callback, đăng xuất và làm mới phiên; không lưu lộ secret ở phía client.")
                    .isRequired(true)
                    .rationale("Ngăn ngừa lỗ hổng bảo mật và lỗi gián đoạn phiên người dùng.")
                    .build());
        }
        if (lowerContext.contains("cms") || lowerContext.contains("api") || lowerContext.contains("sản phẩm")
                || lowerContext.contains("lead") || lowerContext.contains("dashboard") || lowerContext.contains("báo cáo")) {
            pool.add(SuggestedDodItemDto.builder()
                    .title("Hoàn tất 100% chức năng & API nghiệp vụ của mốc: " + shortMs)
                    .description("Đầy đủ luồng CRUD/nghiệp vụ, kiểm tra dữ liệu đầu vào (validation) và đồng bộ chính xác với giao diện người dùng.")
                    .isRequired(true)
                    .rationale("Hard Gate xác nhận đúng phạm vi nghiệp vụ đã cam kết trong BRD/SRS.")
                    .build());
        }
        if (lowerContext.contains("seo") || lowerContext.contains("redis") || lowerContext.contains("hiệu năng")
                || lowerContext.contains("bảo mật") || lowerContext.contains("owasp")) {
            pool.add(SuggestedDodItemDto.builder()
                    .title("Đạt chỉ tiêu hiệu năng, bảo mật OWASP & SEO kỹ thuật theo đặc tả SRS")
                    .description("Kiểm chứng tốc độ phản hồi API/cache, lọc XSS/rate-limit và kiểm tra sitemap/meta/structured data (nếu có).")
                    .isRequired(true)
                    .rationale("Hard Gate bảo đảm tiêu chuẩn phi chức năng (NFR) trước khi bàn giao.")
                    .build());
        }
        if (lowerContext.contains("uat") || lowerContext.contains("playwright") || lowerContext.contains("e2e")
                || lowerContext.contains("go-live") || lowerContext.contains("nghiệm thu") || lowerContext.contains("triển khai")) {
            pool.add(SuggestedDodItemDto.builder()
                    .title("Pass 100% kịch bản kiểm thử QA/E2E & không còn lỗi mức Blocker/Critical")
                    .description("Hoàn tất chạy bộ test tự động/hồi quy trên Staging, xử lý toàn bộ lỗi nghiêm trọng và lưu lại biên bản kết quả test.")
                    .isRequired(true)
                    .rationale("Hard Gate bắt buộc trước khi gửi Phòng Kinh doanh & khách hàng nghiệm thu.")
                    .build());
        }

        // Các tiêu chí bổ trợ chuẩn Agile Scrum (gồm cả Bắt buộc và Khuyến nghị)
        pool.add(SuggestedDodItemDto.builder()
                .title("Hoàn thiện đúng phạm vi nghiệp vụ & pass kiểm thử chức năng cho " + shortMs)
                .description("Tất cả luồng chính và trường hợp biên (edge-case) của mốc chạy đúng trên môi trường Staging, không phát sinh lỗi hồi quy.")
                .isRequired(true)
                .rationale("Tiêu chí bắt buộc xác nhận tính đúng đắn của sản phẩm trước khi chốt mốc.")
                .build());
        pool.add(SuggestedDodItemDto.builder()
                .title("Code Review đạt chuẩn (PR Approved) & pass bộ Unit/Integration Test liên quan")
                .description("Mã nguồn được Tech Lead rà soát, không có cảnh báo bảo mật/nợ kỹ thuật nghiêm trọng và toàn bộ test tự động đều xanh.")
                .isRequired(true)
                .rationale("Tiêu chí Quality Gate đảm bảo chất lượng mã nguồn bền vững.")
                .build());
        pool.add(SuggestedDodItemDto.builder()
                .title("Triển khai thành công bản dựng mới lên môi trường Staging sẵn sàng Demo Sprint")
                .description("Hệ thống chạy ổn định sau khi deploy, không lỗi log server và có dữ liệu minh họa phục vụ buổi nghiệm thu.")
                .isRequired(false)
                .rationale("Khuyến nghị giúp buổi bàn giao sang Phòng Kinh doanh diễn ra suôn sẻ.")
                .build());
        pool.add(SuggestedDodItemDto.builder()
                .title("Cập nhật tài liệu kỹ thuật (API spec, biến môi trường, hướng dẫn vận hành)")
                .description("Ghi chú đầy đủ các thay đổi về API, cấu hình môi trường hoặc hướng dẫn sử dụng phát sinh trong phạm vi mốc.")
                .isRequired(false)
                .rationale("Khuyến nghị hỗ trợ bàn giao vận hành và bảo trì về sau.")
                .build());

        return pool;
    }

    private Long pickBestMember(String desiredRole, List<MemberCandidate> members, Map<Long, Double> extraHours) {
        if (members == null || members.isEmpty())
            return null;
        return members.stream()
                .min(Comparator.comparingDouble(m -> {
                    double rolePenalty = desiredRole.equals(m.projectRole()) ? 0.0
                            : ("FULLSTACK_DEV".equals(m.projectRole())
                                    && (desiredRole.equals("BACKEND_DEV") || desiredRole.equals("FRONTEND_DEV"))) ? 3.0
                                            : ("TECH_LEAD".equals(m.projectRole()) && desiredRole.equals("BACKEND_DEV"))
                                                    ? 4.0
                                                    : 15.0;
                    double loadScore = m.openTaskHours() + extraHours.getOrDefault(m.userId(), 0.0);
                    return rolePenalty * 10.0 + loadScore;
                }))
                .map(MemberCandidate::userId)
                .orElse(null);
    }

    private List<MilestoneDraftDto> parseMilestonesArray(JsonNode arr, LocalDate spStart, LocalDate spEnd) {
        List<MilestoneDraftDto> list = new ArrayList<>();
        if (arr == null || !arr.isArray())
            return list;
        for (JsonNode m : arr) {
            String title = m.path("title").asText("").trim();
            if (title.isEmpty())
                continue;
            LocalDate due = parseDateOrDefault(m.path("dueDate").asText(""), spEnd);
            if (due.isBefore(spStart))
                due = spStart;
            if (due.isAfter(spEnd))
                due = spEnd;
            int w = Math.max(5, Math.min(100, m.path("weightPercent").asInt(50)));
            list.add(MilestoneDraftDto.builder()
                    .title(truncate(title, 190))
                    .description(truncate(m.path("description").asText(""), 1000))
                    .dueDate(due)
                    .weightPercent(w)
                    .build());
        }
        normalizeWeightsTo100(list);
        return list;
    }

    private void normalizeWeightsTo100(List<MilestoneDraftDto> list) {
        if (list.isEmpty())
            return;
        int sum = list.stream().mapToInt(m -> m.getWeightPercent() != null ? m.getWeightPercent() : 0).sum();
        if (sum == 100)
            return;
        if (sum <= 0) {
            int base = 100 / list.size();
            int rem = 100 - base * list.size();
            for (int i = 0; i < list.size(); i++) {
                list.get(i).setWeightPercent(base + (i == 0 ? rem : 0));
            }
            return;
        }
        int running = 0;
        for (int i = 0; i < list.size(); i++) {
            if (i == list.size() - 1) {
                list.get(i).setWeightPercent(Math.max(1, 100 - running));
            } else {
                int scaled = Math.max(1, (int) Math.round(list.get(i).getWeightPercent() * 100.0 / sum));
                if (running + scaled >= 100)
                    scaled = Math.max(1, 99 - running);
                list.get(i).setWeightPercent(scaled);
                running += scaled;
            }
        }
    }

    private JsonNode parseCleanJson(String rawText) {
        if (rawText == null || rawText.isBlank())
            return null;
        try {
            String cleaned = rawText.trim();
            if (cleaned.startsWith("```")) {
                cleaned = cleaned.replaceAll("^```(?:json)?\\s*", "").replaceAll("\\s*```$", "").trim();
            }
            int first = cleaned.indexOf('{');
            int last = cleaned.lastIndexOf('}');
            if (first >= 0 && last > first) {
                cleaned = cleaned.substring(first, last + 1);
            }
            return objectMapper.readTree(cleaned);
        } catch (Exception e) {
            return null;
        }
    }

    private List<String> splitMeaningfulLines(String milestonesText, String scope) {
        List<String> out = new ArrayList<>();
        String combined = (milestonesText != null ? milestonesText : "") + "\n" + (scope != null ? scope : "");
        for (String part : combined.split("[\\r\\n\\.]+")) {
            String t = part.replaceAll("^[\\-•*\\d\\.)\\s]+", "").trim();
            if (t.length() >= 8)
                out.add(t);
        }
        return out;
    }

    private List<String> inferTechStack(String fullText) {
        String s = fullText != null ? fullText.toLowerCase(Locale.ROOT) : "";
        LinkedHashSet<String> stack = new LinkedHashSet<>();

        // Backend languages & frameworks
        boolean hasSpring = s.contains("spring boot") || s.contains("spring security") || s.contains("spring data");
        boolean hasJava = java.util.regex.Pattern.compile("\\bjava(\\s*\\d+)?\\b").matcher(s).find();
        if (hasSpring && hasJava) {
            stack.add("Java");
            stack.add("Spring Boot");
        } else if (hasSpring) {
            stack.add("Java Spring Boot");
        } else if (hasJava) {
            stack.add("Java");
        }
        if (s.contains("node.js") || s.contains("nodejs") || s.contains("nestjs") || s.contains("express"))
            stack.add("Node.js");
        if (java.util.regex.Pattern.compile("\\bpython\\b").matcher(s).find() || s.contains("django")
                || s.contains("fastapi"))
            stack.add("Python");
        if (s.contains(".net") || s.contains("asp.net") || s.contains("c#"))
            stack.add(".NET / C#");
        if (s.contains("golang") || java.util.regex.Pattern.compile("\\bgo\\s+1\\.\\d").matcher(s).find())
            stack.add("Go");

        // Frontend & Mobile (chỉ nhận diện Mobile khi nêu rõ nền tảng app di động,
        // không nhầm từ "Desktop & Mobile" responsive!)
        if (s.contains("next.js") || s.contains("nextjs"))
            stack.add("Next.js");
        if (s.contains("react native"))
            stack.add("React Native");
        else if (java.util.regex.Pattern.compile("\\breact(\\s*\\d+)?\\b").matcher(s).find())
            stack.add("React");
        if (s.contains("vue.js") || s.contains("vuejs")
                || java.util.regex.Pattern.compile("\\bvue\\s*3\\b").matcher(s).find())
            stack.add("Vue.js");
        if (s.contains("angular"))
            stack.add("Angular");
        if (s.contains("flutter"))
            stack.add("Flutter");
        if (s.contains("tailwind"))
            stack.add("Tailwind CSS");

        // Database, Cache, Auth, DevOps
        if (s.contains("mysql"))
            stack.add("MySQL");
        if (s.contains("postgresql") || s.contains("postgres"))
            stack.add("PostgreSQL");
        if (s.contains("mongodb"))
            stack.add("MongoDB");
        if (s.contains("redis"))
            stack.add("Redis");
        if (s.contains("oauth2") || s.contains("oidc")
                || java.util.regex.Pattern.compile("\\bsso\\b").matcher(s).find())
            stack.add("OAuth2 / OIDC (SSO)");
        if (s.contains("docker") || s.contains("nginx"))
            stack.add(s.contains("docker") && s.contains("nginx") ? "Docker / Nginx"
                    : (s.contains("docker") ? "Docker" : "Nginx"));
        if (s.contains("playwright") || s.contains("cypress"))
            stack.add(s.contains("playwright") ? "Playwright" : "Cypress");

        if (stack.isEmpty()) {
            stack.add("Java");
            stack.add("Spring Boot");
            stack.add("React");
            stack.add("MySQL");
        }
        return new ArrayList<>(stack);
    }

    private String buildProjectCode(String contractNumber, Long contractId) {
        if (contractNumber != null && !contractNumber.isBlank()) {
            String clean = contractNumber.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9-]", "");
            clean = clean.replaceFirst("^DEMO-KD-", "");
            if (!clean.isBlank()) {
                return truncate("PRJ-" + clean, 45);
            }
        }
        return "PRJ-HD-" + (contractId != null ? contractId : System.currentTimeMillis() % 10000);
    }

    public static String buildPersuasiveAssignmentReason(
            String rawReason,
            MemberCandidate chosen,
            String requiredRole,
            String taskTitle) {
        if (chosen == null) {
            return "Chưa có thành viên phù hợp — Tech Lead tự chọn người phụ trách.";
        }
        String cleanRaw = rawReason != null ? rawReason.trim().replaceAll("(?i)(\\d+(?:[\\.,]\\d+)?h)\\s+đang mở", "$1 task tồn") : "";
        String lowerRaw = cleanRaw.toLowerCase(Locale.ROOT);
        String name = chosen.hoTen() != null ? chosen.hoTen().trim() : "Kỹ sư";
        String lowerName = name.toLowerCase(Locale.ROOT);
        String[] nameTokens = lowerName.split("\\s+");
        String lastTwoTokens = nameTokens.length >= 2
                ? (nameTokens[nameTokens.length - 2] + " " + nameTokens[nameTokens.length - 1])
                : lowerName;

        String roleLabel = friendlyRoleLabel(chosen.projectRole());
        String skillsSnippet = (chosen.skills() != null && !chosen.skills().isEmpty())
                ? " · kỹ năng: " + String.join(", ", chosen.skills().subList(0, Math.min(3, chosen.skills().size())))
                : "";
        String loadSnippet = String.format("tải %d%%, %.0fh task tồn", chosen.allocationPercent(), chosen.openTaskHours());

        boolean isUnitTest = taskTitle != null && (taskTitle.toLowerCase(Locale.ROOT).contains("unit test")
                || taskTitle.toLowerCase(Locale.ROOT).contains("junit")
                || taskTitle.toLowerCase(Locale.ROOT).contains("jest")
                || taskTitle.toLowerCase(Locale.ROOT).contains("vitest"));
        boolean isDevRole = "BACKEND_DEV".equals(chosen.projectRole())
                || "FRONTEND_DEV".equals(chosen.projectRole())
                || "FULLSTACK_DEV".equals(chosen.projectRole());

        boolean mentionsName = !lowerRaw.isEmpty()
                && (lowerRaw.contains(lowerName)
                        || (nameTokens.length >= 2 && lowerRaw.contains(lastTwoTokens)));
        boolean mentionsMetrics = lowerRaw.contains("%") || lowerRaw.contains("tải") || lowerRaw.contains("task tồn");

        if (mentionsName && mentionsMetrics) {
            return cleanRaw;
        }
        if (mentionsName) {
            String trimmed = cleanRaw.endsWith(".") ? cleanRaw.substring(0, cleanRaw.length() - 1) : cleanRaw;
            return String.format("%s (%s · %s%s).", trimmed, roleLabel, loadSnippet, skillsSnippet);
        }

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("Chọn %s (%s · %s%s)", name, roleLabel, loadSnippet, skillsSnippet));
        if (isUnitTest && isDevRole) {
            sb.append(": theo chuẩn kiểm thử phần mềm, Developer trực tiếp viết Unit Test cho module mình phát triển");
            if (!cleanRaw.isEmpty()) {
                sb.append(" — ").append(Character.toLowerCase(cleanRaw.charAt(0))).append(cleanRaw.substring(1));
            } else {
                sb.append(".");
            }
        } else if (!cleanRaw.isEmpty()) {
            sb.append(": phù hợp vai trò ").append(friendlyRoleLabel(requiredRole))
                    .append(" để ").append(Character.toLowerCase(cleanRaw.charAt(0))).append(cleanRaw.substring(1));
        } else {
            sb.append(": khớp nhất về vai trò, kỹ năng và quỹ tải hiện tại của dự án.");
        }
        return sb.toString();
    }

    private static String friendlyRoleLabel(String role) {
        if (role == null) return "Kỹ sư";
        return switch (role.trim().toUpperCase(Locale.ROOT)) {
            case "TECH_LEAD" -> "Tech Lead";
            case "BACKEND_DEV" -> "Backend Dev";
            case "FRONTEND_DEV" -> "Frontend Dev";
            case "FULLSTACK_DEV" -> "Fullstack Dev";
            case "MOBILE_DEV" -> "Mobile Dev";
            case "QA_TESTER" -> "QA / Tester";
            case "DEVOPS" -> "DevOps";
            case "UI_UX_DESIGNER" -> "UI/UX Designer";
            default -> role;
        };
    }

    private String normalizeRole(String r) {
        if (r == null)
            return "BACKEND_DEV";
        String up = r.trim().toUpperCase(Locale.ROOT);
        return Set
                .of("TECH_LEAD", "BACKEND_DEV", "FRONTEND_DEV", "FULLSTACK_DEV", "MOBILE_DEV", "QA_TESTER", "DEVOPS",
                        "UI_UX_DESIGNER")
                .contains(up) ? up : "BACKEND_DEV";
    }

    private String normalizePriority(String p) {
        if (p == null)
            return "MEDIUM";
        String up = p.trim().toUpperCase(Locale.ROOT);
        return Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL").contains(up) ? up : "MEDIUM";
    }

    private LocalDate parseDateOrDefault(String text, LocalDate fallback) {
        try {
            if (text != null && text.trim().matches("\\d{4}-\\d{2}-\\d{2}")) {
                return LocalDate.parse(text.trim());
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    private static String safe(String v) {
        return v == null || v.isBlank() ? "Không có" : v.trim();
    }

    private static String nonBlank(String v, String fallback) {
        return (v != null && !v.isBlank()) ? v.trim() : fallback;
    }

    private static String truncate(String s, int max) {
        if (s == null)
            return "";
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max - 1) + "…";
    }
}
