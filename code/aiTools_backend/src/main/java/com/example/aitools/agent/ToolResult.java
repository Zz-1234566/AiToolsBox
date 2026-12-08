package com.example.aitools.agent;

import lombok.Data;

import java.util.List;

/**
 * 单次工具调用的结果。
 * <p>
 * <b>为什么不是纯字符串</b>：工具产物有两类——
 * 文本（进模型上下文）与图片（需要展示/下载，喂回上下文只会是一串 URL）。
 * 用一个对象把两者分开，模型侧只读 {@link #text}，前端额外拿到 {@link #imageUrls}。
 */
@Data
public class ToolResult {

    /** 给模型看的文本结果（含产物 URL 描述） */
    private String text;

    /** 图片产物 URL（可为空） */
    private List<String> imageUrls;

    /** 文件产物（可为空）：智能体改完/生成的文件，前端给下载卡 */
    private List<FileArtifact> files;

    /**
     * 工具是否完成了请求。
     * <p>
     * <b>为什么需要它</b>：失败判断原本靠「工具执行失败：」字符串前缀，工具正常输出恰好以它开头
     * 就会被误判；异常消息为 null 时还会拼出「工具执行失败：null」。
     * 异常路径仍以 throw 表达，本字段用于「正常返回但业务上失败」的场景（如技能不存在）。
     */
    private boolean success = true;

    /** 业务错误码（失败时填写，如 SKILL_NOT_FOUND） */
    private String errorCode;

    /** 业务错误说明（失败时填写，供回灌模型与步骤记录） */
    private String errorMsg;

    public static ToolResult text(String text) {
        ToolResult r = new ToolResult();
        r.setText(text);
        r.setImageUrls(List.of());
        return r;
    }

    public static ToolResult image(String text, List<String> urls) {
        ToolResult r = new ToolResult();
        r.setText(text);
        r.setImageUrls(urls == null ? List.of() : urls);
        return r;
    }

    public static ToolResult files(String text, List<FileArtifact> files) {
        ToolResult r = new ToolResult();
        r.setText(text);
        r.setImageUrls(List.of());
        r.setFiles(files == null ? List.of() : files);
        return r;
    }

    /** 正常返回但业务失败（不抛异常的场景）：text 仍会回灌给模型，success=false 供上层计数 */
    public static ToolResult failure(String errorCode, String text) {
        ToolResult r = new ToolResult();
        r.setText(text);
        r.setImageUrls(List.of());
        r.setSuccess(false);
        r.setErrorCode(errorCode);
        r.setErrorMsg(text);
        return r;
    }

    /** 是否带文件产物 */
    public boolean hasFiles() {
        return files != null && !files.isEmpty();
    }

    /** 文件产物 */
    @Data
    public static class FileArtifact {
        private String url;
        private String name;
        private long size;
        /** true = 中间产物：可供后续工具引用，但不在前端生成下载卡 */
        private boolean hidden;

        public FileArtifact() {}

        public FileArtifact(String url, String name, long size) {
            this.url = url;
            this.name = name;
            this.size = size;
        }
    }

    /** 是否带图片产物 */
    public boolean hasImages() {
        return imageUrls != null && !imageUrls.isEmpty();
    }
}
