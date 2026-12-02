package com.example.aitools.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 保存用户偏好入参。
 * <p>
 * preferences 是完整词条表（用户删除的键由「不在表中」表达）；
 * manualKeys 是本次由用户手工维护的键 —— 只有这些键会被 AI 抽取跳过，
 * 未提交 manualKeys 的旧客户端按「全部键手工」处理。
 */
@Data
public class AgentProfileSaveRequest {

    private Map<String, String> preferences;

    private List<String> manualKeys;
}
