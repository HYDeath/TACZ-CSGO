package com.tacz.guns.client.gui.overlay;

import net.minecraft.client.renderer.RenderPipelines;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAmmoBox;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientGunIndex;
import com.tacz.guns.client.resource.pojo.display.gun.AmmoCountStyle;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2fStack;

import java.text.DecimalFormat;

public class GunHudOverlay {
    private static final Identifier SEMI = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/hud/fire_mode_semi.png");
    private static final Identifier AUTO = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/hud/fire_mode_auto.png");
    private static final Identifier BURST = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/hud/fire_mode_burst.png");
    private static final Identifier HEATBAR = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/hud/heat_bar.png");
    private static final Identifier HEATBASE = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/hud/heat_base.png");

    private static final DecimalFormat CURRENT_AMMO_FORMAT = new DecimalFormat("000");
    private static final DecimalFormat CURRENT_AMMO_FORMAT_PERCENT = new DecimalFormat("000%");
    private static final DecimalFormat INVENTORY_AMMO_FORMAT = new DecimalFormat("0000");
    private static long checkAmmoTimestamp = -1L;
    private static int cacheMaxAmmoCount = 0;
    private static int cacheInventoryAmmoCount = 0;

    private static final int MAX_AMMO_COUNT = 9999;

    // What the match HUD shows of the gun in hand, filled by read().
    private static int matchAmmo;
    private static int matchReserve;
    private static boolean matchAmmoLow;
    private static Identifier matchPicture;

    /**
     * The numbers of this overlay for the HUD of a match, which draws them in its own way.
     *
     * @return false when the gun has nothing to show, or the player switched the gun HUD off
     */
    public static boolean read(LocalPlayer player, ItemStack stack) {
        if (!RenderConfig.GUN_HUD_ENABLE.get() || !(player instanceof IClientPlayerGunOperator)
                || !(stack.getItem() instanceof IGun iGun)) {
            return false;
        }
        GunData gunData = TimelessAPI.getClientGunIndex(iGun.getGunId(stack)).map(ClientGunIndex::getGunData).orElse(null);
        GunDisplayInstance display = TimelessAPI.getGunDisplay(stack).orElse(null);
        if (gunData == null || display == null) {
            return false;
        }
        boolean useInventoryAmmo = iGun.useInventoryAmmo(stack);
        handleCacheCount(player, stack, gunData, iGun, useInventoryAmmo);
        int chambered = iGun.hasBulletInBarrel(stack) && gunData.getBolt() != Bolt.OPEN_BOLT ? 1 : 0;
        matchAmmo = Math.min((useInventoryAmmo ? cacheInventoryAmmoCount : iGun.getCurrentAmmoCount(stack)) + chambered, MAX_AMMO_COUNT);
        matchAmmo = com.tacz.guns.client.gameplay.LocalPlayerShoot.roundsLeft(player, iGun, stack, matchAmmo);
        matchReserve = useInventoryAmmo ? 0 : gunData.getReloadData().isInfinite() ? Integer.MAX_VALUE : cacheInventoryAmmoCount;
        matchAmmoLow = matchAmmo < cacheMaxAmmoCount * 0.25 && matchAmmo < 10;
        Identifier empty = display.getHudEmptyTexture();
        matchPicture = matchAmmo <= 0 && empty != null ? empty : display.getHUDTexture();
        return true;
    }

    public static int ammo() { return matchAmmo; }

    /** {@link Integer#MAX_VALUE} for a gun that never runs out. */
    public static int reserve() { return matchReserve; }

    public static boolean ammoLow() { return matchAmmoLow; }

    /** The gun from the side, 39 x 13. */
    public static Identifier picture() { return matchPicture; }

    /** The sign for the fire mode, 10 x 10. */
    public static Identifier modePicture(LocalPlayer player) {
        return switch (IGun.getMainHandFireMode(player)) {
            case AUTO -> AUTO;
            case BURST -> BURST;
            default -> SEMI;
        };
    }

    public static void render(GuiGraphicsExtractor graphics, float partialTick) {
        // A match shows the same numbers in its own HUD.
        if (com.tacz.guns.csgo.client.MatchHud.active()) {
            return;
        }
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();

        if (!RenderConfig.GUN_HUD_ENABLE.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (!(player instanceof IClientPlayerGunOperator)) {
            return;
        }
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof IGun iGun)) {
            return;
        }
        Identifier gunId = iGun.getGunId(stack);

