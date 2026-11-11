package com.tacz.guns.client.particle;

import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.init.ModBlocks;
import com.tacz.guns.particles.BulletHoleOption;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Author: Forked from MrCrayfish, continued by Timeless devs
 */
public class BulletHoleParticle extends SingleQuadParticle {
    private final Direction direction;
    private final BlockPos pos;
    private int uOffset;
    private int vOffset;
    private float textureDensity;

    public BulletHoleParticle(ClientLevel world, double x, double y, double z, Direction direction, BlockPos pos, String ammoId, String gunId, String gunDisplayId) {
        // 26.1.2: TextureSheetParticle 移除, SingleQuadParticle 构造需直接传入 sprite
        super(world, x, y, z, getSpriteFor(pos));
        this.setSprite(getSpriteFor(pos));
        this.direction = direction;
        this.pos = pos;
        this.lifetime = this.getLifetimeFromConfig(world);
        this.hasPhysics = false;
        this.gravity = 0.0F;
        this.quadSize = 0.05F;

        BlockState state = world.getBlockState(pos);
        if (state.is(ModBlocks.TARGET) || shouldRemove()) {
            this.remove();
        }
        this.alpha = 0.9F;
    }

    private int getLifetimeFromConfig(ClientLevel world) {
        int configLife = RenderConfig.BULLET_HOLE_PARTICLE_LIFE.get();
        if (configLife <= 1) {
            return configLife;
        }
        return configLife + world.getRandom().nextInt(configLife / 2);
    }

    @Override
    protected void setSprite(TextureAtlasSprite sprite) {
        super.setSprite(sprite);
        this.uOffset = this.random.nextInt(16);
        this.vOffset = this.random.nextInt(16);
        // 材质应该都是方形
        this.textureDensity = (sprite.getU1() - sprite.getU0()) / 16.0F;
    }

    private static TextureAtlasSprite getSpriteFor(BlockPos pos) {
        Minecraft minecraft = Minecraft.getInstance();
        Level world = minecraft.level;
        if (world != null) {
            BlockState state = world.getBlockState(pos);
            return minecraft.getModelManager().getBlockStateModelSet().getParticleMaterial(state).sprite();
        }
        return Minecraft.getInstance().getAtlasManager().get(new net.minecraft.client.resources.model.sprite.SpriteId(TextureAtlas.LOCATION_BLOCKS, MissingTextureAtlasSprite.getLocation()));
    }

    @Override
    protected float getU0() {
        return this.sprite.getU0() + this.uOffset * this.textureDensity;
    }

    @Override
    protected float getV0() {
        return this.sprite.getV0() + this.vOffset * this.textureDensity;
    }

    @Override
    protected float getU1() {
        return this.getU0() + this.textureDensity;
    }

    @Override
    protected float getV1() {
        return this.getV0() + this.textureDensity;
    }

    @Override
    public void tick() {
        super.tick();
        if (shouldRemove()) {
            this.remove();
        }
    }

    @Override
    public void extract(QuadParticleRenderState state, Camera renderInfo, float partialTicks) {
        // 26.1.2: 粒子渲染改为提交制。弹孔仍按方块面朝向绘制，亮度/颜色/透明度随寿命衰减
        int light = 15;
        float colorPercent = 1.0f;
        double configuredThreshold = RenderConfig.BULLET_HOLE_PARTICLE_FADE_THRESHOLD.get() * this.lifetime;
        double fadeStart = Mth.clamp(configuredThreshold, 0.0, Math.max(this.lifetime - 1.0, 0.0));
        double fadeDuration = Math.max(1.0, this.lifetime - fadeStart);
        float fade = Mth.clamp(1.0f - (float) (Math.max(this.age - fadeStart, 0.0) / fadeDuration), 0.0f, 1.0f);

        Vec3 view = renderInfo.position();
        double epsilon = 0.003;
        double offsetX = this.direction.getStepX() * epsilon;
        double offsetY = this.direction.getStepY() * epsilon;
        double offsetZ = this.direction.getStepZ() * epsilon;
        float particleX = (float) (Mth.lerp(partialTicks, this.xo, this.x) + offsetX - view.x());
        float particleY = (float) (Mth.lerp(partialTicks, this.yo, this.y) + offsetY - view.y());
        float particleZ = (float) (Mth.lerp(partialTicks, this.zo, this.z) + offsetZ - view.z());
        Quaternionf quaternion = new Quaternionf().rotationTo(
                new Vector3f(0.0f, 0.0f, 1.0f),
                new Vector3f(direction.getStepX(), direction.getStepY(), direction.getStepZ())
        );
        // 方块面法向朝上原型旋转到面朝向, 再略微偏移防 z-fight
        state.add(getLayer(),
                particleX, particleY, particleZ,
                quaternion.x, quaternion.y, quaternion.z, quaternion.w,
                this.getQuadSize(partialTicks),
                this.getU0(), this.getU1(), this.getV0(), this.getV1(),
                net.minecraft.util.ARGB.colorFromFloat(this.alpha * fade, this.rCol * colorPercent, this.gCol * colorPercent, this.bCol * colorPercent),
                LightCoordsUtil.pack(light, light));
    }

    @Override
    protected Layer getLayer() {
        return Layer.TRANSLUCENT_TERRAIN;
    }

    private boolean shouldRemove() {
        return this.level.getBlockState(this.pos).isAir();
    }

    @Environment(EnvType.CLIENT)
    public static class Provider implements ParticleProvider<BulletHoleOption> {
        public Provider() {
        }

        @Override
        public BulletHoleParticle createParticle(@NotNull BulletHoleOption option, @NotNull ClientLevel world, double x, double y, double z, double pXSpeed, double pYSpeed, double pZSpeed, @NotNull net.minecraft.util.RandomSource randomSource) {
            BulletHoleParticle particle = new BulletHoleParticle(world, x, y, z, option.getDirection(), option.getPos(), option.getAmmoId(), option.getGunId(), option.getGunDisplayId());
            return particle;
        }
    }
}
