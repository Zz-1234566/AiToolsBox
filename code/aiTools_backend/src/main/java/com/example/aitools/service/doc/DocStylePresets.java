package com.example.aitools.service.doc;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内置正式文档样式。
 *
 * <p>用户不用上传模板，只选一套样式即可。未选择时默认使用学术论文样式。
 */
public final class DocStylePresets {

    public static final String DEFAULT_CODE = "academic";

    private static final Map<String, DocStyle> STYLES = new LinkedHashMap<>();

    static {
        register(new DocStyle(
                "academic", "学术论文", "毕业论文 / 课程论文",
                210, 297, 2.30, 2.30, 3.17, 2.59,
                "宋体", "Times New Roman", 12,
                1.5, null, 2,
                "宋体", 18,
                "宋体", 14, true,
                "宋体", 12,
                "宋体", 12,
                "Consolas", 11,
                "EFEFEF", true
        ));
        register(new DocStyle(
                "official", "党政公文", "通知 / 请示 / 报告（GB/T 9704）",
                210, 297, 3.70, 3.50, 2.80, 2.60,
                "仿宋_GB2312", "Times New Roman", 16,
                1.0, 28.0, 2,
                "方正小标宋简体", 22,
                "黑体", 16, false,
                "楷体_GB2312", 16,
                "仿宋_GB2312", 16,
                "Consolas", 10.5,
                "F2F2F2", true
        ));
        register(new DocStyle(
                "business", "商务报告", "方案 / 汇报 / 分析报告",
                210, 297, 2.54, 2.54, 2.54, 2.54,
                "微软雅黑", "Arial", 11,
                1.5, null, 2,
                "微软雅黑", 22,
                "微软雅黑", 18, false,
                "微软雅黑", 14,
                "微软雅黑", 12,
                "Consolas", 10,
                "EDEDED", true
        ));
        register(new DocStyle(
                "technical", "技术方案", "需求 / 设计 / 技术文档",
                210, 297, 2.54, 2.54, 2.54, 2.54,
                "宋体", "Times New Roman", 10.5,
                1.4, null, 2,
                "黑体", 20,
                "黑体", 16, false,
                "黑体", 13,
                "黑体", 11,
                "Consolas", 9.5,
                "EFEFEF", true
        ));
    }

    private DocStylePresets() {
    }

    private static void register(DocStyle style) {
        STYLES.put(style.code(), style);
    }

    public static List<DocStyle> all() {
        return List.copyOf(STYLES.values());
    }

    public static DocStyle defaultStyle() {
        return STYLES.get(DEFAULT_CODE);
    }

    /** 未知编码回退到默认样式，保证任何情况下都有一套参数可用。 */
    public static DocStyle get(String code) {
        if (code == null || code.isBlank()) {
            return defaultStyle();
        }
        DocStyle style = STYLES.get(code.trim());
        return style != null ? style : defaultStyle();
    }
}
