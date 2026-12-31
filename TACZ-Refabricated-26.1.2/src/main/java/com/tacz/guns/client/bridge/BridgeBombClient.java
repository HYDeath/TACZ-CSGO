package com.tacz.guns.client.bridge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.renderer.item.ThrowableItemRenderer;
import com.tacz.guns.client.renderer.item.drop.DropPose;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.init.ModItems;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Pure visual C4 store. Entries are never inserted into ClientLevel and have no entity IDs. */
public final class BridgeBombClient {
    public static final int STATE_PLANTED = 1;
    public static final int STATE_DEFUSED = 2;
    public static final int STATE_EXPLODED = 3;
    public static final int STATE_CLEARED = 4;
    public static final int STATE_CARRIED = 5;
    public static final int STATE_DROPPED = 6;

    private static final Identifier C4_ID = Identifier.fromNamespaceAndPath("lrtactical", "c4");
    /** Whoever is too far from a dropped C4 to be told of the item sees this picture of it. */
    private static final int ALONE_TICKS = 10;
    private static final RenderType LAMP = RenderTypes.eyes(Identifier.fromNamespaceAndPath("tacz", "textures/misc/c4_light.png"));
    /** The middle of the display in the model c4_geo.json, as the game turns it. */
    private static final Vector3f DISPLAY = new Vector3f(-0.27f, 24.0f - 4.53f, 1.85f).div(16.0f);
    private static final Map<UUID, VisualBomb> ACTIVE = new HashMap<>();
    private static final Map<UUID, Told> LAST = new HashMap<>();
    private static ResourceKey<Level> dimension;

    private BridgeBombClient() {}

    public static void update(UUID roomId, String roundId, int state, int site,
                              double x, double y, double z, int remainingTicks, long revision) {
        update(roomId, roundId, state, site, x, y, z, remainingTicks, revision, null, true);
    }

    public static void update(UUID roomId, String roundId, int state, int site,
                              double x, double y, double z, int remainingTicks, long revision,
                              UUID carrierId) {
        update(roomId, roundId, state, site, x, y, z, remainingTicks, revision, carrierId, true);
    }

