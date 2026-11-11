package com.tacz.guns.crafting.result;

import com.tacz.guns.resource.pojo.data.block.TabConfig;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class GunSmithTableResult {
    public static final String GUN = "gun";
    public static final String AMMO = "ammo";
    public static final String ATTACHMENT = "attachment";
    public static final String THROWABLE = "throwable";
    public static final String CUSTOM = "custom";

    private ItemStack result = ItemStack.EMPTY;
    private Identifier group = null;

    @Nullable
    private RawGunTableResult raw = null;

    public GunSmithTableResult(ItemStack result, @Nullable Identifier group) {
        this.result = result;
        this.group = group == null ? TabConfig.TAB_EMPTY : group;
    }


    public GunSmithTableResult(@NotNull RawGunTableResult raw) {
        this.raw = raw;
    }

    public GunSmithTableResult(@NotNull RawGunTableResult raw, @Nullable Identifier group) {
        this.raw = raw;
        this.group = group == null ? TabConfig.TAB_EMPTY : group;
    }

    public void init() {
        if (raw != null) {
            GunSmithTableResult resolved = RawGunTableResult.init(raw);
            ItemStack resolvedStack = resolved.getResult();
            if (resolvedStack == null || resolvedStack.isEmpty()) {
                return;
            }
            this.result = resolvedStack;
            // 若 JSON 写了非空 group，则保留；否则用类型推导出的默认 tab（枪种/弹药/配件槽）
            if (group == null || group.equals(TabConfig.TAB_EMPTY)) {
                this.group = resolved.getGroup();
            } else {
                // 弹药配方历史 group（pd_cartridges 等）不是真实 tab，统一归到 tacz:ammo，
                // 否则工作台分页永远看不到弹药
                Identifier resolvedGroup = resolved.getGroup();
                if (TabConfig.TAB_AMMO.equals(resolvedGroup)
                        && !TabConfig.TAB_AMMO.equals(group)
                        && !isKnownDefaultTab(group)) {
                    this.group = TabConfig.TAB_AMMO;
                }
            }
            this.raw = null;
        }
    }

    private static boolean isKnownDefaultTab(Identifier id) {
        if (id == null) {
            return false;
        }
        for (TabConfig tab : TabConfig.defaultTabs()) {
            if (tab.id().equals(id)) {
                return true;
            }
        }
        return false;
    }

    public ItemStack getResult() {
        return result;
    }

    public Identifier getGroup() {
        return group;
    }
}
