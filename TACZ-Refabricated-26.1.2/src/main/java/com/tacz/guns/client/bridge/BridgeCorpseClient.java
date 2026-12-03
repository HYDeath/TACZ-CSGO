package com.tacz.guns.client.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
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

/** Grounded death marker using the victim's player skin. Not an entity, so spectate cannot possess it. */
public final class BridgeCorpseClient {
    private static final int ADD = 1;
    private static final int CLEAR = 2;
    private static final int LIGHT = 15728880;
    private static final int MAX_MARKERS = 64;
    private static final List<Marker> ACTIVE = new ArrayList<>();
    private static final Map<UUID, Identifier> SKINS = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> SLIM = new ConcurrentHashMap<>();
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
            resolveSkin(victimId);
            ACTIVE.add(new Marker(roomId, roundId == null ? "" : roundId, victimId,
                    new Vec3(x, y, z), yaw, dimension));
        });
    }

    public static void clear() {
        ACTIVE.clear();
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
            Identifier skin = resolveSkin(marker.victimId);
            boolean slimArms = Boolean.TRUE.equals(SLIM.get(marker.victimId));
            PlayerModel model = slimArms ? slim : wide;
            poseAsCorpse(model);
            pose.pushPose();
            pose.translate(marker.position.x - camera.x, marker.position.y - camera.y + 0.12,
                    marker.position.z - camera.z);
            pose.mulPose(Axis.YP.rotationDegrees(-marker.yaw));
            pose.mulPose(Axis.XP.rotationDegrees(90.0F));
            pose.translate(0.0, 0.0, -0.08);
            submitBody(model, pose, context, skin);
            pose.popPose();
        }
    }

    private static Identifier resolveSkin(UUID victimId) {
        Minecraft client = Minecraft.getInstance();
        if (client.level != null && client.level.getPlayerByUUID(victimId) instanceof AbstractClientPlayer player) {
            cacheSkin(victimId, player.getSkin());
            return player.getSkin().body().texturePath();
        }
        if (client.getConnection() != null) {
            var info = client.getConnection().getPlayerInfo(victimId);
            if (info != null) {
                cacheSkin(victimId, info.getSkin());
                return info.getSkin().body().texturePath();
            }
        }
        Identifier cached = SKINS.get(victimId);
        if (cached != null) return cached;
        GameProfile profile = new GameProfile(victimId, "Player");
        client.getSkinManager().get(profile).thenAccept(opt ->
                opt.ifPresent(skin -> cacheSkin(victimId, skin)));
        PlayerSkin fallback = DefaultPlayerSkin.get(profile);
        cacheSkin(victimId, fallback);
        return fallback.body().texturePath();
    }

    private static void cacheSkin(UUID victimId, PlayerSkin skin) {
        if (skin == null || victimId == null) return;
        SKINS.put(victimId, skin.body().texturePath());
        SLIM.put(victimId, skin.model() == PlayerModelType.SLIM);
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
        syncOverlay(model.hat, model.head);
        syncOverlay(model.jacket, model.body);
        syncOverlay(model.rightSleeve, model.rightArm);
        syncOverlay(model.leftSleeve, model.leftArm);
        syncOverlay(model.rightPants, model.rightLeg);
        syncOverlay(model.leftPants, model.leftLeg);
    }

    private static void syncOverlay(ModelPart overlay, ModelPart source) {
        overlay.loadPose(source.storePose());
        overlay.visible = true;
    }

    private static void reset(ModelPart part) {
        part.resetPose();
        part.visible = true;
    }

    private static void submitBody(PlayerModel model, PoseStack pose, LevelRenderContext context, Identifier skin) {
        var collector = context.submitNodeCollector();
        var type = RenderTypes.entityTranslucent(skin);
        submit(collector, pose, type, model.head);
        submit(collector, pose, type, model.hat);
        submit(collector, pose, type, model.body);
        submit(collector, pose, type, model.jacket);
        submit(collector, pose, type, model.rightArm);
        submit(collector, pose, type, model.leftArm);
        submit(collector, pose, type, model.rightSleeve);
        submit(collector, pose, type, model.leftSleeve);
        submit(collector, pose, type, model.rightLeg);
        submit(collector, pose, type, model.leftLeg);
        submit(collector, pose, type, model.rightPants);
        submit(collector, pose, type, model.leftPants);
    }

    private static void submit(net.minecraft.client.renderer.SubmitNodeCollector collector, PoseStack pose,
                               net.minecraft.client.renderer.rendertype.RenderType type, ModelPart part) {
        if (part == null || !part.visible) return;
        collector.submitModelPart(part, pose, type, LIGHT, OverlayTexture.NO_OVERLAY, null);
    }

    private record Marker(UUID roomId, String roundId, UUID victimId, Vec3 position, float yaw,
                          ResourceKey<Level> dimension) {}
}
