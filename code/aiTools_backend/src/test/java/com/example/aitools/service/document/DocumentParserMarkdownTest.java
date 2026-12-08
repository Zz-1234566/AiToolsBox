package com.example.aitools.service.document;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class DocumentParserMarkdownTest {

    private final DocumentParser parser = new DocumentParser(mock(ZipArchiveService.class));

    @Test
    void parsesMarkdownAsPlainText() {
        String body = "# 标题\n\n- 第一项\n- 第二项\n";
        MockMultipartFile file = new MockMultipartFile("file", "notes.md",
                "text/markdown", body.getBytes(StandardCharsets.UTF_8));
        String text = parser.parse(file);
        assertTrue(text.contains("# 标题"));
        assertTrue(text.contains("第一项"));
    }

    @Test
    void parsesMarkdownLongExtension() {
        String body = "markdown body";
        MockMultipartFile file = new MockMultipartFile("file", "notes.markdown",
                "text/markdown", body.getBytes(StandardCharsets.UTF_8));
        assertTrue(parser.parse(file).contains(body));
    }
}
