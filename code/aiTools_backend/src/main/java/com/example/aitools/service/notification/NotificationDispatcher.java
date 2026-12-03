package com.example.aitools.service.notification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;

/**
 * 按配置分发通知到各渠道。
 * <p>默认只启用站内；邮件渠道实现后把 {@code email} 加进
 * {@code notification.channels} 即可，无需改业务代码。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationDispatcher {

    private final List<NotificationChannel> channels;

    @Value("${notification.channels:in-app}")
    private String enabledChannels;

    /**
     * @return 是否至少有一个启用渠道发送成功；全部失败返回 false，调用方可据此重试
     */
    public boolean send(NotificationMessage message) {
        if (message == null || message.getUserId() == null) {
            return false;
        }
        List<String> enabled = Arrays.stream(enabledChannels.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        boolean anySent = false;
        for (NotificationChannel channel : channels) {
            if (!enabled.contains(channel.type())) {
                continue;
            }
            try {
                channel.send(message);
                anySent = true;
            } catch (Exception e) {
                // 单渠道失败不影响其他渠道，也不回滚业务
                log.warn("[notification] 渠道发送失败 channel={} userId={}: {}",
                        channel.type(), message.getUserId(), e.getMessage());
            }
        }
        return anySent;
    }
}
