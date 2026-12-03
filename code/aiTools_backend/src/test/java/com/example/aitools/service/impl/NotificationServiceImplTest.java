package com.example.aitools.service.impl;

import com.example.aitools.entity.Notification;
import com.example.aitools.mapper.NotificationMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationServiceImplTest {

    @Test
    @DisplayName("超长标题/正文在落库前截断，避免整条通知插入失败")
    void truncatesOverlongTitleAndContent() {
        NotificationMapper mapper = mock(NotificationMapper.class);
        when(mapper.insert(any())).thenReturn(1);
        NotificationServiceImpl service = new NotificationServiceImpl(mapper);

        service.create(1L, "schedule_reminder", "提".repeat(250), "内".repeat(1200), null, null, null);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(mapper).insert(captor.capture());
        Notification n = captor.getValue();
        assertEquals(200, n.getTitle().length());
        assertEquals(1000, n.getContent().length());
        assertTrue(n.getTitle().endsWith("…"));
        assertTrue(n.getContent().endsWith("…"));
    }
}
