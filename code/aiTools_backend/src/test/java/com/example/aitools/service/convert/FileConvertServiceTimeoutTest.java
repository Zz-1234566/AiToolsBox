package com.example.aitools.service.convert;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * 转换服务的 HTTP 客户端必须有超时。
 *
 * <p>RestTemplate 默认 connect/read timeout 都是 0（无限）；转换服务挂起或半开连接时，
 * 每次转换都会永久占住 Tomcat 线程，最终把整个站点拖死。
 */
class FileConvertServiceTimeoutTest {

    @Test
    @DisplayName("connect 5s / read 120s，且不是默认的无限超时")
    void restTemplateHasTimeouts() throws Exception {
        FileConvertService service = new FileConvertService();

        Field restField = FileConvertService.class.getDeclaredField("rest");
        restField.setAccessible(true);
        RestTemplate rest = (RestTemplate) restField.get(service);

        assertInstanceOf(SimpleClientHttpRequestFactory.class, rest.getRequestFactory());
        SimpleClientHttpRequestFactory factory =
                (SimpleClientHttpRequestFactory) rest.getRequestFactory();

        assertEquals(5_000, readInt(factory, "connectTimeout"));
        assertEquals(120_000, readInt(factory, "readTimeout"));
    }

    private static int readInt(Object target, String field) throws Exception {
        Field f = SimpleClientHttpRequestFactory.class.getDeclaredField(field);
        f.setAccessible(true);
        return f.getInt(target);
    }
}
