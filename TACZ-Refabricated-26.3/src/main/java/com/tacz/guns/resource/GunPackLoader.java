package com.tacz.guns.resource;

import cn.sh1rocu.tacz.util.forge.DelegatingPackResources;
import cn.sh1rocu.tacz.util.forge.PathPackResources;
import com.google.gson.JsonIOException;
import com.google.gson.JsonSyntaxException;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.resource.ResourceManager;
import com.tacz.guns.config.PreLoadConfig;
import com.tacz.guns.util.GetJarResources;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackMetadataResources;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.pack.PackMetadataSection;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackCompatibility;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.server.packs.repository.RepositorySource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.util.InclusiveRange;
import net.minecraft.server.packs.metadata.pack.PackFormat;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Marker;
import org.slf4j.MarkerFactory;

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
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public enum GunPackLoader implements RepositorySource {
    INSTANCE;
    private static final Marker MARKER = MarkerFactory.getMarker("GunPackFinder");
    public PackType packType;
    private boolean firstLoad = true;
    private Path loadedGameDir;
    private long cachedSignature = Long.MIN_VALUE;
    private List<GunPack> cachedPacks;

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

    /** 每种类型只有一个实例，同一个 PackRepository 重复触发事件时按 Set 去重。 */
    public static RepositorySource sourceFor(PackType type) {
        return type == PackType.CLIENT_RESOURCES ? CLIENT_SOURCE : SERVER_SOURCE;
    }


    @Override
    public void loadPacks(Consumer<Pack> pOnLoad) {
        Pack extensionsPack = discoverExtensions(packType == null ? PackType.SERVER_DATA : packType);
        if (extensionsPack != null) {
            pOnLoad.accept(extensionsPack);
        }
    }

    public synchronized Pack discoverExtensions(PackType type) {
        this.packType = type;
        long started = com.tacz.guns.util.TaczPerf.start();
        try {
            return discoverExtensionsLocked();
        } finally {
            com.tacz.guns.util.TaczPerf.end("discover-extensions", started);
        }
    }

    private Pack discoverExtensionsLocked() {
        Path resourcePacksPath = FabricLoader.getInstance().getGameDir().resolve("tacz");
        if (!resourcePacksPath.equals(loadedGameDir)) {
            loadedGameDir = resourcePacksPath;
            firstLoad = true;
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

        // 确保配置文件加载，这个阶段将比标准的forge配置文件加载早
        PreLoadConfig.load(resourcePacksPath);

        // 仅在第一次加载时复制默认资源包
        if (firstLoad) {
            if (!PreLoadConfig.override.get()) {
                for (ResourceManager.ExtraEntry entry : ResourceManager.EXTRA_ENTRIES) {
                    GetJarResources.copyModDirectory(entry.modMainClass(), entry.srcPath(), resourcePacksPath, entry.extraDirName());
                }
            }
            firstLoad = false;
        }

        long signature = directorySignature(resourcePacksPath);
        List<GunPack> gunPacks;
        if (signature == cachedSignature && cachedPacks != null) {
            gunPacks = cachedPacks;
        } else {
            GunMod.LOGGER.info(MARKER, "Start scanning for gun packs in {}", resourcePacksPath);
            gunPacks = scanExtensions(resourcePacksPath);
            cachedPacks = List.copyOf(gunPacks);
            cachedSignature = signature;
            GunMod.LOGGER.info(MARKER, "Found {} possible gunpack(s) and added them to resource set.", gunPacks.size());
        }
        List<PackResources> extensionPacks = new ArrayList<>();

        for (GunPack gunPack : gunPacks) {
            PackResources packResources;
            if (Files.isDirectory(gunPack.path)) {
                packResources = new PathPackResources(gunPack.name, false, gunPack.path) {
                    @Override
                    @NotNull
                    protected Path resolve(String... paths) {
                        if (paths.length < 1) {
                            throw new IllegalArgumentException("Missing path");
                        } else {
                            return gunPack.path.resolve(String.join("/", paths));
                        }
                    }
                };
            } else {
                // 26.1.2: FilePackResources 构造器私有化，改用 FileResourcesSupplier
                PackLocationInfo zipLocation = new PackLocationInfo(gunPack.name, Component.literal(gunPack.name), PackSource.DEFAULT, Optional.empty());
                Pack.Metadata zipMeta = new Pack.Metadata(Component.literal(gunPack.name), PackCompatibility.COMPATIBLE, FeatureFlagSet.of(), List.of());
                packResources = new FilePackResources.FileResourcesSupplier(gunPack.path)
                        .openResources(zipLocation, zipMeta)
                        .findFirst()
                        .orElseThrow();
            }
            extensionPacks.add(packResources);
        }

        // 26.1.2: Pack.readMetaAndCreate 签名改为 (PackLocationInfo, ResourcesSupplier, PackType, PackSelectionConfig)
        PackLocationInfo locationInfo = new PackLocationInfo("tacz_resources", Component.literal("TACZ Resources"), PackSource.BUILT_IN, Optional.empty());
        PackMetadataSection metadataSection = new PackMetadataSection(Component.translatable("tacz.resources.modresources"),
                new InclusiveRange<>(PackFormat.of(0), PackFormat.of(Integer.MAX_VALUE)));
        Pack.ResourcesSupplier supplier = new Pack.ResourcesSupplier() {
            private DelegatingPackResources createPack(PackLocationInfo location) {
                return new DelegatingPackResources(location.id(), false, metadataSection, extensionPacks) {
                    public IoSupplier<InputStream> getRootResource(String... paths) {
                        if (paths.length == 1 && paths[0].equals("pack.png")) {
                            Path logoPath = getModIcon("tacz");
                            if (logoPath != null) {
                                return IoSupplier.create(logoPath);
                            }
                        }
                        return null;
                    }
                };
            }

            @Override
            public PackMetadataResources openMetadata(PackLocationInfo location) {
                return createPack(location);
            }

            @Override
            public Stream<PackResources> openResources(PackLocationInfo location, Pack.Metadata metadata) {
                return Stream.of(createPack(location));
            }
        };
        return Pack.readMetaAndCreate(locationInfo, supplier, packType,
                new PackSelectionConfig(true, Pack.Position.BOTTOM, false));
    }

    public static @Nullable Path getModIcon(String modId) {
        Optional<ModContainer> m = FabricLoader.getInstance().getModContainer(modId);
        if (m.isPresent()) {
            Optional<Path> logoPath = m.get().findPath("icon.png");
            if (logoPath.isPresent()) {
                if (Files.exists(logoPath.get())) {
                    return logoPath.get();
                }
            }
        }

        return null;
    }

    // 检查路径中的config.json
    // 应该不会在用这个了，先保留
//    private static RepositoryConfig checkConfig(Path resourcePacksPath) {
//        Path configPath = resourcePacksPath.resolve("config.json");
//        if (Files.exists(configPath)) {
//            try (InputStream stream = Files.newInputStream(configPath)) {
//                return GSON.fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), RepositoryConfig.class);
//            } catch (IOException | JsonSyntaxException | JsonIOException e) {
//                GunMod.LOGGER.warn(MARKER, "Failed to read config json: {}", configPath);
//            }
//        }
//        // 不存在或者出问题了，新建一个
//        RepositoryConfig config = new RepositoryConfig(true);
//        // 使用Gson写文件
//        try (BufferedWriter writer = Files.newBufferedWriter(configPath, StandardCharsets.UTF_8)) {
//            GSON.toJson(config, writer);
//        } catch (IOException e) {
//            GunMod.LOGGER.warn(MARKER, "Failed to init config json: {}", configPath);
//        }
//        return config;
//    }

    private static GunPack fromDirPath(Path path) throws IOException {
        Path packInfoFilePath = path.resolve("gunpack.meta.json");
        try (InputStream stream = Files.newInputStream(packInfoFilePath)) {
            PackMeta info = CommonAssetsManager.GSON.fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), PackMeta.class);

            if (info == null) {
                GunMod.LOGGER.warn(MARKER, "Failed to read info json: {}", packInfoFilePath.getFileName());
                return null;
            }

            if (info.getDependencies() != null && !modVersionAllMatch(info)) {
                GunMod.LOGGER.warn(MARKER, "Mod version mismatch: {}", packInfoFilePath.getFileName());
                return null;
            }

            return new GunPack(path, info.getName());
        } catch (IOException | JsonSyntaxException | JsonIOException | VersionParsingException exception) {
            GunMod.LOGGER.warn(MARKER, "Failed to read info json: {}", packInfoFilePath.getFileName());
            GunMod.LOGGER.warn(exception.getMessage());
        }
        return null;
    }

    private static GunPack fromZipPath(Path path) {
        try (ZipFile zipFile = new ZipFile(path.toFile())) {
            ZipEntry extDescriptorEntry = zipFile.getEntry("gunpack.meta.json");
            if (extDescriptorEntry == null) {
                GunMod.LOGGER.error(MARKER, "Failed to load extension from ZIP {}. Error: {}", path.getFileName(), "No gunpack.meta.json found");
                return null;
            }

            try (InputStream stream = zipFile.getInputStream(extDescriptorEntry)) {
                PackMeta info = CommonAssetsManager.GSON.fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), PackMeta.class);

                if (info == null) {
                    GunMod.LOGGER.warn(MARKER, "Failed to read info json: {}", path.getFileName());
                    return null;
                }

                if (info.getDependencies() != null && !modVersionAllMatch(info)) {
                    GunMod.LOGGER.warn(MARKER, "Mod version mismatch: {}", path.getFileName());
                    return null;
                }

                return new GunPack(path, info.getName());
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

    private static List<GunPack> scanExtensions(Path extensionsPath) {
        List<GunPack> gunPacks = new ArrayList<>();

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(extensionsPath)) {
            for (Path entry : stream) {
                GunPack gunPack = null;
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
