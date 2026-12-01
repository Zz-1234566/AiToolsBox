package com.example.aitools.controller;

import com.example.aitools.common.Constants;
import com.example.aitools.common.ResultCode;
import com.example.aitools.common.Result;
import com.example.aitools.dto.BatchFilePayload;
import com.example.aitools.dto.BatchUploadResponse;
import com.example.aitools.dto.TranscribeResponse;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.service.AiOfficeToolService;
import com.example.aitools.service.BatchTaskService;
import com.example.aitools.service.BatchUploadService;
import com.example.aitools.service.FileStorageService;
import com.example.aitools.service.TranscribeService;
import com.example.aitools.config.ExecutorConfig;
import com.example.aitools.utils.AuthUtil;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import com.example.aitools.common.ToolCodes;

/**
 * 录音转文本 Controller
 * <p>
 * 接收上传的音频文件（mp3/wav/m4a），调腾讯云一句话识别，返回识别文本
 */
@Slf4j
@RestController
@RequestMapping("/api/ai-office/meeting-minutes")
@RequiredArgsConstructor
public class TranscribeController {

    private final TranscribeService transcribeService;
    private final AiOfficeToolService aiOfficeToolService;
    private final BatchTaskService batchTaskService;
    private final BatchUploadService batchUploadService;
    private final AuthUtil authUtil;

    /**
     * 批量转写任务线程池。
     * 原为 Controller 私有 {@code Executors.newSingleThreadExecutor()}：
     * 队列无界，池满时无限排队，且每任务持有文件字节数组；
     * 并发上传时足以把堆打满，且完全绕开 ExecutorConfig 的容量保护与停机等待。
     *
     * 改用统一的 batchExecutor（与 OCR 批处理、文件解读同池）：
     * 队列有界 + AbortPolicy，饱和时由本类显式转成"服务繁忙"，不再静默堆积。
     */
    @Qualifier(ExecutorConfig.BATCH_EXECUTOR)
    private final ExecutorService batchExecutor;

