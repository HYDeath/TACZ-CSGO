package com.tacz.guns.resource;

import cn.sh1rocu.tacz.util.forge.DelegatingPackResources;
import cn.sh1rocu.tacz.util.forge.PathPackResources;
import com.google.gson.JsonIOException;
import com.google.gson.JsonSyntaxException;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.resource.ResourceManager;
import com.tacz.guns.config.PreLoadConfig;
import com.tacz.guns.util.GetJarResources;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.FilePackResources.FileResourcesSupplier;
import net.minecraft.server.packs.metadata.pack.PackFormat;
import net.minecraft.server.packs.metadata.pack.PackMetadataSection;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.RepositorySource;
import net.minecraft.server.packs.repository.Pack.Metadata;
import net.minecraft.server.packs.repository.Pack.Position;
import net.minecraft.server.packs.repository.Pack.ResourcesSupplier;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.util.InclusiveRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Marker;
import org.slf4j.MarkerFactory;

public enum GunPackLoader implements RepositorySource {
   INSTANCE;

   private static final Marker MARKER = MarkerFactory.getMarker("GunPackFinder");
   public PackType packType;
   private boolean firstLoad = true;
   private Path loadedGameDir;
   private long cachedSignature = Long.MIN_VALUE;
   private List<GunPack> cachedPacks;

   /** 每种 PackType 只建一个 RepositorySource，避免每次重载都登记一个新的 lambda。 */
   private static final RepositorySource CLIENT_SOURCE = typedSource(PackType.CLIENT_RESOURCES);
   private static final RepositorySource SERVER_SOURCE = typedSource(PackType.SERVER_DATA);

   private static RepositorySource typedSource(PackType type) {
      return consumer -> {
         Pack pack = INSTANCE.discoverExtensions(type);
         if (pack != null) {
            consumer.accept(pack);
         }
      };
   }

   public static RepositorySource sourceFor(PackType type) {
      return type == PackType.CLIENT_RESOURCES ? CLIENT_SOURCE : SERVER_SOURCE;
   }

   public void loadPacks(Consumer<Pack> pOnLoad) {
      Pack extensionsPack = this.discoverExtensions(this.packType == null ? PackType.SERVER_DATA : this.packType);
      if (extensionsPack != null) {
         pOnLoad.accept(extensionsPack);
      }
   }

   public synchronized Pack discoverExtensions(PackType type) {
      this.packType = type;
      long started = com.tacz.guns.util.TaczPerf.start();
      try {
         return this.discoverExtensionsLocked();
      } finally {
         com.tacz.guns.util.TaczPerf.end("discover-extensions", started);
      }
   }

   private Pack discoverExtensionsLocked() {
      Path resourcePacksPath = FabricLoader.getInstance().getGameDir().resolve("tacz");
      if (!resourcePacksPath.equals(this.loadedGameDir)) {
         this.loadedGameDir = resourcePacksPath;
         this.firstLoad = true;
      }

      File folder = resourcePacksPath.toFile();
      if (!folder.isDirectory()) {
         try {
            Files.createDirectories(folder.toPath());
         } catch (Exception e) {
            GunMod.LOGGER.warn(MARKER, "Failed to init tacz resource directory...", e);
            return null;
         }
      }

      PreLoadConfig.load(resourcePacksPath);
      if (this.firstLoad) {
         if (!PreLoadConfig.override.get()) {
            for (ResourceManager.ExtraEntry entry : ResourceManager.EXTRA_ENTRIES) {
               GetJarResources.copyModDirectory(entry.modMainClass(), entry.srcPath(), resourcePacksPath, entry.extraDirName());
            }
         }

         this.firstLoad = false;
      }

      long signature = directorySignature(resourcePacksPath);
      List<GunPackLoader.GunPack> gunPacks;
      if (signature == this.cachedSignature && this.cachedPacks != null) {
         gunPacks = this.cachedPacks;
      } else {
         GunMod.LOGGER.info(MARKER, "Start scanning for gun packs in {}", resourcePacksPath);
         gunPacks = scanExtensions(resourcePacksPath);
         this.cachedPacks = List.copyOf(gunPacks);
         this.cachedSignature = signature;
         GunMod.LOGGER.info(MARKER, "Found {} possible gunpack(s) and added them to resource set.", gunPacks.size());
      }
      final List<PackResources> extensionPacks = new ArrayList<>();

      for (final GunPackLoader.GunPack gunPack : gunPacks) {
         PackResources packResources;
         if (Files.isDirectory(gunPack.path)) {
            packResources = new PathPackResources(gunPack.name, false, gunPack.path) {
               @NotNull
               @Override
               protected Path resolve(String... paths) {
                  if (paths.length < 1) {
                     throw new IllegalArgumentException("Missing path");
                  } else {
                     return gunPack.path.resolve(String.join("/", paths));
                  }
               }
            };
         } else {
            PackLocationInfo zipLocation = new PackLocationInfo(gunPack.name, Component.literal(gunPack.name), PackSource.DEFAULT, Optional.empty());
            packResources = new FileResourcesSupplier(gunPack.path).openPrimary(zipLocation);
         }

         extensionPacks.add(packResources);
      }

      PackLocationInfo locationInfo = new PackLocationInfo("tacz_resources", Component.literal("TACZ Resources"), PackSource.BUILT_IN, Optional.empty());
      final PackMetadataSection metadataSection = new PackMetadataSection(
         Component.translatable("tacz.resources.modresources"), new InclusiveRange(PackFormat.of(0), PackFormat.of(Integer.MAX_VALUE))
      );
      ResourcesSupplier supplier = new ResourcesSupplier() {
         public PackResources openPrimary(PackLocationInfo location) {
            return new DelegatingPackResources(location.id(), false, metadataSection, extensionPacks) {
               @Override
               public IoSupplier<InputStream> getRootResource(String... paths) {
                  if (paths.length == 1 && paths[0].equals("pack.png")) {
                     Path logoPath = GunPackLoader.getModIcon("tacz");
                     if (logoPath != null) {
                        return IoSupplier.create(logoPath);
                     }
                  }

                  return null;
               }
            };
         }

         public PackResources openFull(PackLocationInfo location, Metadata metadata) {
            return this.openPrimary(location);
         }
      };
      return Pack.readMetaAndCreate(locationInfo, supplier, this.packType, new PackSelectionConfig(true, Position.BOTTOM, false));
   }

