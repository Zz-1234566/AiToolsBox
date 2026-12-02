package com.example.aitools.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "file")
public class FileConfig {

    /** 本地文件存储目录（相对或绝对路径） */
    private String uploadDir = "uploads";

    /**
     * 本地存储对外基址（如 http://192.168.1.100:8080）。
     * <p>
     * 用于无请求上下文的链路（历史/工具产物/会话恢复）生成可直接访问的绝对 URL；
     * 留空时仍返回相对路径（H5 同源可用，App 端需配置）。
     */
    private String publicBaseUrl = "";
}
