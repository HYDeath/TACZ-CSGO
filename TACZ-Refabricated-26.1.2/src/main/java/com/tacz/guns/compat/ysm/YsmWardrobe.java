package com.tacz.guns.compat.ysm;

import com.google.common.cache.Cache;
import com.tacz.guns.GunMod;
import it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ReferenceMap;
import it.unimi.dsi.fastutil.ints.Int2ReferenceOpenHashMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Gives a player that exists only on a page of the screen the YSM model that a real player wears.
 *
 * <p>YSM keeps the models by the UUID of the player and takes a second player with the same UUID for a new one, so
 * the player on the page needs a UUID of its own. Its own {@code copyFrom} is for a player whose entity is replaced:
 * it takes the settings of the model away from the one it copies.
 */
public final class YsmWardrobe {
    /** Whether there is YSM at all. */
    public static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("yes_steve_model");

    /** After so many a YSM is one this class does not fit to. */
    private static final int MOST_ERRORS = 5;

    /** What a player on a page got so far. */
    public static final class Outfit {
        private String model;
        private String texture;
        /** The settings of a model by its number. */
        private final Map<Integer, Int2FloatOpenHashMap> settings = new HashMap<>();
        private Object lastPacket;
    }

    private static int errors;
    private static Ysm ysm;

    private YsmWardrobe() {}

    /** Does nothing without YSM, and when {@code shown} already wears the same. */
    public static void dress(Player shown, Outfit outfit, Player real) {
        if (errors >= MOST_ERRORS || !PRESENT) return;
        try {
            if (ysm == null) ysm = new Ysm();
            ysm.copy(ysm.of(shown), outfit, ysm.of(real));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed(e);
        }
    }

    /**
     * For somebody this client has no entity of, a dead player for example. YSM keeps the packets for them until the
     * entity comes, and they are still there for it afterwards.
     *
     * @return whether there were any
     */
    public static boolean dressFromPackets(Player shown, Outfit outfit, int entity) {
        if (errors >= MOST_ERRORS || !PRESENT) return false;
        try {
            if (ysm == null) ysm = new Ysm();
            return ysm.receive(shown, outfit, entity);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed(e);
            return false;
        }
    }

    /** YSM throws the packets away when nobody has asked for them for a while. */
    public static void keepPackets(int entity) {
        if (errors >= MOST_ERRORS || !PRESENT) return;
        try {
            if (ysm == null) ysm = new Ysm();
            ysm.packets(entity);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed(e);
        }
    }

    private static void failed(Throwable e) {
        if (++errors == MOST_ERRORS) GunMod.LOGGER.warn("[TACZ] this YSM does not tell which model a player wears; pages show the skin", e);
    }

    private static final class Ysm {
        private final Method of;
        private final Method active;
        private final Method model;
        private final Field texture;
        private final Method wear;
        private final Method disable;
        private final Field settings;
        private final Method setSettings;
        private final Field waiting;
        private Field values;
        /** For hats, tails and other switches of a model; null in a YSM that has no such method. */
        private Method switches;

        private Ysm() throws ReflectiveOperationException {
            Class<?> type = Class.forName("com.elfmcys.yesstevemodel.capability.PlayerCapability");
            of = type.getMethod("get", Player.class);
            active = type.getMethod("isModelActive");
            model = type.getMethod("getModelId");
            texture = type.getField("currentTextureName");
            wear = type.getMethod("initModelWithTexture", String.class, String.class);
            disable = type.getMethod("setForceDisabled", boolean.class);
            settings = type.getDeclaredField("molangVarsMap");
            settings.setAccessible(true);
            setSettings = type.getMethod("updateMolangVars", int.class, Int2FloatOpenHashMap.class);
            waiting = Class.forName("com.elfmcys.yesstevemodel.event.EntityJoinCallbackEvent").getDeclaredField("callbackCache");
            waiting.setAccessible(true);
            try {
                switches = type.getMethod("copySwitchesFrom", type);
            } catch (NoSuchMethodException e) {
                switches = null;
            }
        }

        private Object of(Player player) throws ReflectiveOperationException {
            return ((Optional<?>) of.invoke(null, player)).orElse(null);
        }

        private void copy(Object to, Outfit outfit, Object from) throws ReflectiveOperationException {
            if (to == null || from == null) return;
            if (!(boolean) active.invoke(from)) {
                // The real one shows the skin.
                if ((boolean) active.invoke(to)) disable.invoke(to, true);
                return;
            }
            for (Int2ReferenceMap.Entry<?> entry : ((Int2ReferenceOpenHashMap<?>) settings.get(from)).int2ReferenceEntrySet()) {
                if (values == null) {
                    values = entry.getValue().getClass().getDeclaredField("currentVars");
                    values.setAccessible(true);
                }
                Int2FloatOpenHashMap now = (Int2FloatOpenHashMap) values.get(entry.getValue());
                if (now == null || now.equals(outfit.settings.get(entry.getIntKey()))) continue;
                outfit.settings.put(entry.getIntKey(), now.clone());
                setSettings.invoke(to, entry.getIntKey(), now.clone());
            }
            String wornModel = (String) model.invoke(from);
            String wornTexture = (String) texture.get(from);
            if (!Objects.equals(wornModel, outfit.model) || !Objects.equals(wornTexture, outfit.texture)
                    || !Objects.equals(wornModel, model.invoke(to)) || !(boolean) active.invoke(to)) {
                wear.invoke(to, wornModel, wornTexture);
                disable.invoke(to, false);
                // The packets that are kept came after the player was here.
                outfit.lastPacket = null;
                outfit.model = wornModel;
                outfit.texture = wornTexture;
            }
            copySwitches(to, from);
        }

        /** Every time: it does nothing while the model is still being read, and the real player may use a switch. */
        private void copySwitches(Object to, Object from) {
            if (switches == null) return;
            try {
                switches.invoke(to, from);
            } catch (ReflectiveOperationException e) {
                // The model is right without them, so this is no reason to show the skin.
                switches = null;
                GunMod.LOGGER.warn("[TACZ] the switches of a YSM model cannot be copied; pages show it without them", e);
            }
        }

        private List<?> packets(int entity) throws ReflectiveOperationException {
            return (List<?>) ((Cache<?, ?>) waiting.get(null)).getIfPresent(entity);
        }

        @SuppressWarnings("unchecked")
        private boolean receive(Player shown, Outfit outfit, int entity) throws ReflectiveOperationException {
            List<?> packets = packets(entity);
            if (packets == null || packets.isEmpty()) return false;
            int next = 0;
            for (int i = 0; i < packets.size(); i++) if (packets.get(i) == outfit.lastPacket) next = i + 1;
            for (; next < packets.size(); next++) {
                outfit.lastPacket = packets.get(next);
                outfit.model = null;
                ((Consumer<Entity>) outfit.lastPacket).accept(shown);
            }
            return true;
        }
    }
}
