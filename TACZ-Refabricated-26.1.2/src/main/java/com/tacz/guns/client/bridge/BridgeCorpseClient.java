package com.tacz.guns.client.bridge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Grounded death marker using the victim's player skin. Not an entity, so spectate cannot possess it. */
public final class BridgeCorpseClient {
    private static final int ADD = 1;
    private static final int CLEAR = 2;
    private static final int LIGHT = 15728880;
    private static final int MAX_MARKERS = 64;
    private static final List<Marker> ACTIVE = new ArrayList<>();
    /**
     * 见过的玩家各自的皮肤从哪里取。存的是取法，不是当时的皮肤：下载慢的皮肤，人走了以后到了也用得上。
     *
     * <p>必须趁人还在的时候记下。比赛里躲在墙后、烟里的对手会被服务端对你隐藏，连玩家列表里也没有；
     * 尸体消息只带编号，那时再查就只有默认皮肤了。</p>
     */
    private static final Map<UUID, Supplier<PlayerSkin>> SEEN = new ConcurrentHashMap<>();
    private static int ticksUntilRemember;
    private static PlayerModel wideModel;
    private static PlayerModel slimModel;

    private BridgeCorpseClient() {}

    public static void apply(int protocol, int operation, UUID roomId, String roundId, UUID victimId,
                             double x, double y, double z, float yaw) {
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> {
            if (protocol != 1 || roomId == null) return;
            if (operation == CLEAR) {
                ACTIVE.removeIf(marker -> marker.roomId.equals(roomId)
                        && (roundId == null || roundId.isBlank() || roundId.equals(marker.roundId)));
                return;
            }
            if (operation != ADD || victimId == null) return;
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || !Float.isFinite(yaw)) return;
            ACTIVE.removeIf(marker -> marker.victimId.equals(victimId) && marker.roomId.equals(roomId));
            while (ACTIVE.size() >= MAX_MARKERS) ACTIVE.remove(0);
            ResourceKey<Level> dimension = client.level == null ? null : client.level.dimension();
            rememberPlayers();
            ACTIVE.add(new Marker(roomId, roundId == null ? "" : roundId, victimId,
                    new Vec3(x, y, z), yaw, dimension));
        });
    }

    public static void clear() {
        ACTIVE.clear();
        SEEN.clear();
    }

    /** 每个客户端刻调用，每秒记一次。 */
    public static void tick() {
        if (--ticksUntilRemember <= 0) {
            ticksUntilRemember = 20;
            rememberPlayers();
        }
    }

    private static void rememberPlayers() {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            for (PlayerInfo info : connection.getOnlinePlayers()) {
                SEEN.put(info.getProfile().id(), info::getSkin);
            }
        }
    }

    public static void collectSubmits(LevelRenderContext context) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || ACTIVE.isEmpty()) return;
        PlayerModel wide = wideModel();
        PlayerModel slim = slimModel();
        if (wide == null || slim == null) return;
        Vec3 camera = client.gameRenderer.getMainCamera().position();
        PoseStack pose = context.poseStack();
        for (Marker marker : List.copyOf(ACTIVE)) {
            if (marker.dimension != null && marker.dimension != client.level.dimension()) continue;
            PlayerSkin skin = resolveSkin(marker.victimId);
            PlayerModel model = skin.model() == PlayerModelType.SLIM ? slim : wide;
            poseAsCorpse(model);
            pose.pushPose();
            pose.translate(marker.position.x - camera.x, marker.position.y - camera.y + 0.12,
                    marker.position.z - camera.z);
            pose.mulPose(Axis.YP.rotationDegrees(-marker.yaw));
            pose.mulPose(Axis.XP.rotationDegrees(90.0F));
            pose.translate(0.0, 0.0, -0.08);
            submitBody(model, pose, context, skin.body().texturePath());
            pose.popPose();
        }
    }

    private static PlayerSkin resolveSkin(UUID victimId) {
        Minecraft client = Minecraft.getInstance();
        if (client.level != null && client.level.getPlayerByUUID(victimId) instanceof AbstractClientPlayer player) {
            return player.getSkin();
        }
        Supplier<PlayerSkin> seen = SEEN.get(victimId);
        return seen != null ? seen.get() : DefaultPlayerSkin.get(victimId);
    }

    private static PlayerModel wideModel() {
        if (wideModel == null) wideModel = bake(ModelLayers.PLAYER, false);
        return wideModel;
    }

    private static PlayerModel slimModel() {
        if (slimModel == null) slimModel = bake(ModelLayers.PLAYER_SLIM, true);
        return slimModel;
    }

    private static PlayerModel bake(net.minecraft.client.model.geom.ModelLayerLocation layer, boolean slim) {
        var models = Minecraft.getInstance().getEntityModels();
        if (models == null) return null;
        return new PlayerModel(models.bakeLayer(layer), slim);
    }

    private static void poseAsCorpse(PlayerModel model) {
        reset(model.head);
        reset(model.hat);
        reset(model.body);
        reset(model.jacket);
        reset(model.rightArm);
        reset(model.leftArm);
        reset(model.rightSleeve);
        reset(model.leftSleeve);
        reset(model.rightLeg);
        reset(model.leftLeg);
        reset(model.rightPants);
        reset(model.leftPants);
        model.rightArm.xRot = 0.16F;
        model.leftArm.xRot = 0.10F;
        model.rightArm.zRot = 0.20F;
        model.leftArm.zRot = -0.14F;
        model.rightLeg.xRot = 0.04F;
        model.leftLeg.xRot = -0.03F;
    }

    private static void reset(ModelPart part) {
        part.resetPose();
        part.visible = true;
    }

    /** The second layer of the skin hangs on the parts and is drawn with them. */
    private static void submitBody(PlayerModel model, PoseStack pose, LevelRenderContext context, Identifier skin) {
        var collector = context.submitNodeCollector();
        var type = RenderTypes.entityTranslucent(skin);
        submit(collector, pose, type, model.head);
        submit(collector, pose, type, model.body);
        submit(collector, pose, type, model.rightArm);
        submit(collector, pose, type, model.leftArm);
        submit(collector, pose, type, model.rightLeg);
        submit(collector, pose, type, model.leftLeg);
    }

    private static void submit(net.minecraft.client.renderer.SubmitNodeCollector collector, PoseStack pose,
                               net.minecraft.client.renderer.rendertype.RenderType type, ModelPart part) {
        if (part == null || !part.visible) return;
        collector.submitModelPart(part, pose, type, LIGHT, OverlayTexture.NO_OVERLAY, null);
    }

    private record Marker(UUID roomId, String roundId, UUID victimId, Vec3 position, float yaw,
                          ResourceKey<Level> dimension) {}
}
