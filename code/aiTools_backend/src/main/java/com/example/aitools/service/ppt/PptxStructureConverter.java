package com.example.aitools.service.ppt;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.TimeUnit;

/**
 * 模板结构转换：pptx → HTML → pptx。
 *
 * <p>两条命令跑在临时目录里：先把上传文件按形状/坐标/文字拆成绝对定位 HTML，
 * 再按这份 HTML 重建一份 pptx 骨架。重建出来的就是「用户模板的版式」，
 * 后续把文字按角色替换即可出稿（不再是我们自己的 15 套版式）。
 */
@Slf4j
@Service
public class PptxStructureConverter {

    private static final String[] SCRIPTS = {"pptx2html.py", "fill.py", "html2pptx.py"};

    @Value("${ppt.renderer.python:python}")
    private String pythonBin;

    /** 转换结果：HTML 结构 + 重建的 pptx 字节 */
    public record Structure(String html, byte[] pptx) {
    }

    public Structure convert(InputStream in, String fileName) throws Exception {
        Path work = Files.createTempDirectory("ppt-convert-");
        try {
            for (String s : SCRIPTS) {
                copy("ppt-convert/" + s, work.resolve(s));
            }
            Path src = work.resolve("in.pptx");
            Files.copy(in, src, java.nio.file.StandardCopyOption.REPLACE_EXISTING);

            run(work, "pptx2html.py", "in.pptx", "out.html");
            // 给每个文字块打角色（title/item/metric/footer…），版式才能真正被复用
            run(work, "fill.py", "roles", "out.html", "roles.html");
            run(work, "html2pptx.py", "out.html", "out.pptx");

            String html = Files.readString(work.resolve("roles.html"), StandardCharsets.UTF_8);
            byte[] pptx = Files.readAllBytes(work.resolve("out.pptx"));
            log.info("[ppt-convert] {} 拆解完成：HTML {} 字符，重建 {} 字节", fileName, html.length(), pptx.length);
            return new Structure(html, pptx);
        } finally {
            deleteQuietly(work);
        }
    }

    private void run(Path work, String... args) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(
                concat(new String[]{pythonBin}, args));
        pb.directory(work.toFile());
        pb.redirectErrorStream(true);
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!p.waitFor(120, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IllegalStateException("模板转换超时：" + args[0]);
        }
        if (p.exitValue() != 0) {
            throw new IllegalStateException("模板转换失败（" + args[0] + "）：" + tail(out));
        }
    }

    private static String[] concat(String[] head, String[] tail) {
        String[] all = new String[head.length + tail.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(tail, 0, all, head.length, tail.length);
        return all;
    }

    private static String tail(String s) {
        String t = s == null ? "" : s.strip();
        return t.length() <= 300 ? t : t.substring(t.length() - 300);
    }

    private void copy(String res, Path target) throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(res)) {
            if (in == null) {
                throw new IOException("缺少资源 " + res);
            }
            Files.copy(in, target);
        }
    }

    private static void deleteQuietly(Path dir) {
        try (var walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 临时目录清理失败不影响结果
                }
            });
        } catch (IOException ignored) {
            // 同上
        }
    }
}
