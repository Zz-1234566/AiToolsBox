package com.example.aitools.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 联网搜索 / 网页阅读配置（Tavily）。 */
@Data
@Component
@ConfigurationProperties(prefix = "web.search")
public class WebSearchProperties {

    /** 总开关；无 API Key 时工具不会出现在智能体目录里。 */
    private boolean enabled = true;

    private String tavilyApiKey;

    private String tavilyEndpoint = "https://api.tavily.com";

    private int maxResults = 5;

    /** 单次网页读取返回给模型的最大字符数。 */
    private int maxReadChars = 1800;

    /** Tavily extract 服务端等待上限（秒）。 */
    private int timeoutSeconds = 30;

    /** 本地 HTTP 读超时；必须大于服务端 timeout，避免服务端还在抽取时客户端先断开。 */
    private int readTimeoutSeconds = 45;

    private RateLimit rateLimit = new RateLimit();

    /** 联网工具限流：单轮/单用户每日/全站每日。默认值按 Tavily 1000 credits/月保守估算。 */
    @Data
    public static class RateLimit {
        private boolean enabled = true;
        /** Redis 故障时是否放行；默认放行，避免缓存故障把联网功能整个打死。 */
        private boolean failOpen = true;
        /** 单次 Agent 运行内最多搜索次数（与 web-research Skill 的 2 次一致）。 */
        private int runSearchLimit = 2;
        private int runReadLimit = 3;
        /** 单用户每天最多搜索/读网页次数。 */
        private int userDailySearchLimit = 8;
        private int userDailyReadLimit = 12;
        /** 全站每天最多搜索/读网页次数；12+15=27 次/天 ≈ 810 次/月（按每次 1 credit 保守算）。 */
        private int globalDailySearchLimit = 12;
        private int globalDailyReadLimit = 15;
        private int runTtlMinutes = 120;
    }
}
