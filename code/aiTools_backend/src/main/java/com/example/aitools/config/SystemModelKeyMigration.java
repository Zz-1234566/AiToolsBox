package com.example.aitools.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.aitools.entity.AiModel;
import com.example.aitools.mapper.AiModelMapper;
import com.example.aitools.utils.AesKeyUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 系统模型 Key 一次性加密迁移（默认关闭）。
 * <p>
 * 背景：{@code sys_ai_model.api_key} 历史上存明文；新代码优先读取
 * {@code api_key_encrypted}，但存量行不会自动改写。本 Runner 在开启开关时执行：
 * <ul>
 *   <li>有明文、无密文 → AES-256-GCM 加密写入 {@code api_key_encrypted}，回填前缀并清空明文；</li>
 *   <li>已有密文且与明文一致 → 只清空明文；</li>
 *   <li>密文与明文不一致 → 跳过并告警（不猜测哪份正确，避免覆盖）。</li>
 * </ul>
 * <p>
 * 用法：启动时设置 {@code MIGRATE_SYSTEM_MODEL_KEYS=true}（或
 * {@code --aitools.crypto.migrate-system-keys=true}），确认日志
 * {@code [key-migration] 完成} 后移除开关。重复执行天然幂等。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "aitools.crypto.migrate-system-keys", havingValue = "true")
public class SystemModelKeyMigration implements ApplicationRunner {

    private final AiModelMapper aiModelMapper;

    @Override
    public void run(ApplicationArguments args) {
        List<AiModel> rows;
        try {
            rows = aiModelMapper.selectList(new LambdaQueryWrapper<AiModel>()
                    .isNotNull(AiModel::getApiKey)
                    .ne(AiModel::getApiKey, ""));
        } catch (Exception e) {
            log.error("[key-migration] 查询待迁移模型失败，已跳过（不影响启动）", e);
            return;
        }

        int migrated = 0;
        int skipped = 0;
        int failed = 0;
        for (AiModel model : rows) {
            if (model.getApiKey() == null || model.getApiKey().isBlank()) {
                continue;
            }
            try {
                String plain = model.getApiKey().trim();
                if (model.getApiKeyEncrypted() != null && model.getApiKeyEncrypted().length > 0) {
                    String existing = AesKeyUtils.decrypt(model.getApiKeyEncrypted());
                    if (!plain.equals(existing)) {
                        log.warn("[key-migration] 模型 {} 明文与密文不一致，跳过（请人工确认）",
                                model.getModelCode());
                        skipped++;
                        continue;
                    }
                    clearPlaintext(model.getId());
                } else {
                    updateEncrypted(model.getId(), plain);
                }
                migrated++;
            } catch (Exception e) {
                failed++;
                log.error("[key-migration] 模型 {} 迁移失败（保持原样）", model.getModelCode(), e);
            }
        }
        log.info("[key-migration] 完成 migrated={} skipped={} failed={}", migrated, skipped, failed);
    }

    private void updateEncrypted(Long id, String plain) {
        LambdaUpdateWrapper<AiModel> update = new LambdaUpdateWrapper<>();
        update.eq(AiModel::getId, id)
                .set(AiModel::getApiKeyEncrypted, AesKeyUtils.encrypt(plain))
                .set(AiModel::getApiKeyPrefix, AesKeyUtils.maskPrefix(plain))
                // 必须显式 set null：updateById 默认忽略 null 字段，清不掉明文
                .set(AiModel::getApiKey, null);
        aiModelMapper.update(null, update);
    }

    private void clearPlaintext(Long id) {
        LambdaUpdateWrapper<AiModel> update = new LambdaUpdateWrapper<>();
        update.eq(AiModel::getId, id).set(AiModel::getApiKey, null);
        aiModelMapper.update(null, update);
    }
}
