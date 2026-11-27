package com.example.aitools.controller;

import com.example.aitools.common.Result;
import com.example.aitools.service.ppt.ThemeImporter;
import com.example.aitools.service.ppt.UserThemeStore;
import com.example.aitools.utils.AuthUtil;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.*;

/**
 * PPT 模板库：15 套内置模板 + 用户上传的模板。
 *
 * <p>「上传→可用」的链路：pptx 上传 → 解析 theme1.xml 得到配色/字体/圆角阴影
 * → 存成 theme JSON（code 形如 u2-1）→ 前端选它 → 渲染器把它当主题用。
 */
@RestController
@RequestMapping("/api/ppt-template")
@RequiredArgsConstructor
public class PptTemplateController {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String STYLES_JSON = "static/ppt-style/styles.json";

    private final AuthUtil authUtil;
    private final com.example.aitools.mapper.UserMapper userMapper;
    private static final String ROLE_ADMIN = "admin";
    private final UserThemeStore userThemeStore;
    private final com.example.aitools.service.ppt.PptxStructureConverter structureConverter;

    /** 内置 15 套 */
    /** 模板（含上传转换）目前只对管理员开放：先小范围验证，稳了再放开 */
    private void requireAdmin(HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        var u = userMapper.selectById(userId);
        if (u == null || !ROLE_ADMIN.equalsIgnoreCase(u.getRole())) {
            throw new com.example.aitools.exception.BusinessException(
                    com.example.aitools.common.ResultCode.FORBIDDEN.getCode(), "模板管理暂只对管理员开放");
        }
    }

    @GetMapping("/styles")
    public Result<List<Map<String, Object>>> styles(HttpServletRequest request) {
        requireAdmin(request);
        try (InputStream in = new ClassPathResource(STYLES_JSON).getInputStream()) {
            List<Map<String, Object>> rows = MAPPER.readValue(in,
                    new TypeReference<List<Map<String, Object>>>() {
                    });
            for (Map<String, Object> r : rows) {
                r.put("builtin", true);
            }
            return Result.success(rows);
        } catch (Exception e) {
            return Result.fail(500, "模板样式表读取失败：" + e.getMessage());
        }
    }

    /** 我上传的模板（带配色，前端画色卡当封面） */
    @GetMapping("/mine")
    public Result<List<Map<String, Object>>> mine(HttpServletRequest request) {
        requireAdmin(request);
        Long userId = authUtil.getUserIdFromRequest(request);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : userThemeStore.listByUser(userId)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", row.get("code"));
            m.put("name", row.get("name"));
            m.put("builtin", false);
            m.put("source", row.get("source_name"));
            try {
                Map<String, Object> theme = MAPPER.readValue(String.valueOf(row.get("theme_json")),
                        new TypeReference<Map<String, Object>>() {
                        });
                m.put("colors", theme.get("colors"));
                m.put("fonts", theme.get("fonts"));
            } catch (Exception ignored) {
                // 坏数据不阻断列表
            }
            out.add(m);
        }
        return Result.success(out);
    }

    /** 上传一个 pptx，转换成智能体可直接用的模板 */
    @PostMapping("/import")
    public Result<Map<String, Object>> importPptx(@RequestParam("file") MultipartFile file,
                                                  HttpServletRequest request) throws Exception {
        requireAdmin(request);
        Long userId = authUtil.getUserIdFromRequest(request);
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String lower = name.toLowerCase(Locale.ROOT);
        boolean isPptx = lower.endsWith(".pptx");
        boolean isHtml = lower.endsWith(".html") || lower.endsWith(".htm");
        if (!isPptx && !isHtml) {
            return Result.fail(400, "支持 .pptx / .html 两种模板文件");
        }
        if (file.getSize() > 30L * 1024 * 1024) {
            return Result.fail(400, "文件太大（上限 30MB）");
        }
        String code = userThemeStore.nextCode(userId);
        ThemeImporter.Imported imported;
        String templateHtml = null;
        byte[] raw = file.getBytes();
        try (InputStream in = new java.io.ByteArrayInputStream(raw)) {
            imported = isPptx
                    ? ThemeImporter.fromPptx(in, name, code)
                    : ThemeImporter.fromHtml(in, name, code);
        } catch (IllegalArgumentException e) {
            return Result.fail(400, e.getMessage());
        }
        // pptx 额外做「拆成 HTML → 重建 pptx」：拆出来的 HTML 就是这套模板的结构
        if (isPptx) {
            try (InputStream in = new java.io.ByteArrayInputStream(raw)) {
                templateHtml = structureConverter.convert(in, name).html();
            } catch (Exception e) {
                // 结构拆解失败不阻断导入：至少配色还能用，但要在返回里说清楚
                org.slf4j.LoggerFactory.getLogger(PptTemplateController.class)
                        .warn("[ppt-convert] 结构拆解失败 {}: {}", name, e.getMessage());
                templateHtml = null;
            }
        }
        userThemeStore.save(userId, code, imported.suggestedName(), imported.themeJson(), name, templateHtml);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("code", code);
        data.put("name", imported.suggestedName());
        Map<String, Object> theme = MAPPER.readValue(imported.themeJson(),
                new TypeReference<Map<String, Object>>() {
                });
        data.put("colors", theme.get("colors"));
        data.put("structure", templateHtml != null);
        return Result.success(data);
    }

    /** 看这套模板被拆成了什么结构（HTML 原文） */
    @GetMapping(value = "/{code}/html", produces = "text/html;charset=UTF-8")
    public String html(@PathVariable("code") String code, HttpServletRequest request) {
        requireAdmin(request);
        String html = userThemeStore.templateHtml(code);
        return html == null ? "<p>这套模板还没有结构（只支持 .pptx 拆解）</p>" : html;
    }

    @DeleteMapping("/{code}")
    public Result<Void> delete(@PathVariable("code") String code, HttpServletRequest request) {
        requireAdmin(request);
        Long userId = authUtil.getUserIdFromRequest(request);
        userThemeStore.delete(userId, code);
        return Result.success(null);
    }
}
