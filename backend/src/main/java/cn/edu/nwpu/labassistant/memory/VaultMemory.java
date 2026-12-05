package cn.edu.nwpu.labassistant.memory;

import cn.edu.nwpu.labassistant.booking.BookingException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * 实验记录和挖出来的知识分开放。两边都是 Markdown，用 [[笔记名]] 互相指向。
 * 同名知识不另起一篇，而是补在原来那篇下面。
 */
public final class VaultMemory {

    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final Path root;
    private final Clock clock;

    public VaultMemory(String directory, Clock clock) {
        this.root = Path.of(directory == null || directory.isBlank() ? "data/vault" : directory);
        this.clock = clock == null ? Clock.system(SHANGHAI) : clock;
    }

    public synchronized Note saveRecord(String author, String title, String equipment, String body) {
        String safeTitle = safeTitle(title);
        String text = bound(body, 4000, "实验记录");
        String gear = equipment == null ? "" : oneLine(equipment, 40);
        ZonedDateTime now = now();
        String created = now.format(ISO);
        Path dir = folder("记录");
        String stem = now.format(STAMP) + "-" + safeTitle;
        Path target = unique(dir, stem);
        String fileStem = fileStem(target);
        String gearLine = gear.isBlank() ? "" : "设备：" + gear + "\n\n";
        String markdown = front("record", safeTitle, authorName(author), created, created)
                + "# " + safeTitle + "\n\n"
                + gearLine
                + text + "\n\n"
                + "## 挖出的知识\n";
        write(target, markdown);
        return new Note(fileStem, "record", safeTitle, "记录/" + fileStem + ".md");
    }

    public synchronized Note saveKnowledge(String author, String recordId, String title, String sentence) {
        String safeTitle = safeTitle(title);
        String text = bound(sentence, 800, "知识");
        Note record = require(recordId, "记录");
        Path target = folder("知识").resolve(safeTitle + ".md");
        ZonedDateTime now = now();
        String when = now.format(ISO);
        if (!Files.exists(target)) {
            String markdown = front("knowledge", safeTitle, authorName(author), when, when)
                    + "# " + safeTitle + "\n\n"
                    + text + "\n\n"
                    + "## 来自这些记录\n";
            write(target, markdown);
        } else {
            appendParagraph(target, text, when);
        }
        linkFile(target, "来自这些记录", record.id());
        linkFile(file("记录", record.id()), "挖出的知识", safeTitle);
        touchUpdated(target, when);
        return new Note(safeTitle, "knowledge", safeTitle, "知识/" + safeTitle + ".md");
    }

    public synchronized Note link(String recordId, String knowledgeTitle) {
        Note record = require(recordId, "记录");
        String safeTitle = safeTitle(knowledgeTitle);
        Path knowledge = file("知识", safeTitle);
        if (!Files.exists(knowledge)) {
            throw new BookingException("NOTE_NOT_FOUND", "还没有这条知识");
        }
        linkFile(file("记录", record.id()), "挖出的知识", safeTitle);
        linkFile(knowledge, "来自这些记录", record.id());
        return new Note(safeTitle, "knowledge", safeTitle, "知识/" + safeTitle + ".md");
    }

    public synchronized List<Hit> clues(String recordId) {
        Note record = require(recordId, "记录");
        String text = read(file("记录", record.id()));
        List<Hit> hits = new ArrayList<>();
        for (Path path : list("知识")) {
            String title = fileStem(path);
            if (title.length() < 2 || !text.contains(title) || text.contains("[[" + title + "]]")) {
                continue;
            }
            hits.add(new Hit(title, "knowledge", title, "记录里提到了这篇知识，还没有连上", "知识/" + title + ".md"));
        }
        return hits;
    }

    public synchronized List<Hit> search(String query) {
        String raw = query == null ? "" : query.trim();
        List<String> terms = new ArrayList<>();
        for (String part : raw.split("\\s+")) {
            if (!part.isBlank()) {
                terms.add(part.toLowerCase(Locale.ROOT));
            }
        }
        List<Hit> hits = new ArrayList<>();
        for (String kind : List.of("记录", "知识")) {
            String kindCode = "记录".equals(kind) ? "record" : "knowledge";
            for (Path path : list(kind)) {
                String text = read(path);
                String lowered = text.toLowerCase(Locale.ROOT);
                if (!terms.isEmpty() && terms.stream().anyMatch(term -> !lowered.contains(term))) {
                    continue;
                }
                int score = terms.isEmpty() ? 1 : terms.stream().mapToInt(term -> count(lowered, term)).sum();
                hits.add(new Hit(fileStem(path), kindCode, heading(text, fileStem(path)), snippet(text, terms),
                        kind + "/" + path.getFileName()));
                hits.get(hits.size() - 1).score = score;
            }
        }
        hits.sort(Comparator.comparingInt((Hit hit) -> hit.score).reversed().thenComparing(Hit::id, Comparator.reverseOrder()));
        if (hits.size() > 20) {
            return List.copyOf(hits.subList(0, 20));
        }
        return hits;
    }

