package cn.sh1rocu.tacz.compat;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Shared switch for the YSM/TACZ diagnostics. It uses the same three switches as OpenYSM's
 * {@code TacCompatImpl}, so one flag captures both halves of a timeline or pose trace:
 * {@code -Dysm.taczCompatDiag=true}, {@code YSM_TACZ_COMPAT_DIAG=true} or a {@code ysm_tacz_diag.flag} file in
 * the game directory (some launchers drop JVM properties).
 */
public final class YsmTaczDiagnostics {
    public static final boolean ENABLED = resolve();

    private YsmTaczDiagnostics() {
    }

    private static boolean resolve() {
        if (Boolean.getBoolean("ysm.taczCompatDiag")) return true;
        String env = System.getenv("YSM_TACZ_COMPAT_DIAG");
        if (env != null && env.equalsIgnoreCase("true")) return true;
        try {
            return FabricLoader.getInstance().getGameDir().resolve("ysm_tacz_diag.flag").toFile().exists();
        } catch (Throwable ignored) {
            return false;
        }
    }
}
