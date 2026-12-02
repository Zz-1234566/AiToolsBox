package com.example.aitools.service.impl;

import com.example.aitools.entity.UserProfile;
import com.example.aitools.mapper.UserProfileMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 用户画像读取降级测试。
 *
 * <p><b>为什么值得测</b>：画像读取在智能体主链路上；数据库缺列/抖动时
 * 不能把整次运行拖垮，必须降级为空画像继续跑。
 */
class AgentProfileServiceImplTest {

    @Test
    @DisplayName("画像查询异常 → 返回空串，不向上抛")
    void getProfileTextDegradesWhenQueryFails() {
        UserProfileMapper mapper = mock(UserProfileMapper.class);
        when(mapper.selectOne(any())).thenThrow(new RuntimeException("Unknown column 'manual_keys'"));
        AgentProfileServiceImpl service =
                new AgentProfileServiceImpl(mapper, null, new ObjectMapper(), null);

        assertEquals("", service.getProfileText(1L));
    }

    @Test
    @DisplayName("保存偏好：只有 manualKeys 中的键会被钉住，未编辑的 AI 键保持可更新")
    void savePreferencesPinsOnlyEditedKeys() throws Exception {
        UserProfileMapper mapper = mock(UserProfileMapper.class);
        when(mapper.selectOne(any())).thenReturn(null);
        ObjectMapper objectMapper = new ObjectMapper();
        AgentProfileServiceImpl service =
                new AgentProfileServiceImpl(mapper, null, objectMapper, null);

        Map<String, String> prefs = new LinkedHashMap<>();
        prefs.put("language", "中文");
        prefs.put("tone", "简洁");
        service.savePreferences(1L, prefs, List.of("language"));

        ArgumentCaptor<UserProfile> captor = ArgumentCaptor.forClass(UserProfile.class);
        verify(mapper).insert(captor.capture());
        UserProfile saved = captor.getValue();
        assertEquals(prefs, objectMapper.readValue(saved.getPreferences(), Map.class));
        assertEquals(List.of("language"),
                objectMapper.readValue(saved.getManualKeys(), List.class));
    }

    @Test
    @DisplayName("旧客户端不传 manualKeys → 兼容为全部键手工")
    void savePreferencesWithoutManualKeysPinsAll() throws Exception {
        UserProfileMapper mapper = mock(UserProfileMapper.class);
        when(mapper.selectOne(any())).thenReturn(null);
        ObjectMapper objectMapper = new ObjectMapper();
        AgentProfileServiceImpl service =
                new AgentProfileServiceImpl(mapper, null, objectMapper, null);

        service.savePreferences(1L, Map.of("language", "中文"), null);

        ArgumentCaptor<UserProfile> captor = ArgumentCaptor.forClass(UserProfile.class);
        verify(mapper).insert(captor.capture());
        List<?> pinned = objectMapper.readValue(captor.getValue().getManualKeys(), List.class);
        assertEquals(1, pinned.size());
        assertTrue(pinned.contains("language"));
    }
}
