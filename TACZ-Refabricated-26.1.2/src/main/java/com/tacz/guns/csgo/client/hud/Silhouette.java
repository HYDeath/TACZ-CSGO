package com.tacz.guns.csgo.client.hud;

import com.mojang.blaze3d.platform.NativeImage;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.resource.index.ClientGunIndex;
import com.tacz.guns.cs2data.Cs2WeaponRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.Util;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * The outline of a gun or knife from the picture its pack has for the HUD, without the empty part around it.
 * The files are read beside the game; until then there is nothing to draw.
 */
public final class Silhouette extends Shape {
    /** From this width on a picture is good for every size of the window. */
    private static final int GOOD = 360;
    private static final Map<String, Silhouette> GUNS = new HashMap<>();
    /** Skins of the same weapon share one. */
    private static final Map<String, Silhouette> WEAPONS = new HashMap<>();

    private final CompletableFuture<Mask> source;

    private Silhouette(List<Resource> pictures) {
        source = CompletableFuture.supplyAsync(() -> best(pictures), Util.backgroundExecutor()).exceptionally(error -> {
            GunMod.LOGGER.warn("[TACZ] cannot read the picture of a gun", error);
            return null;
        });
    }

    /** @return null when the client has no picture for this gun */
    public static Silhouette of(String gun) {
        Silhouette known = GUNS.get(gun);
        if (known != null || GUNS.containsKey(gun)) return known;
        Identifier id = Identifier.tryParse(gun);
        Optional<ClientGunIndex> index = id == null ? Optional.empty() : TimelessAPI.getClientGunIndex(id);
        // Asked before the packs were there: try again later.
        if (id != null && index.isEmpty() && TimelessAPI.getAllClientGunIndex().isEmpty()) return null;
        String weapon = index.isEmpty() || gun.startsWith("cs2knife:") ? null : Cs2WeaponRegistry.get().mapper().weaponId(gun);
        Silhouette made = weapon == null ? null : WEAPONS.get(weapon);
        if (made == null) {
            Set<Identifier> textures = new LinkedHashSet<>();
            index.ifPresent(own -> add(textures, own));
            if (weapon != null) {
                for (Map.Entry<Identifier, ClientGunIndex> other : TimelessAPI.getAllClientGunIndex()) {
                    if (weapon.equals(Cs2WeaponRegistry.get().mapper().weaponId(other.getKey().toString()))) add(textures, other.getValue());
                }
            }
            List<Resource> pictures = new ArrayList<>();
            for (Identifier texture : textures) Minecraft.getInstance().getResourceManager().getResource(texture).ifPresent(pictures::add);
            made = pictures.isEmpty() ? null : new Silhouette(pictures);
            if (weapon != null && made != null) WEAPONS.put(weapon, made);
        }
        GUNS.put(gun, made);
        return made;
    }

    private static void add(Set<Identifier> textures, ClientGunIndex index) {
        Identifier texture = index.getDefaultDisplay().getHUDTexture();
        if (texture != null) textures.add(texture);
    }

    /** Reads the pictures again when they are next needed. */
    static void clear() {
        GUNS.clear();
        WEAPONS.clear();
    }

    private static Mask best(List<Resource> pictures) {
        Mask best = null;
        for (Resource picture : pictures) {
            Mask mask;
            try (InputStream in = picture.open(); NativeImage image = NativeImage.read(in)) {
                mask = opacity(image).trimmed();
            } catch (IOException e) {
                GunMod.LOGGER.warn("[TACZ] cannot read the picture of a gun: {}", e.toString());
                continue;
            }
            if (mask == null) continue;
            if (mask.w() >= GOOD) return mask;
            if (best == null || mask.w() * mask.h() > best.w() * best.h()) best = mask;
        }
        return best;
    }

    private static Mask opacity(NativeImage image) {
        Mask mask = Mask.empty(image.getWidth(), image.getHeight());
        for (int y = 0; y < mask.h(); y++) {
            for (int x = 0; x < mask.w(); x++) mask.alpha()[y * mask.w() + x] = (byte) (image.getPixel(x, y) >>> 24);
        }
        return mask;
    }

    @Override
    Mask make(int w, int h) {
        Mask whole = source.getNow(null);
        return whole == null ? null : whole.fitted(w, h);
    }
}
