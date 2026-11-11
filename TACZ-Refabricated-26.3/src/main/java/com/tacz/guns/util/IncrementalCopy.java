package com.tacz.guns.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * 按大小和 CRC 把一组文件增量同步到目录。清单里没变的文件不重写，也不先清空目标目录。
 */
public final class IncrementalCopy {
    public record FileStamp(long size, long crc) {
        public String token() {
            return size + "|" + crc;
        }
    }

    public record Result(int copied, int skipped, int deleted) {
    }

    private IncrementalCopy() {
    }

    public static Result sync(Path root, Map<String, FileStamp> desired, Function<String, InputStream> opener,
                              Path manifest) throws IOException {
        Files.createDirectories(root);
        Map<String, String> previous = readManifest(manifest);
        boolean hadManifest = !previous.isEmpty();
        int copied = 0;
        int skipped = 0;
        for (Map.Entry<String, FileStamp> entry : desired.entrySet()) {
            String relative = entry.getKey();
            FileStamp stamp = entry.getValue();
            Path target = root.resolve(relative);
            if (matches(target, stamp, previous.get(relative), hadManifest)) {
                skipped++;
                previous.put(relative, stamp.token());
                continue;
            }
            Files.createDirectories(target.getParent() == null ? root : target.getParent());
            try (InputStream input = opener.apply(relative)) {
                if (input == null) {
                    continue;
                }
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            }
            previous.put(relative, stamp.token());
            copied++;
        }
        int deleted = deleteExtras(root, desired);
        writeManifest(manifest, desired);
        return new Result(copied, skipped, deleted);
    }

    static boolean matches(Path target, FileStamp stamp, String recordedToken, boolean hadManifest) throws IOException {
        if (!Files.isRegularFile(target) || Files.size(target) != stamp.size()) {
            return false;
        }
        if (hadManifest) {
            return stamp.token().equals(recordedToken);
        }
        // 升级前没有清单：大小相同就视为未变，避免整包重写。
        return true;
    }

    private static int deleteExtras(Path root, Map<String, FileStamp> desired) throws IOException {
        int deleted = 0;
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path path : walk.filter(Files::isRegularFile).toList()) {
                String relative = root.relativize(path).toString().replace('\\', '/');
                if (!desired.containsKey(relative)) {
                    Files.deleteIfExists(path);
                    deleted++;
                }
            }
        }
        return deleted;
    }

    static Map<String, String> readManifest(Path manifest) {
        Map<String, String> tokens = new HashMap<>();
        if (manifest == null || !Files.isRegularFile(manifest)) {
            return tokens;
        }
        try {
            for (String line : Files.readAllLines(manifest, StandardCharsets.UTF_8)) {
                int split = line.lastIndexOf('\t');
                if (split <= 0) {
                    continue;
                }
                tokens.put(line.substring(0, split), line.substring(split + 1));
            }
        } catch (IOException ignored) {
            tokens.clear();
        }
        return tokens;
    }

    private static void writeManifest(Path manifest, Map<String, FileStamp> desired) throws IOException {
        if (manifest == null) {
            return;
        }
        Files.createDirectories(manifest.getParent() == null ? Path.of(".") : manifest.getParent());
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<String, FileStamp> entry : desired.entrySet()) {
            builder.append(entry.getKey()).append('\t').append(entry.getValue().token()).append('\n');
        }
        Files.writeString(manifest, builder.toString(), StandardCharsets.UTF_8);
    }
}
