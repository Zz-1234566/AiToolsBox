package com.example.aitools.workflow.controller;

import com.example.aitools.common.Result;
import com.example.aitools.utils.AuthUtil;
import com.example.aitools.workflow.dto.WorkflowRunRequest;
import com.example.aitools.workflow.service.WorkflowService;
import com.example.aitools.workflow.vo.WorkflowRunVO;
import com.example.aitools.workflow.vo.WorkflowVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 工作流 Controller。
 * <p>
 * 只做：接收参数 + 鉴权 + 调 service + 返回包装结果（AGENTS.md 第 2 节分层要求）。
 */
@Slf4j
@RestController
@RequestMapping("/api/workflow")
@RequiredArgsConstructor
public class WorkflowController {

    private final WorkflowService workflowService;
    private final AuthUtil authUtil;

    /** 错误帧序列化：只用于拼 {"type":"error","message":...}，无状态，线程安全 */
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON =
            new com.fasterxml.jackson.databind.ObjectMapper();

    /** SSE 错误响应体：data: {json} + 空行（标准事件分隔） */
    private static final org.springframework.http.MediaType TEXT_EVENT_STREAM =
            org.springframework.http.MediaType.parseMediaType("text/event-stream;charset=UTF-8");

    /** 保存工作流（workflowId 为空 = 新建，否则覆盖） */
    @PostMapping("/save")
    public Result<String> save(@RequestBody SaveRequest body, HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        String id = workflowService.save(userId, body.getWorkflowId(), body.getName(),
                body.getDescription(), body.getNodes());
        return Result.success("保存成功", id);
    }

    /** 工作流列表 */
    @GetMapping("/list")
    public Result<List<WorkflowVO>> list(HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        return Result.success(workflowService.list(userId));
    }

    /** 工作流详情 */
    @GetMapping("/{workflowId}")
    public Result<WorkflowVO> detail(@PathVariable String workflowId, HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        return Result.success(workflowService.detail(userId, workflowId));
    }

    /** 删除工作流 */
    @DeleteMapping("/{workflowId}")
    public Result<Void> delete(@PathVariable String workflowId, HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        workflowService.delete(userId, workflowId);
        return Result.success("删除成功", null);
    }

    /** 运行工作流（同步返回运行结果） */
    @PostMapping("/{workflowId}/run")
    public Result<WorkflowRunVO> run(@PathVariable String workflowId,
                                     @RequestBody(required = false) WorkflowRunRequest body,
                                     HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        return Result.success("运行完成", workflowService.run(userId, workflowId, body));
    }

    /**
     * 流式运行工作流（SSE）：立即返回事件流，后台按文件逐个执行并实时推送进度。
     * <p>帧类型见 WorkflowService#runStream；前端逐帧渲染即可实现「边跑边展示」。
     */
    @PostMapping(value = "/{workflowId}/run/stream", produces = "text/event-stream;charset=UTF-8")
    public Object runStream(
            @PathVariable String workflowId,
            @RequestBody(required = false) WorkflowRunRequest body,
            HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        org.springframework.web.servlet.mvc.method.annotation.SseEmitter emitter =
                new org.springframework.web.servlet.mvc.method.annotation.SseEmitter(10 * 60 * 1000L);
        java.util.concurrent.atomic.AtomicBoolean cancelFlag =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        emitter.onTimeout(() -> {
            log.warn("[workflow] SSE 超时，通知引擎停止 workflowId={}", workflowId);
            cancelFlag.set(true);
            try {
                emitter.send(org.springframework.web.servlet.mvc.method.annotation.SseEmitter
                        .event().data("{\"type\":\"error\",\"message\":\"运行超时，请稍后重试\"}"));
                emitter.complete();
            } catch (Exception e) {
                log.warn("[workflow] SSE 超时收尾失败", e);
            }
        });
        emitter.onError(t -> log.warn("[workflow] SSE 连接异常: {}", t == null ? "unknown" : t.getMessage(), t));
        // 校验/建记录在请求线程内同步完成。
        // 注意：本端点 produces=text/event-stream，若让异常冒泡到 GlobalExceptionHandler，
        // 返回的 Result 无法按该媒体类型写出，前端只会收到 406 空响应（「请求失败（406）」）。
        // 因此这里把业务异常转成 SSE error 帧，前端能直接展示原因。
        try {
            workflowService.runStream(userId, workflowId, body, emitter, cancelFlag);
        } catch (com.example.aitools.exception.BusinessException e) {
            log.warn("[workflow] 启动校验失败 workflowId={}: {}", workflowId, e.getMessage());
            return errorResponse(e.getMessage());
        } catch (Exception e) {
            log.error("[workflow] 流式运行启动失败 workflowId={}", workflowId, e);
            return errorResponse("工作流启动失败，请稍后重试");
        }
        return emitter;
    }

