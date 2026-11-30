package com.example.aitools.service.document;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 压缩包清单 / 按需读取的集成测试。
 *
 * <p>覆盖点：
 * <ul>
 *   <li>清单里能看到条目、类型、大小与首段摘要</li>
 *   <li>路径穿越（../）被拦截并标记，不落盘</li>
 *   <li>嵌套 zip 不解压，标记跳过</li>
 *   <li>按序号读取正文；条目数超过 5 个直接报错</li>
 *   <li>未读条目的提示存在（模型据此判断结论是否完整）</li>
 * </ul>
 */
@SpringBootTest
class ZipArchiveServiceTest {

    @Autowired
    private ZipArchiveService zipArchiveService;

    @Autowired
    private DocumentParser documentParser;

    private byte[] sampleZip() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            put(zos, "docs/项目说明.md", "# 项目说明\n这是第一段摘要内容，用于验证清单摘要。");
            put(zos, "data/list.csv", "name,score\n张三,90\n");
            put(zos, "../evil.txt", "不应该被解压出来");
            put(zos, "inner.zip", "PK");
            put(zos, "logo.png", "binary");
        }
        return bos.toByteArray();
    }

    private void put(ZipOutputStream zos, String name, String content) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    @Test
    void manifestAndRead() throws Exception {
        var file = new ZipArchiveService.ByteMultipartFile("项目资料.zip", sampleZip());
        var archive = zipArchiveService.open(file);
        zipArchiveService.fillSummaries(archive, documentParser);

        String manifest = zipArchiveService.manifest(archive, "项目资料.zip");
        assertTrue(manifest.contains("docs/项目说明.md"), "清单应包含 md 条目");
        assertTrue(manifest.contains("项目说明"), "清单应带摘要");
        assertTrue(manifest.contains("路径不合法"), "路径穿越要被拦截并标记");
        assertTrue(manifest.contains("嵌套压缩包"), "嵌套 zip 不解压");
        assertTrue(manifest.contains("跳过"), "二进制条目要标记跳过");

        var md = archive.entries.stream().filter(e -> e.path.endsWith("项目说明.md")).findFirst().orElse(null);
        assertNotNull(md);
        String text = zipArchiveService.readEntries(archive, List.of(String.valueOf(md.index)), documentParser);
        assertTrue(text.contains("这是第一段摘要内容"), "应按序号读到正文");
        assertTrue(text.contains("未读"), "读完要提示还有多少没读");
    }

    /** zip 里的 xlsx 也要能读：走 DocumentParser 的 xlsx 分支 */
    @Test
    void readsXlsxInsideZip() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            zos.putNextEntry(new ZipEntry("data/季度统计.xlsx"));
            zos.write(buildXlsx());
            zos.closeEntry();
        }
        var archive = zipArchiveService.open(new ZipArchiveService.ByteMultipartFile("a.zip", bos.toByteArray()));
        zipArchiveService.fillSummaries(archive, documentParser);
        String manifest = zipArchiveService.manifest(archive, "a.zip");
        assertTrue(manifest.contains("季度统计.xlsx"));
        String text = zipArchiveService.readEntries(archive, List.of("1"), documentParser);
        assertTrue(text.contains("季度"), "xlsx 单元格内容应被读出：" + text);
        assertTrue(text.contains("1200"), "数值单元格应被读出：" + text);
    }

    private byte[] buildXlsx() throws Exception {
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook()) {
            var sheet = wb.createSheet("汇总");
            var row = sheet.createRow(0);
            row.createCell(0).setCellValue("季度");
            row.createCell(1).setCellValue("1200");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void rejectsTooManyEntriesInOneRead() throws Exception {
        var file = new ZipArchiveService.ByteMultipartFile("a.zip", sampleZip());
        var archive = zipArchiveService.open(file);
        var ex = assertThrows(Exception.class, () ->
                zipArchiveService.readEntries(archive, List.of("1", "2", "3", "4", "5", "6"), documentParser));
        assertTrue(ex.getMessage() != null && ex.getMessage().contains("最多读取 5 个"));
    }

    @Test
    void sameBytesReuseCache() throws Exception {
        byte[] bytes = sampleZip();
        var a1 = zipArchiveService.open(new ZipArchiveService.ByteMultipartFile("x.zip", bytes));
        var a2 = zipArchiveService.open(new ZipArchiveService.ByteMultipartFile("x.zip", bytes));
        assertEquals(a1.entries.size(), a2.entries.size());
        assertEquals(a1.dir.getAbsolutePath(), a2.dir.getAbsolutePath(), "同一份内容应复用同一个解压目录");
    }
}
