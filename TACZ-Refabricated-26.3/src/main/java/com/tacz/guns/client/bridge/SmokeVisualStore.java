package com.tacz.guns.client.bridge;

import com.tacz.guns.GunMod;
import com.tacz.guns.config.client.RenderConfig;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The smokes of the level. The server says which cells each one fills; every cell that can be seen is one puff in the
 * light of its place ({@link SmokePuffs}). No particles, so whoever blocks or limits those sees the same smoke.
 */
public final class SmokeVisualStore {
    private static final int VERSION = 1, START = 1, SNAPSHOT = 2, REMOVE = 3;
    /**
     * Never reached: the server ends the oldest one before so many are side by side. The smokes of every match in this
     * world are here, so none may go to make room for another: the server still hides who stands behind it.
     */
    private static final int MOST = 512;
    /** Ticks between two looks at the light. */
    private static final int LOOKS = 10;
    /** A solid place in the picture of the puffs, for the veil: the middle of the first one. */
    private static final float PLAIN_U = 0.125f;
    private static final float PLAIN_V = 0.25f;
    private static final Identifier TEXTURE =
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/misc/cs_smoke_puffs.png");
    /** As RenderTypes.entityTranslucent, but not sorted again: the puffs come in their order. */
    private static final RenderType TYPE = RenderType.create("tacz_smoke", RenderSetup.builder(RenderPipelines.ENTITY_TRANSLUCENT)
            .setOitPipelines(RenderPipelines.OIT_ENTITY).withTexture("Sampler0", TEXTURE)
            .useLightmap().useOverlay().affectsCrumbling().setOutline(RenderSetup.OutlineProperty.AFFECTS_OUTLINE).createRenderSetup());
    private static final Map<UUID, Shown> ACTIVE = new LinkedHashMap<>();

    /** @param cells whether the server has sent its cells and not only a ball */
    private record Shown(ResourceKey<Level> dimension, SmokeCloud cloud, boolean cells) {}

    private SmokeVisualStore() {}

    /** Once, when the game has started. */
    public static void start(Minecraft client) { client.getTextureManager().registerAndLoad(TEXTURE, new OwnTexture(TEXTURE)); }

    // ── From the server ──

