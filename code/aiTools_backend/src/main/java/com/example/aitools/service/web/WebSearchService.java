package com.example.aitools.service.web;

import com.example.aitools.config.WebSearchConfig;
import com.example.aitools.config.WebSearchProperties;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tavily 联网搜索 / 网页正文提取。
 *
 * <p>只负责「调服务 + 把结果整理成模型能读的文本」，权限、限额、引用规范由 Agent 工具和 Skill 控制。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WebSearchService {

    private static final int MAX_QUERY_LENGTH = 500;
    private static final int MAX_URL_LENGTH = 1000;
    private static final int MAX_SNIPPET_LENGTH = 180;
    /** 智能体回灌上限 2000；工具自己留 100 字符余量，避免尾部提示被二次截断。 */
    private static final int MAX_RESULT_CHARS = 1900;

    @Qualifier(WebSearchConfig.WEB_SEARCH_REST_TEMPLATE)
    private final RestTemplate restTemplate;
    private final WebSearchProperties props;

    public boolean isEnabled() {
        return props.isEnabled()
                && props.getTavilyApiKey() != null && !props.getTavilyApiKey().isBlank()
                && props.getTavilyEndpoint() != null && !props.getTavilyEndpoint().isBlank();
    }

    public String search(String query) {
        requireEnabled();
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) {
            throw new IllegalArgumentException("搜索关键词不能为空");
        }
        if (q.length() > MAX_QUERY_LENGTH) {
            q = q.substring(0, MAX_QUERY_LENGTH);
        }
        int maxResults = Math.min(Math.max(props.getMaxResults(), 1), 10);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("api_key", props.getTavilyApiKey());
        body.put("query", q);
        body.put("max_results", maxResults);
        body.put("search_depth", "basic");
        body.put("include_answer", false);
        body.put("include_raw_content", false);
        body.put("include_published_date", true);

        log.info("[web-search] query={}, maxResults={}", q, maxResults);
        JsonNode root = post("/search", body, "联网搜索");
        return formatSearch(root, q);
    }

    public String read(String url) {
        requireEnabled();
        String target = url == null ? "" : url.trim();
        validateUrl(target);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("api_key", props.getTavilyApiKey());
        body.put("urls", List.of(target));
        body.put("extract_depth", "basic");
        body.put("format", "markdown");
        body.put("include_published_date", true);
        body.put("timeout", Math.min(Math.max(props.getTimeoutSeconds(), 5), 60));

        log.info("[web-read] url={}", target);
        JsonNode root = post("/extract", body, "网页读取");
        JsonNode results = root.path("results");
        if (!results.isArray() || results.isEmpty()) {
            JsonNode failed = root.path("failed_results");
            String reason = failed.isArray() && !failed.isEmpty()
                    ? failed.get(0).path("error").asText("页面无法访问")
                    : "页面没有可提取的正文";
            throw new IllegalStateException("网页读取失败：" + reason);
        }

        JsonNode page = results.get(0);
        String raw = page.path("raw_content").asText("");
        if (raw.isBlank()) {
            throw new IllegalStateException("网页读取失败：正文为空");
        }
        int maxChars = Math.min(Math.max(props.getMaxReadChars(), 1000), 30000);
        String pageTitle = page.path("title").asText("").trim();
        if (pageTitle.isBlank()) {
            pageTitle = target;
        }
        pageTitle = truncate(pageTitle, 120);
        StringBuilder head = new StringBuilder();
        head.append("【网页标题】").append(pageTitle).append('\n');
        head.append("【URL】").append(page.path("url").asText(target)).append('\n');
        String published = page.path("published_date").asText("");
        if (!published.isBlank()) {
            head.append("【发布时间】").append(published).append('\n');
        }
        head.append('\n');

        int contentBudget = Math.max(200, MAX_RESULT_CHARS - head.length() - 40);
        int effectiveMax = Math.min(maxChars, contentBudget);
        boolean cut = raw.length() > effectiveMax;
        String visible = cut ? raw.substring(0, effectiveMax) : raw;
        StringBuilder out = new StringBuilder(head).append(visible);
        if (cut) {
            out.append("\n\n（正文过长，已截断到 ").append(effectiveMax).append(" 字符）");
        }
        return out.toString();
    }

    private JsonNode post(String path, Map<String, Object> body, String action) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            JsonNode root = restTemplate.postForObject(
                    props.getTavilyEndpoint().replaceAll("/+$", "") + path,
                    new HttpEntity<>(body, headers),
                    JsonNode.class);
            if (root == null) {
                throw new IllegalStateException(action + "失败：服务返回空响应");
            }
            return root;
        } catch (RestClientResponseException e) {
            log.warn("[web-search] {} 返回异常 status={}", action, e.getStatusCode().value());
            throw new IllegalStateException(action + "失败：服务返回 HTTP " + e.getStatusCode().value());
        } catch (ResourceAccessException e) {
            log.warn("[web-search] {} 连接失败: {}", action, e.getMessage());
            throw new IllegalStateException(action + "失败：连接超时或网络不可用");
        }
    }

    private String formatSearch(JsonNode root, String query) {
        JsonNode results = root.path("results");
        if (!results.isArray() || results.isEmpty()) {
            return "未找到与「" + query + "」相关的搜索结果。";
        }
        String footer = "\n需要正文时，对上面的 URL 调用 web-read。最终回答必须保留来源链接。";
        StringBuilder out = new StringBuilder("【搜索结果】").append(query).append('\n');
        int i = 1;
        for (JsonNode r : results) {
            String title = truncate(r.path("title").asText("未命名结果"), 100);
            String url = r.path("url").asText("");
            String content = r.path("content").asText("");
            String published = r.path("published_date").asText("");
            StringBuilder block = new StringBuilder();
            block.append('\n').append(i).append(". ").append(title).append('\n');
            block.append("   URL: ").append(url).append('\n');
            if (!published.isBlank()) {
                block.append("   发布时间: ").append(published).append('\n');
            }
            int remaining = MAX_RESULT_CHARS - out.length() - footer.length();
            if (block.length() >= remaining) {
                out.append("\n（结果较多，已省略后续条目）");
                break;
            }
            if (!content.isBlank()) {
                int snippetBudget = Math.max(40, remaining - block.length() - 20);
                int snippetMax = Math.min(MAX_SNIPPET_LENGTH, snippetBudget);
                if (snippetMax >= 40) {
                    block.append("   摘要: ").append(truncate(content, snippetMax)).append('\n');
                }
            }
            out.append(block);
            i++;
        }
        if (out.length() + footer.length() <= MAX_RESULT_CHARS) {
            out.append(footer);
        }
        return out.length() <= MAX_RESULT_CHARS ? out.toString()
                : out.substring(0, MAX_RESULT_CHARS - 1) + "…";
    }

    private String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    private void requireEnabled() {
        if (!isEnabled()) {
            throw new IllegalStateException("联网搜索未配置：请设置 TAVILY_API_KEY");
        }
    }

    /** 防止把 localhost / 内网 / 元数据地址交给远端抓取服务。 */
    private void validateUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("网页 URL 不能为空");
        }
        if (url.length() > MAX_URL_LENGTH) {
            throw new IllegalArgumentException("网页 URL 过长");
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (Exception e) {
            throw new IllegalArgumentException("网页 URL 格式不合法");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new IllegalArgumentException("只支持 http/https 网页");
        }
        if (uri.getUserInfo() != null) {
            throw new IllegalArgumentException("网页 URL 不能包含账号密码");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("网页 URL 缺少域名");
        }
        String lower = host.toLowerCase();
        if (lower.equals("localhost") || lower.endsWith(".localhost")
                || lower.endsWith(".local") || lower.endsWith(".internal")) {
            throw new IllegalArgumentException("不允许访问内网地址");
        }
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (isPrivate(address)) {
                    throw new IllegalArgumentException("不允许访问内网地址");
                }
            }
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("域名无法解析：" + host);
        }
    }

    private boolean isPrivate(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] b = address.getAddress();
        if (b.length == 4) {
            return isPrivateV4(b, 0);
        }
        // fc00::/7（IPv6 唯一本地地址）
        if ((b[0] & 0xfe) == 0xfc) {
            return true;
        }
        // IPv4-mapped ::ffff:a.b.c.d 与 IPv4-compatible ::a.b.c.d
        boolean first10Zero = true;
        for (int i = 0; i < 10; i++) {
            if (b[i] != 0) { first10Zero = false; break; }
        }
        if (first10Zero && ((b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff
                || (b[10] == 0 && b[11] == 0))) {
            return isPrivateV4(b, 12);
        }
        // NAT64 64:ff9b::/96
        if ((b[0] & 0xff) == 0x00 && (b[1] & 0xff) == 0x64
                && (b[2] & 0xff) == 0xff && (b[3] & 0xff) == 0x9b) {
            return isPrivateV4(b, 12);
        }
        // 6to4 2002:aabb:ccdd::/48 → 内嵌 a.b.c.d
        if ((b[0] & 0xff) == 0x20 && (b[1] & 0xff) == 0x02) {
            return isPrivateV4(b, 2);
        }
        return false;
    }

    private boolean isPrivateV4(byte[] b, int offset) {
        int a = b[offset] & 0xff;
        int c = b[offset + 1] & 0xff;
        return a == 0 || a == 10 || a == 127
                || (a == 100 && (c & 0xc0) == 64)          // 100.64/10
                || (a == 169 && c == 254)                  // 169.254/16
                || (a == 172 && c >= 16 && c <= 31)        // 172.16/12
                || (a == 192 && c == 168)                  // 192.168/16
                || a >= 224;                               // 组播/保留
    }
}
