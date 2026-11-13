package cn.sh1rocu.tacz.client;

import com.google.gson.GsonBuilder;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.client.resource.ClientAssetsManager;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientAmmoIndex;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.client.resource.pojo.display.throwable.ThrowableDisplay;
import com.tacz.guns.compat.lrtactical.C4Variants;
import com.tacz.guns.init.ModItems;
import com.tacz.guns.resource.CommonAssetsManager;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 开发用枪包逐项体检（{@code ./gradlew runClient -PtaczPackAudit}，即 {@code -Dtacz.dev.packaudit=true}）。
 *
 * <p>进世界后把客户端实际加载到的每一把枪、近战、配件、弹药、投掷物挨个过一遍：</p>
 * <ol>
 *   <li>渲染层：真的拿在手里，第一人称几 tick、第三人称几 tick，期间任何 WARN/ERROR 日志都记到这件物品头上；</li>
 *   <li>数据层（拿过之后查，模型是懒加载的）：display 能不能建出来、模型有没有、
 *       模型贴图 / 图标贴图 / HUD 贴图在不在、动画状态机有没有。</li>
 * </ol>
 * 结果写到运行目录下的 {@code tacz-pack-audit.json}，日志里有 {@code [PACK-AUDIT]} 汇总。
 * 静态的引用完整性（文件在不在）另有脚本查；这里查的是「游戏真的加载并画出来」这一半。
 */
final class TaczDevPackAudit {
    static final boolean ENABLED = Boolean.getBoolean("tacz.dev.packaudit");
    /** 每件物品拿在手里的 tick 数：前一半第一人称，后一半第三人称。 */
    private static final int HOLD_TICKS = 6;
    /** 懒加载的模型最多再等这么多 tick。 */
    private static final int MODEL_WAIT_TICKS = 60;

    private record Entry(String kind, Identifier id, ItemStack stack) {
    }

    private static List<Entry> entries;
    private static final Map<String, Set<String>> PROBLEMS = new LinkedHashMap<>();
    private static final Map<String, Integer> COUNTS = new TreeMap<>();
    private static int index = -1;
    private static int ticksOnCurrent;
    private static volatile String currentKey;
    private static CameraType originalCamera;

    private TaczDevPackAudit() {
    }

    /** @return true when the audit has finished and the report is written. */
    static boolean tick(Minecraft client) {
        if (entries == null) {
            entries = collect();
            installLogCapture();
            for (Entry entry : entries) {
                COUNTS.merge(entry.kind(), 1, Integer::sum);
            }
            originalCamera = client.options.getCameraType();
            log("auditing " + entries.size() + " items " + COUNTS);
            next(client);
            return false;
        }
        ticksOnCurrent++;
        if (ticksOnCurrent == HOLD_TICKS / 2) {
            client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        }
        if (ticksOnCurrent >= HOLD_TICKS) {
            client.options.setCameraType(CameraType.FIRST_PERSON);
            Entry held = entries.get(index);
            // 模型是懒加载的（第一次渲染时才异步建）：没好就多等一会儿，等不到才算失败。
            if (!modelReady(held) && ticksOnCurrent < HOLD_TICKS + MODEL_WAIT_TICKS) {
                return false;
            }
            try {
                dataChecks(client, held);
            } catch (Throwable error) {
                problem(key(held), "data-check threw " + error);
            }
            if (index + 1 >= entries.size()) {
                currentKey = null;
                client.options.setCameraType(originalCamera);
                writeReport();
                return true;
            }
            next(client);
        }
        return false;
    }

    private static boolean modelReady(Entry entry) {
        if (!"gun".equals(entry.kind()) && !"melee".equals(entry.kind())) {
            return true;
        }
        GunDisplayInstance display = TimelessAPI.getGunDisplay(entry.stack()).orElse(null);
        return display != null && display.getGunModel() != null && display.getAnimationStateMachine() != null;
    }

    private static void next(Minecraft client) {
        index++;
        ticksOnCurrent = 0;
        Entry entry = entries.get(index);
        currentKey = key(entry);
        if (index % 50 == 0) {
            log("item " + index + "/" + entries.size() + " " + currentKey);
        }
        var inventory = client.player.getInventory();
        inventory.setItem(inventory.getSelectedSlot(), entry.stack().copy());
    }

    private static List<Entry> collect() {
        List<Entry> list = new ArrayList<>();
        TimelessAPI.getAllClientGunIndex().stream().map(Map.Entry::getKey).sorted()
                .forEach(id -> list.add(new Entry("gun", id, GunItemBuilder.create().setId(id).build())));
        CommonAssetsManager.get().getAllMelees().stream().map(Map.Entry::getKey).sorted()
                .forEach(id -> list.add(new Entry("melee", id, GunItemBuilder.create().setId(id).build())));
        TimelessAPI.getAllClientAttachmentIndex().stream().map(Map.Entry::getKey).sorted()
                .forEach(id -> list.add(new Entry("attachment", id, AttachmentItemBuilder.create().setId(id).build())));
        TimelessAPI.getAllClientAmmoIndex().stream().map(Map.Entry::getKey).sorted()
                .forEach(id -> list.add(new Entry("ammo", id, AmmoItemBuilder.create().setId(id).build())));
        CommonAssetsManager.get().getAllThrowables().stream().map(Map.Entry::getKey).sorted()
                .forEach(id -> list.add(new Entry("throwable", id, ModItems.LRTACTICAL_THROWABLE.createStack(id))));
        return list;
    }

