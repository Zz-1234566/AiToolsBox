package com.example.aitools.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.aitools.entity.BatchTask;
import com.example.aitools.mapper.BatchTaskMapper;
import com.example.aitools.service.notification.NotificationDispatcher;
import com.example.aitools.service.notification.NotificationMessage;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 批量任务结束通知：整批一条，带幂等键。 */
class BatchTaskNotifyTest {

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), BatchTask.class);
    }

    @Test
    @DisplayName("completeBatch → 发送 batch 类型通知并带 dedupeKey")
    void sendsBatchNotification() {
        BatchTaskMapper mapper = mock(BatchTaskMapper.class);
        NotificationDispatcher dispatcher = mock(NotificationDispatcher.class);
        BatchTask task = new BatchTask();
        task.setBatchId("b-1");
        task.setUserId(1L);
        task.setToolCode("image-bg-remover");
        when(mapper.update(any(), any())).thenReturn(1);
        when(mapper.selectOne(any())).thenReturn(task);

        new BatchTaskServiceImpl(dispatcher, mapper).completeBatch("b-1", 2, 1, "[]");

        ArgumentCaptor<NotificationMessage> captor = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(dispatcher).send(captor.capture());
        NotificationMessage msg = captor.getValue();
        assertEquals("batch", msg.getType());
        assertEquals("batch:b-1", msg.getDedupeKey());
        assertTrue(msg.getTitle().contains("部分完成"));
    }
}
