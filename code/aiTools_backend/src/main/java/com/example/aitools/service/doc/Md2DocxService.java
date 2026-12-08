package com.example.aitools.service.doc;

import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xwpf.usermodel.LineSpacingRule;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBody;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTHpsMeasure;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTR;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STFldCharType;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Markdown → DOCX（POI 实现）。
 *
 * <p>排版参数来自 {@link DocStyle}：页面大小、页边距、中西文字体、字号、
 * 行距、首行缩进、标题层级、表格和页码都由样式决定，不再写死一套论文格式。
 */
@Slf4j
@Service
public class Md2DocxService {

    private static final Pattern H = Pattern.compile("^(#{1,4})\\s+(.*)$");
    private static final Pattern UL = Pattern.compile("^\\s*[-*]\\s+(.*)$");
    private static final Pattern OL = Pattern.compile("^\\s*(\\d+)\\.\\s+(.*)$");
    private static final Pattern TABLE_SEP = Pattern.compile("^\\s*\\|[-:\\s|]+\\|\\s*$");

    /** 兼容旧调用：默认学术论文样式。 */
    public byte[] render(String markdown, String title) {
        return render(markdown, title, DocStylePresets.defaultStyle());
    }

    public byte[] render(String markdown, String title, DocStyle style) {
        DocStyle s = style == null ? DocStylePresets.defaultStyle() : style;
        try (XWPFDocument doc = new XWPFDocument()) {
            applyPage(doc, s);
            if (title != null && !title.isBlank()) {
                addTitle(doc, stripDocxSuffix(title), s);
            }
            String[] lines = markdown.split("\r?\n", -1);
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                String t = line.trim();
                if (t.isEmpty()) {
                    continue;
                }
                if (t.startsWith("```")) {
                    List<String> code = new ArrayList<>();
                    i++;
                    while (i < lines.length && !lines[i].trim().startsWith("```")) {
                        code.add(lines[i]);
                        i++;
                    }
                    addCode(doc, String.join("\n", code), s);
                    continue;
                }
                if (t.startsWith("|") && i + 1 < lines.length && TABLE_SEP.matcher(lines[i + 1]).matches()) {
                    List<String[]> rows = new ArrayList<>();
                    rows.add(splitRow(t));
                    i += 2;
                    while (i < lines.length && lines[i].trim().startsWith("|")) {
                        rows.add(splitRow(lines[i].trim()));
                        i++;
                    }
                    i--;
                    addTable(doc, rows, s);
                    continue;
                }
                Matcher mh = H.matcher(t);
                if (mh.matches()) {
                    addHeading(doc, mh.group(2), mh.group(1).length(), s);
                    continue;
                }
                Matcher mu = UL.matcher(line);
                if (mu.matches()) {
                    addBodyParagraph(doc, "• " + mu.group(1), 0, s, false);
                    continue;
                }
                Matcher mo = OL.matcher(line);
                if (mo.matches()) {
                    addBodyParagraph(doc, mo.group(1) + ". " + mo.group(2), 0, s, false);
                    continue;
                }
                addBodyParagraph(doc, t, s.indentChars(), s, false);
            }
            if (s.pageNumber()) {
                addPageNumber(doc, s);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("生成文档失败：" + e.getMessage(), e);
        }
    }

    private String stripDocxSuffix(String title) {
        return title.endsWith(".docx") ? title.substring(0, title.length() - 5) : title;
    }

    private void applyPage(XWPFDocument doc, DocStyle s) {
        CTBody body = doc.getDocument().getBody();
        CTSectPr sectPr = body.isSetSectPr() ? body.getSectPr() : body.addNewSectPr();
        CTPageSz pageSz = sectPr.isSetPgSz() ? sectPr.getPgSz() : sectPr.addNewPgSz();
        pageSz.setW(BigInteger.valueOf(mmToTwips(s.pageWidthMm())));
        pageSz.setH(BigInteger.valueOf(mmToTwips(s.pageHeightMm())));
        CTPageMar mar = sectPr.isSetPgMar() ? sectPr.getPgMar() : sectPr.addNewPgMar();
        mar.setTop(BigInteger.valueOf(cmToTwips(s.marginTopCm())));
        mar.setBottom(BigInteger.valueOf(cmToTwips(s.marginBottomCm())));
        mar.setLeft(BigInteger.valueOf(cmToTwips(s.marginLeftCm())));
        mar.setRight(BigInteger.valueOf(cmToTwips(s.marginRightCm())));
    }

    private void addTitle(XWPFDocument doc, String text, DocStyle s) {
        XWPFParagraph p = doc.createParagraph();
        p.setAlignment(ParagraphAlignment.CENTER);
        p.setSpacingBefore(0);
        p.setSpacingAfter(240);
        applySpacing(p, s);
        XWPFRun r = p.createRun();
        applyFont(r, s.titleFontCn(), s.bodyFontEn(), s.titleSize(), true);
        r.setText(text);
    }

