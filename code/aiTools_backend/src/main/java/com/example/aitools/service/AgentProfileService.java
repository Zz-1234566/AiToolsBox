package com.example.aitools.service;

import com.example.aitools.ai.ResolvedCredential;
import com.example.aitools.vo.AgentMessageVO;

import java.util.List;

/**
 * 用户画像服务：从对话中抽取偏好与画像摘要，供后续 system prompt 注入。
 */
public interface AgentProfileService {

    /**
     * 取用户画像摘要（注入提示词用）。
     *
     * @return 画像摘要；没有画像时返回空串
     */
    String getProfileText(Long userId);

    /**
     * 读取结构化偏好（词条）。
     *
     * @return 键值对；无画像时返回空 Map
     */
    java.util.Map<String, String> getPreferences(Long userId);

    /**
     * 保存用户手工编辑的偏好（整体覆盖）。
     *
     * @param preferences 完整词条表（不在表中 = 删除）
     * @param manualKeys  本次由用户手工维护的键；为 null 时兼容旧客户端，全部键视为手工
     */
    void savePreferences(Long userId, java.util.Map<String, String> preferences,
                         java.util.Collection<String> manualKeys);

    /**
     * 异步从最近对话中抽取画像并落库（不阻塞回答）。
     *
     * @param userId     用户
     * @param sessionId  来源会话
     * @param messages   最近的对话消息
     * @param cred       模型凭据（可为 null，走默认）
     */
    void updateAsync(Long userId, String sessionId, List<AgentMessageVO> messages, ResolvedCredential cred);
}
