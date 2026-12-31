package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.nbt.GunItemDataAccessor;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.init.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;

/**
 * 开发用 A/B 帧率采集（{@code -Dtacz.dev.perf=<标签>}）。
 * 自动：标题 → 单人列表 → 创建世界 → 进入世界，然后依次采样三个阶段并写日志后退出：
 * <ol>
 *   <li>empty：空手；</li>
 *   <li>gun：主手持一把带全套配件的枪（仅客户端侧，用来走第一人称渲染 + 枪械数据访问）；</li>
 *   <li>gun+inv：枪 + 背包塞满带 custom_data 的物品（模拟服务器侧数据，走每 tick 背包扫描）。</li>
 * </ol>
 * 每个阶段输出：平均/最小/最大 FPS、渲染线程分配速率(MB/s)、渲染线程 CPU 占比、GC 时间占比。
 * 只使用 1.1.0 与 1.1.1 都有的 API，所以同一份代码可以放进基线树做对照。
 */
final class TaczDevPerf {
    private static final String TAG = System.getProperty("tacz.dev.perf");
    private static final boolean ENABLED = TAG != null && !TAG.isBlank();

    private enum Stage { TITLE, LIST, CREATE, JOINING, EMPTY_WARM, EMPTY, GUN_WARM, GUN, INV_WARM, INV, AIM_WARM, AIM, FIRES, DONE }

    private static final long WARM_MS = 8_000L;
    private static final long MEASURE_MS = 20_000L;

    private static Stage stage = Stage.TITLE;
    private static long stageSince = System.currentTimeMillis();
    private static boolean created;

    private static long sampleStartWall;
    private static long sampleStartCpu;
    private static long sampleStartAlloc;
    private static long sampleStartGc;
    private static long lastSampleTick;
    private static int fpsSum;
    private static int fpsCount;
    private static int fpsMin = Integer.MAX_VALUE;
    private static int fpsMax;
    private static int tickCounter;

    private TaczDevPerf() {
    }

    static void tick(Minecraft client) {
        if (!ENABLED || client == null || stage == Stage.DONE) {
            return;
        }
        long now = System.currentTimeMillis();
        Screen screen = TaczClientAccess.screen(client);
        switch (stage) {
            case TITLE -> {
                if (screen instanceof TitleScreen && now - stageSince >= 5_000L) {
                    TaczClientAccess.setScreen(client, new SelectWorldScreen(screen));
                    advance(Stage.LIST, now);
                } else if (!(screen instanceof TitleScreen)) {
                    stageSince = now;
                }
            }
            case LIST -> {
                if (screen instanceof CreateWorldScreen) {
                    // 没有任何存档时，原版会从列表直接跳到创建世界界面
                    advance(Stage.CREATE, now);
                } else if (screen instanceof SelectWorldScreen && now - stageSince >= 3_000L) {
                    CreateWorldScreen.openFresh(client, () -> TaczClientAccess.setScreen(client, new TitleScreen()));
                    advance(Stage.CREATE, now);
                }
            }
            case CREATE -> {
                if (screen instanceof CreateWorldScreen && now - stageSince >= 3_000L && !created) {
                    created = true;
                    try {
                        // 固定种子 + 和平难度，保证每次 A/B 看到同一片地形且没有怪物干扰
                        var ui = ((CreateWorldScreen) screen).getUiState();
                        ui.setSeed("424242");
                        ui.setDifficulty(net.minecraft.world.Difficulty.PEACEFUL);
                        ui.setGenerateStructures(false);
                        Method onCreate = CreateWorldScreen.class.getDeclaredMethod("onCreate");
                        onCreate.setAccessible(true);
                        onCreate.invoke(screen);
                        log("create world triggered");
                    } catch (Throwable error) {
                        GunMod.LOGGER.error("[PERF-RUN] cannot trigger create world", error);
                        stage = Stage.DONE;
                        client.stop();
                        return;
                    }
                    advance(Stage.JOINING, now);
                }
            }
            case JOINING -> {
                if (client.player != null && client.level != null && screen == null && now - stageSince >= 1_000L) {
                    // 进入世界后让区块、着色器、JIT 稳定一会儿
                    if (client.player.tickCount > 20 * 12) {
                        log("in world, tickCount=" + client.player.tickCount);
                        advance(Stage.EMPTY_WARM, now);
                    }
                } else if (client.player == null) {
                    stageSince = now;
                }
            }
            case EMPTY_WARM -> {
                if ((TAG.startsWith("fires") || RADAR || BOOM) && now - stageSince >= WARM_MS) {
                    advance(Stage.FIRES, now);
                } else if (now - stageSince >= WARM_MS) {
                    startSample(now);
                    advance(Stage.EMPTY, now);
                }
            }
            case EMPTY -> {
                collect(client);
                if (now - stageSince >= MEASURE_MS) {
                    report("empty-hand", now);
                    giveGun(client);
                    advance(Stage.GUN_WARM, now);
                }
            }
            case GUN_WARM -> {
                if (now - stageSince >= WARM_MS) {
                    startSample(now);
                    advance(Stage.GUN, now);
                }
            }
            case GUN -> {
                collect(client);
                if (now - stageSince >= MEASURE_MS) {
                    report("gun-in-hand", now);
                    fillInventory(client);
                    advance(Stage.INV_WARM, now);
                }
            }
            case INV_WARM -> {
                if (now - stageSince >= WARM_MS) {
                    startSample(now);
                    advance(Stage.INV, now);
                }
            }
            case INV -> {
                collect(client);
                if (now - stageSince >= MEASURE_MS) {
                    report("gun+full-inventory", now);
                    try {
                        com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator
                                .fromLocalPlayer(client.player).aim(true);
                        log("aiming through scope");
                    } catch (Throwable error) {
                        GunMod.LOGGER.error("[PERF-RUN] cannot aim", error);
                    }
                    advance(Stage.AIM_WARM, now);
                }
            }
            case AIM_WARM -> {
                if (now - stageSince >= WARM_MS) {
                    startSample(now);
                    advance(Stage.AIM, now);
                }
            }
            case AIM -> {
                collect(client);
                if (now - stageSince >= MEASURE_MS) {
                    report("gun-aiming-scope", now);
                    advance(Stage.DONE, now);
                    log("finished");
                    client.stop();
                }
            }
            case FIRES -> {
                if (!(BOOM ? boom(client, now - stageSince) : fires(client, now - stageSince))) {
                    advance(Stage.DONE, now);
                    log("finished");
                    client.stop();
                }
            }
            default -> {
            }
        }
    }

