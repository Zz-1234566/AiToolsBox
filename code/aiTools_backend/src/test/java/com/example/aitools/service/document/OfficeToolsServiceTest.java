package com.example.aitools.service.document;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * docx / pdf / xlsx 三组技能工具的实现测试（纯本地，不调 AI）。
 */
@SpringBootTest
class OfficeToolsServiceTest {

    @Autowired
    private OfficeToolsService office;


    private static List<Object[]> editList(int index, String text) {
        List<Object[]> l = new java.util.ArrayList<>();
        l.add(new Object[]{index, text});
        return l;
    }

    private static List<Object[]> cellList(int s, int r, int c, String v) {
        List<Object[]> l = new java.util.ArrayList<>();
        l.add(new Object[]{s, r, c, v});
        return l;
    }

    // ---------- docx ----------

    @Test
    void docxOutlineAndEdit() throws Exception {
        byte[] docx = buildDocx("第一段原文", "第二段原文");
        String outline = office.docxOutline(docx);
        assertTrue(outline.contains("p0: 第一段原文"), outline);
        assertTrue(outline.contains("p1: 第二段原文"), outline);
        assertTrue(outline.contains("表格（共 1 个）"), outline);

        byte[] edited = office.editDocx(docx, editList(0, "第一段已改"));
        String after = office.docxOutline(edited);
        assertTrue(after.contains("第一段已改"), after);
        assertTrue(after.contains("第二段原文"), "未改的段落必须保持原样");
    }

    private byte[] buildDocx(String... texts) throws Exception {
        try (XWPFDocument doc = new XWPFDocument()) {
            for (String t : texts) {
                doc.createParagraph().createRun().setText(t);
            }
            var table = doc.createTable(2, 2);
            table.getRow(0).getCell(0).setText("表头A");
            table.getRow(0).getCell(1).setText("表头B");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.write(out);
            return out.toByteArray();
        }
    }

    // ---------- pdf ----------

    @Test
    void pdfMergeSplitAndRender() throws Exception {
        byte[] one = buildPdf(2);
        byte[] two = buildPdf(1);

        byte[] merged = office.pdfMerge(List.of(one, two));
        try (PDDocument d = PDDocument.load(new ByteArrayInputStream(merged))) {
            assertEquals(3, d.getNumberOfPages(), "2 页 + 1 页应为 3 页");
        }

        byte[] zip = office.pdfSplit(one, "1-1,2-2");
        int entries = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            while (zis.getNextEntry() != null) {
                entries++;
            }
        }
        assertEquals(2, entries, "拆成两段应有两个文件");

        var images = office.pdfToImages(one, "1", 96f);
        assertEquals(1, images.size());
        assertTrue(((byte[]) images.get(0)[1]).length > 100, "PNG 应有内容");
        assertEquals("page-1.png", images.get(0)[0]);
    }


    @Test
    void pdfSplitWithoutRangesSplitsEveryPage() throws Exception {
        byte[] pdf = buildPdf(3);
        byte[] zip = office.pdfSplit(pdf, null);
        int entries = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            while (zis.getNextEntry() != null) {
                entries++;
            }
        }
        assertEquals(3, entries);
    }

    private byte[] buildPdf(int pages) throws Exception {
        try (PDDocument doc = new PDDocument()) {
            for (int i = 0; i < pages; i++) {
                doc.addPage(new PDPage());
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }

    // ---------- xlsx ----------

    @Test
    void xlsxReadAndWrite() throws Exception {
        byte[] xlsx = buildXlsx();
        String read = office.xlsxRead(xlsx);
        assertTrue(read.contains("季度"), read);
        assertTrue(read.contains("1200"), read);

        byte[] written = office.xlsxWrite(xlsx, cellList(0, 1, 1, "9999"));
        String after = office.xlsxRead(written);
        assertTrue(after.contains("9999"), "改后的值应出现在表里：" + after);
        assertTrue(after.contains("季度"), "原有内容不能丢");
    }


    @Test
    void xlsxApplyOpsByHeader() throws Exception {
        byte[] xlsx = buildXlsx();
        java.util.Map<String, Object> op = new java.util.HashMap<>();
        op.put("op", "fill");
        op.put("sheet", 0);
        op.put("header", "季度");
        op.put("row", 1);
        op.put("value", "已改");
        byte[] out = office.xlsxApply(xlsx, List.of(op));
        String text = office.xlsxRead(out);
        assertTrue(text.contains("已改"), text);
    }

    @Test
    void xlsxApplyEmptyOpsThrows() throws Exception {
        byte[] xlsx = buildXlsx();
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> office.xlsxApply(xlsx, List.of()));
    }


    @Test
    void xlsxWriteMergedCellLandsOnAnchor() throws Exception {
        try (Workbook wb = new XSSFWorkbook()) {
            var sheet = wb.createSheet("S");
            var r0 = sheet.createRow(0);
            r0.createCell(0).setCellValue("表头A");
            r0.createCell(1).setCellValue("表头B");
            sheet.createRow(1).createCell(0);
            sheet.addMergedRegion(new org.apache.poi.ss.util.CellRangeAddress(1, 1, 0, 3));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            byte[] xlsx = out.toByteArray();
            // 写 B2（落在 A2:D2 合并区中间）→ 必须落到 A2
            byte[] written = office.xlsxWrite(xlsx, cellList(0, 1, 1, "锚点值"));
            try (Workbook back = new XSSFWorkbook(new ByteArrayInputStream(written))) {
                assertEquals("锚点值", back.getSheetAt(0).getRow(1).getCell(0).getStringCellValue());
            }
        }
    }


    @Test
    void docxEditOutOfRangeThrows() throws Exception {
        byte[] docx = buildDocx("只有一段");
        IllegalArgumentException e = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> office.editDocx(docx, editList(99, "越界")));
        assertTrue(e.getMessage().contains("0-0"), e.getMessage());
    }

    @Test
    void xlsxWriteReportsWhereItLanded() throws Exception {
        byte[] xlsx = buildXlsx();
        java.util.List<String> log = new java.util.ArrayList<>();
        byte[] out = office.xlsxWrite(xlsx, cellList(0, 1, 0, "Q2"), log);
        assertEquals(java.util.List.of("汇总!A2"), log);
        assertTrue(office.readCells(out, log).contains("Q2"));
    }

    @Test
    void pdfMergeReportsPages() throws Exception {
        byte[] merged = office.pdfMerge(List.of(buildPdf(2), buildPdf(1)));
        assertEquals(3, office.pdfPages(merged));
        assertEquals(2, office.zipEntries(office.pdfSplit(buildPdf(2), null)));
    }

    private byte[] buildXlsx() throws Exception {
        try (Workbook wb = new XSSFWorkbook()) {
            var sheet = wb.createSheet("汇总");
            var row0 = sheet.createRow(0);
            row0.createCell(0).setCellValue("季度");
            row0.createCell(1).setCellValue("1200");
            var row1 = sheet.createRow(1);
            row1.createCell(0).setCellValue("Q1");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void pageRangeParsing() {
        assertEquals(List.of(1, 2, 3, 5), OfficeToolsService.parsePages("1-3,5", 10));
        assertEquals(List.of(1, 2, 3), OfficeToolsService.parsePages("", 3));
    }
}
