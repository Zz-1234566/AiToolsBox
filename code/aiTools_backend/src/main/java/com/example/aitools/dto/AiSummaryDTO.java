package com.example.aitools.dto;

import lombok.Data;

/**
 * 文档重点提取请求参数（multipart 表单）
 * 上传文件（MultipartFile）不入 DTO，由 Controller 用 @RequestParam("file") 单独接收；
 * 表单的 promptId/promptFormat/promptGenerate 由 Spring MVC 从表单字段绑定到本 DTO。
 */
@Data
public class AiSummaryDTO {

    /** 系统提示词ID（可选） */
    private Long promptId;

    /** 用户自定义格式提示词（可选，format） */
    private String promptFormat;

    /** 用户自定义生成内容提示词（可选，generate） */
    private String promptGenerate;

    /**
     * 调用方临时传入的 API Key（BYOK 覆盖）。可选；不传走用户配置 / 系统默认。
     * <p>仅请求体使用，<b>不会</b>回传给前端。
     */
    private String apiKey;

    /**
     * 用户选定的 AI 模型编码（来自 /api/user-ai-model/list）。
     * <p>不传走 Resolver 默认；后端会校验该模型的 capability 是否匹配。
     */
    private String modelCode;
}
