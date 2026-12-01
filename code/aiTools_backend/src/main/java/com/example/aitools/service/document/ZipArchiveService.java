package com.example.aitools.service.document;

import com.example.aitools.common.Constants;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.common.ResultCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * ZIP 压缩包解压与清单生成。
 *
 * <p><b>设计取向（参考 ChatGPT / 沙箱类 Agent 的做法）</b>：
 * 压缩包先当「容器」而不是「文档」——先给模型一份目录清单（路径 / 类型 / 体量 / 首段摘要），
 * 由模型决定读哪几个条目，再用 {@link #readEntry} 精确取正文。
 * 好处是：不会把整包内容一次性塞进上下文（模型输入上限 2 万字），也不会像「全量解析」那样
 * 一个 30MB 的包直接爆掉。
 *
 * <p><b>安全边界全部收在这里，不交给模型判断</b>：
 * <ul>
 *   <li>条目数 / 解压后总大小 / 单条目大小三重上限（防 zip bomb）</li>
 *   <li>路径穿越（{@code ../}、绝对路径、盘符）直接跳过并标记</li>
 *   <li>嵌套 zip 不再解（标记跳过），避免递归炸弹</li>
 *   <li>加密包直接报错，不做密码输入（非交互场景容易挂死）</li>
 * </ul>
 *
 * <p>解压结果按内容 sha256 缓存在临时目录：同一份附件多次调用（先 list 再 read）不会重复解压。
 */
@Slf4j
@Component
public class ZipArchiveService {

    /** 条目数上限（防 zip bomb） */
    private static final int MAX_ENTRIES = 200;
    /** 解压后总大小上限 100MB */
    private static final long MAX_TOTAL_BYTES = 100L * 1024 * 1024;
    /** 单条目大小上限（沿用批量上传上限 20MB） */
    private static final long MAX_ENTRY_BYTES = Constants.BATCH_SINGLE_FILE_MAX_SIZE;
    /** 清单里每个条目的摘要字数 */
    private static final int SUMMARY_CHARS = 80;
    /** 单条目正文上限（字符），超过截断并标注 */
    private static final int MAX_ENTRY_TEXT = 6000;

    /** 需要走文本解析的扩展名（其余标记为「跳过」） */
    private static final Set<String> PARSEABLE = Set.of(
            "txt", "md", "markdown", "csv", "json", "log", "xml", "html", "htm",
            "docx", "pdf", "xlsx", "xls", "pptx");

    /** 纯文本类扩展名（直接按编码读，不走 POI/PDFBox） */
    private static final Set<String> PLAIN_TEXT = Set.of(
            "txt", "md", "markdown", "csv", "json", "log", "xml", "html", "htm");

    /**
     * 打开压缩包：解压到临时目录并返回条目清单。
     * 同一份内容（sha256 相同）只解压一次。
     */
    public Archive open(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ResultCode.DOC_EMPTY.getCode(), "请选择要解析的压缩包");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BusinessException(ResultCode.DOC_PARSE_FAILED.getCode(), "压缩包读取失败");
        }
        File dir = cacheDir(bytes);
        File meta = new File(dir, ".manifest.txt");
        if (meta.isFile()) {
            return Archive.fromDisk(dir, meta);
        }
        return extractInto(bytes, dir, meta);
    }

    /** 解压到指定目录，并写出 manifest 便于下次直接复用 */
    private Archive extractInto(byte[] bytes, File dir, File metaFile) {
        List<Entry> entries = new ArrayList<>();
        long total = 0;
        int index = 0;
        try (ZipInputStream zis = new ZipInputStream(new java.io.ByteArrayInputStream(bytes))) {
            ZipEntry ze;
            while ((ze = zis.getNextEntry()) != null) {
                String rawName = ze.getName();
                if (ze.isDirectory()) {
                    continue;
                }
                if (entries.size() >= MAX_ENTRIES) {
                    // 把剩下的条目数点清（只计数不读内容），模型才知道「总共有多少、少解析了多少」
                    int rest = 0;
                    ZipEntry e2;
                    while ((e2 = zis.getNextEntry()) != null) {
                        if (!e2.isDirectory()) {
                            rest++;
                        }
                    }
                    entries.add(Entry.skipped(0, "…", "本包共 " + (MAX_ENTRIES + rest) + " 个条目，"
                            + "超过条目上限 " + MAX_ENTRIES + "，其余 " + rest + " 个未解析"));
                    break;
                }
                String safePath = safePath(rawName);
                if (safePath == null) {
                    entries.add(Entry.skipped(++index, rawName, "路径不合法（含 .. 或绝对路径），已跳过"));
                    continue;
                }
                String ext = ext(safePath);
                if ("zip".equals(ext) || "rar".equals(ext) || "7z".equals(ext)) {
                    entries.add(Entry.skipped(++index, safePath, "嵌套压缩包，不解压"));
                    continue;
                }
                if (ze.getSize() > MAX_ENTRY_BYTES) {
                    entries.add(Entry.skipped(++index, safePath,
                            "单条目超过 " + (MAX_ENTRY_BYTES / 1024 / 1024) + "MB，已跳过"));
                    continue;
                }
                byte[] data = readCapped(zis, MAX_ENTRY_BYTES);
                total += data.length;
                if (total > MAX_TOTAL_BYTES) {
                    throw new BusinessException(ResultCode.DOC_PARSE_FAILED.getCode(),
                            "解压后总大小超过 " + (MAX_TOTAL_BYTES / 1024 / 1024) + "MB，已中止");
                }
                File out = new File(dir, "e" + (index + 1) + (ext.isEmpty() ? "" : "." + ext));
                Files.write(out.toPath(), data);
                index++;
                boolean parseable = PARSEABLE.contains(ext);
                entries.add(new Entry(index, safePath, ext, data.length, parseable,
                        parseable ? null : "类型不支持按需读取（" + (ext.isEmpty() ? "无扩展名" : ext) + "）",
                        out.getName(), null));
            }
        } catch (BusinessException e) {
            throw e;
        } catch (java.util.zip.ZipException e) {
            throw new BusinessException(ResultCode.DOC_PARSE_FAILED.getCode(),
                    "压缩包损坏或已加密（不支持加密压缩包）");
        } catch (IOException e) {
            log.warn("[zip] 解压失败", e);
            throw new BusinessException(ResultCode.DOC_PARSE_FAILED.getCode(), "压缩包解压失败");
        }
        Archive archive = new Archive(entries, bytes.length);
        // 必须记住解压目录：zip-read 直接跟在新解压之后时要靠它定位条目文件
        archive.dir = dir;
        writeManifest(metaFile, archive);
        return archive;
    }

    /** 读条目内容，带上限（防止声明大小造假的 zip bomb） */
    private byte[] readCapped(InputStream in, long cap) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        long read = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            read += n;
            if (read > cap) {
                throw new IOException("条目实际大小超过上限");
            }
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    /** 生成给模型看的清单文本 */
    public String manifest(Archive archive, String fileName) {
        StringBuilder sb = new StringBuilder();
        long readable = archive.entries.stream().filter(e -> e.readable).count();
        sb.append("archive: ").append(fileName == null ? "压缩包" : fileName)
          .append("  ").append(archive.entries.size()).append(" 个条目")
          .append(" / ").append(human(archive.zipBytes)).append(" / 可读 ").append(readable).append(" 个\n");
        int shown = 0;
        for (Entry e : archive.entries) {
            if (++shown > 60) {
                shown--;
                sb.append("… 其余 ").append(archive.entries.size() - shown)
                  .append(" 条未列出（可用序号直接读取，序号按上传顺序递增）\n");
                // 未列出的条目里如果有「被跳过」的原因（尤其是超条目上限），也要让模型知道
                for (Entry rest : archive.entries.subList(shown, archive.entries.size())) {
                    if (rest.note != null && !rest.note.isBlank()) {
                        sb.append("  跳过 ").append(rest.index).append(" ").append(rest.path)
                          .append("：").append(rest.note).append('\n');
                    }
                }
                break;
            }
            sb.append(e.index).append("  ").append(e.path)
              .append("  ").append(e.ext.isEmpty() ? "-" : e.ext)
              .append("  ").append(human(e.size));
            if (e.readable) {
                sb.append("  ").append(e.summary == null ? "" : "\"" + e.summary + "\"");
            } else {
                sb.append("  跳过   ").append(e.note);
            }
            sb.append('\n');
        }
        sb.append("\n读取方式：zip-read(entries=[序号...])，一次最多 5 个；");
        sb.append("先看清单再决定读哪几个，不需要读完整包。");
        return sb.toString();
    }

    /** 读取指定条目正文；refs 支持「序号」或「路径」 */
    public String readEntries(Archive archive, List<String> refs, DocumentParser parser) {
        if (refs == null || refs.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "请指定要读取的条目（序号或路径）");
        }
        if (refs.size() > 5) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "一次最多读取 5 个条目");
        }
        StringBuilder sb = new StringBuilder();
        Set<String> read = new HashSet<>();
        for (String ref : refs) {
            Entry e = archive.find(ref);
            if (e == null) {
                sb.append("未找到条目：").append(ref).append('\n');
                continue;
            }
            if (!e.readable) {
                sb.append("跳过 ").append(e.path).append("：").append(e.note).append('\n');
                continue;
            }
            read.add(e.path);
            sb.append("=== ").append(e.index).append(" ").append(e.path).append(" ===\n");
            String text = entryText(archive, e, parser);
            if (text == null || text.isBlank()) {
                sb.append("（没有可读文本）\n");
            } else if (text.length() > MAX_ENTRY_TEXT) {
                sb.append(text, 0, MAX_ENTRY_TEXT).append("\n…（已截断，原长约 ")
                  .append(text.length()).append(" 字）\n");
            } else {
                sb.append(text).append('\n');
            }
            sb.append('\n');
        }
        long remain = archive.entries.stream().filter(e -> e.readable && !read.contains(e.path)).count();
        sb.append("已读 ").append(read.size()).append(" / ")
          .append(archive.entries.stream().filter(e -> e.readable).count())
          .append("，还有 ").append(remain).append(" 个可读条目未读。");
        return sb.toString();
    }

    /** 单个条目 → 文本（文本类直读，docx/pdf 交给 DocumentParser） */
    private String entryText(Archive archive, Entry e, DocumentParser parser) {
        try {
            File f = new File(archive.dir, e.fileName);
            if (!f.isFile()) {
                return null;
            }
            if (PLAIN_TEXT.contains(e.ext)) {
                byte[] data = Files.readAllBytes(f.toPath());
                String s = new String(data, StandardCharsets.UTF_8);
                if (s.indexOf('\uFFFD') >= 0) {
                    s = new String(data, java.nio.charset.Charset.forName("GBK"));
                }
                return s;
            }
            return parser.parse(new ByteMultipartFile(e.path, Files.readAllBytes(f.toPath())));
        } catch (Exception ex) {
            log.warn("[zip] 条目解析失败 {}", e.path, ex);
            return "（解析失败：" + ex.getMessage() + "）";
        }
    }

    /** 清单里给模型看的摘要（取正文前 N 字，压平空白） */
    public void fillSummaries(Archive archive, DocumentParser parser) {
        for (Entry e : archive.entries) {
            if (!e.readable || e.summary != null) {
                continue;
            }
            String text = entryText(archive, e, parser);
            if (text == null) {
                continue;
            }
            String flat = text.replaceAll("\\s+", " ").trim();
            e.summary = flat.length() > SUMMARY_CHARS ? flat.substring(0, SUMMARY_CHARS) + "…" : flat;
            e.textChars = text.length();
        }
    }

    // ---------- 路径与缓存 ----------

    /** 归一化条目路径；非法（穿越/绝对路径）返回 null */
    static String safePath(String raw) {
        if (raw == null) {
            return null;
        }
        String name = raw.replace('\\', '/').trim();
        if (name.isEmpty() || name.startsWith("/") || name.matches("^[A-Za-z]:.*") || name.contains("..")) {
            return null;
        }
        while (name.startsWith("./")) {
            name = name.substring(2);
        }
        return name;
    }

    static String ext(String path) {
        int dot = path.lastIndexOf('.');
        int slash = path.lastIndexOf('/');
        if (dot < 0 || dot < slash) {
            return "";
        }
        return path.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String human(long bytes) {
        if (bytes >= 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1fMB", bytes / 1024.0 / 1024.0);
        }
        if (bytes >= 1024) {
            return (bytes / 1024) + "KB";
        }
        return bytes + "B";
    }

    private File cacheDir(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                sb.append(String.format("%02x", h[i]));
            }
            Path base = zipBaseDir();
            File dir = base.resolve(sb.toString()).toFile();
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IOException("无法创建解压目录");
            }
            return dir;
        } catch (Exception e) {
            throw new BusinessException(ResultCode.DOC_PARSE_FAILED.getCode(), "压缩包处理失败");
        }
    }

    /** 解压缓存根目录（单实例共享；按内容 hash 分子目录） */
    static Path zipBaseDir() {
        return Path.of(System.getProperty("java.io.tmpdir"), "aitools-zip");
    }

    /** 缓存保留时长（小时），默认 24 */
    @Value("${zip.cache.max-age-hours:24}")
    private long maxAgeHours = 24;

    /**
     * 定期清理过期解压缓存。
     * <p>
     * <b>为什么要清理</b>：解压结果按内容 hash 长期保留，此前没有任何清理任务 ——
     * 临时磁盘只增不减，写满后所有上传/产物落盘都会失败（单包解压上限 100MB，累积很快）。
     */
    @Scheduled(fixedDelayString = "${zip.cache.cleanup-interval-ms:3600000}",
            initialDelayString = "${zip.cache.initial-delay-ms:600000}")
    public void scheduledPurge() {
        purgeStaleCache();
    }

    /** 删除超过保留时长的缓存目录；返回清理数量（包可见便于单测） */
    int purgeStaleCache() {
        Path base = zipBaseDir();
        if (!Files.isDirectory(base)) {
            return 0;
        }
        long cutoff = System.currentTimeMillis() - Math.max(maxAgeHours, 1) * 3_600_000L;
        int removed = 0;
        try (var children = Files.list(base)) {
            for (Path child : children.toList()) {
                try {
                    if (Files.getLastModifiedTime(child).toMillis() < cutoff) {
                        deleteRecursively(child);
                        removed++;
                    }
                } catch (Exception e) {
                    log.warn("[zip] 清理缓存失败 path={}: {}", child, e.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("[zip] 扫描缓存目录失败: {}", e.getMessage());
        }
        if (removed > 0) {
            log.info("[zip] 清理过期解压缓存 {} 个", removed);
        }
        return removed;
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (Files.isDirectory(path)) {
            try (var children = Files.list(path)) {
                for (Path child : children.toList()) {
                    deleteRecursively(child);
                }
            }
        }
        Files.deleteIfExists(path);
    }

    /** manifest 落盘：格式与展示完全一致，读回时直接复用 */
    private void writeManifest(File metaFile, Archive archive) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append(archive.zipBytes).append('\n');
            for (Entry e : archive.entries) {
                sb.append(e.index).append('\t').append(e.path).append('\t').append(e.ext).append('\t')
                  .append(e.size).append('\t').append(e.readable ? 1 : 0).append('\t')
                  .append(e.fileName == null ? "" : e.fileName).append('\t')
                  .append(e.note == null ? "" : e.note).append('\t')
                  .append(e.summary == null ? "" : e.summary).append('\n');
            }
            Files.writeString(metaFile.toPath(), sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("[zip] 清单落盘失败（不影响本次使用）", e);
        }
    }

    // ---------- 数据结构 ----------

    /** 一个压缩包 */
    public static class Archive {
        public final List<Entry> entries;
        public final long zipBytes;
        public File dir;

        Archive(List<Entry> entries, long zipBytes) {
            this.entries = entries;
            this.zipBytes = zipBytes;
        }

        public Entry find(String ref) {
            if (ref == null || ref.isBlank()) {
                return null;
            }
            String r = ref.trim();
            for (Entry e : entries) {
                if (r.equals(String.valueOf(e.index)) || r.equals(e.path)) {
                    return e;
                }
            }
            return null;
        }

        static Archive fromDisk(File dir, File meta) {
            try {
                List<String> lines = Files.readAllLines(meta.toPath(), StandardCharsets.UTF_8);
                long zipBytes = lines.isEmpty() ? 0 : Long.parseLong(lines.get(0).trim());
                List<Entry> list = new ArrayList<>();
                for (int i = 1; i < lines.size(); i++) {
                    String[] p = lines.get(i).split("\t", -1);
                    if (p.length < 8) {
                        continue;
                    }
                    Entry e = new Entry(Integer.parseInt(p[0]), p[1], p[2], Long.parseLong(p[3]),
                            "1".equals(p[4]), p[6].isEmpty() ? null : p[6],
                            p[5].isEmpty() ? null : p[5], p[7].isEmpty() ? null : p[7]);
                    list.add(e);
                }
                Archive a = new Archive(list, zipBytes);
                a.dir = dir;
                return a;
            } catch (Exception e) {
                throw new BusinessException(ResultCode.DOC_PARSE_FAILED.getCode(), "压缩包缓存损坏，请重新上传");
            }
        }
    }

    /** 一个条目 */
    public static class Entry {
        public final int index;
        public final String path;
        public final String ext;
        public final long size;
        public final boolean readable;
        public final String note;
        public final String fileName;
        public String summary;
        public int textChars;

        Entry(int index, String path, String ext, long size, boolean readable,
              String note, String fileName, String summary) {
            this.index = index;
            this.path = path;
            this.ext = ext;
            this.size = size;
            this.readable = readable;
            this.note = note;
            this.fileName = fileName;
            this.summary = summary;
        }

        static Entry skipped(int index, String path, String note) {
            return new Entry(index, path, ZipArchiveService.ext(path), 0, false, note, null, null);
        }
    }

    /** 内存版 MultipartFile：只为把解压出来的条目交给 DocumentParser */
    public static class ByteMultipartFile implements MultipartFile {
        private final String name;
        private final byte[] data;

        public ByteMultipartFile(String name, byte[] data) {
            this.name = name;
            this.data = data;
        }

        @Override public String getName() { return "file"; }
        @Override public String getOriginalFilename() { return name; }
        @Override public String getContentType() { return "application/octet-stream"; }
        @Override public boolean isEmpty() { return data == null || data.length == 0; }
        @Override public long getSize() { return data == null ? 0 : data.length; }
        @Override public byte[] getBytes() { return data == null ? new byte[0] : data; }
        @Override public InputStream getInputStream() { return new java.io.ByteArrayInputStream(getBytes()); }
        @Override public void transferTo(File dest) throws IOException { Files.write(dest.toPath(), getBytes()); }
    }
}
