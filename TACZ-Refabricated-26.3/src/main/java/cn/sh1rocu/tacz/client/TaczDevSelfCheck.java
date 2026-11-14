package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.nbt.GunItemDataAccessor;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.network.message.ClientMessageRefitGun;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import com.tacz.guns.client.render.scope.CsgoSniperScopeOverlay;
import com.tacz.guns.client.util.ProxyGunRebuilder;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.init.ModItems;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.modifier.AttachmentCacheProperty;
import com.tacz.guns.resource.modifier.custom.AdsModifier;
import com.tacz.guns.resource.modifier.custom.SilenceModifier;
import it.unimi.dsi.fastutil.Pair;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 开发用游戏内自检（{@code ./gradlew runClient -PtaczSelfCheck}，即 {@code -Dtacz.dev.selfcheck=true}）。
 *
 * <p>自动：标题 → 单人列表 → 创建世界 → 进入世界，然后在真实客户端运行时里逐项断言，
 * 每项写一行 {@code [SELF-CHECK] PASS|FAIL <名字>: <细节>}，最后写
 * {@code [SELF-CHECK] RESULT pass=N fail=M} 并退出。</p>
 *
 * <p>覆盖的是「Bridge 服下发的物品到了客户端之后」这段客户端逻辑 —— 用和 Bridge 一模一样的
 * NBT 结构造代理纸，走真实的还原 / 模型解析 / 属性缓存路径。它不连服务器，所以不验证
 * 服务端那一半（伤害、限速等，那些在 TACZ-Server-Bridge 的单测里）。</p>
 *
 * <p>联机模式（{@code -PtaczSelfCheckServer=host:port}，即 {@code -Dtacz.dev.selfcheck.server=...}）：
 * 不建单人世界，直接连一台离线模式的 Bridge 测试服（玩家名固定 {@code TaczSelfCheck}，需要是 OP），
 * 真的发枪、开火、从创造栏取配件、发改装包，检查服务端权威的结果有没有回到客户端。
 * 伤害数值要对照服务端 debug 日志里的 {@code finalMc=}。</p>
 */
final class TaczDevSelfCheck {
    /** {@code -Dtacz.dev.shots=true}：进世界后按脚本拿枪 / 挥刀并截图（run/screenshots/shot_*.png），用来肉眼核对动画。 */
    private static final boolean SHOTS = Boolean.getBoolean("tacz.dev.shots");
    private static final boolean ENABLED = Boolean.getBoolean("tacz.dev.selfcheck") || TaczDevPackAudit.ENABLED || SHOTS;
    private static final List<Step> SHOT_STEPS = shotSteps();
    private static int shotIndex;
    private static int shotTicks;

    private static final String SERVER = System.getProperty("tacz.dev.selfcheck.server", "").trim();
    private static final boolean ONLINE = !SERVER.isEmpty();

    private enum Stage { TITLE, LIST, CREATE, JOINING, STATIC_CHECKS, HOLD_BARE, HOLD_SILENCED, ONLINE_JOIN, ONLINE_RUN, PACK_AUDIT, SHOTS, DONE }

    /**
     * 联机步骤：上一步完成后等 {@code delayMs} 再执行。带 {@code gate} 的步骤先等条件成立
     * （等的时候每 2 秒跑一次 {@code whileWaiting}），超过 {@code timeoutMs} 记一次失败并结束。
     */
    private record Step(long delayMs, java.util.function.Consumer<Minecraft> action, String label,
                        java.util.function.Predicate<Minecraft> gate, long timeoutMs,
                        java.util.function.Consumer<Minecraft> whileWaiting) {
        Step(long delayMs, java.util.function.Consumer<Minecraft> action) {
            this(delayMs, action, null, null, 0L, null);
        }
    }

    /** -PtaczArenaRole=host|bot：两个客户端在测试服上打一场脚本化的对局（见 arenaHostSteps / arenaBotSteps）。 */
    private static final String ARENA_ROLE = System.getProperty("tacz.dev.arena.role", "").trim();
    private static final String ARENA_MAP = "selftest";
    /** 玩家房间：地图发布后只是模板，要有人按模板开房才有房间可进。 */
    private static final String ARENA_ROOM = "selfroom";
    private static final List<Step> ONLINE_STEPS = ARENA_ROLE.equals("host") ? arenaHostSteps()
            : ARENA_ROLE.equals("bot") ? arenaBotSteps() : onlineSteps();
    private static boolean gateOpen;
    private static long lastWaitAction;
    private static boolean chatHooked;
    private static int baseX;
    private static int baseY;
    private static int baseZ;
    private static int onlineIndex;
    private static int gunSlot = -1;
    private static int ammoMark;
    private static int knifeSwingMark;

    private static Stage stage = Stage.TITLE;
    private static long stageSince = System.currentTimeMillis();
    private static boolean created;
    private static int pass;
    private static int fail;
    private static float bareAimTime = Float.NaN;

    private TaczDevSelfCheck() {
    }

    static void tick(Minecraft client) {
        if (!ENABLED || client == null || stage == Stage.DONE) {
            return;
        }
        long now = System.currentTimeMillis();
        // 自检窗口常在后台跑：失焦自动暂停会让单人世界停 tick，流程就卡死在「等进世界」。
        client.options.pauseOnLostFocus = false;
        Screen screen = TaczClientAccess.screen(client);
        if (screen instanceof net.minecraft.client.gui.screens.PauseScreen && client.player != null) {
            TaczClientAccess.setScreen(client, null);
            screen = null;
        }
        try {
            switch (stage) {
                case TITLE -> {
                    if (ONLINE && screen instanceof TitleScreen && now - stageSince >= 5_000L) {
                        log("connecting to " + SERVER);
                        ConnectScreen.startConnecting(screen, client, ServerAddress.parseString(SERVER),
                                new ServerData("tacz-selfcheck", SERVER, ServerData.Type.OTHER), false, null);
                        advance(Stage.ONLINE_JOIN, now);
                    } else if (screen instanceof TitleScreen && now - stageSince >= 5_000L) {
                        TaczClientAccess.setScreen(client, new SelectWorldScreen(screen));
                        advance(Stage.LIST, now);
                    } else if (!(screen instanceof TitleScreen)) {
                        stageSince = now;
                    }
                }
                case LIST -> {
                    if (screen instanceof CreateWorldScreen) {
                        advance(Stage.CREATE, now);
                    } else if (screen instanceof SelectWorldScreen && now - stageSince >= 3_000L) {
                        CreateWorldScreen.openFresh(client, () -> TaczClientAccess.setScreen(client, new TitleScreen()));
                        advance(Stage.CREATE, now);
                    }
                }
                case CREATE -> {
                    if (screen instanceof CreateWorldScreen && now - stageSince >= 3_000L && !created) {
                        created = true;
                        var ui = ((CreateWorldScreen) screen).getUiState();
                        ui.setSeed("424242");
                        ui.setDifficulty(net.minecraft.world.Difficulty.PEACEFUL);
                        ui.setGenerateStructures(false);
                        Method onCreate = CreateWorldScreen.class.getDeclaredMethod("onCreate");
                        onCreate.setAccessible(true);
                        onCreate.invoke(screen);
                        log("create world triggered");
                        advance(Stage.JOINING, now);
                    }
                }
                case JOINING -> {
                    if (client.player != null && client.level != null && screen == null) {
                        if (client.player.tickCount > 20 * 6) {
                            advance(TaczDevPackAudit.ENABLED ? Stage.PACK_AUDIT : SHOTS ? Stage.SHOTS : Stage.STATIC_CHECKS, now);
                        }
                    } else if (client.player == null) {
                        stageSince = now;
                    }
                }
                case ONLINE_JOIN -> {
                    if (client.player != null && client.level != null && client.player.tickCount > 20 * 5) {
                        log("joined " + SERVER + " as " + client.player.getScoreboardName());
                        advance(Stage.ONLINE_RUN, now);
                    } else if (now - stageSince >= 90_000L) {
                        check("online-join", false, "not in world after 90s, screen="
                                + (screen == null ? "null" : screen.getClass().getSimpleName()));
                        finish(client, now);
                    }
                }
                case ONLINE_RUN -> {
                    if (client.player == null) {
                        check("online-still-connected", false, "disconnected at step " + onlineIndex
                                + ", screen=" + (screen == null ? "null" : screen.getClass().getSimpleName()));
                        finish(client, now);
                    } else if (onlineIndex >= ONLINE_STEPS.size()) {
                        finish(client, now);
                    } else {
                        if (!chatHooked) {
                            chatHooked = true;
                            net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register(
                                    (message, overlay) -> { if (!overlay) log("chat: " + message.getString()); });
                        }
                        // 脚本化对局的窗口不收真人的鼠标：有人在窗口里点一下，脚本算好的伤害和金额就全乱了
                        if (!ARENA_ROLE.isEmpty() && client.mouseHandler.isMouseGrabbed()) {
                            client.mouseHandler.releaseMouse();
                            client.options.keyAttack.setDown(false);
                            client.options.keyUse.setDown(false);
                        }
                        // 对局里死了会弹死亡界面，不点重生就一直卡着
                        if (screen instanceof net.minecraft.client.gui.screens.DeathScreen) {
                            client.player.respawn();
                            TaczClientAccess.setScreen(client, null);
                        }
                        Step step = ONLINE_STEPS.get(onlineIndex);
                        if (step.gate() != null && !gateOpen) {
                            if (step.gate().test(client)) {
                                gateOpen = true;
                                stageSince = now;
                            } else if (now - stageSince >= step.timeoutMs()) {
                                check("arena-wait-" + step.label(), false, "not reached within " + step.timeoutMs() / 1000
                                        + "s; phase=" + com.tacz.guns.csgo.client.CsgoMatchHudState.phase()
                                        + " round=" + com.tacz.guns.csgo.client.CsgoMatchHudState.roundNumber()
                                        + " match=" + com.tacz.guns.csgo.client.CsgoMatchHudState.matchActive());
                                finish(client, now);
                            } else if (step.whileWaiting() != null && now - lastWaitAction >= 2_000L) {
                                lastWaitAction = now;
                                step.whileWaiting().accept(client);
                            }
                        } else if (now - stageSince >= step.delayMs()) {
                            step.action().accept(client);
                            onlineIndex++;
                            gateOpen = false;
                            stageSince = now;
                        }
                    }
                }
                case SHOTS -> {
                    // 这里按 tick 计（Step.delayMs 当作 tick 数用），截图要对准动画的第几 tick
                    if (shotIndex >= SHOT_STEPS.size()) {
                        advance(Stage.DONE, now);
                        client.stop();
                    } else if (++shotTicks >= SHOT_STEPS.get(shotIndex).delayMs()) {
                        SHOT_STEPS.get(shotIndex).action().accept(client);
                        shotIndex++;
                        shotTicks = 0;
                    }
                }
                case PACK_AUDIT -> {
                    if (TaczDevPackAudit.tick(client)) {
                        advance(Stage.DONE, now);
                        client.stop();
                    }
                }
                case STATIC_CHECKS -> {
                    runStaticChecks(client, client.player);
                    hold(client.player, bridgeGun("tacz:ak47", Map.of()));
                    advance(Stage.HOLD_BARE, now);
                }
                case HOLD_BARE -> {
                    // 等 draw 走完、配件属性缓存算好
                    if (now - stageSince >= 2_000L) {
                        AttachmentCacheProperty cache = IGunOperator.fromLivingEntity(client.player).getCacheProperty();
                        check("cache-after-draw", cache != null, "cache=" + (cache != null));
                        if (cache != null) {
                            bareAimTime = cache.<Float>getCache(AdsModifier.ID);
                            Pair<Integer, Boolean> silence = cache.getCache(SilenceModifier.ID);
                            check("bare-gun-not-silenced", !silence.right(),
                                    "aimTime=" + bareAimTime + " silence=" + silence.right());
                        }
                        // 同一把枪、同一个槽位，只是服务端给它写上了消音器：不会触发 draw。
                        hold(client.player, bridgeGun("tacz:ak47",
                                Map.of(AttachmentType.MUZZLE, "tacz:muzzle_silencer_ursus")));
                        advance(Stage.HOLD_SILENCED, now);
                    }
                }
                case HOLD_SILENCED -> {
                    if (now - stageSince >= 1_500L) {
                        AttachmentCacheProperty cache = IGunOperator.fromLivingEntity(client.player).getCacheProperty();
                        if (cache == null) {
                            check("cache-refresh-on-attachment-change", false, "cache is null");
                        } else {
                            float aimTime = cache.<Float>getCache(AdsModifier.ID);
                            Pair<Integer, Boolean> silence = cache.getCache(SilenceModifier.ID);
                            check("cache-refresh-on-attachment-change",
                                    silence.right() && aimTime > bareAimTime,
                                    "aimTime " + bareAimTime + " -> " + aimTime + ", silence=" + silence.right()
                                            + ", distance=" + silence.left());
                        }
                        finish(client, now);
                    }
                }
                default -> {
                }
            }
        } catch (Throwable error) {
            GunMod.LOGGER.error("[SELF-CHECK] harness error in stage {}", stage, error);
            check("harness-" + stage, false, String.valueOf(error));
            finish(client, now);
        }
    }

