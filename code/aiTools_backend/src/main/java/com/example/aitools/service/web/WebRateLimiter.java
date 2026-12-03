package com.example.aitools.service.web;

import com.example.aitools.config.WebSearchProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.TimeUnit;

/**
 * 联网工具限流：单轮 → 单用户每日 → 全站每日。
 *
 * <p>默认值按 Tavily 1000 credits/月保守估算；Redis 故障默认 fail-open，
 * 避免缓存故障把联网功能整体打死。公网部署可把 fail-open 改为 false。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WebRateLimiter {

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final String PREFIX = "web:rl:";

    private final StringRedisTemplate redis;
    private final WebSearchProperties props;

    public Decision acquire(Long userId, String runId, String toolCode) {
        WebSearchProperties.RateLimit cfg = props.getRateLimit();
        if (cfg == null || !cfg.isEnabled()) {
            return Decision.allow();
        }
        String action = "web-search".equals(toolCode) ? "search" : "read";
        String label = "search".equals(action) ? "联网搜索" : "网页阅读";
        try {
            if (runId != null && !runId.isBlank()) {
                int limit = "search".equals(action) ? cfg.getRunSearchLimit() : cfg.getRunReadLimit();
                long n = increment(PREFIX + action + ":run:" + runId, cfg.getRunTtlMinutes() * 60L);
                if (limit > 0 && n > limit) {
                    return Decision.deny("本轮" + label + "已达上限（" + limit + " 次），请直接基于已有结果回答。");
                }
            }
            String day = LocalDate.now().format(DAY);
            long dailyTtl = secondsToTomorrow();
            if (userId != null) {
                int limit = "search".equals(action) ? cfg.getUserDailySearchLimit() : cfg.getUserDailyReadLimit();
                long n = increment(PREFIX + action + ":user:" + userId + ":" + day, dailyTtl);
                if (limit > 0 && n > limit) {
                    return Decision.deny("今日" + label + "次数已达上限（" + limit + " 次），请明天再试。");
                }
            }
            int globalLimit = "search".equals(action)
                    ? cfg.getGlobalDailySearchLimit() : cfg.getGlobalDailyReadLimit();
            long globalN = increment(PREFIX + action + ":global:" + day, dailyTtl);
            if (globalLimit > 0 && globalN > globalLimit) {
                return Decision.deny("今日全站" + label + "额度已用完，请明天再试。");
            }
            return Decision.allow();
        } catch (Exception e) {
            if (cfg.isFailOpen()) {
                log.warn("[web-rate-limit] Redis 不可用，按 fail-open 放行: {}", e.getMessage());
                return Decision.allow();
            }
            log.warn("[web-rate-limit] Redis 不可用，按 fail-closed 拒绝: {}", e.getMessage());
            return Decision.deny("联网服务限流暂时不可用，请稍后重试。");
        }
    }

    private long increment(String key, long ttlSeconds) {
        Long n = redis.opsForValue().increment(key);
        if (n == null) {
            return 0;
        }
        if (n == 1) {
            redis.expire(key, Math.max(ttlSeconds, 60), TimeUnit.SECONDS);
        }
        return n;
    }

    private long secondsToTomorrow() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime next = now.toLocalDate().plusDays(1).atStartOfDay();
        return Math.max(Duration.between(now, next).getSeconds() + 60, 60);
    }

    public record Decision(boolean allowed, String message) {
        static Decision allow() {
            return new Decision(true, null);
        }

        static Decision deny(String message) {
            return new Decision(false, message);
        }
    }
}
