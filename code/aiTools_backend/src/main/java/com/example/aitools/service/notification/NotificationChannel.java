package com.example.aitools.service.notification;

/**
 * 通知渠道扩展点。
 * <p>本期只实现 {@link InAppNotificationChannel}（站内）；
 * 以后新增邮件渠道实现本接口并加入 notification.channels 即可，业务调用方不变。
 */
public interface NotificationChannel {

    /** 渠道标识：in-app / email */
    String type();

    void send(NotificationMessage message);
}
