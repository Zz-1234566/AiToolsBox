package com.example.aitools.agent;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.example.aitools.service.web.WebSearchService;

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
    @Autowired
    private WebSearchService webSearchService;

    @Test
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
        // 联网工具依赖 API Key；配置后才要求 web-research 的两个工具存在。
        if (webSearchService.isEnabled()) {
            for (String code : new String[]{"web-search", "web-read"}) {
                if (!codes.contains(code)) {
                    missing.append("web-research → ").append(code).append('\n');
                }
            }
        }
        if (missing.length() > 0) {
            throw new AssertionError("以下技能依赖的工具未注册：\n" + missing);
        }
    }
}
