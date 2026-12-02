package com.example.aitools.service;

import com.example.aitools.vo.NotificationVO;

import java.time.LocalDateTime;
import java.util.List;

/** 站内通知。 */
public interface NotificationService {

    void create(Long userId, String type, String title, String content,
                String linkType, String linkId, LocalDateTime expireTime);

    /** 带业务幂等键写入：dedupeKey 已存在时静默跳过 */
    void createOnce(Long userId, String type, String title, String content,
                    String linkType, String linkId, String dedupeKey, java.time.LocalDateTime expireTime);

    List<NotificationVO> list(Long userId, boolean unreadOnly, int limit, int offset);

    long unreadCount(Long userId);

    void markRead(Long id, Long userId);

    void markAllRead(Long userId);

    void delete(Long id, Long userId);
}