    private void addHeading(XWPFDocument doc, String text, int level, DocStyle s) {
        XWPFParagraph p = doc.createParagraph();
        p.setSpacingBefore(level == 1 ? 240 : 120);
        p.setSpacingAfter(level == 1 ? 120 : 60);
        applySpacing(p, s);
        if (level == 1) {
            if (s.h1Center()) {
                p.setAlignment(ParagraphAlignment.CENTER);
            }
            XWPFRun r = p.createRun();
            applyFont(r, s.h1FontCn(), s.bodyFontEn(), s.h1Size(), true);
            r.setText(text);
        } else if (level == 2) {
            XWPFRun r = p.createRun();
            applyFont(r, s.h2FontCn(), s.bodyFontEn(), s.h2Size(), true);
            r.setText(text);
        } else {
            XWPFRun r = p.createRun();
            applyFont(r, s.h3FontCn(), s.bodyFontEn(), s.h3Size(), true);
            r.setText(text);
        }
    }

    private void addBodyParagraph(XWPFDocument doc, String text, int indentChars, DocStyle s, boolean bold) {
        XWPFParagraph p = doc.createParagraph();
        p.setSpacingAfter(120);
        applySpacing(p, s);
        if (indentChars > 0) {
            p.setIndentationFirstLine((int) Math.round(s.bodySize() * 20 * indentChars));
        }
        XWPFRun r = p.createRun();
        applyFont(r, s.bodyFontCn(), s.bodyFontEn(), s.bodySize(), bold);
        r.setText(text);
    }

    private void addCode(XWPFDocument doc, String code, DocStyle s) {
        for (String line : code.split("\n", -1)) {
            XWPFParagraph p = doc.createParagraph();
            p.setSpacingAfter(0);
            p.setSpacingBetween(1.0);
            XWPFRun r = p.createRun();
            applyFont(r, s.codeFont(), s.codeFont(), s.codeSize(), false);
            r.setText(line.isEmpty() ? " " : line);
        }
        XWPFParagraph tail = doc.createParagraph();
        tail.setSpacingAfter(60);
    }

    private void addTable(XWPFDocument doc, List<String[]> rows, DocStyle s) {
        if (rows.isEmpty()) {
            return;
        }
        int cols = rows.get(0).length;
        XWPFTable table = doc.createTable(rows.size(), cols);
        table.setWidth("100%");
        for (int ri = 0; ri < rows.size(); ri++) {
            String[] row = rows.get(ri);
            for (int ci = 0; ci < cols; ci++) {
                XWPFTableCell cell = table.getRow(ri).getCell(ci);
                if (cell == null) {
                    continue;
                }
                cell.removeParagraph(0);
                XWPFParagraph p = cell.addParagraph();
                p.setSpacingAfter(40);
                p.setSpacingBefore(40);
                XWPFRun r = p.createRun();
                String v = ci < row.length ? row[ci].trim() : "";
                applyFont(r, s.bodyFontCn(), s.bodyFontEn(), Math.max(8.0, s.bodySize() - 1), ri == 0);
                r.setText(v.replace("**", ""));
                if (ri == 0) {
                    cell.setColor(s.tableHeaderColor());
                    p.setAlignment(ParagraphAlignment.CENTER);
                }
            }
        }
        XWPFParagraph after = doc.createParagraph();
        after.setSpacingAfter(60);
    }

    private void applySpacing(XWPFParagraph p, DocStyle s) {
        if (s.exactLineSpacingPt() != null) {
            p.setSpacingBetween(s.exactLineSpacingPt(), LineSpacingRule.EXACT);
        } else {
            p.setSpacingBetween(s.lineSpacing());
        }
    }

    private void applyFont(XWPFRun r, String cn, String en, double size, boolean bold) {
        r.setFontFamily(en, XWPFRun.FontCharRange.ascii);
        r.setFontFamily(en, XWPFRun.FontCharRange.hAnsi);
        r.setFontFamily(cn, XWPFRun.FontCharRange.eastAsia);
        r.setFontSize(size);
        r.setBold(bold);
    }

    private void addPageNumber(XWPFDocument doc, DocStyle s) {
        try {
            XWPFHeaderFooterPolicy policy = doc.createHeaderFooterPolicy();
            XWPFFooter footer = policy.createFooter(XWPFHeaderFooterPolicy.DEFAULT);
            XWPFParagraph p = footer.createParagraph();
            p.setAlignment(ParagraphAlignment.CENTER);
            XWPFRun r = p.createRun();
            applyFont(r, s.bodyFontCn(), s.bodyFontEn(), Math.max(9.0, s.bodySize() - 2), false);
            r.setText("第 ");
            CTR begin = p.getCTP().addNewR();
            begin.addNewFldChar().setFldCharType(STFldCharType.BEGIN);
            CTR instr = p.getCTP().addNewR();
            instr.addNewInstrText().setStringValue(" PAGE ");
            CTR end = p.getCTP().addNewR();
            end.addNewFldChar().setFldCharType(STFldCharType.END);
            XWPFRun tail = p.createRun();
            applyFont(tail, s.bodyFontCn(), s.bodyFontEn(), Math.max(9.0, s.bodySize() - 2), false);
            tail.setText(" 页");
        } catch (Exception e) {
            log.warn("[doc] 页码写入失败（不影响正文）：{}", e.getMessage());
        }
    }

    private long mmToTwips(double mm) {
        return Math.round(mm / 25.4 * 1440);
    }

    private long cmToTwips(double cm) {
        return Math.round(cm / 2.54 * 1440);
    }

    private String[] splitRow(String line) {
        String s = line.trim();
        if (s.startsWith("|")) {
            s = s.substring(1);
        }
        if (s.endsWith("|")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.split("\\|", -1);
    }
}
