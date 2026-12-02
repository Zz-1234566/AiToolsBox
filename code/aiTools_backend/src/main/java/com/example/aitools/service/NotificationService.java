package com.example.aitools.service;

import com.example.aitools.vo.NotificationVO;

import java.time.LocalDateTime;
import java.util.List;

/** 站内通知。 */
public interface NotificationService {

    void create(Long userId, String type, String title, String content,
                String linkType, String linkId, LocalDateTime expireTime);

    List<NotificationVO> list(Long userId, boolean unreadOnly, int limit, int offset);

    long unreadCount(Long userId);

    void markRead(Long id, Long userId);

    void markAllRead(Long userId);

    void delete(Long id, Long userId);
}
