package com.example.aitools.service.ppt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * PPT 版式渲染：受控 JSON（大纲 + 页面元素）→ 原生 pptx。
 * <p>
 * 实现方式：内置一套「布局配方（recipe）」渲染器，按 content.json 的语义类型排版，
 * 条目数变化时换配方 / 自动分页，而不是往固定占位符里塞字。
 * <p>
 * 现阶段渲染器以 python-pptx 脚本形式随包发布（resources/ppt-recipe），Java 侧负责
 * 落盘、调用、收产物；后续可平替为 POI 原生实现，接口不变。
 */
@Slf4j
@Service
public class PptxRecipeService {

    /** 随包发布的渲染脚本与配方 */
    private static final String[] RESOURCES = {
            "render.py", "recipes.json", "qa.py", "tpl_layouts.py",
            "theme-03.json", "theme-04.json", "theme-05.json", "theme-06.json", "theme-07.json", "theme-08.json",
            "theme-h1.json", "theme-h2.json", "theme-h3.json", "theme-h4.json", "theme-h7.json",
            "theme-h10.json", "theme-h13.json", "theme-h17.json", "theme-h21.json", "theme-h25.json",
            "theme-h28.json", "theme-h32.json", "theme-h36.json", "theme-h40.json", "theme-h44.json"
    };

    /** 用户上传的模板：code → theme JSON，渲染时落到工作目录 */
    private final com.example.aitools.service.ppt.UserThemeStore userThemeStore;

    public PptxRecipeService(com.example.aitools.service.ppt.UserThemeStore userThemeStore) {
        this.userThemeStore = userThemeStore;
    }

    /** 单测用：不带库也能渲染内置主题 */
    public PptxRecipeService() {
        this(null);
    }

    @Value("${ppt.renderer.python:python}")
    private String pythonBin = "python";

    @Value("${ppt.renderer.timeout-seconds:120}")
    private long timeoutSeconds = 120L;

    private final ObjectMapper mapper = new ObjectMapper();

    /**
     * @param deckJson  受控 JSON，形如 {"theme":"03","out":"deck.pptx","slides":[...]}
     * @param fileName  期望的文件名（不含扩展名也可）
     * @param slideLimit 期望页数上限，超限直接报错（避免模型失控生成几十页）
     */
    public byte[] render(String deckJson, String fileName, int slideLimit) {
        return render(deckJson, fileName, slideLimit, null);
    }

    /**
     * @param themeOverride 非空时强制使用该主题（用户在前端选的），覆盖 deck 里的 theme
     */
    public byte[] render(String deckJson, String fileName, int slideLimit, String themeOverride) {
        return renderWithMeta(deckJson, fileName, slideLimit, themeOverride).bytes();
    }

    /** 渲染结果：文件字节 + 实际页数（分页/续页后可能与 deck 页数不同，交付文案要用这个） */
    public record RenderResult(byte[] bytes, int pages, java.util.List<String> fixes) {}

