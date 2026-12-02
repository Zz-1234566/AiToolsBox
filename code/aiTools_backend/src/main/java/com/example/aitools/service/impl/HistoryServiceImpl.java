package com.example.aitools.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.aitools.common.Constants;
import com.example.aitools.common.ResultCode;
import com.example.aitools.dto.HistoryFileDTO;
import com.example.aitools.entity.AiTool;
import com.example.aitools.entity.History;
import com.example.aitools.entity.HistoryDetail;
import com.example.aitools.entity.HistoryFile;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.mapper.AiToolMapper;
import com.example.aitools.mapper.HistoryDetailMapper;
import com.example.aitools.mapper.HistoryFileMapper;
import com.example.aitools.mapper.HistoryMapper;
import com.example.aitools.service.FileStorageService;
import com.example.aitools.service.HistoryService;
import com.example.aitools.vo.HistoryFileVO;
import com.example.aitools.vo.HistoryVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class HistoryServiceImpl implements HistoryService {

    private final HistoryMapper historyMapper;
    private final HistoryDetailMapper historyDetailMapper;
    private final HistoryFileMapper historyFileMapper;
    private final AiToolMapper aiToolMapper;
    private final FileStorageService fileStorageService;

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Long record(Long userId, Long toolId, Long modelId, String aiCode,
                       String inputContent, String outputContent, Integer status, Integer duration) {
        History history = new History();
        history.setUserId(userId);
        history.setToolId(toolId);
        history.setModelId(modelId);
        history.setAiCode(aiCode);
        history.setStatus(status);
        history.setDuration(duration);
        history.setDr(Constants.DR_NORMAL);
        historyMapper.insert(history);

        // 写明细子表
        if (inputContent != null || outputContent != null) {
            HistoryDetail detail = new HistoryDetail();
            detail.setHistoryId(history.getId());
            detail.setInputContent(truncate(inputContent, Constants.AI_INPUT_MAX_LENGTH));
            detail.setOutputContent(truncate(outputContent, Constants.AI_OUTPUT_MAX_LENGTH));
            detail.setDr(Constants.DR_NORMAL);
            historyDetailMapper.insert(detail);
        }

        return history.getId();
    }

    /**
     * 落库前截断，防止超长内容写满 MySQL {@code text} 的 65535 字节。
     * <p>
     * 阈值按 <b>UTF-16 长度</b>（{@code String.length()}）判定 ——
     * emoji / 生僻字占 2 个 char，这样能保证实际 UTF-8 字节数不超过
     * {@code 阈值 × 4}（{@code AI_OUTPUT_MAX_LENGTH=16000} → 最坏 64000 字节，安全）。
     * <p>
     * 切分点用 {@code offsetByCodePoints} 求出，保证不从代理对中间切开产生乱码。
     */
    private String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        if (text.length() <= max) {
            return text;
        }
        int end = text.offsetByCodePoints(0, Math.min(max, text.codePointCount(0, text.length())));
        return text.substring(0, end) + Constants.TRUNCATE_SUFFIX;
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public void recordWithFiles(Long userId, Long toolId, Long modelId, String aiCode,
                                String inputContent, String outputContent, Integer status, Integer duration,
                                List<HistoryFileDTO> files) {
        Long historyId = record(userId, toolId, modelId, aiCode, inputContent, outputContent, status, duration);
        if (files != null) {
            for (HistoryFileDTO f : files) {
                HistoryFile file = new HistoryFile();
                BeanUtils.copyProperties(f, file);
                // 存对象 key 而非签名 URL：签名 URL 是一次性凭证（默认几分钟过期），
                // 持久化后必然失效；查询时统一实时签发，历史记录才能长期可用。
                file.setFileUrl(FileStorageService.toObjectKey(file.getFileUrl()));
                file.setHistoryId(historyId);
                file.setDr(Constants.DR_NORMAL);
                historyFileMapper.insert(file);
            }
        }
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Long createPendingHistory(Long userId, Long toolId, Long modelId, String aiCode, String inputContent) {
        return createPendingHistory(userId, toolId, modelId, aiCode, inputContent, null, null);
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Long createPendingHistory(Long userId, Long toolId, Long modelId, String aiCode,
                                     String inputContent, String promptFormat, String promptGenerate) {
        History history = new History();
        history.setUserId(userId);
        history.setToolId(toolId);
        history.setModelId(modelId);
        history.setAiCode(aiCode);
        // 单工具直接调用：显式写明来源，不依赖 DB 默认值（默认值改了这里不会跟着变）
        history.setSourceType(Constants.HISTORY_SOURCE_SINGLE);
        history.setStatus(Constants.HISTORY_STATUS_PROCESSING);
        history.setDr(Constants.DR_NORMAL);
        historyMapper.insert(history);

        HistoryDetail detail = new HistoryDetail();
        detail.setHistoryId(history.getId());
        detail.setInputContent(truncate(inputContent, Constants.AI_INPUT_MAX_LENGTH));
        detail.setPromptFormat(promptFormat);
        detail.setPromptGenerate(promptGenerate);
        detail.setDr(Constants.DR_NORMAL);
        historyDetailMapper.insert(detail);

        return history.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Long createWorkflowNodeHistory(Long userId, Long toolId, Long modelId, String aiCode,
                                          String inputContent, String runId, String nodeId, String nodeName) {
        return createNodeHistory(userId, toolId, modelId, aiCode, inputContent, runId, nodeId,
                nodeName, Constants.HISTORY_SOURCE_WORKFLOW);
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Long createAgentToolHistory(Long userId, Long toolId, Long modelId, String aiCode,
                                       String inputContent, String runId, String stepName) {
        return createNodeHistory(userId, toolId, modelId, aiCode, inputContent, runId, null,
                stepName, Constants.HISTORY_SOURCE_AGENT);
    }

    /**
     * 写一条「节点/步骤级」的工具调用历史（工作流与智能体共用实现，只是 source_type 不同）。
     */
    private Long createNodeHistory(Long userId, Long toolId, Long modelId, String aiCode,
                                   String inputContent, String runId, String nodeId, String nodeName,
                                   int sourceType) {
        History history = new History();
        history.setUserId(userId);
        history.setToolId(toolId);
        history.setModelId(modelId);
        history.setAiCode(aiCode);
        history.setSourceType(sourceType);
        history.setRunId(runId);
        history.setNodeId(nodeId);
        history.setNodeName(nodeName);
        history.setStatus(Constants.HISTORY_STATUS_PROCESSING);
        history.setDr(Constants.DR_NORMAL);
        historyMapper.insert(history);

        HistoryDetail detail = new HistoryDetail();
        detail.setHistoryId(history.getId());
        detail.setInputContent(truncate(inputContent, Constants.AI_INPUT_MAX_LENGTH));
        detail.setDr(Constants.DR_NORMAL);
        historyDetailMapper.insert(detail);

        return history.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public void completeHistory(Long historyId, String outputContent, Integer duration) {
        // 更新主表 status=1 + duration
        History history = new History();
        history.setId(historyId);
        history.setStatus(Constants.HISTORY_STATUS_SUCCESS);
        history.setDuration(duration);
        historyMapper.updateById(history);

        // 更新明细 outputContent（截断防 text 字段溢出）
        LambdaUpdateWrapper<HistoryDetail> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(HistoryDetail::getHistoryId, historyId)
                .eq(HistoryDetail::getDr, Constants.DR_NORMAL)
                .set(HistoryDetail::getOutputContent, truncate(outputContent, Constants.AI_OUTPUT_MAX_LENGTH));
        historyDetailMapper.update(null, wrapper);
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public void failHistory(Long historyId, String errorMsg) {
        // 主表置为明确的失败态（2），与「处理中」（0）区分，避免失败记录永久显示为处理中。
        // 前端历史页以 status==1 判定成功，2/0 均显示失败，故兼容。
        LambdaUpdateWrapper<History> mainWrapper = new LambdaUpdateWrapper<>();
        mainWrapper.eq(History::getId, historyId)
                .eq(History::getDr, Constants.DR_NORMAL)
                .set(History::getStatus, Constants.HISTORY_STATUS_FAILED);
        historyMapper.update(null, mainWrapper);

        // 更新明细 errorMsg
        LambdaUpdateWrapper<HistoryDetail> wrapper = new LambdaUpdateWrapper<>();
        // error_msg 是 VARCHAR(500)：超长错误信息在严格模式下会让 failHistory 自身抛异常，
        // 掩盖原始错误。按列宽截断（含统一截断后缀）。
        wrapper.eq(HistoryDetail::getHistoryId, historyId)
                .eq(HistoryDetail::getDr, Constants.DR_NORMAL)
                .set(HistoryDetail::getErrorMsg,
                        truncate(errorMsg, 500 - Constants.TRUNCATE_SUFFIX.length()));
        historyDetailMapper.update(null, wrapper);
    }

    @Override
    public List<HistoryVO> listRecent(Long userId, int limit) {
        return listRecent(userId, null, limit);
    }

    @Override
    public List<HistoryVO> listRecent(Long userId, String aiCode, int limit) {
        return listRecent(userId, aiCode, limit, 0);
    }

    @Override
    public List<HistoryVO> listRecent(Long userId, String aiCode, int limit, int offset) {
        // 1) 主查询：取最近 limit 条历史（offset 用于滚动加载更多）
        //    aiCode 为空时不过滤,等同于按用户拉全部
        //    create_time 精度到秒，同秒记录顺序不稳定会导致翻页错乱，故用 id 兜底排序
        LambdaQueryWrapper<History> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(History::getUserId, userId)
                .eq(History::getDr, Constants.DR_NORMAL)
                .eq(aiCode != null && !aiCode.isEmpty(), History::getAiCode, aiCode)
                .orderByDesc(History::getCreateTime)
                .orderByDesc(History::getId)
                .last("LIMIT " + limit + " OFFSET " + Math.max(offset, 0));
        List<History> histories = historyMapper.selectList(wrapper);
        if (histories.isEmpty()) {
            return java.util.Collections.emptyList();
        }

        // 2) 批量预加载（解决 P2-B10 N+1：100 条历史从 301 SQL 降到 4 SQL）
        List<Long> historyIds = histories.stream().map(History::getId).toList();
        List<Long> toolIds = histories.stream().map(History::getToolId).filter(java.util.Objects::nonNull).distinct().toList();

        // tool: toolId -> AiTool
        Map<Long, AiTool> toolMap = toolIds.isEmpty() ? java.util.Collections.emptyMap()
                : aiToolMapper.selectBatchIds(toolIds).stream()
                .collect(Collectors.toMap(AiTool::getId, t -> t, (a, b) -> a));

        // detail: historyId -> HistoryDetail（每条 history 取一条明细）
        Map<Long, HistoryDetail> detailMap = new java.util.HashMap<>();
        List<HistoryDetail> allDetails = historyDetailMapper.selectList(
                new LambdaQueryWrapper<HistoryDetail>()
                        .in(HistoryDetail::getHistoryId, historyIds)
                        .eq(HistoryDetail::getDr, Constants.DR_NORMAL)
                        .orderByAsc(HistoryDetail::getId));  // 取最早一条
        for (HistoryDetail d : allDetails) {
            detailMap.putIfAbsent(d.getHistoryId(), d);
        }

        // file: historyId -> List<HistoryFile>
        Map<Long, List<HistoryFile>> fileMap = new java.util.HashMap<>();
        List<HistoryFile> allFiles = historyFileMapper.selectList(
                new LambdaQueryWrapper<HistoryFile>()
                        .in(HistoryFile::getHistoryId, historyIds)
                        .eq(HistoryFile::getDr, Constants.DR_NORMAL));
        for (HistoryFile f : allFiles) {
            fileMap.computeIfAbsent(f.getHistoryId(), k -> new java.util.ArrayList<>()).add(f);
        }

        // 3) 组装 VO
        return histories.stream().map(h -> toVO(h, toolMap, detailMap, fileMap)).toList();
    }

    @Override
    public HistoryVO getDetail(Long id, Long userId) {
        if (id == null || userId == null) {
            throw new BusinessException(ResultCode.NOT_FOUND.getCode(), "历史记录不存在或无权操作");
        }
        History h = historyMapper.selectOne(new LambdaQueryWrapper<History>()
                .eq(History::getId, id)
                .eq(History::getUserId, userId)
                .eq(History::getDr, Constants.DR_NORMAL)
                .last("LIMIT 1"));
        if (h == null) {
            // 不区分「不存在」与「无权」，避免探测他人历史 id
            throw new BusinessException(ResultCode.NOT_FOUND.getCode(), "历史记录不存在或无权操作");
        }

        Map<Long, AiTool> toolMap = new java.util.HashMap<>();
        if (h.getToolId() != null) {
            AiTool tool = aiToolMapper.selectById(h.getToolId());
            if (tool != null) {
                toolMap.put(tool.getId(), tool);
            }
        }
        Map<Long, HistoryDetail> detailMap = new java.util.HashMap<>();
        HistoryDetail detail = historyDetailMapper.selectOne(new LambdaQueryWrapper<HistoryDetail>()
                .eq(HistoryDetail::getHistoryId, id)
                .eq(HistoryDetail::getDr, Constants.DR_NORMAL)
                .orderByAsc(HistoryDetail::getId)
                .last("LIMIT 1"));
        if (detail != null) {
            detailMap.put(id, detail);
        }
        Map<Long, List<HistoryFile>> fileMap = new java.util.HashMap<>();
        List<HistoryFile> files = historyFileMapper.selectList(new LambdaQueryWrapper<HistoryFile>()
                .eq(HistoryFile::getHistoryId, id)
                .eq(HistoryFile::getDr, Constants.DR_NORMAL));
        if (!files.isEmpty()) {
            fileMap.put(id, files);
        }
        return toVO(h, toolMap, detailMap, fileMap);
    }

    private HistoryVO toVO(History h, Map<Long, AiTool> toolMap, Map<Long, HistoryDetail> detailMap, Map<Long, List<HistoryFile>> fileMap) {
        HistoryVO vo = new HistoryVO();
        vo.setId(h.getId());
        vo.setUserId(h.getUserId());
        vo.setToolId(h.getToolId());
        vo.setModelId(h.getModelId());
        vo.setAiCode(h.getAiCode());
        vo.setStatus(h.getStatus());
        vo.setDuration(h.getDuration());
        vo.setCreateTime(h.getCreateTime());

        // 工具名（从批量预加载的 map 查，O(1)）
        if (h.getToolId() != null) {
            AiTool tool = toolMap.get(h.getToolId());
            if (tool != null) {
                vo.setToolName(tool.getToolName());
            }
        }

        // 明细
        HistoryDetail detail = detailMap.get(h.getId());
        if (detail != null) {
            vo.setInputContent(renewSignedUrls(detail.getInputContent()));
            vo.setOutputContent(renewSignedUrls(detail.getOutputContent()));
            vo.setErrorMsg(detail.getErrorMsg());
            vo.setPromptFormat(detail.getPromptFormat());
            vo.setPromptGenerate(detail.getPromptGenerate());
        }

        // 文件
        List<HistoryFile> files = fileMap.getOrDefault(h.getId(), java.util.Collections.emptyList());
        vo.setFiles(files.stream().map(f -> {
            HistoryFileVO fvo = new HistoryFileVO();
            fvo.setId(f.getId());
            fvo.setFileId(f.getFileId());
            fvo.setFileName(f.getFileName());
            // 读出即签发：库内存 key；老数据是已过期的签名 URL，signUrl 内部剥掉旧签名后重签
            fvo.setFileUrl(fileStorageService.signUrl(f.getFileUrl()));
            fvo.setFileType(f.getFileType());
            fvo.setRole(f.getRole());
            return fvo;
        }).toList());

        return vo;
    }

    /**
     * 把文本里已过期的 COS 签名 URL 换成重新签发的新 URL。
     * <p>
     * 背景：部分历史记录的 {@code input_content}/{@code output_content} 里
     * 直接存了整条签名 URL（如上传音频后把地址当输入内容提交），
     * 签名到期后前端点开就是 403。存量数据不迁移，而是在读取时顺手续签，
     * 保证老记录同样能打开。
     * <p>
     * 只替换「带 {@code q-signature} / {@code ?sign=} 的本桶 https 地址」，普通文本里的链接、换行、
     * 中文标点原样保留；未命中时直接返回原字符串（零拷贝）。
     */
    private String renewSignedUrls(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String renewed = renewByPattern(text, SIGNED_URL_PATTERN);
        // 本地存储（相对 /uploads/xxx）：仅在配置了对外基址时换成绝对 URL；
        // 未配置时 signUrl 原样返回相对路径，这里不会改动文本。
        if (renewed.contains("/uploads/")) {
            renewed = renewByPattern(renewed, LOCAL_UPLOAD_PATTERN);
        }
        return renewed;
    }

    /** 按模式把命中的 URL 重新签发；未命中或无法签发为绝对地址时原样返回 */
    private String renewByPattern(String text, java.util.regex.Pattern pattern) {
        java.util.regex.Matcher m = pattern.matcher(text);
        StringBuilder sb = null;
        int last = 0;
        while (m.find()) {
            String renewed = fileStorageService.signUrl(m.group());
            // 本地模式未配置基址时返回相对路径，不是等价替换，保持原值
            if (renewed == null || !renewed.startsWith("http") || renewed.equals(m.group())) {
                continue;
            }
            if (sb == null) {
                sb = new StringBuilder(text.length() + 64);
            }
            sb.append(text, last, m.start()).append(renewed);
            last = m.end();
        }
        if (sb == null) {
            return text;
        }
        return sb.append(text, last, text.length()).toString();
    }

    /**
     * 匹配带签名的 COS 对象地址：https://{bucket}.cos.{region}.myqcloud.com/{key}?...
     * 腾讯云 SDK 实际输出 {@code q-signature}（q-sign-algorithm/q-ak/q-sign-time/q-key-time），
     * 旧版/测试数据可能是 {@code ?sign=}，两种都要命中，否则历史里的过期链接不会被续签。
     */
    private static final java.util.regex.Pattern SIGNED_URL_PATTERN = java.util.regex.Pattern.compile(
            "https?://[A-Za-z0-9._-]+\\.cos\\.[A-Za-z0-9-]+\\.myqcloud\\.com/[^\\s\"'<>?]+\\?"
                    + "[^\\s\"'<>]*?(?:q-signature|sign)=[^\\s\"'<>]*");

    /** 匹配本站上传路径（相对形式 /uploads/xxx）；前面不能是 URL 字符，避免截断绝对地址 */
    private static final java.util.regex.Pattern LOCAL_UPLOAD_PATTERN = java.util.regex.Pattern.compile(
            "(?<![\\w:/])/uploads/[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]+");

    @Transactional(rollbackFor = Exception.class)
    @Override
    public void delete(Long id, Long userId) {
        // 先校验归属再删子表：子表（detail/file）没有 user_id 字段，仅靠 history_id 关联。
        // 若直接按 history_id 删子表，越权用户传别人的 history id 会把对方的明细/文件删掉，
        // 而主表因带 user_id 条件未命中 —— 造成"别人记录正文丢失、主表却还在"的数据不一致。
        History exist = historyMapper.selectById(id);
        if (exist == null
                || !userId.equals(exist.getUserId())
                || exist.getDr() == null
                || exist.getDr().intValue() != Constants.DR_NORMAL) {
            // 不区分"不存在"与"无权"，避免通过错误信息探测他人历史 id 是否存在
            throw new BusinessException(ResultCode.NOT_FOUND.getCode(), "历史记录不存在或无权操作");
        }

        // 校验通过，先收集文件对象 key，逻辑删除成功后再删存储（避免事务回滚后文件已丢）
        List<String> fileKeys = historyFileMapper.selectList(new LambdaQueryWrapper<HistoryFile>()
                        .eq(HistoryFile::getHistoryId, id)
                        .eq(HistoryFile::getDr, Constants.DR_NORMAL))
                .stream().map(HistoryFile::getFileUrl).toList();

        // 逻辑删除主表
        LambdaUpdateWrapper<History> historyWrapper = new LambdaUpdateWrapper<>();
        historyWrapper.eq(History::getId, id)
                .eq(History::getUserId, userId)
                .eq(History::getDr, Constants.DR_NORMAL)
                .set(History::getDr, Constants.DR_DELETED);
        historyMapper.update(null, historyWrapper);

        // 逻辑删除明细
        LambdaUpdateWrapper<HistoryDetail> detailWrapper = new LambdaUpdateWrapper<>();
        detailWrapper.eq(HistoryDetail::getHistoryId, id)
                .eq(HistoryDetail::getDr, Constants.DR_NORMAL)
                .set(HistoryDetail::getDr, Constants.DR_DELETED);
        historyDetailMapper.update(null, detailWrapper);

        // 逻辑删除文件
        LambdaUpdateWrapper<HistoryFile> fileWrapper = new LambdaUpdateWrapper<>();
        fileWrapper.eq(HistoryFile::getHistoryId, id)
                .eq(HistoryFile::getDr, Constants.DR_NORMAL)
                .set(HistoryFile::getDr, Constants.DR_DELETED);
        historyFileMapper.update(null, fileWrapper);

        deleteStoredFilesAfterCommit(fileKeys);
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public void clearAll(Long userId) {
        // 查询该用户所有未删除主表记录 id 列表
        LambdaQueryWrapper<History> historyQuery = new LambdaQueryWrapper<>();
        historyQuery.eq(History::getUserId, userId)
                .eq(History::getDr, Constants.DR_NORMAL);
        List<History> histories = historyMapper.selectList(historyQuery);
        List<Long> ids = histories.stream().map(History::getId).toList();
        List<String> fileKeys = ids.isEmpty() ? java.util.Collections.emptyList()
                : historyFileMapper.selectList(new LambdaQueryWrapper<HistoryFile>()
                        .in(HistoryFile::getHistoryId, ids)
                        .eq(HistoryFile::getDr, Constants.DR_NORMAL))
                .stream().map(HistoryFile::getFileUrl).toList();

        // 逻辑删除主表
        LambdaUpdateWrapper<History> historyWrapper = new LambdaUpdateWrapper<>();
        historyWrapper.eq(History::getUserId, userId)
                .eq(History::getDr, Constants.DR_NORMAL)
                .set(History::getDr, Constants.DR_DELETED);
        historyMapper.update(null, historyWrapper);

        // 明细/文件子表按主表 id 一并逻辑删除
        if (!ids.isEmpty()) {
            LambdaUpdateWrapper<HistoryDetail> detailWrapper = new LambdaUpdateWrapper<>();
            detailWrapper.in(HistoryDetail::getHistoryId, ids)
                    .eq(HistoryDetail::getDr, Constants.DR_NORMAL)
                    .set(HistoryDetail::getDr, Constants.DR_DELETED);
            historyDetailMapper.update(null, detailWrapper);

            LambdaUpdateWrapper<HistoryFile> fileWrapper = new LambdaUpdateWrapper<>();
            fileWrapper.in(HistoryFile::getHistoryId, ids)
                    .eq(HistoryFile::getDr, Constants.DR_NORMAL)
                    .set(HistoryFile::getDr, Constants.DR_DELETED);
            historyFileMapper.update(null, fileWrapper);
        }

        deleteStoredFilesAfterCommit(fileKeys);
    }

    /**
     * 事务提交后删除存储对象；无事务时立即执行。
     * 逻辑删除成功但对象删除失败只记日志（对象清理是尽力而为，不回滚业务）。
     */
    private void deleteStoredFilesAfterCommit(List<String> fileUrls) {
        List<String> targets = fileUrls.stream()
                .filter(u -> u != null && !u.isBlank())
                .toList();
        if (targets.isEmpty()) {
            return;
        }
        Runnable task = () -> targets.forEach(key -> {
            try {
                fileStorageService.delete(key);
            } catch (Exception e) {
                log.warn("[history] 删除存储对象失败 key={}: {}", key, e.getMessage());
            }
        });
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }
}
