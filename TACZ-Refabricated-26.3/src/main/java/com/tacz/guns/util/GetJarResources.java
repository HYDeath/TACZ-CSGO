package com.tacz.guns.util;

import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.tacz.guns.GunMod;
import net.fabricmc.loader.api.FabricLoader;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.comparator.LastModifiedFileComparator;
import org.apache.commons.io.filefilter.TrueFileFilter;

import javax.annotation.Nullable;
import java.io.*;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class GetJarResources {
    /**
     * 打包时间会影响压缩包的哈希值，故直接指定时间
     * <p>
     * 此时间为 TaCZ 第一笔提交时间
     */
    private static final Instant BACKUP_TIME = Instant.parse("2024-02-26T12:28:08.000Z");
    private static final Path BACKUP_PATH = Paths.get("config", GunMod.MOD_ID, "backup");
    private static final SimpleDateFormat BACKUP_DATE_FORMAT = new SimpleDateFormat("yyyyMMdd-HHmmss");
    private static final int MAX_BACKUP_COUNT = 10;
    private static final String EXPORT_STATE_FILE_NAME = ".export-state.json";
    private static final int EXPORT_STATE_VERSION = 1;
    private static final Gson EXPORT_STATE_GSON = new GsonBuilder().setPrettyPrinting().create();
    /** 同一个 jar 的中央目录只读一次，12 个枪包共用。 */
    private static final Map<String, List<JarEntryStamp>> JAR_ENTRY_CACHE = new HashMap<>();
    private static boolean loggedExportSkip;

    private GetJarResources() {
    }

    /**
     * 复制本模组的文件到指定文件夹。将强行覆盖原文件。
     *
     * @param srcPath jar 中的源文件地址
     * @param root    想要复制到的根目录
     * @param path    复制后的路径
     */
    public static void copyModFile(String srcPath, Path root, String path) {
        URL url = GunMod.class.getResource(srcPath);
        try {
            if (url != null) {
                FileUtils.copyURLToFile(url, root.resolve(path).toFile());
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /**
     * 复制本模组的文件夹到指定文件夹。将强行覆盖原文件夹。
     *
     * @param srcPath jar 中的源文件地址
     * @param root    想要复制到的根目录
     * @param path    复制后的路径
     */
    public static void copyModDirectory(Class<?> resourceClass, String srcPath, Path root, String path) {
        URL url = resourceClass.getResource(srcPath);
        try {
            if (url != null) {
                exportFolderIfChanged(resourceClass, srcPath, url, root, path);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /**
     * 复制本模组的文件夹到指定文件夹。将强行覆盖原文件夹。
     *
     * @param srcPath jar 中的源文件地址
     * @param root    想要复制到的根目录
     * @param path    复制后的路径
     */
    public static void copyModDirectory(String srcPath, Path root, String path) {
        copyModDirectory(GunMod.class, srcPath, root, path);
    }

    @Nullable
    public static InputStream readModFile(String filePath) {
        URL url = GunMod.class.getResource(filePath);
        try {
            if (url != null) {
                return url.openStream();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        return null;
    }

    private static void exportFolderIfChanged(Class<?> resourceClass, String srcPath, URL sourceUrl, Path root, String path) throws IOException {
        String stateKey = getExportStateKey(resourceClass, srcPath, path);
        ExportStateFile stateFile = readExportState(root);
        Path targetPath = root.resolve(path);
        String previousFingerprint = stateFile.entries.get(stateKey);
        String jarToken = currentJarToken(sourceUrl);
        String jarTokenKey = stateKey + "|jar";
        boolean folderReady = Files.isDirectory(targetPath) && previousFingerprint != null;

        // 同一个 jar 已经解压过：只比文件大小和修改时间，不开 zip、不写枪包。
        if (folderReady && jarToken != null && jarToken.equals(stateFile.entries.get(jarTokenKey))) {
            logExportSkip(targetPath);
            return;
        }

        String sourceFingerprint = calculateSourceFingerprint(sourceUrl);
        if (folderReady && sourceFingerprint.equals(previousFingerprint)) {
            if (jarToken != null) {
                stateFile.version = EXPORT_STATE_VERSION;
                stateFile.entries.put(jarTokenKey, jarToken);
                writeExportState(root, stateFile);
            }
            logExportSkip(targetPath);
            return;
        }

        long startMs = System.currentTimeMillis();
        GunMod.LOGGER.info("Exporting resource pack {} to {} (this may take a while on first launch)...", srcPath, targetPath);
        copyFolder(sourceUrl, targetPath);
        GunMod.LOGGER.info("Finished exporting {} in {} ms", srcPath, System.currentTimeMillis() - startMs);
        stateFile.version = EXPORT_STATE_VERSION;
        stateFile.entries.put(stateKey, sourceFingerprint);
        if (jarToken != null) {
            stateFile.entries.put(jarTokenKey, jarToken);
        }
        writeExportState(root, stateFile);
    }

    private static void logExportSkip(Path targetPath) {
        if (loggedExportSkip) {
            return;
        }
        loggedExportSkip = true;
        GunMod.LOGGER.info("Gun packs already exported, skip extract: {}", targetPath.getParent());
    }

    private static String getExportStateKey(Class<?> resourceClass, String srcPath, String path) {
        return resourceClass.getName() + "|" + srcPath + "|" + path;
    }

    /**
     * 不打开 zip。jar 没换过就用这个判断，避免每次启动都读中央目录。
     */
    @Nullable
    private static String currentJarToken(URL sourceUrl) {
        if (!"jar".equals(sourceUrl.getProtocol())) {
            return null;
        }
        try {
            Path jarPath = jarPathFromUrl(sourceUrl);
            if (!Files.isRegularFile(jarPath)) {
                return null;
            }
            BasicFileAttributes attributes = Files.readAttributes(jarPath, BasicFileAttributes.class);
            return jarPath.toAbsolutePath().normalize() + "|" + attributes.size() + "|" + attributes.lastModifiedTime().toMillis();
        } catch (Exception exception) {
            GunMod.LOGGER.debug("Unable to read jar identity for {}", sourceUrl, exception);
            return null;
        }
    }

    private static Path jarPathFromUrl(URL sourceUrl) throws IOException {
        String external = sourceUrl.toExternalForm();
        int separator = external.indexOf("!/");
        if (!external.startsWith("jar:") || separator < 0) {
            throw new IOException("Jar url missing entry: " + sourceUrl);
        }
        try {
            return Paths.get(URI.create(external.substring("jar:".length(), separator)));
        } catch (Exception exception) {
            throw new IOException("Failed to resolve jar path " + sourceUrl, exception);
        }
    }

    private static String entryNameFromJarUrl(URL sourceUrl) {
        String external = sourceUrl.toExternalForm();
        int separator = external.indexOf("!/");
        if (separator < 0) {
            return "";
        }
        String entry = external.substring(separator + 2);
        try {
            entry = URLDecoder.decode(entry, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {
            // 条目名本身没有百分号转义时保持原样
        }
        return normalizeDirectoryEntryName(entry);
    }

    private static ExportStateFile readExportState(Path root) {
        Path statePath = root.resolve(EXPORT_STATE_FILE_NAME);
        if (!Files.isRegularFile(statePath)) {
            return new ExportStateFile();
        }
        try (Reader reader = Files.newBufferedReader(statePath, StandardCharsets.UTF_8)) {
            ExportStateFile state = EXPORT_STATE_GSON.fromJson(reader, ExportStateFile.class);
            if (state == null || state.version != EXPORT_STATE_VERSION || state.entries == null) {
                return new ExportStateFile();
            }
            return state;
        } catch (Exception exception) {
            GunMod.LOGGER.warn("Failed to read export state from {}, forcing full export", statePath, exception);
            return new ExportStateFile();
        }
    }

    private static void writeExportState(Path root, ExportStateFile stateFile) throws IOException {
        Files.createDirectories(root);
        Path statePath = root.resolve(EXPORT_STATE_FILE_NAME);
        try (Writer writer = Files.newBufferedWriter(statePath, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            EXPORT_STATE_GSON.toJson(stateFile, writer);
        }
    }

    private static String calculateSourceFingerprint(URL sourceUrl) throws IOException {
        List<String> lines = new ArrayList<>("jar".equals(sourceUrl.getProtocol())
                ? collectJarFingerprintLines(sourceUrl)
                : collectPathFingerprintLines(resolveSourcePath(sourceUrl)));
        Collections.sort(lines);
        return Md5Utils.md5Hex(String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> collectPathFingerprintLines(Path sourceRoot) throws IOException {
        List<String> lines = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(sourceRoot, Integer.MAX_VALUE)) {
            stream.filter(Files::isRegularFile).forEach(path -> {
                try {
                    BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
                    String relativePath = sourceRoot.relativize(path).toString().replace('\\', '/');
                    lines.add(relativePath + "|" + attributes.size() + "|" + attributes.lastModifiedTime().toMillis());
                } catch (IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            });
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }
        return lines;
    }

    private static List<String> collectJarFingerprintLines(URL sourceUrl) throws IOException {
        String rootEntry = entryNameFromJarUrl(sourceUrl);
        List<String> lines = new ArrayList<>();
        for (JarEntryStamp stamp : loadJarEntryStamps(sourceUrl)) {
            if (!stamp.directory() && stamp.name().startsWith(rootEntry)) {
                lines.add(stamp.name() + "|" + stamp.size() + "|" + stamp.crc());
            }
        }
        return lines;
    }

    private static List<JarEntryStamp> loadJarEntryStamps(URL sourceUrl) throws IOException {
        String jarToken = currentJarToken(sourceUrl);
        if (jarToken != null) {
            List<JarEntryStamp> cached = JAR_ENTRY_CACHE.get(jarToken);
            if (cached != null) {
                return cached;
            }
        }
        List<JarEntryStamp> stamps = new ArrayList<>();
        try (JarFile jarFile = new JarFile(jarPathFromUrl(sourceUrl).toFile())) {
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                stamps.add(new JarEntryStamp(entry.getName(), entry.isDirectory(), entry.getSize(), entry.getCrc()));
            }
        }
        if (jarToken != null) {
            JAR_ENTRY_CACHE.put(jarToken, stamps);
        }
        return stamps;
    }

    private static void copyFolder(URL sourceUrl, Path targetPath) throws IOException {
        if (Files.isDirectory(targetPath)) {
            if ("jar".equals(sourceUrl.getProtocol())) {
                incrementalJarSync(sourceUrl, targetPath);
            } else {
                incrementalPathSync(resolveSourcePath(sourceUrl), targetPath);
            }
            return;
        }
        if (Files.isDirectory(targetPath)) {
            deleteFiles(targetPath);
        } else if (Files.exists(targetPath)) {
            Files.delete(targetPath);
        }

        if ("jar".equals(sourceUrl.getProtocol())) {
            copyJarProtocolFolder(sourceUrl, targetPath);
        } else {
            copyPathBackedFolder(resolveSourcePath(sourceUrl), targetPath);
        }
    }

    private static void incrementalPathSync(Path sourceRoot, Path targetPath) throws IOException {
        Map<String, IncrementalCopy.FileStamp> desired = new java.util.LinkedHashMap<>();
        try (Stream<Path> walk = Files.walk(sourceRoot)) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                String relative = sourceRoot.relativize(file).toString().replace('\\', '/');
                var attributes = Files.readAttributes(file, java.nio.file.attribute.BasicFileAttributes.class);
                desired.put(relative, new IncrementalCopy.FileStamp(attributes.size(), attributes.lastModifiedTime().toMillis()));
            }
        }
        Path manifest = targetPath.getParent().resolve("." + targetPath.getFileName() + ".export-manifest.tsv");
        IncrementalCopy.Result result = IncrementalCopy.sync(targetPath, desired,
                relative -> {
                    try {
                        return Files.newInputStream(sourceRoot.resolve(relative));
                    } catch (IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                }, manifest);
        GunMod.LOGGER.info("Incremental export {}: copied {}, skipped {}, deleted {}",
                targetPath.getFileName(), result.copied(), result.skipped(), result.deleted());
    }

    private static void incrementalJarSync(URL sourceUrl, Path targetPath) throws IOException {
        String rootEntry = entryNameFromJarUrl(sourceUrl);
        Map<String, IncrementalCopy.FileStamp> desired = new java.util.LinkedHashMap<>();
        for (JarEntryStamp stamp : loadJarEntryStamps(sourceUrl)) {
            if (stamp.directory() || !stamp.name().startsWith(rootEntry) || stamp.name().length() <= rootEntry.length()) {
                continue;
            }
            desired.put(stamp.name().substring(rootEntry.length()), new IncrementalCopy.FileStamp(stamp.size(), stamp.crc()));
        }
        Path manifest = targetPath.getParent().resolve("." + targetPath.getFileName() + ".export-manifest.tsv");
        long started = TaczPerf.start();
        IncrementalCopy.Result result;
        try (JarFile jarFile = new JarFile(jarPathFromUrl(sourceUrl).toFile())) {
            result = IncrementalCopy.sync(targetPath, desired, relative -> {
                ZipEntry entry = jarFile.getEntry(rootEntry + relative);
                if (entry == null) {
                    return null;
                }
                try {
                    return jarFile.getInputStream(entry);
                } catch (IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            }, manifest);
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }
        TaczPerf.end("incremental-export " + targetPath.getFileName()
                + " copied=" + result.copied() + " skipped=" + result.skipped() + " deleted=" + result.deleted(), started);
        GunMod.LOGGER.info("Incremental export {}: copied {}, skipped {}, deleted {}",
                targetPath.getFileName(), result.copied(), result.skipped(), result.deleted());
    }

    private record JarEntryStamp(String name, boolean directory, long size, long crc) {
    }

    private static void copyPathBackedFolder(Path sourceRoot, Path targetPath) throws IOException {
        Files.createDirectories(targetPath);
        try (Stream<Path> stream = Files.walk(sourceRoot, Integer.MAX_VALUE)) {
            stream.forEach(source -> {
                Path target = targetPath.resolve(sourceRoot.relativize(source).toString());
                try {
                    if (Files.isDirectory(source)) {
                        Files.createDirectories(target);
                    } else {
                        Files.createDirectories(target.getParent());
                        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            });
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }
    }

    private static void copyJarProtocolFolder(URL sourceUrl, Path targetPath) throws IOException {
        String rootEntry = entryNameFromJarUrl(sourceUrl);
        Files.createDirectories(targetPath);
        try (JarFile jarFile = new JarFile(jarPathFromUrl(sourceUrl).toFile())) {
            // 先统计文件数，便于进度日志（避免长时间无输出被当成未响应）
            int totalFiles = 0;
            Enumeration<JarEntry> countEntries = jarFile.entries();
            while (countEntries.hasMoreElements()) {
                JarEntry entry = countEntries.nextElement();
                if (!entry.isDirectory() && entry.getName().startsWith(rootEntry)
                        && entry.getName().length() > rootEntry.length()) {
                    totalFiles++;
                }
            }
            GunMod.LOGGER.info("Unpacking {} files from jar entry {}", totalFiles, rootEntry);

            int copied = 0;
            int nextLogAt = Math.max(1, totalFiles / 10);
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.getName().startsWith(rootEntry)) {
                    continue;
                }
                String relativePath = entry.getName().substring(rootEntry.length());
                if (relativePath.isEmpty()) {
                    continue;
                }
                Path target = targetPath.resolve(relativePath);
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                    continue;
                }
                Files.createDirectories(target.getParent());
                try (InputStream inputStream = jarFile.getInputStream(entry)) {
                    Files.copy(inputStream, target, StandardCopyOption.REPLACE_EXISTING);
                }
                copied++;
                if (copied == totalFiles || copied % nextLogAt == 0) {
                    GunMod.LOGGER.info("Export progress: {}/{} files ({}%)",
                            copied, totalFiles, totalFiles == 0 ? 100 : (copied * 100 / totalFiles));
                }
            }
        }
    }

    private static String normalizeDirectoryEntryName(String entryName) {
        if (entryName == null || entryName.isEmpty()) {
            return "";
        }
        return entryName.endsWith("/") ? entryName : entryName + "/";
    }

    private static Path resolveSourcePath(URL sourceUrl) throws IOException {
        try {
            return Paths.get(sourceUrl.toURI());
        } catch (Exception exception) {
            throw new IOException("Failed to resolve source path " + sourceUrl, exception);
        }
    }

    private static void backupFiles(Path targetPath) throws IOException {
        // 创建子备份文件夹
        String dirName = targetPath.getFileName().toString();
        Path resourcePacksPath = FabricLoader.getInstance().getGameDir().resolve("tacz_backup");
        Path backupPath = resourcePacksPath.resolve(dirName);
        if (!Files.isDirectory(backupPath)) {
            Files.createDirectories(backupPath);
        }

        // 检查备份文件数量，超过十个，删除时间最久的
        // 同时得到所有备份的 md5
        Set<String> cacheMd5 = checkOldBackups(backupPath);

        // 先生成一个临时文件
        File tempFile = File.createTempFile(dirName, ".tmp");
        FileTime fileTime = FileTime.from(BACKUP_TIME);

        // 开始写入文件
        try (ZipOutputStream zs = new ZipOutputStream(new FileOutputStream(tempFile));
             Stream<Path> fileWalks = Files.walk(targetPath)) {
            fileWalks.filter(Files::isRegularFile).forEach(path -> {
                String entryPath = targetPath.relativize(path).toString();
                ZipEntry zipEntry = new ZipEntry(entryPath);
                // 防止哈希值不一致，需要指定固定时间
                zipEntry.setLastModifiedTime(fileTime);
                try {
                    zs.putNextEntry(zipEntry);
                    Files.copy(path, zs);
                    zs.closeEntry();
                } catch (IOException e) {
                    GunMod.LOGGER.info("Error in zip file: {}", e.getMessage());
                }
            });
        }

        // 尝试计算哈希值
        try (FileInputStream inputStream = new FileInputStream(tempFile)) {
            String md5Hex = Md5Utils.md5Hex(inputStream);
            // 检查该备份是否存在
            if (cacheMd5.contains(md5Hex)) {
                // 存在的话，那就删掉备份
                tempFile.deleteOnExit();
            } else {
                // 否则把备份文件复制一份
                String dataName = BACKUP_DATE_FORMAT.format(new Date()).toLowerCase(Locale.ENGLISH);
                Path backupZipFilePath = backupPath.resolve(String.format("backup-%s-%s.zip", dataName, md5Hex));
                FileUtils.copyFile(tempFile, backupZipFilePath.toFile());
            }
        }
    }

    private static Set<String> checkOldBackups(Path backupPath) {
        // 临时缓存文件 md5
        Set<String> allMd5Hex = Sets.newHashSet();
        if (!Files.isDirectory(backupPath)) {
            return allMd5Hex;
        }
        try {
            List<File> delFiles = Lists.newArrayList(FileUtils.listFiles(backupPath.toFile(), TrueFileFilter.TRUE, null));
            delFiles.sort(LastModifiedFileComparator.LASTMODIFIED_REVERSE);
            int count = 1;
            for (File file : delFiles) {
                if (count >= MAX_BACKUP_COUNT) {
                    // 超过十个的进行删除
                    GunMod.LOGGER.info("Deleting old backup gun pack {}", file.getName());
                    FileUtils.deleteQuietly(file);
                } else {
                    // 十个以内的，计算 md5，看看有没有重复
                    try (FileInputStream inputStream = new FileInputStream(file)) {
                        allMd5Hex.add(Md5Utils.md5Hex(inputStream));
                    }
                }
                count++;
            }
        } catch (Exception exception) {
            GunMod.LOGGER.error("Error while checking old backup gun pack : {}", exception.getMessage());
        }
        return allMd5Hex;
    }

    private static void deleteFiles(Path targetPath) throws IOException {
        Files.walkFileTree(targetPath, new SimpleFileVisitor<>() {
            // 先去遍历删除文件
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            // 再去遍历删除目录
            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static final class ExportStateFile {
        private int version = EXPORT_STATE_VERSION;
        private Map<String, String> entries = new HashMap<>();
    }
}
