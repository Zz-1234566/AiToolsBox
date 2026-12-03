package com.example.aitools.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.aitools.common.Constants;
import com.example.aitools.common.ResultCode;
import com.example.aitools.entity.Notification;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.mapper.NotificationMapper;
import com.example.aitools.service.NotificationService;
import com.example.aitools.vo.NotificationVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    /** 与 sys_notification 字段长度保持一致，超长内容落库前截断，避免整条通知丢失。 */
    private static final int TITLE_MAX_LENGTH = 200;
    private static final int CONTENT_MAX_LENGTH = 1000;

    private final NotificationMapper notificationMapper;

    @Override
    public void create(Long userId, String type, String title, String content,
                       String linkType, String linkId, LocalDateTime expireTime) {
        insert(userId, type, title, content, linkType, linkId, null, expireTime);
    }

    @Override
    public void createOnce(Long userId, String type, String title, String content,
                           String linkType, String linkId, String dedupeKey, LocalDateTime expireTime) {
        insert(userId, type, title, content, linkType, linkId,
                dedupeKey == null || dedupeKey.isBlank() ? null : dedupeKey, expireTime);
    }

    private void insert(Long userId, String type, String title, String content,
                        String linkType, String linkId, String dedupeKey, LocalDateTime expireTime) {
        if (userId == null) return;
        Notification n = new Notification();
        n.setUserId(userId);
        n.setType(type == null || type.isBlank() ? "system" : type);
        n.setTitle(truncate(title == null ? "" : title, TITLE_MAX_LENGTH));
        n.setContent(truncate(content, CONTENT_MAX_LENGTH));
        n.setLinkType(linkType);
        n.setLinkId(linkId);
        n.setDedupeKey(dedupeKey);
        n.setIsRead(0);
        n.setExpireTime(expireTime);
        n.setDr(Constants.DR_NORMAL);
        try {
            notificationMapper.insert(n);
        } catch (DuplicateKeyException e) {
            // 同一业务事件已通知过：幂等跳过
            log.debug("[notification] 重复通知已忽略 dedupeKey={}", dedupeKey);
        }
    }

    private String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max - 1) + "…";
    }

    @Override
    public List<NotificationVO> list(Long userId, boolean unreadOnly, int limit, int offset) {
        int n = Math.min(Math.max(limit, 1), 50);
        int off = Math.max(offset, 0);
        LocalDateTime now = LocalDateTime.now();
        LambdaQueryWrapper<Notification> w = new LambdaQueryWrapper<>();
        w.eq(Notification::getUserId, userId)
                .eq(Notification::getDr, Constants.DR_NORMAL)
                .eq(unreadOnly, Notification::getIsRead, 0)
                .and(q -> q.isNull(Notification::getExpireTime)
                        .or().gt(Notification::getExpireTime, now))
                .orderByDesc(Notification::getCreateTime)
                .orderByDesc(Notification::getId)
                .last("LIMIT " + n + " OFFSET " + off);
        return notificationMapper.selectList(w).stream().map(this::toVO).toList();
    }

    @Override
    public long unreadCount(Long userId) {
        LambdaQueryWrapper<Notification> w = new LambdaQueryWrapper<>();
        w.eq(Notification::getUserId, userId)
                .eq(Notification::getDr, Constants.DR_NORMAL)
                .eq(Notification::getIsRead, 0)
                .and(q -> q.isNull(Notification::getExpireTime)
                        .or().gt(Notification::getExpireTime, LocalDateTime.now()));
        return notificationMapper.selectCount(w);
    }

    @Override
    public void markRead(Long id, Long userId) {
        LambdaUpdateWrapper<Notification> w = new LambdaUpdateWrapper<>();
        w.eq(Notification::getId, id)
                .eq(Notification::getUserId, userId)
                .eq(Notification::getDr, Constants.DR_NORMAL)
                .eq(Notification::getIsRead, 0)
                .set(Notification::getIsRead, 1)
                .set(Notification::getReadTime, LocalDateTime.now());
        notificationMapper.update(null, w);
    }

    @Override
    public void markAllRead(Long userId) {
        LambdaUpdateWrapper<Notification> w = new LambdaUpdateWrapper<>();
        w.eq(Notification::getUserId, userId)
                .eq(Notification::getDr, Constants.DR_NORMAL)
                .eq(Notification::getIsRead, 0)
                .set(Notification::getIsRead, 1)
                .set(Notification::getReadTime, LocalDateTime.now());
        notificationMapper.update(null, w);
    }

    @Override
    public void delete(Long id, Long userId) {
        Notification exist = notificationMapper.selectOne(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getId, id)
                .eq(Notification::getUserId, userId)
                .eq(Notification::getDr, Constants.DR_NORMAL)
                .last("LIMIT 1"));
        if (exist == null) {
            throw new BusinessException(ResultCode.NOT_FOUND.getCode(), "通知不存在或无权操作");
        }
        notificationMapper.deleteById(id);
    }

    private NotificationVO toVO(Notification n) {
        NotificationVO vo = new NotificationVO();
        vo.setId(n.getId());
        vo.setType(n.getType());
        vo.setTitle(n.getTitle());
        vo.setContent(n.getContent());
        vo.setLinkType(n.getLinkType());
        vo.setLinkId(n.getLinkId());
        vo.setRead(n.getIsRead() != null && n.getIsRead() == 1);
        vo.setCreateTime(n.getCreateTime());
        return vo;
    }
}