    // What burning floors cost, or with the tag radar the radar and the names: a few frames without, a few with, and so
    // on, so that a machine that is busy with something else slows both down alike. A smoke for comparison (-1).
    private static final boolean RADAR = TAG != null && TAG.startsWith("radar");
    private static final int[] TURNS = RADAR ? new int[]{0, 1, 0, 2, 0, 3} : new int[]{0, 1, 0, 3, 0, 10, 0, -1, 0, -2, 0, -3};
    private static final int BLOCK = 30;
    private static final int LEFT_OUT = 6;
    private static final long LONG_MS = 150_000L;
    private static final java.util.Map<Integer, java.util.List<Double>> TIMES = new java.util.TreeMap<>();
    private static int turn = -1;
    private static int photo = -1;
    private static boolean hooked;
    private static long lastFrame;
    private static int frame;

    /** With the tag boom: the cloud of a C4 again and again, 30 blocks away, against the quiet before the next one. */
    private static final boolean BOOM = TAG != null && TAG.startsWith("boom");
    private static final long BOOM_EVERY = 9_000L;
    private static final java.util.List<Double> CLOUD = new java.util.ArrayList<>();
    private static final java.util.List<Double> QUIET = new java.util.ArrayList<>();
    private static long boomAt;
    private static int booms;