        GunData gunData = TimelessAPI.getClientGunIndex(gunId).map(ClientGunIndex::getGunData).orElse(null);
        GunDisplayInstance display = TimelessAPI.getGunDisplay(stack).orElse(null);
        if (gunData == null || display == null) {
            return;
        }

        // 是否背包直读
        boolean useInventoryAmmo = iGun.useInventoryAmmo(stack);
        // 是否使用虚拟备弹
        boolean useDummyAmmo = iGun.useDummyAmmo(stack);
        // 是否完全过热
        boolean overheatLocked = gunData.hasHeatData() && iGun.isOverheatLocked(stack);
        // 当前枪械弹药数
        int ammoCount = useInventoryAmmo ? cacheInventoryAmmoCount + (iGun.hasBulletInBarrel(stack) && gunData.getBolt() != Bolt.OPEN_BOLT ? 1 : 0) :
                iGun.getCurrentAmmoCount(stack) + (iGun.hasBulletInBarrel(stack) && gunData.getBolt() != Bolt.OPEN_BOLT ? 1 : 0);
        ammoCount = Math.min(ammoCount, MAX_AMMO_COUNT);
        // 弹药颜色
        int ammoCountColor;
        if (ammoCount < (cacheMaxAmmoCount * 0.25) && ammoCount < 10 || overheatLocked) {
            // 红色
            ammoCountColor = 0xFFFF5555;
        } else {
            // 如果背包直读并且使用虚拟备弹为青色，否则背包直读为黄色，其他为白色
            ammoCountColor = useInventoryAmmo && useDummyAmmo ? 0xFF55FFFF : useInventoryAmmo ? 0xFFFFFF55 : 0xFFFFFFFF;
        }
        // 备弹颜色
        int inventoryAmmoCountColor;
        if (!useInventoryAmmo && useDummyAmmo) {
            inventoryAmmoCountColor = 0xFF55FFFF;
        } else {
            inventoryAmmoCountColor = 0xFFAAAAAA;
        }

        // 当前枪械弹药数显示
        String currentAmmoCountText;
        if (display.getAmmoCountStyle() == AmmoCountStyle.PERCENT) {
            // 百分比模式
            currentAmmoCountText = CURRENT_AMMO_FORMAT_PERCENT.format((float) ammoCount / (cacheMaxAmmoCount == 0 ? 1f : cacheMaxAmmoCount));
        } else {
            // 普通模式
            currentAmmoCountText = CURRENT_AMMO_FORMAT.format(ammoCount);
        }

        // 备弹数显示 (背包直读模式不显示备弹)
        String inventoryAmmoCountText = useInventoryAmmo ? "" : INVENTORY_AMMO_FORMAT.format(cacheInventoryAmmoCount);
        if (!useInventoryAmmo && gunData.getReloadData().isInfinite()) {
            inventoryAmmoCountText = "∞";
        }

        // 计算弹药数
        handleCacheCount(player, stack, gunData, iGun, useInventoryAmmo);

        // 竖线
        graphics.fill(width - 75, height - 43, width - 74, height - 25, 0xFFFFFFFF);

        Matrix3x2fStack poseStack = graphics.pose();

        Font font = mc.font;

        // 数字
        poseStack.pushMatrix();
        poseStack.scale(1.5f, 1.5f);
        graphics.text(font, currentAmmoCountText, (int) ((width - 70) / 1.5f), (int) ((height - 43) / 1.5f), ammoCountColor, false);
        poseStack.popMatrix();

        poseStack.pushMatrix();
        poseStack.scale(0.8f, 0.8f);
        graphics.text(font, inventoryAmmoCountText, (int) ((width - 68 + mc.font.width(currentAmmoCountText) * 1.5f) / 0.8f), (int) ((height - 43) / 0.8f), inventoryAmmoCountColor, false);
        poseStack.popMatrix();

