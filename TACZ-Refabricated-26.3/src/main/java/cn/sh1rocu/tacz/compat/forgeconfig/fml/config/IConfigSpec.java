package cn.sh1rocu.tacz.compat.forgeconfig.fml.config;

/**
 * 26.1.2 最小 shim（配合本仓库内的 ForgeConfigSpec 实现）。
 */
public interface IConfigSpec<T extends IConfigSpec<T>> {
    void acceptConfig(com.electronwill.nightconfig.core.CommentedConfig data);
}