    private static boolean boom(Minecraft client, long since) {
        if (!hooked) {
            hooked = true;
            client.options.enableVsync().set(false);
            client.options.framerateLimit().set(260);
            client.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
            client.player.setXRot(-8.0f);
            net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
                long now = System.nanoTime();
                double took = (now - lastFrame) / 1.0e6;
                lastFrame = now;
                long age = System.currentTimeMillis() - boomAt;
                // The first one loads what it needs
                if (booms < 2) return;
                if (age > 1_500L && age < 3_200L) CLOUD.add(took);
                else if (age > 7_000L) QUIET.add(took);
            });
        }
        if (System.currentTimeMillis() - boomAt > BOOM_EVERY) {
            boomAt = System.currentTimeMillis();
            booms++;
            var at = client.player.position().add(net.minecraft.world.phys.Vec3.directionFromRotation(0.0f, client.player.getYRot()).scale(30.0));
            com.tacz.guns.client.bridge.C4ExplosionClient.play(at);
        }
        if (since < 80_000L || CLOUD.isEmpty() || QUIET.isEmpty()) return true;
        double[] parts = {0.25, 0.5, 0.9, 0.98};
        double[] quiet = at(QUIET, parts);
        double[] cloud = at(CLOUD, parts);
        log(String.format(java.util.Locale.ROOT, "[%s] RESULT quiet: %.2f %.2f %.2f %.2f ms a frame (fastest quarter, middle, slowest tenth, slowest fiftieth), %d frames", TAG, quiet[0], quiet[1], quiet[2], quiet[3], QUIET.size()));
        log(String.format(java.util.Locale.ROOT, "[%s] RESULT cloud: %.2f %.2f %.2f %.2f ms a frame, %+.2f %+.2f %+.2f %+.2f, %d frames", TAG, cloud[0], cloud[1], cloud[2], cloud[3],
                cloud[0] - quiet[0], cloud[1] - quiet[1], cloud[2] - quiet[2], cloud[3] - quiet[3], CLOUD.size()));
        return false;
    }

    private static boolean fires(Minecraft client, long since) {
        if (!hooked) {
            hooked = true;
            client.options.enableVsync().set(false);
            client.options.framerateLimit().set(260);
            client.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
            client.player.setXRot(12.0f);
            if (RADAR) radar(client);
            else burn(client);
            if (PROFILE) watch();
            net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
                long now = System.nanoTime();
                if (turn >= 0 && frame >= LEFT_OUT) TIMES.computeIfAbsent(TURNS[turn % TURNS.length], many -> new java.util.ArrayList<>()).add((now - lastFrame) / 1.0e6);
                lastFrame = now;
                if (++frame < BLOCK && turn >= 0) return;
                frame = 0;
                if (turn >= 0) laid(TURNS[turn % TURNS.length]);
                // The flames need a moment to grow.
                if (System.currentTimeMillis() - stageSince > 3_000L) show(TURNS[++turn % TURNS.length]);
            });
        }
        if (RADAR) radar(client);
        // Between two frames, and among those that do not count: within a frame the picture is still empty.
        if (turn > photo && turn < 2 * TURNS.length && frame >= 2 && frame < LEFT_OUT) {
            photo = turn;
            net.minecraft.client.Screenshot.grab(client.gameDirectory, (RADAR ? "radar_" : "fires_") + turn + ".png", client.gameRenderer.mainRenderTarget(), 1, message -> { });
        }
        if (since < LONG_MS) return true;
        watching = false;
        SEEN.forEach((many, methods) -> {
            int all = methods.getOrDefault("", 1);
            java.util.Map<String, Integer> quiet = SEEN.getOrDefault(0, java.util.Map.of());
            int quietAll = quiet.getOrDefault("", 1);
            log("[" + TAG + "] SAMPLES " + many + ": " + all);
            // How much more of a frame each method takes than without anything.
            java.util.function.ToDoubleFunction<String> more = method -> 100.0 * methods.get(method) / all - 100.0 * quiet.getOrDefault(method, 0) / quietAll;
            methods.keySet().stream().filter(method -> !method.isEmpty()).sorted(java.util.Comparator.comparingDouble(more).reversed()).limit(many == 0 ? 0 : 60)
                    .forEach(method -> log(String.format(java.util.Locale.ROOT, "[%s] TAKES %d %+.1f%% (%.1f%%) %s", TAG, many, more.applyAsDouble(method), 100.0 * methods.get(method) / all, method)));
        });
        LAID.forEach((many, laid) -> log("[" + TAG + "] LAID " + many + ": " + laid[0] + " pixels of rows in the texture of the match UI, and it began anew " + laid[1] + " times"));
        double[] parts = {0.1, 0.25, 0.5};
        double[] none = at(TIMES.get(0), parts);
        TIMES.forEach((many, times) -> {
            double[] own = at(times, parts);
            log(String.format(java.util.Locale.ROOT, "[%s] RESULT %s: %.3f %.3f %.3f ms a frame (fastest tenth, fastest quarter, middle), %+.3f %+.3f %+.3f, %d frames", TAG,
                    many == 0 ? "none" : RADAR ? new String[]{"", "radar", "names", "radar and names"}[many] : many < 0 ? new String[]{"", "one smoke", "three smokes", "inside a smoke"}[-many] : many + " fires",
                    own[0], own[1], own[2], own[0] - none[0], own[1] - none[1], own[2] - none[2], times.size()));
        });
        return false;
    }

    /** What was laid into the texture of the match UI in each of the turns: nothing, once everything has been seen. */
    private static final java.util.Map<Integer, long[]> LAID = new java.util.TreeMap<>();
    private static long laidBefore;
    private static int begunBefore;

    private static void laid(int many) {
        Class<?> atlas = com.tacz.guns.csgo.client.hud.Atlas.class;
        Object shelf = TaczDevSelfCheck.secret(atlas, null, "shelf");
        if (shelf == null) return;
        long all = 0;
        for (Object row : (java.util.List<?>) TaczDevSelfCheck.secret(shelf.getClass(), shelf, "rows")) all += (int) TaczDevSelfCheck.secret(row.getClass(), row, "x");
        int begun = (int) TaczDevSelfCheck.secret(atlas, null, "generation");
        long[] sum = LAID.computeIfAbsent(many, key -> new long[2]);
        // The first round of the turns fills it.
        if (turn >= TURNS.length) {
            sum[0] += begun == begunBefore ? all - laidBefore : all;
            sum[1] += begun - begunBefore;
        }
        laidBefore = all;
        begunBefore = begun;
    }

    /** What the render thread is in, for each of the turns on its own. */
    private static final java.util.Map<Integer, java.util.Map<String, Integer>> SEEN = new java.util.TreeMap<>();
    private static volatile boolean watching;

    private static void watch() {
        Thread target = Thread.currentThread();
        watching = true;
        Thread.ofPlatform().daemon(true).start(() -> {
            while (watching) {
                int at = turn;
                boolean counts = at >= 0 && frame >= LEFT_OUT;
                StackTraceElement[] stack = target.getStackTrace();
                if (counts && at == turn) {
                    java.util.Map<String, Integer> methods = SEEN.computeIfAbsent(TURNS[at % TURNS.length], many -> new java.util.HashMap<>());
                    methods.merge("", 1, Integer::sum);
                    java.util.Set<String> here = new java.util.HashSet<>();
                    for (StackTraceElement element : stack) here.add(element.getClassName() + "." + element.getMethodName());
                    if (stack.length > 0) here.add("LEAF " + stack[0].getClassName() + "." + stack[0].getMethodName());
                    here.forEach(method -> methods.merge(method, 1, Integer::sum));
                }
                java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
            }
        });
    }

    private static double[] at(java.util.List<Double> times, double[] parts) {
        java.util.Collections.sort(times);
        return java.util.Arrays.stream(parts).map(part -> times.get((int) (part * (times.size() - 1)))).toArray();
    }

    private static final java.util.Map<Integer, int[]> CLOUDS = new java.util.HashMap<>();

    private static void show(int many) {
        if (RADAR) {
            shown(many);
            return;
        }
        com.tacz.guns.client.bridge.FireVisualStore.most = Math.max(0, many);
        com.tacz.guns.client.bridge.SmokeVisualStore.clear();
        if (many >= 0) return;
        Minecraft client = Minecraft.getInstance();
        for (int i = 0; i < (many == -2 ? 3 : 1); i++) {
            var at = client.player.position().add(net.minecraft.world.phys.Vec3.directionFromRotation(0.0f, client.player.getYRot() + (i == 0 ? 0.0f : i == 1 ? 25.0f : -25.0f)).scale(many == -3 ? 0.0 : 7.0));
            TaczDevSmokeShots.show(client.level, new java.util.UUID(3L, i), i, at, 60, 4_000, -1, CLOUDS.computeIfAbsent(4 * -many + i, key -> TaczDevSmokeShots.flood(client.level, at)));
        }
    }

    private static void burn(Minecraft client) {
        var at = client.player.position().add(net.minecraft.world.phys.Vec3.directionFromRotation(0.0f, client.player.getYRot()).scale(7.0));
        java.util.Random random = new java.util.Random(5L);
        for (int i = 0; i < 10; i++) {
            java.util.UUID id = new java.util.UUID(1L, i * 31L);
            com.tacz.guns.client.bridge.FireVisualStore.start(id, client.level.dimension(), 300.0f, false);
            double x = at.x + (i == 0 ? 0 : random.nextGaussian() * 4.0);
            double z = at.z + (i == 0 ? 0 : random.nextGaussian() * 4.0);
            for (int k = 0; k < com.tacz.guns.client.bridge.FireVisualStore.MAX_FLAMES; k++) {
                double way = k * 2.4;
                double far = 0.75 * Math.sqrt(k);
                com.tacz.guns.client.bridge.FireVisualStore.flame(id, k, (float) (x + Math.cos(way) * far), (float) at.y, (float) (z + Math.sin(way) * far));
            }
        }
    }

    /** Every tick, as from a server: somebody walks, so nothing stands still. */
    private static void radar(Minecraft client) {
        if (turn < 0 && client.player.tickCount % 20 == 0) {
            TaczDevUiShots.play(client, 5, false, false);
            TaczDevRadar.map(client);
            TaczDevRadar.bodies(client);
        }
        TaczDevUiShots.score(client);
        TaczDevRadar.people(client, 10, false, false, (now & 2) != 0);
    }

    private static int now;

    private static void shown(int shown) {
        now = shown;
        TaczDevRadar.settings((shown & 1) != 0 ? com.tacz.guns.config.client.RenderConfig.Cs2Radar.CS2 : com.tacz.guns.config.client.RenderConfig.Cs2Radar.NONE, false, 1.0);
        TaczDevRadar.people(Minecraft.getInstance(), 10, false, false, (shown & 2) != 0);
    }

    private static void advance(Stage next, long now) {
        stage = next;
        stageSince = now;
    }

    private static final java.util.Map<String, int[]> LEAF = new java.util.HashMap<>();
    private static final java.util.Map<String, int[]> INCLUSIVE = new java.util.HashMap<>();
    private static volatile boolean sampling;
    private static int sampleCount;

    private static final boolean PROFILE = Boolean.getBoolean("tacz.dev.perf.profile");

    private static void startProfiler() {
        if (!PROFILE) {
            return;
        }
        LEAF.clear();
        INCLUSIVE.clear();
        sampleCount = 0;
        sampling = true;
        Thread target = Thread.currentThread();
        Thread sampler = new Thread(() -> {
            java.util.Set<String> seen = new java.util.HashSet<>();
            while (sampling) {
                StackTraceElement[] stack = target.getStackTrace();
                if (stack.length > 0) {
                    sampleCount++;
                    String leaf = stack[0].getClassName() + "." + stack[0].getMethodName();
                    LEAF.computeIfAbsent(leaf, k -> new int[1])[0]++;
                    seen.clear();
                    for (StackTraceElement element : stack) {
                        String key = element.getClassName() + "." + element.getMethodName();
                        if (seen.add(key)) {
                            INCLUSIVE.computeIfAbsent(key, k -> new int[1])[0]++;
                        }
                    }
                }
                try {
                    Thread.sleep(3);
                } catch (InterruptedException ignored) {
                    return;
                }
            }
        }, "tacz-dev-profiler");
        sampler.setDaemon(true);
        sampler.start();
    }

    private static void stopProfilerAndPrint(String phase) {
        if (!PROFILE) {
            return;
        }
        sampling = false;
        try {
            Thread.sleep(20);
        } catch (InterruptedException ignored) {
        }
        int total = Math.max(1, sampleCount);
        StringBuilder sb = new StringBuilder("profile ").append(phase).append(" (").append(total).append(" samples)\n  -- leaf (self):\n");
        LEAF.entrySet().stream().sorted((a, b) -> b.getValue()[0] - a.getValue()[0]).limit(14).forEach(e ->
                sb.append(String.format("     %5.1f%%  %s%n", e.getValue()[0] * 100.0 / total, e.getKey())));
        sb.append("  -- inclusive:\n");
        INCLUSIVE.entrySet().stream().sorted((a, b) -> b.getValue()[0] - a.getValue()[0]).skip(0).limit(60).forEach(e -> {
            String name = e.getKey();
            if (name.startsWith("java.") || name.startsWith("jdk.") || name.startsWith("sun.")) {
                return;
            }
            sb.append(String.format("     %5.1f%%  %s%n", e.getValue()[0] * 100.0 / total, name));
        });
        GunMod.LOGGER.info("[PERF-RUN] {}", sb);
    }

    private static void startSample(long now) {
        startProfiler();
        sampleStartWall = System.nanoTime();
        sampleStartCpu = threadCpuNanos();
        sampleStartAlloc = threadAllocBytes();
        sampleStartGc = gcMillis();
        fpsSum = 0;
        fpsCount = 0;
        fpsMin = Integer.MAX_VALUE;
        fpsMax = 0;
        tickCounter = 0;
    }

    private static void collect(Minecraft client) {
        tickCounter++;
        if (tickCounter % 20 == 0) {
            int fps = client.getFps();
            fpsSum += fps;
            fpsCount++;
            fpsMin = Math.min(fpsMin, fps);
            fpsMax = Math.max(fpsMax, fps);
        }
    }

    private static void report(String phase, long now) {
        stopProfilerAndPrint(phase);
        double wallSec = (System.nanoTime() - sampleStartWall) / 1e9;
        double cpuSec = (threadCpuNanos() - sampleStartCpu) / 1e9;
        double allocMb = (threadAllocBytes() - sampleStartAlloc) / 1048576.0;
        double gcSec = (gcMillis() - sampleStartGc) / 1000.0;
        log(String.format("[%s] phase=%-20s avgFps=%.1f minFps=%d maxFps=%d samples=%d | renderThread: cpu=%.0f%% alloc=%.1f MB/s | gc=%.2f%% of wall",
                TAG, phase, fpsCount == 0 ? 0.0 : (double) fpsSum / fpsCount, fpsMin == Integer.MAX_VALUE ? 0 : fpsMin, fpsMax, fpsCount,
                cpuSec / wallSec * 100.0, allocMb / wallSec, gcSec / wallSec * 100.0));
    }

    private static void giveGun(Minecraft client) {
        if (client.player == null) {
            return;
        }
        ItemStack gun = new ItemStack(ModItems.MODERN_KINETIC_GUN);
        CompoundTag tag = ItemNbt.getOrCreateTag(gun);
        tag.putString(GunItemDataAccessor.GUN_ID_TAG, "tacz:ak47");
        tag.putString(GunItemDataAccessor.GUN_DISPLAY_ID_TAG, "tacz:ak47");
        tag.putString(GunItemDataAccessor.GUN_FIRE_MODE_TAG, "AUTO");
        tag.putInt(GunItemDataAccessor.GUN_CURRENT_AMMO_COUNT_TAG, 30);
        tag.putBoolean(GunItemDataAccessor.GUN_HAS_BULLET_IN_BARREL, true);
        ItemStack scope = AttachmentItemBuilder.create().setId(Identifier.parse("tacz:scope_elcan_4x")).build();
        tag.put(GunItemDataAccessor.GUN_ATTACHMENT_BASE + AttachmentType.SCOPE.name(), ItemNbt.save(scope));
        ItemStack stock = AttachmentItemBuilder.create().setId(Identifier.parse("tacz:stock_ak12")).build();
        tag.put(GunItemDataAccessor.GUN_ATTACHMENT_BASE + AttachmentType.STOCK.name(), ItemNbt.save(stock));
        Inventory inventory = client.player.getInventory();
        inventory.setItem(inventory.getSelectedSlot(), gun);
        log("gun placed in selected slot " + inventory.getSelectedSlot());
    }

    private static void fillInventory(Minecraft client) {
        if (client.player == null) {
            return;
        }
        Inventory inventory = client.player.getInventory();
        for (int i = 0; i < 36; i++) {
            if (i == inventory.getSelectedSlot()) {
                continue;
            }
            ItemStack stack = new ItemStack(Items.PAPER);
            CompoundTag tag = new CompoundTag();
            tag.putString("YGId", "item_" + i);
            tag.putInt("Uses", i);
            tag.putString("Owner", "player");
            tag.putLong("Created", 123456789L + i);
            tag.putString("Lore", "some server side data that is a bit longer");
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            inventory.setItem(i, stack);
        }
        log("inventory filled with custom_data items");
    }

    private static long threadCpuNanos() {
        return ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
    }

    private static long threadAllocBytes() {
        java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (bean instanceof com.sun.management.ThreadMXBean sun) {
            return sun.getThreadAllocatedBytes(Thread.currentThread().threadId());
        }
        return 0L;
    }

    private static long gcMillis() {
        long total = 0L;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            long time = bean.getCollectionTime();
            if (time > 0) {
                total += time;
            }
        }
        return total;
    }

    private static void log(String message) {
        GunMod.LOGGER.info("[PERF-RUN] {}", message);
    }
}
