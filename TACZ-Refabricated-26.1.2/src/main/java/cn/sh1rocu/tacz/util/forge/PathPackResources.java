package cn.sh1rocu.tacz.util.forge;

import com.mojang.logging.LogUtils;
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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.AbstractPackResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PackResources.ResourceOutput;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.util.FileUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

public class PathPackResources extends AbstractPackResources {
   private static final Logger LOGGER = LogUtils.getLogger();
   private final Path source;

   public PathPackResources(String packId, boolean isBuiltin, Path source) {
      super(new PackLocationInfo(packId, Component.literal(packId), isBuiltin ? PackSource.BUILT_IN : PackSource.DEFAULT, Optional.empty()));
      this.source = source;
   }

   public Path getSource() {
      return this.source;
   }

   protected Path resolve(String... paths) {
      Path path = this.getSource();

      for (String name : paths) {
         path = path.resolve(name);
      }

      return path;
   }

   @Nullable
   public IoSupplier<InputStream> getRootResource(String... paths) {
      Path path = this.resolve(paths);
      return !Files.exists(path) ? null : IoSupplier.create(path);
   }

   public void listResources(PackType type, String namespace, String path, ResourceOutput resourceOutput) {
      FileUtil.decomposePath(path)
         .ifSuccess(
            parts -> net.minecraft.server.packs.PathPackResources.listPath(
               namespace, this.resolve(type.getDirectory(), namespace).toAbsolutePath(), parts, resourceOutput
            )
         )
         .ifError(error -> LOGGER.error("Invalid path {}: {}", path, error.message()));
   }

   private static final java.util.concurrent.ConcurrentHashMap<String, Set<String>> NAMESPACE_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

   public Set<String> getNamespaces(PackType type) {
      long stamp;
      try {
         stamp = Files.getLastModifiedTime(this.source).toMillis();
      } catch (IOException exception) {
         stamp = 0L;
      }
      String key = this.source.toAbsolutePath().normalize() + "|" + type + "|" + stamp;
      Set<String> cached = NAMESPACE_CACHE.get(key);
      if (cached != null) {
         return cached;
      }
      Set<String> found = this.getNamespacesFromDisk(type);
      NAMESPACE_CACHE.put(key, found);
      return found;
   }

   @NotNull
   private Set<String> getNamespacesFromDisk(PackType type) {
      try {
         Path root = this.resolve(type.getDirectory());

         try (Stream<Path> walker = Files.walk(root, 1)) {
            return walker.filter(x$0 -> Files.isDirectory(x$0))
               .map(root::relativize)
               .filter(p -> p.getNameCount() > 0)
               .map(p -> p.toString().replaceAll("/$", ""))
               .filter(s -> !s.isEmpty())
               .collect(Collectors.toSet());
         }
      } catch (IOException e) {
         return type == PackType.SERVER_DATA ? this.getNamespaces(PackType.CLIENT_RESOURCES) : Collections.emptySet();
      }
   }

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

   public void close() {
   }

   public String toString() {
      return String.format(Locale.ROOT, "%s: %s (%s)", this.getClass().getName(), this.packId(), this.getSource());
   }
}