    private static void runStaticChecks(Minecraft client, LocalPlayer player) {
        // ── 1. 投掷物图标：每个投掷物的 GUI 模型 identity 必须互不相同 ──────────────────────
        Map<Object, Identifier> seen = new HashMap<>();
        List<String> collisions = new ArrayList<>();
        int throwables = 0;
        for (var entry : CommonAssetsManager.get().getAllThrowables()) {
            Identifier id = entry.getKey();
            if (ThrowableCompatItem.LEGACY_C4_ID.equals(id)) {
                continue;
            }
            throwables++;
            Object identity = guiIdentity(client, player, ModItems.LRTACTICAL_THROWABLE.createStack(id));
            Identifier previous = seen.put(identity, id);
            if (previous != null) {
                collisions.add(previous + " == " + id);
            }
        }
        check("throwable-icon-identity", throwables >= 2 && collisions.isEmpty(),
                throwables + " throwables, collisions=" + collisions);

        // 同一个投掷物两次解析必须相等，否则图集每帧重分配（那是另一种图标空白的老毛病）
        ItemStack c4 = ModItems.LRTACTICAL_THROWABLE.createStack(ThrowableCompatItem.C4_ID);
        check("throwable-icon-identity-stable",
                guiIdentity(client, player, c4).equals(guiIdentity(client, player, c4.copy())), "c4 twice");

        // ── 1b. 名字：只有中文词条的枪包，在别的语言下也不能露出原始 key ─────────────────────
        String wtName = bridgeGun("cs2_wt:ak47", Map.of()).getHoverName().getString();
        String skinName = bridgeGun("cs2guns:ak47_bamboo", Map.of()).getHoverName().getString();
        check("names-fall-back-to-chinese", !wtName.contains(".name") && !skinName.contains(".name"),
                "cs2_wt:ak47=" + wtName + " cs2guns:ak47_bamboo=" + skinName
                        + " lang=" + client.getLanguageManager().getSelected());

        // ── 2. 代理纸还原 ────────────────────────────────────────────────────────────────
        ItemStack throwableProxy = new ItemStack(Items.PAPER, 3);
        CompoundTag throwableTag = ItemNbt.getOrCreateTag(throwableProxy);
        throwableTag.putBoolean(IGun.VANILLA_PROXY_MARKER, true);
        throwableTag.putString("TaczBridgeProxyType", "throwable");
        throwableTag.putString(ThrowableCompatItem.THROWABLE_ID_TAG, "lrtactical:c4_destroy");
        ItemStack rebuiltThrowable = ProxyGunRebuilder.tryRebuild(throwableProxy);
        boolean throwableOk = rebuiltThrowable.getItem() instanceof ThrowableCompatItem item
                && Identifier.parse("lrtactical:c4_destroy").equals(item.getThrowableId(rebuiltThrowable))
                && rebuiltThrowable.getCount() == 3;
        check("proxy-throwable-rebuild", throwableOk, String.valueOf(rebuiltThrowable));

        // ── 3. 瞄准镜：装了才有 ──────────────────────────────────────────────────────────
        // 3a. Bridge 发来的裸 AWP：枪包的内置镜不算数 → 没有镜、不放大、不进全屏镜
        ItemStack bareAwp = bridgeGun("cs2_wt:awp", Map.of());
        IGun awp = IGun.getIGunOrNull(bareAwp);
        check("bridge-awp-bare-has-no-scope",
                awp != null && DefaultAssets.isEmptyAttachmentId(awp.getAttachmentId(bareAwp, AttachmentType.SCOPE))
                        && !CsgoSniperScopeOverlay.usesScopeOverlay(player, bareAwp)
                        && awp.getAimingZoom(bareAwp) == 1.0f,
                awp == null ? "not a gun" : "scope=" + awp.getAttachmentId(bareAwp, AttachmentType.SCOPE)
                        + " overlay=" + CsgoSniperScopeOverlay.usesScopeOverlay(player, bareAwp)
                        + " zoom=" + awp.getAimingZoom(bareAwp));

        // 3b. 比赛商店给 AWP 写了镜：枪包没给 AWP 声明 scope 槽位，也必须读得到
        ItemStack scopedAwp = bridgeGun("cs2_wt:awp", Map.of(AttachmentType.SCOPE, "cs2_wt:scope_awp"));
        IGun scoped = IGun.getIGunOrNull(scopedAwp);
        check("bridge-awp-server-scope-readable",
                scoped != null
                        && Identifier.parse("cs2_wt:scope_awp").equals(scoped.getAttachmentId(scopedAwp, AttachmentType.SCOPE))
                        && !scoped.getAttachment(scopedAwp, AttachmentType.SCOPE).isEmpty()
                        && CsgoSniperScopeOverlay.usesScopeOverlay(player, scopedAwp)
                        && scoped.getAimingZoom(scopedAwp) > 1.0f,
                scoped == null ? "not a gun" : "scope=" + scoped.getAttachmentId(scopedAwp, AttachmentType.SCOPE)
                        + " stack=" + scoped.getAttachment(scopedAwp, AttachmentType.SCOPE)
                        + " overlay=" + CsgoSniperScopeOverlay.usesScopeOverlay(player, scopedAwp)
                        + " zoom=" + scoped.getAimingZoom(scopedAwp));

        // 3c. 狙击类枪械不装镜：仍是狙击枪种，但不进全屏镜，用机瞄倍率
        ItemStack bareSniper = bridgeGun("tacz:m700", Map.of());
        IGun sniper = IGun.getIGunOrNull(bareSniper);
        check("sniper-without-scope-has-no-overlay",
                sniper != null && CsgoSniperScopeOverlay.isSniperStyle(player, bareSniper)
                        && !CsgoSniperScopeOverlay.usesScopeOverlay(player, bareSniper),
                sniper == null ? "not a gun" : "sniperStyle=" + CsgoSniperScopeOverlay.isSniperStyle(player, bareSniper)
                        + " overlay=" + CsgoSniperScopeOverlay.usesScopeOverlay(player, bareSniper)
                        + " ironZoom=" + sniper.getAimingZoom(bareSniper));

        // 3d. 狙击枪 + 红点：有镜，但不是全屏镜
        ItemStack redDotSniper = bridgeGun("tacz:m700", Map.of(AttachmentType.SCOPE, "tacz:sight_t2"));
        check("sniper-with-red-dot-has-no-overlay",
                !CsgoSniperScopeOverlay.usesScopeOverlay(player, redDotSniper),
                "overlay=" + CsgoSniperScopeOverlay.usesScopeOverlay(player, redDotSniper));

        // 3e. 狙击枪 + 8 倍镜：全屏镜，并且真的放大
        ItemStack scopedSniper = bridgeGun("tacz:m700", Map.of(AttachmentType.SCOPE, "tacz:scope_standard_8x"));
        IGun scopedSniperGun = IGun.getIGunOrNull(scopedSniper);
        check("sniper-with-8x-scope-uses-overlay",
                scopedSniperGun != null && CsgoSniperScopeOverlay.usesScopeOverlay(player, scopedSniper)
                        && scopedSniperGun.getAimingZoom(scopedSniper) >= 4.0f,
                scopedSniperGun == null ? "not a gun" : "overlay=" + CsgoSniperScopeOverlay.usesScopeOverlay(player, scopedSniper)
                        + " zoom=" + scopedSniperGun.getAimingZoom(scopedSniper));

        // 3f. 非 Bridge 的真枪（单人/装了 MOD 的服）：枪包内置镜照常生效
        ItemStack realAwp = new ItemStack(ModItems.MODERN_KINETIC_GUN);
        ItemNbt.getOrCreateTag(realAwp).putString(GunItemDataAccessor.GUN_ID_TAG, "cs2_wt:awp");
        IGun realAwpGun = IGun.getIGunOrNull(realAwp);
        check("real-awp-keeps-builtin-scope",
                realAwpGun != null && CsgoSniperScopeOverlay.usesScopeOverlay(player, realAwp)
                        && realAwpGun.getAimingZoom(realAwp) > 1.0f,
                realAwpGun == null ? "not a gun" : "builtin=" + realAwpGun.getBuiltInAttachmentId(realAwp, AttachmentType.SCOPE)
                        + " overlay=" + CsgoSniperScopeOverlay.usesScopeOverlay(player, realAwp)
                        + " zoom=" + realAwpGun.getAimingZoom(realAwp));

        // 3g. 普通步枪不装镜：机瞄倍率与原版 TACZ 一致（> 0，通常略大于 1），不被强制成 1
        ItemStack bareRifle = bridgeGun("tacz:ak47", Map.of());
        IGun rifle = IGun.getIGunOrNull(bareRifle);
        float ironZoom = com.tacz.guns.api.TimelessAPI.getGunDisplay(bareRifle)
                .map(com.tacz.guns.client.resource.GunDisplayInstance::getIronZoom).orElse(Float.NaN);
        check("rifle-without-scope-uses-iron-zoom",
                rifle != null && rifle.getAimingZoom(bareRifle) == ironZoom,
                rifle == null ? "not a gun" : "zoom=" + rifle.getAimingZoom(bareRifle) + " display.ironZoom=" + ironZoom);
    }

