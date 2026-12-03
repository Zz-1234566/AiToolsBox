package com.example.aitools.service.web;

import com.example.aitools.config.WebSearchProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WebRateLimiterTest {

    private StringRedisTemplate redis;
    private ValueOperations<String, String> values;
    private WebSearchProperties props;
    private WebRateLimiter limiter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        props = new WebSearchProperties();
        props.getRateLimit().setRunSearchLimit(2);
        props.getRateLimit().setUserDailySearchLimit(8);
        props.getRateLimit().setGlobalDailySearchLimit(12);
        limiter = new WebRateLimiter(redis, props);
    }

    @Test
    @DisplayName("未超过单轮上限 → 放行")
    void allowsWithinRunLimit() {
        when(values.increment(anyString())).thenReturn(1L);
        assertTrue(limiter.acquire(1L, "run-1", "web-search").allowed());
    }

    @Test
    @DisplayName("超过单轮搜索上限 → 拒绝")
    void rejectsOverRunLimit() {
        when(values.increment(contains(":run:"))).thenReturn(3L);
        when(values.increment(contains(":user:"))).thenReturn(1L);
        when(values.increment(contains(":global:"))).thenReturn(1L);
        WebRateLimiter.Decision d = limiter.acquire(1L, "run-1", "web-search");
        assertFalse(d.allowed());
        assertTrue(d.message().contains("本轮"));
    }

    @Test
    @DisplayName("Redis 异常默认 fail-open")
    void failsOpenWhenRedisDown() {
        when(values.increment(anyString())).thenThrow(new RuntimeException("down"));
        assertTrue(limiter.acquire(1L, "run-1", "web-search").allowed());
    }

    @Test
    @DisplayName("关闭 fail-open 后 Redis 异常拒绝")
    void failsClosedWhenConfigured() {
        props.getRateLimit().setFailOpen(false);
        when(values.increment(anyString())).thenThrow(new RuntimeException("down"));
        assertFalse(limiter.acquire(1L, "run-1", "web-search").allowed());
    }
}