    /**
     * 单文件录音转写。
     *
     * @param engine 引擎标识（仅为接口兼容保留；当前固定走腾讯云通道）
     */
    @PostMapping(value = "/transcribe", consumes = "multipart/form-data")
    public Result<TranscribeResponse> transcribe(@RequestParam("file") MultipartFile file,
                                                @RequestParam(value = "engine", required = false) String engine,
                                                HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请选择要转写的录音文件");
        }
        // 音频白名单：mp3/wav/m4a/aac/flac/ogg/amr
        String audioName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String audioExt = FileStorageService.extractExtension(audioName).replaceFirst("^\\.", "");
        if (!Constants.ALLOWED_AUDIO_EXTENSIONS.contains(audioExt)) {
            throw new BusinessException(ResultCode.FILE_UNSUPPORTED.getCode(),
                    "不支持的音频格式，仅支持 MP3/WAV/M4A/AAC/FLAC/OGG/AMR");
        }
        if (file.getSize() > Constants.MAX_FILE_SIZE) {
            throw new BusinessException(ResultCode.FILE_TOO_LARGE.getCode(),
                    Constants.fileSizeLimitMessage(Constants.MAX_FILE_SIZE));
        }
        log.info("[meeting-minutes/transcribe] userId={} file={} size={} engine={}",
                userId, file.getOriginalFilename(), file.getSize(), engine);
        try {
            TranscribeResponse resp = transcribeService.transcribe(file, engine);
            return Result.success("转写成功", resp);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("[meeting-minutes/transcribe] failed", e);
            throw new BusinessException(ResultCode.AUDIO_FAILED.getCode(), ResultCode.AUDIO_FAILED.getMessage());
        }
    }

    /**
     * 批量录音转写（B2）：立即建任务 + 异步串行处理 + 同步返回 batchId，前端轮询进度。
     * <p>单文件失败不影响整体；每完成一个文件即写入结果，前端可增量展示。
     */
    @PostMapping(value = "/batch-transcribe", produces = "application/json;charset=UTF-8")
    public Result<BatchUploadResponse> batchTranscribe(@RequestParam("files") List<MultipartFile> files,
                                                       @RequestParam(value = "engine", required = false) String engine,
                                                       HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        if (files == null || files.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请至少上传 1 个录音文件");
        }
        // 批量：先按音频白名单过滤，只保留符合要求的文件（mp3/wav/m4a/aac/flac/ogg/amr）
        List<MultipartFile> filtered = files.stream()
                .filter(f -> f != null && !f.isEmpty())
                .filter(f -> {
                    String n = f.getOriginalFilename() == null ? "" : f.getOriginalFilename();
                    String e = FileStorageService.extractExtension(n).replaceFirst("^\\.", "");
                    return Constants.ALLOWED_AUDIO_EXTENSIONS.contains(e);
                })
                .toList();
        if (filtered.isEmpty()) {
            throw new BusinessException(ResultCode.FILE_UNSUPPORTED.getCode(),
                    "没有符合要求的录音文件，仅支持 MP3/WAV/M4A/AAC/FLAC/OGG/AMR");
        }
        if (filtered.size() > Constants.BATCH_MAX_FILE_COUNT) {
            throw new BusinessException(ResultCode.FILE_TOO_LARGE.getCode(),
                    "单次最多上传 " + Constants.BATCH_MAX_FILE_COUNT + " 个文件");
        }
        long totalSize = filtered.stream().mapToLong(MultipartFile::getSize).sum();
        if (totalSize > Constants.BATCH_MAX_TOTAL_SIZE) {
            throw new BusinessException(ResultCode.FILE_TOO_LARGE.getCode(),
                    Constants.fileSizeLimitMessage("批量文件总大小", Constants.BATCH_MAX_TOTAL_SIZE));
        }
        // 用过滤后的列表继续后续逻辑（final 引用以兼容 lambda）
        final List<MultipartFile> validFiles = filtered;

        String batchId = batchTaskService.createTask(userId, ToolCodes.AUDIO_TRANSCRIBE, validFiles.size());
        log.info("[B2-ASR] 创建批量任务 batchId={} userId={} fileCount={} engine={}",
                batchId, userId, validFiles.size(), engine);

        // 同步流式落盘（避开 Tomcat 异步线程跑批时临时文件已被清理），
        // 且**不把整批字节读进堆**（批量总大小上限 200MB）
        List<BatchFilePayload> payloads;
        try {
            payloads = batchUploadService.toPayloads(validFiles);
        } catch (BusinessException e) {
            log.error("[B2-ASR] 读取上传文件失败，任务置为失败 batchId={}", batchId, e);
            try {
                batchTaskService.failRemaining(batchId, validFiles.size());
            } catch (Exception ex) {
                log.error("[B2-ASR] 失败标记写入失败 batchId={}", batchId, ex);
            }
            throw e;
        }

        try {
            batchExecutor.execute(() -> {
            try {
                if (!batchTaskService.markRunning(batchId)) {
                    throw new IllegalStateException("批量任务状态推进失败，任务不存在或已非待处理状态");
                }
                var result = aiOfficeToolService.audioTranscribeBatchStream(userId, payloads, batchId, engine);
                batchTaskService.completeBatch(batchId, result.getSuccessCount(), result.getFailCount(), result.getResultJson());
                log.info("[B2-ASR] 完成 batchId={} success={} fail={}", batchId, result.getSuccessCount(), result.getFailCount());
            } catch (Exception e) {
                log.error("[B2-ASR] 异常 batchId={}", batchId, e);
                try {
                    batchTaskService.failRemaining(batchId, validFiles.size());
                } catch (Exception ex) {
                    log.error("[B2-ASR] 兜底 completeBatch 失败 batchId={}", batchId, ex);
                }
            } finally {
                // 清理批量临时文件：必须在 finally 里，异常时也要清
                batchUploadService.cleanup(payloads);
            }
            });
        } catch (RejectedExecutionException e) {
            // 线程池饱和：任务没开始，但 batchId 已建。不置失败前端会一直轮询等终态，
            // 临时文件也不会被 lambda 的 finally 清掉（与 AiOfficeToolController 的批量入口同口径）。
            log.error("[B2-ASR] 批量任务被拒（线程池饱和）batchId={}", batchId, e);
            try {
                batchTaskService.failRemaining(batchId, validFiles.size());
            } catch (Exception ex) {
                log.error("[B2-ASR] 池饱和失败态写入失败 batchId={}", batchId, ex);
            }
            batchUploadService.cleanup(payloads);
            throw new BusinessException(ResultCode.SERVICE_UNAVAILABLE.getCode(),
                    ResultCode.SERVICE_UNAVAILABLE.getMessage());
        }

        BatchUploadResponse resp = new BatchUploadResponse();
        resp.setBatchId(batchId);
        resp.setFileCount(validFiles.size());
        return Result.success("任务已创建", resp);
    }
}
