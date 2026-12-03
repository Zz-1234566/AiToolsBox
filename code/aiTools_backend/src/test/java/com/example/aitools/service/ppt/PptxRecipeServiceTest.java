package com.example.aitools.service.ppt;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class PptxRecipeServiceTest {

    private static final String DECK = """
            {"theme":"03","out":"deck.pptx","slides":[
              {"type":"cover","kicker":"// 开题报告","title":"智汇工具箱","sub":"多端 AI 工具聚合",
               "stats":[["08","工具"],["05","层"],["03","端"],["01","入口"]],
               "meta":[["项目","智汇工具箱"],["版本","v1.0"],["时间","2026.11"],["状态","开题"]],
               "section":"2026","section_right":"PROPOSAL"},
              {"type":"cards","title":"Contents.","sub":"六章","section":"01","section_right":"CONTENTS",
               "items":[{"title":"背景","desc":"为什么做这个项目"},{"title":"现状","desc":"三条路线"},
                        {"title":"目标","desc":"做到什么程度"},{"title":"架构","desc":"五层结构"},
                        {"title":"难点","desc":"三个问题"},{"title":"进度","desc":"时间表"},
                        {"title":"成果","desc":"交付物"},{"title":"风险","desc":"对策"},
                        {"title":"总结","desc":"下一步"}]},
              {"type":"list","title":"研究方法。","section":"03","section_right":"METHOD",
               "items":[{"title":"文献调研","desc":"领域综述与官方文档"},
                        {"title":"原型实现","desc":"先跑通最小闭环"},
                        {"title":"对比实验","desc":"两条解析路径比对"},
                        {"title":"多端验证","desc":"三端核心流程回归"},
                        {"title":"可用性测试","desc":"5 位同学试用"},
                        {"title":"迭代修正","desc":"按反馈收敛"},
                        {"title":"成稿","desc":"论文与答辩材料"}]},
              {"type":"closing","title":"谢谢观看","sub":"恳请批评指正"}
            ]}""";

    @Test
    void rendersEditablePptx() {
        PptxRecipeService svc = new PptxRecipeService();
        byte[] pptx = svc.render(DECK, "demo", 30);
        assertNotNull(pptx);
        assertTrue(pptx.length > 20_000, "产物过小：" + pptx.length);
        String head = new String(pptx, 0, 4, StandardCharsets.ISO_8859_1);
        assertTrue(head.startsWith("PK"), "不是合法 zip/pptx：" + head);
    }

    @Test
    void rejectsTooManySlides() {
        PptxRecipeService svc = new PptxRecipeService();
        assertThrows(IllegalArgumentException.class, () -> svc.render(DECK, "demo", 2));
    }
}
