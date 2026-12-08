package com.example.aitools.service.convert;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 文件格式转换：转发到本地 Universal Converter 服务（FastAPI，默认 127.0.0.1:1453）。
 * <p>
 * 为什么走外挂服务：65+ 格式的互转（含 PDF↔Word/PPT、图片互转）用 Java 全部自研成本过高，
 * 该服务纯本地运行、文件不出网。
 * <p>
 * 音视频一律不开放（转换服务依赖 FFmpeg，当前环境未安装）。
 */
@Slf4j
@Service
public class FileConvertService {

    /** 转换服务地址（可用配置覆盖，便于换机器） */
    @Value("${convert.service-url:http://127.0.0.1:1453}")
    private String serviceUrl;

    /**
     * 转换服务调用客户端：连接 5s、读 120s。
     * <p>
     * <b>为什么必须显式设超时</b>：RestTemplate 默认超时为 0（无限）。转换服务挂起或半开连接时，
     * 每个请求会永久占住 Tomcat 工作线程，累积后整个站点不可用（所有工具一起挂）。
     * 读超时按「大文件转换」留足余量，但必须有上限。
     */
    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int READ_TIMEOUT_MS = 120_000;

    private final RestTemplate rest = buildRestTemplate();

    private static RestTemplate buildRestTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT_MS);
        factory.setReadTimeout(READ_TIMEOUT_MS);
        return new RestTemplate(factory);
    }

    /** 各组支持的源扩展名 → 可转目标 */
    private static final Map<String, List<String>> TARGETS = new LinkedHashMap<>();
    static {
        // 只保留高频格式：图片（jpg/png/webp）、PDF、Word、PPT、表格
        TARGETS.put("image", List.of("jpg", "png", "webp"));
        TARGETS.put("pdf", List.of("png", "jpg", "docx", "txt"));
        TARGETS.put("docx", List.of("pdf", "txt"));
        TARGETS.put("pptx", List.of("pdf", "png"));
        TARGETS.put("data", List.of("csv", "xlsx"));
    }

    /** 按源扩展名判断所属类别（不在表里的不支持） */
    public static String categoryOf(String ext) {
        String e = ext == null ? "" : ext.toLowerCase().replaceFirst("^\\.", "");
        if (List.of("jpg", "jpeg", "png", "webp").contains(e)) return "image";
        if ("pdf".equals(e)) return "pdf";
        if ("docx".equals(e)) return "docx";
        if ("pptx".equals(e)) return "pptx";
        if (List.of("csv", "xlsx").contains(e)) return "data";
        return null;
    }

    /** 可转目标（已排除音视频；同时剔除与源相同的格式，避免「自己转自己」） */
    public List<String> targetsFor(String ext) {
        String c = categoryOf(ext);
        if (c == null) {
            return List.of();
        }
        String e = ext == null ? "" : ext.toLowerCase().replaceFirst("^\\.", "");
        if ("jpg".equals(e)) {
            e = "jpg";
        }
        String self = e;
        List<String> out = new java.util.ArrayList<>();
        for (String t : TARGETS.getOrDefault(c, List.of())) {
            // jpeg 与 jpg 视为同一格式
            boolean same = t.equals(self)
                    || ("jpeg".equals(self) && "jpg".equals(t))
                    || ("jpg".equals(self) && "jpeg".equals(t));
            if (!same) {
                out.add(t);
            }
        }
        return out;
    }

    /**
     * 上传到转换服务，返回其内部文件名（作为 token 使用）。
     */
    /** 直接用字节上传（智能体拿不到 MultipartFile，只有附件字节） */
    public String uploadBytes(byte[] bytes, String filename) {
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", new ByteArrayResource(bytes) {
                @Override
                public String getFilename() {
                    return filename == null || filename.isBlank() ? "upload.bin" : filename;
                }
            });
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.MULTIPART_FORM_DATA);
            ResponseEntity<Map> resp = rest.postForEntity(serviceUrl + "/api/upload",
                    new HttpEntity<>(body, headers), Map.class);
            Object name = resp.getBody() == null ? null : resp.getBody().get("filename");
            if (name == null) {
                throw new IllegalStateException("转换服务未返回文件名");
            }
            return String.valueOf(name);
        } catch (Exception e) {
            throw new IllegalStateException("转换服务不可用：" + e.getMessage(), e);
        }
    }

    public String upload(MultipartFile file) {
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", new ByteArrayResource(file.getBytes()) {
                @Override
                public String getFilename() {
                    return file.getOriginalFilename() == null ? "upload.bin" : file.getOriginalFilename();
                }
            });
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.MULTIPART_FORM_DATA);
            ResponseEntity<Map> resp = rest.postForEntity(serviceUrl + "/api/upload",
                    new HttpEntity<>(body, headers), Map.class);
            Object name = resp.getBody() == null ? null : resp.getBody().get("filename");
            if (name == null) {
                throw new IllegalStateException("转换服务未返回文件名");
            }
            return String.valueOf(name);
        } catch (Exception e) {
            throw new IllegalStateException("转换服务不可用：" + e.getMessage(), e);
        }
    }

    /**
     * 执行转换并取回结果字节。
     *
     * @return {fileName, bytes}
     */
    public Converted convert(String token, String targetFormat) {
        try {
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("file_path", token);
            req.put("target_format", targetFormat.toLowerCase());
            req.put("quality", "high");
            ResponseEntity<Map> resp = rest.postForEntity(serviceUrl + "/api/convert", req, Map.class);
            Map<?, ?> body = resp.getBody();
            if (body == null || !Boolean.TRUE.equals(body.get("success"))) {
                String err = body == null ? "未知错误" : String.valueOf(body.get("error"));
                throw new IllegalStateException(err);
            }
            String filename = String.valueOf(body.get("filename"));
            // 转换服务用 UUID token 落盘；display_name 才是用户原始文件名
            String displayName = body.get("display_name") == null
                    ? filename : String.valueOf(body.get("display_name"));
            ResponseEntity<byte[]> file = rest.getForEntity(serviceUrl + "/api/download/" + filename, byte[].class);
            if (file.getBody() == null || file.getBody().length == 0) {
                throw new IllegalStateException("转换结果为空");
            }
            return new Converted(displayName, file.getBody());
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("转换失败：" + e.getMessage(), e);
        }
    }

    /** 转换结果 */
    public static class Converted {
        private final String fileName;
        private final byte[] bytes;

        public Converted(String fileName, byte[] bytes) {
            this.fileName = fileName;
            this.bytes = bytes;
        }

        public String getFileName() {
            return fileName;
        }

        public byte[] getBytes() {
            return bytes;
        }
    }
}
