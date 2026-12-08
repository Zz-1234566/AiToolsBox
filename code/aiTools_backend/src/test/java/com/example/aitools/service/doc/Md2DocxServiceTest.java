package com.example.aitools.service.doc;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Md2DocxServiceTest {

    private final Md2DocxService service = new Md2DocxService();

    @Test
    void officialStyleAppliesPageMarginsAndFonts() throws Exception {
        DocStyle official = DocStylePresets.get("official");
        byte[] bytes = service.render("# 第一章\n正文内容", "测试文档", official);
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            var sect = doc.getDocument().getBody().getSectPr();
            var page = sect.getPgSz();
            var mar = sect.getPgMar();
            // A4：210×297mm ≈ 11906×16838 twips
            assertEquals(11906, ((BigInteger) page.getW()).intValue());
            assertEquals(16838, ((BigInteger) page.getH()).intValue());
            assertEquals(Math.round(3.70 / 2.54 * 1440), ((BigInteger) mar.getTop()).intValue());
            assertEquals(Math.round(3.50 / 2.54 * 1440), ((BigInteger) mar.getBottom()).intValue());
            assertEquals(Math.round(2.80 / 2.54 * 1440), ((BigInteger) mar.getLeft()).intValue());
            assertEquals(Math.round(2.60 / 2.54 * 1440), ((BigInteger) mar.getRight()).intValue());

            boolean foundBody = false;
            for (XWPFParagraph p : doc.getParagraphs()) {
                for (XWPFRun r : p.getRuns()) {
                    if ("正文内容".equals(r.text())) {
                        assertEquals("仿宋_GB2312", r.getFontFamily(XWPFRun.FontCharRange.eastAsia));
                        assertEquals(16.0, r.getFontSizeAsDouble(), 0.01);
                        foundBody = true;
                    }
                }
            }
            assertTrue(foundBody, "正文应使用样式字体");
        }
    }

    @Test
    void unknownStyleFallsBackToAcademic() throws Exception {
        byte[] bytes = service.render("# 第一章\n正文", "测试", DocStylePresets.get("no-such-style"));
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            var mar = doc.getDocument().getBody().getSectPr().getPgMar();
            assertEquals(Math.round(2.30 / 2.54 * 1440), ((BigInteger) mar.getTop()).intValue());
        }
    }
}
