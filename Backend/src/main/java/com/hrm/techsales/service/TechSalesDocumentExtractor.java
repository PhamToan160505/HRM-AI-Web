package com.hrm.techsales.service;

import com.hrm.exception.AppException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.*;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * Tiện ích trích xuất văn bản sạch từ tài liệu Phạm vi / BRD / SRS (.pdf, .docx, .txt, .md)
 * phục vụ AI #1 chia Sprint & Milestones. Không lưu trữ ra ổ đĩa ngoài và giới hạn dung lượng an toàn.
 */
public final class TechSalesDocumentExtractor {

    public static final long MAX_FILE_BYTES = 5L * 1024L * 1024L; // 5MB (khớp spring.servlet.multipart.max-file-size)
    public static final int MAX_STORED_CHARS = 30_000;
    private static final Set<String> ALLOWED_EXTS = Set.of("pdf", "docx", "txt", "md");

    private TechSalesDocumentExtractor() {}

    public record ExtractionResult(String fileName, String extension, String extractedText, int charCount, boolean scannedPdf) {}

    public static ExtractionResult extract(String originalFileName, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw AppException.badRequest("Tệp tài liệu trống, vui lòng chọn tệp hợp lệ.");
        }
        if (bytes.length > MAX_FILE_BYTES) {
            throw AppException.badRequest("Dung lượng mỗi tệp tài liệu không được vượt quá 5 MB.");
        }
        String cleanName = sanitizeFileName(originalFileName);
        String ext = getExtension(cleanName);
        if (!ALLOWED_EXTS.contains(ext)) {
            throw AppException.badRequest("Chỉ hỗ trợ các định dạng tài liệu: .pdf, .docx, .txt, .md.");
        }

        try {
            return switch (ext) {
                case "pdf" -> extractPdf(cleanName, bytes);
                case "docx" -> extractDocx(cleanName, bytes);
                default -> extractPlainText(cleanName, ext, bytes);
            };
        } catch (AppException e) {
            throw e;
        } catch (Exception e) {
            throw AppException.badRequest("Không thể đọc nội dung tệp '" + cleanName + "'. Vui lòng kiểm tra tệp không bị hỏng hoặc đặt mật khẩu.");
        }
    }

    private static ExtractionResult extractPdf(String fileName, byte[] bytes) throws Exception {
        try (PDDocument doc = PDDocument.load(new ByteArrayInputStream(bytes))) {
            if (doc.isEncrypted()) {
                throw AppException.badRequest("Tệp PDF '" + fileName + "' đang bị mã hóa mật khẩu, không thể trích xuất nội dung.");
            }
            int pages = doc.getNumberOfPages();
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String raw = stripper.getText(doc);
            String cleaned = normalizeText(raw);
            boolean scanned = pages > 0 && cleaned.length() < 30;
            return new ExtractionResult(fileName, "pdf", cleaned, cleaned.length(), scanned);
        }
    }

    private static ExtractionResult extractDocx(String fileName, byte[] bytes) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            for (IBodyElement element : doc.getBodyElements()) {
                if (element instanceof XWPFParagraph p) {
                    String t = p.getText();
                    if (t != null && !t.isBlank()) {
                        sb.append(t.trim()).append('\n');
                    }
                } else if (element instanceof XWPFTable table) {
                    for (XWPFTableRow row : table.getRows()) {
                        StringBuilder rowText = new StringBuilder();
                        for (XWPFTableCell cell : row.getTableCells()) {
                            String ct = cell.getText();
                            if (ct != null && !ct.isBlank()) {
                                if (!rowText.isEmpty()) rowText.append(" | ");
                                rowText.append(ct.trim().replaceAll("\\s+", " "));
                            }
                        }
                        if (!rowText.isEmpty()) {
                            sb.append(rowText).append('\n');
                        }
                    }
                }
            }
        }
        String cleaned = normalizeText(sb.toString());
        return new ExtractionResult(fileName, "docx", cleaned, cleaned.length(), false);
    }

    private static ExtractionResult extractPlainText(String fileName, String ext, byte[] bytes) {
        String raw = new String(bytes, StandardCharsets.UTF_8);
        String cleaned = normalizeText(raw);
        return new ExtractionResult(fileName, ext, cleaned, cleaned.length(), false);
    }

    static String normalizeText(String raw) {
        if (raw == null) return "";
        String normalized = raw
                .replace("\u0000", "")
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
        if (normalized.length() > MAX_STORED_CHARS) {
            return normalized.substring(0, MAX_STORED_CHARS);
        }
        return normalized;
    }

    static String sanitizeFileName(String raw) {
        if (raw == null || raw.isBlank()) return "tai-lieu.txt";
        String base = raw.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        base = base.replaceAll("[\\r\\n\\t]", "").trim();
        if (base.length() > 220) {
            String ext = getExtension(base);
            base = base.substring(0, 200) + (ext.isEmpty() ? "" : "." + ext);
        }
        return base.isBlank() ? "tai-lieu.txt" : base;
    }

    static String getExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) return "";
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
