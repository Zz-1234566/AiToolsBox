package com.example.aitools.agent;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 运行时链路：工具注册 → 分发 → 渲染 → 落存储 → 返回文件卡。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.profiles.active=dev"})
class PptxBuildToolIT {

    @Autowired
    private AgentToolCatalog catalog;

    @Autowired
    private com.example.aitools.mapper.AiToolMapper aiToolMapper;

    private static final String DECK = """
            {"theme":"07","out":"deck.pptx","slides":[
              {"type":"cover","kicker":"// 开题报告","title":"智汇工具箱","sub":"多端 AI 工具聚合",
               "stats":[["08","工具"],["05","层"],["03","端"],["01","入口"]],
               "meta":[["项目","智汇工具箱"],["版本","v1.0"],["时间","2026.11"],["状态","开题"]],
               "section":"2026","section_right":"PROPOSAL"},
              {"type":"list","title":"研究背景。","section":"01 · 研究背景","section_right":"BACKGROUND",
               "items":[{"title":"能力分散","desc":"工具散落在不同站点"},
                        {"title":"重复上传","desc":"每换工具要重新登录"},
                        {"title":"人工接力","desc":"步骤靠人搬运"}]},
              {"type":"closing","title":"谢谢观看","sub":"恳请批评指正"}]}""";

    @Test
    void toolIsRegistered() {
        assertNotNull(catalog.find("pptx-build"), "pptx-build 未注册");
    }

    @Test
    void readSkillReturnsPublishedBody() {
        var tool = catalog.find("read-skill");
        assertNotNull(tool, "read-skill 未注册");
        var r = catalog.invoke(tool, "pptx-generate", Map.of("skill", "pptx-generate"), null, null);
        assertTrue(r.getText().contains("墨绿政务"), "线上正文没同步到最新技能（主题表缺失）");
        assertTrue(r.getText().contains("deck"), "技能正文里应有 deck JSON 结构");
    }

    private static final String BAD_DECK = """
            {"theme":"03","out":"bad.pptx","slides":[
              {"type":"cover","kicker":"// 测试","title":"坏稿","sub":"应该被打回"},
              {"type":"list","title":"只有一条","section":"01","items":[{"title":"a","desc":"b"}]}]}""";

    @Test
    void rejectsBadDeckWithReasons() {
        var tool = catalog.find("pptx-build");
        var ex = assertThrows(RuntimeException.class, () ->
                catalog.invoke(tool, "生成", Map.of("deckJson", BAD_DECK, "title", "坏稿"), null, null));
        String msg = String.valueOf(ex.getMessage());
        System.out.println("[IT-reject] " + msg);
        assertTrue(msg.contains("打回") || msg.contains("质检"), msg);
        assertTrue(msg.contains("P2") || msg.contains("信息量") || msg.contains("空"), msg);
    }

    @Test
    void rendersAndStoresFile() {
        var tool = catalog.find("pptx-build");
        assertNotNull(tool);
        var result = catalog.invoke(tool, "生成", Map.of("deckJson", DECK, "title", "集成测试-开题报告"), null, null);
        assertNotNull(result);
        System.out.println("[IT] " + result.getText());
        assertTrue(result.getText().contains("演示文稿已生成"), result.getText());
        assertNotNull(result.getFiles());
        assertFalse(result.getFiles().isEmpty());
    }
}
