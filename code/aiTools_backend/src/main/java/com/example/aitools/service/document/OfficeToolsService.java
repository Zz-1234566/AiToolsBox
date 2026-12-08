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
import org.apache.poi.wp.usermodel.HeaderFooterType;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTR;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STFldCharType;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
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
        return editDocx(data, edits, null);
    }

    public byte[] editDocx(byte[] data, List<Object[]> edits, List<String> log) throws IOException {
        return editDocx(data, edits, log, null, null, false);
    }

    /**
     * 按段落改文本 / 删除段落范围 / 清理旧页码并写入自动页码域。
     *
     * @param edits              每项 [index, newText]；可为空
     * @param deleteFrom         删除起始段落序号（含），可为 null
     * @param deleteTo           删除结束段落序号（含），可为 null
     * @param cleanupPageNumbers 是否删除正文旧页码并添加 PAGE/NUMPAGES 页脚
     */
    public byte[] editDocx(byte[] data, List<Object[]> edits, List<String> log,
                           Integer deleteFrom, Integer deleteTo,
                           boolean cleanupPageNumbers) throws IOException {
        boolean hasEdits = edits != null && !edits.isEmpty();
        boolean hasDelete = deleteFrom != null && deleteTo != null;
        if (!hasEdits && !hasDelete && !cleanupPageNumbers) {
            throw new IllegalArgumentException("没有收到任何编辑指令。请传 edits，或 deleteFrom/deleteTo，或 cleanupPageNumbers=true");
        }
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(data))) {
            List<XWPFParagraph> paras = doc.getParagraphs();
            List<Integer> bad = new ArrayList<>();
            if (edits != null) {
                for (Object[] e : edits) {
                    int idx = (Integer) e[0];
                    if (idx < 0 || idx >= paras.size()) bad.add(idx);
                }
            }
            if (!bad.isEmpty()) {
                throw new IllegalArgumentException("段落序号 " + bad + " 超出范围。这份文档只有 "
                        + paras.size() + " 段（0-" + (paras.size() - 1) + "），请先 doc-outline 确认");
            }

            // 1) 先替换文字（保留第一个 run 的样式）
            if (hasEdits) {
                for (Object[] e : edits) {
                    int idx = (Integer) e[0];
                    String text = (String) e[1];
                    XWPFParagraph p = paras.get(idx);
                    List<XWPFRun> runs = p.getRuns();
                    if (runs.isEmpty()) {
                        p.createRun().setText(text == null ? "" : text);
                    } else {
                        runs.get(0).setText(text == null ? "" : text, 0);
                        for (int i = runs.size() - 1; i >= 1; i--) p.removeRun(i);
                    }
                    if (log != null) log.add("p" + idx + ": " + (text == null ? "" : text));
                }
            }

            // 2) 按段落范围删除。必须按 body element 位置删，才会连同表格/分页符一起删。
            if (hasDelete) {
                int from = Math.min(deleteFrom, deleteTo);
                int to = Math.max(deleteFrom, deleteTo);
                if (from < 0 || to >= paras.size()) {
                    throw new IllegalArgumentException("删除范围 p" + from + "-p" + to
                            + " 超出文档段落范围（0-" + (paras.size() - 1) + "）");
                }
                int startPos = doc.getPosOfParagraph(paras.get(from));
                int endPos = doc.getPosOfParagraph(paras.get(to));
                for (int pos = endPos; pos >= startPos; pos--) {
                    doc.removeBodyElement(pos);
                }
                if (log != null) log.add("已删除 p" + from + "-p" + to + "（含范围内表格/分页符）");
                // 删除后紧邻的空白段落（含分页符）一起清掉，避免留下空白页
                removeBlankAt(doc, Math.max(0, startPos - 1));
                removeBlankAt(doc, Math.min(startPos, doc.getBodyElements().size() - 1));
            }

            // 3) 删除 pdf2docx 写进正文的旧页码（第 X 页 / 共 N 页），改用页脚域
            if (cleanupPageNumbers) {
                removeBodyPageNumberParagraphs(doc);
                addPageNumberFooter(doc);
                if (log != null) log.add("已移除正文旧页码并写入 PAGE/NUMPAGES 页脚");
            }

            removeTrailingBlankParagraphs(doc);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.write(out);
            return out.toByteArray();
        }
    }

    private static final Pattern BODY_PAGE_NO = Pattern.compile("^第\\s*\\d+\\s*页(?:\\s*共\\s*\\d+\\s*页)?$");

    private void removeBodyPageNumberParagraphs(XWPFDocument doc) {
        List<org.apache.poi.xwpf.usermodel.IBodyElement> bodies = doc.getBodyElements();
        for (int pos = bodies.size() - 1; pos >= 0; pos--) {
            if (bodies.get(pos) instanceof XWPFParagraph p) {
                String t = p.getText() == null ? "" : p.getText().trim();
                if (BODY_PAGE_NO.matcher(t).matches()) {
                    doc.removeBodyElement(pos);
                }
            }
        }
    }

    private void removeBlankAt(XWPFDocument doc, int pos) {
        List<org.apache.poi.xwpf.usermodel.IBodyElement> bodies = doc.getBodyElements();
        if (pos < 0 || pos >= bodies.size()) return;
        if (bodies.get(pos) instanceof XWPFParagraph p
                && (p.getText() == null || p.getText().isBlank())) {
            doc.removeBodyElement(pos);
        }
    }

    private void removeTrailingBlankParagraphs(XWPFDocument doc) {
        List<org.apache.poi.xwpf.usermodel.IBodyElement> bodies = doc.getBodyElements();
        for (int pos = bodies.size() - 1; pos >= 0; pos--) {
            if (bodies.get(pos) instanceof XWPFParagraph p
                    && (p.getText() == null || p.getText().isBlank())) {
                doc.removeBodyElement(pos);
            } else {
                break;
            }
        }
    }

    private void addPageNumberFooter(XWPFDocument doc) {
        java.util.List<CTSectPr> sections = new java.util.ArrayList<>();
        for (XWPFParagraph para : doc.getParagraphs()) {
            if (para.getCTP().getPPr() != null && para.getCTP().getPPr().getSectPr() != null) {
                sections.add(para.getCTP().getPPr().getSectPr());
            }
        }
        CTSectPr bodySect = doc.getDocument().getBody().getSectPr();
        if (bodySect != null) {
            sections.add(bodySect);
        }
        if (sections.isEmpty()) {
            writePageFooter(doc.createFooter(HeaderFooterType.DEFAULT));
            return;
        }
        // pdf2docx 的输出通常一页一个 section；只给最后一个 section 加页脚，前面页面不会显示
        for (CTSectPr sect : sections) {
            try {
                XWPFHeaderFooterPolicy policy = new XWPFHeaderFooterPolicy(doc, sect);
                writePageFooter(policy.createFooter(XWPFHeaderFooterPolicy.DEFAULT));
            } catch (Exception e) {
                // 某个 section 已有 footer 时忽略，至少不让整次编辑失败
            }
        }
    }

    private void writePageFooter(XWPFFooter footer) {
        XWPFParagraph p = footer.createParagraph();
        p.setAlignment(org.apache.poi.xwpf.usermodel.ParagraphAlignment.CENTER);
        XWPFRun r = p.createRun();
        r.setFontFamily("宋体", XWPFRun.FontCharRange.eastAsia);
        r.setFontSize(10);
        r.setText("第 ");
        addField(p, "PAGE");
        XWPFRun mid = p.createRun();
        mid.setFontFamily("宋体", XWPFRun.FontCharRange.eastAsia);
        mid.setFontSize(10);
        mid.setText(" 页 / 共 ");
        addField(p, "NUMPAGES");
        XWPFRun tail = p.createRun();
        tail.setFontFamily("宋体", XWPFRun.FontCharRange.eastAsia);
        tail.setFontSize(10);
        tail.setText(" 页");
    }

    private void addField(XWPFParagraph p, String instr) {
        CTR begin = p.getCTP().addNewR();
        begin.addNewFldChar().setFldCharType(STFldCharType.BEGIN);
        CTR code = p.getCTP().addNewR();
        code.addNewInstrText().setStringValue(" " + instr + " ");
        CTR end = p.getCTP().addNewR();
        end.addNewFldChar().setFldCharType(STFldCharType.END);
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

    /**
     * 按 ops 写 Excel（兼容技能文档里的写法）：
     * <ul>
     *   <li>{@code {"op":"fill","sheet":0,"header":"部门","row":1,"value":"技术部"}} —— 按表头名定位列</li>
     *   <li>{@code {"op":"replace","find":"张三","with":"李四"}} —— 全表文本替换</li>
     *   <li>{@code {"op":"cell","sheet":0,"row":2,"col":1,"value":"x"}} —— 按坐标写</li>
     * </ul>
     * 表头找不到会抛异常并列出该表实际表头，避免悄悄写错位置。
     */
    public byte[] xlsxApply(byte[] data, List<java.util.Map<String, Object>> ops) throws IOException {
        return xlsxApply(data, ops, null);
    }

    /** 同 {@link #xlsxApply(byte[], List)}，额外把「Sheet!坐标 = 值」写进 log。 */
    public byte[] xlsxApply(byte[] data, List<java.util.Map<String, Object>> ops, List<String> log) throws IOException {
        if (ops == null || ops.isEmpty()) {
            throw new IllegalArgumentException("ops 为空。请传 [{op:fill, header:'列名', row:1, value:'值'}] 这类指令");
        }
        int applied = 0;
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(data))) {
            for (java.util.Map<String, Object> op : ops) {
                String kind = String.valueOf(op.getOrDefault("op", "fill")).toLowerCase();
                int si = toInt(op.get("sheet"), 0);
                if (si < 0 || si >= wb.getNumberOfSheets()) {
                    si = 0;
                }
                Sheet sheet = wb.getSheetAt(si);
                if ("replace".equals(kind)) {
                    String find = String.valueOf(op.getOrDefault("find", ""));
                    String with = String.valueOf(op.getOrDefault("with", ""));
                    if (find.isEmpty()) {
                        throw new IllegalArgumentException("replace 缺少 find");
                    }
                    for (Row row : sheet) {
                        for (Cell cell : row) {
                            if (cell.getCellType() == org.apache.poi.ss.usermodel.CellType.STRING
                                    && cell.getStringCellValue().contains(find)) {
                                cell.setCellValue(cell.getStringCellValue().replace(find, with));
                                applied++;
                            }
                        }
                    }
                } else if ("cell".equals(kind)) {
                    int[] rc = resolveMerged(sheet, toInt(op.get("row"), 0), toInt(op.get("col"), 0));
                    int r = rc[0];
                    int c = rc[1];
                    Row row = sheet.getRow(r) == null ? sheet.createRow(r) : sheet.getRow(r);
                    Cell cell = row.getCell(c) == null ? row.createCell(c) : row.getCell(c);
                    if (log != null) {
                        log.add(addr(sheet, r, c));
                    }
                    cell.setCellValue(String.valueOf(op.getOrDefault("value", "")));
                    applied++;
                } else if ("fill".equals(kind)) {
                    String header = String.valueOf(op.getOrDefault("header", "")).trim();
                    if (header.isEmpty()) {
                        throw new IllegalArgumentException("fill 缺少 header（要填哪一列的表头名）");
                    }
                    int[] pos = findHeader(sheet, header);
                    if (pos == null) {
                        throw new IllegalArgumentException("这一页找不到表头『" + header + "』。该表前几行的表头是："
                                + headersPreview(sheet) + "。请用表里真实存在的列名，或改用 op=cell 按行号列号写");
                    }
                    int offset = Math.max(1, toInt(op.get("row"), 1));
                    int[] rc = resolveMerged(sheet, pos[0] + offset, pos[1]);
                    int targetRow = rc[0];
                    int targetCol = resolveMerged(sheet, targetRow, pos[1])[1];
                    Row row = sheet.getRow(targetRow) == null ? sheet.createRow(targetRow) : sheet.getRow(targetRow);
                    Cell cell = row.getCell(targetCol) == null ? row.createCell(targetCol) : row.getCell(targetCol);
                    if (log != null) {
                        log.add(addr(sheet, targetRow, targetCol));
                    }
                    cell.setCellValue(String.valueOf(op.getOrDefault("value", "")));
                    applied++;
                } else {
                    throw new IllegalArgumentException("不支持的 op：" + kind);
                }
            }
            if (applied == 0) {
                throw new IllegalStateException("指令执行了但没有任何单元格被改动，不能当成功交付");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        }
    }


    /**
     * 目标格若落在合并区域内，改写到该区域的左上角锚点。
     * <p>
     * Excel 只显示合并区域左上角的内容：写到区域中间的格子数据在、但看不见，
     * 用户打开会觉得「没填上」。
     */
    private int[] resolveMerged(Sheet sheet, int row, int col) {
        for (org.apache.poi.ss.util.CellRangeAddress region : sheet.getMergedRegions()) {
            if (region.isInRange(row, col)) {
                return new int[]{region.getFirstRow(), region.getFirstColumn()};
            }
        }
        return new int[]{row, col};
    }

    /** PDF 页数（合并后自证用） */
    public int pdfPages(byte[] data) throws IOException {
        try (PDDocument doc = PDDocument.load(new ByteArrayInputStream(data))) {
            return doc.getNumberOfPages();
        }
    }

    /** zip 内文件数（拆分后自证用） */
    public int zipEntries(byte[] zip) throws IOException {
        int n = 0;
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(new ByteArrayInputStream(zip))) {
            while (zis.getNextEntry() != null) {
                n++;
            }
        }
        return n;
    }

    /** 单元格地址，如 Sheet1!A2 */
    private String addr(Sheet sheet, int row, int col) {
        return sheet.getSheetName() + "!" + org.apache.poi.ss.util.CellReference.convertNumToColString(col) + (row + 1);
    }

    /**
     * 回读某几个坐标的当前值（写入后自证），格式：Sheet1!A2 = 已按新口径梳理
     */
    public String readCells(byte[] data, List<String> addresses) throws IOException {
        if (addresses == null || addresses.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(data))) {
            for (String a : addresses) {
                String[] parts = a.split("!");
                Sheet sheet = wb.getSheet(parts[0]);
                if (sheet == null) {
                    sheet = wb.getSheetAt(0);
                }
                org.apache.poi.ss.util.CellReference ref = new org.apache.poi.ss.util.CellReference(parts[1]);
                Row row = sheet.getRow(ref.getRow());
                Cell cell = row == null ? null : row.getCell(ref.getCol());
                sb.append(a).append(" = ").append(cell == null ? "(空)" : cellText(cell)).append("\n");
            }
        }
        return sb.toString().trim();
    }

    /** 找到表头所在行/列：[row, col]；找不到返回 null */
    private int[] findHeader(Sheet sheet, String header) {
        for (Row row : sheet) {
            for (Cell cell : row) {
                if (cell.getCellType() == org.apache.poi.ss.usermodel.CellType.STRING
                        && cell.getStringCellValue().trim().equals(header)) {
                    return new int[]{row.getRowNum(), cell.getColumnIndex()};
                }
            }
        }
        return null;
    }

    /** 前 2 行里非空文本，用于报错时提示真实表头 */
    private String headersPreview(Sheet sheet) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (int r = 0; r < Math.min(3, sheet.getLastRowNum() + 1); r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            for (Cell cell : row) {
                String v = cellText(cell);
                if (!v.isBlank()) {
                    out.add(v);
                }
            }
        }
        return String.join(" | ", out.subList(0, Math.min(12, out.size())));
    }

    private String cellText(Cell cell) {
        if (cell == null) {
            return "";
        }
        if (cell.getCellType() == org.apache.poi.ss.usermodel.CellType.STRING) {
            return cell.getStringCellValue();
        }
        return cell.toString();
    }

    private int toInt(Object o, int def) {
        if (o == null) {
            return def;
        }
        if (o instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(o).trim());
        } catch (Exception e) {
            return def;
        }
    }

    public byte[] pdfSplit(byte[] data, String ranges) throws IOException {
        List<String> parts = new ArrayList<>();
        try (PDDocument doc = PDDocument.load(new ByteArrayInputStream(data))) {
            int total = doc.getNumberOfPages();
            if (ranges == null || ranges.isBlank()) {
                // 不指定范围 = 每一页拆成单独文件（用户说“按页拆开”时的默认语义）
                ranges = "1-" + total;
                StringBuilder per = new StringBuilder();
                for (int i = 1; i <= total; i++) {
                    per.append(i).append('-').append(i).append(',');
                }
                ranges = per.toString();
            }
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
        return xlsxWrite(data, cells, null);
    }

    /** 同 {@link #xlsxWrite(byte[], List)}，额外记录实际落点。 */
    public byte[] xlsxWrite(byte[] data, List<Object[]> cells, List<String> log) throws IOException {
        if (cells == null || cells.isEmpty()) {
            throw new IllegalArgumentException("没有收到任何单元格指令。xlsx-write 需要 ops 或 cells，空指令不产出文件");
        }
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(data))) {
            for (Object[] c : cells) {
                int si = Math.max(0, (Integer) c[0]);
                if (si >= wb.getNumberOfSheets()) {
                    continue;
                }
                Sheet sheet = wb.getSheetAt(si);
                // 合并区域内写到左上角锚点，否则值存进去但 Excel 不显示
                int[] rc = resolveMerged(sheet, (Integer) c[1], (Integer) c[2]);
                Row row = sheet.getRow(rc[0]);
                if (row == null) {
                    row = sheet.createRow(rc[0]);
                }
                int col = rc[1];
                Cell cell = row.getCell(col);
                if (cell == null) {
                    cell = row.createCell(col);
                }
                if (log != null) {
                    log.add(addr(sheet, rc[0], col));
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
