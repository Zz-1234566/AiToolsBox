package com.example.aitools.service.notification;

import com.example.aitools.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 站内通知渠道：写入 sys_notification。 */
@Component
@RequiredArgsConstructor
public class InAppNotificationChannel implements NotificationChannel {

    public static final String TYPE = "in-app";

    private final NotificationService notificationService;

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void send(NotificationMessage message) {
        notificationService.createOnce(message.getUserId(), message.getType(), message.getTitle(),
                message.getContent(), message.getLinkType(), message.getLinkId(),
                message.getDedupeKey(), message.getExpireTime());
    }
}
