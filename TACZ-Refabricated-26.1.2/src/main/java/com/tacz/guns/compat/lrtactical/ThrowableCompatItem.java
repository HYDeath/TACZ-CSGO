package com.tacz.guns.compat.lrtactical;

import cn.sh1rocu.tacz.api.extension.IItem;
import cn.sh1rocu.tacz.util.ItemNbt;
import cn.sh1rocu.tacz.compat.fabric.BuiltinItemRendererRegistry;
import com.tacz.guns.client.renderer.item.ThrowableItemRenderer;
import com.tacz.guns.resource.CommonAssetsManager;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;

public final class ThrowableCompatItem extends Item implements IItem {
    public static final Identifier C4_ID = Identifier.parse("lrtactical:c4");
    public static final Identifier LEGACY_C4_ID = Identifier.parse("lrtactical:test_c4");
    public static final String THROWABLE_ID_TAG = "LRTacticalThrowableId";
    public static final String UPSTREAM_THROWABLE_ID_TAG = "ThrowableId";

    public ThrowableCompatItem(Properties properties) {
        super(properties.stacksTo(64));
    }

    public Identifier getThrowableId(ItemStack stack) {
        var tag = ItemNbt.readTag(stack);
        if (tag == null) return null;
        String raw = tag.getStringOr(THROWABLE_ID_TAG, "");
        if (raw.isBlank()) raw = tag.getStringOr(UPSTREAM_THROWABLE_ID_TAG, "");
        Identifier id = Identifier.tryParse(raw);
        return LEGACY_C4_ID.equals(id) ? C4_ID : id;
    }

    public void setThrowableId(ItemStack stack, Identifier id) {
        if (id != null) {
            Identifier canonical = LEGACY_C4_ID.equals(id) ? C4_ID : id;
            CustomData.update(DataComponents.CUSTOM_DATA, stack,
                    tag -> tag.putString(THROWABLE_ID_TAG, canonical.toString()));
        }
    }

    public ItemStack createStack(Identifier id) {
        ItemStack stack = new ItemStack(this);
        setThrowableId(stack, id);
        return stack;
    }

    @Override
    public BuiltinItemRendererRegistry.DynamicItemRenderer getCustomRenderer() {
        return new ThrowableItemRenderer();
    }

    @Override
    public int getDefaultMaxStackSize() {
        return 64;
    }

    @Override
    public Component getName(ItemStack stack) {
        ThrowableCompatData index = CommonAssetsManager.get().getThrowableIndex(getThrowableId(stack));
        return index != null && index.name() != null && !index.name().isBlank()
                ? Component.translatable(index.name())
                : Component.translatable("item.lrtactical.throwable");
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        // The arm up and back, as for a trident.
        return ItemUseAnimation.TRIDENT;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72_000;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.FAIL;
        if (level.isClientSide() && (com.tacz.guns.csgo.client.CsgoMatchHudState.freezeLocked()
                || com.tacz.guns.client.input.BombDefuseClient.isHolding()
                || com.tacz.guns.client.input.BombPlantClient.isHolding())) {
            return InteractionResult.FAIL;
        }
        ItemStack stack = player.getItemInHand(hand);
        ThrowableCompatData index = CommonAssetsManager.get().getThrowableIndex(getThrowableId(stack));
        if (index == null) return InteractionResult.FAIL;
        if (player.getCooldowns().isOnCooldown(stack)) return InteractionResult.FAIL;
        return InteractionResult.FAIL;
    }

    @Override
    public boolean releaseUsing(ItemStack stack, Level level, LivingEntity entity, int remainingTicks) {
        if (!(entity instanceof Player player)) return false;
        ThrowableCompatData index = CommonAssetsManager.get().getThrowableIndex(getThrowableId(stack));
        if (index == null) return false;
        int elapsed = getUseDuration(stack, entity) - remainingTicks;
        if ("lrtactical:sticky".equals(index.type())) {
            if (elapsed < index.data().prepareTime()) return false;
            return true;
        }
        if (elapsed < index.data().prepareTime()) return false;
        if (level.isClientSide() && (com.tacz.guns.csgo.client.CsgoMatchHudState.freezeLocked()
                || com.tacz.guns.client.input.BombDefuseClient.isHolding()
                || com.tacz.guns.client.input.BombPlantClient.isHolding())) {
            return false;
        }
        if (level.isClientSide()) {
            // 无 MOD 服务端（Folia+Bridge）：客户端本地生成投掷物实体（纯视觉），
            // 并向 Bridge 发 C2S 包，由 Bridge 在服务端执行落点伤害/效果。
            ThrowableCompatRuntime.throwItemClient(
                    (net.minecraft.client.player.LocalPlayer) player, stack, index, ThrowForce.speed(elapsed > 0));
        } else {
            ThrowableCompatRuntime.throwItem(player, stack, index, elapsed);
        }
        return true;
    }
}
