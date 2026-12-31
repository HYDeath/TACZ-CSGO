package com.tacz.guns.compat.lrtactical;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.resource.CommonAssetsManager;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.UseCooldown;

import java.util.Optional;

/**
 * C2S — 客户端在{@link ThrowableCompatItem#releaseUsing}（client-side 分支）时
 * 向服务端报告本次投掷参数，让 Bridge 在 Folia 侧执行服务端伤害/效果。
 *
 * <p>Channel: {@code tacz:c2s_lrtactical_throw}
 *
 * <p>Payload 顺序（FriendlyByteBuf）:
 * <ol>
 *   <li>String throwableId  — e.g. "lrtactical:he_grenade"</li>
 *   <li>VarInt fuse         — 点火后剩余 tick 数</li>
 *   <li>Float  speed        — 抛出速度（blocks/tick）</li>
 *   <li>Float  yRot         — 玩家偏航角（度）</li>
 *   <li>Float  xRot         — 玩家俯仰角（度）</li>
 *   <li>Boolean crouching   — 蹲下时速度×0.5</li>
 *   <li>String type         — "lrtactical:explode" / "lrtactical:smoke" / "lrtactical:stun"</li>
 *   <li>Float  radius       — 爆炸/眩晕半径（blocks）</li>
 *   <li>Float  damage       — 爆炸伤害 half-hearts（烟/闪=0）</li>
 *   <li>VarInt effectDuration — 眩晕/失明 ticks（爆炸/烟=0）</li>
 *   <li>Float  gravity      — 实体每 tick 下落加速度（blocks/tick²）</li>
 * </ol>
 */
public final class ClientMessageThrow implements FabricPacket {
    public static final PacketType<ClientMessageThrow> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_lrtactical_throw"),
            ClientMessageThrow::new);

    final String throwableId;
    final int    fuse;
    final float  speed;
    final float  yRot;
    final float  xRot;
    final boolean crouching;
    final String type;
    final float  radius;
    final float  damage;
    final int    effectDuration;
    final float  gravity;

    public ClientMessageThrow(String throwableId, int fuse, float speed,
                              float yRot, float xRot, boolean crouching,
                              String type, float radius, float damage,
                              int effectDuration, float gravity) {
        this.throwableId    = throwableId;
        this.fuse           = fuse;
        this.speed          = speed;
        this.yRot           = yRot;
        this.xRot           = xRot;
        this.crouching      = crouching;
        this.type           = type;
        this.radius         = radius;
        this.damage         = damage;
        this.effectDuration = effectDuration;
        this.gravity        = gravity;
    }

    public ClientMessageThrow(FriendlyByteBuf buf) {
        this(buf.readUtf(), buf.readVarInt(), buf.readFloat(),
             buf.readFloat(), buf.readFloat(), buf.readBoolean(),
             buf.readUtf(), buf.readFloat(), buf.readFloat(),
             buf.readVarInt(), buf.readFloat());
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(throwableId);
        buf.writeVarInt(fuse);
        buf.writeFloat(speed);
        buf.writeFloat(yRot);
        buf.writeFloat(xRot);
        buf.writeBoolean(crouching);
        buf.writeUtf(type);
        buf.writeFloat(radius);
        buf.writeFloat(damage);
        buf.writeVarInt(effectDuration);
        buf.writeFloat(gravity);
    }

    @Override
    public PacketType<?> getType() { return TYPE; }

    /**
     * Singleplayer and Fabric servers: the grenade flies from here. The click is taken before the game would use
     * the item, so nothing else on the server ever hears of the throw. Damage, radius and fuse are the server's own.
     */
    public void handle(ServerPlayer player, PacketSender responseSender) {
        ItemStack stack = player.getMainHandItem();
        ThrowableCompatData index = stack.getItem() instanceof ThrowableCompatItem item
                && throwableId.equals(String.valueOf(item.getThrowableId(stack)))
                ? CommonAssetsManager.get().getThrowableIndex(item.getThrowableId(stack)) : null;
        if (index == null || player.isSpectator() || !player.isAlive() || coolingDown(player, stack, index)
                || !Float.isFinite(speed) || !Float.isFinite(xRot) || !Float.isFinite(yRot)) {
            // The client has already taken one out of its hand.
            player.inventoryMenu.sendAllDataToRemote();
            return;
        }
        ThrowableCompatRuntime.throwItem(player, stack, index, 0, Math.clamp(speed, ThrowForce.RIGHT * 0.5f, ThrowForce.LEFT),
                Math.clamp(xRot, -90.0f, 90.0f), yRot);
    }

    /** The client counts in milliseconds and may be ahead of a slow server: a quarter of the time is let pass. */
    private static boolean coolingDown(ServerPlayer player, ItemStack stack, ThrowableCompatData index) {
        ItemStack asked = stack;
        if (index.data().cooldownCategory() != null) {
            // The cooldown is kept under the category, and the game looks it up by what the stack says about itself.
            asked = stack.copyWithCount(1);
            asked.set(DataComponents.USE_COOLDOWN, new UseCooldown(1.0f, Optional.of(index.data().cooldownCategory())));
        }
        return player.getCooldowns().getCooldownPercent(asked, 0.0f) > 0.25f;
    }
}
