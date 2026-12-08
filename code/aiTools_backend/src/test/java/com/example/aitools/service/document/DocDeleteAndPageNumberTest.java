package com.example.aitools.service.document;

import com.example.aitools.service.doc.Md2DocxService;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocDeleteAndPageNumberTest {

    @Test
    void deletesRangeAndWritesPageFields() throws Exception {
        byte[] source = new Md2DocxService().render(
                "# 第一章\n正文\n附录\n附录内容\n第 2 页 共 2 页", "测试", null);
        byte[] edited = new OfficeToolsService().editDocx(
                source, List.of(), new ArrayList<>(), 3, 5, true);
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(edited))) {
            String text = String.join("\n", doc.getParagraphs().stream().map(XWPFParagraph::getText).toList());
            assertTrue(text.contains("正文"));
            assertFalse(text.contains("附录内容"));
            assertFalse(text.contains("第 2 页 共 2 页"));
            assertTrue(doc.getFooterList().stream().anyMatch(f ->
                    f._getHdrFtr().xmlText().contains("PAGE")
                            && f._getHdrFtr().xmlText().contains("NUMPAGES")));
        }
    }
}