        // 获取图标
        Identifier hudTexture = display.getHUDTexture();
        @Nullable Identifier hudEmptyTexture = display.getHudEmptyTexture();
        // 版本信息。
        //
        // 【本轮修复：防溢出】上游写死 0.5 倍字号并从 x = width-70 起画，
        // 因为它的串是 "1.21.1-1.1.8"（≈56 字体像素 → 屏上 28px），70px 的余量绰绰有余。
        //
        // 本移植的版本号带构建元数据，形如 "26.2-1.1.8+fabric.26.2.Beta-2"
        // ≈146 字体像素 → 0.5 倍下仍有 73px，比 70px 的可用宽度还长 ——
        // 直接画会顶出屏幕右边缘（且枪包/附属自带的更长版本号会更糟）。
        //
        // 这里不截断（版本号被截掉反而不利于反馈问题），改为按可用宽度自适应缩小字号：
        // 以 0.5 为上限，必要时等比缩小，下限 0.25 以免小到看不清。
        // 可用宽度取 70 - 2 的安全边距，与竖线/弹药数那一列的左边界对齐。
        String versionLine = versionText();
        final int versionAvailable = 70 - 2;
        int versionRawWidth = font.width(versionLine);
        float versionScale = 0.5f;
        if (versionRawWidth * versionScale > versionAvailable) {
            versionScale = Math.max(0.25f, versionAvailable / (float) versionRawWidth);
            // 缩到下限仍放不下（枪包/附属自定义了超长版本号）时才截断，
            // 保证无论如何都不会画出屏幕。
            if (versionRawWidth * versionScale > versionAvailable) {
                int budget = (int) (versionAvailable / versionScale);
                versionLine = font.plainSubstrByWidth(versionLine, budget - font.width("...")) + "...";
            }
        }
        poseStack.pushMatrix();
        poseStack.scale(versionScale, versionScale);
        graphics.text(font, versionLine,
                (int) ((width - 70) / versionScale), (int) ((height - 29f) / versionScale), 0xFFAAAAAA, false);
        poseStack.popMatrix();

        if (ammoCount <= 0 || overheatLocked) {
            if (hudEmptyTexture != null) {
                hudTexture = hudEmptyTexture;
            }
        }
        // 渲染枪械图标
        graphics.blit(RenderPipelines.GUI_TEXTURED, hudTexture, width - 117, height - 44, (float)(0), (float)(0), 39, 13, 39, 13);

        // 渲染开火模式图标
        Identifier fireModeTexture = modePicture(player);
        graphics.blit(RenderPipelines.GUI_TEXTURED, fireModeTexture, (int) (width - 68.5 + mc.font.width(currentAmmoCountText) * 1.5), height - 38, (float)(0), (float)(0), 10, 10, 10, 10);
    }

    private static String cachedVersionText;

    /** 版本信息文本，格式与上游一致：{@code <MC版本>-<模组版本>}。 */
    private static String versionText() {
        if (cachedVersionText == null) {
            String mcVersion = net.minecraft.SharedConstants.getCurrentVersion().name();
            String modVersion = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(com.tacz.guns.GunMod.MOD_ID)
                    .map(c -> c.getMetadata().getVersion().getFriendlyString())
                    .orElse("unknown");
            cachedVersionText = mcVersion + "-" + modVersion;
        }
        return cachedVersionText;
    }

    private static void handleCacheCount(LocalPlayer player, ItemStack stack, GunData gunData, IGun iGun, boolean useInventoryAmmo) {
        // 0.05 秒 (1 tick) 检查一次
        if ((System.currentTimeMillis() - checkAmmoTimestamp) > 50) {
            checkAmmoTimestamp = System.currentTimeMillis();
            // 当前枪械的总弹药数
            cacheMaxAmmoCount = AttachmentDataUtils.getAmmoCountWithAttachment(stack, gunData);
            // 玩家背包弹药数
            if (IGunOperator.fromLivingEntity(player).needCheckAmmo()) {
                if (iGun.useDummyAmmo(stack)) {
                    // 缓存虚拟弹药数
                    cacheInventoryAmmoCount = iGun.getDummyAmmoAmount(stack);
                } else {
                    // 缓存背包内的弹药数
                    handleInventoryAmmo(stack, player.getInventory());
                }
            } else {
                cacheInventoryAmmoCount = 0;
            }
            if (useInventoryAmmo) {
                iGun.setCurrentAmmoCount(stack, cacheInventoryAmmoCount);
            }
        }
    }

    private static void handleInventoryAmmo(ItemStack stack, Inventory inventory) {
        cacheInventoryAmmoCount = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack inventoryItem = inventory.getItem(i);
            if (inventoryItem.getItem() instanceof IAmmo iAmmo && iAmmo.isAmmoOfGun(stack, inventoryItem)) {
                cacheInventoryAmmoCount += inventoryItem.getCount();
            }
            if (inventoryItem.getItem() instanceof IAmmoBox iAmmoBox && iAmmoBox.isAmmoBoxOfGun(stack, inventoryItem)) {
                // 创造模式弹药箱？直接返回 9999
                if (iAmmoBox.isAllTypeCreative(inventoryItem) || iAmmoBox.isCreative(inventoryItem)) {
                    cacheInventoryAmmoCount = 9999;
                    return;
                }
                cacheInventoryAmmoCount += iAmmoBox.getAmmoCount(inventoryItem);
            }
        }
    }
}