    private static void dataChecks(Minecraft client, Entry entry) {
        String key = key(entry);
        switch (entry.kind()) {
            case "gun", "melee" -> {
                if (entry.stack().isEmpty()) {
                    problem(key, "item builder returned an empty stack");
                    return;
                }
                GunDisplayInstance display = TimelessAPI.getGunDisplay(entry.stack()).orElse(null);
                if (display == null) {
                    problem(key, "no display instance (item renders as a missing-texture square)");
                    return;
                }
                if (display.getGunModel() == null) {
                    problem(key, "model failed to load: " + display.getModelResource());
                }
                texture(client, key, "model texture", display.getModelTexture(), true);
                texture(client, key, "slot icon", display.getSlotTexture(), true);
                if ("gun".equals(entry.kind())) {
                    texture(client, key, "HUD icon", display.getHUDTexture(), false);
                }
                if (display.getAnimationStateMachine() == null) {
                    problem(key, "no animation state machine (no draw/reload/shoot animation)");
                }
            }
            case "attachment" -> {
                ClientAttachmentIndex attachment = TimelessAPI.getClientAttachmentIndex(entry.id()).orElse(null);
                if (attachment == null) {
                    problem(key, "no client index");
                    return;
                }
                boolean hasModel = attachment.getAttachmentModel() != null;
                if (hasModel) {
                    texture(client, key, "model texture", attachment.getModelTexture(), true);
                }
                texture(client, key, "slot icon", attachment.getSlotTexture(), true);
                var lod = attachment.getLodModel();
                if (lod != null) {
                    texture(client, key, "lod texture", lod.getRight(), true);
                }
            }
            case "ammo" -> {
                ClientAmmoIndex ammo = TimelessAPI.getClientAmmoIndex(entry.id()).orElse(null);
                if (ammo == null) {
                    problem(key, "no client index");
                    return;
                }
                if (ammo.getAmmoModel() != null) {
                    texture(client, key, "model texture", ammo.getModelTextureLocation(), true);
                }
                texture(client, key, "slot icon", ammo.getSlotTextureLocation(), true);
                if (ammo.getShellModel() != null) {
                    texture(client, key, "shell texture", ammo.getShellTextureLocation(), true);
                }
                if (ammo.getAmmoEntityModel() != null) {
                    texture(client, key, "ammo entity texture", ammo.getAmmoEntityTextureLocation(), true);
                }
            }
            case "throwable" -> {
                ThrowableDisplay display = ClientAssetsManager.INSTANCE.getThrowableDisplay(C4Variants.displayId(entry.id()));
                if (display == null) {
                    problem(key, "no display (item renders as a missing-texture square)");
                    return;
                }
                if (display.getModel() == null || ClientAssetsManager.INSTANCE.getBedrockModelPOJO(display.getModel()) == null) {
                    problem(key, "model failed to load: " + display.getModel());
                }
                texture(client, key, "model texture", display.getTexture(), true);
                texture(client, key, "slot icon", display.getSlotTexture(), true);
            }
            default -> {
            }
        }
    }

    private static void texture(Minecraft client, String key, String what, Identifier id, boolean required) {
        if (id == null) {
            if (required) {
                problem(key, what + " not set");
            }
            return;
        }
        if (client.getResourceManager().getResource(id).isEmpty()) {
            problem(key, what + " missing: " + id);
        }
    }

    private static String key(Entry entry) {
        return entry.kind() + " " + entry.id();
    }

    private static void problem(String key, String message) {
        synchronized (PROBLEMS) {
            PROBLEMS.computeIfAbsent(key, ignored -> new LinkedHashSet<>()).add(message);
        }
    }

    /** 任何 WARN 及以上的日志，只要发生在某件物品拿在手里的那几 tick 内，就记到它头上。 */
    private static void installLogCapture() {
        AbstractAppender appender = new AbstractAppender("TaczPackAudit", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                String key = currentKey;
                if (key == null || !event.getLevel().isMoreSpecificThan(Level.WARN)) {
                    return;
                }
                String message = event.getMessage() == null ? "" : event.getMessage().getFormattedMessage();
                if (message.startsWith("[PACK-AUDIT]")) {
                    return;
                }
                if (message.length() > 220) {
                    message = message.substring(0, 220) + "…";
                }
                Throwable thrown = event.getThrown();
                problem(key, "log " + event.getLevel() + ": " + message
                        + (thrown == null ? "" : " <" + thrown.getClass().getSimpleName() + ": " + thrown.getMessage() + ">"));
            }
        };
        appender.start();
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        context.getConfiguration().getRootLogger().addAppender(appender, Level.WARN, null);
        context.updateLoggers();
    }

    private static void writeReport() {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("counts", COUNTS);
        report.put("total", entries.size());
        Map<String, List<String>> problems = new LinkedHashMap<>();
        synchronized (PROBLEMS) {
            PROBLEMS.forEach((key, set) -> problems.put(key, new ArrayList<>(set)));
        }
        report.put("problems", problems);
        Path file = Path.of("tacz-pack-audit.json").toAbsolutePath();
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(report, writer);
        } catch (Exception error) {
            GunMod.LOGGER.error("[PACK-AUDIT] cannot write report", error);
        }
        log("RESULT items=" + entries.size() + " " + COUNTS + " withProblems=" + problems.size() + " report=" + file);
    }

    private static void log(String message) {
        GunMod.LOGGER.info("[PACK-AUDIT] {}", message);
    }
}
