package com.example.aitools.controller;

import com.example.aitools.common.Result;
import com.example.aitools.service.NotificationService;
import com.example.aitools.utils.AuthUtil;
import com.example.aitools.vo.NotificationVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 站内通知。 */
@RestController
@RequestMapping("/api/notification")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;
    private final AuthUtil authUtil;

    @GetMapping("/list")
    public Result<List<NotificationVO>> list(@RequestParam(required = false) Integer limit,
                                             @RequestParam(required = false) Integer offset,
                                             @RequestParam(required = false, defaultValue = "false") boolean unreadOnly,
                                             HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        int n = limit == null ? 20 : limit;
        int off = offset == null ? 0 : offset;
        return Result.success(notificationService.list(userId, unreadOnly, n, off));
    }

    @GetMapping("/unread-count")
    public Result<Map<String, Long>> unreadCount(HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        return Result.success(Map.of("count", notificationService.unreadCount(userId)));
    }

    @PostMapping("/{id}/read")
    public Result<Void> read(@PathVariable Long id, HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        notificationService.markRead(id, userId);
        return Result.success(null);
    }

    @PostMapping("/read-all")
    public Result<Void> readAll(HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        notificationService.markAllRead(userId);
        return Result.success(null);
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id, HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        notificationService.delete(id, userId);
        return Result.success(null);
    }
}
