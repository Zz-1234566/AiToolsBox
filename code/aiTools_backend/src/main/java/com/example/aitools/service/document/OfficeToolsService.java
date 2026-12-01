package com.example.aitools.service.document;

import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 技能工具（docx-edit / pdf-ops / xlsx-fill）的实现层。
 *
 * <p>全部纯本地，不调 AI：docx 走 POI、pdf 走 PDFBox、xlsx 走 POI。
 * 产物统一返回字节 + 建议文件名，由调用方落存储。
 *
 * <p>设计取舍：
 * <ul>
 *   <li>docx 编辑按「段落序号」改文本，不重建样式（保格式最稳）</li>
 *   <li>pdf 拆分输出 zip（多页拆成多个文件，一次交付）</li>
 *   <li>xlsx 写只支持「按坐标改值 / 追加行」，不做公式与样式</li>
 * </ul>
 */
@Slf4j
@Component
public class OfficeToolsService {

    /** 单次最多处理页数（防大 PDF 渲染把内存打满） */
    private static final int MAX_PDF_PAGES = 50;

    // ==================== docx ====================

    /** 结构化大纲：段落序号 + 文本；表格给前 3 行预览 */
    public String docxOutline(byte[] data) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(data))) {
            StringBuilder sb = new StringBuilder();
            List<XWPFParagraph> paras = doc.getParagraphs();
            sb.append("段落（共 ").append(paras.size()).append(" 段）：\n");
            for (int i = 0; i < paras.size(); i++) {
                String t = paras.get(i).getText();
                if (t == null || t.isBlank()) {
                    continue;
                }
                sb.append("p").append(i).append(": ").append(t.trim()).append('\n');
            }
            List<XWPFTable> tables = doc.getTables();
            sb.append("\n表格（共 ").append(tables.size()).append(" 个）：\n");
            for (int ti = 0; ti < tables.size(); ti++) {
                XWPFTable table = tables.get(ti);
                List<XWPFTableRow> rows = table.getRows();
                sb.append("t").append(ti).append("（").append(rows.size()).append(" 行）");
                for (int r = 0; r < Math.min(3, rows.size()); r++) {
                    sb.append(" | ");
                    for (var cell : rows.get(r).getTableCells()) {
                        sb.append(cell.getText()).append('\t');
                    }
                }
                sb.append('\n');
            }
            sb.append("\n修改方式：doc-edit(edits=[{\"index\":3,\"text\":\"新内容\"}])，index 即上面的 p 序号。");
            return sb.toString();
        }
    }

    /**
     * 按段落序号批量替换。
     *
     * @param edits 每项 [index, newText]
     */
    public byte[] editDocx(byte[] data, List<Object[]> edits) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(data))) {
            List<XWPFParagraph> paras = doc.getParagraphs();
            for (Object[] e : edits) {
                int idx = (Integer) e[0];
                String text = (String) e[1];
                if (idx < 0 || idx >= paras.size()) {
                    continue;
                }
                XWPFParagraph p = paras.get(idx);
                List<org.apache.poi.xwpf.usermodel.XWPFRun> runs = p.getRuns();
                if (runs.isEmpty()) {
                    p.createRun().setText(text == null ? "" : text);
                } else {
                    // 保留第一段 run 的样式，清掉其余
                    runs.get(0).setText(text == null ? "" : text, 0);
                    for (int i = runs.size() - 1; i >= 1; i--) {
                        p.removeRun(i);
                    }
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.write(out);
            return out.toByteArray();
        }
    }

    // ==================== pdf ====================

    /** 合并多个 PDF */
    public byte[] pdfMerge(List<byte[]> pdfs) throws IOException {
        PDFMergerUtility merger = new PDFMergerUtility();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        merger.setDestinationStream(out);
        for (byte[] p : pdfs) {
            merger.addSource(new ByteArrayInputStream(p));
        }
        merger.mergeDocuments(null);
        return out.toByteArray();
    }

    /**
     * 拆分：ranges 形如 "1-3,5"，每段一个 PDF，整体打包成 zip。
     */
    public byte[] pdfSplit(byte[] data, String ranges) throws IOException {
        List<String> parts = new ArrayList<>();
        try (PDDocument doc = PDDocument.load(new ByteArrayInputStream(data))) {
            int total = doc.getNumberOfPages();
            for (String seg : ranges.split("[,，]")) {
                String s = seg.trim();
                if (s.isEmpty()) {
                    continue;
                }
                int from, to;
                if (s.contains("-")) {
                    String[] ab = s.split("-", 2);
                    from = parseInt(ab[0], 1);
                    to = parseInt(ab[1], from);
                } else {
                    from = to = parseInt(s, 1);
                }
                from = Math.max(1, Math.min(from, total));
                to = Math.max(from, Math.min(to, total));
                try (PDDocument sub = new PDDocument()) {
                    for (int i = from; i <= to; i++) {
                        sub.addPage(doc.getPage(i - 1));
                    }
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    sub.save(bos);
                    parts.add("pages-" + from + "-" + to + ".pdf");
                    parts.add(java.util.Base64.getEncoder().encodeToString(bos.toByteArray()));
                }
            }
        }
        // 打包
        ByteArrayOutputStream zipOut = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zipOut)) {
            for (int i = 0; i < parts.size(); i += 2) {
                zos.putNextEntry(new ZipEntry(parts.get(i)));
                zos.write(java.util.Base64.getDecoder().decode(parts.get(i + 1)));
                zos.closeEntry();
            }
        }
        return zipOut.toByteArray();
    }

    /** PDF 指定页渲染为 PNG（pages 形如 "1" 或 "1-3"），返回 [文件名, base64] 列表 */
    public List<Object[]> pdfToImages(byte[] data, String pages, float dpi) throws IOException {
        List<Object[]> out = new ArrayList<>();
        try (PDDocument doc = PDDocument.load(new ByteArrayInputStream(data))) {
            PDFRenderer renderer = new PDFRenderer(doc);
            int total = doc.getNumberOfPages();
            List<Integer> list = parsePages(pages, total);
            if (list.size() > MAX_PDF_PAGES) {
                list = list.subList(0, MAX_PDF_PAGES);
            }
            for (int p : list) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                ImageIO.write(renderer.renderImageWithDPI(p - 1, dpi), "png", bos);
                out.add(new Object[]{"page-" + p + ".png", bos.toByteArray()});
            }
        }
        return out;
    }

    // ==================== xlsx ====================

    /** 读表：逐表逐行输出（与 DocumentParser 的 xlsx 口径一致） */
    public String xlsxRead(byte[] data) throws IOException {
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(data))) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < wb.getNumberOfSheets(); i++) {
                Sheet sheet = wb.getSheetAt(i);
                sb.append("## ").append(sheet.getSheetName())
                  .append("（").append(sheet.getLastRowNum() + 1).append(" 行）\n");
                int rows = 0;
                for (Row row : sheet) {
                    if (++rows > 200) {
                        sb.append("…（仅显示前 200 行）\n");
                        break;
                    }
                    StringBuilder line = new StringBuilder();
                    for (Cell cell : row) {
                        line.append(text(cell)).append('\t');
                    }
                    if (!line.toString().isBlank()) {
                        sb.append(line.toString().trim()).append('\n');
                    }
                }
            }
            return sb.toString();
        }
    }

    /**
     * 写表：在副本上按坐标改值 / 追加行，保留原文件其它内容。
     *
     * @param cells 每项 [sheetIndex, rowIndex(0 基), colIndex(0 基), value]
     */
    public byte[] xlsxWrite(byte[] data, List<Object[]> cells) throws IOException {
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(data))) {
            for (Object[] c : cells) {
                int si = Math.max(0, (Integer) c[0]);
                if (si >= wb.getNumberOfSheets()) {
                    continue;
                }
                Sheet sheet = wb.getSheetAt(si);
                Row row = sheet.getRow((Integer) c[1]);
                if (row == null) {
                    row = sheet.createRow((Integer) c[1]);
                }
                int col = (Integer) c[2];
                Cell cell = row.getCell(col);
                if (cell == null) {
                    cell = row.createCell(col);
                }
                cell.setCellValue(c[3] == null ? "" : String.valueOf(c[3]));
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        }
    }

    // ==================== 工具方法 ====================

    private static String text(Cell cell) {
        if (cell == null) {
            return "";
        }
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> org.apache.poi.ss.usermodel.DateUtil.isCellDateFormatted(cell)
                    ? String.valueOf(cell.getLocalDateTimeCellValue())
                    : String.valueOf(cell.getNumericCellValue()).replaceAll("\\.0$", "");
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case FORMULA -> cell.getCellFormula();
            default -> "";
        };
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    /** "1-3,5" → [1,2,3,5] */
    static List<Integer> parsePages(String spec, int total) {
        List<Integer> list = new ArrayList<>();
        if (spec == null || spec.isBlank()) {
            for (int i = 1; i <= total; i++) {
                list.add(i);
            }
            return list;
        }
        for (String seg : spec.split("[,，]")) {
            String s = seg.trim();
            if (s.isEmpty()) {
                continue;
            }
            if (s.contains("-")) {
                String[] ab = s.split("-", 2);
                int from = Math.max(1, parseInt(ab[0], 1));
                int to = Math.min(total, parseInt(ab[1], from));
                for (int i = from; i <= to; i++) {
                    list.add(i);
                }
            } else {
                int p = parseInt(s, 0);
                if (p >= 1 && p <= total) {
                    list.add(p);
                }
            }
        }
        return list;
    }
}
