package com.example.aitools.agent;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 办公工具的参数白名单：模型自己造参数名时必须报错，不能静默丢掉。
 */
@SpringBootTest
class OfficeToolArgsTest {

    @Autowired
    private AgentToolCatalog catalog;

    @Test
    void knownArgsPass() {
        assertDoesNotThrow(() -> catalog.assertOfficeArgs(AgentToolCatalog.TOOL_XLSX_WRITE,
                Set.of("file", "ops")));
        assertDoesNotThrow(() -> catalog.assertOfficeArgs(AgentToolCatalog.TOOL_PDF_SPLIT,
                Set.of("file", "ranges")));
    }

    @Test
    void unknownArgReportsAllowedOnes() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> catalog.assertOfficeArgs(AgentToolCatalog.TOOL_XLSX_WRITE,
                        Set.of("file", "updates")));
        String msg = e.getMessage();
        assertTrue(msg.contains("updates"), msg);
        assertTrue(msg.contains("ops"), "报错要告诉模型能用什么：" + msg);
    }

    @Test
    void officeToolSetIsExactlyTheSeven() {
        assertTrue(catalog.isOfficeTool(AgentToolCatalog.TOOL_DOC_EDIT));
        assertTrue(catalog.isOfficeTool(AgentToolCatalog.TOOL_PDF_TO_IMAGE));
        assertTrue(catalog.isOfficeTool(AgentToolCatalog.TOOL_XLSX_READ));
        assertTrue(!catalog.isOfficeTool(AgentToolCatalog.TOOL_PPTX_BUILD), "pptx 不属于这组，别误伤");
    }
}
