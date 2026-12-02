package com.example.aitools.config;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.aitools.entity.AiModel;
import com.example.aitools.mapper.AiModelMapper;
import com.example.aitools.utils.AesKeyUtils;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 系统模型 Key 迁移回归：有明文必须写入密文并清空明文列。
 */
class SystemModelKeyMigrationTest {

    @BeforeAll
    static void initCrypto() throws Exception {
        // AesKeyUtils 是 @Value + @PostConstruct，单测里手动注入 32 字节 Base64 key
        AesKeyUtils utils = new AesKeyUtils();
        Field field = AesKeyUtils.class.getDeclaredField("base64Key");
        field.setAccessible(true);
        field.set(utils, Base64.getEncoder().encodeToString(new byte[32]));
        utils.init();
        // LambdaUpdateWrapper 依赖实体的 TableInfo lambda 缓存，单测需手动注册
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), AiModel.class);
    }

    @Test
    @DisplayName("明文 Key → 写密文、回填前缀、清空 api_key")
    @SuppressWarnings("unchecked")
    void migratesPlaintextKey() {
        AiModelMapper mapper = mock(AiModelMapper.class);
        AiModel model = new AiModel();
        model.setId(1L);
        model.setModelCode("deepseek-chat");
        model.setApiKey("sk-plain-text");
        when(mapper.selectList(any())).thenReturn(List.of(model));

        new SystemModelKeyMigration(mapper).run(null);

        ArgumentCaptor<LambdaUpdateWrapper<AiModel>> captor =
                ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(mapper).update(isNull(), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertTrue(sqlSet.contains("api_key_encrypted="), sqlSet);
        assertTrue(sqlSet.contains("api_key=#{"), sqlSet);
        // set null 在 wrapper 里也是占位符，值必须真的为 null（否则明文不会被清掉）
        assertTrue(captor.getValue().getParamNameValuePairs().containsValue(null), sqlSet);
    }
}