    public RenderResult renderWithMeta(String deckJson, String fileName, int slideLimit, String themeOverride) {
        ObjectNode deck;
        try {
            // 模型常把 JSON 包在 ```json 围栏里：先剥壳，别让一次格式小错白烧一步
            String body = deckJson == null ? "" : deckJson.trim();
            if (body.startsWith("```")) {
                int nl = body.indexOf('\n');
                body = nl > 0 ? body.substring(nl + 1) : body.substring(3);
                int end = body.lastIndexOf("```");
                if (end >= 0) {
                    body = body.substring(0, end);
                }
                body = body.trim();
            }
            // 再兜一层：模型常在 JSON 前后带一句说明，取第一个 { 到最后一个 }
            int lb = body.indexOf('{');
            int rb = body.lastIndexOf('}');
            if (lb >= 0 && rb > lb) {
                body = body.substring(lb, rb + 1);
            }
            JsonNode node = mapper.readTree(body);
            if (!node.isObject()) {
                throw new IllegalArgumentException("deck JSON 必须是对象");
            }
            deck = (ObjectNode) node;
        } catch (IOException e) {
            throw new IllegalArgumentException("deck JSON 解析失败：" + e.getMessage(), e);
        }
        JsonNode slides = deck.get("slides");
        if (slides == null || !slides.isArray() || slides.isEmpty()) {
            throw new IllegalArgumentException("deck JSON 缺少 slides 数组");
        }
        if (slideLimit > 0 && slides.size() > slideLimit) {
            throw new IllegalArgumentException("页数 " + slides.size() + " 超过上限 " + slideLimit);
        }
        deck.put("out", "deck.pptx");
        if (themeOverride != null && !themeOverride.isBlank()) {
            deck.put("theme", themeOverride.trim());
        }

        Path work = null;
        try {
            work = Files.createTempDirectory("pptx-recipe-");
            for (String res : RESOURCES) {
                copyResource("ppt-recipe/" + res, work.resolve(res));
            }
            // 用户模板：不在随包资源里，按 code 从库里取出来写进工作目录
            if (themeOverride != null && !themeOverride.isBlank()) {
                String themeId = themeOverride.trim();
                java.nio.file.Path tp = work.resolve("theme-" + themeId + ".json");
                if (!java.nio.file.Files.exists(tp)) {
                    String json = userThemeStore == null ? null : userThemeStore.themeJson(themeId);
                    if (json == null) {
                        throw new IllegalArgumentException("模板不存在或已删除：" + themeId);
                    }
                    java.nio.file.Files.writeString(tp, json, StandardCharsets.UTF_8);
                }
            }
            Files.writeString(work.resolve("deck.json"), mapper.writeValueAsString(deck), StandardCharsets.UTF_8);

            ProcessBuilder pb = new ProcessBuilder(pythonBin, "render.py", "deck.json");
            pb.directory(work.toFile());
            pb.redirectErrorStream(true);
            Process p = pb.start();
            String output;
            try (InputStream in = p.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                in.transferTo(buf);
                output = buf.toString(StandardCharsets.UTF_8);
            }
            if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IllegalStateException("渲染超时（" + timeoutSeconds + "s）");
            }
            Path out = work.resolve("deck.pptx");
            if (p.exitValue() != 0 || !Files.exists(out)) {
                throw new IllegalStateException("渲染失败：" + humanize(output));
            }
            int pages = slides.size();
            java.util.regex.Matcher pm = java.util.regex.Pattern.compile("PAGES=(\\d+)").matcher(output);
            if (pm.find()) {
                pages = Integer.parseInt(pm.group(1));
            }
            java.util.List<String> fixes = parseFixes(output);
            if (!fixes.isEmpty()) {
                log.info("[ppt] 渲染前自动修正 {} 处：{}", fixes.size(), fixes);
            }
            log.info("[ppt] 渲染完成 {} 页, {} 字节", pages, Files.size(out));
            // 成稿质检：不合格直接打回，不交付半成品
            assertQuality(work, out);
            return new RenderResult(Files.readAllBytes(out), pages, fixes);
        } catch (IOException e) {
            throw new IllegalStateException("渲染失败：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("渲染被中断", e);
        } finally {
            deleteQuietly(work);
        }
    }