   @Nullable
   public static Path getModIcon(String modId) {
      Optional<ModContainer> m = FabricLoader.getInstance().getModContainer(modId);
      if (m.isPresent()) {
         Optional<Path> logoPath = m.get().findPath("icon.png");
         if (logoPath.isPresent() && Files.exists(logoPath.get())) {
            return logoPath.get();
         }
      }

      return null;
   }

   private static GunPackLoader.GunPack fromDirPath(Path path) throws IOException {
      Path packInfoFilePath = path.resolve("gunpack.meta.json");

      try (InputStream stream = Files.newInputStream(packInfoFilePath)) {
         PackMeta info = (PackMeta)CommonAssetsManager.GSON.fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), PackMeta.class);
         if (info == null) {
            GunMod.LOGGER.warn(MARKER, "Failed to read info json: {}", packInfoFilePath.getFileName());
            return null;
         } else if (info.getDependencies() != null && !modVersionAllMatch(info)) {
            GunMod.LOGGER.warn(MARKER, "Mod version mismatch: {}", packInfoFilePath.getFileName());
            return null;
         } else {
            return new GunPackLoader.GunPack(path, info.getName());
         }
      } catch (IOException | JsonSyntaxException | JsonIOException | VersionParsingException exception) {
         GunMod.LOGGER.warn(MARKER, "Failed to read info json: {}", packInfoFilePath.getFileName());
         GunMod.LOGGER.warn(exception.getMessage());
         return null;
      }
   }

   private static GunPackLoader.GunPack fromZipPath(Path path) {
      try (ZipFile zipFile = new ZipFile(path.toFile())) {
         ZipEntry extDescriptorEntry = zipFile.getEntry("gunpack.meta.json");
         if (extDescriptorEntry == null) {
            GunMod.LOGGER.error(MARKER, "Failed to load extension from ZIP {}. Error: {}", path.getFileName(), "No gunpack.meta.json found");
            return null;
         }

         try (InputStream stream = zipFile.getInputStream(extDescriptorEntry)) {
            PackMeta info = (PackMeta)CommonAssetsManager.GSON.fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), PackMeta.class);
            if (info == null) {
               GunMod.LOGGER.warn(MARKER, "Failed to read info json: {}", path.getFileName());
               return null;
            } else if (info.getDependencies() != null && !modVersionAllMatch(info)) {
               GunMod.LOGGER.warn(MARKER, "Mod version mismatch: {}", path.getFileName());
               return null;
            } else {
               return new GunPackLoader.GunPack(path, info.getName());
            }
         } catch (IOException | JsonSyntaxException | JsonIOException | VersionParsingException e) {
            GunMod.LOGGER.error(MARKER, "Failed to load extension from ZIP {}. Error: {}", path.getFileName(), e);
            return null;
         }
      } catch (IOException e) {
         GunMod.LOGGER.error(MARKER, "Failed to load extension from ZIP {}. Error: {}", path.getFileName(), e);
         return null;
      }
   }

   private static long directorySignature(Path root) {
      long signature = 17L;
      try (DirectoryStream<Path> stream = Files.newDirectoryStream(root)) {
         for (Path entry : stream) {
            signature = 31L * signature + entry.getFileName().toString().hashCode();
            signature = 31L * signature + Files.size(entry);
            signature = 31L * signature + Files.getLastModifiedTime(entry).toMillis();
         }
      } catch (IOException ignored) {
         return System.nanoTime();
      }
      return signature;
   }

   private static List<GunPackLoader.GunPack> scanExtensions(Path extensionsPath) {
      List<GunPackLoader.GunPack> gunPacks = new ArrayList<>();

      try (DirectoryStream<Path> stream = Files.newDirectoryStream(extensionsPath)) {
         for (Path entry : stream) {
            GunPackLoader.GunPack gunPack = null;
            if (Files.isDirectory(entry)) {
               gunPack = fromDirPath(entry);
            } else if (entry.toString().endsWith(".zip")) {
               gunPack = fromZipPath(entry);
            }

            if (gunPack != null) {
               GunMod.LOGGER.info(MARKER, "- {}, Main namespace: {}", gunPack.path.getFileName(), gunPack.name);
               gunPacks.add(gunPack);
            }
         }
      } catch (IOException e) {
         GunMod.LOGGER.error(MARKER, "Failed to scan extensions from {}. Error: {}", extensionsPath, e);
      }

      return gunPacks;
   }

   private static boolean modVersionAllMatch(PackMeta info) throws VersionParsingException {
      HashMap<String, String> dependencies = info.getDependencies();

      for (String modId : dependencies.keySet()) {
         if (!modVersionMatch(modId, dependencies.get(modId))) {
            return false;
         }
      }

      return true;
   }

   private static boolean modVersionMatch(String modId, String version) throws VersionParsingException {
      VersionPredicate versionRange = VersionPredicate.parse(version);
      return FabricLoader.getInstance().getModContainer(modId).map(mod -> {
         Version modVersion = mod.getMetadata().getVersion();
         return versionRange.test(modVersion);
      }).orElse(false);
   }

   public record GunPack(Path path, String name) {
   }
}
