package com.tacz.guns.client.sound;

import com.tacz.guns.api.client.animation.AnimationController;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.sound.SoundManager;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What others do with their guns in a match: whoever is near hears them reload, draw, work the bolt and look into the
 * scope. The server says who does what; the sounds and their times are those of the animation the other one sees.
 */
public final class HandSounds {
    private static final String MARK = "hands_";
    /** The packs have no sound of their own for it but this one. */
    private static final Identifier ZOOM = Identifier.fromNamespaceAndPath("cs2_wt", "attachments/zoom");
    /** Ours; the server says it for everything else. */
    private static final int BOLT_CARRIES = 24;
    /** The scope comes back on its own after a shot. */
    private static final long SCOPE_BACK = 500L;

    private record Due(long at, int entity, Identifier sound, int carries, Vec3 place) {}

    private static final List<Due> DUE = new ArrayList<>();
    private static final Map<Integer, List<GunSoundInstance>> LATEST = new HashMap<>();
    private static final Map<Integer, Long> SHOTS = new HashMap<>();

    private HandSounds() {}

    static boolean is(String name) { return name.startsWith(MARK); }

    /** @param place where the server says it is; whoever is hidden by a smoke is not there for this client */
    static void heard(int entity, String name, Identifier gun, GunDisplayInstance display, int carries, Vec3 place) {
        Cs2WeaponDefinition weapon = Cs2Match.weapon(gun);
        String what = name.substring(MARK.length());
        long now = System.currentTimeMillis();
        if (what.equals("zoom")) {
            Long shot = SHOTS.get(entity);
            if (weapon == null || !weapon.scoped) return;
            if (weapon.unzoomAfterShot && shot != null && now - shot < weapon.cycleTimeMillis() + SCOPE_BACK) return;
            DUE.add(new Due(now, entity, ZOOM, carries, place));
            return;
        }
        boolean more = what.equals("shell") || what.equals("reload_end");
        if (!more) stop(entity);
        Identifier whole = switch (what) {
            case "reload" -> display.getSounds(SoundManager.RELOAD_TACTICAL_SOUND);
            case "reload_empty" -> display.getSounds(SoundManager.RELOAD_EMPTY_SOUND);
            case "draw" -> display.getSounds(SoundManager.DRAW_SOUND);
            default -> null;
        };
        if (whole != null) DUE.add(new Due(now, entity, whole, carries, place));
        add(entity, animation(display, animations(what, weapon != null && weapon.singleShell), weapon), now, carries, place);
    }

    /** The bolt or the pump after the shot of somebody else. */
    static void shot(int entity, Identifier gun, GunDisplayInstance display, Vec3 place) {
        long now = System.currentTimeMillis();
        SHOTS.put(entity, now);
        List<AnimationController.TimedSound> sounds = bolt(animation(display, List.of("shoot"), null));
        if (sounds.isEmpty()) sounds = bolt(animation(display, List.of("bolt"), null));
        if (sounds.isEmpty()) return;
        DUE.removeIf(due -> due.entity() == entity);
        add(entity, sounds, now, BOLT_CARRIES, place);
    }

    /** The first one a gun has counts. */
    static List<String> animations(String what, boolean shells) {
        return switch (what) {
            case "reload" -> List.of(shells ? "reload_intro" : "reload_tactical");
            case "reload_empty" -> shells ? List.of("reload_intro_empty", "reload_intro") : List.of("reload_empty", "reload_tactical");
            case "shell" -> List.of("reload_loop");
            case "reload_end", "draw" -> List.of(what);
            default -> List.of();
        };
    }

    /** Without the shot itself, which some animations have, too. */
    static List<AnimationController.TimedSound> bolt(List<AnimationController.TimedSound> all) {
        return all.stream().filter(sound -> {
            String name = sound.sound().getPath().substring(sound.sound().getPath().lastIndexOf('/') + 1);
            return sound.seconds() > 0.05 && (name.contains("bolt") || name.contains("pump"));
        }).toList();
    }

    private static List<AnimationController.TimedSound> animation(GunDisplayInstance display, List<String> names, @Nullable Cs2WeaponDefinition weapon) {
        var machine = display.getAnimationStateMachine();
        if (machine == null) return List.of();
        AnimationController all = machine.getAnimationController();
        for (String name : names) {
            if (all.containPrototype(name)) return all.sounds(name, weapon == null ? 0.0 : weapon.reloadAnimationSeconds(name, weapon.reloadSeconds));
        }
        return List.of();
    }

    private static void add(int entity, List<AnimationController.TimedSound> sounds, long now, int carries, Vec3 place) {
        for (AnimationController.TimedSound sound : sounds) {
            DUE.add(new Due(now + Math.round(sound.seconds() * 1000.0), entity, sound.sound(), carries, place));
        }
    }

    private static void stop(int entity) {
        DUE.removeIf(due -> due.entity() == entity);
        List<GunSoundInstance> latest = LATEST.remove(entity);
        if (latest != null) latest.forEach(GunSoundInstance::setStop);
    }

    static void tick(Minecraft client) {
        if (client.level == null) {
            DUE.clear();
            LATEST.clear();
            SHOTS.clear();
            return;
        }
        if (DUE.isEmpty()) return;
        long now = System.currentTimeMillis();
        List<Due> ready = DUE.stream().filter(due -> due.at() <= now).toList();
        DUE.removeAll(ready);
        for (Due due : ready) {
            Entity there = client.level.getEntity(due.entity());
            GunSoundInstance sound = SoundPlayManager.playThere(due.entity(), due.sound(), 1.0f, 1.0f, due.carries(), there == null ? due.place() : there.getEyePosition());
            if (sound == null) continue;
            List<GunSoundInstance> latest = LATEST.computeIfAbsent(due.entity(), id -> new ArrayList<>());
            latest.removeIf(old -> !client.getSoundManager().isActive(old));
            latest.add(sound);
        }
    }

    /** The own scope; the others hear it from the server. */
    public static void zoom(Entity self) { SoundPlayManager.playClientSound(self, ZOOM, 1.0f, 1.0f, 16); }
}
