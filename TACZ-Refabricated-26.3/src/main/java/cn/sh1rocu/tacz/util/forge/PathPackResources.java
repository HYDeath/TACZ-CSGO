package cn.sh1rocu.tacz.util.forge;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.AbstractPackMetadataResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.util.FileUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Defines a resource pack from an arbitrary Path.
 * 26.1.2: AbstractPackResources 构造改为 PackLocationInfo。
 */
public class PathPackResources extends AbstractPackMetadataResources implements net.minecraft.server.packs.PackResources {
    private static final Logger LOGGER = LogUtils.getLogger();
    private final Path source;

    public PathPackResources(String packId, boolean isBuiltin, final Path source) {
        super(new PackLocationInfo(packId, Component.literal(packId), isBuiltin ? PackSource.BUILT_IN : PackSource.DEFAULT, Optional.empty()));
        this.source = source;
    }

    public Path getSource() {
        return this.source;
    }

    protected Path resolve(String... paths) {
        Path path = getSource();
        for (String name : paths)
            path = path.resolve(name);
        return path;
    }

    @Nullable
    public IoSupplier<InputStream> getRootResource(String... paths) {
        final Path path = resolve(paths);
        if (!Files.exists(path))
            return null;

        return IoSupplier.create(path);
    }

    @Override
    public void listResources(PackType type, String namespace, String path, PackResources.ResourceOutput resourceOutput) {
        FileUtil.decomposePath(path)
                .ifSuccess(parts -> net.minecraft.server.packs.PathPackResources.listPath(namespace, resolve(type.getDirectory(), namespace).toAbsolutePath(), parts, resourceOutput))
                .ifError(error -> LOGGER.error("Invalid path {}: {}", path, error.message()));
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, Set<String>> NAMESPACE_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public Set<String> getNamespaces(PackType type) {
        long stamp;
        try {
            stamp = Files.getLastModifiedTime(source).toMillis();
        } catch (IOException exception) {
            stamp = 0L;
        }
        String key = source.toAbsolutePath().normalize() + "|" + type + "|" + stamp;
        Set<String> cached = NAMESPACE_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        Set<String> found = getNamespacesFromDisk(type);
        NAMESPACE_CACHE.put(key, found);
        return found;
    }

    @NotNull
    private Set<String> getNamespacesFromDisk(final PackType type) {
        try {
            Path root = resolve(type.getDirectory());
            try (Stream<Path> walker = Files.walk(root, 1)) {
                return walker
                        .filter(Files::isDirectory)
                        .map(root::relativize)
                        .filter(p -> p.getNameCount() > 0)
                        .map(p -> p.toString().replaceAll("/$", ""))
                        .filter(s -> !s.isEmpty())
                        .collect(Collectors.toSet());
            }
        } catch (IOException e) {
            if (type == PackType.SERVER_DATA) {
                return this.getNamespaces(PackType.CLIENT_RESOURCES);
            } else {
                return Collections.emptySet();
            }
        }
    }

    @Override
    public IoSupplier<InputStream> getResource(PackType type, Identifier location) {
        return this.getRootResource(getPathFromLocation(location.getPath().startsWith("lang/") ? PackType.CLIENT_RESOURCES : type, location));
    }

    private static String[] getPathFromLocation(PackType type, Identifier location) {
        String[] parts = location.getPath().split("/");
        String[] result = new String[parts.length + 2];
        result[0] = type.getDirectory();
        result[1] = location.getNamespace();
        System.arraycopy(parts, 0, result, 2, parts.length);
        return result;
    }

    @Override
    public void close() {
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "%s: %s (%s)", getClass().getName(), this.location().id(), getSource());
    }
}
