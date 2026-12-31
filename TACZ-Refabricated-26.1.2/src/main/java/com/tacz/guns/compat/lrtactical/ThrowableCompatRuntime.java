package com.tacz.guns.compat.lrtactical;

import com.tacz.guns.entity.ThrowableCompatEntity;
import com.tacz.guns.network.NetworkHandler;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public final class ThrowableCompatRuntime {
    private static final int SMOKE_RELEASE_TICKS = 40;

    private ThrowableCompatRuntime() {}

    public static void throwItem(Player player, ItemStack stack, ThrowableCompatData index, int elapsedTicks) {
        float speed = ThrowForce.speed(elapsedTicks > 0);
        if (player.isCrouching()) speed *= 0.5f;
        throwItem(player, stack, index, elapsedTicks, speed, player.getXRot(), player.getYRot());
    }

    /** @param speed in blocks a tick, as the client worked it out from the button and the crouch */
    static void throwItem(Player player, ItemStack stack, ThrowableCompatData index, int elapsedTicks,
                          float speed, float xRot, float yRot) {
        if (!(player.level() instanceof ServerLevel level) || !(stack.getItem() instanceof ThrowableCompatItem item)) return;
        var id = item.getThrowableId(stack);
        if (id == null || index != CommonAssetsManagerAccessor.getThrowable(id)) return;

        int fuse = effectiveFuse(index, elapsedTicks);
        if ("lrtactical:sticky".equals(index.type())) {
            if (player.level().isClientSide()) return;
            if (!player.getAbilities().instabuild) stack.shrink(1);
            return;
        }
        ThrowableCompatEntity projectile = new ThrowableCompatEntity(level, player, id, index, fuse);
        projectile.shootFromRotation(player, xRot, yRot, 0.0f, speed, 0.0f);
        level.addFreshEntity(projectile);

        if (!player.getAbilities().instabuild) stack.shrink(1);
        if (index.data().cooldownCategory() != null) {
            player.getCooldowns().addCooldown(index.data().cooldownCategory(), index.data().cooldown());
        } else {
            player.getCooldowns().addCooldown(stack, index.data().cooldown());
        }
    }

    /**
     * 无 MOD 服务端（Folia+Bridge）下的客户端侧投掷：
     * 生成一个仅本地可见的 {@link ThrowableCompatEntity}（不同步到服务端），
     * 再向 Bridge 发 C2S 包 {@link ClientMessageThrow} 让服务端在估算落点处
     * 执行伤害/效果。
     *
     * <p>调用方已确认 {@code level.isClientSide()} 为 true。
     */
    @Environment(EnvType.CLIENT)
    public static void throwItemClient(LocalPlayer player, ItemStack stack,
                                       ThrowableCompatData index, float speed) {
        if (!(stack.getItem() instanceof ThrowableCompatItem item)) return;
        var id = item.getThrowableId(stack);
        if (id == null) return;

        int fuse = effectiveFuse(index, 0);
        // CS2 throws as far from a crouch, and in a match the server reads the throw strength from this speed.
        boolean crouched = player.isCrouching() && !com.tacz.guns.cs2data.Cs2Match.active;
        if (crouched) speed *= 0.5f;

        // Bridge owns the authoritative projectile and broadcasts its trajectory. The client
        // only consumes that state, so creating a local prediction here would render a duplicate.
        if (!player.getAbilities().instabuild) stack.shrink(1);
        if (index.data().cooldownCategory() != null) {
            player.getCooldowns().addCooldown(index.data().cooldownCategory(), index.data().cooldown());
        } else {
            player.getCooldowns().addCooldown(stack, index.data().cooldown());
        }

        // ── 计算传给 Bridge 的伤害/效果参数 ──────────────────────────────────
        String type          = index.type() != null ? index.type() : "lrtactical:explode";
        float  radius        = 5.5f;
        float  damage        = 0.0f;
        int    effectDuration= 0;

        if (("lrtactical:explode".equals(type) || "lrtactical:sticky".equals(type))
                && index.data().explode() != null) {
            radius = index.data().explode().radius();
            damage = (float) index.data().explode().damage();
        } else if ("lrtactical:stun".equals(type) && index.data().stun() != null) {
            radius = (float) index.data().stun().radius();
            effectDuration = index.data().stun().blind().maxDuration();
        }
        float gravity = (float) index.data().entity().gravity();

        // 向 Bridge 发 C2S 包，让服务端在估算落点处执行伤害/效果
        NetworkHandler.sendToServer(new ClientMessageThrow(
                id.toString(), fuse, speed,
                player.getYRot(), player.getXRot(), crouched,
                type, radius, damage, effectDuration, gravity));
    }

    private static int effectiveFuse(ThrowableCompatData index, int elapsedTicks) {
        int fuse = index.data().entity().lifeTime();
        if (index.data().cookable()) {
            fuse = Math.max(1, fuse - Math.max(0, elapsedTicks - index.data().prepareTime()));
        }
        return "lrtactical:smoke".equals(index.type())
                ? Math.min(fuse, SMOKE_RELEASE_TICKS) : fuse;
    }

    private static final class CommonAssetsManagerAccessor {
        private static ThrowableCompatData getThrowable(net.minecraft.resources.Identifier id) {
            return com.tacz.guns.resource.CommonAssetsManager.get().getThrowableIndex(id);
        }
    }
}

