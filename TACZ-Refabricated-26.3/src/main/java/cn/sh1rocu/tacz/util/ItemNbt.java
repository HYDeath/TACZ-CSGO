package cn.sh1rocu.tacz.util;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;

/**
 * 26.1.2: ItemStack NBT API 已被 DataComponents.CUSTOM_DATA 取代。
 * 本工具模拟旧 getOrCreateTag 的“写穿”语义：把 tag 塞回组件后返回同一实例，后续修改直接生效。
 *
 * 注意：CustomData.of(tag) 会对传入的 tag 做一次防御性 copy() 再存入组件（已用 javap 反编译确认），
 * 这意味着直接用 CustomData.of() 存入后再返回同一个 tag 引用，调用方后续对该 tag 的修改
 * 实际上只改了一个"游离"的副本，永远不会写回 ItemStack —— 这是导致弹药箱等物品在创造模式
 * 物品栏中出现"重复添加同一物品堆叠"崩溃的根本原因（所有变体的组件数据全部相同/为空）。
 * 这里改为反射调用 CustomData 的包私有构造函数，直接用同一个 tag 实例包装，不做拷贝，
 * 从而让返回的 tag 与存入组件里的 tag 是同一个对象，后续修改立即生效。
 */
public final class ItemNbt {
    private static final MethodHandle RAW_CONSTRUCTOR;
    private static final MethodHandle TAG_GETTER;
    private static final CompoundTag PROXY_PROBE = new CompoundTag();

    static {
        PROXY_PROBE.putBoolean("TaczBridgeProxy", true);
        try {
            Field tagField = CustomData.class.getDeclaredField("tag");
            tagField.setAccessible(true);
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            TAG_GETTER = lookup.unreflectGetter(tagField);
            var constructor = CustomData.class.getDeclaredConstructor(CompoundTag.class);
            constructor.setAccessible(true);
            RAW_CONSTRUCTOR = lookup.unreflectConstructor(constructor);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private ItemNbt() {
    }

    private static CustomData wrapNoCopy(CompoundTag tag) {
        try {
            return (CustomData) RAW_CONSTRUCTOR.invoke(tag);
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 只读，不拷贝、不写回组件。返回的 tag 不要修改。
     */
    @Nullable
    public static CompoundTag readTag(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        try {
            return (CompoundTag) TAG_GETTER.invoke(data);
        } catch (Throwable error) {
            return data.copyTag();
        }
    }

    public static boolean isVanillaProxy(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.matchedBy(PROXY_PROBE);
    }

    public static CompoundTag getOrCreateTag(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
        stack.set(DataComponents.CUSTOM_DATA, wrapNoCopy(tag));
        return tag;
    }

    @Nullable
    public static CompoundTag getTag(ItemStack stack) {
        CompoundTag tag = readTag(stack);
        return tag == null ? null : tag.copy();
    }

    public static boolean hasTag(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && !data.isEmpty();
    }

    /** 旧 ItemStack#save(new CompoundTag()) 的替代（静态注册表上下文）。 */
    public static CompoundTag save(ItemStack stack) {
        return (CompoundTag) ItemStack.OPTIONAL_CODEC
                .encodeStart(createOps(), stack)
                .getOrThrow();
    }

    /** 旧 ItemStack.of(tag) 的替代。 */
    public static ItemStack load(CompoundTag tag) {
        return ItemStack.OPTIONAL_CODEC
                .parse(createOps(), tag)
                .result()
                .orElse(ItemStack.EMPTY);
    }

    private static net.minecraft.resources.RegistryOps<net.minecraft.nbt.Tag> createOps() {
        return net.minecraft.resources.RegistryOps.create(net.minecraft.nbt.NbtOps.INSTANCE,
                net.minecraft.core.RegistryAccess.fromRegistryOfRegistries(net.minecraft.core.registries.BuiltInRegistries.REGISTRY));
    }

    public static void setTag(ItemStack stack, @Nullable CompoundTag tag) {
        if (tag == null || tag.isEmpty()) {
            stack.remove(DataComponents.CUSTOM_DATA);
        } else {
            // 同样避免 of() 的 copy 导致“写了等于没写”
            stack.set(DataComponents.CUSTOM_DATA, wrapNoCopy(tag));
        }
    }

    /**
     * 原子写弹药计数。优先用 CustomData.update（官方写回路径），
     * 避免 getOrCreateTag 在边界情况下与组件快照不一致导致“扣弹不生效”。
     */
    public static void setAmmoCount(ItemStack stack, int ammoCount) {
        int value = Math.max(ammoCount, 0);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt("GunCurrentAmmoCount", value));
    }

    /** 原子扣 1 发，避免 get-then-set 中间被读路径 re-wrap 打断 */
    public static void reduceAmmoCount(ItemStack stack) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            int cur = tag.contains("GunCurrentAmmoCount") ? tag.getIntOr("GunCurrentAmmoCount", 0) : 0;
            tag.putInt("GunCurrentAmmoCount", Math.max(0, cur - 1));
        });
    }

    public static int getAmmoCount(ItemStack stack) {
        CompoundTag tag = readTag(stack);
        if (tag == null || !tag.contains("GunCurrentAmmoCount")) {
            return 0;
        }
        return tag.getIntOr("GunCurrentAmmoCount", 0);
    }

    public static void setBulletInBarrel(ItemStack stack, boolean inBarrel) {
        // 与 GunItemDataAccessor.GUN_HAS_BULLET_IN_BARREL 保持一致
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putBoolean("HasBulletInBarrel", inBarrel));
    }
}
