package com.example.aitools.config;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 本地文件转换服务（FastAPI :1453）的生命周期管理。
 *
 * <ul>
 *   <li>后端启动时：探测端口，未启动则直接拉起 Python 进程；</li>
 *   <li>运行期间：定时健康检查，异常退出/无响应则重启；</li>
 *   <li>后端关闭时：只停止由本进程拉起的转换服务，外部自己启动的不动。</li>
 * </ul>
 *
 * <p>为什么直接起 Python 而不是再调 start-converter.bat：脚本会用 {@code start}
 * 再开一个窗口并立刻退出，Java 拿不到进程句柄，无法停止/重启。直接启动
 * uvicorn 才能做到退出停止。
 */
@Slf4j
@Component
public class ConverterAutoStart {

    private static final int DEFAULT_PORT = 1453;

    @Value("${convert.auto-start:true}")
    private boolean autoStart;

    @Value("${convert.service-url:http://127.0.0.1:1453}")
    private String serviceUrl;

    @Value("${convert.python:}")
    private String configuredPython;

    @Value("${convert.home:}")
    private String configuredHome;

    @Value("${convert.start-script:}")
    private String configuredScript;

    @Value("${convert.startup-grace-ms:12000}")
    private long startupGraceMs;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(800))
            .build();

    /** 只记录由本进程启动的服务；外部手动启动的进程不归我们管。 */
    private Process managedProcess;
    private long lastStartAt;
    private long nextRestartAt;
    private long restartDelayMs = 5_000;
    private int consecutiveFailures;

    @EventListener(ApplicationReadyEvent.class)
    public synchronized void onReady() {
        if (!enabled()) {
            return;
        }
        if (isHealthy()) {
            log.info("[converter] 转换服务已运行：{}", serviceUrl);
            return;
        }
        startManagedProcess("后端启动");
    }

    /**
     * 健康检查：HTTP 能返回响应即视为存活；连接失败/超时/5xx 才会重启。
     * 重启采用 5s→10s→20s→40s→60s 退避，避免 Python 起不来时刷屏。
     */
    @Scheduled(initialDelayString = "${convert.health-initial-delay-ms:15000}",
            fixedDelayString = "${convert.health-check-interval-ms:30000}")
    public synchronized void healthCheck() {
        if (!enabled()) {
            return;
        }
        if (isHealthy()) {
            consecutiveFailures = 0;
            nextRestartAt = 0;
            restartDelayMs = 5_000;
            return;
        }

        long now = System.currentTimeMillis();
        if (managedProcess != null && managedProcess.isAlive()
                && now - lastStartAt < startupGraceMs) {
            // 刚启动，还在加载依赖，先给启动宽限期，不要立刻杀掉重来
            return;
        }

        consecutiveFailures++;
        if (consecutiveFailures == 1 || consecutiveFailures % 5 == 0) {
            log.warn("[converter] 健康检查失败（第 {} 次），准备重启：{}", consecutiveFailures, serviceUrl);
        }
        stopManagedProcess();
        if (now < nextRestartAt) {
            return;
        }
        boolean started = startManagedProcess("健康检查失败");
        nextRestartAt = now + restartDelayMs;
        restartDelayMs = Math.min(restartDelayMs * 2, 60_000);
        if (!started) {
            log.warn("[converter] 本轮重启未成功，{}ms 后重试", restartDelayMs);
        }
    }

    @PreDestroy
    public synchronized void shutdown() {
        stopManagedProcess();
    }

    private boolean enabled() {
        return autoStart && !isTestRun() && isWindows();
    }

    private boolean startManagedProcess(String reason) {
        if (isHealthy()) {
            log.info("[converter] 转换服务已运行，无需启动（{}）", reason);
            return true;
        }
        Path python = resolvePython();
        Path home = resolveHome();
        if (python == null || home == null) {
            Path script = findStartScript();
            if (script == null) {
                log.warn("[converter] 找不到 Python 或启动脚本，转换服务需手动启动");
                return false;
            }
            // 兜底仍可执行脚本，但脚本会脱离 Java 进程，后续无法停止/重启
            try {
                new ProcessBuilder("cmd.exe", "/c", script.toString())
                        .directory(script.getParent().toFile())
                        .redirectErrorStream(true)
                        .start();
                log.warn("[converter] 已用脚本启动转换服务（不受后端生命周期管理）：{}", script);
                return true;
            } catch (IOException e) {
                log.warn("[converter] 启动脚本执行失败：{}", e.getMessage());
                return false;
            }
        }

        URI uri = URI.create(serviceUrl);
        int port = uri.getPort() > 0 ? uri.getPort() : DEFAULT_PORT;
        List<String> cmd = List.of(
                python.toString(), "-m", "uvicorn", "app.main:app",
                "--host", "127.0.0.1", "--port", String.valueOf(port)
        );
        try {
            // pythonw.exe 是 GUI 子系统，不会弹出控制台窗口；日志写临时文件。
            Path logFile = Paths.get(System.getProperty("java.io.tmpdir"), "ai-tools-converter.log");
            Process process = new ProcessBuilder(cmd)
                    .directory(home.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()))
                    .start();
            managedProcess = process;
            lastStartAt = System.currentTimeMillis();
            log.info("[converter] 已启动转换服务 pid={}（{}）：{}", process.pid(), reason, home);
            return true;
        } catch (IOException e) {
            log.warn("[converter] 启动转换服务失败：{}", e.getMessage());
            return false;
        }
    }

    private void stopManagedProcess() {
        Process process = managedProcess;
        managedProcess = null;
        if (process == null || !process.isAlive()) {
            return;
        }
        log.info("[converter] 停止转换服务 pid={}", process.pid());
        // Windows 上 Python 启动器可能再拉起 uvicorn 子进程，只 destroy 父进程会留下端口占用
        process.descendants().forEach(ProcessHandle::destroy);
        process.destroy();
        try {
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
        }
    }

    private boolean isHealthy() {
        try {
            URI uri = URI.create(serviceUrl.endsWith("/") ? serviceUrl : serviceUrl + "/");
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMillis(1500))
                    .GET()
                    .build();
            HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
            return response.statusCode() < 500;
        } catch (Exception e) {
            return false;
        }
    }

    private Path resolvePython() {
        if (configuredPython != null && !configuredPython.isBlank()) {
            Path configured = Paths.get(configuredPython).toAbsolutePath().normalize();
            return Files.isRegularFile(configured) ? configured : null;
        }
        Path scripts = Paths.get(System.getProperty("user.home"),
                ".minimax-agent-cn", "projects", "ufc-venv", "Scripts");
        // 默认优先 pythonw：后台服务不需要控制台窗口，避免每次重启切屏
        Path pyw = scripts.resolve("pythonw.exe");
        if (Files.isRegularFile(pyw)) return pyw;
        Path py = scripts.resolve("python.exe");
        return Files.isRegularFile(py) ? py : null;
    }

    private Path resolveHome() {
        String raw = configuredHome;
        if (raw == null || raw.isBlank()) {
            raw = Paths.get(System.getProperty("user.home"),
                    ".minimax-agent-cn", "projects", "universal-file-converter").toString();
        }
        Path path = Paths.get(raw).toAbsolutePath().normalize();
        return Files.isDirectory(path.resolve("app")) ? path : null;
    }

    private Path findStartScript() {
        if (configuredScript != null && !configuredScript.isBlank()) {
            Path configured = Paths.get(configuredScript.trim()).toAbsolutePath().normalize();
            if (Files.isRegularFile(configured)) return configured;
        }
        Path cwd = Paths.get("").toAbsolutePath().normalize();
        Path base = cwd;
        for (int i = 0; i < 4 && base != null; i++) {
            Path candidate = base.resolve("scripts").resolve("start-converter.bat").normalize();
            if (Files.isRegularFile(candidate)) return candidate;
            base = base.getParent();
        }
        return null;
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    /** surefire 测试进程不拉起外部 Python，避免测试环境产生常驻进程。 */
    private boolean isTestRun() {
        String cp = System.getProperty("java.class.path", "");
        return System.getProperty("surefire.test.class.path") != null
                || cp.contains("surefirebooter")
                || cp.contains("junit-platform-console");
    }
}