    /**
     * 校验阶段异常直接返回一个「只有 error 帧」的 SSE 响应。
     * <p>
     * 不能返回 SseEmitter：新建的 emitter 还没被 Spring 初始化，此时 send 会抛
     * IllegalStateException；也不能让异常冒泡到 GlobalExceptionHandler ——
     * 本端点 produces=text/event-stream，Result 无法按该媒体类型写出，客户端只会收到 406 空响应。
     * 返回预置好 body 的 ResponseEntity 是唯一能保证前端拿到可读原因的方式。
     */
    private org.springframework.http.ResponseEntity<String> errorResponse(String message) {
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.setContentType(TEXT_EVENT_STREAM);
        return new org.springframework.http.ResponseEntity<>(
                "data:" + errorFrameJson(message) + "\n\n", headers, org.springframework.http.HttpStatus.OK);
    }

    /** 错误帧 JSON（包可见便于单测）：{"type":"error","message":...} */
    static String errorFrameJson(String message) {
        String msg = (message == null || message.isBlank()) ? "工作流运行失败" : message;
        java.util.Map<String, Object> frame = new java.util.LinkedHashMap<>();
        frame.put("type", "error");
        frame.put("message", msg);
        try {
            return JSON.writeValueAsString(frame);
        } catch (Exception e) {
            return "{\"type\":\"error\",\"message\":\"工作流运行失败\"}";
        }
    }

    /**
     * <b>节点重跑</b>（SSE）：以指定节点为起点，用它上游的已有产物重跑该节点及其下游。
     *
     * <p>帧类型与 {@code /run/stream} 完全一致（run_start / file_start / node_start /
     * chunk / node_done / file_done / all_done / error），前端可复用同一套解析逻辑。
     *
     * <p>入参：{@code runId}（从哪一轮续）+ {@code fromNodeId}（从哪个节点开始），
     * 可选 {@code inputs}（覆盖源节点输入，默认沿用上一轮）。
     */
    @PostMapping(value = "/{workflowId}/run/resume", produces = "text/event-stream;charset=UTF-8")
    public Object runResume(
            @PathVariable String workflowId,
            @RequestBody com.example.aitools.workflow.dto.WorkflowResumeRequest body,
            HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        org.springframework.web.servlet.mvc.method.annotation.SseEmitter emitter =
                new org.springframework.web.servlet.mvc.method.annotation.SseEmitter(10 * 60 * 1000L);
        java.util.concurrent.atomic.AtomicBoolean cancelFlag =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        emitter.onTimeout(() -> {
            log.warn("[workflow] 节点重跑 SSE 超时，通知引擎停止 workflowId={}", workflowId);
            cancelFlag.set(true);
            try {
                emitter.send(org.springframework.web.servlet.mvc.method.annotation.SseEmitter
                        .event().data("{\"type\":\"error\",\"message\":\"运行超时，请稍后重试\"}"));
                emitter.complete();
            } catch (Exception e) {
                log.warn("[workflow] 节点重跑 SSE 超时收尾失败", e);
            }
        });
        emitter.onError(t -> log.warn("[workflow] 节点重跑 SSE 连接异常: {}",
                t == null ? "unknown" : t.getMessage(), t));
        try {
            workflowService.runStreamResume(userId, workflowId, body, emitter, cancelFlag);
        } catch (com.example.aitools.exception.BusinessException e) {
            log.warn("[workflow] 重跑校验失败 workflowId={}: {}", workflowId, e.getMessage());
            return errorResponse(e.getMessage());
        } catch (Exception e) {
            log.error("[workflow] 重跑启动失败 workflowId={}", workflowId, e);
            return errorResponse("工作流重跑失败，请稍后重试");
        }
        return emitter;
    }

    /** 运行历史列表（可按 workflowId 过滤） */
    @GetMapping("/runs")
    public Result<List<WorkflowRunVO>> runs(@RequestParam(required = false) String workflowId,
                                            @RequestParam(required = false, defaultValue = "20") Integer limit,
                                            HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        return Result.success(workflowService.listRuns(userId, workflowId, limit == null ? 20 : limit));
    }

    /** 运行历史详情 */
    @GetMapping("/runs/{runId}")
    public Result<WorkflowRunVO> runDetail(@PathVariable String runId, HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        return Result.success(workflowService.runDetail(userId, runId));
    }

    /** 保存请求体 */
    @lombok.Data
    public static class SaveRequest {
        private String workflowId;
        private String name;
        private String description;
        /** 节点列表 JSON 字符串 */
        private String nodes;
    }
}
