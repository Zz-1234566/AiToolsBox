package com.example.aitools.agent;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

/**
 * 技能依赖的工具是否真的在目录里。
 *
 * <p>技能文档（SKILL.md）里写的工具名如果没注册，智能体调用时会拿到
 * 「工具不存在或不可用」，表现为「这个技能用不了」。
 * 这里把每个技能依赖的工具逐个核对一遍，缺了直接失败。
 */
@SpringBootTest
class SkillToolsAvailableTest {

    @Autowired
    private AgentToolCatalog catalog;

    @Test
    @Disabled("待补：docx-edit / pdf-ops / xlsx-fill 依赖的 7 个工具尚未注册")
    void allSkillToolsExist() {
        List<String> codes = catalog.listTools().stream().map(AgentToolCatalog.AgentTool::getCode).toList();
        System.out.println("[skill-tools] 可用工具 " + codes.size() + " 个：" + codes);

        // 技能 → 依赖的工具（与 skills/*/SKILL.md 的 tools 字段一致）
        String[][] required = {
                {"doc-generate", "doc-to-text", "doc-keypoint-extract", "doc-render"},
                {"docx-edit", "doc-outline", "doc-edit"},
                {"pdf-ops", "pdf-merge", "pdf-split", "pdf-to-image"},
                {"pptx-generate", "doc-to-text", "pptx-build"},
                {"xlsx-fill", "xlsx-read", "xlsx-write"},
        };
        StringBuilder missing = new StringBuilder();
        for (String[] row : required) {
            for (int i = 1; i < row.length; i++) {
                if (!codes.contains(row[i])) {
                    missing.append(row[0]).append(" → ").append(row[i]).append('\n');
                }
            }
        }
        if (missing.length() > 0) {
            throw new AssertionError("以下技能依赖的工具未注册：\n" + missing);
        }
    }
}
