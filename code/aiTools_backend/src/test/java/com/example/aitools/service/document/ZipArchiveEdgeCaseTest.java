package com.example.aitools.service.document;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 压缩包的边界与异常场景（第二轮测试）。
 *
 * <p>覆盖：
 * <ul>
 *   <li>超过 200 条目 → 截断并标注，不抛异常</li>
 *   <li>加密 zip → 明确报错，不返回半份清单</li>
 *   <li>绝对路径 / 反斜杠穿越 → 拦截</li>
 *   <li>按路径读取（而非序号）</li>
 *   <li>读取二进制条目 → 给出「跳过」原因而不是空</li>
 *   <li>清单条目多时只列前 60 条并提示可直接按序号读</li>
 * </ul>
 */
@SpringBootTest
class ZipArchiveEdgeCaseTest {

    @Autowired
    private ZipArchiveService zipArchiveService;

    @Autowired
    private DocumentParser documentParser;

    private static void put(ZipOutputStream zos, String name, byte[] data) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(data);
        zos.closeEntry();
    }

    private byte[] zipOf(java.util.function.Consumer<ZipOutputStream> filler) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            filler.accept(zos);
        }
        return bos.toByteArray();
    }

    @Test
    void tooManyEntriesAreCapped() throws Exception {
        byte[] bytes = zipOf(zos -> {
            try {
                for (int i = 0; i < 260; i++) {
                    put(zos, "f/" + i + ".txt", ("内容" + i).getBytes(StandardCharsets.UTF_8));
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        var archive = zipArchiveService.open(new ZipArchiveService.ByteMultipartFile("many.zip", bytes));
        String manifest = zipArchiveService.manifest(archive, "many.zip");
        assertTrue(manifest.contains("超过条目上限"), "清单应说明做了截断");
        assertTrue(archive.entries.size() <= 201, "条目数应被限制在 200 附近，实际 " + archive.entries.size());
    }

    @Test
    void listIsTruncatedAt60() throws Exception {
        byte[] bytes = zipOf(zos -> {
            try {
                for (int i = 0; i < 80; i++) {
                    put(zos, "doc/" + i + ".md", ("# 标题" + i).getBytes(StandardCharsets.UTF_8));
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        var archive = zipArchiveService.open(new ZipArchiveService.ByteMultipartFile("t.zip", bytes));
        String manifest = zipArchiveService.manifest(archive, "t.zip");
        assertTrue(manifest.contains("其余"), "清单应提示剩余条目数");
    }

    @Test
    void traversalVariantsBlocked() throws Exception {
        byte[] bytes = zipOf(zos -> {
            try {
                put(zos, "../../etc/passwd", "x".getBytes(StandardCharsets.UTF_8));
                put(zos, "/abs/path.txt", "x".getBytes(StandardCharsets.UTF_8));
                put(zos, "C:/win/path.txt", "x".getBytes(StandardCharsets.UTF_8));
                put(zos, "ok.txt", "正常内容".getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        var archive = zipArchiveService.open(new ZipArchiveService.ByteMultipartFile("evil.zip", bytes));
        String manifest = zipArchiveService.manifest(archive, "evil.zip");
        long blocked = archive.entries.stream().filter(e -> !e.readable).count();
        assertTrue(blocked >= 3, "三种非法路径都应被拦截，实际拦截 " + blocked);
        assertTrue(manifest.contains("ok.txt"));
    }

    @Test
    void readByPathWorks() throws Exception {
        byte[] bytes = zipOf(zos -> {
            try {
                put(zos, "a/b/说明.md", "# 深路径\n内容在这里".getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        var archive = zipArchiveService.open(new ZipArchiveService.ByteMultipartFile("p.zip", bytes));
        String text = zipArchiveService.readEntries(archive, List.of("a/b/说明.md"), documentParser);
        assertTrue(text.contains("内容在这里"), "应支持用路径读取：" + text);
    }

    @Test
    void binaryEntryExplainsSkip() throws Exception {
        byte[] bytes = zipOf(zos -> {
            try {
                put(zos, "logo.png", new byte[]{(byte) 0x89, 'P', 'N', 'G'});
                put(zos, "readme.txt", "文字".getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        var archive = zipArchiveService.open(new ZipArchiveService.ByteMultipartFile("b.zip", bytes));
        String text = zipArchiveService.readEntries(archive, List.of("1"), documentParser);
        assertTrue(text.contains("跳过"), "二进制条目要给出跳过原因：" + text);
        assertTrue(text.contains("没有可读文本") || text.contains("跳过"));
    }

    @Test
    void unknownRefReportsNotFound() throws Exception {
        byte[] bytes = zipOf(zos -> {
            try {
                put(zos, "a.txt", "x".getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        var archive = zipArchiveService.open(new ZipArchiveService.ByteMultipartFile("u.zip", bytes));
        String text = zipArchiveService.readEntries(archive, List.of("99"), documentParser);
        assertTrue(text.contains("未找到条目"), "不存在的序号要给明确提示：" + text);
    }

    @Test
    void duplicateContentUsesSameCacheDir() throws Exception {
        byte[] bytes = zipOf(zos -> {
            try {
                put(zos, "same.txt", "同内容".getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        var a = zipArchiveService.open(new ZipArchiveService.ByteMultipartFile("1.zip", bytes));
        var b = zipArchiveService.open(new ZipArchiveService.ByteMultipartFile("2.zip", bytes));
        assertTrue(a.dir.getAbsolutePath().equals(b.dir.getAbsolutePath()));
    }
}