    // ── 截图脚本 ─────────────────────────────────────────────────────────────────────────
    private static Step shot(long afterTicks, String name) {
        return new Step(afterTicks, client -> {
            log("SHOT " + name);
            grabScreenshot(client, "shot_" + name + ".png");
        });
    }

    /**
     * 26.3 没有主渲染目标的访问口，只有 {@code Screenshot.grab(Minecraft, boolean)}（文件名是时间戳）；
     * 26.1.2 反过来。两边都用反射，两条线共用同一份代码。日志里的 {@code SHOT <名字>} 顺序即文件顺序。
     */
    private static void grabScreenshot(Minecraft client, String fileName) {
        try {
            try {
                net.minecraft.client.Screenshot.class.getMethod("grab", Minecraft.class, boolean.class)
                        .invoke(null, client, false);
            } catch (NoSuchMethodException olderVersion) {
                Object target = Minecraft.class.getMethod("getMainRenderTarget").invoke(client);
                net.minecraft.client.Screenshot.grab(client.gameDirectory, fileName,
                        (com.mojang.blaze3d.pipeline.RenderTarget) target, 1, message -> { });
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static List<Step> shotSteps() {
        List<Step> steps = new ArrayList<>();
        steps.add(new Step(20, client -> client.player.setXRot(10.0f)));
        steps.add(shot(5, "00_empty_hand"));
        // 第一次拿一把还没加载过的枪：看抬枪前那几帧
        steps.add(new Step(2, client -> hold(client.player, bridgeGun("tacz:ak47", Map.of()))));
        for (int tick : new int[]{1, 2, 3, 4, 6, 9, 14, 30}) {
            steps.add(shot(tick == 1 ? 1 : tick - prev(tick), "01_ak47_t" + String.format("%02d", tick)));
        }
        // LR 近战：轻击两下（melee_1 / melee_2 轮流）、重击（melee_3）
        steps.add(new Step(10, client -> hold(client.player, com.tacz.guns.api.item.builder.GunItemBuilder.create()
                .setId(Identifier.parse("cs2_wt:karambit")).build())));
        steps.add(shot(45, "02_karambit_idle"));
        steps.add(new Step(2, client -> com.tacz.guns.compat.lrtactical.MeleeCompatClient.melee(com.tacz.guns.compat.lrtactical.MeleeAction.LEFT)));
        steps.add(shot(3, "03_karambit_light1_t03"));
        steps.add(shot(4, "03_karambit_light1_t07"));
        steps.add(new Step(20, client -> com.tacz.guns.compat.lrtactical.MeleeCompatClient.melee(com.tacz.guns.compat.lrtactical.MeleeAction.LEFT)));
        steps.add(shot(3, "04_karambit_light2_t03"));
        steps.add(shot(4, "04_karambit_light2_t07"));
        steps.add(new Step(25, client -> com.tacz.guns.compat.lrtactical.MeleeCompatClient.melee(com.tacz.guns.compat.lrtactical.MeleeAction.RIGHT)));
        steps.add(shot(4, "05_karambit_heavy_t04"));
        steps.add(shot(6, "05_karambit_heavy_t10"));
        // 枪械式刀（cs2knife）：只有 melee_push 一个攻击动画
        steps.add(new Step(25, client -> hold(client.player, com.tacz.guns.api.item.builder.GunItemBuilder.create()
                .setId(Identifier.parse("cs2knife:butterfly_knife")).build())));
        steps.add(shot(45, "06_butterfly_gun_idle"));
        steps.add(new Step(2, client -> IClientPlayerGunOperator.fromLocalPlayer(client.player).melee()));
        steps.add(shot(3, "07_butterfly_gun_melee_t03"));
        steps.add(shot(5, "07_butterfly_gun_melee_t08"));
        steps.add(new Step(10, client -> { }));
        return steps;
    }

    private static int prev(int tick) {
        int[] ticks = {1, 2, 3, 4, 6, 9, 14, 30};
        for (int i = 1; i < ticks.length; i++) {
            if (ticks[i] == tick) {
                return ticks[i - 1];
            }
        }
        return 0;
    }

    // ── 联机：对着真的 Bridge 服务端 ─────────────────────────────────────────────────────
    private static List<Step> onlineSteps() {
        List<Step> steps = new ArrayList<>();
        Step shoot = new Step(700L, client -> {
            LocalPlayer player = client.player;
            player.setYRot(0.0f);
            player.setXRot(0.0f);
            log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(player).shoot());
        });
        steps.add(new Step(1_000L, client -> {
            LocalPlayer player = client.player;
            player.setYRot(0.0f);
            player.setXRot(0.0f);
            player.connection.sendCommand("gamemode creative");
            // 上一次自检留下的物品会占满快捷栏，新发的枪就进了背包
            player.connection.sendCommand("clear");
            player.connection.sendCommand("kill @e[type=minecraft:iron_golem,distance=..16]");
            player.connection.sendCommand("summon minecraft:iron_golem ~ ~ ~5 {NoAI:1b}");
            player.connection.sendCommand("taczgun give " + player.getScoreboardName() + " tacz:ak47");
        }));
        steps.add(new Step(3_500L, client -> {
            Inventory inventory = client.player.getInventory();
            for (int i = 0; i < 9 && gunSlot < 0; i++) {
                ItemStack stack = inventory.getItem(i);
                IGun gun = IGun.getIGunOrNull(stack);
                if (gun != null && Identifier.parse("tacz:ak47").equals(gun.getGunId(stack))) {
                    gunSlot = i;
                }
            }
            if (gunSlot >= 0) {
                inventory.setSelectedSlot(gunSlot);
            }
            ItemStack held = gunSlot < 0 ? ItemStack.EMPTY : inventory.getItem(gunSlot);
            check("online-give-gun-rebuilt", gunSlot >= 0 && held.getItem() == ModItems.MODERN_KINETIC_GUN,
                    "slot=" + gunSlot + " item=" + held.getItem() + " gamemode=" + client.gameMode.getPlayerMode());
        }));
        steps.add(new Step(2_000L, client -> ammoMark = heldAmmo(client)));
        steps.add(shoot);
        steps.add(shoot);
        steps.add(shoot);
        // 开镜后立刻松开：松开的那个包曾经被 50ms 限流丢掉，服务端（和所有观察者）一直以为还在开镜。
        // 客户端这边只能看本地状态；服务端日志里 aim=true 之后必须跟着 aim=false。
        steps.add(new Step(1_000L, client -> {
            IClientPlayerGunOperator operator = IClientPlayerGunOperator.fromLocalPlayer(client.player);
            operator.aim(true);
            operator.aim(false);
            log("quick aim tap sent (server log must show aim=true then aim=false)");
        }));
        steps.add(new Step(500L, client -> {
            boolean aiming = IClientPlayerGunOperator.fromLocalPlayer(client.player).isAim();
            check("online-quick-aim-release-local", !aiming, "client aiming=" + aiming);
        }));
        steps.add(new Step(2_000L, client -> {
            int ammo = heldAmmo(client);
            check("online-shoot-consumes-ammo", ammoMark - ammo == 3, "ammo " + ammoMark + " -> " + ammo);
            // 像创造栏那样取物：本地放进槽位 + 发创造槽包（Mixin 会把它换成代理纸）。
            // 创造栏界面必须开着 —— 界面没开时 CreativeSlotProxyMixin 会按「战斗中的回推」把包丢掉。
            TaczClientAccess.setScreen(client, new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(
                    client.player, client.player.connection.enabledFeatures(), false));
            creativeAdd(client, 5, AttachmentItemBuilder.create().setId(Identifier.parse("tacz:ammo_mod_i")).build());
            creativeAdd(client, 6, AttachmentItemBuilder.create().setId(Identifier.parse("tacz:muzzle_silencer_ursus")).build());
            creativeAdd(client, 7, ModItems.LRTACTICAL_THROWABLE.createStack(Identifier.parse("lrtactical:m67")));
            creativeAdd(client, 8, ModItems.LRTACTICAL_THROWABLE.createStack(Identifier.parse("lrtactical:rgn")));
        }));
        steps.add(new Step(3_000L, client -> {
            TaczClientAccess.setScreen(client, null);
            LocalPlayer player = client.player;
            Inventory inventory = player.getInventory();
            boolean attachmentsOk = isAttachment(inventory.getItem(5), "tacz:ammo_mod_i")
                    && isAttachment(inventory.getItem(6), "tacz:muzzle_silencer_ursus");
            ItemStack m67 = inventory.getItem(7);
            ItemStack rgn = inventory.getItem(8);
            boolean throwablesOk = isThrowable(m67, "lrtactical:m67") && isThrowable(rgn, "lrtactical:rgn")
                    && !guiIdentity(client, player, m67).equals(guiIdentity(client, player, rgn));
            check("online-creative-items-roundtrip", attachmentsOk && throwablesOk,
                    "5=" + inventory.getItem(5) + " 6=" + inventory.getItem(6) + " 7=" + m67 + " 8=" + rgn);
            // 改装界面点「安装」时发的就是这个包
            ClientPlayNetworking.send(new ClientMessageRefitGun(5, gunSlot, AttachmentType.EXTENDED_MAG));
            ClientPlayNetworking.send(new ClientMessageRefitGun(6, gunSlot, AttachmentType.MUZZLE));
        }));
        steps.add(new Step(3_000L, client -> {
            LocalPlayer player = client.player;
            ItemStack held = player.getMainHandItem();
            IGun gun = IGun.getIGunOrNull(held);
            boolean installed = gun != null
                    && Identifier.parse("tacz:ammo_mod_i").equals(gun.getAttachmentId(held, AttachmentType.EXTENDED_MAG))
                    && Identifier.parse("tacz:muzzle_silencer_ursus").equals(gun.getAttachmentId(held, AttachmentType.MUZZLE));
            check("online-refit-installs-attachments", installed, gun == null ? "not holding a gun: " + held
                    : "mag=" + gun.getAttachmentId(held, AttachmentType.EXTENDED_MAG)
                    + " muzzle=" + gun.getAttachmentId(held, AttachmentType.MUZZLE)
                    + " slot5=" + player.getInventory().getItem(5) + " slot6=" + player.getInventory().getItem(6));
            AttachmentCacheProperty cache = IGunOperator.fromLivingEntity(player).getCacheProperty();
            Pair<Integer, Boolean> silence = cache == null ? null : cache.getCache(SilenceModifier.ID);
            check("online-cache-refresh-after-refit", silence != null && silence.right(),
                    "silence=" + (silence == null ? "no cache" : silence.right() + ", distance=" + silence.left()));
            ammoMark = heldAmmo(client);
        }));
        steps.add(shoot);
        steps.add(shoot);
        steps.add(shoot);
        steps.add(new Step(2_500L, client -> {
            int ammo = heldAmmo(client);
            check("online-shoot-with-attachments-consumes-ammo", ammoMark - ammo == 3, "ammo " + ammoMark + " -> " + ammo);
            // 枪包内置件：/taczgun give 出来的 AWP 应该自带镜
            client.player.connection.sendCommand("taczgun give " + client.player.getScoreboardName() + " cs2_wt:awp");
        }));
        steps.add(new Step(3_500L, client -> {
            Inventory inventory = client.player.getInventory();
            int awpSlot = -1;
            for (int i = 0; i < 9 && awpSlot < 0; i++) {
                ItemStack stack = inventory.getItem(i);
                IGun gun = IGun.getIGunOrNull(stack);
                if (gun != null && Identifier.parse("cs2_wt:awp").equals(gun.getGunId(stack))) {
                    awpSlot = i;
                }
            }
            ItemStack awp = awpSlot < 0 ? ItemStack.EMPTY : inventory.getItem(awpSlot);
            IGun gun = IGun.getIGunOrNull(awp);
            check("online-given-awp-has-builtin-scope", gun != null
                            && Identifier.parse("cs2_wt:scope_awp").equals(gun.getAttachmentId(awp, AttachmentType.SCOPE))
                            && CsgoSniperScopeOverlay.usesScopeOverlay(client.player, awp) && gun.getAimingZoom(awp) > 1.0f,
                    gun == null ? "no AWP in hotbar" : "slot=" + awpSlot + " scope=" + gun.getAttachmentId(awp, AttachmentType.SCOPE)
                            + " zoom=" + gun.getAimingZoom(awp));
            if (awpSlot >= 0) {
                gunSlot = awpSlot;
                inventory.setSelectedSlot(awpSlot);
            }
        }));
        steps.add(new Step(1_500L, client -> ClientPlayNetworking.send(
                new com.tacz.guns.network.message.ClientMessageUnloadAttachment(gunSlot, AttachmentType.SCOPE))));
        steps.add(new Step(2_500L, client -> {
            ItemStack held = client.player.getMainHandItem();
            IGun gun = IGun.getIGunOrNull(held);
            int scopeItems = 0;
            for (int i = 0; i < 36; i++) {
                if (isAttachment(client.player.getInventory().getItem(i), "cs2_wt:scope_awp")) {
                    scopeItems++;
                }
            }
            check("online-builtin-scope-cannot-be-removed", gun != null
                            && Identifier.parse("cs2_wt:scope_awp").equals(gun.getAttachmentId(held, AttachmentType.SCOPE))
                            && scopeItems == 0,
                    gun == null ? "not holding a gun: " + held : "scope=" + gun.getAttachmentId(held, AttachmentType.SCOPE)
                            + " loose scope items=" + scopeItems);
            // 枪包刀：左键轻击、右键重击、按住连击。命中伤害看服务端日志里的 knife (...) hit 行。
            client.player.connection.sendCommand("summon minecraft:iron_golem ~ ~ ~2 {NoAI:1b}");
            client.player.connection.sendCommand("taczgun give " + client.player.getScoreboardName() + " cs2knife:karambit");
        }));
        steps.add(new Step(3_500L, client -> {
            Inventory inventory = client.player.getInventory();
            int knifeSlot = -1;
            for (int i = 0; i < 9 && knifeSlot < 0; i++) {
                ItemStack stack = inventory.getItem(i);
                IGun gun = IGun.getIGunOrNull(stack);
                if (gun != null && Identifier.parse("cs2knife:karambit").equals(gun.getGunId(stack))) {
                    knifeSlot = i;
                }
            }
            if (knifeSlot >= 0) {
                inventory.setSelectedSlot(knifeSlot);
            }
            // 刀枪左键只挥砍，不再把枪包里那颗「子弹」也打出去
            if (knifeSlot >= 0) {
                var shot = IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot();
                check("online-knife-gun-does-not-shoot", shot == com.tacz.guns.api.entity.ShootResult.NOT_GUN, "shoot() -> " + shot);
            }
            check("online-knife-gun-given", knifeSlot >= 0
                            && com.tacz.guns.api.item.builder.GunDurability.isMeleeGun(inventory.getItem(Math.max(0, knifeSlot))),
                    "slot=" + knifeSlot);
            client.player.setYRot(0.0f);
            client.player.setXRot(0.0f);
        }));
        steps.add(new Step(2_000L, client -> {
            boolean first = com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.LIGHT);
            boolean second = com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.LIGHT);
            check("online-knife-click-spam-is-one-swing", first && !second, "first=" + first + " second=" + second);
        }));
        steps.add(new Step(2_000L, client -> {
            knifeSwingMark = com.tacz.guns.client.gameplay.KnifeGunClient.swingCount();
            client.options.keyAttack.setDown(true);
        }));
        steps.add(new Step(3_000L, client -> {
            client.options.keyAttack.setDown(false);
            int swings = com.tacz.guns.client.gameplay.KnifeGunClient.swingCount() - knifeSwingMark;
            // 3 秒、0.7 秒一刀：5 刀（0 / 0.7 / 1.4 / 2.1 / 2.8），容许一刀的计时误差
            check("online-knife-hold-repeats-at-interval", swings >= 4 && swings <= 5, "swings in 3s=" + swings);
        }));
        steps.add(new Step(2_000L, client -> {
            boolean heavy = com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.HEAVY);
            boolean tooSoon = com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.LIGHT);
            check("online-knife-heavy-swing", heavy && !tooSoon, "heavy=" + heavy + " lightRightAfter=" + tooSoon);
        }));
        // 真实输入路径：连点右键。每次点击都会走 InteractionKeyMappingTriggered，只能出一刀，动画不能反复重头播。
        steps.add(new Step(2_000L, client -> {
            knifeSwingMark = com.tacz.guns.client.gameplay.KnifeGunClient.swingCount();
            rightClicks(6);
        }));
        steps.add(new Step(300L, client -> rightClicks(4)));
        steps.add(new Step(300L, client -> rightClicks(4)));
        steps.add(new Step(300L, client -> {
            int swings = com.tacz.guns.client.gameplay.KnifeGunClient.swingCount() - knifeSwingMark;
            check("online-knife-right-click-spam-is-one-heavy", swings == 1, "14 right clicks in 0.9s -> swings=" + swings);
        }));
        steps.add(new Step(400L, client -> rightClicks(3)));
        steps.add(new Step(300L, client -> {
            int swings = com.tacz.guns.client.gameplay.KnifeGunClient.swingCount() - knifeSwingMark;
            check("online-knife-next-heavy-after-animation", swings == 2, "after 1.3s -> swings=" + swings);
        }));
        // 比赛外的 CS2 枪：按 CS2 伤害折算到 20 血。数值看服务端日志的 mapped=ak_47 ... finalMc=
        steps.add(new Step(1_500L, client -> client.player.connection.sendCommand(
                "taczgun give " + client.player.getScoreboardName() + " cs2guns:ak47_red")));
        steps.add(new Step(3_000L, client -> {
            Inventory inventory = client.player.getInventory();
            for (int i = 0; i < 9; i++) {
                ItemStack stack = inventory.getItem(i);
                IGun gun = IGun.getIGunOrNull(stack);
                if (gun != null && Identifier.parse("cs2guns:ak47_red").equals(gun.getGunId(stack))) {
                    inventory.setSelectedSlot(i);
                }
            }
        }));
        steps.add(new Step(1_500L, shoot.action()));
        steps.add(shoot);
        steps.add(new Step(2_000L, client -> { }));
        return steps;
    }

    /** 模拟鼠标右键点击（和真人点击走同一条按键 → 交互事件路径）。 */
    private static void rightClicks(int count) {
        var key = com.mojang.blaze3d.platform.InputConstants.Type.MOUSE.getOrCreate(1);
        for (int i = 0; i < count; i++) {
            net.minecraft.client.KeyMapping.click(key);
        }
    }

    // ── 对局：两个客户端（host = T、OP；bot = CT）在测试服上打四个回合 ─────────────────────────
    //   CT 出生点在 8 格高的台子上。R1 bot 走下台子（摔落 29），host 走过去用刀砍死它
    //   （轻 34 / 连砍 21 / 重 55，看服务端日志）→ 刀杀 1500。R2 / R3 bot 留在台子上。
    //   R2 host 先丢烟（大小、遮人）、再丢高爆（吹散、涌回、自伤），等烟散了再用步枪打各个部位
    //   R2 host 买枪、甲、头盔、闪光×2、高爆，用步枪打死穿甲的 bot → 300；bot 连败 1900 → 2400
    //   R3 bot 用手枪打死穿甲的 host → 300 + CT 团队 50；host 的护甲值要掉
    //   R4 只核对开局资金
    private static void arenaAction(String action, String value) {
        com.tacz.guns.network.NetworkHandler.sendToServer(
                new com.tacz.guns.network.message.ClientMessageCsgoAction(action, value, java.util.UUID.randomUUID()));
    }

    private static java.util.function.Predicate<Minecraft> phaseGate(int round, String phase) {
        return client -> com.tacz.guns.csgo.client.CsgoMatchHudState.matchActive()
                && com.tacz.guns.csgo.client.CsgoMatchHudState.roundNumber() == round
                && phase.equals(com.tacz.guns.csgo.client.CsgoMatchHudState.phase());
    }

    private static Step waitPhase(int round, String phase, long timeoutMs) {
        return new Step(0L, client -> log("reached round " + round + " " + phase), "r" + round + "-" + phase,
                phaseGate(round, phase), timeoutMs, client -> arenaAction("refresh", ""));
    }

    /** 等服务端把最新余额推过来，再核对。 */
    private static void moneySteps(List<Step> steps, String name, int expected) {
        steps.add(new Step(1_500L, client -> arenaAction("refresh", "")));
        steps.add(new Step(1_200L, client -> check(name,
                com.tacz.guns.csgo.client.CsgoBuyClientState.balance() == expected,
                "balance=" + com.tacz.guns.csgo.client.CsgoBuyClientState.balance() + " expected=" + expected)));
    }

    private static void buyStep(List<Step> steps, String itemId) {
        steps.add(new Step(500L, client -> arenaAction("buy_item", itemId)));
    }

    private static net.minecraft.world.entity.player.Player otherPlayer(Minecraft client) {
        for (var candidate : client.level.players()) {
            if (candidate != client.player && !candidate.isSpectator()) return candidate;
        }
        return null;
    }

    /** 对准另一名玩家的胸口。 */
    private static boolean aimAtOther(Minecraft client) {
        return aimAtOther(client, 1.2);
    }

    /** 对准另一名玩家脚底往上 {@code height} 格的位置：0.6 腿、0.95 腹、1.2 胸、1.65 头。 */
    private static boolean aimAtOther(Minecraft client, double height) {
        var other = otherPlayer(client);
        if (other == null) return false;
        LocalPlayer player = client.player;
        double dx = other.getX() - player.getX();
        double dy = other.getY() + height - player.getEyeY();
        double dz = other.getZ() - player.getZ();
        player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
        return true;
    }

    private static float heHealthMark;
    private static double fallStartY;

    /** 把手里的投掷物丢出去（下手抛）。和右键走的是同一个函数。 */
    private static boolean throwHeld(Minecraft client) {
        ItemStack held = client.player.getMainHandItem();
        if (!(held.getItem() instanceof com.tacz.guns.compat.lrtactical.ThrowableCompatItem item)) return false;
        var data = com.tacz.guns.resource.CommonAssetsManager.get().getThrowableIndex(item.getThrowableId(held));
        if (data == null) return false;
        com.tacz.guns.compat.lrtactical.ThrowableCompatRuntime.throwItemClient(client.player, held, data, true);
        return true;
    }

    private static double walkTargetX;
    private static double walkTargetZ;

    /** 走下台子（CT 出生在台子朝 -Z 的那条边上），落地后再往下走。 */
    private static void walkOffPlatformSteps(List<Step> steps) {
        steps.add(new Step(300L, client -> fallStartY = client.player.getY()));
        steps.add(new Step(0L, client -> client.options.keyUp.setDown(false), "walked-off-the-platform", client -> {
            LocalPlayer player = client.player;
            boolean falling = player.getY() < fallStartY - 0.5;
            player.setYRot(180.0f);
            player.setXRot(0.0f);
            client.options.keyUp.setDown(!falling);
            return falling;
        }, 10_000L, null));
    }

    private static java.util.function.Predicate<Minecraft> landedGate() {
        return client -> client.player.onGround() && client.player.getY() < fallStartY - 7.0;
    }

    /** 走到另一名玩家身边 {@code within} 格以内。 */
    private static Step walkToOther(double within, long timeoutMs) {
        return new Step(300L, client -> client.options.keyUp.setDown(false), "next-to-the-other-player", client -> {
            var other = otherPlayer(client);
            if (other == null) return false;
            aimAtOther(client);
            double dx = other.getX() - client.player.getX();
            double dz = other.getZ() - client.player.getZ();
            boolean close = dx * dx + dz * dz < within * within;
            client.options.keyUp.setDown(!close);
            return close;
        }, timeoutMs, null);
    }

    private static void arenaSelect(Minecraft client, int slot) {
        TaczClientAccess.setScreen(client, null);
        client.player.getInventory().setSelectedSlot(slot);
    }

    private static List<Step> arenaHostSteps() {
        List<Step> steps = new ArrayList<>();
        steps.add(new Step(1_500L, client -> {
            LocalPlayer player = client.player;
            baseX = player.getBlockX();
            baseY = player.getBlockY();
            baseZ = player.getBlockZ();
            log("arena base " + baseX + " " + baseY + " " + baseZ);
            player.connection.sendCommand("gamemode creative");
            player.connection.sendCommand("clear");
            player.connection.sendCommand("difficulty peaceful");
            player.connection.sendCommand("csgo admin close " + ARENA_ROOM);
            player.connection.sendCommand("csgo admin draft discard");
            player.connection.sendCommand("kill @e[type=!minecraft:player,distance=..64]");
            // 一块 33×33 的平地，上面清空
            player.connection.sendCommand("fill " + (baseX - 16) + " " + (baseY - 1) + " " + (baseZ - 16) + " "
                    + (baseX + 16) + " " + (baseY - 1) + " " + (baseZ + 16) + " minecraft:stone");
            player.connection.sendCommand("fill " + (baseX - 16) + " " + baseY + " " + (baseZ - 16) + " "
                    + (baseX + 16) + " " + (baseY + 5) + " " + (baseZ + 16) + " minecraft:air");
            // CT 出生的 3×3 台子，台面比地面高 8 格
            player.connection.sendCommand("fill " + (baseX - 1) + " " + (baseY + 6) + " " + (baseZ + 2) + " "
                    + (baseX + 1) + " " + (baseY + 12) + " " + (baseZ + 4) + " minecraft:air");
            player.connection.sendCommand("fill " + (baseX - 1) + " " + (baseY + 7) + " " + (baseZ + 2) + " "
                    + (baseX + 1) + " " + (baseY + 7) + " " + (baseZ + 4) + " minecraft:stone");
        }));
        steps.add(new Step(1_500L, client -> client.player.connection.sendCommand("csgo admin delete " + ARENA_MAP)));
        steps.add(new Step(1_500L, client -> {
            // 飞起来再记点位：不飞的话传送到半空会往下掉，记下来的高度每次都不一样
            client.player.getAbilities().flying = true;
            client.player.onUpdateAbilities();
            client.player.connection.sendCommand("csgo admin draft begin " + ARENA_MAP);
        }));
        // 每个点位：先传送过去，下一步再发记录命令（Folia 的传送是异步的）
        String[][] points = {
                {"-16", "-2", "-16", "0", "csgo admin draft bounds min"},
                // the host drops a few blocks before the point is recorded (creative flight ends on
                // touching ground), so the upper bound is set well above the 8-block platform
                {"16", "30", "16", "0", "csgo admin draft bounds max"},
                // T 在地面、离台子 12 格；CT 站在台子朝 T 的那条边上（边在 z+2）。离得近、站得靠里的话，
                // 台子本身会挡住两人之间的视线和子弹，服务端的「隔墙不发实体」会把 CT 藏起来。
                {"0.5", "0", "-10.0", "0", "csgo admin draft spawn T"},
                {"0.5", "8", "2.3", "180", "csgo admin draft spawn CT"},
                // 两个包点至少要隔 24 格
                {"13.5", "0", "0.5", "0", "csgo admin draft point A"},
                {"-12.5", "0", "0.5", "0", "csgo admin draft point B"},
                {"0.5", "0", "-5.5", "0", "csgo admin draft point BOMB_RESET"},
                {"0.5", "4", "0.5", "0", "csgo admin draft point SPECTATOR"},
        };
        for (String[] point : points) {
            steps.add(new Step(700L, client -> {
                client.player.connection.sendCommand(String.format(java.util.Locale.ROOT, "tp @s %.1f %.1f %.1f %s 0",
                        baseX + Double.parseDouble(point[0]), baseY + Double.parseDouble(point[1]),
                        baseZ + Double.parseDouble(point[2]), point[3]));
            }));
            steps.add(new Step(900L, client -> client.player.connection.sendCommand(point[4])));
        }
        steps.add(new Step(700L, client -> client.player.connection.sendCommand("csgo admin draft timings 12 40 15")));
        steps.add(new Step(700L, client -> client.player.connection.sendCommand("csgo admin draft limits 2 10 5")));
        steps.add(new Step(700L, client -> client.player.connection.sendCommand("csgo admin draft status")));
        steps.add(new Step(1_000L, client -> client.player.connection.sendCommand("csgo admin draft publish")));
        steps.add(new Step(0L, client -> check("arena-map-published", true, "map " + ARENA_MAP + " is listed as published"),
                "room-listed", client -> com.tacz.guns.csgo.client.CsgoBuyClientState.rooms().stream()
                .anyMatch(room -> ARENA_MAP.equalsIgnoreCase(room.id())
                        && ("MAP_TEMPLATE".equals(room.state()) || "LOBBY".equals(room.state()))),
                30_000L, client -> arenaAction("refresh", "")));
        steps.add(new Step(1_000L, client -> {
            client.player.connection.sendCommand("gamemode survival");
            // 房间ID|名字|模式|最少|最多|目标胜场|押注|友伤|中途加入|观战|地图模板；房主默认进 CT
            arenaAction("create_room", ARENA_ROOM + "|" + ARENA_ROOM + "|DEFUSAL|2|10|5|0|false|true|true|" + ARENA_MAP);
        }));
        steps.add(new Step(1_500L, client -> arenaAction("team_t", "")));
        steps.add(new Step(1_500L, client -> arenaAction("ready", "")));
        // 等 bot 进房间并准备好再开
        steps.add(new Step(3_000L, client -> arenaAction("start", ""), "bot-joined",
                client -> com.tacz.guns.csgo.client.CsgoBuyClientState.rooms().stream()
                        .anyMatch(room -> ARENA_ROOM.equalsIgnoreCase(room.id()) && room.ctPlayers() >= 1 && room.tPlayers() >= 1),
                240_000L, client -> arenaAction("refresh", "")));

        // ── R1：手枪局，用刀 ──
        steps.add(waitPhase(1, "FREEZE", 60_000L));
        moneySteps(steps, "arena-r1-start-money-800", 800);
        steps.add(waitPhase(1, "LIVE", 60_000L));
        steps.add(new Step(500L, client -> arenaSelect(client, 2), "bot-on-the-ground", client -> {
            var other = otherPlayer(client);
            return other != null && other.getY() < client.player.getY() + 0.5 && other.onGround();
        }, 20_000L, null));
        // 走到重击也够得着的距离（重击只有轻击的 2/3）
        steps.add(new Step(300L, client -> client.options.keyUp.setDown(false), "next-to-the-bot", client -> {
            var other = otherPlayer(client);
            if (other == null) return false;
            aimAtOther(client);
            double dx = other.getX() - client.player.getX();
            double dz = other.getZ() - client.player.getZ();
            boolean close = dx * dx + dz * dz < 1.7 * 1.7;
            client.options.keyUp.setDown(!close);
            return close;
        }, 12_000L, null));
        steps.add(new Step(1_000L, client -> {
            aimAtOther(client);
            check("arena-r1-knife-light", com.tacz.guns.client.gameplay.KnifeGunClient.swing(
                    com.tacz.guns.client.gameplay.KnifeGunClient.LIGHT), "held=" + client.player.getMainHandItem());
        }));
        steps.add(new Step(760L, client -> {
            aimAtOther(client);
            com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.LIGHT);
        }));
        steps.add(new Step(760L, client -> {
            aimAtOther(client);
            com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.HEAVY);
        }));
        moneySteps(steps, "arena-r1-knife-kill-pays-1500", 800 + 1500);

        // ── R2：买东西，步枪击杀 ──
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        moneySteps(steps, "arena-r2-win-bonus-3250", 800 + 1500 + 3250);
        buyStep(steps, "cs2_wt:ak47");
        buyStep(steps, "KEVLAR");
        buyStep(steps, "KEVLAR_HELMET");
        buyStep(steps, "lrtactical:flash_grenade");
        buyStep(steps, "lrtactical:flash_grenade");
        buyStep(steps, "lrtactical:flash_grenade");
        buyStep(steps, "lrtactical:m67");
        buyStep(steps, "lrtactical:smoke_grenade");
        // 2700 + 650 + 350（已有甲，只补头盔）+ 200×2（第三颗闪光被拒）+ 300 + 300
        moneySteps(steps, "arena-r2-purchases-cost-4700", 5550 - 4700);
        steps.add(new Step(300L, client -> {
            Inventory inventory = client.player.getInventory();
            ItemStack flash = inventory.getItem(4);
            ItemStack vest = client.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
            ItemStack helmet = client.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
            check("arena-r2-two-flashbangs-vest-helmet", isThrowable(flash, "lrtactical:flash_grenade")
                            && flash.getCount() == 2 && !vest.isEmpty() && !helmet.isEmpty()
                            && isThrowable(inventory.getItem(3), "lrtactical:m67")
                            && isThrowable(inventory.getItem(5), "lrtactical:smoke_grenade"),
                    "flash=" + flash + " he=" + inventory.getItem(3) + " vest=" + vest + " helmet=" + helmet);
        }));
        steps.add(waitPhase(2, "LIVE", 60_000L));
        // ── 烟雾弹：朝 bot 的方向、低头丢在脚前 ──
        steps.add(new Step(1_500L, client -> check("arena-r2-enemy-visible-before-the-smoke",
                otherPlayer(client) != null, "enemy entity present=" + (otherPlayer(client) != null))));
        steps.add(new Step(500L, client -> {
            arenaSelect(client, 5);
            aimAtOther(client);
            client.player.setXRot(80.0f);
        }));
        steps.add(new Step(1_000L, client -> check("arena-r2-smoke-thrown", throwHeld(client),
                "held=" + client.player.getMainHandItem())));
        steps.add(new Step(0L, client -> check("arena-r2-smoke-is-cs2-sized",
                Math.abs(com.tacz.guns.client.bridge.SmokeVisualStore.largestRadius() - 4.0) < 0.01,
                "radius=" + com.tacz.guns.client.bridge.SmokeVisualStore.largestRadius()),
                "smoke-up", client -> com.tacz.guns.client.bridge.SmokeVisualStore.activeCount() >= 1, 15_000L, null));
        steps.add(new Step(0L, client -> check("arena-r2-smoke-hides-the-enemy", true, "enemy no longer sent to this client"),
                "enemy-hidden", client -> otherPlayer(client) == null, 8_000L, null));
        // ── 高爆：丢进烟里，烟被吹散、对面重新看得见，然后烟涌回来 ──
        steps.add(new Step(300L, client -> {
            arenaSelect(client, 3);
            client.player.setXRot(80.0f);
            heHealthMark = client.player.getHealth();
        }));
        steps.add(new Step(1_000L, client -> check("arena-r2-he-thrown", throwHeld(client),
                "held=" + client.player.getMainHandItem())));
        steps.add(new Step(0L, client -> check("arena-r2-he-blows-the-smoke-apart",
                com.tacz.guns.client.bridge.SmokeVisualStore.activeCount() == 0,
                "smokes shown=" + com.tacz.guns.client.bridge.SmokeVisualStore.activeCount()),
                "enemy-visible-again", client -> otherPlayer(client) != null, 10_000L, null));
        steps.add(new Step(0L, client -> check("arena-r2-smoke-flows-back",
                com.tacz.guns.client.bridge.SmokeVisualStore.activeCount() >= 1,
                "smokes shown=" + com.tacz.guns.client.bridge.SmokeVisualStore.activeCount()),
                "enemy-hidden-again", client -> otherPlayer(client) == null, 8_000L, null));
        steps.add(new Step(500L, client -> {
            float health = client.player.getHealth();
            ItemStack vest = client.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
            // 自己的雷：伤害 ×0.35 再过护甲，掉一点血但远不到一半
            check("arena-r2-own-he-hurts-a-little", health < heHealthMark && health > heHealthMark - 40.0f,
                    "health " + heHealthMark + " -> " + health + " vest='" + vest.getHoverName().getString() + "'");
        }));
        // 烟要 18 秒才散，散了才看得见台子上的 bot
        steps.add(new Step(1_000L, client -> { arenaSelect(client, 0); aimAtOther(client); }, "smoke-gone",
                client -> com.tacz.guns.client.bridge.SmokeVisualStore.activeCount() == 0 && otherPlayer(client) != null,
                30_000L, null));
        // 部位伤害：腿（×0.75，不吃甲）→ 腹（×1.25）→ 头（×4，对方没头盔，一枪死）。数值看服务端日志。
        double[] aimHeights = {0.6, 0.95, 1.65, 1.2, 1.2, 1.2};
        for (int i = 0; i < aimHeights.length; i++) {
            double height = aimHeights[i];
            steps.add(new Step(i == 0 ? 1_500L : 500L, client -> {
                if (otherPlayer(client) == null || !"LIVE".equals(com.tacz.guns.csgo.client.CsgoMatchHudState.phase())) return;
                aimAtOther(client, height);
                log("shoot at height " + height + " -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
            }));
        }
        moneySteps(steps, "arena-r2-rifle-kill-pays-300", 850 + 300);

        // ── R3：站着挨打，看护甲值 ──
        steps.add(waitPhase(3, "FREEZE", 60_000L));
        moneySteps(steps, "arena-r3-win-bonus-3250", 1150 + 3250);
        steps.add(waitPhase(3, "LIVE", 60_000L));
        steps.add(new Step(4_200L, client -> {
            ItemStack vest = client.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
            String name = vest.getHoverName().getString();
            String digits = name.replaceAll(".*?(\\d+)\\s*$", "$1");
            boolean worn = !vest.isEmpty() && digits.matches("\\d+") && Integer.parseInt(digits) < 100;
            check("arena-r3-armor-wears-down", worn, "vest name='" + name + "' health=" + client.player.getHealth());
        }));

        // ── R4：T 之前连赢两回合，这次输了只拿 1400；然后用手雷补掉被刀砍残的 bot ──
        steps.add(waitPhase(4, "FREEZE", 90_000L));
        moneySteps(steps, "arena-r4-loss-after-two-wins-pays-1400", 4400 + 1400);
        buyStep(steps, "lrtactical:m67");
        steps.add(waitPhase(4, "LIVE", 60_000L));
        steps.add(new Step(500L, client -> arenaSelect(client, 2), "bot-on-the-ground", client -> {
            var other = otherPlayer(client);
            return other != null && other.getY() < client.player.getY() + 0.5 && other.onGround();
        }, 20_000L, null));
        steps.add(walkToOther(1.7, 12_000L));
        // bot 摔落后 71 血：轻击 34、连砍 21，剩 16。再砍就成刀杀了，剩下的交给手雷。
        steps.add(new Step(1_000L, client -> {
            aimAtOther(client);
            com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.LIGHT);
        }));
        steps.add(new Step(760L, client -> {
            aimAtOther(client);
            com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.LIGHT);
        }));
        steps.add(new Step(900L, client -> {
            arenaSelect(client, 3);
            client.player.setXRot(80.0f);
        }));
        steps.add(new Step(1_000L, client -> check("arena-r4-he-thrown", throwHeld(client),
                "held=" + client.player.getMainHandItem())));
        // 雷炸的时候手里拿的是刀：击杀奖励要按手雷算（300），不能按手里的刀算（1500）
        steps.add(new Step(400L, client -> arenaSelect(client, 2)));
        steps.add(new Step(0L, client -> log("round 4 ended by the grenade"), "r4-ENDED",
                phaseGate(4, "ENDED"), 12_000L, null));
        moneySteps(steps, "arena-r4-grenade-kill-pays-300-not-the-knife-1500", 5800 - 300 + 300);

        // ── R5：半场换边。钱重置成 800，host 变成 CT（出生在台子上），bot 变成 T 并带着 C4 ──
        steps.add(waitPhase(5, "FREEZE", 90_000L));
        moneySteps(steps, "arena-r5-half-time-resets-money-to-800", 800);
        steps.add(new Step(300L, client -> check("arena-r5-sides-swapped-host-is-ct",
                com.tacz.guns.csgo.client.CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()),
                "t=" + com.tacz.guns.csgo.client.CsgoMatchHudState.tScore()
                        + " ct=" + com.tacz.guns.csgo.client.CsgoMatchHudState.ctScore())));
        buyStep(steps, "DEFUSE_KIT");
        moneySteps(steps, "arena-r5-defuse-kit-costs-400", 400);
        steps.add(waitPhase(5, "LIVE", 60_000L));
        // 等 bot 把包下好，再从台子上下去拆
        steps.add(new Step(300L, client -> log("bomb planted, going to defuse"), "bomb-planted",
                client -> com.tacz.guns.csgo.client.CsgoMatchHudState.bombPlanted(), 45_000L,
                client -> arenaAction("refresh", "")));
        walkOffPlatformSteps(steps);
        steps.add(new Step(500L, client -> { }, "landed", landedGate(), 10_000L, null));
        // bot 就站在包上
        steps.add(walkToOther(1.2, 20_000L));
        steps.add(new Step(500L, client -> com.tacz.guns.network.NetworkHandler.sendToServer(
                new com.tacz.guns.compat.lrtactical.ClientMessageBombDefuse())));
        steps.add(new Step(0L, client -> check("arena-r5-defused-with-kit", true, "round ended while defusing"),
                "r5-ENDED", phaseGate(5, "ENDED"), 20_000L, null));

        // ── R6：拆弹 300 + 拆弹获胜 3500 ──
        steps.add(waitPhase(6, "FREEZE", 90_000L));
        moneySteps(steps, "arena-r6-defuse-pays-300-and-win-3500", 400 + 300 + 3500);
        steps.add(new Step(2_000L, client -> client.player.connection.sendCommand("csgo admin close " + ARENA_ROOM)));
        steps.add(new Step(3_000L, client -> { }));
        return steps;
    }

    private static List<Step> arenaBotSteps() {
        List<Step> steps = new ArrayList<>();
        steps.add(new Step(1_000L, client -> arenaAction("join_ct", ARENA_ROOM), "room-listed",
                client -> com.tacz.guns.csgo.client.CsgoBuyClientState.rooms().stream()
                        .anyMatch(room -> ARENA_ROOM.equalsIgnoreCase(room.id()) && room.tPlayers() >= 1),
                300_000L, client -> arenaAction("refresh", "")));
        steps.add(new Step(1_500L, client -> arenaAction("ready", "")));

        steps.add(waitPhase(1, "FREEZE", 120_000L));
        moneySteps(steps, "arena-bot-r1-start-money-800", 800);
        buyStep(steps, "KEVLAR");
        moneySteps(steps, "arena-bot-r1-kevlar-costs-650", 150);
        // 走下 8 格高的台子：CS2 的摔落是 29 血（护甲不挡摔落）
        steps.add(waitPhase(1, "LIVE", 60_000L));
        walkOffPlatformSteps(steps);
        // 落地后等一秒再读血量：扣血的包比落地晚到
        steps.add(new Step(1_000L, client -> {
            float health = client.player.getHealth();
            double fell = fallStartY - client.player.getY();
            check("arena-bot-r1-fall-of-8-blocks-costs-29", Math.abs(fell - 8.0) < 0.1 && Math.abs(health - 71.0f) < 1.0f,
                    "fell " + String.format(java.util.Locale.ROOT, "%.2f", fell) + " blocks, health=" + health);
        }, "landed", landedGate(), 10_000L, null));

        steps.add(waitPhase(2, "FREEZE", 90_000L));
        // 手枪局输了：连败等级从 1 起，1900
        moneySteps(steps, "arena-bot-r2-lost-pistol-round-pays-1900", 150 + 1900);
        buyStep(steps, "KEVLAR");
        moneySteps(steps, "arena-bot-r2-kevlar-again-650", 2050 - 650);

        steps.add(waitPhase(3, "FREEZE", 90_000L));
        moneySteps(steps, "arena-bot-r3-second-loss-pays-2400", 1400 + 2400);
        // M4A1-S：枪包里是 30 发，比赛里要按 CS2 的 20 发、备弹 80
        buyStep(steps, "cs2_wt:m4a1");
        steps.add(new Step(1_500L, client -> {
            arenaSelect(client, 0);
            Inventory inventory = client.player.getInventory();
            ItemStack gun = inventory.getItem(0);
            IGun iGun = IGun.getIGunOrNull(gun);
            int reserve = 0;
            for (int i = 9; i < 36; i++) {
                ItemStack stack = inventory.getItem(i);
                if (!stack.isEmpty() && stack.getItem().toString().contains("ammo")) reserve += stack.getCount();
            }
            int loaded = iGun == null ? -1 : iGun.getCurrentAmmoCount(gun);
            // 备弹里还有默认手枪 USP-S 的 24 发
            check("arena-bot-r3-m4a1s-has-cs2-magazine-20-reserve-80", loaded == 20 && reserve == 80 + 24,
                    "loaded=" + loaded + " reserve ammo items=" + reserve + " gun=" + gun);
            check("arena-bot-r3-full-magazine-cannot-reload", iGun instanceof com.tacz.guns.api.item.gun.AbstractGunItem item
                            && !item.canReload(client.player, gun),
                    "canReload with " + loaded + " rounds loaded");
        }));
        steps.add(waitPhase(3, "LIVE", 60_000L));
        steps.add(new Step(1_200L, client -> { arenaSelect(client, 0); aimAtOther(client); }));
        // 先打两枪，停一下让 host 看护甲值，再打到死
        for (int i = 0; i < 14; i++) {
            long delay = i == 0 ? 1_300L : i == 2 ? 2_600L : 450L;
            steps.add(new Step(delay, client -> {
                if (otherPlayer(client) == null || !"LIVE".equals(com.tacz.guns.csgo.client.CsgoMatchHudState.phase())) return;
                aimAtOther(client);
                log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
            }));
        }
        // 步枪击杀 300 + 每杀一名 T 全体 CT 50
        moneySteps(steps, "arena-bot-r3-kill-300-plus-ct-bonus-50", 3800 - 2900 + 300 + 50);

        steps.add(waitPhase(4, "FREEZE", 90_000L));
        moneySteps(steps, "arena-bot-r4-win-bonus-3250", 1250 + 3250);
        // R4：再走下台子一次，让 host 用刀砍残、用手雷补掉
        steps.add(waitPhase(4, "LIVE", 60_000L));
        walkOffPlatformSteps(steps);

        // ── R5：换边后是 T，带着 C4 走到 A 点下包 ──
        steps.add(waitPhase(5, "FREEZE", 90_000L));
        moneySteps(steps, "arena-bot-r5-half-time-resets-money-to-800", 800);
        steps.add(new Step(300L, client -> {
            // T 出生点在 (base+0.5, base-10)，A 点在 (base+13.5, base+0.5)
            walkTargetX = client.player.getX() + 13.0;
            walkTargetZ = client.player.getZ() + 10.5;
            check("arena-bot-r5-sides-swapped-bot-is-t",
                    !com.tacz.guns.csgo.client.CsgoMatchHudState.isCounterTerrorist(client.player.getUUID())
                            && isThrowable(client.player.getInventory().getItem(6), "lrtactical:c4"),
                    "slot 7=" + client.player.getInventory().getItem(6));
        }));
        steps.add(waitPhase(5, "LIVE", 60_000L));
        steps.add(new Step(300L, client -> arenaSelect(client, 6)));
        steps.add(new Step(500L, client -> client.options.keyUp.setDown(false), "at-site-a", client -> {
            LocalPlayer player = client.player;
            double dx = walkTargetX - player.getX();
            double dz = walkTargetZ - player.getZ();
            boolean there = dx * dx + dz * dz < 1.0;
            player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
            player.setXRot(0.0f);
            client.options.keyUp.setDown(!there);
            return there;
        }, 25_000L, null));
        // 真人是按住左键；窗口没焦点时按键不算数，这里直接发同一个包
        steps.add(new Step(800L, client -> com.tacz.guns.network.NetworkHandler.sendToServer(
                new com.tacz.guns.compat.lrtactical.ClientMessageBombPlant(0))));
        steps.add(new Step(0L, client -> check("arena-bot-r5-c4-planted", true, "HUD shows the bomb as planted"),
                "bomb-planted", client -> com.tacz.guns.csgo.client.CsgoMatchHudState.bombPlanted(), 12_000L,
                client -> arenaAction("refresh", "")));
        moneySteps(steps, "arena-bot-r5-plant-pays-300", 800 + 300);

        // ── R6：下了包但被拆：败方 1900（半场重置后等级 1）+ 下包 800 ──
        steps.add(waitPhase(6, "FREEZE", 90_000L));
        moneySteps(steps, "arena-bot-r6-planted-then-defused-pays-1900-plus-800", 1100 + 1900 + 800);
        steps.add(new Step(3_000L, client -> { }));
        return steps;
    }

    private static int heldAmmo(Minecraft client) {
        ItemStack held = client.player.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(held);
        return gun == null ? -1 : gun.getCurrentAmmoCount(held);
    }

    private static void creativeAdd(Minecraft client, int hotbarSlot, ItemStack stack) {
        client.player.getInventory().setItem(hotbarSlot, stack.copy());
        client.gameMode.handleCreativeModeItemAdd(stack, 36 + hotbarSlot);
    }

    private static boolean isAttachment(ItemStack stack, String id) {
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        return attachment != null && Identifier.parse(id).equals(attachment.getAttachmentId(stack));
    }

    private static boolean isThrowable(ItemStack stack, String id) {
        return stack.getItem() instanceof ThrowableCompatItem item
                && Identifier.parse(id).equals(item.getThrowableId(stack));
    }

    /** GUI 图标图集用来查重的 key（{@code GuiItemAtlas} 用它决定两个物品是不是同一张图）。 */
    private static Object guiIdentity(Minecraft client, LocalPlayer player, ItemStack stack) {
        TrackingItemStackRenderState state = new TrackingItemStackRenderState();
        client.getItemModelResolver().updateForTopItem(state, stack, ItemDisplayContext.GUI, client.level, player, 0);
        return state.getModelIdentity();
    }

    /**
     * 和 Bridge 的 {@code ProxyGunFactory} 写出来的结构一致的代理纸，再走客户端真实的还原路径。
     */
    private static ItemStack bridgeGun(String gunId, Map<AttachmentType, String> attachments) {
        ItemStack proxy = new ItemStack(Items.PAPER);
        CompoundTag tag = ItemNbt.getOrCreateTag(proxy);
        tag.putBoolean(IGun.VANILLA_PROXY_MARKER, true);
        tag.putString("TaczBridgeProxyType", "gun");
        tag.putString(GunItemDataAccessor.GUN_ID_TAG, gunId);
        tag.putString("GunInstanceId", "self-check-" + gunId);
        tag.putString(GunItemDataAccessor.GUN_FIRE_MODE_TAG, "SEMI");
        tag.putInt(GunItemDataAccessor.GUN_CURRENT_AMMO_COUNT_TAG, 5);
        tag.putBoolean(GunItemDataAccessor.GUN_HAS_BULLET_IN_BARREL, true);
        tag.putBoolean(GunItemDataAccessor.GUN_ATTACHMENT_LOCK, false);
        tag.putInt("GunDurability", 0);
        tag.putInt("GunMaxDurability", 1000);
        attachments.forEach((type, attachmentId) -> {
            // {count:1,id:"tacz:attachment",components:{"minecraft:custom_data":{AttachmentId:"..."}}}
            CompoundTag customData = new CompoundTag();
            customData.putString("AttachmentId", attachmentId);
            CompoundTag components = new CompoundTag();
            components.put("minecraft:custom_data", customData);
            CompoundTag item = new CompoundTag();
            item.putInt("count", 1);
            item.putString("id", "tacz:attachment");
            item.put("components", components);
            tag.put(GunItemDataAccessor.GUN_ATTACHMENT_BASE + type.name(), item);
        });
        ItemStack rebuilt = ProxyGunRebuilder.tryRebuild(proxy);
        if (rebuilt == proxy) {
            throw new IllegalStateException("proxy gun was not rebuilt: " + gunId);
        }
        return rebuilt;
    }

    private static void hold(LocalPlayer player, ItemStack stack) {
        Inventory inventory = player.getInventory();
        inventory.setItem(inventory.getSelectedSlot(), stack);
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            pass++;
        } else {
            fail++;
        }
        GunMod.LOGGER.info("[SELF-CHECK] {} {}: {}", ok ? "PASS" : "FAIL", name, detail);
    }

    private static void finish(Minecraft client, long now) {
        GunMod.LOGGER.info("[SELF-CHECK] RESULT pass={} fail={}", pass, fail);
        advance(Stage.DONE, now);
        client.stop();
    }

    private static void advance(Stage next, long now) {
        stage = next;
        stageSince = now;
    }

    private static void log(String message) {
        GunMod.LOGGER.info("[SELF-CHECK] {}", message);
    }
}
