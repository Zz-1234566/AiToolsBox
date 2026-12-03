package com.example.aitools.config;

import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

/** 联网搜索专用的 HTTP 客户端：与 AI 调用分开配置超时，避免长网页拖住工具线程。 */
@Configuration
public class WebSearchConfig {

    public static final String WEB_SEARCH_REST_TEMPLATE = "webSearchRestTemplate";

    @Bean(WEB_SEARCH_REST_TEMPLATE)
    public RestTemplate webSearchRestTemplate(RestTemplateBuilder builder, WebSearchProperties props) {
        int extractTimeout = Math.max(props.getTimeoutSeconds(), 5);
        int readTimeout = Math.max(props.getReadTimeoutSeconds(), extractTimeout + 5);
        return builder
                .setConnectTimeout(Duration.ofSeconds(10))
                .setReadTimeout(Duration.ofSeconds(readTimeout))
                .build();
    }
}
