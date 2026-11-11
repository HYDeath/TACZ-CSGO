package cn.sh1rocu.tacz.compat.forgeconfig.fml.config;

import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Path;

/**
 * 26.1.2 最小 shim：仅保留 TACZ 用到的 ModConfig 表面（type/fileName/spec）。
 * 实际加载由 shim 版 ForgeConfigSpec.load() 完成。
 */
public class ModConfig {
    public enum Type {
        COMMON, CLIENT, SERVER;

        public String extension() {
            return name().toLowerCase();
        }
    }

    private final Type type;
    private final IConfigSpec<?> spec;
    private final String modId;
    private final String fileName;

    public ModConfig(Type type, IConfigSpec<?> spec, String modId, String fileName) {
        this.type = type;
        this.spec = spec;
        this.modId = modId;
        this.fileName = fileName;
    }

    public ModConfig(Type type, IConfigSpec<?> spec, String modId) {
        this(type, spec, modId, modId + "-" + type.extension() + ".toml");
    }

    public Type getType() {
        return type;
    }

    public String getFileName() {
        return fileName;
    }

    @SuppressWarnings("unchecked")
    public <T extends IConfigSpec<T>> T getSpec() {
        return (T) spec;
    }

    public String getModId() {
        return modId;
    }

    public Path getFullPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(fileName);
    }
}
