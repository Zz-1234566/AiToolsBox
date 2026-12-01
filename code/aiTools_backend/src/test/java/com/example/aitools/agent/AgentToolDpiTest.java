package com.example.aitools.agent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * pdf-to-image 的 dpi 参数。
 *
 * <p>模型按白名单给了 {@code dpi}，实现却硬编码 150，属于「参数静默落空」；
 * 这里锁住「有值就生效、越界/非法回落 150」的行为。
 */
class AgentToolDpiTest {

    @Test
    @DisplayName("缺省/非法/越界 → 150，合法值原样生效")
    void parsesDpiWithBounds() {
        assertEquals(150f, AgentToolCatalog.parseDpi(null));
        assertEquals(150f, AgentToolCatalog.parseDpi(" "));
        assertEquals(150f, AgentToolCatalog.parseDpi("abc"));
        assertEquals(150f, AgentToolCatalog.parseDpi("10"));
        assertEquals(150f, AgentToolCatalog.parseDpi("1000"));
        assertEquals(200f, AgentToolCatalog.parseDpi("200"));
        assertEquals(96f, AgentToolCatalog.parseDpi("96.0"));
    }
}