    private void appendParagraph(Path target, String text, String when) {
        String current = read(target);
        String block = "\n" + when + " 补充：" + oneLine(text, 800) + "\n";
        if (current.contains(block.trim())) {
            return;
        }
        write(target, current.endsWith("\n") ? current + block : current + "\n" + block);
    }

    private void linkFile(Path file, String heading, String targetStem) {
        String line = "- [[" + targetStem + "]]";
        String text = read(file);
        if (text.contains(line)) {
            return;
        }
        String headingLine = "## " + heading;
        if (!text.contains(headingLine)) {
            if (!text.endsWith("\n")) {
                text = text + "\n";
            }
            text = text + "\n" + headingLine + "\n";
        }
        write(file, text.endsWith("\n") ? text + line + "\n" : text + "\n" + line + "\n");
    }

    private void touchUpdated(Path file, String when) {
        String text = read(file);
        String next = text.replaceFirst("(?m)^updated: \".*\"$", "updated: \"" + when + "\"");
        if (!next.equals(text)) {
            write(file, next);
        }
    }

    private Note require(String id, String folder) {
        String stem = safeId(id);
        Path path = file(folder, stem);
        if (!Files.exists(path)) {
            throw new BookingException("NOTE_NOT_FOUND", "找不到这条" + ("记录".equals(folder) ? "记录" : "知识"));
        }
        return new Note(stem, "记录".equals(folder) ? "record" : "knowledge", heading(read(path), stem),
                folder + "/" + stem + ".md");
    }

    private Path unique(Path dir, String stem) {
        Path target = dir.resolve(stem + ".md");
        int suffix = 2;
        while (Files.exists(target)) {
            target = dir.resolve(stem + "-" + suffix + ".md");
            suffix++;
            if (suffix > 50) {
                throw new BookingException("INVALID_ARGUMENT", "同名记录太多，换一个标题");
            }
        }
        return target;
    }

    private Path folder(String name) {
        Path dir = absolute().resolve(name);
        try {
            Files.createDirectories(dir);
        } catch (IOException ex) {
            throw new BookingException("RESULT_STORE_FAILED", "记忆目录建不出来");
        }
        return dir;
    }

    private Path file(String folderName, String stem) {
        Path base = absolute().resolve(folderName);
        Path target = base.resolve(stem + ".md").normalize();
        if (!target.startsWith(base)) {
            throw new BookingException("INVALID_ARGUMENT", "笔记路径不合法");
        }
        return target;
    }

