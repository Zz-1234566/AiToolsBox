package com.example.aitools.agent.dto;

import lombok.Data;

import java.util.List;

/**
 * 智能体运行请求（JSON body）。
 *
 * <p><b>为什么附件走「先上传拿 URL」而不是 multipart 直传</b>：
 * SSE 流式请求在前端是「JSON POST + 增量读响应」，
 * multipart 直传会让 App 端的跨层 SSE 桥接没法带文件。
 * 所以附件先用现成的 {@code POST /api/file/upload} 上传拿 URL，
 * 这里只传 URL —— 工具执行时由 {@code NodeExecutor#toMultipartFile} 统一下载。
 */
@Data
public class AgentRunRequest {

    /** 会话ID（为空则新建一个会话） */
    private String sessionId;

    /** 用户目标 */
    private String goal;

    /** 用户选定的模型编码（BYOK）；为空走默认凭据 */
    private String modelCode;

    /**
     * 用户在本轮手动指定的技能编码（可空）。
     * <p>
     * 为空 = 让模型自己从技能索引里判断该用哪个（现有行为）。
     * 非空 = 软指定：提示优先用该技能，模型若判断明显不匹配仍可改用其他技能。
     */
    private String skillCode;

    /**
     * 用户选定的视觉主题（03–08，可空）。
     * <p>
     * 非空时整份 deck 强制用这套主题；为空则由模型按内容自行决定。
     */
    private String themeCode;

    /** 用户选定的模板库编号（01–48，可空）。 */
    private String templateCode;

    /** 用户选定的文档样式编码（academic/official/business/technical，可空）。 */
    private String docStyleCode;

    /** 附件（可为空） */
    private List<Attachment> files;

    /**
     * 是否为「重新生成」上一次回答。
     * <p>
     * true 时后端不再插入新的 user 消息，而是复用会话里最后一条 user 消息
     * （含它挂载的附件），保证重新生成和原轮次完全一致。
     */
    private Boolean regenerate;

    /**
     * 一个附件。
     */
    @Data
    public static class Attachment {

        /** 原始文件名（给模型看） */
        private String name;

        /** 文件地址（COS / 本地） */
        private String url;
    }
}
