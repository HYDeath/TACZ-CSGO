package com.tacz.guns.mixin.client.xaero;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Applies Xaero radar filters only when the matching Xaero jar is present.
 * Resource lookup avoids Class.forName, which would load the target too early.
 * Fabric 26.1.2 minimap 25.3.10–26.4.2 share these class names; unknown MOD
 * builds skip the mixin instead of crashing.
 */
public final class XaeroCompatMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOGGER = LoggerFactory.getLogger("tacz");
    static final String RADAR_LIST = "xaero.hud.minimap.radar.state.RadarList";
    static final String MINIMAP_TRACKER = "xaero.hud.minimap.player.tracker.PlayerTrackerMinimapElementCollector";
    static final String WORLD_TRACKER = "xaero.map.radar.tracker.PlayerTrackerMapElementCollector";
    static final String MINIMAP_DRAWING = "xaero.hud.minimap.module.MinimapRenderer";
    static final String MINIMAP_DRAWS = "render";

    @Override
    public void onLoad(String mixinPackage) {
        if (!FabricLoader.getInstance().isModLoaded("xaerominimap")
                && !FabricLoader.getInstance().isModLoaded("xaeroworldmap")) {
            return;
        }
        boolean radar = classPresent(RADAR_LIST);
        boolean minimapTracker = classPresent(MINIMAP_TRACKER);
        boolean worldTracker = !FabricLoader.getInstance().isModLoaded("xaeroworldmap")
                || classPresent(WORLD_TRACKER);
        if (!radar || !minimapTracker || !worldTracker) {
            LOGGER.warn("Xaero is loaded but CSGO radar mixin targets were missing "
                    + "(RadarList={} minimapTracker={} worldTracker={}). "
                    + "Enemy dots fall back to server hidePlayer.",
                    radar, minimapTracker, worldTracker);
        }
        if (FabricLoader.getInstance().isModLoaded("xaerominimap") && !draws(MINIMAP_DRAWING, MINIMAP_DRAWS)) {
            LOGGER.warn("This version of Xaero's Minimap cannot be hidden while a match shows its own radar "
                    + "(no {}#{}). The radar can be moved to the right corner or turned off in the settings.", MINIMAP_DRAWING, MINIMAP_DRAWS);
        }
    }

    /** Whether the class has such a method without a result; reads the file, since loading the class now would be too early. */
    static boolean draws(String className, String method) {
        try (var in = XaeroCompatMixinPlugin.class.getClassLoader().getResourceAsStream(className.replace('.', '/') + ".class")) {
            if (in == null) return false;
            ClassNode found = new ClassNode();
            new org.objectweb.asm.ClassReader(in).accept(found, org.objectweb.asm.ClassReader.SKIP_CODE | org.objectweb.asm.ClassReader.SKIP_DEBUG);
            boolean any = false;
            for (var candidate : found.methods) {
                if (!candidate.name.equals(method)) continue;
                if (!candidate.desc.endsWith(")V")) return false;
                any = true;
            }
            return any;
        } catch (java.io.IOException | RuntimeException unreadable) {
            return false;
        }
    }

    @Override public String getRefMapperConfig() { return null; }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!classPresent(targetClassName)) return false;
        if (targetClassName.equals(MINIMAP_DRAWING) && !draws(MINIMAP_DRAWING, MINIMAP_DRAWS)) return false;
        if (targetClassName.startsWith("xaero.map.")) {
            return FabricLoader.getInstance().isModLoaded("xaeroworldmap");
        }
        return FabricLoader.getInstance().isModLoaded("xaerominimap");
    }

    private static boolean classPresent(String className) {
        String path = className.replace('.', '/') + ".class";
        return XaeroCompatMixinPlugin.class.getClassLoader().getResource(path) != null;
    }

    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) { }
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass,
                                   String mixinClassName, IMixinInfo mixinInfo) { }
    @Override public void postApply(String targetClassName, ClassNode targetClass,
                                    String mixinClassName, IMixinInfo mixinInfo) { }
}