    private List<Path> list(String folderName) {
        Path dir = absolute().resolve(folderName);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<Path> files = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(path -> path.getFileName().toString().endsWith(".md")).forEach(files::add);
        } catch (IOException ex) {
            throw new BookingException("RESULT_STORE_FAILED", "记忆目录读不出来");
        }
        return files;
    }

    private Path absolute() {
        return root.toAbsolutePath().normalize();
    }

    private void write(Path target, String text) {
        try {
            Files.createDirectories(target.getParent());
            Files.writeString(target, text, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new BookingException("RESULT_STORE_FAILED", "笔记没有写进记忆目录");
        }
    }

    private static String read(Path target) {
        try {
            String text = Files.readString(target, StandardCharsets.UTF_8);
            return text.length() > 20000 ? text.substring(0, 20000) : text;
        } catch (IOException ex) {
            throw new BookingException("RESULT_STORE_FAILED", "笔记读不出来");
        }
    }

    private static String front(String kind, String title, String author, String created, String updated) {
        return "---\n"
                + "kind: " + kind + "\n"
                + "title: \"" + title + "\"\n"
                + "author: \"" + author + "\"\n"
                + "created: \"" + created + "\"\n"
                + "updated: \"" + updated + "\"\n"
                + "---\n\n";
    }

    private ZonedDateTime now() {
        return ZonedDateTime.ofInstant(clock.instant(), SHANGHAI);
    }

    private static String safeTitle(String title) {
        String cleaned = oneLine(title, 40).replaceAll("[\\\\/:*?\"<>|#\\[\\]]", "").trim();
        if (cleaned.isBlank() || ".".equals(cleaned) || "..".equals(cleaned)) {
            throw new BookingException("INVALID_ARGUMENT", "标题不能为空");
        }
        return cleaned;
    }

    private static String safeId(String id) {
        if (id == null || id.isBlank() || id.contains("..") || id.contains("/") || id.contains("\\")) {
            throw new BookingException("INVALID_ARGUMENT", "笔记编号不合法");
        }
        String cleaned = id.trim();
        if (!cleaned.matches("[\\p{IsHan}A-Za-z0-9][\\p{IsHan}A-Za-z0-9 _-]{0,80}")) {
            throw new BookingException("INVALID_ARGUMENT", "笔记编号不合法");
        }
        return cleaned;
    }

    private static String authorName(String author) {
        if (author == null || !author.matches("[A-Za-z0-9._-]{1,40}")) {
            return "未知";
        }
        return author;
    }

    private static String bound(String value, int max, String label) {
        if (value == null || value.isBlank()) {
            throw new BookingException("INVALID_ARGUMENT", label + "不能为空");
        }
        String text = value.replace("\r\n", "\n").replace('\r', '\n').trim();
        if (text.length() > max) {
            throw new BookingException("INVALID_ARGUMENT", label + "过长");
        }
        return text;
    }

    private static String oneLine(String value, int max) {
        if (value == null) {
            return "";
        }
        String text = value.replace('\r', ' ').replace('\n', ' ').trim();
        return text.length() > max ? text.substring(0, max).trim() : text;
    }

    private static String fileStem(Path path) {
        String name = path.getFileName().toString();
        return name.endsWith(".md") ? name.substring(0, name.length() - 3) : name;
    }

    private static String heading(String text, String fallback) {
        for (String line : text.split("\n")) {
            if (line.startsWith("# ")) {
                String title = line.substring(2).trim();
                if (!title.isBlank()) {
                    return title;
                }
            }
        }
        return fallback;
    }

    private static String snippet(String text, List<String> terms) {
        String flat = text.replace('\n', ' ').replaceAll("\\s+", " ").trim();
        int at = 0;
        if (!terms.isEmpty()) {
            String lowered = flat.toLowerCase(Locale.ROOT);
            int found = lowered.indexOf(terms.get(0));
            if (found >= 0) {
                at = found;
            }
        }
        int start = Math.max(0, at - 24);
        int end = Math.min(flat.length(), at + 72);
        String cut = flat.substring(start, end).trim();
        if (start > 0) {
            cut = "…" + cut;
        }
        if (end < flat.length()) {
            cut = cut + "…";
        }
        return cut;
    }

    private static int count(String haystack, String needle) {
        int total = 0;
        int from = 0;
        while (from >= 0 && from < haystack.length()) {
            int at = haystack.indexOf(needle, from);
            if (at < 0) {
                break;
            }
            total++;
            from = at + needle.length();
        }
        return total;
    }

    public static final class Note {
        private final String id;
        private final String kind;
        private final String title;
        private final String path;

        public Note(String id, String kind, String title, String path) {
            this.id = id;
            this.kind = kind;
            this.title = title;
            this.path = path;
        }

        public String id() { return id; }
        public String kind() { return kind; }
        public String title() { return title; }
        public String path() { return path; }
        public String getId() { return id; }
        public String getKind() { return kind; }
        public String getTitle() { return title; }
        public String getPath() { return path; }
    }

    public static final class Hit {
        private int score;
        private final String id;
        private final String kind;
        private final String title;
        private final String snippet;
        private final String path;

        public Hit(String id, String kind, String title, String snippet, String path) {
            this.id = id;
            this.kind = kind;
            this.title = title;
            this.snippet = snippet;
            this.path = path;
        }

        public String id() { return id; }
        public String kind() { return kind; }
        public String title() { return title; }
        public String snippet() { return snippet; }
        public String path() { return path; }
        public String getId() { return id; }
        public String getKind() { return kind; }
        public String getTitle() { return title; }
        public String getSnippet() { return snippet; }
        public String getPath() { return path; }
    }
}
