package com.example.aitools.service.ppt;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 用户自己上传的模板：上传的 pptx 被转成 theme JSON 存在这里，
 * 渲染时按 code 取出、写成 theme-&lt;code&gt;.json 交给 python 渲染器。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserThemeStore {

    private final JdbcTemplate jdbc;

    @PostConstruct
    public void init() {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS sys_user_ppt_template (
                  id BIGINT AUTO_INCREMENT PRIMARY KEY,
                  user_id BIGINT NOT NULL,
                  code VARCHAR(32) NOT NULL,
                  name VARCHAR(64) NOT NULL,
                  theme_json MEDIUMTEXT NOT NULL,
                  source_name VARCHAR(128),
                  create_time DATETIME NOT NULL,
                  UNIQUE KEY uk_code (code),
                  KEY idx_user (user_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);
        log.info("[ppt-theme] 用户模板表就绪");
    }

    /** 编号按「已有最大序号 + 1」往后排：用 COUNT 会因删除后回退而撞主键 */
    public String nextCode(Long userId) {
        Integer max = jdbc.queryForObject("""
                SELECT COALESCE(MAX(CAST(SUBSTRING_INDEX(code, '-', -1) AS UNSIGNED)), 0)
                FROM sys_user_ppt_template WHERE user_id = ?
                """, Integer.class, userId);
        int next = (max == null ? 0 : max) + 1;
        while (true) {
            String code = "u" + userId + "-" + next;
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sys_user_ppt_template WHERE code = ?", Integer.class, code);
            if (exists == null || exists == 0) {
                return code;
            }
            next++;
        }
    }

    public void save(Long userId, String code, String name, String themeJson,
                     String sourceName, String templateHtml) {
        jdbc.update("""
                INSERT INTO sys_user_ppt_template
                  (user_id, code, name, theme_json, source_name, template_html, create_time)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, userId, code, name, themeJson, sourceName, templateHtml, LocalDateTime.now());
    }

    /** 模板结构（pptx 拆出来的 HTML），没拆过就是 null */
    public String templateHtml(String code) {
        List<String> rows = jdbc.queryForList(
                "SELECT template_html FROM sys_user_ppt_template WHERE code = ?", String.class, code);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<Map<String, Object>> listByUser(Long userId) {
        return jdbc.queryForList("""
                SELECT code, name, source_name, theme_json, create_time
                FROM sys_user_ppt_template WHERE user_id = ? ORDER BY id DESC
                """, userId);
    }

    /** 渲染时用：按 code 取主题 JSON（不存在返回 null，让渲染器回落到内置主题） */
    public String themeJson(String code) {
        List<String> rows = jdbc.queryForList(
                "SELECT theme_json FROM sys_user_ppt_template WHERE code = ?", String.class, code);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void delete(Long userId, String code) {
        jdbc.update("DELETE FROM sys_user_ppt_template WHERE user_id = ? AND code = ?", userId, code);
    }
}