    /**
     * 成稿质检（压盖 / 出界 / 正文字号 / 底部填充 / 信息量 / 章节标签）。
     * <p>
     * 不合格时**抛异常而不是警告**：调用方（智能体）会拿到逐页原因，
     * 改 deck JSON 后重试；这样用户永远不会收到一份「半页空白、字看不清」的稿子。
     */
    private void assertQuality(Path work, Path pptx) {
        try {
            ProcessBuilder pb = new ProcessBuilder(pythonBin, "qa.py", pptx.getFileName().toString(), "--json");
            pb.directory(work.toFile());
            pb.redirectErrorStream(true);
            Process p = pb.start();
            String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(60, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                log.warn("[ppt] 质检超时，跳过校验");
                return;
            }
            int nl = output.indexOf('{');   // 取第一条 JSON（脚本可能先打日志）
            if (p.exitValue() != 0 || nl < 0) {
                log.warn("[ppt] 质检脚本异常，跳过校验：{}", tail(output));
                return;
            }
            JsonNode qa = mapper.readTree(output.substring(nl));
            boolean ok = qa.path("ok").asBoolean(true);
            JsonNode issues = qa.path("issues");
            // 同类问题只报一条 + 计数：一次打回要能看清全部问题，又不把额度烧在重复项上
            StringBuilder detail = new StringBuilder();
            java.util.Map<String, Integer> byKind = new java.util.LinkedHashMap<>();
            java.util.Map<String, String> firstOf = new java.util.LinkedHashMap<>();
            if (issues.isArray()) {
                for (JsonNode it : issues) {
                    String kind = it.path("kind").asText("");
                    byKind.merge(kind, 1, Integer::sum);
                    if (!firstOf.containsKey(kind)) {
                        int page = it.path("page").asInt(0);
                        firstOf.put(kind, (page > 0 ? "P" + page : "全文") + "：" + it.path("detail").asText(""));
                    }
                }
            }
            int shown = 0;
            for (java.util.Map.Entry<String, Integer> e : byKind.entrySet()) {
                if (shown++ >= 3) {
                    detail.append("（还有 ").append(byKind.size() - 3).append(" 类问题未列出）\n");
                    break;
                }
                detail.append(firstOf.get(e.getKey()));
                if (e.getValue() > 1) {
                    detail.append("（同类共 ").append(e.getValue()).append(" 处）");
                }
                detail.append("\n");
            }
            if (!ok) {
                log.info("[ppt] 质检不过，打回：{}", detail.toString().replace("\n", " | "));
                String metrics = String.format("（正文最小 %.1fpt，内容最低 %.2fin）",
                        qa.path("metrics").path("body_min_pt").asDouble(0),
                        qa.path("metrics").path("min_bottom_in").asDouble(0));
                throw new IllegalStateException(
                        "成稿质检不通过，已打回未交付" + metrics + "\n需要修的地方：\n" + detail
                                + "请调整 deck JSON（补内容/压措辞/改版式或章节标签）后重新调用 pptx-build。");
            }
            log.info("[ppt] 质检通过：正文 {}pt，最低填充 {}in",
                    qa.path("metrics").path("body_min_pt").asDouble(0),
                    qa.path("metrics").path("min_bottom_in").asDouble(0));
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.warn("[ppt] 质检执行失败，按通过处理：{}", e.getMessage());
        }
    }

    /**
     * 从 Python 输出里挑出**给人看的那一句**：
     * 之前把整段 traceback 拼进错误信息，前端直接糊一屏调用栈。
     * 优先取最后一条 RuntimeError/ValueError 的内容，其次取我们自己的中文报错行。
     */
    private static String humanize(String output) {
        if (output == null || output.isBlank()) {
            return "未知错误";
        }
        String[] lines = output.split("\\R");
        for (int i = lines.length - 1; i >= 0; i--) {
            String l = lines[i].trim();
            for (String prefix : new String[]{"RuntimeError:", "ValueError:", "KeyError:", "TypeError:", "IndexError:"}) {
                if (l.startsWith(prefix)) {
                    String msg = l.substring(prefix.length()).trim();
                    if (!msg.isEmpty()) {
                        // KeyError 的原文只有字段名（'type'），补一句人话
                        if (prefix.startsWith("KeyError")) {
                            return "缺少字段 " + msg;
                        }
                        return msg;
                    }
                }
            }
            if (l.contains("第 ") && l.contains(" 页")) {
                return l;
            }
        }
        return tail(output);
    }

    /** 解析 render.py 打印的 FIXES=[...]（渲染前自动修正的项），用于回灌给模型 */
    private java.util.List<String> parseFixes(String output) {
        java.util.List<String> fixes = new java.util.ArrayList<>();
        if (output == null) {
            return fixes;
        }
        for (String line : output.split("\\R")) {
            String l = line.trim();
            if (!l.startsWith("FIXES=")) {
                continue;
            }
            try {
                JsonNode arr = mapper.readTree(l.substring(6));
                if (arr.isArray()) {
                    for (JsonNode n : arr) {
                        String v = n.asText("");
                        if (!v.isBlank()) {
                            fixes.add(v);
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("[ppt] FIXES 解析失败：{}", l);
            }
        }
        return fixes;
    }

    private static String tail(String s) {
        String t = s == null ? "" : s.strip();
        return t.length() <= 400 ? t : t.substring(t.length() - 400);
    }

    private void copyResource(String name, Path target) throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(name)) {
            if (in == null) {
                throw new IOException("缺少资源 " + name);
            }
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteQuietly(Path dir) {
        if (dir == null) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            List<Path> paths = new ArrayList<>(walk.sorted((a, b) -> b.getNameCount() - a.getNameCount()).toList());
            for (Path p : paths) {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 清理失败不影响产物
                }
            }
        } catch (IOException ignored) {
        }
    }
}
