package com.example.aitools.service.doc;

/**
 * 文档排版参数（正式文档样式）。
 *
 * <p>只描述“怎么排”，不包含正文内容。前端预览和 DOCX 渲染共用同一份参数，
 * 避免预览一套、生成另一套。
 */
public record DocStyle(
        String code,
        String name,
        String summary,
        int pageWidthMm,
        int pageHeightMm,
        double marginTopCm,
        double marginBottomCm,
        double marginLeftCm,
        double marginRightCm,
        String bodyFontCn,
        String bodyFontEn,
        double bodySize,
        double lineSpacing,
        Double exactLineSpacingPt,
        int indentChars,
        String titleFontCn,
        double titleSize,
        String h1FontCn,
        double h1Size,
        boolean h1Center,
        String h2FontCn,
        double h2Size,
        String h3FontCn,
        double h3Size,
        String codeFont,
        double codeSize,
        String tableHeaderColor,
        boolean pageNumber
) {
}
