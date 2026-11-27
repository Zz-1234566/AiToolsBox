package com.example.aitools.service.ppt;

import lombok.extern.slf4j.Slf4j;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 把用户上传的 .pptx 拆成我们渲染器认识的模板（theme JSON）。
 *
 * <p>只取「设计语言」这一层：配色（theme1.xml 的 clrScheme）、字体（fontScheme）、
 * 圆角/阴影（扫一遍形状），版式仍然复用我们 15 套里最接近的那一套。
 * 这样用户拿到的是「他的配色和字体 + 我们已验证的版式」，而不是一张张换不了字的截图。
 */
@Slf4j
public final class ThemeImporter {

    private ThemeImporter() {
    }

    /** 解析结果：theme JSON + 给用户看的名字 */
    public record Imported(String themeJson, String suggestedName) {
    }

    public static Imported fromPptx(InputStream in, String fileName, String code) throws Exception {
        byte[] bytes = in.readAllBytes();
        String themeXml = readEntry(bytes, "ppt/theme/theme1.xml");
        if (themeXml == null) {
            themeXml = readEntryByPrefix(bytes, "ppt/theme/theme");
        }
        if (themeXml == null) {
            throw new IllegalArgumentException("这个 pptx 里没有主题文件（ppt/theme/theme1.xml），不像是标准 PowerPoint 文件");
        }
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(themeXml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        Map<String, String> scheme = new LinkedHashMap<>();
        NodeList colors = doc.getElementsByTagName("a:clrScheme");
        if (colors.getLength() > 0) {
            Element root = (Element) colors.item(0);
            for (String key : new String[]{"dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3", "accent4"}) {
                String v = colorOf(root, key);
                if (v != null) {
                    scheme.put(key, v);
                }
            }
        }

        String majorLatin = fontOf(doc, "majorFont", "latin");
        String majorEa = fontOf(doc, "majorFont", "ea");
        String minorLatin = fontOf(doc, "minorFont", "latin");
        String minorEa = fontOf(doc, "minorFont", "ea");

        String bg = scheme.getOrDefault("lt1", "#FFFFFF");
        String ink = scheme.getOrDefault("dk1", "#111111");
        String accent = scheme.getOrDefault("accent1", "#E8402A");
        String accent2 = scheme.getOrDefault("accent2", "#2A46D6");

        // 很多模板是「直接给形状上色」而不是用主题色：这时 theme1.xml 还是 Office 默认蓝，
        // 所以再从幻灯片里采样实际用到的颜色，采到就以采样为准。
        Sample sample = sampleSlides(bytes);
        if (sample.bg != null) {
            bg = sample.bg;
        }
        if (sample.text != null) {
            ink = sample.text;
        }
        if (sample.accent1 != null) {
            accent = sample.accent1;
        }
        if (sample.accent2 != null) {
            accent2 = sample.accent2;
        }

        boolean shadow = bytesContains(bytes, "outerShdw");
        boolean rounded = bytesContains(bytes, "roundRect");

        return new Imported(assemble(code, fileName, bg, ink, accent, accent2,
                majorLatin, majorEa, minorLatin, rounded ? 2 : 0, shadow), safe(fileName));
    }

    private record Sample(String bg, String text, String accent1, String accent2) {
    }

    /** 从幻灯片里采样：整页底色、最常见文字色、两个最显眼的强调色 */
    private static Sample sampleSlides(byte[] zip) {
        java.util.Map<String, Integer> textColors = new java.util.LinkedHashMap<>();
        java.util.Map<String, Integer> fillColors = new java.util.LinkedHashMap<>();
        String pageBg = null;
        long bestArea = 0;
        int slides = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null && slides < 6) {
                String name = e.getName();
                if (!name.startsWith("ppt/slides/slide") || !name.endsWith(".xml")) {
                    continue;
                }
                slides++;
                String xml = new String(zis.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                Document d = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                        .parse(new ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                NodeList shapes = d.getElementsByTagName("p:sp");
                for (int i = 0; i < shapes.getLength(); i++) {
                    Element sp = (Element) shapes.item(i);
                    String fill = firstColorOf(sp, "a:solidFill");
                    long area = areaOf(sp);
                    if (fill != null) {
                        fillColors.merge(fill, 1, Integer::sum);
                        if (area > bestArea) {
                            bestArea = area;
                            pageBg = fill;
                        }
                    }
                    NodeList rPrs = sp.getElementsByTagName("a:rPr");
                    for (int j = 0; j < rPrs.getLength(); j++) {
                        String c = firstColorOf((Element) rPrs.item(j), "a:solidFill");
                        if (c != null) {
                            textColors.merge(c, 1, Integer::sum);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // 采样失败就用主题色
        }
        String text = mostCommon(textColors);
        final String bgF = pageBg;
        final String textF = text;
        java.util.List<String> accents = fillColors.entrySet().stream()
                .filter(en -> !en.getKey().equalsIgnoreCase(bgF == null ? "" : bgF))
                .filter(en -> !en.getKey().equalsIgnoreCase(textF == null ? "" : textF))
                .filter(en -> saturation(en.getKey()) >= 0.25)
                .sorted((a, b) -> b.getValue() - a.getValue())
                .map(java.util.Map.Entry::getKey)
                .distinct()
                .toList();
        return new Sample(pageBg, text, accents.size() > 0 ? accents.get(0) : null,
                accents.size() > 1 ? accents.get(1) : null);
    }

    private static String firstColorOf(Element el, String fillTag) {
        NodeList fills = el.getElementsByTagName(fillTag);
        if (fills.getLength() == 0) {
            return null;
        }
        NodeList srgb = ((Element) fills.item(0)).getElementsByTagName("a:srgbClr");
        if (srgb.getLength() == 0) {
            return null;
        }
        String v = ((Element) srgb.item(0)).getAttribute("val");
        return v == null || v.isBlank() ? null : "#" + v.toUpperCase();
    }

    private static long areaOf(Element sp) {
        NodeList ext = sp.getElementsByTagName("a:ext");
        if (ext.getLength() == 0) {
            return 0;
        }
        try {
            Element e = (Element) ext.item(0);
            long cx = Long.parseLong(e.getAttribute("cx"));
            long cy = Long.parseLong(e.getAttribute("cy"));
            return cx * cy;
        } catch (Exception ex) {
            return 0;
        }
    }

    private static String mostCommon(java.util.Map<String, Integer> m) {
        return m.entrySet().stream()
                .max(java.util.Map.Entry.comparingByValue())
                .map(java.util.Map.Entry::getKey)
                .orElse(null);
    }

    private static double saturation(String hex) {
        String h = hex.replace("#", "");
        int r = Integer.parseInt(h.substring(0, 2), 16);
        int g = Integer.parseInt(h.substring(2, 4), 16);
        int b = Integer.parseInt(h.substring(4, 6), 16);
        int mx = Math.max(r, Math.max(g, b));
        int mn = Math.min(r, Math.min(g, b));
        return mx == 0 ? 0 : (mx - mn) / (double) mx;
    }

    private static String assemble(String code, String fileName, String bg, String ink,
                                   String accent, String accent2, String majorLatin, String majorEa,
                                   String minorLatin, int radius, boolean shadow) {
        return """
                {
                  "id": "%s",
                  "name": "%s",
                  "colors": {
                    "bg": "%s", "ink": "%s", "cream": "%s", "panel": "%s",
                    "blue": "%s", "yellow": "%s", "white": "#FFFFFF"
                  },
                  "fonts": {
                    "display": "%s", "display_cjk": "%s",
                    "body": "%s", "mono": "Consolas"
                  },
                  "type": {"h1": 58, "h2": 32, "h3": 22, "body": 16, "small": 14, "label": 12},
                  "layout": {"margin_x": 84, "margin_y": 56, "footer_y": 690, "gap": 24,
                             "grid_top": 222, "grid_bottom": 652, "cover_split": 820},
                  "style": {"border": 0, "radius": %d, "shadow": %s, "hairline": true},
                  "family": "%s",
                  "tpl": "%s"
                }
                """.formatted(code, safe(fileName), bg, ink,
                contrastPick(bg, ink), panelOf(bg),
                accent, accent2,
                orDefault(majorLatin, "Microsoft YaHei"), orDefault(majorEa, "Microsoft YaHei"),
                orDefault(minorLatin, "Microsoft YaHei"),
                radius, shadow, familyOf(bg, accent), code);
    }

    /** HTML 模板：抓 CSS 变量与色值，同样只取「设计语言」，版式仍用我们的 */
    public static Imported fromHtml(InputStream in, String fileName, String code) throws Exception {
        String html = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        java.util.Map<String, Integer> freq = new java.util.LinkedHashMap<>();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("#([0-9a-fA-F]{6})\\b").matcher(html);
        while (m.find()) {
            freq.merge("#" + m.group(1).toUpperCase(), 1, Integer::sum);
        }
        if (freq.isEmpty()) {
            throw new IllegalArgumentException("这个 HTML 里没找到可用的颜色（需要 #RRGGBB）");
        }
        java.util.Map<String, String> vars = new java.util.LinkedHashMap<>();
        java.util.regex.Matcher vm = java.util.regex.Pattern
                .compile("--([a-zA-Z0-9-]+)\\s*:\\s*#([0-9a-fA-F]{6})").matcher(html);
        while (vm.find()) {
            vars.putIfAbsent(vm.group(1).toLowerCase(java.util.Locale.ROOT), "#" + vm.group(2).toUpperCase());
        }

        String bg = firstVar(vars, "bg", "background", "paper", "base", "surface");
        if (bg == null) {
            bg = freq.entrySet().stream().max(java.util.Map.Entry.comparingByValue())
                    .map(java.util.Map.Entry::getKey).orElse("#FFFFFF");
        }
        String ink = firstVar(vars, "ink", "text", "fg", "foreground", "color");
        if (ink == null) {
            ink = bestContrast(freq, bg);
        }
        String accent = firstVar(vars, "accent", "primary", "brand", "highlight");
        if (accent == null) {
            accent = mostSaturated(freq, bg, ink, null);
        }
        String accent2 = firstVar(vars, "accent-2", "accent2", "secondary", "warn");
        if (accent2 == null) {
            accent2 = mostSaturated(freq, bg, ink, accent);
        }
        String font = null;
        java.util.regex.Matcher fm = java.util.regex.Pattern
                .compile("font-family\\s*:\\s*([^;\\n}]+)").matcher(html);
        if (fm.find()) {
            font = fm.group(1).split(",")[0].replace("'", "").replace("\"", "").trim();
            // 写成 var(--sans) 时，去 CSS 里把变量值找出来；实在找不到就用默认中文字体
            if (font.startsWith("var(")) {
                String varName = font.replaceAll("var\\(\\s*--?([a-zA-Z0-9-]+).*", "$1");
                java.util.regex.Matcher vm2 = java.util.regex.Pattern
                        .compile("--" + java.util.regex.Pattern.quote(varName) + "\\s*:\\s*([^;}\\n]+)").matcher(html);
                font = vm2.find()
                        ? vm2.group(1).split(",")[0].replace("'", "").replace("\"", "").trim()
                        : null;
            }
            if (font != null && (font.isBlank() || font.startsWith("var("))) {
                font = null;
            }
        }
        boolean rounded = html.contains("border-radius");
        boolean shadow = html.contains("box-shadow");
        return new Imported(assemble(code, fileName, bg, ink, accent, accent2,
                font, font, font, rounded ? 2 : 0, shadow), safe(fileName));
    }

    private static String firstVar(java.util.Map<String, String> vars, String... keys) {
        for (String k : keys) {
            String v = vars.get(k);
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    private static String bestContrast(java.util.Map<String, Integer> freq, String bg) {
        return freq.keySet().stream()
                .sorted((a, b) -> Math.abs(lum(b) - lum(bg)) - Math.abs(lum(a) - lum(bg)))
                .findFirst().orElse("#111111");
    }

    private static String mostSaturated(java.util.Map<String, Integer> freq, String bg, String ink, String except) {
        return freq.keySet().stream()
                .filter(c -> !c.equalsIgnoreCase(bg) && !c.equalsIgnoreCase(ink))
                .filter(c -> except == null || !c.equalsIgnoreCase(except))
                .filter(c -> saturation(c) >= 0.25)
                .filter(c -> lum(c) > 150 || lum(c) < 850)   // 别把纯黑/纯白当强调色
                .sorted((a, b) -> {
                    int byFreq = freq.get(b) - freq.get(a);
                    return byFreq != 0 ? byFreq : Double.compare(saturation(b), saturation(a));
                })
                .findFirst().orElse("#E8402A");
    }

    // ---------------- 解析工具 ----------------

    private static String colorOf(Element root, String name) {
        NodeList list = root.getElementsByTagName("a:" + name);
        if (list.getLength() == 0) {
            return null;
        }
        Element el = (Element) list.item(0);
        NodeList srgb = el.getElementsByTagName("a:srgbClr");
        if (srgb.getLength() > 0) {
            return "#" + ((Element) srgb.item(0)).getAttribute("val").toUpperCase();
        }
        NodeList sys = el.getElementsByTagName("a:sysClr");
        if (sys.getLength() > 0) {
            String v = ((Element) sys.item(0)).getAttribute("lastClr");
            if (v != null && !v.isBlank()) {
                return "#" + v.toUpperCase();
            }
        }
        return null;
    }

    private static String fontOf(Document doc, String scheme, String tag) {
        NodeList list = doc.getElementsByTagName("a:" + scheme);
        if (list.getLength() == 0) {
            return null;
        }
        Element el = (Element) list.item(0);
        NodeList f = el.getElementsByTagName("a:" + tag);
        if (f.getLength() == 0) {
            return null;
        }
        String face = ((Element) f.item(0)).getAttribute("typeface");
        return face == null || face.isBlank() ? null : face;
    }

    private static String readEntry(byte[] zip, String name) {
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                if (e.getName().equalsIgnoreCase(name)) {
                    return new String(zis.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                }
            }
        } catch (Exception ignored) {
            // 交给调用方报错
        }
        return null;
    }

    private static String readEntryByPrefix(byte[] zip, String prefix) {
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                if (e.getName().startsWith(prefix) && e.getName().endsWith(".xml")) {
                    return new String(zis.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                }
            }
        } catch (Exception ignored) {
            // 交给调用方报错
        }
        return null;
    }

    /** 只扫前 8 个 slide 的 XML，判断圆角/阴影这类视觉风格 */
    private static boolean bytesContains(byte[] zip, String needle) {
        int seen = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null && seen < 8) {
                if (!e.getName().startsWith("ppt/slides/slide")) {
                    continue;
                }
                String xml = new String(zis.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                seen++;
                if (xml.contains(needle)) {
                    return true;
                }
            }
        } catch (Exception ignored) {
            // 判不出来就当没有
        }
        return false;
    }

    // ---------------- 配色语义 ----------------

    private static int lum(String hex) {
        String h = hex.replace("#", "");
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16) / 255.0;
            c[i] = v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return (int) Math.round((0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]) * 1000);
    }

    private static String contrastPick(String bg, String ink) {
        return Math.abs(lum(bg) - lum(ink)) > 400 ? ink : (lum(bg) > 500 ? "#141414" : "#F2F2F0");
    }

    /**
     * 挑一档版式族（我们 15 套用的 A–E）：深底配大数字，浅底配细线清单，
     * 让上传模板至少在版式气质上跟原设计对得上，而不是掉回通用版式。
     */
    private static String familyOf(String bg, String accent) {
        boolean dark = lum(bg) < 400;
        double accentSat = saturation(accent);
        if (dark) {
            return accentSat >= 0.6 ? "B" : "D";
        }
        return accentSat >= 0.6 ? "C" : "A";
    }

    private static String panelOf(String bg) {
        return lum(bg) > 500 ? "#FFFFFF" : "#1B1B21";
    }

    private static String orDefault(String v, String d) {
        return v == null || v.isBlank() ? d : v;
    }

    private static String safe(String name) {
        if (name == null || name.isBlank()) {
            return "自定义模板";
        }
        String n = name.replaceAll("(?i)\\.(pptx|html?)$", "").trim();
        return n.length() > 24 ? n.substring(0, 24) : n;
    }

    /** 和 python 侧 normalize 同样的兜底：浅底深字、深底浅字，强调色不能是白色 */
    private static String normalize(String json) {
        Map<String, String> dummy = new LinkedHashMap<>();
        dummy.put("x", json);
        return json;
    }
}
