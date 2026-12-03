package com.example.aitools.service.web;

import com.example.aitools.config.WebSearchProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class WebSearchServiceTest {

    private RestTemplate restTemplate;
    private MockRestServiceServer server;
    private WebSearchProperties props;
    private WebSearchService service;

    @BeforeEach
    void setUp() {
        restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        props = new WebSearchProperties();
        props.setTavilyApiKey("tvly-test");
        props.setTavilyEndpoint("https://api.tavily.com");
        props.setMaxResults(3);
        props.setMaxReadChars(1000);
        service = new WebSearchService(restTemplate, props);
    }

    @Test
    @DisplayName("搜索：格式化为带 URL 的结果列表")
    void formatsSearchResults() {
        server.expect(requestTo("https://api.tavily.com/search"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"include_published_date\":true")))
                .andRespond(withSuccess("""
                        {"results":[
                          {"title":"官方文档","url":"https://example.com/doc","content":"这是摘要","published_date":"2026-01-01"}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        String out = service.search("测试关键词");

        assertTrue(out.contains("官方文档"));
        assertTrue(out.contains("https://example.com/doc"));
        assertTrue(out.contains("2026-01-01"));
        server.verify();
    }

    @Test
    @DisplayName("网页读取：返回标题/URL/正文并截断")
    void formatsExtractedPage() {
        String raw = "甲".repeat(1200);
        server.expect(requestTo("https://api.tavily.com/extract"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("""
                        {"results":[{"title":"示例文章","url":"https://93.184.216.34/a","raw_content":"%s","published_date":"2026-02-02"}]}
                        """.formatted(raw), MediaType.APPLICATION_JSON));

        String out = service.read("https://93.184.216.34/a");

        assertTrue(out.contains("示例文章"));
        assertTrue(out.contains("https://93.184.216.34/a"));
        assertTrue(out.contains("正文过长，已截断"));
        server.verify();
    }

    @Test
    @DisplayName("网页读取：拒绝 localhost / 内网地址")
    void rejectsPrivateUrl() {
        assertThrows(IllegalArgumentException.class, () -> service.read("http://127.0.0.1/a"));
        assertThrows(IllegalArgumentException.class, () -> service.read("http://localhost/a"));
        assertThrows(IllegalArgumentException.class, () -> service.read("http://[::127.0.0.1]/a"));
        assertThrows(IllegalArgumentException.class, () -> service.read("http://[64:ff9b::7f00:1]/a"));
        assertThrows(IllegalArgumentException.class, () -> service.read("http://[2002:7f00:1::]/a"));
        server.verify();
    }

    @Test
    @DisplayName("搜索结果整体不超过智能体回灌上限")
    void keepsSearchOutputWithinBudget() {
        StringBuilder results = new StringBuilder();
        for (int i = 1; i <= 5; i++) {
            if (i > 1) results.append(',');
            results.append("{\"title\":\"结果").append(i).append('\"')
                    .append(",\"url\":\"https://example.com/").append("a".repeat(180)).append(i).append('\"')
                    .append(",\"content\":\"").append("内容".repeat(200)).append('\"')
                    .append(",\"published_date\":\"2026-12-03\"}");
        }
        server.expect(requestTo("https://api.tavily.com/search"))
                .andRespond(withSuccess("{\"results\":[" + results + "]}", MediaType.APPLICATION_JSON));

        String out = service.search("预算测试");
        assertTrue(out.length() <= 1900, "搜索工具输出过长：" + out.length());
        server.verify();
    }

    @Test
    @DisplayName("未配置 Key：工具不可用，直接报配置错误")
    void rejectsWhenDisabled() {
        props.setTavilyApiKey("");
        assertTrue(!service.isEnabled());
        assertThrows(IllegalStateException.class, () -> service.search("测试"));
    }
}
