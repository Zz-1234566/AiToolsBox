package com.example.aitools.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.aitools.entity.AgentMessage;
import com.example.aitools.entity.AgentSession;
import com.example.aitools.mapper.AgentMessageMapper;
import com.example.aitools.mapper.AgentSessionMapper;
import com.example.aitools.vo.AgentMessageVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 会话消息查询测试。
 *
 * <p><b>为什么值得测</b>：`messages(n)` 的语义是「最近 n 条」，旧实现却是
 * `ORDER BY seq ASC LIMIT n`（取最旧 n 条）。会话长到超过 n 条后，上下文注入、
 * 「重新生成」恢复附件、画像抽取都会用错数据，而且没有任何报错。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AgentSessionServiceImplTest {

    private static final Long USER_ID = 1L;
    private static final String SESSION_ID = "s1";

    @Mock private AgentSessionMapper sessionMapper;
    @Mock private AgentMessageMapper messageMapper;

    private AgentSessionServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        // 纯单测没有 MyBatis 启动流程，LambdaQueryWrapper 取 SQL 前需要先注册实体元数据
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                AgentMessage.class);
    }

    @BeforeEach
    void setUp() {
        service = new AgentSessionServiceImpl(sessionMapper, messageMapper);
        AgentSession session = new AgentSession();
        session.setSessionId(SESSION_ID);
        session.setUserId(USER_ID);
        session.setMessageCount(60);
        when(sessionMapper.selectOne(any())).thenReturn(session);
    }

    @Test
    @DisplayName("按 seq 倒序取最近 N 条，返回时翻回升序")
    void returnsLatestMessagesInAscendingOrder() {
        // 模拟数据库按 seq DESC + LIMIT 50 返回：60..11
        List<AgentMessage> dbRows = new ArrayList<>();
        for (int seq = 60; seq >= 11; seq--) {
            dbRows.add(message(seq));
        }
        when(messageMapper.selectList(any())).thenReturn(dbRows);

        List<AgentMessageVO> out = service.messages(USER_ID, SESSION_ID, 50);

        assertEquals(50, out.size());
        assertEquals(11, out.get(0).getSeq(), "结果必须是升序，第一条是最早的 11");
        assertEquals(60, out.get(out.size() - 1).getSeq(), "结果最后一条必须是最新的 60");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<AgentMessage>> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(messageMapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment().toUpperCase();
        assertTrue(sql.contains("ORDER BY"), sql);
        assertTrue(sql.contains("DESC"), "必须按 seq 倒序取最近 N 条：" + sql);
    }

    private static AgentMessage message(int seq) {
        AgentMessage m = new AgentMessage();
        m.setSessionId(SESSION_ID);
        m.setUserId(USER_ID);
        m.setSeq(seq);
        m.setRole(seq % 2 == 0 ? "assistant" : "user");
        m.setContent("消息" + seq);
        return m;
    }
}