    public static void update(UUID roomId, String roundId, int state, int site,
                              double x, double y, double z, int remainingTicks, long revision,
                              UUID carrierId, boolean grounded) {
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> {
            if (client.level == null) return;
            if (state == STATE_EXPLODED) {
                C4ExplosionClient.play(new Vec3(x, y, z));
            }
            if (state == STATE_DEFUSED || state == STATE_CLEARED) {
                stopFuse(client);
            }
            if (state == STATE_CARRIED || state == STATE_DROPPED || state == STATE_PLANTED) {
                // The server tells it from several threads: what is older than the last word about this round is wrong.
                Told last = LAST.get(roomId);
                if (last != null && last.round.equals(roundId) && last.revision > revision) return;
                LAST.put(roomId, new Told(roundId == null ? "" : roundId, revision));
            }
            if (state == STATE_CARRIED) {
                ACTIVE.remove(roomId);
                return;
            }
            if (state == STATE_DROPPED) {
                // On the way while its player left the match: nobody would take it away again.
                if (!CsgoMatchHudState.matchActive()) {
                    ACTIVE.remove(roomId);
                    return;
                }
                VisualBomb current = ACTIVE.get(roomId);
                VisualBomb dropped = new VisualBomb(client.level.dimension(), roundId, site,
                        new Vec3(x, y, z), remainingTicks, revision, true, true);
                if (current != null && current.dropped && current.dimension == dropped.dimension) {
                    dropped.follow(current);
                    dropped.alone = current.alone;
                }
                ACTIVE.put(roomId, dropped);
                dimension = client.level.dimension();
                return;
            }
            if (state != STATE_PLANTED) {
                ACTIVE.remove(roomId);
                return;
            }
            VisualBomb planted = ACTIVE.get(roomId);
            // Not for whoever comes back while it is ticking.
            if ((planted == null || planted.dropped) && roundId != null && !roundId.startsWith("standalone-")
                    && CsgoMatchHudState.matchActive() && !CsgoMatchHudState.bombPlanted()) {
                com.tacz.guns.csgo.client.CsgoMatchMessages.planted(Math.round(remainingTicks / 20.0f));
            }
            ACTIVE.put(roomId, new VisualBomb(client.level.dimension(), roundId, site,
                    new Vec3(x, y, z), remainingTicks, revision, false, grounded));
            dimension = client.level.dimension();
        });
    }

    public static void tick(Minecraft client) {
        if (client.level == null || dimension != client.level.dimension()) {
            clear();
            return;
        }
        ACTIVE.values().forEach(VisualBomb::tick);
        for (VisualBomb bomb : ACTIVE.values()) {
            if (bomb.dropped) bomb.alone = lies(client.level, bomb.position) ? 0 : bomb.alone + 1;
        }
    }

    /** Whether the item itself is near enough to be drawn. */
    private static boolean lies(Level level, Vec3 place) {
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, AABB.ofSize(place, 6.0, 6.0, 6.0))) {
            DropPose pose = DropPose.of(item);
            if (pose != null && pose.stack().getItem() instanceof ThrowableCompatItem type
                    && C4_ID.equals(type.getThrowableId(pose.stack()))) return true;
        }
        return false;
    }

    public static void collectSubmits(LevelRenderContext context) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || ACTIVE.isEmpty()) return;
        Camera view = client.gameRenderer.getMainCamera();
        Vec3 camera = view.position();
        ThrowableItemRenderer renderer = new ThrowableItemRenderer();
        ItemStack stack = ModItems.LRTACTICAL_THROWABLE.createStack(C4_ID);
        BedrockAnimatedModel model = ThrowableItemRenderer.stillModel(stack);
        Identifier texture = renderer.getTextureLocation(stack);
        if (model == null || texture == null) return;

        for (VisualBomb bomb : java.util.List.copyOf(ACTIVE.values())) {
            if (bomb.dimension != client.level.dimension() || bomb.dropped && bomb.alone < ALONE_TICKS) continue;
            PoseStack pose = context.poseStack();
            pose.pushPose();
            Vec3 place = bomb.place(System.nanoTime());
            pose.translate(place.x - camera.x, place.y - camera.y, place.z - camera.z);
            if (bomb.dropped) {
                pose.scale(0.72F, 0.72F, 0.72F);
                pose.translate(0.0, 0.28, 0.0);
            } else {
                pose.mulPose(Axis.YP.rotationDegrees(bomb.site == 0 ? 0.0F : 90.0F));
                pose.translate(0.0, bomb.grounded ? 0.12F : 0.08F, 0.0);
            }
            pose.translate(0.0, 1.5F, 0.0);
            pose.mulPose(Axis.ZP.rotationDegrees(180.0F));
            if (!bomb.dropped) {
                pose.mulPose(Axis.XP.rotationDegrees(45.0F));
                pose.translate(0.0, 5.0F / 16.0F, 0.0);
            }
            model.submit(pose, ItemDisplayContext.GROUND, context.submitNodeCollector(),
                    RenderTypes.entityCutout(texture), 15728880, OverlayTexture.NO_OVERLAY);
            Vector3f lamp = new Vector3f(DISPLAY);
            pose.last().pose().transformPosition(lamp);
            pose.popPose();
            if (!bomb.dropped) light(context, client, view, new Matrix4f(pose.last().pose()).invert().transformPosition(lamp), C4Light.at(bomb.millisLeft()));
            model.cleanAnimationTransform();
        }
    }

    /** @param at the display, from the eye */
    private static void light(LevelRenderContext context, Minecraft client, Camera view, Vector3f at, float strength) {
        if (strength <= 0.02f) return;
        float away = at.length();
        // In front of the case, and from afar still a point.
        at.mul(Math.max(0.0f, 1.0f - 0.05f / Math.max(0.05f, away)));
        float half = 0.13f + 0.006f * Math.min(away, 40.0f);
        Vector3f up = new Vector3f(view.upVector());
        Vector3f right = new Vector3f(view.forwardVector()).cross(up);
        Vec3 eye = view.position();
        boolean hidden = SmokePuffs.between(SmokeVisualStore.here(client), eye.x, eye.y, eye.z, eye.x + at.x, eye.y + at.y, eye.z + at.z);
        int order = hidden ? SmokeVisualStore.DRAWN - 1 : SmokeVisualStore.DRAWN + 1;
        context.submitNodeCollector().order(order).submitCustomGeometry(context.poseStack(), LAMP, (pose, buffer) -> {
            for (int part = 0; part < 2; part++) {
                float size = part == 0 ? half : half * 0.45f;
                int color = Math.round(255 * strength) << 24 | (part == 0 ? 0xFF2A1C : 0xFFC9BE);
                for (int corner = 0; corner < 4; corner++) {
                    float across = corner == 0 || corner == 3 ? -1.0f : 1.0f;
                    float above = corner < 2 ? -1.0f : 1.0f;
                    buffer.addVertex(pose, at.x + size * (across * right.x + above * up.x), at.y + size * (across * right.y + above * up.y), at.z + size * (across * right.z + above * up.z))
                            .setColor(color).setUv(across * 0.5f + 0.5f, 0.5f - above * 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(15728880).setNormal(pose, 0.0f, 1.0f, 0.0f);
                }
            }
        });
    }

    /** Where the dropped or planted C4 is now; the server tells it only to those who may see it. */
    public static boolean lying(Vector3d out) {
        VisualBomb bomb = first();
        if (bomb == null) return false;
        Vec3 place = bomb.place(System.nanoTime());
        out.set(place.x, place.y, place.z);
        return true;
    }

    public static boolean isDropped() {
        VisualBomb bomb = first();
        return bomb != null && bomb.dropped;
    }

    /** The bomb of the match, not one that somebody planted outside of it. */
    private static VisualBomb first() {
        if (ACTIVE.isEmpty()) return null;
        Minecraft client = Minecraft.getInstance();
        for (VisualBomb bomb : ACTIVE.values()) {
            if (client.level != null && bomb.dimension == client.level.dimension() && !bomb.roundId.startsWith("standalone-")) return bomb;
        }
        return null;
    }

    private record Told(String round, long revision) {}

    public static boolean canHoldDefuse(LocalPlayer player) {
        if (player == null || player.isSpectator() || player.getHealth() <= 0.0f) return false;
        if (CsgoMatchHudState.matchActive() && !CsgoMatchHudState.isCounterTerrorist(player.getUUID())) {
            return false;
        }
        for (VisualBomb bomb : ACTIVE.values()) {
            // The server lets nobody in a match touch what was planted outside of it.
            if (bomb.dropped || CsgoMatchHudState.matchActive() && bomb.roundId.startsWith("standalone-")) continue;
            if (bomb.position.distanceToSqr(player.position()) <= 4.0) return true;
        }
        return false;
    }

    private static void stopFuse(Minecraft client) {
        if (client.getSoundManager() == null) return;
        for (String name : new String[]{"csgo.c4_fuse", "csgo.c4_beep", "csgo.c4_last", "csgo.c4_explode"}) {
            client.getSoundManager().stop(Identifier.fromNamespaceAndPath("tacz", name), SoundSource.MASTER);
        }
    }

    public static void clear() {
        ACTIVE.clear();
        LAST.clear();
        dimension = null;
    }

    private static final class VisualBomb {
        private final ResourceKey<Level> dimension;
        private final String roundId;
        private final int site;
        private final Vec3 position;
        private final long revision;
        private final boolean dropped;
        /** Ticks without the item it stands for. */
        private int alone;
        private final boolean grounded;
        private int remainingTicks;
        /** In milliseconds from when this position came. */
        private final long endsIn;
        private final long told = System.nanoTime();
        /** Where it was when this position came, and how long it takes from there. */
        private Vec3 before;
        private long takes;

        private VisualBomb(ResourceKey<Level> dimension, String roundId, int site,
                           Vec3 position, int remainingTicks, long revision, boolean dropped,
                           boolean grounded) {
            this.dimension = dimension;
            this.roundId = roundId == null ? "" : roundId;
            this.site = site;
            this.position = position;
            this.remainingTicks = remainingTicks;
            this.endsIn = remainingTicks * 50L;
            this.revision = revision;
            this.dropped = dropped;
            this.grounded = grounded;
        }

        private long millisLeft() { return Math.max(0L, endsIn - (System.nanoTime() - told) / 1_000_000L); }

        private void tick() {
            if (remainingTicks > 0) remainingTicks--;
        }

        /** A falling C4 comes in steps; it moves on from where it was seen, as long as the last step took. */
        private void follow(VisualBomb last) {
            Vec3 from = last.place(told);
            if (from.distanceToSqr(position) < 1.0e-6 || from.distanceToSqr(position) > 256.0) return;
            before = from;
            takes = Math.clamp(told - last.told, 50_000_000L, 500_000_000L);
        }

        private Vec3 place(long now) {
            if (before == null) return position;
            if (now - told >= takes) {
                before = null;
                return position;
            }
            return before.lerp(position, (now - told) / (double) takes);
        }
    }
}
