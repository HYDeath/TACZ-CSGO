package com.tacz.guns.client.bridge;

import com.tacz.guns.GunMod;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The burning floors of the level. The server says where it burns, {@link FirePicture} what that looks like. All fires
 * go out in one submit, without particles and without light of their own, so a fire costs next to nothing however fast
 * the game runs. Where it has burned the floor is black for a while; no block is changed.
 */
public final class FireVisualStore {
    /** As many as ten players could have burning at once. */
    private static final int MAX_FIRES = 10;
    /** With those that have only left a patch. */
    private static final int MAX_PATCHES = 24;
    public static final int MAX_FLAMES = 16;
    private static final RenderType TYPE = RenderTypes.eyes(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/misc/cs_flames.png"));
    private static final List<Shown> FIRES = new ArrayList<>();
    private static final FirePicture PICTURE = new FirePicture();
    private static int round;

    private static final class Shown {
        final UUID id;
        final ResourceKey<Level> dimension;
        final FirePicture.Fire fire;
        int untilSound;

        Shown(UUID id, ResourceKey<Level> dimension, FirePicture.Fire fire) {
            this.id = id;
            this.dimension = dimension;
            this.fire = fire;
        }
    }

    private FireVisualStore() {}

    private static double now() { return System.nanoTime() * 1.0e-9; }

    /** A fire that has just begun; the flames come one by one. */
    public static void start(UUID id, ResourceKey<Level> dimension, float seconds, boolean incendiary) {
        FIRES.removeIf(shown -> shown.id.equals(id));
        double now = now();
        if (fires() >= MAX_FIRES) FIRES.remove(FIRES.stream().filter(shown -> !shown.fire.out(now)).findFirst().orElseThrow());
        if (FIRES.size() >= MAX_PATCHES) FIRES.removeFirst();
        FIRES.add(new Shown(id, dimension, new FirePicture.Fire(incendiary, (int) id.getLeastSignificantBits() & 0xFF, MAX_FLAMES, now, seconds)));
    }

    private static FirePicture.Fire fire(UUID id, int number) {
        for (Shown shown : FIRES) if (shown.id.equals(id) && number >= 0 && number < MAX_FLAMES) return shown.fire;
        return null;
    }

    /** @param number which flame of this fire, from 0 */
    public static void flame(UUID id, int number, float x, float y, float z) {
        FirePicture.Fire fire = fire(id, number);
        if (fire != null) fire.add(number, x, y, z, around(Minecraft.getInstance().level, x, y, z), now());
    }

    /** A smoke has put this one out. */
    public static void gone(UUID id, int number) {
        FirePicture.Fire fire = fire(id, number);
        if (fire != null) fire.outAt[number] = Math.min(fire.outAt[number], now() + FirePicture.FADE);
    }

    /** It is out: it fades. */
    public static void end(UUID id) {
        FirePicture.Fire fire = fire(id, 0);
        if (fire != null) fire.endsAt = Math.min(fire.endsAt, now() + FirePicture.FADE);
    }

    public static void clear() { FIRES.clear(); }

    public static int fires() {
        double now = now();
        int fires = 0;
        for (Shown shown : FIRES) if (!shown.fire.out(now)) fires++;
        return fires;
    }

    /** Fires that have only left a black floor. */
    public static int patches() { return FIRES.size() - fires(); }

    public static int flames() { return count(false); }

    /** Those that no smoke has put out. */
    public static int burning() { return count(true); }

    private static int count(boolean burning) {
        double now = now();
        int flames = 0;
        for (Shown shown : FIRES) for (int i = 0; i < MAX_FLAMES; i++) if (!shown.fire.out(now) && shown.fire.is(i) && !(burning && shown.fire.outAt[i] < Double.POSITIVE_INFINITY)) flames++;
        return flames;
    }

    /** Fewer only while somebody measures what they cost. */
    public static int most = MAX_PATCHES;

    /** The crackling, from the place of the first flame; and with the new round the floor is clean again. */
    public static void tick(Minecraft client) {
        int before = round;
        round = CsgoMatchHudState.roundNumber();
        if (FIRES.isEmpty() || client.level == null) return;
        double now = now();
        if (round != before) FIRES.removeIf(shown -> shown.fire.out(now));
        if (client.isPaused()) return;
        for (Shown shown : FIRES) {
            if (shown.dimension != client.level.dimension() || shown.fire.out(now) || --shown.untilSound > 0) continue;
            shown.untilSound = 14 + client.level.getRandom().nextInt(12);
            for (int i = 0; i < MAX_FLAMES; i++) {
                if (!shown.fire.is(i) || shown.fire.outAt[i] < Double.POSITIVE_INFINITY) continue;
                client.level.playLocalSound(shown.fire.x[i], shown.fire.y[i], shown.fire.z[i], net.minecraft.sounds.SoundEvents.FIRE_AMBIENT, net.minecraft.sounds.SoundSource.PLAYERS,
                        1.4f, 0.8f + 0.4f * client.level.getRandom().nextFloat(), false);
                break;
            }
        }
    }

    public static void collectSubmits(LevelRenderContext context) {
        if (FIRES.isEmpty() || most == 0) return;
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return;
        double now = now();
        ResourceKey<Level> dimension = client.level.dimension();
        FIRES.removeIf(shown -> shown.fire.gone(now) || shown.dimension != dimension);
        if (FIRES.isEmpty()) return;
        List<FirePicture.Fire> behind = new ArrayList<>(FIRES.size());
        List<FirePicture.Fire> before = new ArrayList<>();
        Camera camera = client.gameRenderer.getMainCamera();
        Vec3 eye = camera.position();
        // What is behind a smoke comes first and the smoke over it; a fire in front of one comes last.
        List<SmokeCloud> smokes = SmokeVisualStore.here(client);
        for (Shown shown : FIRES) if (behind.size() + before.size() < most) (hidden(shown.fire, smokes, eye) ? behind : before).add(shown.fire);
        float light = client.level.getRawBrightness(BlockPos.containing(eye), client.level.getSkyDarken()) / 15.0f;
        boolean high = RenderConfig.CS2_EFFECTS_HIGH.get();
        boolean calm = client.options.hideLightningFlash().get();
        for (List<FirePicture.Fire> fires : List.of(behind, before)) if (!fires.isEmpty())
            context.submitNodeCollector().order(fires == behind ? SmokeVisualStore.DRAWN - 1 : SmokeVisualStore.DRAWN + 1).submitCustomGeometry(context.poseStack(), TYPE, (pose, buffer) -> PICTURE.build(fires, now, eye.x, eye.y, eye.z, camera.yRot(), high, calm, light,
                (x, y, z, u, v, color) -> buffer.addVertex(pose, x, y, z).setColor(color).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(15728880).setNormal(pose, 0.0f, 1.0f, 0.0f)));
    }

    /** One flame is enough: a fire that shines through a smoke is worse than a smoke that covers a flame at its rim. */
    private static boolean hidden(FirePicture.Fire fire, List<SmokeCloud> smokes, Vec3 eye) {
        if (smokes.isEmpty()) return false;
        for (int i = 0; i < MAX_FLAMES; i++) if (fire.is(i) && SmokePuffs.between(smokes, eye.x, eye.y, eye.z, fire.x[i], fire.y[i] + 0.3, fire.z[i])) return true;
        return false;
    }

    // ── The floor around a flame ──

    private static final float STEP = FirePicture.WIDE / 4;
    /** As far up and down as a body beside a flame is still burned, see Cs2Inferno. */
    private static final double KNEE = 0.6;

    /** As {@link FirePicture.Fire#open} wants it. */
    static float[] around(Level level, float x, float y, float z) {
        float[] open = new float[8];
        java.util.Arrays.fill(open, FirePicture.WIDE);
        // Too far away to know the blocks there.
        if (level == null || !solid(level, x, y - 0.06, z)) return open;
        for (int side = 0; side < 4; side++) {
            int dx = side == 0 ? -1 : side == 1 ? 1 : 0;
            int dz = side == 2 ? -1 : side == 3 ? 1 : 0;
            boolean floor = true;
            boolean flames = true;
            for (int step = 1; step <= 4; step++) {
                double atX = x + dx * STEP * step;
                double atZ = z + dz * STEP * step;
                if (floor && (!solid(level, atX, y - 0.06, atZ) || solid(level, atX, y + 0.06, atZ))) {
                    floor = false;
                    open[side] = STEP * (step - 1);
                }
                if (flames && (solid(level, atX, y + KNEE, atZ) || !solid(level, atX, y + 0.4, atZ) && !solid(level, atX, y - 0.06, atZ) && !solid(level, atX, y - KNEE, atZ))) {
                    flames = false;
                    open[4 + side] = Math.max(0.12f, STEP * (step - 1));
                }
            }
        }
        return open;
    }

    private static boolean solid(Level level, double x, double y, double z) {
        BlockPos at = BlockPos.containing(x, y, z);
        BlockState state = level.getBlockState(at);
        if (state.isAir()) return false;
        for (AABB part : state.getCollisionShape(level, at).toAabbs()) if (part.contains(x - at.getX(), y - at.getY(), z - at.getZ())) return true;
        return false;
    }
}
