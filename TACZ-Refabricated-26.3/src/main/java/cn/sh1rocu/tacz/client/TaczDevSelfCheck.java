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
    private static final boolean SHOTS = System.getProperty("tacz.dev.shots") != null;
    private static final boolean ENABLED = Boolean.getBoolean("tacz.dev.selfcheck") || TaczDevPackAudit.ENABLED || SHOTS;
    private static final List<Step> SHOT_STEPS = shotSteps();
    private static int shotIndex;
    private static int shotTicks;

    private static final String SERVER = System.getProperty("tacz.dev.selfcheck.server", "").trim();
    private static final boolean ONLINE = !SERVER.isEmpty();

    private enum Stage { TITLE, LIST, CREATE, JOINING, STATIC_CHECKS, HOLD_BARE, HOLD_SILENCED, ONLINE_JOIN, ONLINE_RUN, BETWEEN, PACK_AUDIT, SHOTS, DONE }

    /**
     * 联机步骤：上一步完成后等 {@code delayMs} 再执行。带 {@code gate} 的步骤先等条件成立
     * （等的时候每 2 秒跑一次 {@code whileWaiting}），超过 {@code timeoutMs} 记一次失败并结束。
     */
    record Step(long delayMs, java.util.function.Consumer<Minecraft> action, String label,
                        java.util.function.Predicate<Minecraft> gate, long timeoutMs,
                        java.util.function.Consumer<Minecraft> whileWaiting) {
        Step(long delayMs, java.util.function.Consumer<Minecraft> action) {
            this(delayMs, action, null, null, 0L, null);
        }
    }

    /** -PtaczArenaRole=host|bot：两个客户端在测试服上打一场脚本化的对局（见 arenaHostSteps / arenaBotSteps）。 */
    private static final String[] ARENA_ROLES = System.getProperty("tacz.dev.arena.role", "").trim().split("\\+");
    private static String ARENA_ROLE = ARENA_ROLES[0];
    private static final String ARENA_MAP = "selftest";
    /** 玩家房间：地图发布后只是模板，要有人按模板开房才有房间可进。 */
    private static final String ARENA_ROOM = "selfroom";
    private static List<Step> ONLINE_STEPS = stepsOf();

    private static List<Step> stepsOf() {
        return ARENA_ROLE.equals("-") ? List.of() : ARENA_ROLE.equals("host") ? arenaHostSteps()
            : ARENA_ROLE.equals("bot") ? arenaBotSteps()
            : ARENA_ROLE.equals("host2") ? extraHostSteps()
            : ARENA_ROLE.equals("bot2") ? extraBotSteps()
            : ARENA_ROLE.equals("again") ? reconnectHostSteps()
            : ARENA_ROLE.equals("dedicated") ? dedicatedSteps()
            : ARENA_ROLE.equals("four") ? fourHostSteps()
            : ARENA_ROLE.equals("botfour") ? fourGuestSteps("botfour", false)
            : ARENA_ROLE.equals("mate3") ? fourGuestSteps("mate3", true)
            : ARENA_ROLE.equals("mate4") ? fourGuestSteps("mate4", false)
            : ARENA_ROLE.equals("botagain") ? reconnectBotSteps()
            : ARENA_ROLE.equals("late") ? lateHostSteps()
            : ARENA_ROLE.equals("botlate") ? lateBotSteps()
            : ARENA_ROLE.equals("matelate") ? lateMateSteps()
            : ARENA_ROLE.equals("nade") ? grenadeWorldSteps()
            : ARENA_ROLE.equals("feel") ? feelHostSteps()
            : ARENA_ROLE.equals("drops") ? TaczDevDrops.hostSteps()
            : ARENA_ROLE.equals("botdrops") ? TaczDevDrops.mateSteps()
            : ARENA_ROLE.equals("pistol") ? TaczDevDrops.pistolHostSteps()
            : ARENA_ROLE.equals("botpistol") ? TaczDevDrops.pistolMateSteps()
            : ARENA_ROLE.equals("calls") ? TaczDevCalls.hostSteps()
            : ARENA_ROLE.startsWith("matecalls") ? TaczDevCalls.mateSteps(ARENA_ROLE, ARENA_ROLE.equals("matecalls1"))
            : ARENA_ROLE.equals("botcalls") ? TaczDevCalls.enemySteps()
            : ARENA_ROLE.equals("arms") ? TaczDevArms.hostSteps()
            : ARENA_ROLE.equals("radar") ? TaczDevSpots.hostSteps()
            : ARENA_ROLE.equals("fire") ? TaczDevFire.hostSteps()
            : ARENA_ROLE.equals("botfire") ? TaczDevFire.guestSteps()
            : ARENA_ROLE.equals("zeus") ? TaczDevZeus.hostSteps()
            : ARENA_ROLE.equals("botzeus") ? TaczDevZeus.guestSteps()
            : ARENA_ROLE.equals("smoke") ? TaczDevSmoke.hostSteps()
            : ARENA_ROLE.equals("botsmoke") ? TaczDevSmoke.guestSteps()
            : ARENA_ROLE.equals("map") ? TaczDevMap.hostSteps()
            : ARENA_ROLE.equals("botmap") ? TaczDevMap.guestSteps()
            : ARENA_ROLE.equals("keys") ? TaczDevKeys.hostSteps()
            : ARENA_ROLE.equals("botkeys") ? TaczDevKeys.guestSteps()
            : ARENA_ROLE.equals("mateeyes") || ARENA_ROLE.equals("botradar") ? TaczDevSpots.otherSteps(ARENA_ROLE)
            : ARENA_ROLE.equals("botarms") ? TaczDevArms.guestSteps()
            : ARENA_ROLE.equals("fresh") ? TaczDevNew.hostSteps()
            : ARENA_ROLE.startsWith("matefresh") ? TaczDevNew.mateSteps(ARENA_ROLE)
            : ARENA_ROLE.equals("botfresh") ? TaczDevNew.enemySteps()
            : ARENA_ROLE.equals("more") ? TaczDevMore.hostSteps()
            : ARENA_ROLE.equals("matemore1") ? TaczDevMore.mateSteps()
            : ARENA_ROLE.equals("botmore") ? TaczDevMore.enemySteps()
            : ARENA_ROLE.equals("draw") ? TaczDevNew.drawHostSteps()
            : ARENA_ROLE.equals("botdraw") ? TaczDevNew.drawEnemySteps()
            : ARENA_ROLE.equals("votes") ? TaczDevCalls.votesHostSteps()
            : ARENA_ROLE.equals("matevotes1") ? TaczDevCalls.votesMateSteps()
            : ARENA_ROLE.equals("matevotes2") ? TaczDevCalls.votesSecondEnemySteps()
            : ARENA_ROLE.equals("botvotes") ? TaczDevCalls.votesEnemySteps()
            : ARENA_ROLE.equals("ends") ? TaczDevEnds.hostSteps()
            : ARENA_ROLE.equals("mateends1") ? TaczDevEnds.mateSteps()
            : ARENA_ROLE.equals("botends") ? TaczDevEnds.enemySteps()
            : ARENA_ROLE.equals("rest") ? TaczDevRest.hostSteps()
            : ARENA_ROLE.startsWith("mate3") && ARENA_ROLE.length() > 5 ? TaczDevRest.mateSteps(ARENA_ROLE, ARENA_ROLE.equals("mate31"))
            : ARENA_ROLE.equals("botrest") ? TaczDevRest.enemySteps()
            : ARENA_ROLE.equals("proof") ? TaczDevProof.hostSteps()
            : ARENA_ROLE.equals("mateproof1") ? TaczDevProof.mateSteps()
            : ARENA_ROLE.equals("botproof") ? TaczDevProof.enemySteps()
            : ARENA_ROLE.equals("laser") ? laserSteps()
            : ARENA_ROLE.equals("botfeel") ? feelBotSteps() : java.util.Objects.requireNonNullElseGet(TaczDevRoles.of(ARENA_ROLE), TaczDevSelfCheck::onlineSteps);
    }

    /** -Dtacz.dev.arena.names=materounds1=TaczMate1,...: who plays this part when several parts run in one start (a+b+c). */
    static String mate(String role) {
        for (String one : System.getProperty("tacz.dev.arena.names", "").split(",")) if (one.startsWith(role + "=")) return one.substring(role.length() + 1);
        return "TaczMate" + role.substring(4);
    }

    /** Several parts in one start: how many games there are, and which part runs. */
    private static final int GAMES = Integer.getInteger("tacz.dev.arena.games", 1);
    private static final java.nio.file.Path CHAIN = java.nio.file.Path.of("cs2chain");
    private static int part;
    private static long chainSeen;

    /** How often the page of the game that says "You died" stood there during a match. */
    static int deathPages;
    private static boolean gateOpen;
    private static long lastWaitAction;
    private static boolean chatHooked;
    /** 对局的语音和 C4 的声音：什么时候开始放的。 */
    private static final java.util.Map<String, Long> soundsAt = new java.util.HashMap<>();
    static int baseX;
    static int baseY;
    static int baseZ;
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

    private static float healthSeen = -1.0f;

    /** 掉了多少血、当时朝哪边，出错时才知道是哪一下打的。 */
    private static void healthLog(Minecraft client) {
        if (ARENA_ROLE.isEmpty() || client.player == null) return;
        float health = client.player.getHealth();
        if (health == healthSeen) return;
        var other = otherPlayer(client);
        log("health " + healthSeen + " -> " + health + " yaw=" + Math.round(client.player.getYRot()) + " at " + client.player.position()
                + (other == null ? "" : ", other at " + other.position()));
        healthSeen = health;
    }

    private static long strikeSeen;
    private static int slashesSeen;
    private static int stabsSeen;

    /** 看到别人挥刀：第三人称的动作只有收到服务端的通知才会动。 */
    private static void strikeLog(Minecraft client) {
        var other = ARENA_ROLE.isEmpty() || client.player == null ? null : otherPlayer(client);
        if (other == null) return;
        Class<?> pose = com.tacz.guns.client.animation.third.KnifePose.class;
        Object strike = ((java.util.Map<?, ?>) secret(pose, null, "STRIKES")).get(other.getId());
        if (strike == null) return;
        long since = (long) secret(strike.getClass(), strike, "since");
        if (since == strikeSeen || since == Long.MIN_VALUE) return;
        strikeSeen = since;
        boolean stab = (boolean) secret(strike.getClass(), strike, "stab");
        if (stab) stabsSeen++;
        else slashesSeen++;
        log("sees a " + (stab ? "stab" : "slash"));
    }

    static void tick(Minecraft client) {
        healthLog(client);
        strikeLog(client);
        bombLog();
        if (!ARENA_ROLE.isEmpty()) TaczDevMatchPages.tick(client);
        if (!ARENA_ROLE.isEmpty() && client.level != null) TaczDevHitch.tick();
        if (ARENA_ROLE.equals("drops")) TaczDevDrops.tick(client);
        if (ARENA_ROLE.endsWith("fresh") || ARENA_ROLE.startsWith("matefresh")) TaczDevNew.tick(client);
        if (!ENABLED || client == null || stage == Stage.DONE) {
            return;
        }
        long now = System.currentTimeMillis();
        // 自检窗口常在后台跑：失焦自动暂停会让单人世界停 tick，流程就卡死在「等进世界」。
        client.options.pauseOnLostFocus = false;
        // 没有真的键鼠输入：10 分钟后游戏会降到每秒 10 帧，按时间走的步骤就全乱了
        client.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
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
                        // Retina 屏上帧缓冲是窗口的两倍
                        log("window " + client.getWindow().getScreenWidth() + "x" + client.getWindow().getScreenHeight() + ", framebuffer "
                                + client.getWindow().getWidth() + "x" + client.getWindow().getHeight() + ", gui " + client.getWindow().getGuiScale());
                        advance(Stage.ONLINE_RUN, now);
                    } else if (screen instanceof net.minecraft.client.gui.screens.DisconnectedScreen && now >= reconnectAt && now - stageSince < 360_000L) {
                        // A server on a busy machine lets the first try run out
                        reconnectAt = now + 25_000L;
                        log("connecting again");
                        ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(SERVER),
                                new ServerData("tacz-selfcheck", SERVER, ServerData.Type.OTHER), false, null);
                    } else if (now - stageSince >= 400_000L) {
                        check("online-join", false, "not in world after 400s, screen="
                                + (screen == null ? "null" : screen.getClass().getSimpleName()));
                        finish(client, now);
                    }
                }
                case ONLINE_RUN -> {
                    if (expectOffline) {
                        if (client.player == null || client.player != leftAs) {
                            offlineSeen = true;
                        }
                        if (client.player == null) {
                            if (now >= reconnectAt) {
                                reconnectAt = now + 25_000L;
                                log("connecting again");
                                ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(SERVER),
                                        new ServerData("tacz-selfcheck", SERVER, ServerData.Type.OTHER), false, null);
                            }
                        } else if (offlineSeen && client.player.tickCount > backAfterTicks) {
                            log("back on the server");
                            expectOffline = false;
                            gateOpen = false;
                            stageSince = now;
                        }
                        if (expectOffline && now - offlineSince > 480_000L) {
                            check("back-on-the-server", false, "not back after 480s");
                            finish(client, now);
                        }
                        return;
                    }
                    if (onlineIndex < ONLINE_STEPS.size() && othersAreDone(now)) {
                        log("the others are done with this part, this one stops at step " + onlineIndex);
                        finish(client, now);
                    } else if (client.player == null) {
                        check("online-still-connected", false, "disconnected at step " + onlineIndex
                                + ", screen=" + (screen == null ? "null" : screen.getClass().getSimpleName()));
                        finish(client, now);
                    } else if (onlineIndex >= ONLINE_STEPS.size()) {
                        finish(client, now);
                    } else {
                        if (!chatHooked) {
                            chatHooked = true;
                            client.getSoundManager().addListener((sound, events, range) -> {
                                String id = sound.getIdentifier().toString();
                                if (!id.startsWith("tacz:csgo.") || id.contains("footstep")) return;
                                soundsAt.put(id, System.currentTimeMillis());
                                log("sound " + id);
                            });
                            net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register(
                                    (message, overlay) -> { if (!overlay) { heard.add(message.getString()); log("chat: " + message.getString()); } });
                            net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.CHAT.register(
                                    (message, signed, sender, type, time) -> { heard.add(message.getString()); log("said: " + message.getString()); });
                        }
                        // 脚本化对局的窗口不收真人的鼠标：有人在窗口里点一下，脚本算好的伤害和金额就全乱了
                        if (!ARENA_ROLE.isEmpty() && client.mouseHandler.isMouseGrabbed()) {
                            client.mouseHandler.releaseMouse();
                            client.options.keyAttack.setDown(false);
                            client.options.keyUse.setDown(false);
                        }
                        // 对局里死了会弹死亡界面，不点重生就一直卡着
                        if (screen instanceof net.minecraft.client.gui.screens.DeathScreen) {
                            if (com.tacz.guns.csgo.client.CsgoMatchHudState.matchActive()) {
                                deathPages++;
                                log("the page of the game says that the player died");
                            }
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
                        } else if (now - stageSince >= step.delayMs() && (step.delayMs() < 350L && !"mark".equals(step.label())
                                || !underWay(client, now) && now - arrived >= Math.min(step.delayMs(), 500L))) {
                            step.action().accept(client);
                            onlineIndex++;
                            gateOpen = false;
                            stageSince = now;
                        }
                    }
                }
                case BETWEEN -> between(client, screen, now);
                case SHOTS -> {
                    // 这里按 tick 计（Step.delayMs 当作 tick 数用），截图要对准动画的第几 tick
                    if (TaczDevUiShots.ENABLED) {
                        if (TaczDevUiShots.tick(client)) {
                            advance(Stage.DONE, now);
                            client.stop();
                        }
                    } else if (shotIndex >= SHOT_STEPS.size()) {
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
        // 有本模组的服务端收到的是真枪，只有 Paper 那边才换成纸
        ItemStack realGun = com.tacz.guns.api.item.builder.GunItemBuilder.create().setId(Identifier.parse("tacz:ak47")).setAmmoCount(5).build();
        check("guns-go-to-the-server-as-it-knows-them", (cn.sh1rocu.tacz.util.ProxyItemStackUtil.toProxyIfNeeded(realGun).getItem() == net.minecraft.world.item.Items.PAPER) == ONLINE, "online " + ONLINE);

        // 单人世界没有比赛：M 不是我们的键，别的模组照样能用
        check("m-is-not-ours-without-matches", com.tacz.guns.csgo.client.CsgoLobbyKey.available() == ONLINE
                && com.tacz.guns.csgo.client.MatchKeys.reaches(net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(
                com.tacz.guns.csgo.client.CsgoLobbyKey.OPEN_KEY), com.tacz.guns.csgo.client.CsgoLobbyKey.OPEN_KEY) == ONLINE, "online " + ONLINE);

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
        // 假的 5 对 5：比分、按住 Tab、击杀提示、跟着弹道走的准星，不用联机就能看排版
        steps.add(new Step(2, client -> { hold(client.player, bridgeGun("cs2_wt:ak47", Map.of())); fakeMatch(client); }));
        steps.add(new Step(20, client -> { fakeMatch(client); fakeKills(client); }));
        steps.add(shot(5, "08_match_kill_feed"));
        steps.add(new Step(2, client -> { fakeMatch(client); client.options.keyPlayerList.setDown(true); }));
        steps.add(shot(5, "09_match_tab"));
        steps.add(new Step(2, client -> {
            client.options.keyPlayerList.setDown(false);
            fakeMatch(client);
            long now = System.currentTimeMillis();
            for (int i = 0; i < 12; i++) {
                com.tacz.guns.client.event.Cs2ViewRecoil.shot(Identifier.parse("cs2_wt:ak47"), "shots", now - (11 - i) * 100L, 0L, false, false, false, false);
            }
        }));
        steps.add(shot(1, "10_match_recoil"));
        steps.add(new Step(10, client -> { fakeMatch(client); fakeScore(client, true); }));
        steps.add(shot(2, "11_match_bomb_planted"));
        // 比赛界面每帧花多少：同一个画面，先不在比赛里，再一样一样加上去，最后回到没有比赛
        steps.add(new Step(10, client -> { client.options.enableVsync().set(false); client.options.framerateLimit().set(260); }));
        for (int round = 0; round < 3; round++) {
            cost(steps, "no match", client -> {
                com.tacz.guns.csgo.client.CsgoMatchHudState.clear();
                com.tacz.guns.csgo.client.CsgoBuyClientState.clear();
            });
            cost(steps, "match HUD", TaczDevSelfCheck::fakeMatch);
            cost(steps, "HUD + kill feed", client -> { fakeMatch(client); fakeKills(client); });
            cost(steps, "HUD + round result", client -> {
                fakeMatch(client);
                com.tacz.guns.csgo.client.CsgoResultPanel.round(1, 2, new com.tacz.guns.network.message.ServerMessageCsgoKill.Person(1, fakeId(client, 1), FAKE_NAMES[1]), 3, 0, "");
            });
        }
        steps.add(new Step(10, client -> { }));
        return steps;
    }

    private static long costSince, costAlloc, costCpu;

    /** One scene for four seconds: what the render thread allocates and works per frame. */
    private static void cost(List<Step> steps, String name, java.util.function.Consumer<Minecraft> scene) {
        var threads = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        steps.add(new Step(2, client -> { client.options.keyPlayerList.setDown(false); scene.accept(client); }));
        steps.add(new Step(20, client -> {
            costSince = System.nanoTime();
            costAlloc = threads.getCurrentThreadAllocatedBytes();
            costCpu = threads.getCurrentThreadCpuTime();
        }));
        steps.add(new Step(70, client -> {
            double frames = client.getFps() * (System.nanoTime() - costSince) / 1.0e9;
            log(String.format("COST %-18s fps=%d alloc=%.1f KB/frame cpu=%.3f ms/frame", name, client.getFps(),
                    (threads.getCurrentThreadAllocatedBytes() - costAlloc) / 1024.0 / frames,
                    (threads.getCurrentThreadCpuTime() - costCpu) / 1.0e6 / frames));
        }));
    }

    private static final String[] FAKE_NAMES = {"TaczSelfCheck", "Li_Lei_2008", "a_very_long_name", "Steve", "xX_Sniper_Xx",
            "Alex", "HanMeimei", "sixteen_letters_", "bob", "MaoMao233"};

    private static java.util.UUID fakeId(Minecraft client, int index) {
        return index == 0 ? client.player.getUUID() : new java.util.UUID(0L, index);
    }

    private static void fakeMatch(Minecraft client) {
        fakeScore(client, false);
        com.tacz.guns.csgo.client.CsgoMatchDetails.apply(1_900, 16_000, 20, 115);
    }

    private static void fakeScore(Minecraft client, boolean planted) {
        List<com.tacz.guns.csgo.client.CsgoMatchHudState.Face> terrorists = new ArrayList<>();
        List<com.tacz.guns.csgo.client.CsgoMatchHudState.Face> counterTerrorists = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            boolean terrorist = i >= 5;
            boolean alive = i % 4 != 2;
            (terrorist ? terrorists : counterTerrorists).add(new com.tacz.guns.csgo.client.CsgoMatchHudState.Face(
                    fakeId(client, i), FAKE_NAMES[i], alive, i == 6 && !planted));
        }
        com.tacz.guns.csgo.client.CsgoMatchHudState.apply(true, false, "LIVE", 21, 9, 11, 13, 74, planted, terrorists, counterTerrorists);
    }

    private static void fakeKills(Minecraft client) {
        String[] weapons = {"cs2_wt:awp", "cs2_wt:ak47", "cs2_wt:glock_18", "lrtactical:m67", "cs2_wt:m4a1", ""};
        int[] flags = {1 | 8, 1 | 2, 4, 0, 1 | 4 | 16, 0};
        for (int i = 0; i < weapons.length; i++) {
            int killer = i < 3 ? 0 : 5 + i % 5;
            int victim = i < 3 ? 7 + i : i % 5;
            com.tacz.guns.csgo.client.CsgoKillFeed.add(fakePerson(client, victim), weapons[i].isEmpty() ? null : fakePerson(client, killer),
                    i == 1 ? fakePerson(client, 2) : null, weapons[i], i == 3 ? "高爆手雷" : i == 5 ? "C4" : "", flags[i]);
        }
    }

    private static com.tacz.guns.network.message.ServerMessageCsgoKill.Person fakePerson(Minecraft client, int index) {
        return new com.tacz.guns.network.message.ServerMessageCsgoKill.Person(index >= 5 ? 0 : 1, fakeId(client, index), FAKE_NAMES[index]);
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
    /** A Fabric server of its own with this mod and no plugin (-PtaczArenaRole=dedicated): holes in a wall and the workbench. */
    private static List<Step> dedicatedSteps() {
        List<Step> steps = new ArrayList<>();
        steps.add(new Step(2_000L, client -> {
            LocalPlayer player = client.player;
            baseX = player.getBlockX();
            baseY = player.getBlockY();
            baseZ = player.getBlockZ();
            for (String command : new String[]{"gamemode creative", "clear", "time set noon",
                    "fill ~-3 ~ ~4 ~3 ~3 ~4 minecraft:white_concrete", "setblock ~1 ~ ~2 tacz:gun_smith_table"}) player.connection.sendCommand(command);
        }));
        // Only in creative mode, and once the client knows of it, the gun goes to the server.
        steps.add(new Step(1_500L, client -> {
            LocalPlayer player = client.player;
            TaczClientAccess.setScreen(client, new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(player, player.connection.enabledFeatures(), false));
            // The item of the mod itself: the paper of the Bridge is no gun here.
            creativeAdd(client, 0, com.tacz.guns.api.item.builder.GunItemBuilder.create().setId(Identifier.parse("tacz:ak47")).setAmmoCount(5).setAmmoInBarrel(true)
                    .setFireMode(com.tacz.guns.api.item.gun.FireMode.SEMI).build());
            TaczClientAccess.setScreen(client, null);
            player.getInventory().setSelectedSlot(0);
        }));
        steps.add(new Step(3_000L, client -> {
            client.player.setYRot(0.0f);
            client.player.setXRot(0.0f);
            ammoMark = heldAmmo(client);
            check("dedicated-table-is-there", client.level.getBlockState(new net.minecraft.core.BlockPos(baseX + 1, baseY, baseZ + 2)).getBlock() instanceof com.tacz.guns.block.AbstractGunSmithTableBlock,
                    String.valueOf(client.level.getBlockState(new net.minecraft.core.BlockPos(baseX + 1, baseY, baseZ + 2))));
        }));
        for (int i = 0; i < 4; i++) steps.add(new Step(700L, client -> {
            client.player.setYRot(0.0f);
            client.player.setXRot(0.0f);
            log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
        }));
        steps.add(new Step(1_000L, client -> {
            check("dedicated-shoots", ammoMark - heldAmmo(client) == 4, "ammo " + ammoMark + " -> " + heldAmmo(client));
            shot(client, "holes");
        }));
        steps.add(new Step(500L, client -> {
            var at = new net.minecraft.core.BlockPos(baseX + 1, baseY, baseZ + 2);
            client.gameMode.useItemOn(client.player, net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.phys.BlockHitResult(
                    net.minecraft.world.phys.Vec3.atCenterOf(at), net.minecraft.core.Direction.NORTH, at, false));
        }));
        steps.add(new Step(1_500L, client -> {
            var screen = TaczClientAccess.screen(client);
            check("dedicated-workbench-opens", screen instanceof com.tacz.guns.client.gui.GunSmithTableScreen, String.valueOf(screen));
            shot(client, "workbench");
            // A grenade, and a gun with a laser
            TaczClientAccess.setScreen(client, new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(client.player, client.player.connection.enabledFeatures(), false));
            creativeAdd(client, 1, com.tacz.guns.init.ModItems.LRTACTICAL_THROWABLE.createStack(Identifier.parse("lrtactical:smoke_grenade")));
            creativeAdd(client, 2, com.tacz.guns.api.item.builder.GunItemBuilder.create().setId(Identifier.parse("tacz:m4a1")).setAmmoCount(5)
                    .setFireMode(com.tacz.guns.api.item.gun.FireMode.SEMI).putAttachment(AttachmentType.LASER, Identifier.parse("tacz:laser_peq15")).build());
            TaczClientAccess.setScreen(client, null);
            client.player.getInventory().setSelectedSlot(1);
        }));
        steps.add(new Step(1_500L, client -> {
            client.player.setXRot(-30.0f);
            log("throw -> " + throwHeld(client));
        }));
        steps.add(new Step(500L, client -> check("dedicated-a-grenade-flies", nadesInWorld(client) == 1, nadesInWorld(client) + " in the world")));
        steps.add(new Step(1_000L, client -> client.player.getInventory().setSelectedSlot(2)));
        steps.add(new Step(1_000L, client -> {
            ItemStack gun = client.player.getMainHandItem().copy();
            if (!(gun.getItem() instanceof IGun iGun)) return;
            var laser = iGun.getAttachmentTag(gun, AttachmentType.LASER);
            log("laser " + laser);
            com.tacz.guns.api.item.nbt.AttachmentItemDataAccessor.setLaserColorToTag(laser, 0x123456);
            iGun.setAttachmentTag(gun, AttachmentType.LASER, laser);
            // From a copy: what is in the hand shows then what the server has.
            com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.network.message.ClientMessageLaserColor(gun, 2));
        }));
        steps.add(new Step(1_000L, client -> client.player.connection.sendCommand("data get entity @s SelectedItem")));
        steps.add(new Step(1_000L, client -> check("dedicated-the-server-keeps-the-laser", heard.stream().anyMatch(line -> line.contains(String.valueOf(0x123456))), "")));
        return steps;
    }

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
            // 3 秒、0.5 秒一刀：6 刀（0 / 0.5 / … / 2.5），第 3 秒那一刀可能赶上
            check("online-knife-hold-repeats-at-interval", swings >= 5 && swings <= 7, "swings in 3s=" + swings);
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
    static void arenaAction(String action, String value) {
        com.tacz.guns.network.NetworkHandler.sendToServer(
                new com.tacz.guns.network.message.ClientMessageCsgoAction(action, value, java.util.UUID.randomUUID()));
    }

    private static java.util.function.Predicate<Minecraft> phaseGate(int round, String phase) {
        return client -> com.tacz.guns.csgo.client.CsgoMatchHudState.matchActive()
                && com.tacz.guns.csgo.client.CsgoMatchHudState.roundNumber() == round
                && phase.equals(com.tacz.guns.csgo.client.CsgoMatchHudState.phase());
    }

    static Step waitPhase(int round, String phase, long timeoutMs) {
        return new Step(0L, client -> log("reached round " + round + " " + phase), "r" + round + "-" + phase,
                phaseGate(round, phase), timeoutMs, client -> arenaAction(
                // 房主改规则会清掉准备，开赛也可能早了一步：没开成就再来一次
                matchActive() || round != 1 ? "refresh" : ARENA_ROLE.startsWith("bot") ? "ready" : "start", ""));
    }

    /** 等服务端把最新余额推过来，再核对。 */
    private static void moneySteps(List<Step> steps, String name, int expected) {
        steps.add(new Step(1_500L, client -> arenaAction("refresh", "")));
        steps.add(new Step(1_200L, client -> check(name,
                com.tacz.guns.csgo.client.CsgoBuyClientState.balance() == expected,
                "balance=" + com.tacz.guns.csgo.client.CsgoBuyClientState.balance() + " expected=" + expected)));
    }

    static void buyStep(List<Step> steps, String itemId) {
        steps.add(new Step(500L, client -> arenaAction("buy_item", itemId)));
    }

    /** 菜单上的价格就是现在要付的价格；问价格的时候菜单不会自己打开。 */
    private static void menuPrices(List<Step> steps, String name, java.util.function.Predicate<com.tacz.guns.csgo.client.CsgoBuyClientState.Entry> right) {
        steps.add(new Step(300L, client -> arenaAction("buy", "refresh")));
        steps.add(new Step(700L, client -> {
            var entries = com.tacz.guns.csgo.client.CsgoBuyClientState.entries();
            var wrong = entries.stream().filter(right.negate()).map(entry -> entry.id() + "=" + entry.price()).toList();
            check(name, !entries.isEmpty() && wrong.isEmpty() && TaczClientAccess.screen(client) == null,
                    entries.size() + " entries, wrong " + wrong + ", screen " + TaczClientAccess.screen(client));
        }));
    }

    static net.minecraft.world.entity.player.Player otherPlayer(Minecraft client) {
        for (var candidate : client.level.players()) {
            if (candidate != client.player && !candidate.isSpectator()) return candidate;
        }
        return null;
    }

    /** 对准另一名玩家的胸口。 */
    static boolean aimAtOther(Minecraft client) {
        return aimAtOther(client, 1.2);
    }

    /** 对准另一名玩家脚底往上 {@code height} 格的位置：0.6 腿、0.95 腹、1.2 胸、1.65 头。 */
    static boolean aimAtOther(Minecraft client, double height) {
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
    static boolean throwHeld(Minecraft client) {
        ItemStack held = client.player.getMainHandItem();
        if (!(held.getItem() instanceof com.tacz.guns.compat.lrtactical.ThrowableCompatItem item)) return false;
        var data = com.tacz.guns.resource.CommonAssetsManager.get().getThrowableIndex(item.getThrowableId(held));
        if (data == null) return false;
        com.tacz.guns.compat.lrtactical.ThrowableCompatRuntime.throwItemClient(client.player, held, data,
                com.tacz.guns.compat.lrtactical.ThrowForce.RIGHT);
        return true;
    }

    private static double walkTargetX;
    private static double walkTargetZ;

    /** 走下台子（CT 出生在台子朝 -Z 的那条边上），落地后再往下走。 */
    static void walkOffPlatformSteps(List<Step> steps) {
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

    static java.util.function.Predicate<Minecraft> landedGate() {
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

    static void arenaSelect(Minecraft client, int slot) {
        TaczClientAccess.setScreen(client, null);
        client.player.getInventory().setSelectedSlot(slot);
    }

    private static List<Step> arenaHostSteps() {
        List<Step> steps = new ArrayList<>();
        mapSteps(steps);
        firstMatchSteps(steps);
        return steps;
    }

    static void mapSteps(List<Step> steps) {
        steps.add(new Step(1_500L, client -> {
            LocalPlayer player = client.player;
            baseX = player.getBlockX();
            baseY = player.getBlockY();
            baseZ = player.getBlockZ();
            log("arena base " + baseX + " " + baseY + " " + baseZ);
            tell("arena-base", baseX + " " + baseY + " " + baseZ);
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
            // The server notes where he stands: on a busy machine the way there can take longer than the pause
            steps.add(new Step(0L, client -> { }, "at-" + point[4].substring(18).replace(' ', '-'), client -> Math.abs(client.player.getX() - baseX - Double.parseDouble(point[0])) < 0.4
                    && Math.abs(client.player.getZ() - baseZ - Double.parseDouble(point[2])) < 0.4, 20_000L, null));
            steps.add(new Step(700L, client -> client.player.connection.sendCommand(point[4])));
        }
        steps.add(new Step(700L, client -> client.player.connection.sendCommand("csgo admin draft timings 12 70 40")));
        steps.add(new Step(700L, client -> client.player.connection.sendCommand("csgo admin draft limits 2 10 5")));
        steps.add(new Step(700L, client -> client.player.connection.sendCommand("csgo admin draft status")));
        steps.add(new Step(1_000L, client -> client.player.connection.sendCommand("csgo admin draft publish")));
        steps.add(new Step(0L, client -> check("arena-map-published", true, "map " + ARENA_MAP + " is listed as published"),
                "room-listed", client -> com.tacz.guns.csgo.client.CsgoBuyClientState.rooms().stream()
                .anyMatch(room -> ARENA_MAP.equalsIgnoreCase(room.id())
                        && ("MAP_TEMPLATE".equals(room.state()) || "LOBBY".equals(room.state()))),
                30_000L, client -> arenaAction("refresh", "")));
    }

    private static void firstMatchSteps(List<Step> steps) {
        steps.add(new Step(1_000L, client -> {
            client.player.connection.sendCommand("gamemode survival");
            // 房间ID|名字|模式|最少|最多|目标胜场|押注|友伤|中途加入|观战|地图模板；房主默认进 CT
            arenaAction("create_room", ARENA_ROOM + "|" + ARENA_ROOM + "|DEFUSAL|2|10|5|0|false|true|true|" + ARENA_MAP);
        }));
        openRules(steps);
        ruleClicks(steps, "C4 爆炸倒计时", false, false, 3);
        ruleIs(steps, "arena-rules-bomb-25-seconds", "C4 爆炸倒计时", "25 秒");
        steps.add(new Step(500L, client -> client.player.closeContainer()));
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
        steps.add(new Step(600L, client -> {
            aimAtOther(client);
            com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.LIGHT);
        }));
        steps.add(new Step(600L, client -> {
            aimAtOther(client);
            com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.HEAVY);
        }));
        // On a busy machine one of the three may have been lost
        steps.add(new Step(0L, client -> { }, "r1-the-bot-is-dead", client -> com.tacz.guns.csgo.client.CsgoBuyClientState.balance() != 800 || !"LIVE".equals(com.tacz.guns.csgo.client.CsgoMatchHudState.phase()), 12_000L, client -> {
            if (otherPlayer(client) == null) return;
            aimAtOther(client);
            com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.HEAVY);
        }));
        moneySteps(steps, "arena-r1-knife-kill-pays-1500", 800 + 1500);

        // ── R2：买东西，步枪击杀 ──
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        moneySteps(steps, "arena-r2-win-bonus-3250", 800 + 1500 + 3250);
        buyStep(steps, "cs2_wt:ak47");
        buyStep(steps, "KEVLAR");
        menuPrices(steps, "arena-r2-menu-shows-350-for-the-helmet", entry -> !entry.id().equals("KEVLAR_HELMET") || entry.price() == 350);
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
        steps.add(new Step(1_300L, client -> check("arena-r2-smoke-thrown", throwHeld(client),
                "held=" + client.player.getMainHandItem())));
        steps.add(new Step(0L, client -> check("arena-r2-smoke-is-cs2-sized",
                com.tacz.guns.client.bridge.SmokeVisualStore.largest() > 100 && com.tacz.guns.client.bridge.SmokeVisualStore.largest() < 170,
                "cells=" + com.tacz.guns.client.bridge.SmokeVisualStore.largest()),
                "smoke-up", client -> com.tacz.guns.client.bridge.SmokeVisualStore.activeCount() >= 1, 15_000L, null));
        steps.add(new Step(0L, client -> check("arena-r2-smoke-hides-the-enemy", true, "enemy no longer sent to this client"),
                "enemy-hidden", client -> otherPlayer(client) == null, 8_000L, null));
        // ── 高爆：丢进烟里，烟被吹散、对面重新看得见，然后烟涌回来 ──
        steps.add(new Step(300L, client -> {
            arenaSelect(client, 3);
            client.player.setXRot(80.0f);
            heHealthMark = client.player.getHealth();
        }));
        steps.add(new Step(1_300L, client -> check("arena-r2-he-thrown", throwHeld(client),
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
            check("arena-r2-own-he-hurts-a-little", health < heHealthMark && health > heHealthMark - 70.0f,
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
        buyStep(steps, "KEVLAR");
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
        steps.add(new Step(600L, client -> {
            aimAtOther(client);
            com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.LIGHT);
        }));
        steps.add(new Step(900L, client -> {
            arenaSelect(client, 3);
            client.player.setXRot(80.0f);
        }));
        steps.add(new Step(1_300L, client -> check("arena-r4-he-thrown", throwHeld(client),
                "held=" + client.player.getMainHandItem())));
        // 雷炸的时候手里拿的是刀：击杀奖励要按手雷算（300），不能按手里的刀算（1500）
        steps.add(new Step(400L, client -> arenaSelect(client, 2)));
        steps.add(new Step(0L, client -> log("round 4 ended by the grenade"), "r4-ENDED",
                phaseGate(4, "ENDED"), 12_000L, null));
        moneySteps(steps, "arena-r4-grenade-kill-pays-300-not-the-knife-1500", 5800 - 300 - 650 + 300);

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
                "r5-over", client -> phaseGate(5, "ENDED").test(client) || phaseGate(6, "FREEZE").test(client), 25_000L, null));

        // ── R6：拆弹 300 + 拆弹获胜 3500 ──
        steps.add(waitPhase(6, "FREEZE", 90_000L));
        steps.add(new Step(0L, client -> {
            long line = soundsAt.getOrDefault("tacz:csgo.c4_defused", 0L);
            long win = soundsAt.getOrDefault("tacz:csgo.counter_terrorists_win", 0L);
            check("arena-r5-defuse-line-then-the-win", line > 0L && win - line >= 1_800L && win - line <= 2_600L, "the win came " + (win - line) + " ms after the line");
        }));
        moneySteps(steps, "arena-r6-defuse-pays-300-and-win-3500", 400 + 300 + 3500);
        steps.add(new Step(2_000L, client -> client.player.connection.sendCommand("csgo admin close " + ARENA_ROOM)));
        arenaHostSecondMatch(steps);
    }

    // ── 第二场：4 胜制，专门跑从没实打过的规则 ──
    //   R1 host(T) 下包炸 → R2 没人下包、时间到（活着的 T 没钱）、丢枪捡枪、闪光 → R3 bot 打死 host
    //   换边 → R4 host(CT) 打死 bot → R5 bot(T) 下包炸 → R6 host 打死 bot → 3:3 → R7 加时，新星爆头
    private static final String ARENA_ROOM2 = "selfroom2";
    private static final String ARENA_ROOM3 = "selfroom3";
    private static int reserveMark;
    private static long nextShot;
    private static long speedFrom;
    private static double speedStart;
    private static long speedTo;
    private static double speedLeft;

    private static com.tacz.guns.csgo.client.CsgoRoomState.Rule rule(String label) {
        var room = com.tacz.guns.csgo.client.CsgoRoomState.room();
        return room == null ? null : room.rules().stream().filter(rule -> rule.label().equals(label)).findFirst().orElse(null);
    }

    static String ruleText(String label) {
        var rule = rule(label);
        return rule == null ? "missing" : rule.text(rule.value());
    }

    /** 规则界面里点加号或减号；{@code tens} 表示点十倍的次数。不能改的人没有这些按钮，什么也不会发生。 */
    static void ruleClicks(List<Step> steps, String label, boolean up, boolean tens, int times) {
        for (int i = 0; i < times; i++) {
            steps.add(new Step(30L, client -> {
                var rule = rule(label);
                if (rule == null || !(TaczClientAccess.screen(client) instanceof com.tacz.guns.csgo.client.CsgoRulesScreen screen)) {
                    check("rules-" + label, false, "no rules screen");
                    return;
                }
                screen.press(label + " " + (rule.choice() ? up ? "›" : "‹" : up ? "+" : "−"), false);
            }));
            if (tens) for (int more = 0; more < 9; more++) steps.add(steps.getLast());
        }
    }

    private static void ruleIs(List<Step> steps, String name, String label, String text) {
        steps.add(new Step(1_700L, client -> check(name, text.equals(ruleText(label)), label + ": " + ruleText(label))));
    }

    static void openRules(List<Step> steps) {
        steps.add(new Step(1_000L, client -> client.player.connection.sendCommand("csgo rules")));
        steps.add(new Step(300L, client -> log("rules screen open: " + ruleText("回合时间")), "rules-open",
                client -> TaczClientAccess.screen(client) instanceof com.tacz.guns.csgo.client.CsgoRulesScreen && rule("回合时间") != null, 5_000L, null));
    }

    static boolean live(int round) {
        return com.tacz.guns.csgo.client.CsgoMatchHudState.roundNumber() == round
                && "LIVE".equals(com.tacz.guns.csgo.client.CsgoMatchHudState.phase());
    }

    private static int reserveRounds(Minecraft client) {
        int reserve = 0;
        for (int i = 9; i < 36; i++) {
            ItemStack stack = client.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.getItem().toString().contains("ammo")) reserve += stack.getCount();
        }
        return reserve;
    }

    static void shot(Minecraft client, String name) {
        net.minecraft.client.Screenshot.grab(client.gameDirectory, "cs2_" + ARENA_ROLE + "_" + name + ".png",
                client.gameRenderer.mainRenderTarget(), 1, message -> { });
    }

    private static int bombPlaces;
    private static boolean droppedSeen;
    private static final org.joml.Vector3d BOMB_NOW = new org.joml.Vector3d();
    private static final org.joml.Vector3d BOMB_LAST = new org.joml.Vector3d();

    /** 每 tick 看一眼掉在地上的 C4 在哪里：下落时位置要跟着变，CT 一次都不该收到。 */
    private static void bombLog() {
        if (!com.tacz.guns.client.bridge.BridgeBombClient.isDropped() || !com.tacz.guns.client.bridge.BridgeBombClient.lying(BOMB_NOW)) return;
        droppedSeen = true;
        if (BOMB_NOW.distance(BOMB_LAST) > 0.02) bombPlaces++;
        BOMB_LAST.set(BOMB_NOW);
    }

    /** 把 C4 扔出去，看屏幕上的标记，再捡回来。 */
    private static void droppedC4Steps(List<Step> steps) {
        steps.add(new Step(300L, client -> {
            arenaSelect(client, 6);
            client.player.setYRot((float) Math.toDegrees(Math.atan2(-(walkTargetX - client.player.getX()), walkTargetZ - client.player.getZ())));
            client.player.setXRot(5.0f);
            bombPlaces = 0;
        }));
        steps.add(new Step(600L, client -> client.player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerActionPacket(
                net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS,
                net.minecraft.core.BlockPos.ZERO, net.minecraft.core.Direction.DOWN))));
        steps.add(new Step(50L, client -> client.player.getInventory().setItem(6, ItemStack.EMPTY)));
        steps.add(new Step(1_700L, client -> {
            boolean there = com.tacz.guns.client.bridge.BridgeBombClient.lying(BOMB_NOW);
            double far = Math.sqrt(client.player.distanceToSqr(BOMB_NOW.x, BOMB_NOW.y, BOMB_NOW.z));
            check("arena2-r1-dropped-c4-has-a-marker", there && com.tacz.guns.client.bridge.BridgeBombClient.isDropped() && far < 12.0, "distance " + far);
            check("arena2-r1-the-marker-follows-the-fall", bombPlaces >= 5, bombPlaces + " places on the way");
            shot(client, "c4_front");
            client.player.setYRot(client.player.getYRot() + 130.0f);
        }));
        steps.add(new Step(500L, client -> shot(client, "c4_behind")));
        steps.add(new Step(300L, client -> client.options.keyUp.setDown(false), "c4-picked-up", client -> {
            if (com.tacz.guns.client.bridge.BridgeBombClient.lying(BOMB_NOW)) {
                client.player.setYRot((float) Math.toDegrees(Math.atan2(-(BOMB_NOW.x - client.player.getX()), BOMB_NOW.z - client.player.getZ())));
            }
            boolean back = isThrowable(client.player.getInventory().getItem(6), "lrtactical:c4");
            client.options.keyUp.setDown(!back);
            return back;
        }, 12_000L, null));
        steps.add(new Step(300L, client -> check("arena2-r1-marker-gone-after-the-pickup",
                !com.tacz.guns.client.bridge.BridgeBombClient.lying(BOMB_NOW), "still at " + BOMB_NOW)));
    }

    /** T 从出生点走到 A 点下包（出生点 (0.5,-10)，A 点 (13.5,0.5)）。 */
    static void plantSteps(List<Step> steps, int round) {
        steps.add(new Step(300L, client -> {
            walkTargetX = client.player.getX() + 13.0;
            walkTargetZ = client.player.getZ() + 10.5;
            speedFrom = 0L;
            speedTo = 0L;
            speedStart = 0.0;
        }));
        steps.add(waitPhase(round, "LIVE", 60_000L));
        if (round == 1 && ARENA_ROLE.equals("host")) droppedC4Steps(steps);
        steps.add(new Step(300L, client -> arenaSelect(client, 6)));
        steps.add(new Step(500L, client -> client.options.keyUp.setDown(false), "m2-at-site-a", client -> {
            double dx = walkTargetX - client.player.getX();
            double dz = walkTargetZ - client.player.getZ();
            double left = Math.sqrt(dx * dx + dz * dz);
            boolean there = left < 1.0;
            if (speedStart == 0.0) speedStart = left;
            // 跑起来以后才开始计时
            if (left < 12.0 && speedStart - left > 2.5 && speedFrom == 0L) { speedFrom = client.player.tickCount; speedLeft = left; }
            if (left < 3.0 && speedTo == 0L) { speedTo = client.player.tickCount; speedLeft -= left; }
            client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
            client.player.setXRot(0.0f);
            client.options.keyUp.setDown(!there);
            return there;
        }, 25_000L, null));
        steps.add(new Step(0L, client -> {
            // C4 在手 250 单位/秒 × 0.0254 = 6.35 格/秒
            double speed = speedLeft / ((speedTo - speedFrom) / 20.0);
            check("arena2-r" + round + "-runs-at-cs2-speed", Math.abs(speed - 6.35) < 0.4,
                    String.format(java.util.Locale.ROOT, "%.2f blocks per second, CS2 6.35", speed));
        }));
        steps.add(new Step(800L, client -> com.tacz.guns.network.NetworkHandler.sendToServer(
                new com.tacz.guns.compat.lrtactical.ClientMessageBombPlant(0))));
        steps.add(new Step(0L, client -> check("arena2-r" + round + "-c4-planted", true, "HUD shows the bomb"),
                "m2-bomb-planted", client -> com.tacz.guns.csgo.client.CsgoMatchHudState.bombPlanted(), 12_000L,
                client -> arenaAction("refresh", "")));
        steps.add(new Step(2_000L, client -> shot(client, "r" + round + "_planted")));
    }

    /** 站着瞄头打，直到回合结束。 */
    static void shootHeadSteps(List<Step> steps, int round, int slot, int shots) {
        steps.add(new Step(1_500L, client -> { arenaSelect(client, slot); aimAtOther(client, 1.65); }));
        for (int i = 0; i < shots; i++) {
            steps.add(new Step(i == 0 ? 1_500L : 600L, client -> {
                if (otherPlayer(client) == null || !live(round)) return;
                aimAtOther(client, 1.65);
                log("m2 shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
            }));
        }
    }

    private static void arenaHostSecondMatch(List<Step> steps) {
        // 一堵墙挡在 A 点和 CT 台子之间：直线 15 格，绕过去 20 多格
        steps.add(new Step(3_000L, client -> client.player.connection.sendCommand("fill " + (baseX + 3) + " " + baseY + " " + (baseZ - 6)
                + " " + (baseX + 3) + " " + (baseY + 15) + " " + (baseZ + 16) + " minecraft:stone")));
        steps.add(new Step(3_000L, client -> arenaAction("create_room",
                ARENA_ROOM2 + "|" + ARENA_ROOM2 + "|DEFUSAL|2|10|4|0|false|true|true|" + ARENA_MAP)));
        steps.add(new Step(1_500L, client -> arenaAction("team_t", "")));
        openRules(steps);
        ruleIs(steps, "arena2-rules-map-sets-the-round-time", "回合时间", "70 秒");
        ruleClicks(steps, "回合时间", true, false, 1);
        ruleIs(steps, "arena2-rules-left-click-adds-a-step", "回合时间", "75 秒");
        ruleClicks(steps, "回合时间", false, false, 1);
        ruleIs(steps, "arena2-rules-right-click-takes-it-back", "回合时间", "70 秒");
        // C4 致命距离 49 -> 20 格：直线 15 格必死，绕墙约 22.6 格只掉一半血左右
        ruleClicks(steps, "C4 致命距离", false, true, 3);
        ruleClicks(steps, "C4 致命距离", true, false, 1);
        ruleIs(steps, "arena2-rules-shift-click-takes-ten-steps", "C4 致命距离", "20 格");
        steps.add(new Step(300L, client -> arenaAction("ready", "")));
        steps.add(new Step(500L, client -> arenaAction("start", "")));
        steps.add(new Step(1_500L, client -> check("arena2-no-start-while-the-rules-are-open",
                !com.tacz.guns.csgo.client.CsgoMatchHudState.matchActive(), "match active="
                        + com.tacz.guns.csgo.client.CsgoMatchHudState.matchActive())));
        steps.add(new Step(500L, client -> shot(client, "rules")));
        steps.add(new Step(800L, client -> client.player.closeContainer()));
        steps.add(new Step(1_500L, client -> arenaAction("ready", "")));
        steps.add(new Step(3_000L, client -> arenaAction("start", ""), "m2-bot-joined",
                client -> com.tacz.guns.csgo.client.CsgoBuyClientState.rooms().stream()
                        .anyMatch(room -> ARENA_ROOM2.equalsIgnoreCase(room.id()) && room.ctPlayers() >= 1 && room.tPlayers() >= 1),
                120_000L, client -> arenaAction("refresh", "")));
        // bot 要晚十几秒才准备：没开成就再按一次「开始」
        steps.add(new Step(0L, client -> { }, "m2-r1-FREEZE", phaseGate(1, "FREEZE"), 60_000L, client -> arenaAction("start", "")));
        buyStep(steps, "KEVLAR");
        moneySteps(steps, "arena2-r1-kevlar-650", 150);
        steps.add(new Step(500L, client -> arenaAction("sell_item", "KEVLAR")));
        moneySteps(steps, "arena2-r1-refund-gives-650-back", 800);
        steps.add(new Step(0L, client -> check("arena2-r1-refund-takes-the-vest",
                client.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).isEmpty(), "chest slot")));
        plantSteps(steps, 1);
        steps.add(waitPhase(2, "FREEZE", 90_000L));
        moneySteps(steps, "arena2-r2-explosion-win-3500-plus-plant-300", 800 + 300 + 3500);
        buyStep(steps, "cs2_wt:ak47");
        steps.add(waitPhase(2, "LIVE", 60_000L));
        steps.add(new Step(1_000L, client -> {
            arenaSelect(client, 0);
            aimAtOther(client);
            client.player.setXRot(20.0f);
            reserveMark = reserveRounds(client);
        }));
        steps.add(new Step(1_000L, client -> client.player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerActionPacket(
                net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS,
                net.minecraft.core.BlockPos.ZERO, net.minecraft.core.Direction.DOWN))));
        // 真按键会先在本地清掉这一格；直接发包不会，留下的「影子枪」要自己清
        steps.add(new Step(50L, client -> client.player.getInventory().setItem(0, ItemStack.EMPTY)));
        steps.add(new Step(1_000L, client -> check("arena2-r2-dropped-ak-takes-its-90-spare-rounds",
                client.player.getInventory().getItem(0).isEmpty() && reserveRounds(client) == reserveMark - 90,
                "spare rounds " + reserveMark + " -> " + reserveRounds(client))));
        steps.add(new Step(300L, client -> client.options.keyUp.setDown(false), "m2-gun-picked-up", client -> {
            client.player.setXRot(20.0f);
            boolean back = !client.player.getInventory().getItem(0).isEmpty();
            client.options.keyUp.setDown(!back);
            return back;
        }, 6_000L, null));
        steps.add(new Step(700L, client -> check("arena2-r2-picked-up-ak-brings-them-back",
                reserveRounds(client) == reserveMark && IGun.getIGunOrNull(client.player.getInventory().getItem(0)) != null,
                "spare rounds " + reserveRounds(client))));
        steps.add(new Step(100L, client -> shot(client, "r2_flash"), "m2-flashed", client -> {
            aimAtOther(client);
            return com.tacz.guns.client.bridge.Cs2FlashOverlay.blocking();
        }, 25_000L, null));
        steps.add(new Step(0L, client -> check("arena2-r2-flash-blinds", true, "white overlay active")));
        steps.add(waitPhase(3, "FREEZE", 90_000L));
        moneySteps(steps, "arena2-r3-surviving-t-gets-nothing-after-the-time-ran-out", 4600 - 2700);
        steps.add(waitPhase(4, "FREEZE", 120_000L));
        moneySteps(steps, "arena2-r4-second-half-800", 800);
        steps.add(waitPhase(4, "LIVE", 60_000L));
        shootHeadSteps(steps, 4, 1, 20);
        steps.add(waitPhase(5, "FREEZE", 90_000L));
        moneySteps(steps, "arena2-r5-ct-kill-350-win-3250", 800 + 350 + 3250);
        // 爆炸后 HUD 还停在 LIVE，直到停顿的 7 秒过完：引信 25 秒，27.5 秒时看血
        steps.add(new Step(300L, client -> { }, "m2-r5-planted", client -> live(5)
                && com.tacz.guns.csgo.client.CsgoMatchHudState.bombPlanted(), 90_000L, client -> arenaAction("refresh", "")));
        steps.add(new Step(42_300L, client -> check("arena2-r5-the-blast-comes-around-the-wall",
                client.player.isAlive() && !client.player.isSpectator() && client.player.getHealth() > 20.0f
                        && client.player.getHealth() < 85.0f,
                "health=" + client.player.getHealth() + " spectator=" + client.player.isSpectator())));
        steps.add(waitPhase(6, "FREEZE", 120_000L));
        moneySteps(steps, "arena2-r6-loss-after-a-win-1400", 4400 + 1400);
        steps.add(waitPhase(6, "LIVE", 60_000L));
        shootHeadSteps(steps, 6, 1, 20);
        steps.add(waitPhase(7, "FREEZE", 90_000L));
        steps.add(new Step(500L, client -> shot(client, "r7_overtime")));
        moneySteps(steps, "arena2-r7-overtime-10000", 10_000);
        steps.add(new Step(0L, client -> check("arena2-r7-overtime-keeps-the-sides",
                com.tacz.guns.csgo.client.CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()),
                "t=" + com.tacz.guns.csgo.client.CsgoMatchHudState.tScore() + " ct=" + com.tacz.guns.csgo.client.CsgoMatchHudState.ctScore())));
        buyStep(steps, "cs2_wt:nova");
        steps.add(waitPhase(7, "LIVE", 60_000L));
        walkOffPlatformSteps(steps);
        steps.add(new Step(500L, client -> arenaSelect(client, 0), "m2-landed", landedGate(), 10_000L, null));
        steps.add(walkToOther(3.0, 20_000L));
        steps.add(new Step(1_500L, client -> aimAtOther(client, 1.65)));
        steps.add(new Step(300L, client -> {
            aimAtOther(client, 1.65);
            log("m2 nova -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
        }));
        steps.add(new Step(0L, client -> check("arena2-r7-one-nova-headshot-kills", true, "round over"),
                "m2-r7-over", client -> !live(7), 3_000L, null));
        steps.add(waitPhase(8, "FREEZE", 90_000L));
        moneySteps(steps, "arena2-r8-shotgun-kill-900", 10_000 - 1050 + 900 + 50 + 3250);
        steps.add(new Step(1_000L, client -> client.player.connection.sendCommand("csgo admin close " + ARENA_ROOM2)));
        arenaHostThirdMatch(steps);
    }

    // ── 第三场：团队竞技，规则改成「40 秒、只用刀」──
    static java.util.function.Predicate<Minecraft> tdmGate(String phase) {
        return client -> com.tacz.guns.csgo.client.CsgoMatchHudState.matchActive()
                && com.tacz.guns.csgo.client.CsgoMatchHudState.tdm()
                && phase.equals(com.tacz.guns.csgo.client.CsgoMatchHudState.phase());
    }

    private static void arenaHostThirdMatch(List<Step> steps) {
        steps.add(new Step(6_000L, client -> arenaAction("create_room",
                ARENA_ROOM3 + "|" + ARENA_ROOM3 + "|TEAM_DEATHMATCH|2|10|100|0|false|true|true|" + ARENA_MAP)));
        steps.add(new Step(1_500L, client -> arenaAction("team_t", "")));
        openRules(steps);
        ruleClicks(steps, "回合时间", false, true, 12);
        ruleIs(steps, "arena3-rules-stop-at-the-limit", "回合时间", "20 秒");
        ruleClicks(steps, "回合时间", true, false, 4);
        ruleIs(steps, "arena3-rules-40-seconds", "回合时间", "40 秒");
        ruleClicks(steps, "可用武器", false, false, 1);
        ruleIs(steps, "arena3-rules-knives-only", "可用武器", "只用刀");
        steps.add(new Step(500L, client -> shot(client, "rules_tdm")));
        steps.add(new Step(800L, client -> client.player.closeContainer()));
        steps.add(new Step(1_500L, client -> arenaAction("ready", "")));
        steps.add(new Step(3_000L, client -> arenaAction("start", ""), "m3-bot-joined",
                client -> com.tacz.guns.csgo.client.CsgoBuyClientState.rooms().stream()
                        .anyMatch(room -> ARENA_ROOM3.equalsIgnoreCase(room.id()) && room.ctPlayers() >= 1 && room.tPlayers() >= 1),
                120_000L, client -> arenaAction("refresh", "")));
        steps.add(new Step(300L, client -> {
            check("arena3-no-pistol-in-a-knife-room", client.player.getInventory().getItem(1).isEmpty()
                    && !client.player.getInventory().getItem(2).isEmpty(),
                    "pistol slot=" + client.player.getInventory().getItem(1) + " knife=" + client.player.getInventory().getItem(2));
            arenaAction("buy_item", "cs2_wt:ak47");
            arenaSelect(client, 2);
        }, "m3-live", tdmGate("LIVE"), 60_000L, client -> arenaAction(
                com.tacz.guns.csgo.client.CsgoMatchHudState.matchActive() ? "refresh" : "start", "")));
        steps.add(new Step(300L, client -> { }, "m3-bot-on-the-ground", client -> {
            var other = otherPlayer(client);
            return other != null && other.getY() < client.player.getY() + 0.5 && other.onGround();
        }, 20_000L, null));
        steps.add(walkToOther(1.7, 12_000L));
        for (int i = 0; i < 3; i++) {
            boolean heavy = i == 2;
            steps.add(new Step(i == 0 ? 1_000L : 600L, client -> {
                aimAtOther(client);
                com.tacz.guns.client.gameplay.KnifeGunClient.swing(heavy ? com.tacz.guns.client.gameplay.KnifeGunClient.HEAVY
                        : com.tacz.guns.client.gameplay.KnifeGunClient.LIGHT);
            }));
        }
        steps.add(new Step(300L, client -> check("arena3-knife-kill-counts", true,
                "t=" + com.tacz.guns.csgo.client.CsgoMatchHudState.tScore()), "m3-kill",
                client -> com.tacz.guns.csgo.client.CsgoMatchHudState.tScore() >= 1, 6_000L, client -> arenaAction("refresh", "")));
        steps.add(new Step(0L, client -> check("arena3-no-rifle-for-sale-in-a-knife-room",
                client.player.getInventory().getItem(0).isEmpty(), "slot 1=" + client.player.getInventory().getItem(0))));
        steps.add(new Step(0L, client -> check("arena3-the-time-ends-the-match", true, "match is over"), "m3-over",
                client -> !com.tacz.guns.csgo.client.CsgoMatchHudState.matchActive()
                        || !"LIVE".equals(com.tacz.guns.csgo.client.CsgoMatchHudState.phase()), 60_000L, client -> arenaAction("refresh", "")));
        steps.add(new Step(8_000L, client -> { }));
    }

    private static void arenaBotThirdMatch(List<Step> steps) {
        steps.add(new Step(1_000L, client -> arenaAction("join_ct", ARENA_ROOM3), "m3-room-listed",
                client -> com.tacz.guns.csgo.client.CsgoBuyClientState.rooms().stream()
                        .anyMatch(room -> ARENA_ROOM3.equalsIgnoreCase(room.id()) && room.tPlayers() >= 1),
                120_000L, client -> arenaAction("refresh", "")));
        // 等房主改完规则再准备：改规则会清掉准备
        steps.add(new Step(12_000L, client -> client.player.connection.sendCommand("csgo rules")));
        ruleIs(steps, "arena3-bot-sees-the-rules-of-the-room", "可用武器", "只用刀");
        steps.add(new Step(300L, client -> shot(client, "rules_guest")));
        ruleClicks(steps, "可用武器", true, false, 1);
        ruleIs(steps, "arena3-bot-cannot-change-them", "可用武器", "只用刀");
        steps.add(new Step(300L, client -> client.player.closeContainer()));
        steps.add(new Step(500L, client -> arenaAction("ready", "")));
        steps.add(new Step(500L, client -> { }, "m3-live", tdmGate("LIVE"), 90_000L, client -> arenaAction("refresh", "")));
        walkOffPlatformSteps(steps);
        steps.add(new Step(0L, client -> log("m3 killed"), "m3-killed",
                client -> !client.player.isAlive() || client.player.isSpectator(), 30_000L, null));
        steps.add(new Step(1_500L, client -> check("arena3-bot-respawns-with-full-health", client.player.getHealth() >= 99.0f,
                "health=" + client.player.getHealth()), "m3-respawned",
                client -> client.player.isAlive() && !client.player.isSpectator(), 12_000L, null));
        steps.add(new Step(0L, client -> { }, "m3-over", client -> !tdmGate("LIVE").test(client), 60_000L,
                client -> arenaAction("refresh", "")));
        steps.add(new Step(4_000L, client -> { }));
    }

    private static void arenaBotSecondMatch(List<Step> steps) {
        steps.add(new Step(1_000L, client -> arenaAction("join_ct", ARENA_ROOM2), "m2-room-listed",
                client -> com.tacz.guns.csgo.client.CsgoBuyClientState.rooms().stream()
                        .anyMatch(room -> ARENA_ROOM2.equalsIgnoreCase(room.id()) && room.tPlayers() >= 1),
                120_000L, client -> arenaAction("refresh", "")));
        // 等房主改完规则再准备：改规则会清掉准备
        steps.add(new Step(12_000L, client -> { arenaAction("ready", ""); droppedSeen = false; }));
        steps.add(new Step(300L, client -> { }, "m2-r1-planted", client -> live(1)
                && com.tacz.guns.csgo.client.CsgoMatchHudState.bombPlanted(), 240_000L, client -> arenaAction(matchActive() ? "refresh" : "ready", "")));
        steps.add(new Step(0L, client -> check("arena2-bot-r1-ct-is-not-told-where-the-c4-lies", !droppedSeen, "a dropped C4 was sent to the CT side")));
        steps.add(new Step(42_300L, client -> check("arena2-bot-r1-the-blast-comes-around-the-wall",
                client.player.isAlive() && !client.player.isSpectator() && client.player.getHealth() > 20.0f
                        && client.player.getHealth() < 85.0f,
                "health=" + client.player.getHealth() + " spectator=" + client.player.isSpectator())));
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        moneySteps(steps, "arena2-bot-r2-first-loss-1900", 800 + 1900);
        buyStep(steps, "lrtactical:flash_grenade");
        steps.add(waitPhase(2, "LIVE", 60_000L));
        steps.add(new Step(12_000L, client -> { arenaSelect(client, 4); aimAtOther(client, 1.6); }));
        steps.add(new Step(1_000L, client -> {
            aimAtOther(client, 1.6);
            ItemStack held = client.player.getMainHandItem();
            boolean thrown = held.getItem() instanceof ThrowableCompatItem item;
            if (thrown) com.tacz.guns.compat.lrtactical.ThrowableCompatRuntime.throwItemClient(client.player, held,
                    com.tacz.guns.resource.CommonAssetsManager.get().getThrowableIndex(((ThrowableCompatItem) held.getItem()).getThrowableId(held)),
                    com.tacz.guns.compat.lrtactical.ThrowForce.LEFT);
            check("arena2-bot-r2-flash-thrown", thrown, "held=" + held);
        }));
        steps.add(waitPhase(3, "FREEZE", 90_000L));
        moneySteps(steps, "arena2-bot-r3-time-win-3250", 2700 - 200 + 3250);
        steps.add(waitPhase(3, "LIVE", 60_000L));
        shootHeadSteps(steps, 3, 1, 20);
        steps.add(waitPhase(5, "FREEZE", 150_000L));
        moneySteps(steps, "arena2-bot-r5-loss-1900", 800 + 1900);
        plantSteps(steps, 5);
        steps.add(waitPhase(6, "FREEZE", 90_000L));
        moneySteps(steps, "arena2-bot-r6-explosion-win", 2700 + 300 + 3500);
        steps.add(waitPhase(7, "FREEZE", 120_000L));
        moneySteps(steps, "arena2-bot-r7-overtime-10000", 10_000);
        steps.add(waitPhase(8, "FREEZE", 120_000L));
        arenaBotThirdMatch(steps);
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
        steps.add(new Step(0L, client -> check("arena-bot-r1-sees-two-slashes-and-a-stab", slashesSeen == 2 && stabsSeen == 1,
                slashesSeen + " slashes, " + stabsSeen + " stabs")));
        // 手枪局输了：连败等级从 1 起，1900
        moneySteps(steps, "arena-bot-r2-lost-pistol-round-pays-1900", 150 + 1900);
        buyStep(steps, "KEVLAR");
        moneySteps(steps, "arena-bot-r2-kevlar-again-650", 2050 - 650);

        steps.add(waitPhase(3, "FREEZE", 90_000L));
        moneySteps(steps, "arena-bot-r3-second-loss-pays-2400", 1400 + 2400);
        // M4A1-S：枪包里是 30 发，比赛里要按 CS2 的 20 发、备弹 60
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
            check("arena-bot-r3-m4a1s-has-cs2-magazine-20-reserve-60", loaded == 20 && reserve == 60 + 24,
                    "loaded=" + loaded + " reserve ammo items=" + reserve + " gun=" + gun);
            check("arena-bot-r3-full-magazine-cannot-reload", iGun instanceof com.tacz.guns.api.item.gun.AbstractGunItem item
                            && !item.canReload(client.player, gun),
                    "canReload with " + loaded + " rounds loaded");
        }));
        steps.add(waitPhase(3, "LIVE", 60_000L));
        steps.add(new Step(1_200L, client -> { arenaSelect(client, 0); aimAtOther(client); }));
        // 先打两枪，停一下让 host 看护甲值，再打到死
        for (int i = 0; i < 2; i++) {
            steps.add(new Step(i == 0 ? 1_300L : 450L, client -> {
                aimAtOther(client);
                log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
            }));
        }
        steps.add(new Step(2_600L, client -> nextShot = 0L));
        // 打到回合结束为止，马上查钱：停顿只有 7 秒，再晚胜利奖金就到账了
        steps.add(new Step(0L, client -> { }, "r3-ENDED", client -> {
            if (phaseGate(3, "ENDED").test(client)) return true;
            if (System.currentTimeMillis() >= nextShot && otherPlayer(client) != null) {
                nextShot = System.currentTimeMillis() + 450L;
                aimAtOther(client);
                IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot();
            }
            return false;
        }, 20_000L, null));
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
        moneySteps(steps, "arena-bot-r6-planted-then-defused-pays-1900-plus-600", 1100 + 1900 + 600);
        arenaBotSecondMatch(steps);
        return steps;
    }

    // ══ 第二套脚本（host2 / bot2）：钱、队友伤害、断线、中途加入、边界、观战、停服 ══
    //   两个客户端在同一台 Mac 上，用 run/cs2sync 里的空文件互相等，不靠猜时间。
    private static boolean expectOffline;
    private static boolean offlineSeen;
    private static long offlineSince;
    private static long reconnectAt;
    /** 断开或换服前的玩家对象：换服很快时可能没有一个 tick 是没有玩家的。 */
    private static LocalPlayer leftAs;
    /** 重进后过多少 tick 才算回来了；很小就是刚进来又断开。 */
    private static int backAfterTicks = 60;
    static final java.util.Set<String> heard = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final java.nio.file.Path SYNC = java.nio.file.Path.of("cs2sync");
    private static int midRound = -100;
    private static float healthMark;
    private static String vestMark = "";
    private static double placeX;
    private static double placeY;
    private static double placeZ;
    private static double outmost;
    private static int moneyMark;

    static void mark(List<Step> steps, String name) {
        steps.add(new Step(0L, client -> {
            try {
                java.nio.file.Files.createDirectories(SYNC);
                java.nio.file.Files.writeString(SYNC.resolve(name), "");
            } catch (java.io.IOException error) {
                throw new IllegalStateException(error);
            }
            log("mark " + name);
        }, "mark", null, 0L, null));
    }

    /** Tells the other client something; it is there as a whole or not at all. */
    static void tell(String name, String text) {
        try {
            java.nio.file.Files.createDirectories(SYNC);
            java.nio.file.Path part = SYNC.resolve(name + ".part-" + ARENA_ROLE);
            java.nio.file.Files.writeString(part, text);
            java.nio.file.Files.move(part, SYNC.resolve(name), java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.io.IOException error) {
            throw new IllegalStateException(error);
        }
    }

    /** @return what the other client told, empty before that */
    static String told(String name) {
        try {
            java.nio.file.Path path = SYNC.resolve(name);
            return java.nio.file.Files.exists(path) ? java.nio.file.Files.readString(path) : "";
        } catch (java.io.IOException error) {
            throw new IllegalStateException(error);
        }
    }

    static void waitMark(List<Step> steps, String name, long timeoutMs) {
        steps.add(new Step(0L, client -> { }, "mark-" + name, client -> java.nio.file.Files.exists(SYNC.resolve(name)), timeoutMs, null));
    }

    /** The host built the map: the others have to know where. */
    static void sameBase(List<Step> steps) {
        steps.add(new Step(0L, client -> {
            String[] base = told("arena-base").split(" ");
            baseX = Integer.parseInt(base[0]);
            baseY = Integer.parseInt(base[1]);
            baseZ = Integer.parseInt(base[2]);
        }, "arena-base", client -> !told("arena-base").isEmpty(), 10_000L, null));
    }

    /** Whoever has done nothing since the round began loses the C4 after 15 seconds and cannot take it up. Being moved by the console does not count. */
    static void awake(List<Step> steps) {
        steps.add(new Step(200L, client -> client.player.setYRot(client.player.getYRot() + 20.0f)));
        steps.add(new Step(200L, client -> client.player.setYRot(client.player.getYRot() - 20.0f)));
    }

    static void act(List<Step> steps, long delay, String action, String value) {
        steps.add(new Step(delay, client -> arenaAction(action, value)));
    }

    static void command(List<Step> steps, long delay, String text) {
        steps.add(new Step(delay, client -> client.player.connection.sendCommand(text)));
    }

    /** 比赛里玩家不能用命令：交给跑服务器的脚本，从控制台执行。 */
    static void console(List<Step> steps, long delay, String text) {
        steps.add(new Step(delay, client -> consoleNow(text)));
    }

    static void consoleNow(String text) {
        try {
            java.nio.file.Files.createDirectories(SYNC);
            java.nio.file.Path part = SYNC.resolve("console-" + System.nanoTime() + ".part");
            java.nio.file.Files.writeString(part, text);
            java.nio.file.Files.move(part, part.resolveSibling(part.getFileName().toString().replace(".part", ".cmd")));
        } catch (java.io.IOException error) {
            throw new IllegalStateException(error);
        }
        String[] words = text.split(" ");
        if (words.length >= 5 && words[0].equals("tp")) {
            try {
                UNDER_WAY.put(words[1], new double[]{Double.parseDouble(words[2]), Double.parseDouble(words[4]), System.currentTimeMillis()});
            } catch (NumberFormatException relative) {
                UNDER_WAY.remove(words[1]);
            }
        }
        log("console " + text);
    }

    /** Whom the console was told to put somewhere: x, z and when. On a busy machine that takes some seconds. */
    private static final java.util.Map<String, double[]> UNDER_WAY = new java.util.HashMap<>();
    private static long arrived;

    /** What aims, throws, looks or tells the others waits for them. Nobody waits longer than four seconds, or a second and a half for one who is not seen. */
    private static boolean underWay(Minecraft client, long now) {
        if (UNDER_WAY.isEmpty()) return false;
        UNDER_WAY.entrySet().removeIf(entry -> {
            double[] to = entry.getValue();
            double gone = now - to[2];
            for (var player : client.level.players()) if (player.getScoreboardName().equals(entry.getKey()))
                return gone > 4_000.0 || gone > 150.0 && Math.hypot(player.getX() - to[0], player.getZ() - to[1]) < 1.5;
            return gone > 1_500.0;
        });
        if (UNDER_WAY.isEmpty()) arrived = now;
        return !UNDER_WAY.isEmpty();
    }

    static void backAfter(int ticks) { backAfterTicks = ticks; }

    static void goOffline(List<Step> steps, boolean pullThePlug, long reconnectDelay) {
        steps.add(new Step(0L, client -> {
            expectOffline = true;
            offlineSeen = false;
            offlineSince = System.currentTimeMillis();
            reconnectAt = offlineSince + reconnectDelay;
            leftAs = client.player;
            if (pullThePlug) client.player.connection.getConnection().disconnect(net.minecraft.network.chat.Component.literal("self-check"));
        }));
        steps.add(new Step(0L, client -> log("online again")));
    }

    /** 让代理把自己换到另一个服务器：连接不断，中间没有游戏。 */
    private static void changeServer(List<Step> steps, long delay, String server) {
        steps.add(new Step(delay, client -> {
            expectOffline = true;
            offlineSeen = false;
            offlineSince = System.currentTimeMillis();
            reconnectAt = Long.MAX_VALUE;
            leftAs = client.player;
            backAfterTicks = 20;
            client.player.connection.sendCommand("server " + server);
        }));
        steps.add(new Step(0L, client -> log("on the server " + server)));
    }

    // ══ 第五套脚本（late / botlate / matelate，要经过代理）：换边前的最后一回合有人加入，再在比赛里换服务器 ══
    private static final int LATE_MATCHES = 2;

    private static List<Step> lateHostSteps() {
        List<Step> steps = new ArrayList<>();
        mapSteps(steps);
        waitMark(steps, "botlate-online", 300_000L);
        waitMark(steps, "matelate-online", 300_000L);
        for (String who : new String[]{"TaczSelfCheck", "TaczBot", TaczDevSelfCheck.mate("matelate")}) {
            command(steps, 200L, "gamemode survival " + who);
            command(steps, 200L, "clear " + who);
            command(steps, 200L, "give " + who + " minecraft:diamond 7");
        }
        for (int i = 0; i < LATE_MATCHES; i++) {
            String room = "late" + i;
            command(steps, 100L, "csgo admin close " + room);
            act(steps, 1_500L, "create_room", room + "|" + room + "|DEFUSAL|2|10|2|0|false|true|true|" + ARENA_MAP);
            act(steps, 1_500L, "team_t", "");
            mark(steps, "room-" + room);
            waitMark(steps, "botlate-ready-" + i, 90_000L);
            act(steps, 500L, "ready", "");
            hostStart(steps, room + "-runs");
            steps.add(waitPhase(1, "LIVE", 60_000L));
            mark(steps, room + "-live");
            waitMark(steps, "matelate-joined-" + i, 60_000L);
            killThemAll(steps, 1, i == 1 ? 12 : 40);
            if (i == 1) {
                steps.add(waitPhase(2, "FREEZE", 90_000L));
                leaveAtOnce(steps, "late-host");
                waitMark(steps, "matelate-done-" + i, 60_000L);
                waitMark(steps, "botlate-done-" + i, 60_000L);
                command(steps, 1_000L, "csgo admin close " + room);
                break;
            }
            steps.add(waitPhase(2, "LIVE", 90_000L));
            waitMark(steps, "matelate-moved-" + i, 110_000L);
            killThemAll(steps, 2);
            matchOver(steps, "late-host-over-" + i, 150_000L);
            command(steps, 3_000L, "csgo admin close " + room);
            ownThingsBack(steps, "late-host-has-his-things-back-" + i);
            waitMark(steps, "matelate-done-" + i, 60_000L);
            waitMark(steps, "botlate-done-" + i, 60_000L);
        }
        return steps;
    }

    /** 新回合刚开始、装备还没发到手就退出：自己的东西一件不少，也不能被冻在原地。 */
    private static void leaveAtOnce(List<Step> steps, String name) {
        act(steps, 0L, "leave", "");
        ownThingsBack(steps, name + "-left-at-the-start-of-a-round-with-his-things");
        steps.add(new Step(1_000L, client -> {
            var hud = (cn.sh1rocu.tacz.mixin.accessor.HudAccessor) TaczClientAccess.hud(client);
            var title = hud.tacz$title();
            check(name + "-no-title-of-the-match-is-left", title == null || hud.tacz$titleTime() <= 0,
                    (title == null ? "none" : title.getString()) + " for " + hud.tacz$titleTime() + " ticks");
        }));
        steps.add(new Step(1_000L, client -> check(name + "-has-nothing-of-the-match", diamonds(client) == 7
                && java.util.stream.IntStream.range(0, client.player.getInventory().getContainerSize())
                .filter(slot -> !client.player.getInventory().getItem(slot).isEmpty()).count() == 1
                && client.player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) > 0.05
                && client.player.getMaxHealth() == 20.0f && !matchActive(), sideState(client) + ", speed "
                + client.player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)
                + ", health " + client.player.getMaxHealth())));
    }

    private static List<Step> lateBotSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botlate-online");
        for (int i = 0; i < LATE_MATCHES; i++) {
            waitMark(steps, "room-late" + i, 600_000L);
            act(steps, 1_000L, "join_ct", "late" + i);
            act(steps, 1_500L, "team_ct", "");
            act(steps, 1_500L, "ready", "");
            mark(steps, "botlate-ready-" + i);
            steps.add(new Step(0L, client -> { }, "late-runs", client -> matchActive(), 120_000L, client -> arenaAction("refresh", "")));
            if (i == 1) {
                steps.add(waitPhase(2, "FREEZE", 200_000L));
                leaveAtOnce(steps, "late-bot");
                mark(steps, "botlate-done-" + i);
                break;
            }
            matchOver(steps, "late-bot-over-" + i, 500_000L);
            ownThingsBack(steps, "late-bot-has-his-things-back-" + i);
            mark(steps, "botlate-done-" + i);
        }
        return steps;
    }

    private static boolean onSide(Minecraft client, boolean counterTerrorist) {
        IGun gun = IGun.getIGunOrNull(client.player.getInventory().getItem(1));
        return client.player.isAlive() && !client.player.isSpectator() && gun != null
                && gun.getGunId(client.player.getInventory().getItem(1)).getPath().contains(counterTerrorist ? "usp" : "glock")
                && com.tacz.guns.csgo.client.CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()) == counterTerrorist;
    }

    private static String sideState(Minecraft client) {
        IGun gun = IGun.getIGunOrNull(client.player.getInventory().getItem(1));
        return "CT " + com.tacz.guns.csgo.client.CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()) + ", gun "
                + (gun == null ? "none" : gun.getGunId(client.player.getInventory().getItem(1))) + ", spectator " + client.player.isSpectator()
                + ", to the host " + distanceTo(client, "TaczSelfCheck") + ", to the bot " + distanceTo(client, "TaczBot") + ", " + details();
    }

    private static List<Step> lateMateSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "matelate-online");
        for (int i = 0; i < LATE_MATCHES; i++) {
            // 第一场加入对手一方，第二场加入房主一方；一换边就在另一边
            boolean counterTerrorist = i == 1;
            String name = "late-mate-" + i;
            waitMark(steps, "late" + i + "-live", 600_000L);
            act(steps, 1_000L, counterTerrorist ? "join_t" : "join_ct", "late" + i);
            steps.add(new Step(2_000L, client -> shot(client, name + "-joined")));
            mark(steps, "matelate-joined-" + i);
            steps.add(waitPhase(2, "FREEZE", 150_000L));
            if (i == 1) {
                leaveAtOnce(steps, name);
                mark(steps, "matelate-done-" + i);
                break;
            }
            steps.add(new Step(3_500L, client -> {
                check(name + "-plays-on-the-side-after-the-change", onSide(client, counterTerrorist), sideState(client));
                shot(client, name + "-round-2");
            }));
            steps.add(waitPhase(2, "LIVE", 60_000L));
            // 开打以后离开就算阵亡（和 CS2 一样）：回来是观战，但还在自己队里
            for (int turn = 0; turn < 2; turn++) {
                String move = name + "-move-" + turn;
                changeServer(steps, 500L, "lobby");
                steps.add(new Step(turn * 2_000L, client -> check(move + "-lobby-knows-no-match", !matchActive(), details())));
                changeServer(steps, 0L, "arena");
                steps.add(new Step(0L, client -> check(move + "-is-back-in-the-match", true, sideState(client)), move,
                        client -> matchActive() && client.player.isSpectator() && com.tacz.guns.csgo.client.CsgoMatchDetails.killReward("cs2_wt:awp") == 100
                                && com.tacz.guns.csgo.client.CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()) == counterTerrorist,
                        15_000L, client -> { log(sideState(client)); arenaAction("refresh", ""); }));
            }
            mark(steps, "matelate-moved-" + i);
            matchOver(steps, "late-mate-over-" + i, 200_000L);
            ownThingsBack(steps, name + "-has-his-things-back");
            mark(steps, "matelate-done-" + i);
        }
        return steps;
    }

    // ══ 第三套脚本（again / botagain）：比赛里连续断线重连很多次。进服时频道表还在变，以前会把人踢出去 ══
    private static final String AGAIN_ROOM = "again";
    private static final int AGAIN_TIMES = 8;

    /** 重连 {@link #AGAIN_TIMES} 次；每三次里有一次刚进服就又断开。 */
    private static void reconnects(List<Step> steps, String name) {
        for (int i = 0; i < AGAIN_TIMES; i++) {
            int ticks = i % 3 == 2 ? 1 : 60;
            int number = i + 1;
            steps.add(new Step(0L, client -> backAfterTicks = ticks));
            goOffline(steps, true, 200L + 250L * i);
            if (ticks == 1) continue;
            steps.add(new Step(0L, client -> check(name + "-" + number + "-knows-the-match", true, details()), name + "-" + number,
                    client -> matchActive() && com.tacz.guns.csgo.client.CsgoMatchDetails.roundSeconds() > 0
                            && com.tacz.guns.csgo.client.CsgoMatchDetails.killReward("cs2_wt:awp") == 100
                            && !com.tacz.guns.csgo.client.CsgoBuyClientState.entries().isEmpty(),
                    15_000L, client -> { log(details()); arenaAction("refresh", ""); }));
        }
        steps.add(new Step(0L, client -> backAfterTicks = 60));
    }

    private static String details() {
        return "round " + com.tacz.guns.csgo.client.CsgoMatchHudState.roundNumber() + " " + com.tacz.guns.csgo.client.CsgoMatchHudState.phase()
                + ", round time "
                + com.tacz.guns.csgo.client.CsgoMatchDetails.roundSeconds() + ", AWP kill "
                + com.tacz.guns.csgo.client.CsgoMatchDetails.killReward("cs2_wt:awp") + ", shop "
                + com.tacz.guns.csgo.client.CsgoBuyClientState.entries().size();
    }

    private static List<Step> reconnectHostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + AGAIN_ROOM);
        mapSteps(steps);
        command(steps, 500L, "gamemode survival");
        act(steps, 1_500L, "create_room", AGAIN_ROOM + "|" + AGAIN_ROOM + "|DEFUSAL|2|10|13|0|false|true|true|" + ARENA_MAP);
        act(steps, 1_500L, "team_t", "");
        mark(steps, "room-again");
        waitMark(steps, "bot-ready-again", 90_000L);
        act(steps, 500L, "ready", "");
        hostStart(steps, "again-runs");
        steps.add(new Step(2_000L, client -> TaczClientAccess.setScreen(client, new com.tacz.guns.csgo.client.CsgoBuyScreen())));
        steps.add(new Step(1_500L, client -> { shot(client, "shop"); TaczClientAccess.setScreen(client, null); }));
        steps.add(waitPhase(1, "LIVE", 60_000L));
        steps.add(new Step(1_500L, client -> shot(client, "hud")));
        reconnects(steps, "again-host");
        mark(steps, "again-host-done");
        waitMark(steps, "again-bot-done", 400_000L);
        // 两边同时断
        reconnects(steps, "again-both-host");
        mark(steps, "again-both-host-done");
        waitMark(steps, "again-both-bot-done", 400_000L);
        steps.add(new Step(3_000L, client -> client.options.keyPlayerList.setDown(true)));
        steps.add(new Step(1_000L, client -> { shot(client, "tab"); client.options.keyPlayerList.setDown(false); }));
        mark(steps, "again-over");
        command(steps, 2_000L, "csgo admin close " + AGAIN_ROOM);
        steps.add(new Step(4_000L, client -> check("again-host-is-out-of-the-match", !matchActive()
                && !com.tacz.guns.csgo.client.CsgoMatchDetails.known(), details())));
        return steps;
    }

    private static List<Step> reconnectBotSteps() {
        List<Step> steps = new ArrayList<>();
        waitMark(steps, "room-again", 300_000L);
        act(steps, 1_000L, "join_ct", AGAIN_ROOM);
        act(steps, 1_500L, "team_ct", "");
        act(steps, 1_500L, "ready", "");
        mark(steps, "bot-ready-again");
        waitMark(steps, "again-host-done", 400_000L);
        reconnects(steps, "again-bot");
        mark(steps, "again-bot-done");
        reconnects(steps, "again-both-bot");
        mark(steps, "again-both-bot-done");
        waitMark(steps, "again-over", 120_000L);
        steps.add(new Step(5_000L, client -> check("again-bot-is-still-on-the-server", client.player != null, "online")));
        return steps;
    }

    // ══ 第四套脚本（four / botfour / mate3 / mate4）：四个客户端，两人一队，押注，先到 2 回合 ══
    private static final String FOUR_ROOM = "four";

    /** 最近的一个活着的对手。 */
    private static net.minecraft.world.entity.player.Player enemy(Minecraft client) {
        boolean own = com.tacz.guns.csgo.client.CsgoMatchHudState.isCounterTerrorist(client.player.getUUID());
        net.minecraft.world.entity.player.Player nearest = null;
        for (var other : client.level.players()) {
            if (other == client.player || other.isSpectator() || !other.isAlive()
                    || com.tacz.guns.csgo.client.CsgoMatchHudState.isCounterTerrorist(other.getUUID()) == own) continue;
            if (nearest == null || other.distanceTo(client.player) < nearest.distanceTo(client.player)) nearest = other;
        }
        return nearest;
    }

    private static void killThemAll(List<Step> steps, int round) { killThemAll(steps, round, 40); }

    private static void killThemAll(List<Step> steps, int round, int shots) {
        steps.add(new Step(2_500L, client -> arenaSelect(client, 1)));
        for (int i = 0; i < shots; i++) {
            steps.add(new Step(450L, client -> {
                var other = enemy(client);
                if (other == null || !live(round)) return;
                if (IGun.getIGunOrNull(client.player.getMainHandItem()) == null) arenaSelect(client, 1);
                if (IGun.getIGunOrNull(client.player.getMainHandItem()) instanceof IGun gun && gun.getCurrentAmmoCount(client.player.getMainHandItem()) == 0) {
                    IClientPlayerGunOperator.fromLocalPlayer(client.player).reload();
                    return;
                }
                double dx = other.getX() - client.player.getX();
                double dy = other.getY() + 1.65 - client.player.getEyeY();
                double dz = other.getZ() - client.player.getZ();
                client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
                client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
                log("four shoot " + other.getScoreboardName() + " -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
            }));
        }
    }

    /** 四个人的比赛结束时每个人看到的：胜方两个人，自己的押注正负。 */
    private static void fourResult(List<Step> steps, String name, boolean won) {
        steps.add(new Step(0L, client -> {
            var result = (com.tacz.guns.csgo.client.CsgoMatchEndScreen.Result) secret(com.tacz.guns.csgo.client.CsgoMatchEndScreen.class, null, "last");
            check("four-" + name + "-sees-the-result", (result.winner() == result.viewer()) == won && result.honors().size() == 2
                    && result.honors().stream().allMatch(honor -> honor.player().side() == result.winner())
                    && result.honors().getFirst().player().name().equals("TaczSelfCheck")
                    && result.own() != null && result.own().stake() == (won ? 100L : -100L), String.valueOf(result));
        }, "four-" + name + "-result", client -> secret(com.tacz.guns.csgo.client.CsgoMatchEndScreen.class, null, "last") != null, 600_000L, null));
    }

    private static List<Step> fourHostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + FOUR_ROOM);
        mapSteps(steps);
        for (String who : new String[]{"botfour", "mate3", "mate4"}) waitMark(steps, who + "-online", 300_000L);
        for (String who : new String[]{"TaczSelfCheck", "TaczBot", TaczDevSelfCheck.mate("mate3"), TaczDevSelfCheck.mate("mate4")}) {
            command(steps, 200L, "gamemode survival " + who);
            command(steps, 200L, "clear " + who);
            command(steps, 200L, "give " + who + " minecraft:diamond 7");
        }
        act(steps, 1_500L, "create_room", FOUR_ROOM + "|" + FOUR_ROOM + "|DEFUSAL|2|10|2|100|false|true|true|" + ARENA_MAP);
        act(steps, 1_500L, "team_t", "");
        mark(steps, "room-four");
        for (String who : new String[]{"botfour", "mate3", "mate4"}) waitMark(steps, who + "-ready", 90_000L);
        steps.add(new Step(0L, client -> TaczClientAccess.setScreen(client, new com.tacz.guns.csgo.client.CsgoLobbyScreen())));
        steps.add(new Step(2_000L, client -> shot(client, "room_stake_open")));
        act(steps, 500L, "stake_confirm", "");
        steps.add(new Step(1_500L, client -> { shot(client, "room_ready"); TaczClientAccess.setScreen(client, null); }));
        hostStart(steps, "four-runs");
        steps.add(waitPhase(1, "FREEZE", 60_000L));
        steps.add(new Step(1_000L, client -> check("four-two-on-each-side", com.tacz.guns.csgo.client.CsgoMatchHudState.terrorists().size() == 2
                && com.tacz.guns.csgo.client.CsgoMatchHudState.counterTerrorists().size() == 2, "T " + com.tacz.guns.csgo.client.CsgoMatchHudState.terrorists()
                + " CT " + com.tacz.guns.csgo.client.CsgoMatchHudState.counterTerrorists())));
        steps.add(waitPhase(1, "LIVE", 60_000L));
        killThemAll(steps, 1);
        steps.add(waitPhase(2, "LIVE", 90_000L));
        steps.add(new Step(0L, client -> healthMark = client.player.getHealth()));
        waitMark(steps, "botfour-lied", 60_000L);
        steps.add(new Step(1_000L, client -> check("four-shots-that-lie-about-the-aim-stop-hitting", healthMark - client.player.getHealth() < 100.0f && client.player.isAlive()
                && healthMark - client.player.getHealth() > 0.0f, "health " + healthMark + " -> " + client.player.getHealth())));
        // 队友断线期间比赛继续，回来还在自己队里
        waitMark(steps, "mate3-back", 60_000L);
        killThemAll(steps, 2);
        fourResult(steps, "host", true);
        matchOver(steps, "four-host-over", 60_000L);
        command(steps, 3_000L, "csgo admin close " + FOUR_ROOM);
        ownThingsBack(steps, "four-host-has-his-things-back");
        for (String who : new String[]{"botfour", "mate3", "mate4"}) waitMark(steps, who + "-done", 60_000L);
        return steps;
    }

    private static List<Step> fourGuestSteps(String who, boolean withTheHost) {
        List<Step> steps = new ArrayList<>();
        mark(steps, who + "-online");
        waitMark(steps, "room-four", 400_000L);
        act(steps, 1_000L, withTheHost ? "join_t" : "join_ct", FOUR_ROOM);
        act(steps, 4_000L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        mark(steps, who + "-ready");
        steps.add(new Step(0L, client -> { }, "four-runs", client -> matchActive(), 120_000L, client -> arenaAction("refresh", "")));
        if (withTheHost) {
            steps.add(waitPhase(2, "LIVE", 180_000L));
            goOffline(steps, true, 4_000L);
            steps.add(new Step(0L, client -> check("four-" + who + "-is-back-on-his-side",
                    com.tacz.guns.csgo.client.CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()), "round "
                            + com.tacz.guns.csgo.client.CsgoMatchHudState.roundNumber()), who + "-back", client -> matchActive(), 30_000L, client -> arenaAction("refresh", "")));
            mark(steps, "mate3-back");
        }
        if (who.equals("botfour")) {
            // 作弊的客户端：背对着房主，却说自己瞄着他的腿。前三枪以后服务端只信自己看到的方向
            steps.add(waitPhase(2, "LIVE", 180_000L));
            steps.add(new Step(300L, client -> arenaSelect(client, 1)));
            for (int i = 0; i < 12; i++) {
                steps.add(new Step(i == 0 ? 1_500L : 600L, client -> {
                    net.minecraft.world.entity.player.Player host = null;
                    for (var other : client.level.players()) if (other.getScoreboardName().equals("TaczSelfCheck")) host = other;
                    if (host == null || !live(2) || client.player.isSpectator()) return;
                    double dx = host.getX() - client.player.getX();
                    double dy = host.getY() + 0.5 - client.player.getEyeY();
                    double dz = host.getZ() - client.player.getZ();
                    float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                    float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
                    client.player.setYRot(yaw + 180.0f);
                    client.player.setXRot(0.0f);
                    com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.network.message.ClientMessageShotAim(yaw, pitch));
                    com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.network.message.ClientMessagePlayerShoot(
                            System.currentTimeMillis() - com.tacz.guns.api.entity.IGunOperator.fromLivingEntity(client.player).getDataHolder().baseTimestamp));
                    log("four lies about the aim");
                }));
            }
            mark(steps, "botfour-lied");
        }
        fourResult(steps, who, withTheHost);
        matchOver(steps, "four-" + who + "-over", 60_000L);
        ownThingsBack(steps, "four-" + who + "-has-his-things-back");
        mark(steps, who + "-done");
        return steps;
    }

    /** Whether a line with this has come in the chat. */
    static boolean heard(String part) {
        return heard.stream().anyMatch(line -> line.contains(part));
    }

    static boolean matchActive() {
        return com.tacz.guns.csgo.client.CsgoMatchHudState.matchActive();
    }

    private static void matchOver(List<Step> steps, String name, long timeoutMs) {
        steps.add(new Step(0L, client -> check(name, true, "match is over"), name, client -> !matchActive(),
                timeoutMs, client -> arenaAction("refresh", "")));
    }

    /** 自己的 7 颗钻石：比赛里没有，离开后要一颗不少地回来。 */
    private static int diamonds(Minecraft client) {
        int count = 0;
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
            ItemStack stack = client.player.getInventory().getItem(i);
            if (stack.is(Items.DIAMOND)) count += stack.getCount();
        }
        return count;
    }

    private static void ownThingsBack(List<Step> steps, String name) {
        steps.add(new Step(1_500L, client -> check(name, true, "7 diamonds, survival"), name,
                client -> diamonds(client) == 7 && !client.player.isSpectator()
                        && IGun.getIGunOrNull(client.player.getInventory().getItem(1)) == null, 25_000L, null));
    }

    static void hostStart(List<Step> steps, String gate) {
        steps.add(new Step(0L, client -> log("match runs: " + gate), gate, client -> matchActive()
                && ("FREEZE".equals(com.tacz.guns.csgo.client.CsgoMatchHudState.phase())
                || "LIVE".equals(com.tacz.guns.csgo.client.CsgoMatchHudState.phase())),
                60_000L, client -> arenaAction(matchActive() ? "refresh" : "start", "")));
    }

    private static String vest(Minecraft client) {
        return client.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).getHoverName().getString();
    }

    private static double distanceTo(Minecraft client, String name) {
        for (var other : client.level.players()) {
            if (other != client.player && other.getScoreboardName().equals(name)) return other.distanceTo(client.player);
        }
        return Double.POSITIVE_INFINITY;
    }

    private static java.util.UUID idOf(Minecraft client, String name) {
        for (var info : client.player.connection.getOnlinePlayers()) {
            if (info.getProfile().name().equals(name)) return info.getProfile().id();
        }
        return new java.util.UUID(0L, 0L);
    }

    private static java.util.function.Predicate<Minecraft> rel(int k, String phase) {
        return client -> phaseGate(midRound + k, phase).test(client);
    }

    private static Step waitRel(int k, String phase, long timeoutMs) {
        return new Step(0L, client -> log("reached +" + k + " " + phase), "+" + k + "-" + phase, client -> rel(k, phase).test(client),
                timeoutMs, client -> arenaAction("refresh", ""));
    }

    private static List<Step> extraHostSteps() {
        List<Step> steps = new ArrayList<>();
        for (String room : new String[]{"stake1", "stake2", "stake3", "ffoff", "ffon", "mid", "stop"}) command(steps, 100L, "csgo admin close " + room);
        mapSteps(steps);
        // 边界外也要有地面可走
        steps.add(new Step(300L, client -> {
            client.player.connection.sendCommand("fill " + (baseX - 16) + " " + (baseY - 1) + " " + (baseZ - 26) + " "
                    + (baseX + 16) + " " + (baseY - 1) + " " + (baseZ - 17) + " minecraft:stone");
            client.player.connection.sendCommand("fill " + (baseX - 16) + " " + baseY + " " + (baseZ - 26) + " "
                    + (baseX + 16) + " " + (baseY + 6) + " " + (baseZ - 17) + " minecraft:air");
        }));
        waitMark(steps, "bot-online", 240_000L);
        for (String who : new String[]{"TaczSelfCheck", "TaczBot"}) {
            command(steps, 300L, "gamemode survival " + who);
            command(steps, 300L, "clear " + who);
            command(steps, 300L, "give " + who + " minecraft:diamond 7");
        }

        // ── 押注一：确认后改规则要重新确认；换边后付给赢的人 ──
        act(steps, 1_500L, "create_room", "stake1|stake1|DEFUSAL|2|10|2|100|false|false|true|" + ARENA_MAP);
        act(steps, 1_500L, "team_t", "");
        mark(steps, "room1");
        waitMark(steps, "bot-ready1", 60_000L);
        act(steps, 500L, "stake_confirm", "");
        act(steps, 500L, "ready", "");
        openRules(steps);
        ruleClicks(steps, "起始生命", false, true, 1);
        steps.add(new Step(600L, client -> log("rule is " + ruleText("起始生命"))));
        steps.add(new Step(300L, client -> client.player.closeContainer()));
        act(steps, 700L, "start", "");
        steps.add(new Step(2_500L, client -> check("extra-stake1-old-confirmations-do-not-start-the-match", !matchActive(),
                "match active=" + matchActive())));
        mark(steps, "rules-told");
        act(steps, 4_000L, "stake_confirm", "");
        waitMark(steps, "bot-ready1b", 60_000L);
        hostStart(steps, "stake1-runs");
        steps.add(new Step(0L, client -> check("extra-stake1-start-health-10", client.player.getHealth() == 10.0f, "health=" + client.player.getHealth()),
                "health-10", client -> client.player.getHealth() == 10.0f, 10_000L, null));
        steps.add(waitPhase(1, "LIVE", 60_000L));
        shootHeadSteps(steps, 1, 1, 12);
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        steps.add(new Step(1_500L, client -> check("extra-stake1-sides-swapped",
                com.tacz.guns.csgo.client.CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()), "host is CT")));
        steps.add(waitPhase(2, "LIVE", 60_000L));
        shootHeadSteps(steps, 2, 1, 12);
        matchOver(steps, "extra-stake1-over", 60_000L);
        command(steps, 3_000L, "csgo admin close stake1");
        ownThingsBack(steps, "extra-stake1-host-has-his-things-back");

        // ── 押注二：有人中途离开，判负，钱归对方 ──
        waitMark(steps, "bot-done1", 60_000L);
        act(steps, 3_000L, "create_room", "stake2|stake2|DEFUSAL|2|10|2|100|false|false|true|" + ARENA_MAP);
        act(steps, 1_500L, "team_t", "");
        mark(steps, "room2");
        waitMark(steps, "bot-ready2", 60_000L);
        act(steps, 500L, "stake_confirm", "");
        hostStart(steps, "stake2-runs");
        matchOver(steps, "extra-stake2-the-leaver-loses", 90_000L);
        command(steps, 3_000L, "csgo admin close stake2");
        ownThingsBack(steps, "extra-stake2-host-has-his-things-back");

        // ── 押注三：比赛被管理员关掉，全部退还 ──
        waitMark(steps, "bot-done2", 60_000L);
        act(steps, 3_000L, "create_room", "stake3|stake3|DEFUSAL|2|10|2|100|false|false|true|" + ARENA_MAP);
        act(steps, 1_500L, "team_t", "");
        mark(steps, "room3");
        waitMark(steps, "bot-ready3", 60_000L);
        act(steps, 500L, "stake_confirm", "");
        hostStart(steps, "stake3-runs");
        steps.add(waitPhase(1, "LIVE", 60_000L));
        command(steps, 2_000L, "csgo admin close stake3");
        matchOver(steps, "extra-stake3-closed", 30_000L);
        ownThingsBack(steps, "extra-stake3-host-has-his-things-back");

        // ── 团队竞技，两人同队：默认打不了队友（护甲也不掉），押注平局退还 ──
        waitMark(steps, "bot-done3", 60_000L);
        teammateRoom(steps, "ffoff", 100, false);
        waitMark(steps, "bot-done-ffoff", 60_000L);
        teammateRoom(steps, "ffon", 0, true);
        waitMark(steps, "bot-done-ffon", 60_000L);

        // ── 观战、中途加入、边界、断线重连 ──
        act(steps, 3_000L, "create_room", "mid|mid|DEFUSAL|2|10|10|0|false|true|true|" + ARENA_MAP);
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "准备时间", true, true, 2);
        ruleIs(steps, "extra-mid-freeze-32-seconds", "准备时间", "32 秒");
        steps.add(new Step(300L, client -> client.player.closeContainer()));
        hostStart(steps, "mid-runs");
        mark(steps, "mid-live");
        waitMark(steps, "mid-playing", 200_000L);
        steps.add(new Step(0L, client -> { midRound = com.tacz.guns.csgo.client.CsgoMatchHudState.roundNumber(); log("mid round " + midRound); }));
        steps.add(waitRel(0, "LIVE", 60_000L));
        steps.add(new Step(300L, client -> { outmost = 0.0; client.player.setYRot(180.0f); client.player.setXRot(0.0f); client.options.keyUp.setDown(true); }));
        steps.add(new Step(0L, client -> client.options.keyUp.setDown(false), "walked-over-the-border", client -> {
            client.player.setYRot(180.0f);
            outmost = Math.max(outmost, baseZ - client.player.getZ());
            return outmost > 16.6;
        }, 10_000L, null));
        steps.add(new Step(2_500L, client -> check("extra-border-brings-back", client.player.getZ() >= baseZ - 16.05,
                String.format(java.util.Locale.ROOT, "was %.1f blocks out, now %.1f (border 16)", outmost, baseZ - client.player.getZ()))));
        mark(steps, "border-done");
        steps.add(waitRel(1, "FREEZE", 90_000L));
        steps.add(new Step(3_000L, client -> { walkTargetX = client.player.getX() + 13.0; walkTargetZ = client.player.getZ() + 10.5; }));
        steps.add(waitRel(1, "LIVE", 60_000L));
        steps.add(new Step(300L, client -> arenaSelect(client, 6)));
        steps.add(new Step(500L, client -> client.options.keyUp.setDown(false), "mid-at-site-a", client -> {
            double dx = walkTargetX - client.player.getX();
            double dz = walkTargetZ - client.player.getZ();
            boolean there = dx * dx + dz * dz < 1.0;
            client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
            client.player.setXRot(0.0f);
            client.options.keyUp.setDown(!there);
            return there;
        }, 25_000L, null));
        steps.add(new Step(1_500L, client -> com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.compat.lrtactical.ClientMessageBombPlant(0))));
        steps.add(new Step(1_000L, client -> { }, "mid-planted", client -> com.tacz.guns.csgo.client.CsgoMatchHudState.bombPlanted(), 12_000L, client -> arenaAction("refresh", "")));
        goOffline(steps, true, 500L);
        steps.add(new Step(2_500L, client -> check("extra-reconnect-in-a-fought-round-only-watches", client.player.isSpectator()
                && client.getCameraEntity() == client.player && rel(1, "LIVE").test(client),
                "spectator=" + client.player.isSpectator() + " camera=" + client.getCameraEntity() + " round=+"
                        + (com.tacz.guns.csgo.client.CsgoMatchHudState.roundNumber() - midRound)), "mid-round-known",
                client -> rel(1, "LIVE").test(client), 8_000L, client -> arenaAction("refresh", "")));
        steps.add(new Step(0L, client -> {
            placeX = client.player.getX(); placeY = client.player.getY(); placeZ = client.player.getZ();
            shot(client, "watching");
            client.player.connection.send(new net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket(idOf(client, "TaczBot")));
        }));
        steps.add(new Step(2_000L, client -> check("extra-watcher-cannot-jump-to-the-enemy", distanceTo(client, "TaczBot") > 5.0
                && client.getCameraEntity() == client.player, "enemy " + distanceTo(client, "TaczBot") + " blocks away")));
        steps.add(new Step(0L, client -> { client.player.setXRot(0.0f); client.player.setYRot(90.0f); client.options.keyUp.setDown(true); }));
        steps.add(new Step(3_000L, client -> client.options.keyUp.setDown(false)));
        steps.add(new Step(1_500L, client -> {
            double moved = Math.sqrt(client.player.distanceToSqr(placeX, placeY, placeZ));
            check("extra-watcher-cannot-fly-away", moved < 4.0, String.format(java.util.Locale.ROOT, "%.1f blocks from the place", moved));
            client.player.connection.sendChat("wtest-dead");
        }));
        mark(steps, "dead-chat");
        steps.add(waitRel(2, "FREEZE", 90_000L));
        steps.add(new Step(2_500L, client -> {
            check("extra-reconnected-host-plays-the-next-round", !client.player.isSpectator() && client.player.getHealth() == 100.0f
                            && isThrowable(client.player.getInventory().getItem(6), "lrtactical:c4"),
                    "spectator=" + client.player.isSpectator() + " slot 7=" + client.player.getInventory().getItem(6)
                            + " balance=" + com.tacz.guns.csgo.client.CsgoBuyClientState.balance());
            client.player.connection.sendChat("!wtest-alive");
        }));
        mark(steps, "alive-chat");
        steps.add(waitRel(3, "FREEZE", 160_000L));
        command(steps, 1_000L, "csgo admin close mid");
        ownThingsBack(steps, "extra-mid-host-has-his-things-back");

        // ── 停服：有人在线、有押注、地上有枪、烟还没散 ──
        waitMark(steps, "bot-done-mid", 60_000L);
        act(steps, 3_000L, "create_room", "stop|stop|DEFUSAL|2|10|2|100|false|false|true|" + ARENA_MAP);
        act(steps, 1_500L, "team_t", "");
        mark(steps, "room-stop");
        waitMark(steps, "bot-ready-stop", 60_000L);
        act(steps, 500L, "stake_confirm", "");
        hostStart(steps, "stop-runs");
        // 从购买菜单换手枪：旧枪要落在脚下，不能凭空消失
        steps.add(new Step(1_000L, client -> log("before the swap: " + client.player.getInventory().getItem(1))));
        buyStep(steps, "lradd:p250");
        steps.add(new Step(1_500L, client -> {
            String held = gunIdAt(client, 1);
            StringBuilder ground = new StringBuilder();
            for (var entity : client.level.entitiesForRendering()) {
                if (entity instanceof net.minecraft.world.entity.item.ItemEntity item && item.distanceTo(client.player) < 6.0f) ground.append(item.getItem()).append(' ');
            }
            check("extra-swapped-pistol-old-one-on-the-ground", held.contains("p250") && !ground.isEmpty(), "slot 2=" + held + " ground=" + ground);
        }));
        buyStep(steps, "lrtactical:smoke_grenade");
        steps.add(waitPhase(1, "LIVE", 60_000L));
        steps.add(new Step(1_000L, client -> { arenaSelect(client, 5); aimAtOther(client, 0.5); }));
        steps.add(new Step(1_500L, client -> { arenaSelect(client, smokeSlot(client)); }));
        steps.add(new Step(1_500L, client -> check("extra-stop-smoke-thrown", throwHeld(client), "held=" + client.player.getMainHandItem())));
        steps.add(new Step(1_000L, client -> arenaSelect(client, 1)));
        steps.add(new Step(1_000L, client -> client.player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerActionPacket(
                net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS,
                net.minecraft.core.BlockPos.ZERO, net.minecraft.core.Direction.DOWN))));
        steps.add(new Step(2_000L, client -> { }));
        mark(steps, "shutdown-ready");
        goOffline(steps, false, 30_000L);
        ownThingsBack(steps, "extra-stop-host-has-his-things-back");
        steps.add(new Step(2_000L, client -> check("extra-stop-host-is-in-no-match", !matchActive(), "match active=" + matchActive())));
        steps.add(new Step(5_000L, client -> { }));
        return steps;
    }

    static String gunIdAt(Minecraft client, int slot) {
        ItemStack stack = client.player.getInventory().getItem(slot);
        IGun gun = IGun.getIGunOrNull(stack);
        return gun == null ? stack.toString() : gun.getGunId(stack).toString();
    }

    private static int smokeSlot(Minecraft client) {
        for (int i = 0; i < 9; i++) if (isThrowable(client.player.getInventory().getItem(i), "lrtactical:smoke_grenade")) return i;
        return 5;
    }

    /** 两人同队的团队竞技：刀、枪、手雷各打队友一次，掉多少血由 bot 自己看。 */
    private static void teammateRoom(List<Step> steps, String id, int stake, boolean friendlyFire) {
        act(steps, 3_000L, "create_room", id + "|" + id + "|TEAM_DEATHMATCH|2|10|50|" + stake + "|false|false|true|" + ARENA_MAP);
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "回合时间", false, true, 12);
        ruleClicks(steps, "回合时间", true, false, 8);
        ruleIs(steps, "extra-" + id + "-60-seconds", "回合时间", "60 秒");
        ruleClicks(steps, "每回合送护甲", true, false, 2);
        ruleIs(steps, "extra-" + id + "-vest-and-helmet", "每回合送护甲", "防弹衣和头盔");
        ruleIs(steps, "extra-" + id + "-guns-0-by-default", "队友枪伤", "关");
        if (friendlyFire) {
            ruleClicks(steps, "队友枪伤", true, true, 3);
            ruleClicks(steps, "队友枪伤", true, false, 3);
            ruleIs(steps, "extra-ffon-guns-33", "队友枪伤", "33%");
            ruleClicks(steps, "队友刀伤和火伤", true, false, 8);
            ruleIs(steps, "extra-ffon-knife-40", "队友刀伤和火伤", "40%");
        }
        steps.add(new Step(300L, client -> client.player.closeContainer()));
        mark(steps, "room-" + id);
        waitMark(steps, "bot-ready-" + id, 60_000L);
        if (stake > 0) act(steps, 500L, "stake_confirm", "");
        hostStart(steps, id + "-runs");
        steps.add(new Step(300L, client -> { }, id + "-live", tdmGate("LIVE"), 60_000L, client -> arenaAction("refresh", "")));
        menuPrices(steps, id + "-everything-is-free", entry -> entry.price() == 0);
        buyStep(steps, "cs2_wt:ak47");
        buyStep(steps, "lrtactical:m67");
        waitMark(steps, id + "-stepped-away", 20_000L);
        steps.add(walkToOther(1.7, 12_000L));
        steps.add(new Step(300L, client -> arenaSelect(client, 2)));
        // 同一刻从旁边转过来、挥刀、再转走：要砍中挥刀那一下看的人
        steps.add(new Step(1_300L, client -> { aimAtOther(client); client.player.setYRot(client.player.getYRot() - 80.0f); }));
        steps.add(new Step(400L, client -> {
            aimAtOther(client);
            com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.LIGHT);
            client.player.setYRot(client.player.getYRot() + 80.0f);
        }));
        steps.add(new Step(700L, client -> { }));
        mark(steps, id + "-knife");
        waitMark(steps, id + "-knife-seen", 10_000L);
        steps.add(new Step(100L, client -> { arenaSelect(client, 0); aimAtOther(client); }));
        steps.add(new Step(1_600L, client -> { aimAtOther(client); log(id + " shoot " + client.player.getMainHandItem() + " -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot()); }));
        steps.add(new Step(700L, client -> { }));
        mark(steps, id + "-gun");
        waitMark(steps, id + "-gun-seen", 10_000L);
        steps.add(new Step(0L, client -> client.options.keyUp.setDown(false), id + "-walked-off", client -> {
            client.player.setYRot(180.0f);
            client.player.setXRot(0.0f);
            boolean far = distanceTo(client, "TaczBot") > 5.0;
            client.options.keyUp.setDown(!far);
            return far;
        }, 6_000L, null));
        steps.add(new Step(200L, client -> {
            for (int i = 0; i < 9; i++) if (isThrowable(client.player.getInventory().getItem(i), "lrtactical:m67")) arenaSelect(client, i);
            aimAtOther(client, 1.0);
        }));
        steps.add(new Step(1_500L, client -> { aimAtOther(client, 1.0); check("extra-" + id + "-grenade-thrown", throwHeld(client), "held=" + client.player.getMainHandItem()); }));
        steps.add(new Step(3_500L, client -> { }));
        mark(steps, id + "-grenade");
        matchOver(steps, "extra-" + id + "-over", 90_000L);
        command(steps, 3_000L, "csgo admin close " + id);
        ownThingsBack(steps, "extra-" + id + "-host-has-his-things-back");
    }

    private static void teammateVictim(List<Step> steps, String id, boolean stake, boolean friendlyFire) {
        waitMark(steps, "room-" + id, 90_000L);
        act(steps, 1_000L, "join_t", id);
        if (stake) act(steps, 4_000L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        mark(steps, "bot-ready-" + id);
        steps.add(new Step(1_500L, client -> { placeZ = client.player.getZ(); }, id + "-live", tdmGate("LIVE"), 90_000L, client -> arenaAction("refresh", "")));
        steps.add(new Step(0L, client -> client.options.keyUp.setDown(false), id + "-stepped", client -> {
            client.player.setYRot(0.0f);
            client.player.setXRot(0.0f);
            boolean there = client.player.getZ() - placeZ > 2.5;
            client.options.keyUp.setDown(!there);
            return there;
        }, 8_000L, null));
        steps.add(new Step(2_000L, client -> { healthMark = client.player.getHealth(); vestMark = vest(client); log(id + " before: health=" + healthMark + " vest=" + vestMark); }));
        mark(steps, id + "-stepped-away");
        friendlyHit(steps, id, "knife", friendlyFire, 10.0f, 32.0f); // 从背后砍一下最多 90 × 0.85 × 40% = 30.6
        friendlyHit(steps, id, "gun", friendlyFire, 6.0f, 12.0f);
        friendlyHit(steps, id, "grenade", true, 8.0f, 75.0f); // 手雷在团队竞技里一直会伤队友
        matchOver(steps, "extra-" + id + "-bot-over", 90_000L);
        ownThingsBack(steps, "extra-" + id + "-bot-has-his-things-back");
        mark(steps, "bot-done-" + id);
    }

    private static void friendlyHit(List<Step> steps, String id, String kind, boolean friendlyFire, float least, float most) {
        waitMark(steps, id + "-" + kind, 40_000L);
        steps.add(new Step(300L, client -> {
            float lost = healthMark - client.player.getHealth();
            boolean vestSame = vest(client).equals(vestMark);
            check("extra-" + id + "-" + kind + (friendlyFire ? "-hurts-a-teammate" : "-leaves-a-teammate-and-his-vest-alone"),
                    friendlyFire ? lost >= least && lost <= most && !vestSame : lost == 0.0f && vestSame,
                    "lost " + lost + ", vest " + vestMark + " -> " + vest(client));
            healthMark = client.player.getHealth();
            vestMark = vest(client);
        }));
        mark(steps, id + "-" + kind + "-seen");
    }

    private static List<Step> extraBotSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "bot-online");
        waitMark(steps, "room1", 300_000L);
        act(steps, 1_000L, "join_ct", "stake1");
        act(steps, 4_000L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        mark(steps, "bot-ready1");
        waitMark(steps, "rules-told", 60_000L);
        act(steps, 4_000L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        mark(steps, "bot-ready1b");
        steps.add(new Step(0L, client -> { }, "stake1-runs", client -> matchActive(), 60_000L, client -> arenaAction("refresh", "")));
        matchOver(steps, "extra-stake1-bot-over", 180_000L);
        ownThingsBack(steps, "extra-stake1-bot-has-his-things-back");
        mark(steps, "bot-done1");

        waitMark(steps, "room2", 60_000L);
        act(steps, 1_000L, "join_ct", "stake2");
        act(steps, 4_000L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        mark(steps, "bot-ready2");
        steps.add(waitPhase(1, "LIVE", 90_000L));
        act(steps, 1_500L, "leave", "");
        ownThingsBack(steps, "extra-stake2-leaver-has-his-things-back");
        mark(steps, "bot-done2");

        waitMark(steps, "room3", 120_000L);
        act(steps, 1_000L, "join_ct", "stake3");
        act(steps, 4_000L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        mark(steps, "bot-ready3");
        steps.add(waitPhase(1, "LIVE", 90_000L));
        matchOver(steps, "extra-stake3-bot-closed", 60_000L);
        ownThingsBack(steps, "extra-stake3-bot-has-his-things-back");
        mark(steps, "bot-done3");

        teammateVictim(steps, "ffoff", true, false);
        teammateVictim(steps, "ffon", false, true);

        // ── 观战 → 离开 → 中途加入 ──
        waitMark(steps, "mid-live", 120_000L);
        steps.add(new Step(500L, client -> { placeX = client.player.getX(); placeY = client.player.getY(); placeZ = client.player.getZ(); }));
        act(steps, 100L, "spectate", "mid");
        steps.add(new Step(0L, client -> check("extra-watcher-looks-through-a-player", true, "camera=" + client.getCameraEntity().getScoreboardName()),
                "watching", client -> client.player.isSpectator() && client.getCameraEntity() != null
                && client.getCameraEntity().getScoreboardName().equals("TaczSelfCheck"), 15_000L, null));
        steps.add(new Step(500L, client -> client.options.keyShift.setDown(true)));
        steps.add(new Step(1_000L, client -> client.options.keyShift.setDown(false)));
        steps.add(new Step(0L, client -> check("extra-watcher-is-put-back-on-the-player", true, "camera is the player again"),
                "watching-again", client -> client.getCameraEntity() != null
                && client.getCameraEntity().getScoreboardName().equals("TaczSelfCheck"), 6_000L, null));
        act(steps, 500L, "leave", "");
        ownThingsBack(steps, "extra-watcher-has-his-things-back");
        steps.add(new Step(1_000L, client -> {
            double away = Math.sqrt(client.player.distanceToSqr(placeX, placeY, placeZ));
            check("extra-watcher-is-back-where-he-came-from", away < 3.0, String.format(java.util.Locale.ROOT, "%.1f blocks away", away));
        }));
        // 等下一回合时看着活着的队友，这时离开：镜头不能再把人拉回比赛
        act(steps, 1_500L, "join_t", "mid");
        steps.add(new Step(0L, client -> check("extra-waiting-player-looks-through-his-mate", true, "camera=" + client.getCameraEntity().getScoreboardName()),
                "waiting-with-mate", client -> client.player.isSpectator() && client.getCameraEntity() != null
                && client.getCameraEntity().getScoreboardName().equals("TaczSelfCheck"), 15_000L, null));
        act(steps, 700L, "leave", "");
        ownThingsBack(steps, "extra-waiting-player-left-with-his-things");
        steps.add(new Step(3_000L, client -> {
            double away = Math.sqrt(client.player.distanceToSqr(placeX, placeY, placeZ));
            check("extra-waiting-player-stays-away-from-the-match", away < 3.0 && !client.player.isSpectator() && diamonds(client) == 7,
                    String.format(java.util.Locale.ROOT, "%.1f blocks from home, spectator=%s", away, client.player.isSpectator()));
        }));
        act(steps, 500L, "join_ct", "mid");
        steps.add(new Step(0L, client -> client.player.connection.send(
                new net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket(idOf(client, "TaczSelfCheck"))),
                "waiting-as-watcher", client -> client.player.isSpectator(), 15_000L, null));
        steps.add(new Step(2_000L, client -> {
            boolean waiting = client.player.isSpectator();
            check("extra-mid-joiner-does-not-watch-the-enemy", !waiting || client.getCameraEntity() == client.player
                            && distanceTo(client, "TaczSelfCheck") > 5.0,
                    "waiting=" + waiting + " enemy " + distanceTo(client, "TaczSelfCheck") + " blocks away");
        }));
        steps.add(new Step(2_500L, client -> {
            midRound = com.tacz.guns.csgo.client.CsgoMatchHudState.roundNumber();
            placeY = client.player.getY();
            check("extra-mid-joiner-plays-the-next-round", !client.player.isSpectator() && client.player.getHealth() == 100.0f
                            && IGun.getIGunOrNull(client.player.getInventory().getItem(1)) != null
                            && com.tacz.guns.csgo.client.CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()) && diamonds(client) == 0,
                    "round " + midRound + " health=" + client.player.getHealth() + " pistol=" + client.player.getInventory().getItem(1)
                            + " balance=" + com.tacz.guns.csgo.client.CsgoBuyClientState.balance());
        }, "mid-joiner-in-freeze", client -> matchActive() && !client.player.isSpectator()
                && "FREEZE".equals(com.tacz.guns.csgo.client.CsgoMatchHudState.phase()), 90_000L, client -> arenaAction("refresh", "")));
        mark(steps, "mid-playing");

        // ── 打着的时候断线，下一回合的准备时间里回来 ──
        waitMark(steps, "border-done", 90_000L);
        steps.add(new Step(500L, client -> moneyMark = com.tacz.guns.csgo.client.CsgoBuyClientState.balance()));
        goOffline(steps, true, 500L);
        steps.add(waitRel(1, "FREEZE", 30_000L));
        steps.add(new Step(2_500L, client -> check("extra-back-in-the-next-freeze-plays-it", !client.player.isSpectator() && client.player.getHealth() == 100.0f
                        && Math.abs(client.player.getY() - placeY) < 0.3 && IGun.getIGunOrNull(client.player.getInventory().getItem(1)) != null,
                "spectator=" + client.player.isSpectator() + " y=" + client.player.getY() + " balance " + moneyMark + " -> "
                        + com.tacz.guns.csgo.client.CsgoBuyClientState.balance())));
        waitMark(steps, "dead-chat", 120_000L);
        steps.add(new Step(2_000L, client -> check("extra-the-dead-cannot-tell-the-living", heard.stream().noneMatch(line -> line.contains("wtest-dead")), "nothing heard")));

        // ── 准备时间里断线，同一个准备时间里回来：位置、钱、护甲都在 ──
        steps.add(waitRel(2, "FREEZE", 120_000L));
        waitMark(steps, "alive-chat", 30_000L);
        steps.add(new Step(1_000L, client -> check("extra-the-living-can-talk-to-the-room", heard.stream().anyMatch(line -> line.contains("wtest-alive")), "heard")));
        buyStep(steps, "KEVLAR");
        act(steps, 1_000L, "refresh", "");
        steps.add(new Step(1_000L, client -> { moneyMark = com.tacz.guns.csgo.client.CsgoBuyClientState.balance(); vestMark = vest(client); }));
        goOffline(steps, true, 500L);
        steps.add(new Step(2_500L, client -> check("extra-back-in-the-same-freeze-keeps-everything", !client.player.isSpectator()
                        && com.tacz.guns.csgo.client.CsgoBuyClientState.balance() == moneyMark && vest(client).equals(vestMark)
                        && Math.abs(client.player.getY() - placeY) < 0.3 && rel(2, "FREEZE").test(client),
                "balance " + moneyMark + " -> " + com.tacz.guns.csgo.client.CsgoBuyClientState.balance() + " vest " + vestMark + " -> " + vest(client)),
                "+2-FREEZE-again", client -> rel(2, "FREEZE").test(client), 20_000L, client -> arenaAction("refresh", "")));
        steps.add(waitRel(2, "LIVE", 60_000L));
        walkOffPlatformSteps(steps);
        steps.add(new Step(1_000L, client -> arenaSelect(client, 1), "mid-landed", landedGate(), 10_000L, null));
        steps.add(new Step(0L, client -> { }, "mid-host-shot", client -> {
            if (!rel(2, "LIVE").test(client)) return true;
            if (System.currentTimeMillis() >= nextShot && otherPlayer(client) != null) {
                nextShot = System.currentTimeMillis() + 450L;
                aimAtOther(client, 1.65);
                IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot();
            }
            return false;
        }, 90_000L, null));
        matchOver(steps, "extra-mid-bot-over", 90_000L);
        ownThingsBack(steps, "extra-mid-bot-has-his-things-back");
        mark(steps, "bot-done-mid");

        waitMark(steps, "room-stop", 60_000L);
        act(steps, 1_000L, "join_ct", "stop");
        act(steps, 4_000L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        mark(steps, "bot-ready-stop");
        waitMark(steps, "shutdown-ready", 120_000L);
        goOffline(steps, false, 30_000L);
        ownThingsBack(steps, "extra-stop-bot-has-his-things-back");
        steps.add(new Step(2_000L, client -> check("extra-stop-bot-is-in-no-match", !matchActive(), "match active=" + matchActive())));
        return steps;
    }

    // ── 手雷扔出后换世界：新世界里不该看到它 ─────────────────────────────────────────────
    private static int nadeX;
    private static int nadeY;
    private static int nadeZ;
    private static long nadeAt;
    private static long arrivedAt;
    private static int nadesSeen;

    private static int nadesInWorld(Minecraft client) {
        int count = 0;
        for (var entity : client.level.entitiesForRendering()) {
            if (entity instanceof com.tacz.guns.entity.ThrowableCompatEntity && !entity.isRemoved()) count++;
        }
        return count;
    }

    private static boolean in(Minecraft client, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> world) {
        return client.player != null && client.level != null && client.level.dimension() == world;
    }

    private static void toTheEnd(List<Step> steps) {
        steps.add(new Step(100L, client -> client.player.connection.sendCommand("setblock " + nadeX + " " + nadeY + " " + nadeZ + " minecraft:end_portal")));
        steps.add(new Step(0L, client -> { arrivedAt = System.currentTimeMillis(); nadesSeen = 0; log("in the End"); }, "in-the-end",
                client -> in(client, net.minecraft.world.level.Level.END), 30_000L, null));
    }

    private static void backHome(List<Step> steps) {
        command(steps, 500L, "gamemode survival");
        command(steps, 500L, "kill @s");
        steps.add(new Step(2_000L, client -> client.player.connection.sendCommand("setblock " + nadeX + " " + nadeY + " " + nadeZ + " minecraft:air"),
                "home-again", client -> in(client, net.minecraft.world.level.Level.OVERWORLD) && client.player.isAlive(), 30_000L, null));
        command(steps, 800L, "gamemode creative");
        steps.add(new Step(500L, client -> client.player.connection.sendCommand("tp @s " + nadeX + ".5 " + nadeY + " " + nadeZ + ".5")));
        steps.add(new Step(2_500L, client -> {
            // 创造栏界面要开着，不然 CreativeSlotProxyMixin 会把包丢掉
            TaczClientAccess.setScreen(client, new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(
                    client.player, client.player.connection.enabledFeatures(), false));
            creativeAdd(client, 0, ModItems.LRTACTICAL_THROWABLE.createStack(Identifier.parse("lrtactical:m67")));
        }));
        steps.add(new Step(1_500L, client -> { arenaSelect(client, 0); client.player.setXRot(-85.0f); }));
        steps.add(new Step(1_500L, client -> { client.player.setXRot(-85.0f); nadeAt = System.currentTimeMillis(); check("nade-thrown", throwHeld(client), "held=" + client.player.getMainHandItem()); }));
        steps.add(new Step(0L, client -> check("nade-seen-in-its-own-world", true, (System.currentTimeMillis() - nadeAt) + " ms after the throw"),
                "nade-seen-in-its-own-world", client -> nadesInWorld(client) >= 1, 3_000L, null));
    }

    private static List<Step> grenadeWorldSteps() {
        List<Step> steps = new ArrayList<>();
        steps.add(new Step(1_000L, client -> {
            LocalPlayer player = client.player;
            nadeX = player.getBlockX() + 40;
            nadeY = player.getBlockY() + 12;
            nadeZ = player.getBlockZ() + 40;
            player.connection.sendCommand("gamemode creative");
            player.connection.sendCommand("clear");
            player.connection.sendCommand("fill " + (nadeX - 3) + " " + (nadeY - 1) + " " + (nadeZ - 3) + " " + (nadeX + 3) + " " + (nadeY - 1) + " " + (nadeZ + 3) + " minecraft:stone");
        }));
        steps.add(new Step(1_500L, client -> client.player.connection.sendCommand("tp @s " + nadeX + ".5 " + nadeY + " " + nadeZ + ".5")));
        steps.add(new Step(1_500L, client -> { }));
        toTheEnd(steps);           // 第一次只为让末地先生成好，第二次才量
        backHome(steps);
        toTheEnd(steps);
        steps.add(new Step(0L, client -> {
            check("nade-still-in-the-air-on-arrival", arrivedAt - nadeAt < 3_000L, (arrivedAt - nadeAt) + " ms after the throw");
            check("nade-not-drawn-in-the-other-world", nadesSeen == 0, "at most " + nadesSeen + " grenades in the End");
        }, "watched-the-end", client -> {
            nadesSeen = Math.max(nadesSeen, nadesInWorld(client));
            return System.currentTimeMillis() - arrivedAt > 5_000L;
        }, 20_000L, null));
        backHome(steps);
        steps.add(new Step(5_000L, client -> check("nade-gone-after-it-went-off", nadesInWorld(client) == 0, nadesInWorld(client) + " grenades")));
        return steps;
    }

    // ── 手感：射速、切枪、换弹、按键，全部走真按键对应的那条路，再和 CS2 的数值比 ──
    private static final String FEEL_ROOM = "feel";
    private static int fired;
    private static long firstFired;
    private static long lastFired;
    private static long clock;
    private static double farthest;
    private static double standingThrow;
    private static int roundsMark;

    private static void countShots(List<Step> steps) {
        steps.add(new Step(0L, client -> com.tacz.guns.api.event.common.GunFireEvent.CALLBACK.register(event -> {
            if (event.getShooter() != Minecraft.getInstance().player) return;
            if (fired++ == 0) firstFired = System.currentTimeMillis();
            lastFired = System.currentTimeMillis();
            var recoil = (com.tacz.guns.cs2data.Cs2Recoil) secret(com.tacz.guns.client.event.Cs2ViewRecoil.class, null, "RECOIL");
            LocalPlayer shooter = Minecraft.getInstance().player;
            shown.add(new double[]{shooter.getXRot() + recoil.pitch(), shooter.getYRot() - recoil.yaw(), recoil.pitch(), recoil.yaw()});
        })));
    }

    // 每一发：客户端认为子弹往哪飞（俯仰、偏航、其中后坐力的部分），服务端说它往哪飞
    private static final List<double[]> shown = new ArrayList<>();
    private static final java.util.Map<Object, net.minecraft.world.phys.Vec3> flown = new java.util.LinkedHashMap<>();

    static Object call(Class<?> owner, String method) {
        try {
            var declared = owner.getDeclaredMethod(method);
            declared.setAccessible(true);
            return declared.invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static Object secret(Class<?> owner, Object from, String field) {
        try {
            var declared = owner.getDeclaredField(field);
            declared.setAccessible(true);
            return declared.get(from);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static net.minecraft.world.phys.Vec3 flickAim;
    private static final List<Double> flicks = new ArrayList<>();

    private static void watchBullets() {
        for (Object bullet : (Iterable<?>) secret(com.tacz.guns.client.bridge.BridgeBallisticTrailClient.class, null, "TRAILS")) {
            LocalPlayer player = Minecraft.getInstance().player;
            if ((int) secret(bullet.getClass(), bullet, "shooterEntityId") != player.getId()) continue;
            flown.computeIfAbsent(bullet, key -> ((net.minecraft.world.phys.Vec3) secret(key.getClass(), key, "terminalEnd"))
                    .subtract(player.getEyePosition()).normalize());
        }
    }

    private static void holdFire(boolean down) {
        com.tacz.guns.client.input.ShootKey.SHOOT_KEY.setDown(down);
    }

    private static com.tacz.guns.cs2data.Cs2WeaponDefinition heldWeapon(Minecraft client) {
        ItemStack held = client.player.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(held);
        return gun == null ? null : com.tacz.guns.cs2data.Cs2Match.weapon(gun.getGunId(held));
    }

    static int heldRounds(Minecraft client) {
        ItemStack held = client.player.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(held);
        return gun == null ? -1 : gun.getCurrentAmmoCount(held) + (gun.hasBulletInBarrel(held) ? 1 : 0);
    }

    /** 点当前界面上以 {@code text} 开头的按钮。 */
    private static boolean press(Minecraft client, String text) {
        Screen screen = TaczClientAccess.screen(client);
        if (screen instanceof com.tacz.guns.csgo.client.CsgoPage panel) return panel.press(text, false);
        if (screen == null) return false;
        for (var child : screen.children()) {
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget widget
                    && widget.active && widget.getMessage().getString().startsWith(text)) {
                return screen.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(
                        widget.getX() + widget.getWidth() / 2.0, widget.getY() + widget.getHeight() / 2.0,
                        new net.minecraft.client.input.MouseButtonInfo(1, 0)), false); // 26.3 counts the left button as 1
            }
        }
        return false;
    }

    private static boolean refund(Minecraft client) {
        return TaczClientAccess.screen(client) instanceof com.tacz.guns.csgo.client.CsgoBuyScreen shop && shop.press("cs2_wt:awp", true);
    }

    private static void pressStep(List<Step> steps, long delay, String text) {
        steps.add(new Step(delay, client -> { if (!press(client, text)) check("button-" + text, false, "not on the screen"); }));
    }

    private static com.tacz.guns.csgo.client.CsgoBuyClientState.RoomEntry myRoom() {
        return com.tacz.guns.csgo.client.CsgoBuyClientState.rooms().stream()
                .filter(room -> room.member() && !room.isTemplate()).findFirst().orElse(null);
    }

    private static List<Step> feelHostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + FEEL_ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        command(steps, 500L, "gamemode survival");
        countShots(steps);

        // 建房表单：友伤没点过就按默认，点了才算；目标 2~30；修改规则打开规则界面
        steps.add(new Step(1_000L, client -> TaczClientAccess.setScreen(client, new com.tacz.guns.csgo.client.CsgoLobbyScreen())));
        pressStep(steps, 1_500L, "创建房间");
        steps.add(new Step(800L, client -> shot(client, "form_new")));
        pressStep(steps, 300L, "目标 ›");
        pressStep(steps, 300L, "目标 ›");
        pressStep(steps, 300L, "友伤 ›");
        steps.add(new Step(500L, client -> shot(client, "form_changed")));
        pressStep(steps, 300L, "确认创建");
        steps.add(new Step(500L, client -> check("feel-form-room", myRoom().winTarget() == 20 && !myRoom().friendlyFire(),
                "wins=" + myRoom().winTarget() + " friendly fire=" + myRoom().friendlyFire()),
                "form-room", client -> myRoom() != null, 10_000L, null));
        steps.add(new Step(1_000L, client -> shot(client, "form_room")));
        pressStep(steps, 300L, "修改规则");
        steps.add(new Step(500L, client -> { }, "form-rules", client -> TaczClientAccess.screen(client) instanceof com.tacz.guns.csgo.client.CsgoRulesScreen, 6_000L, null));
        ruleIs(steps, "feel-form-rules-screen", "获胜回合数", "20");
        steps.add(new Step(300L, client -> client.player.closeContainer()));
        act(steps, 500L, "leave", "");

        act(steps, 3_000L, "create_room", FEEL_ROOM + "|" + FEEL_ROOM + "|DEFUSAL|2|10|5|0|false|true|true|" + ARENA_MAP);
        steps.add(new Step(300L, client -> check("feel-old-form-keeps-cs2-friendly-fire", myRoom().friendlyFire(),
                "friendly fire=" + myRoom().friendlyFire()), "feel-room", client -> myRoom() != null
                && FEEL_ROOM.equalsIgnoreCase(myRoom().id()), 10_000L, null));
        openRules(steps);
        ruleClicks(steps, "起始金钱", true, true, 16);
        ruleClicks(steps, "回合时间", true, true, 3);
        ruleClicks(steps, "C4 爆炸倒计时", true, false, 4);
        steps.add(new Step(800L, client -> { log("money rule: " + ruleText("起始金钱")); client.player.closeContainer(); }));
        act(steps, 1_500L, "ready", "");
        steps.add(new Step(3_000L, client -> arenaAction("start", ""), "bot-joined", client -> myRoom() != null
                && myRoom().tPlayers() >= 1 && myRoom().ctPlayers() >= 1, 240_000L, client -> arenaAction("refresh", "")));
        steps.add(waitPhase(1, "FREEZE", 60_000L));
        // 准备时间一开始就买：开局装备晚一点才发，不能把刚买的枪清掉
        steps.add(new Step(0L, client -> arenaAction("buy_item", "cs2_wt:m4a1")));
        for (String item : new String[]{"DEFUSE_KIT", "KEVLAR", "lrtactical:flash_grenade", "lrtactical:flash_grenade", "lrtactical:m67"}) buyStep(steps, item);
        steps.add(new Step(1_500L, client -> {
            check("feel-a-gun-bought-at-once-is-kept", !client.player.getInventory().getItem(0).isEmpty(),
                    "slot 1=" + client.player.getInventory().getItem(0) + " balance=" + com.tacz.guns.csgo.client.CsgoBuyClientState.balance());
            arenaSelect(client, 1);
            shot(client, "freeze");
        }));
        steps.add(waitPhase(1, "LIVE", 60_000L));

        // 带消音器的枪不画弹道，看不到子弹去哪：先拆下来
        steps.add(new Step(300L, client -> arenaSelect(client, 0)));
        steps.add(new Step(1_800L, client -> com.tacz.guns.csgo.client.CsgoSilencer.press(client.player)));
        steps.add(new Step(300L, client -> arenaSelect(client, 1), "feel-silencer-off", client -> com.tacz.guns.csgo.client.CsgoSilencer.off(client.player.getMainHandItem())
                && !com.tacz.guns.csgo.client.CsgoSilencer.busy(), 4_000L, null));

        // 切出步枪同时按住扳机：1 秒左右才响第一枪，然后 20 发一发不少
        steps.add(new Step(1_500L, client -> {
            client.player.setXRot(-30.0f);
            fired = 0;
            shown.clear();
            flown.clear();
            clock = System.currentTimeMillis();
            arenaSelect(client, 0);
            holdFire(true);
        }));
        steps.add(new Step(0L, client -> {
            long deploy = Math.round(heldWeapon(client).deploySeconds * 1000.0);
            long waited = firstFired - clock;
            check("feel-first-shot-after-the-deploy-time", waited >= deploy && waited <= deploy + 250,
                    waited + " ms, CS2 " + deploy);
        }, "first-shot", client -> { watchBullets(); return fired > 0; }, 4_000L, null));
        steps.add(new Step(0L, client -> shot(client, "spray"), "ten-shots", client -> { watchBullets(); return fired >= 10; }, 4_000L, null));
        steps.add(new Step(400L, client -> {
            holdFire(false);
            long span = lastFired - firstFired;
            check("feel-every-shot-of-a-full-spray-counts", fired == 20 && span >= 1_850 && span <= 2_300,
                    fired + " shots in " + span + " ms, 20 rounds at " + heldWeapon(client).cycleTimeMillis() + " ms");
        }, "magazine-empty", client -> { watchBullets(); return heldRounds(client) == 0; }, 6_000L, null));
        long[] emptyAt = {0L};
        long[] reloads = {0L};
        steps.add(new Step(0L, client -> {
            double off = 0.0;
            double climb = 0.0;
            double side = 0.0;
            StringBuilder list = new StringBuilder();
            var bullets = new ArrayList<>(flown.values());
            for (int i = 0; i < Math.min(shown.size(), bullets.size()); i++) {
                double[] wanted = shown.get(i);
                double apart = Math.toDegrees(Math.acos(Math.clamp(net.minecraft.world.phys.Vec3
                        .directionFromRotation((float) wanted[0], (float) wanted[1]).dot(bullets.get(i)), -1.0, 1.0)));
                off += apart / shown.size();
                climb = Math.max(climb, -wanted[2]);
                side = Math.max(side, Math.abs(wanted[3]));
                list.append(String.format(java.util.Locale.ROOT, " %.2f/%.2f~%.2f", wanted[3], -wanted[2], apart));
            }
            log("recoil left/up~miss:" + list);
            check("feel-bullets-fly-where-the-crosshair-is", bullets.size() == shown.size() && climb > 4.0 && off < 0.8,
                    String.format(java.util.Locale.ROOT, "%d bullets for %d shots, %.2f degrees off on average, climb %.1f, sideways %.1f",
                            bullets.size(), shown.size(), off, climb, side));
            check("feel-the-aim-itself-stays", Math.abs(client.player.getXRot() + 30.0f) < 0.01f, "pitch " + client.player.getXRot());
        }, "last-bullet", client -> {
            watchBullets();
            if (emptyAt[0] == 0L) emptyAt[0] = System.currentTimeMillis();
            if (reloads[0] == 0L && IClientPlayerGunOperator.fromLocalPlayer(client.player).getDataHolder().isClientReloading())
                reloads[0] = IClientPlayerGunOperator.fromLocalPlayer(client.player).getDataHolder().clientReloadGuardTimestamp;
            return System.currentTimeMillis() - emptyAt[0] > 500L;
        }, 3_000L, null));

        // 打空了自己换弹：V 不打断；按住扳机，换完才响
        steps.add(new Step(0L, client -> {
            fired = 0;
            clock = reloads[0];
            check("feel-an-empty-gun-reloads-by-itself", reloads[0] > 0L && reloads[0] - emptyAt[0] < 300L, (reloads[0] - emptyAt[0]) + " ms after the last round");
        }));
        steps.add(new Step(300L, client -> {
            check("feel-no-gun-butt-in-a-match", !com.tacz.guns.client.input.MeleeKey.onMeleeControllerPress(true), "V does nothing");
            holdFire(true);
        }));
        steps.add(new Step(1_500L, client -> {
            double wanted = (System.currentTimeMillis() - clock) / 1000.0 / heldWeapon(client).reloadSeconds;
            String[] seen = {"no reload animation"};
            double[] done = {-1.0};
            com.tacz.guns.api.TimelessAPI.getGunDisplay(client.player.getMainHandItem()).ifPresent(display -> {
                var controller = display.getAnimationStateMachine().getAnimationController();
                for (int track = 0; track < 64; track++) {
                    var runner = controller.getAnimation(track);
                    if (runner != null && runner.getTransitionTo() != null) runner = runner.getTransitionTo();
                    if (runner != null) log("track " + track + ": " + runner.getAnimation().name);
                    if (runner == null || !runner.getAnimation().name.startsWith("reload")) continue;
                    seen[0] = runner.getAnimation().name + ", " + runner.getAnimation().getMaxEndTimeS() + " s long";
                    done[0] = runner.getProgressNs() / 1e9 / runner.getAnimation().getMaxEndTimeS();
                }
            });
            shot(client, "reload");
            check("feel-reload-animation-fits-the-time", Math.abs(done[0] - wanted) < 0.08,
                    String.format(java.util.Locale.ROOT, "%s: %.2f done, reload %.2f done", seen[0], done[0], wanted));
        }));
        steps.add(new Step(0L, client -> {
            holdFire(false);
            long reload = Math.round(heldWeapon(client).reloadSeconds * 1000.0);
            long waited = firstFired - clock;
            check("feel-first-shot-after-the-reload-time", waited >= reload && waited <= reload + 450, waited + " ms, CS2 " + reload);
        }, "shot-after-reload", client -> fired > 0, 9_000L, null));
        steps.add(new Step(700L, client -> {
            check("feel-shots-after-the-reload-count", heldRounds(client) == 20 - fired, heldRounds(client) + " rounds left after " + fired);
            ItemStack held = client.player.getMainHandItem();
            var before = IGun.getIGunOrNull(held).getFireMode(held);
            IClientPlayerGunOperator.fromLocalPlayer(client.player).fireSelect();
            var after = IGun.getIGunOrNull(client.player.getMainHandItem()).getFireMode(client.player.getMainHandItem());
            check("feel-fire-mode-is-fixed", before == after, before + " -> " + after);
        }));
        // 甩枪：同一刻转身、开枪、再转走，子弹要去开枪那一下看的地方
        for (int i = 0; i < 6; i++) {
            steps.add(new Step(500L, client -> {
                LocalPlayer player = client.player;
                player.setYRot(player.getYRot() + 70.0f);
                player.setXRot(-30.0f);
                flown.clear();
                flickAim = net.minecraft.world.phys.Vec3.directionFromRotation(player.getXRot(), player.getYRot());
                log("flick shot -> " + IClientPlayerGunOperator.fromLocalPlayer(player).shoot());
                player.setYRot(player.getYRot() + 40.0f);
            }));
            steps.add(new Step(0L, client -> flicks.add(Math.toDegrees(Math.acos(Math.clamp(
                    flickAim.dot(flown.values().iterator().next()), -1.0, 1.0)))),
                    "flick-bullet", client -> { watchBullets(); return !flown.isEmpty(); }, 3_000L, null));
        }
        steps.add(new Step(0L, client -> {
            client.player.setYRot(client.player.getYRot() - 6 * 110.0f);
            check("feel-flick-shots-go-where-the-crosshair-was", flicks.size() == 6 && flicks.stream().allMatch(off -> off < 3.0),
                    "degrees off: " + flicks.stream().map(off -> String.format(java.util.Locale.ROOT, "%.2f", off)).toList());
        }));

        // 按住不扔，松手才扔；站着和蹲着，左键雷一样远；左右键一起是中间
        for (int i = 0; i < 3; i++) {
            boolean crouched = i == 1;
            boolean both = i == 2;
            String name = both ? "both-buttons" : crouched ? "crouched" : "standing";
            steps.add(new Step(700L, client -> {
                arenaSelect(client, throwableSlot(client, both ? "lrtactical:m67" : "lrtactical:flash_grenade"));
                client.options.keyShift.setDown(crouched);
                client.player.setYRot(180.0f);
                client.player.setXRot(-10.0f);
            }));
            steps.add(new Step(1_500L, client -> {
                farthest = 0.0;
                roundsMark = client.player.getMainHandItem().getCount();
                client.options.keyAttack.setDown(true);
                client.options.keyUse.setDown(both);
            }));
            steps.add(new Step(600L, client -> {
                shot(client, "pin_" + name.replace('-', '_'));
                check("feel-held-pin-" + name, client.player.getMainHandItem().getItem() instanceof ThrowableCompatItem
                        && client.player.getMainHandItem().getCount() == roundsMark && nadesInWorld(client) == 0,
                        "held=" + client.player.getMainHandItem() + ", " + nadesInWorld(client) + " in the air");
                client.options.keyAttack.setDown(false);
                client.options.keyUse.setDown(false);
                clock = System.currentTimeMillis();
            }));
            steps.add(new Step(1_500L, client -> {
                client.options.keyShift.setDown(false);
                String far = String.format(java.util.Locale.ROOT, "%.1f blocks, standing %.1f", farthest, standingThrow);
                if (both) check("feel-both-buttons-throw-halfway", farthest > standingThrow * 0.45 && farthest < standingThrow * 0.85, far);
                // Measured one second after the release, still in the air: a tick more or less is 0.8 blocks.
                else if (crouched) check("feel-a-crouched-throw-flies-as-far", Math.abs(farthest - standingThrow) < 2.5, far);
                else {
                    standingThrow = farthest;
                    check("feel-thrown-on-release", farthest > 5.0, String.format(java.util.Locale.ROOT, "%.1f blocks", farthest));
                }
            }, "grenade-flies", client -> {
                for (var entity : client.level.entitiesForRendering()) {
                    if (entity instanceof com.tacz.guns.entity.ThrowableCompatEntity) farthest = Math.max(farthest,
                            Math.hypot(entity.getX() - client.player.getX(), entity.getZ() - client.player.getZ()));
                }
                return System.currentTimeMillis() - clock > 1_000L;
            }, 3_000L, null));
        }
        mark(steps, "feel-plant");

        // 按住 E：先背对着包（不能拆），转过来不用重新按就开始拆
        steps.add(new Step(300L, client -> log("bomb planted"), "bomb-planted",
                client -> com.tacz.guns.csgo.client.CsgoMatchHudState.bombPlanted(), 60_000L, client -> arenaAction("refresh", "")));
        walkOffPlatformSteps(steps);
        steps.add(new Step(500L, client -> { }, "landed", landedGate(), 10_000L, null));
        steps.add(walkToOther(1.2, 20_000L));
        steps.add(new Step(500L, client -> {
            client.player.setYRot(client.player.getYRot() + 180.0f);
            client.player.setXRot(0.0f);
            client.options.keyInventory.setDown(true);
        }));
        steps.add(new Step(1_500L, client -> {
            check("feel-holding-e-near-the-bomb", com.tacz.guns.client.input.BombDefuseClient.isHolding(), "holding, looking away");
            check("feel-no-shot-while-holding-e", IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot()
                    != com.tacz.guns.api.entity.ShootResult.SUCCESS, "shot refused");
            aimAtOther(client, 0.1);
            clock = System.currentTimeMillis();
        }));
        steps.add(new Step(0L, client -> {
            client.options.keyInventory.setDown(false);
            long took = System.currentTimeMillis() - clock;
            check("feel-defuse-starts-without-pressing-again", took >= 4_900 && took <= 6_500, took + " ms, with a kit 5000");
        }, "defused", client -> !com.tacz.guns.client.input.BombDefuseClient.isHolding(), 12_000L, null));
        steps.add(waitPhase(2, "FREEZE", 30_000L));
        // 商店：刚买的能退，退完钱一分不少
        steps.add(new Step(300L, client -> arenaAction("buy", "")));
        steps.add(new Step(500L, client -> balanceMark = com.tacz.guns.csgo.client.CsgoBuyClientState.balance()));
        buyStep(steps, "cs2_wt:awp");
        steps.add(new Step(800L, client -> TaczClientAccess.setScreen(client, new com.tacz.guns.csgo.client.CsgoBuyScreen())));
        steps.add(new Step(700L, client -> shot(client, "buy_refund")));
        steps.add(new Step(100L, client -> check("feel-refund-on-the-right-button", refund(client), "no refund for the AWP")));
        steps.add(new Step(300L, client -> {
            shot(client, "buy_refunded");
            check("feel-refund-gives-the-money-back", !refund(client), "balance " + balanceMark + ", no refund button left");
            TaczClientAccess.setScreen(client, null);
        }, "refunded", client -> com.tacz.guns.csgo.client.CsgoBuyClientState.balance() == balanceMark, 4_000L, null));
        buyStep(steps, "cs2_wt:awp");
        // 按住 Tab 时服务器自己的玩家列表，和打死人后的击杀提示
        steps.add(new Step(1_000L, client -> client.options.keyPlayerList.setDown(true)));
        steps.add(new Step(800L, client -> shot(client, "tab")));
        steps.add(new Step(300L, client -> client.options.keyPlayerList.setDown(false)));
        steps.add(waitPhase(2, "LIVE", 60_000L));
        // AWP：开枪就退镜，拉完栓回到原来的倍数；换枪之后不再回来
        steps.add(new Step(500L, client -> { arenaSelect(client, 0); client.player.setXRot(-60.0f); }));
        steps.add(new Step(2_000L, client -> com.tacz.guns.client.input.AimKey.onAimControllerPress(true)));
        steps.add(new Step(600L, client -> com.tacz.guns.client.input.AimKey.onAimControllerPress(true)));
        steps.add(new Step(800L, client -> {
            zoomMark = heldZoom(client);
            shot(client, "scoped");
            check("feel-awp-scoped-on-step-2", scoped(client) && zoomMark > 0, "zoom step " + zoomMark);
            clock = System.currentTimeMillis();
            log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
        }));
        steps.add(new Step(400L, client -> {
            shot(client, "unscoped_after_shot");
            check("feel-awp-leaves-the-scope", !scoped(client), "0.4 s after the shot");
        }));
        steps.add(new Step(100L, client -> {
            long took = System.currentTimeMillis() - clock;
            long cycle = heldWeapon(client).cycleTimeMillis();
            check("feel-awp-back-in-the-scope", took >= cycle && took <= cycle + 200 && heldZoom(client) == zoomMark,
                    took + " ms, CS2 " + cycle + ", zoom step " + heldZoom(client));
        }, "scope-back", client -> scoped(client), 3_000L, null));
        steps.add(new Step(600L, client -> IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot()));
        steps.add(new Step(200L, client -> arenaSelect(client, 1)));
        steps.add(new Step(2_000L, client -> {
            check("feel-no-scope-back-on-another-weapon", !scoped(client), "holding the pistol");
            arenaSelect(client, 0);
        }));
        steps.add(new Step(2_000L, client -> check("feel-no-scope-back-after-the-switch", !scoped(client), "holding the AWP again")));
        steps.add(new Step(200L, client -> {
            shot(client, "kill_feed");
            check("feel-kill-is-in-the-feed-not-in-the-chat", heard.stream().noneMatch(line -> line.contains("爆头") || line.contains("[AWP")),
                    com.tacz.guns.csgo.client.CsgoKillFeed.size() + " lines in the feed");
        }, "kill-feed", client -> com.tacz.guns.csgo.client.CsgoKillFeed.size() > 0, 15_000L, client -> {
            // 不开镜的 AWP 本来就打不准：先开镜，再瞄准开枪，打中为止
            long since = System.currentTimeMillis() - clock;
            if (!live(2) || otherPlayer(client) == null) return;
            if (!scoped(client) && since > 1_800L) {
                com.tacz.guns.client.input.AimKey.onAimControllerPress(true);
                clock = System.currentTimeMillis();
            } else if (scoped(client) && since > 700L && aimAtOther(client, 1.65)) {
                log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
                clock = System.currentTimeMillis();
            }
        }));
        steps.add(new Step(1_500L, client -> client.options.keyPlayerList.setDown(true)));
        steps.add(new Step(800L, client -> { shot(client, "tab_after"); client.options.keyPlayerList.setDown(false); }));
        mark(steps, "feel-done");
        command(steps, 1_500L, "csgo admin close " + FEEL_ROOM);
        steps.add(new Step(3_000L, client -> { }));
        return steps;
    }

    private static int zoomMark;
    private static int balanceMark;

    private static boolean scoped(Minecraft client) {
        return IClientPlayerGunOperator.fromLocalPlayer(client.player).isAim();
    }

    private static int heldZoom(Minecraft client) {
        ItemStack held = client.player.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(held);
        return gun == null ? -1 : gun.getScopeZoomNumber(held);
    }

    static int throwableSlot(Minecraft client, String id) {
        for (int i = 0; i < 9; i++) {
            if (isThrowable(client.player.getInventory().getItem(i), id)) return i;
        }
        return client.player.getInventory().getSelectedSlot();
    }

    private static List<Step> feelBotSteps() {
        List<Step> steps = new ArrayList<>();
        countShots(steps);
        steps.add(new Step(12_000L, client -> arenaAction("join_t", FEEL_ROOM), "feel-room", client ->
                com.tacz.guns.csgo.client.CsgoBuyClientState.rooms().stream().anyMatch(room -> FEEL_ROOM.equalsIgnoreCase(room.id())),
                300_000L, client -> arenaAction("refresh", "")));
        act(steps, 1_500L, "team_t", "");
        act(steps, 1_500L, "ready", "");
        steps.add(waitPhase(1, "FREEZE", 120_000L));
        buyStep(steps, "cs2_wt:sawedoff");
        steps.add(new Step(1_500L, client -> arenaSelect(client, 0)));
        steps.add(waitPhase(1, "LIVE", 60_000L));

        // 短管霰弹枪：一发一发装，开枪打断
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i < 3; i++) steps.add(new Step(1_000L, client -> {
                client.player.setYRot(0.0f);
                client.player.setXRot(60.0f);
                log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
            }));
            if (round == 0) {
                steps.add(new Step(900L, client -> {
                    check("feel-bot-three-shells-gone", heldRounds(client) == 4, heldRounds(client) + " of 7");
                    IClientPlayerGunOperator.fromLocalPlayer(client.player).reload();
                    clock = System.currentTimeMillis();
                }));
                steps.add(new Step(900L, client -> check("feel-bot-one-shell-after-0.9s", heldRounds(client) == 5, heldRounds(client) + " of 7")));
                steps.add(new Step(0L, client -> {
                    long took = System.currentTimeMillis() - clock;
                    check("feel-bot-loads-shell-by-shell", took >= 1_500 && took <= 2_300, "3 shells in " + took + " ms, CS2 1600");
                }, "loaded", client -> heldRounds(client) == 7, 6_000L, null));
            } else {
                steps.add(new Step(900L, client -> {
                    roundsMark = heldRounds(client);
                    IClientPlayerGunOperator.fromLocalPlayer(client.player).reload();
                }));
                steps.add(new Step(900L, client -> {
                    fired = 0;
                    int loaded = heldRounds(client);
                    var result = IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot();
                    check("feel-bot-a-shot-stops-the-reload", loaded == roundsMark + 1
                            && result == com.tacz.guns.api.entity.ShootResult.SUCCESS, roundsMark + " -> " + loaded + " rounds, " + result);
                    roundsMark = loaded;
                }));
                steps.add(new Step(1_800L, client -> check("feel-bot-no-more-shells-after-it", heldRounds(client) == roundsMark - 1,
                        heldRounds(client) + " rounds")));
            }
        }
        // 格洛克：右键切三连发，一次扳机三发，按住也不会再来一次；再按右键切回来
        steps.add(new Step(500L, client -> arenaSelect(client, 1)));
        steps.add(new Step(1_500L, client -> {
            client.player.setXRot(60.0f);
            com.tacz.guns.client.input.AimKey.onAimControllerPress(true);
        }));
        steps.add(new Step(600L, client -> {
            shot(client, "glock_burst");
            fired = 0;
            roundsMark = heldRounds(client);
            holdFire(true);
        }));
        steps.add(new Step(1_500L, client -> {
            holdFire(false);
            check("feel-bot-glock-burst", fired == 3 && heldRounds(client) == roundsMark - 3 && lastFired - firstFired <= 200,
                    fired + " shots in " + (lastFired - firstFired) + " ms, " + roundsMark + " -> " + heldRounds(client) + " rounds");
            com.tacz.guns.client.input.AimKey.onAimControllerPress(true);
        }));
        steps.add(new Step(600L, client -> {
            fired = 0;
            roundsMark = heldRounds(client);
            holdFire(true);
        }));
        steps.add(new Step(800L, client -> {
            holdFire(false);
            check("feel-bot-glock-single-again", fired == 1 && heldRounds(client) == roundsMark - 1,
                    fired + " shots, " + roundsMark + " -> " + heldRounds(client) + " rounds");
        }));
        waitMark(steps, "feel-plant", 60_000L);
        plantSteps(steps, 1);
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        buyStep(steps, "cs2_wt:ak47");
        steps.add(new Step(2_000L, client -> client.options.keyPlayerList.setDown(true)));
        steps.add(new Step(800L, client -> { shot(client, "tab_enemy"); client.options.keyPlayerList.setDown(false); }));
        steps.add(new Step(300L, client -> shot(client, "killed"), "killed", client -> com.tacz.guns.csgo.client.CsgoKillFeed.size() > 0, 60_000L, null));
        waitMark(steps, "feel-done", 90_000L);
        steps.add(new Step(1_000L, client -> { }));
        return steps;
    }

    private static int laserOfHeld(Minecraft client) { return laserOf(client.player); }

    private static int laserOf(net.minecraft.world.entity.player.Player who) {
        ItemStack held = who.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(held);
        return gun == null ? -1 : com.tacz.guns.util.LaserColorUtil.getLaserColor(gun.getAttachment(held, AttachmentType.LASER)) & 0xFFFFFF;
    }

    /** The colour of a laser on a server with the plugin. Every shot makes the gun anew from what the server knows of it. */
    private static List<Step> laserSteps() {
        List<Step> steps = new ArrayList<>();
        steps.add(new Step(1_000L, client -> {
            client.player.connection.sendCommand("gamemode creative");
            client.player.connection.sendCommand("clear");
            client.player.connection.sendCommand("taczgun give " + client.player.getScoreboardName() + " tacz:m4a1");
        }));
        steps.add(new Step(3_500L, client -> {
            for (int i = 0; i < 9; i++) if (IGun.getIGunOrNull(client.player.getInventory().getItem(i)) != null) gunSlot = i;
            client.player.getInventory().setSelectedSlot(Math.max(0, gunSlot));
            TaczClientAccess.setScreen(client, new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(
                    client.player, client.player.connection.enabledFeatures(), false));
            creativeAdd(client, 5, AttachmentItemBuilder.create().setId(Identifier.parse("tacz:laser_peq15")).build());
        }));
        steps.add(new Step(2_000L, client -> {
            TaczClientAccess.setScreen(client, null);
            ClientPlayNetworking.send(new ClientMessageRefitGun(5, gunSlot, AttachmentType.LASER));
        }));
        steps.add(new Step(2_500L, client -> {
            ItemStack held = client.player.getMainHandItem();
            IGun gun = IGun.getIGunOrNull(held);
            check("laser-installed", gun != null && Identifier.parse("tacz:laser_peq15").equals(gun.getAttachmentId(held, AttachmentType.LASER)),
                    held + " colour " + Integer.toHexString(laserOfHeld(client)));
            TaczClientAccess.setScreen(client, new com.tacz.guns.client.gui.GunRefitScreen());
        }));
        steps.add(new Step(1_500L, client -> {
            var sliders = new com.tacz.guns.client.gui.components.refit.HSVSliderGroup(0, 0, 100, 16, client.player.getInventory(), gunSlot, AttachmentType.LASER);
            sliders.getSaturationSlider().setValue(1.0);
            sliders.getHueSlider().setValue(1.0 / 3.0);
            sliders.apply();
            ammoMark = laserOfHeld(client);
            // The slider knows whole steps only
            check("laser-slider-shows-at-once", (ammoMark & 0xFF00) == 0xFF00 && (ammoMark & 0xFF00FF) == (ammoMark & 0x0F000F), "colour " + Integer.toHexString(ammoMark));
            var screen = TaczClientAccess.screen(client);
            check("laser-refit-screen-is-open", screen instanceof com.tacz.guns.client.gui.GunRefitScreen, String.valueOf(screen));
            if (screen != null) screen.onClose();
        }));
        steps.add(new Step(2_000L, client -> {
            knifeSwingMark = heldAmmo(client);
            log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
        }));
        steps.add(new Step(2_000L, client -> check("laser-colour-is-kept-by-the-server", heldAmmo(client) == knifeSwingMark - 1 && laserOfHeld(client) == ammoMark,
                "ammo " + knifeSwingMark + " -> " + heldAmmo(client) + " colour " + Integer.toHexString(laserOfHeld(client)))));
        steps.add(new Step(200L, client -> client.player.connection.sendCommand("tp TaczBot " + client.player.getScoreboardName())));
        steps.add(new Step(800L, client -> tell("laser-coloured", String.valueOf(ammoMark))));
        waitMark(steps, "laser-seen", 60_000L);
        goOffline(steps, true, 3_000L);
        steps.add(new Step(3_000L, client -> check("laser-colour-is-there-after-coming-back", laserOfHeld(client) == ammoMark, "colour " + Integer.toHexString(laserOfHeld(client)) + ", wanted " + Integer.toHexString(ammoMark))));
        mark(steps, "laser-over");
        return steps;
    }

    /** Somebody else looks at the gun with the coloured laser. */
    static List<Step> laserOtherSteps() {
        List<Step> steps = new ArrayList<>();
        waitMark(steps, "laser-coloured", 120_000L);
        steps.add(new Step(2_000L, client -> {
            int wanted = Integer.parseInt(told("laser-coloured").strip());
            var host = client.level.players().stream().filter(one -> one.getScoreboardName().equals("TaczSelfCheck")).findFirst().orElse(null);
            check("laser-others-see-the-colour", host != null && laserOf(host) == wanted, host == null ? "nobody there" : "colour " + Integer.toHexString(laserOf(host)) + ", wanted " + Integer.toHexString(wanted));
        }));
        mark(steps, "laser-seen");
        waitMark(steps, "laser-over", 60_000L);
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

    static boolean isThrowable(ItemStack stack, String id) {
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
    static ItemStack bridgeGun(String gunId, Map<AttachmentType, String> attachments) {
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

    static void check(String name, boolean ok, String detail) {
        if (ok) {
            pass++;
        } else {
            fail++;
        }
        GunMod.LOGGER.info("[SELF-CHECK] {} {}: {}", ok ? "PASS" : "FAIL", name, detail);
    }

    private static void finish(Minecraft client, long now) {
        GunMod.LOGGER.info("[SELF-CHECK] RESULT pass={} fail={}", pass, fail);
        if (part + 1 < ARENA_ROLES.length) {
            log("ROLE " + ARENA_ROLE + " is over");
            pass = fail = 0;
            told(part, ARENA_ROLE.equals("-") ? "idle" : "over", client.getUser().getName());
            advance(Stage.BETWEEN, now);
            return;
        }
        advance(Stage.DONE, now);
        client.stop();
    }

    private static void told(int which, String what, String who) {
        try {
            java.nio.file.Files.createDirectories(CHAIN);
            java.nio.file.Files.writeString(CHAIN.resolve(which + "-" + what + "-" + who), "");
        } catch (java.io.IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private static java.util.List<java.nio.file.Path> chainFiles(String start) {
        try (var all = java.nio.file.Files.list(CHAIN)) {
            return all.filter(file -> file.getFileName().toString().startsWith(start)).toList();
        } catch (java.io.IOException none) {
            return List.of();
        }
    }

    /** A minute after the first one is through with a part it is over for everybody, as in a run of its own. */
    private static boolean othersAreDone(long now) {
        if (ARENA_ROLES.length == 1 || now - chainSeen < 1_000L) return false;
        chainSeen = now;
        for (java.nio.file.Path file : chainFiles(part + "-over-")) if (now - file.toFile().lastModified() > 60_000L) return true;
        return false;
    }

    /** Leaves the match, meets the others, and begins the next part. The first game clears the marks of the part before. */
    private static void between(Minecraft client, Screen screen, long now) {
        if (client.player == null) {
            if (now >= reconnectAt) {
                reconnectAt = now + 25_000L;
                log("connecting again");
                ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(SERVER),
                        new ServerData("tacz-selfcheck", SERVER, ServerData.Type.OTHER), false, null);
            }
            return;
        }
        if (now - chainSeen < 1_000L) return;
        chainSeen = now;
        if (client.player.isDeadOrDying()) client.player.respawn();
        if (screen != null) TaczClientAccess.setScreen(client, null);
        net.minecraft.client.KeyMapping.releaseAll();
        boolean first = !ARENA_ROLES[0].startsWith("mate") && !ARENA_ROLES[0].startsWith("bot") && client.getUser().getName().equals("TaczSelfCheck");
        if (now - lastWaitAction >= 3_000L && chainFiles(part + "-out-" + client.getUser().getName()).isEmpty()) {
            lastWaitAction = now;
            boolean out = now - stageSince > 5_000L && !com.tacz.guns.csgo.client.CsgoMatchHudState.matchActive() && !client.player.isSpectator();
            if (out) told(part, "out", client.getUser().getName());
            else client.player.connection.sendCommand("csgo leave");
        }
        if (first && chainFiles(part + 1 + "-go").isEmpty() && (chainFiles(part + "-out-").size() >= GAMES || now - stageSince > 100_000L)) {
            for (java.io.File old : java.util.Objects.requireNonNullElse(SYNC.toFile().listFiles(), new java.io.File[0])) if (old.isFile() && !old.getName().endsWith(".cmd")) old.delete();
            told(part + 1, "go", "all");
        }
        if (chainFiles(part + 1 + "-go").isEmpty()) return;
        ARENA_ROLE = ARENA_ROLES[++part];
        ONLINE_STEPS = stepsOf();
        onlineIndex = 0;
        gateOpen = false;
        expectOffline = false;
        deathPages = 0;
        heard.clear();
        soundsAt.clear();
        log("ROLE " + ARENA_ROLE + " begins");
        advance(Stage.ONLINE_RUN, now);
    }

    private static void advance(Stage next, long now) {
        stage = next;
        stageSince = now;
    }

    static void log(String message) {
        GunMod.LOGGER.info("[SELF-CHECK] {}", message);
    }
}