    /** A smoke with the cells it fills, x, y and z of each. {@code blast} as in {@link #apart}, {@code apart} is -1 if never. */
    public static void cells(UUID id, int side, int age, int duration, double x, double y, double z, int[] cells, int apart, int back, double[] blast) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || cells.length < 3 || age < 0 || duration <= 0 || !finite(x, y, z) || !finite(blast)) return;
        SmokeCloud cloud = new SmokeCloud(new SmokeCells(cells), x, y, z, side, age, duration, id.hashCode(), new Blocks(client.level));
        if (apart >= 0) cloud.blast(age, apart, back, blast);
        show(id, new Shown(client.level.dimension(), cloud, true));
    }

    /** How old it is, and whether a blast at this place drives it apart from one age on until another; -1 if none does. */
    public static void apart(UUID id, int age, int apart, int back, double[] blast) {
        Shown shown = ACTIVE.get(id);
        if (shown != null && finite(blast)) shown.cloud.blast(age, apart, back, blast);
    }

    /** At its end it thins by itself; before that a new round has taken it away. */
    public static void gone(UUID id) {
        Shown shown = ACTIVE.get(id);
        if (shown != null && shown.cloud.age < shown.cloud.duration - 10) ACTIVE.remove(id);
    }

    /** From a server that does not know of cells: a ball of smoke, through walls as well, for that is how it hides players. */
    public static void apply(int version, int operation, UUID id, double x, double y, double z,
                             double radius, int ageTicks, int durationTicks) {
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> {
            Shown known = id == null ? null : ACTIVE.get(id);
            if (version != VERSION || id == null || operation < START || operation > REMOVE || known != null && known.cells) return;
            if (operation == REMOVE) {
                gone(id);
                return;
            }
            if (client.level == null || !finite(x, y, z, radius) || radius < 2.0 || radius > 13.0
                    || ageTicks < 0 || durationTicks <= 0 || ageTicks >= durationTicks) return;
            if (known != null && operation == SNAPSHOT) {
                known.cloud.age = ageTicks;
                return;
            }
            Blocks blocks = new Blocks(client.level);
            int[] cells = SmokeCells.ball(x, y, z, radius, blocks);
            if (cells.length > 0) show(id, new Shown(client.level.dimension(), new SmokeCloud(new SmokeCells(cells), x, y, z, 0, ageTicks, durationTicks, id.hashCode(), blocks), false));
        });
    }

    private static void show(UUID id, Shown shown) {
        if (!ACTIVE.containsKey(id) && ACTIVE.size() >= MOST) {
            Iterator<UUID> oldest = ACTIVE.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
        ACTIVE.put(id, shown);
    }

    /** A bullet has gone from one place to the other. */
    public static void shot(double x, double y, double z, double toX, double toY, double toZ) {
        for (SmokeCloud cloud : here(Minecraft.getInstance())) cloud.shot(x, y, z, toX, toY, toZ);
    }

    public static void tick(Minecraft client) {
        if (client.level == null) { clear(); return; }
        if (ACTIVE.isEmpty() || client.isPaused()) return;
        Blocks blocks = new Blocks(client.level);
        for (Iterator<Shown> all = ACTIVE.values().iterator(); all.hasNext(); ) {
            Shown shown = all.next();
            shown.cloud.age++;
            if (shown.dimension != client.level.dimension() || shown.cloud.over()) all.remove();
            else if (shown.cloud.age % LOOKS == 0) shown.cloud.look(blocks);
        }
    }

    public static void clear() { ACTIVE.clear(); }

    // ── In the level ──

    public static void collectSubmits(LevelRenderContext context) {
        Minecraft client = Minecraft.getInstance();
        List<SmokeCloud> clouds = here(client);
        if (clouds.isEmpty()) return;
        Camera camera = client.gameRenderer.mainCamera();
        Vec3 eye = camera.position();
        float[] ahead = array(camera.forwardVector());
        float[] up = array(camera.upVector());
        float[] right = {ahead[1] * up[2] - ahead[2] * up[1], ahead[2] * up[0] - ahead[0] * up[2], ahead[0] * up[1] - ahead[1] * up[0]};
        // Without, the puffs stand still. It never makes a smoke thinner.
        boolean drifts = RenderConfig.CS2_EFFECTS_HIGH.get();
        SmokePuffs puffs = new SmokePuffs();
        puffs.build(clouds, client.getDeltaTracker().getGameTimeDeltaPartialTick(true), eye.x, eye.y, eye.z, ahead, sun(client.level, eye), drifts);
        Blocks blocks = new Blocks(client.level);
        float veil = SmokePuffs.veil(SmokePuffs.inside(clouds, blocks, eye.x, eye.y, eye.z));
        if (puffs.count() == 0 && veil < 0.02f) return;
        int light = blocks.light(block(eye.x), block(eye.y), block(eye.z));
        int side = SmokePuffs.side(clouds, eye.x, eye.y, eye.z);
        float time = drifts ? (System.nanoTime() / 1_000_000L % 1_000_000L) * 0.001f : 0.0f;
        context.submitNodeCollector().order(DRAWN).submitCustomGeometry(context.poseStack(), TYPE, (pose, buffer) -> {
            // Behind a full veil nothing of the puffs is seen.
            for (int puff = veil > 0.99f ? puffs.count() : 0; puff < puffs.count(); puff++) {
                int lit = puffs.light(puff);
                puffs.corners(puff, right, up, (x, y, z, u, v, color) -> buffer.addVertex(pose, x, y, z).setColor(color).setUv(u, v)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(lit).setNormal(pose, 0.0f, 1.0f, 0.0f));
            }
            if (veil < 0.02f) return;
            // Right before the eye, but behind what the player holds: this smoke in its light, a little brighter above.
            for (int corner = 0; corner < 4; corner++) {
                float across = corner == 0 || corner == 3 ? -4.0f : 4.0f;
                float above = corner < 2 ? -4.0f : 4.0f;
                buffer.addVertex(pose, 0.80f * ahead[0] + across * right[0] + above * up[0], 0.80f * ahead[1] + across * right[1] + above * up[1], 0.80f * ahead[2] + across * right[2] + above * up[2])
                        .setColor(SmokePuffs.color(side, corner < 2 ? 0.66f : 0.78f, veil)).setUv(PLAIN_U, PLAIN_V)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0.0f, 1.0f, 0.0f);
            }
            // Two puffs so close that one sees them drift by.
            for (int i = 0; i < 2; i++) SmokePuffs.wisp(i, time, right, up, ahead, (x, y, z, u, v, color) -> buffer.addVertex(pose, x, y, z)
                    .setColor(SmokePuffs.color(side, 0.84f, 0.45f * veil)).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0.0f, 1.0f, 0.0f));
        });
    }

    /** Smoke is drawn after what is behind it and before the fires in front of it: within one order the game follows no rule. */
    static final int DRAWN = 1;

    private static int block(double value) { return (int) Math.floor(value); }

    /** The smokes as far as the world is drawn; those of other matches cost nothing. */
    static List<SmokeCloud> here(Minecraft client) {
        if (client.level == null || client.player == null || ACTIVE.isEmpty()) return List.of();
        Vec3 eye = client.gameRenderer.mainCamera().position();
        double far = 16.0 * client.options.getEffectiveRenderDistance() + 32.0;
        List<SmokeCloud> clouds = new ArrayList<>();
        for (Shown shown : ACTIVE.values()) {
            if (shown.dimension == client.level.dimension() && Math.hypot(shown.cloud.x - eye.x, shown.cloud.z - eye.z) < far) clouds.add(shown.cloud);
        }
        return clouds;
    }

    /** Where the sun stands; nothing at night, in a dimension without one, and where no sky is. */
    private static float[] sun(Level level, Vec3 eye) {
        if (!level.dimensionType().hasSkyLight()) return new float[3];
        double angle = Math.toRadians(level.environmentAttributes().getValue(EnvironmentAttributes.SUN_ANGLE, eye));
        double high = Math.cos(angle);
        float strong = (float) Math.clamp(3.0 * high, 0.0, 1.0);
        return new float[]{(float) -Math.sin(angle) * strong, (float) high * strong, 0.0f};
    }

    private static float[] array(org.joml.Vector3fc v) { return new float[]{v.x(), v.y(), v.z()}; }

    /** True when the local camera is inside a smoke and sees nothing else. */
    public static boolean obscured() {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.player.isSpectator()) return false;
        List<SmokeCloud> clouds = here(client);
        if (clouds.isEmpty()) return false;
        Vec3 eye = client.gameRenderer.mainCamera().position();
        for (SmokeCloud cloud : clouds) cloud.at(cloud.age);
        return SmokePuffs.inside(clouds, new Blocks(client.level), eye.x, eye.y, eye.z) > 0.6f;
    }

    /** Smokes that are there and not driven apart. For the dev self-check. */
    public static int activeCount() {
        int count = 0;
        for (Shown shown : ACTIVE.values()) if (shown.cloud.apart < 0 || shown.cloud.age >= shown.cloud.back) count++;
        return count;
    }

    /** All that are known, wherever. For the dev self-check. */
    public static int known() { return ACTIVE.size(); }

    /** Cells of the largest smoke, 0 when there is none. For the dev self-check. */
    public static int largest() { return ACTIVE.values().stream().mapToInt(shown -> shown.cloud.cells.count()).max().orElse(0); }

    private static boolean finite(double... values) {
        for (double value : values) if (!Double.isFinite(value)) return false;
        return true;
    }

    private record Blocks(Level level) implements SmokeCloud.World {
        @Override
        public boolean wall(int x, int y, int z) {
            BlockPos at = new BlockPos(x, y, z);
            var state = level.getBlockState(at);
            return !state.isAir() && state.isCollisionShapeFullBlock(level, at);
        }

        @Override
        public int light(int x, int y, int z) {
            BlockPos at = new BlockPos(x, y, z);
            return LightCoordsUtil.pack(level.getBrightness(LightLayer.BLOCK, at), level.getBrightness(LightLayer.SKY, at));
        }
    }
}
