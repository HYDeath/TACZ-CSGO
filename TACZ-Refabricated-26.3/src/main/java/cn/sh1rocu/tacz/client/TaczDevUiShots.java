package cn.sh1rocu.tacz.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoKillFeed;
import com.tacz.guns.csgo.client.CsgoMatchDetails;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoResultPanel;
import com.tacz.guns.csgo.client.CsgoToastOverlay;
import com.tacz.guns.init.ModItems;
import com.tacz.guns.network.message.ServerMessageCsgoKill.Person;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 开发用：把对局界面在各种窗口大小和 GUI 缩放下各拍一张，存到 {@code run/ui/}（{@code -PtaczShots=ui}）。
 *
 * <p>窗口本身不动：每 tick 把帧缓冲大小和 GUI 缩放改成要拍的值，画面就按那个大小画。数据是假的。
 */
final class TaczDevUiShots {
    record Size(int width, int height, int gui) {}

    static final boolean ENABLED = "ui".equals(System.getProperty("tacz.dev.shots"));

    private static final int[][] WINDOWS = {{854, 480, 1, 2}, {1280, 720, 1, 3}, {1920, 1080, 2, 4}, {2560, 1440, 2, 6}, {3440, 1440, 2, 6},
            {640, 480, 2, 2}, {1440, 1080, 1, 4}, {3840, 2160, 4, 4}};
    static final String[] NAMES = {"TaczSelfCheck", "Li_Lei_2008", "a_very_long_name", "Steve", "xX_Sniper_Xx",
            "Alex", "HanMeimei", "sixteen_letters_", "bob", "MaoMao233", "WWWWWWWWWWWWWWWW", "Notch", "jeb_", "Dinnerbone", "Grumm", "Herobrine",
            "C418", "Marc_IRL", "slicedlime", "kingbdogz"};

    record Shot(String name, Size size, java.util.function.Consumer<Minecraft> scene, int hold, String press) {}

    private static List<Shot> shots;
    private static int index;
    private static int ticks;
    private static long since;
    private static boolean pressed;
    private static Size forced;

    private TaczDevUiShots() {}

    /** @return true when everything is on disk */
    static boolean tick(Minecraft client) {
        if (System.getProperty("tacz.dev.shots.only", "").startsWith("knives")) return TaczDevKnifeShots.tick(client);
        if (System.getProperty("tacz.dev.shots.only", "").equals("atlas")) return TaczDevAtlasCheck.tick(client);
        if (shots == null) {
            shots = shots();
            // 名字当中写了窗口大小（1920x1080）就只拍那几种
            List<String> sizes = java.util.Arrays.stream(System.getProperty("tacz.dev.shots.only", "").split(",")).filter(word -> word.matches("\\d+x\\d+")).toList();
            if (!sizes.isEmpty()) shots.removeIf(shot -> !sizes.contains(shot.size().width() + "x" + shot.size().height()));
            equip(client.player);
        }
        if (index >= shots.size()) return true;
        Shot shot = shots.get(index);
        force(client, shot.size());
        if (ticks == 0) {
            shot.scene().accept(client);
            since = System.currentTimeMillis();
        }
        keep(client);
        // 要画过一帧才有按钮；按下去以后再重新等满时间。
        if (!shot.press().isEmpty() && !pressed && ticks > 0) {
            if (!TaczDevUiScreens.press(client, shot.press())) {
                if (System.currentTimeMillis() - since > 10_000L) throw new IllegalStateException("no button " + shot.press());
                ticks = 1;
                return false;
            }
            pressed = true;
            ticks = 1;
            since = System.currentTimeMillis();
        }
        // 大窗口下一帧可能抵十个 tick：按时间等，保证改完大小后真的画过。
        if (++ticks < shot.hold() || System.currentTimeMillis() - since < 700L) return false;
        save(client, shot.name() + "_" + shot.size().width() + "x" + shot.size().height() + "_g" + shot.size().gui());
        index++;
        ticks = 0;
        pressed = false;
        return false;
    }

    private static List<Shot> shots() {
        List<Shot> all = new ArrayList<>();
        String only = System.getProperty("tacz.dev.shots.only", "");
        scene(all, only, "play", client -> play(client, 5, true, false), 14);
        scene(all, only, "full", client -> play(client, 10, true, true), 14);
        scene(all, only, "tab", client -> { play(client, 5, true, false); list(client); }, 14);
        scene(all, only, "tabcalm", client -> { play(client, 5, false, false); list(client); }, 14);
        scene(all, only, "roundct", client -> { play(client, 5, true, true); ended(client); CsgoResultPanel.round(1, 2, person(client, 6), 3, 0, ""); }, 14);
        scene(all, only, "roundt", client -> { play(client, 5, true, false); ended(client); CsgoResultPanel.round(0, 0, person(client, 0), 0, 3, "cs2_wt:ak47"); }, 14);
        scene(all, only, "damage", client -> { play(client, 5, true, false); ended(client); CsgoResultPanel.round(0, 1, person(client, 2), 0, 3, "cs2_wt:ak47"); damage(client); }, 14);
        scene(all, only, "damageten", client -> { play(client, 10, true, false); ended(client); CsgoResultPanel.round(0, 1, person(client, 2), 0, 3, "cs2_wt:ak47"); damage(client); }, 14);
        scene(all, only, "damagect", client -> { play(client, 5, true, false); swapped = true; ended(client); CsgoResultPanel.round(0, 1, person(client, 2), 0, 3, "cs2_wt:ak47"); damage(client); }, 14);
        scene(all, only, "roundtime", client -> { play(client, 5, false, false); ended(client); CsgoResultPanel.round(1, 3, null, 0, 0, ""); }, 14);
        scene(all, only, "roundwatch", client -> {
            play(client, 5, true, false);
            CsgoMatchHudState.apply(true, false, "ENDED", 21, 9, 11, 13, 0, false, List.of(), List.of());
            CsgoResultPanel.round(0, 1, person(client, 1), 1, 87, "");
        }, 14);
        scene(all, only, "won", client -> { play(client, 5, true, false); over(client, 0, 0, 13, 9, 5, 560, 1_000); }, 14);
        scene(all, only, "lost", client -> { play(client, 5, false, false); over(client, 1, 0, 9, 13, 5, 0, 0); }, 14);
        scene(all, only, "draw", client -> { play(client, 5, false, false); over(client, 2, 0, 12, 12, 5, 0, 0); }, 14);
        scene(all, only, "duel", client -> { play(client, 1, false, false); over(client, 0, 0, 13, 2, 1, 120, 0); }, 14);
        scene(all, only, "two", client -> { play(client, 2, false, false); over(client, 1, 0, 11, 13, 2, 80, -500); }, 14);
        scene(all, only, "three", client -> { play(client, 3, true, false); over(client, 0, 0, 13, 9, 3, 90, 0); }, 14);
        scene(all, only, "watched", client -> { play(client, 5, false, false); over(client, 1, 2, 9, 13, 5, 0, 0); }, 14);
        scene(all, only, "gain", client -> { play(client, 5, false, false); CsgoBuyClientState.setBalance(5_050); }, 6);
        scene(all, only, "calm", client -> play(client, 5, false, false), 14);
        scene(all, only, "owncross", client -> { play(client, 5, false, false); TaczDevUiScreens.crosshair("ZX-3-0.5-1-0.5-32FF32-100-010"); }, 14);
        // 随散布张开的准星：打了四发，跑着
        scene(all, only, "crossfire", client -> { play(client, 5, false, false); missing(24.0); }, 14);
        scene(all, only, "crossrun", client -> { play(client, 5, false, false); missing(175.0); }, 14);
        scene(all, only, "scopemiss", client -> { play(client, 5, false, false); pistol(client, "cs2_wt:awp"); client.player.getInventory().setSelectedSlot(1); missing(60.0); }, 90);
        scene(all, only, "scopestill", client -> { play(client, 5, false, false); pistol(client, "cs2_wt:awp"); client.player.getInventory().setSelectedSlot(1); }, 90);
        scene(all, only, "typing", client -> {
            pistol(client, "cs2_wt:deagle");
            play(client, 5, true, false);
            TaczClientAccess.setScreen(client, new net.minecraft.client.gui.screens.ChatScreen("他们两个人在 B 点，", false));
        }, 14);
        scene(all, only, "small", client -> { play(client, 5, true, false); RenderConfig.CS2_HUD_SIZE.set(0.5); }, 14);
        scene(all, only, "big", client -> { play(client, 5, true, false); RenderConfig.CS2_HUD_SIZE.set(1.5); }, 14);
        scene(all, only, "first", client -> { play(client, 5, false, false); state("FREEZE", 1, 0, 0, 13, 14, false); }, 14);
        scene(all, only, "buy", client -> { play(client, 5, false, false); state("LIVE", 5, 1, 3, 13, 103, false); }, 14);
        scene(all, only, "last", client -> { play(client, 5, false, true); state("LIVE", 24, 12, 11, 13, 40, false); }, 14);
        scene(all, only, "overtime", client -> { play(client, 5, false, false); state("LIVE", 29, 15, 13, 16, 95, false); }, 14);
        scene(all, only, "deathmatch", client -> { play(client, 8, false, false); state("LIVE", 1, 37, 41, 75, 312, true); }, 14);
        scene(all, only, "warmup", client -> { play(client, 5, false, false); warmup(12, true); }, 14);
        scene(all, only, "warmupend", client -> { play(client, 5, false, false); warmup(3, false); }, 14);
        scene(all, only, "timeout", client -> { play(client, 5, false, false); state("FREEZE", 8, 3, 4, 13, 38, false); calls(com.tacz.guns.csgo.client.CsgoCalls.Break.TIMEOUT, 1, 24, false, null); }, 14);
        scene(all, only, "vote", client -> { play(client, 5, true, false); state("LIVE", 8, 3, 4, 13, 74, false); vote(com.tacz.guns.csgo.client.CsgoCalls.Issue.TIMEOUT, 0); }, 14);
        scene(all, only, "votesurrender", client -> { play(client, 5, false, false); state("LIVE", 8, 3, 4, 13, 74, false); vote(com.tacz.guns.csgo.client.CsgoCalls.Issue.SURRENDER, 0); }, 14);
        scene(all, only, "votekick", client -> { play(client, 5, true, false); state("LIVE", 8, 3, 4, 13, 74, false); vote(com.tacz.guns.csgo.client.CsgoCalls.Issue.KICK, 0); }, 14);
        scene(all, only, "voted", client -> { play(client, 5, false, false); state("LIVE", 8, 3, 4, 13, 74, false); vote(com.tacz.guns.csgo.client.CsgoCalls.Issue.TIMEOUT, 1); }, 14);
        scene(all, only, "halftime", client -> { play(client, 5, true, false); state("ENDED", 12, 7, 5, 13, 12, false); calls(com.tacz.guns.csgo.client.CsgoCalls.Break.HALF_TIME, 2, 12, false, null); }, 14);
        scene(all, only, "beforeovertime", client -> { play(client, 5, false, false); state("ENDED", 24, 12, 12, 16, 9, false); calls(com.tacz.guns.csgo.client.CsgoCalls.Break.OVERTIME, 2, 9, false, null); }, 14);
        scene(all, only, "others", client -> { play(client, 5, false, false); others(client); }, 14);
        // 准星只有一个：手雷、C4、刀都要看
        scene(all, only, "holdhe", client -> { play(client, 5, false, false); client.player.getInventory().setSelectedSlot(3); }, 40);
        scene(all, only, "holdc4", client -> { play(client, 5, false, false); client.player.getInventory().setSelectedSlot(6); }, 40);
        scene(all, only, "holdknife", client -> { play(client, 5, false, false); client.player.getInventory().setSelectedSlot(2); }, 40);
        scene(all, only, "zeusbar", client -> { play(client, 5, false, false); zeus(client); }, 40);
        scene(all, only, "lowered", client -> { play(client, 5, false, false); lowered = true; }, 40);
        // 被打的方向、C4 横幅和灯、包点里的 C4 图标、手雷的刻度线
        scene(all, only, "hurtfrom", client -> play(client, 5, false, false), 14);
        scene(all, only, "c4planted", client -> { play(client, 5, false, false); client.player.setXRot(35.0f); bomb(client, 2.2, 800); }, 14);
        scene(all, only, "c4far", client -> { play(client, 5, false, false); client.player.setXRot(0.0f); bomb(client, 25.0, 800); }, 14);
        scene(all, only, "c4site", client -> {
            TaczDevRadar.onSite = true;
            radar(client, 5, false, RenderConfig.Cs2Radar.CS2, false, 1.0);
            TaczDevRadar.onSite = false;
        }, 30);
        scene(all, only, "nadesight", client -> { play(client, 5, false, false); client.player.getInventory().setSelectedSlot(4); client.options.keyAttack.setDown(true); }, 90);
        marker(all, only);
        radar(all, only);
        maps(all, only);
        smokes(all, only);
        TaczDevSmokeShots.add(all, only);
        TaczDevFireShots.add(all, only);
        TaczDevUiScreens.add(all, only);
        // 最后拍：旁观模式不再换回来
        scene(all, only, "watch", client -> { play(client, 5, false, false); watch(client, true); }, 14);
        scene(all, only, "watchbusy", client -> { play(client, 5, true, true); watch(client, true); }, 14);
        scene(all, only, "killed", client -> {
            play(client, 5, true, false);
            watch(client, true);
            CsgoKillFeed.add(person(client, 0), person(client, 8), null, "cs2_wt:awp", "AWP", 1);
        }, 14);
        scene(all, only, "killedblows", client -> {
            play(client, 5, true, false);
            watch(client, true);
            CsgoKillFeed.add(person(client, 0), person(client, 8), null, "cs2_wt:awp", "AWP", 1);
            com.tacz.guns.csgo.client.CsgoWatchHud.blows(new com.tacz.guns.csgo.client.CsgoDamageReport.Entry(id(client, 8), 73, 3, 100, 1));
        }, 14);
        scene(all, only, "killedown", client -> { play(client, 5, false, false); watch(client, true); CsgoKillFeed.add(person(client, 0), null, null, "lrtactical:m67", "高爆手雷", 0); }, 14);
        scene(all, only, "killedfall", client -> { play(client, 5, false, false); watch(client, true); CsgoKillFeed.add(person(client, 0), null, null, "", "坠落", 0); }, 14);
        scene(all, only, "bombed", client -> { play(client, 5, false, true); watch(client, false); CsgoKillFeed.add(person(client, 0), null, null, "c4", "C4", 0); }, 14);
        scene(all, only, "free", client -> { play(client, 5, false, false); watch(client, false); }, 14);
        scene(all, only, "drops", client -> { play(client, 5, false, false); drops(client); }, 40);
        return all;
    }

    /** 地上的枪、手雷、钳子和 C4：平地、台阶、墙边各几样，只在客户端。 */
    private static void drops(Minecraft client) {
        LocalPlayer player = client.player;
        player.setYRot(0.0f);
        player.setXRot(28.0f);
        var level = client.level;
        var feet = player.blockPosition();
        for (int x = -4; x <= 4; x++) for (int z = 1; z <= 7; z++) {
            level.setBlock(feet.offset(x, -1, z), net.minecraft.world.level.block.Blocks.SMOOTH_STONE.defaultBlockState(), 0);
            for (int y = 0; y < 4; y++) level.setBlock(feet.offset(x, y, z), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 0);
            if (z >= 5) level.setBlock(feet.offset(x, z - 5, z), net.minecraft.world.level.block.Blocks.STONE_STAIRS.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.StairBlock.FACING, net.minecraft.core.Direction.SOUTH), 0);
            if (x == 4 && z < 5) level.setBlock(feet.offset(x, 0, z), net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState(), 0);
        }
        ItemStack ak = TaczDevSelfCheck.bridgeGun("cs2_wt:ak47", Map.<AttachmentType, String>of());
        ItemStack awp = TaczDevSelfCheck.bridgeGun("cs2_wt:awp", Map.<AttachmentType, String>of());
        ItemStack[] things = {ak, awp, new ItemStack(net.minecraft.world.item.Items.SHEARS), nade("m67"), nade("smoke_grenade"), nade("flash_grenade"), nade("c4"), ak, awp, awp, ak, ak};
        double[][] places = {{1.4, 2.6}, {-1.2, 2.8}, {0.3, 2.2}, {0.2, 2.8}, {-0.2, 3.1}, {0.6, 3.2}, {-0.3, 2.4}, {1.5, 5.3}, {0.0, 5.8}, {-1.8, 6.2}, {-2.2, 5.1}, {3.35, 3.4}};
        for (int i = 0; i < things.length; i++) {
            if (level.getEntity(1_900_000 + i) != null) continue;
            var item = new net.minecraft.world.entity.item.ItemEntity(level, feet.getX() + 0.5 + places[i][0], player.getY() + 1.6, feet.getZ() + places[i][1], things[i], 0.0, 0.0, 0.0);
            item.setId(1_900_000 + i);
            level.addEntity(item);
        }
    }

    private static ItemStack nade(String id) {
        return com.tacz.guns.init.ModItems.LRTACTICAL_THROWABLE.createStack(net.minecraft.resources.Identifier.fromNamespaceAndPath("lrtactical", id));
    }

    /** On the ground ahead; in the last second its light does not go out. */
    private static void bomb(Minecraft client, double ahead, int ticks) {
        double yaw = Math.toRadians(client.player.getYRot());
        BridgeBombClient.update(new UUID(7L, 7L), "r21", BridgeBombClient.STATE_PLANTED, 0, client.player.getX() - ahead * Math.sin(yaw), client.player.getY(),
                client.player.getZ() + ahead * Math.cos(yaw), ticks, System.nanoTime());
    }

    /** C4 标记：真模型和图标应当在同一个地方；看不见的时候图标停在边上，箭头指过去。 */
    private static void pistol(Minecraft client, String gun) {
        client.player.getInventory().setItem(1, TaczDevSelfCheck.bridgeGun(gun, gun.endsWith(":awp") ? Map.of(AttachmentType.SCOPE, "cs2_wt:scope_awp") : Map.<AttachmentType, String>of()));
    }

    private static void marker(List<Shot> all, String only) {
        record Place(String name, double side, double up, double ahead, String how) {}
        for (Place place : new Place[] {new Place("front", 0, 0.6, 14, ""), new Place("near", 0.2, 0.2, 3, ""), new Place("left", 6, 1, 11, ""),
                new Place("sight", 0, 1.2, 30, ""), new Place("outleft", 20, 0, 2, ""), new Place("outright", -20, 0, 2, ""), new Place("above", 1, 25, 3, ""),
                new Place("below", 0, -12, 1, ""), new Place("behind", 2, 0, -18, ""), new Place("corner", -40, 24, 12, ""),
                new Place("planted", 4, 0, 11, "planted"), new Place("scoped", 0.6, 2.0, 40, "scoped"), new Place("third", 2, 0.6, 14, "third"),
                new Place("face", 2, 0.6, 14, "face"), new Place("ct", 0, 0.6, 14, "ct")}) {
            String name = "mark" + place.name();
            if (!only.isEmpty() && !List.of(only.split(",")).contains("mark") && !List.of(only.split(",")).contains(name)) continue;
            for (Size size : new Size[] {new Size(1920, 1080, 2), new Size(854, 480, 2)}) {
                all.add(new Shot(name, size, client -> {
                    play(client, 5, place.name().equals("corner"), false);
                    planted = place.how().equals("planted");
                    if (place.how().equals("ct")) state("LIVE", 21, 9, 11, 13, 74, false);
                    swapped = place.how().equals("ct");
                    pistol(client, place.how().equals("scoped") ? "cs2_wt:awp" : "cs2_wt:deagle");
                    if (place.how().equals("scoped")) {
                        client.player.getInventory().setSelectedSlot(1);
                    }
                    client.options.setCameraType(place.how().equals("third") ? net.minecraft.client.CameraType.THIRD_PERSON_BACK
                            : place.how().equals("face") ? net.minecraft.client.CameraType.THIRD_PERSON_FRONT : net.minecraft.client.CameraType.FIRST_PERSON);
                    double yaw = Math.toRadians(client.player.getYRot());
                    double ahead = place.ahead() * (place.how().equals("face") ? -1 : 1);
                    BridgeBombClient.update(new UUID(7L, 7L), "r21", planted ? BridgeBombClient.STATE_PLANTED : BridgeBombClient.STATE_DROPPED, 0,
                            client.player.getX() + place.side() * Math.cos(yaw) - ahead * Math.sin(yaw), client.player.getY() + place.up(),
                            client.player.getZ() + place.side() * Math.sin(yaw) + ahead * Math.cos(yaw), 800, System.nanoTime());
                }, place.how().equals("scoped") ? 90 : 30, ""));
            }
        }
    }

    /** 队友标记的地点和敌人：在画面里、贴着准星、在屏幕外。 */
    static void pings(Minecraft client) {
        double yaw = Math.toRadians(client.player.getYRot());
        double[][] places = {{-7.5, 1.0, 16}, {8.5, 1.2, 28}, {0.2, 1.6, 20}, {30, 1.0, -6}};
        for (int i = 0; i < places.length; i++) {
            double[] p = places[i];
            com.tacz.guns.csgo.client.CsgoPings.apply(person(client, i).id(), NAMES[i], i, i % 2 == 1, client.player.getX() + p[0] * -Math.cos(yaw) - p[2] * Math.sin(yaw),
                    client.player.getY() + p[1], client.player.getZ() - p[0] * Math.sin(yaw) + p[2] * Math.cos(yaw));
        }
    }

    /** 雷达和队友名字：编出来的地图，和效果图一样。 */
    private static void radar(List<Shot> all, String only) {
        var cs2 = RenderConfig.Cs2Radar.CS2;
        scene(all, only, "radar", client -> radar(client, 5, false, cs2, false, 1.0), 30);
        scene(all, only, "ping", client -> { radar(client, 5, false, cs2, false, 1.0); pings(client); }, 30);
        scene(all, only, "radio", client -> { radar(client, 5, false, cs2, false, 1.0); com.tacz.guns.csgo.client.CsgoRadio.show(200, 0); }, 30);
        scene(all, only, "radiofreeze", client -> { radar(client, 5, false, cs2, false, 1.0); state("FREEZE", 8, 3, 4, 13, 9, false); com.tacz.guns.csgo.client.CsgoRadio.show(0, 0); }, 30);
        scene(all, only, "radarbusy", client -> { radar(client, 5, false, cs2, false, 1.0); busy(client); }, 30);
        scene(all, only, "radardead", client -> { radar(client, 5, true, cs2, false, 1.0); planted = true; }, 20);
        scene(all, only, "radarfull", client -> radar(client, 10, false, cs2, false, 1.0), 30);
        scene(all, only, "radarright", client -> { radar(client, 5, false, cs2, true, 1.3); busy(client); }, 30);
        scene(all, only, "radarsmall", client -> radar(client, 5, false, cs2, false, 0.7), 30);
        scene(all, only, "radarcoords", client -> { radar(client, 5, false, cs2, false, 1.0); TaczDevRadar.coordinates(client, true); }, 30);
        scene(all, only, "radarnone", client -> radar(client, 5, false, RenderConfig.Cs2Radar.NONE, false, 1.0), 30);
        for (double zoom : new double[]{0.25, 0.7, 1.0}) scene(all, only, "radarzoom" + (int) (100 * zoom), client -> {
            radar(client, 5, false, cs2, false, 1.0);
            TaczDevRadar.large(client);
            TaczDevRadar.people(client, 5, false, false);
            RenderConfig.CS2_RADAR_ZOOM.set(zoom);
        }, 30);
        scene(all, only, "radarpage", client -> { RenderConfig.CS2_RADAR_ZOOM.set(0.7); TaczDevRadar.page(client, true); }, 30);
        scene(all, only, "radarpageno", client -> TaczDevRadar.page(client, false), 30);
        // 后面的场景不要雷达
        if (all.stream().anyMatch(shot -> shot.name().startsWith("radar"))) scene(all, "", "radaroff", client -> {
            TaczClientAccess.setScreen(client, null);
            RenderConfig.CS2_RADAR_ZOOM.set(0.7);
            play(client, 5, false, false);
            TaczDevRadar.noBodies(client);
            TaczDevRadar.settings(cs2, false, 1.0);
            TaczDevRadar.coordinates(client, false);
        }, 14);
    }

    /** The maps of other mods, with their jars in run/mods; in a world of one's own, so the rules of the server are made up here. */
    private static void maps(List<Shot> all, String only) {
        scene(all, only, "mapsbefore", client -> { hears(client, "outside"); waits(true); hears(client, "in a room"); waits(false); }, 60);
        scene(all, only, "mapsbeforeb", client -> letter(client, com.tacz.guns.csgo.client.CsgoBuyKey.BUY_KEY), 30);
        scene(all, only, "mapsmatch", client -> { TaczClientAccess.setScreen(client, null); radar(client, 5, false, RenderConfig.Cs2Radar.CS2, false, 1.0); rules(client, false, true); }, 40);
        scene(all, only, "mapskeys", client -> hears(client, "in a match"), 20);
        scene(all, only, "mapsmatchb", client -> letter(client, com.tacz.guns.csgo.client.CsgoBuyKey.BUY_KEY), 30);
        scene(all, only, "mapsmatchm", client -> { TaczClientAccess.setScreen(client, null); letter(client, com.tacz.guns.csgo.client.CsgoLobbyKey.OPEN_KEY); }, 30);
        scene(all, only, "mapsown", client -> { TaczClientAccess.setScreen(client, null); radar(client, 5, false, RenderConfig.Cs2Radar.OWN_MINIMAP, false, 1.0); rules(client, true, true); }, 40);
        scene(all, only, "mapsafter", client -> { com.tacz.guns.csgo.client.CsgoMatchHudState.clear(); rules(client, true, false); hears(client, "after the match"); }, 60);
        scene(all, only, "mapsafterm", client -> letter(client, com.tacz.guns.csgo.client.CsgoLobbyKey.OPEN_KEY), 30);
        scene(all, only, "mapsafterb", client -> { TaczClientAccess.setScreen(client, null); letter(client, com.tacz.guns.csgo.client.CsgoBuyKey.BUY_KEY); }, 30);
    }

    /** The same smoke from the same places every time, to compare two versions: outside, at the rim, inside, from above, and two of them. */
    private static void smokes(List<Shot> all, String only) {
        record Eye(String name, double away, double up, float pitch) {}
        for (Eye eye : new Eye[]{new Eye("far", 24, 1, 2), new Eye("mid", 9, 0, 0), new Eye("rim", 4.2, 0, 0), new Eye("edge", 3.4, 0, 0), new Eye("in", 2.0, 0, 0), new Eye("middle", 0.2, 0, 0),
                new Eye("above", 5, 6, 50), new Eye("two", 12, 1, 4)}) {
            scene(all, only, "smoke" + eye.name(), client -> {
                client.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                if (smokeAt == null) smokeAt = client.player.position();
                client.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                client.player.getAbilities().flying = true;
                client.player.snapTo(smokeAt.x, smokeAt.y + eye.up(), smokeAt.z - eye.away(), 0.0f, eye.pitch());
                com.tacz.guns.client.bridge.SmokeVisualStore.clear();
                com.tacz.guns.client.bridge.SmokeVisualStore.apply(1, 1, new UUID(41L, 17L), smokeAt.x, smokeAt.y + 1.5, smokeAt.z, 4.0, 60, 4_000);
                if (eye.name().equals("two")) com.tacz.guns.client.bridge.SmokeVisualStore.apply(1, 1, new UUID(5L, 99L), smokeAt.x + 3.0, smokeAt.y + 1.5, smokeAt.z + 5.0, 4.0, 60, 4_000);
            }, 20);
        }
    }

    private static net.minecraft.world.phys.Vec3 smokeAt;

    static void hideHud(Minecraft client) {
        if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
    }

    /** Whom a press of our keys reaches, B and M also with Shift, Ctrl and Alt held. All other mappings on them are of other mods or of the game. */
    private static void hears(Minecraft client, String where) {
        TaczClientAccess.setScreen(client, null);
        voxelMap("before the keys " + where);
        for (var ours : client.options.keyMappings) {
            boolean page = ours == com.tacz.guns.csgo.client.CsgoBuyKey.BUY_KEY || ours == com.tacz.guns.csgo.client.CsgoLobbyKey.OPEN_KEY;
            if (!ours.getName().startsWith("key.tacz.")) continue;
            var key = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(ours);
            if (key.getType() == com.mojang.blaze3d.platform.InputConstants.Type.MOUSE) continue;
            for (String held : page ? new String[]{"nothing", "shift", "ctrl", "alt"} : new String[]{"nothing"}) {
                int bits = 0;
                for (int bit = 1; bit < 1 << 16; bit <<= 1) {
                    var event = new net.minecraft.client.input.KeyEvent(0, 0, bit);
                    if (held.equals("shift") && event.hasShiftDown() || held.equals("ctrl") && event.hasControlDown() || held.equals("alt") && event.hasAltDown()) bits |= bit;
                }
                letter(client, key.getValue(), bits, 1);
                boolean us = false;
                List<String> others = new ArrayList<>();
                List<String> silent = new ArrayList<>();
                for (var mapping : client.options.keyMappings) {
                    if (!net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(mapping).equals(key)) continue;
                    boolean down = mapping.isDown();
                    boolean clicked = mapping.consumeClick();
                    while (mapping.consumeClick()) { }
                    if (mapping == ours) us = down;
                    else (down || clicked ? others : silent).add(mapping.getName());
                }
                letter(client, key.getValue(), bits, 0);
                TaczClientAccess.setScreen(client, null);
                voxelMap("after " + key.getName());
                TaczDevSelfCheck.log("KEYS " + where + ", " + key.getName() + " with " + held + ": " + ours.getName() + " " + us + ", heard by " + others + ", not by " + silent);
            }
        }
    }

    private static void waits(boolean room) {
        com.tacz.guns.csgo.client.CsgoRoomState.set(room ? new com.tacz.guns.csgo.client.CsgoRoomState.Room("room:x", "x", "DEFUSAL", "", false, true, false, List.of(), List.of()) : null);
    }

    /** Whether VoxelMap draws its map: its own switch and what a server allows. */
    private static void voxelMap(String when) {
        if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("voxelmap")) return;
        try {
            Object mod = Class.forName("com.mamiyaotaru.voxelmap.VoxelConstants").getMethod("getVoxelMapInstance").invoke(null);
            Object options = mod.getClass().getMethod("getMapOptions").invoke(mod);
            StringBuilder all = new StringBuilder();
            for (String field : new String[]{"hide", "minimapAllowed", "zoom", "sizeModifier", "welcome"}) all.append(field).append(' ').append(TaczDevSelfCheck.secret(options.getClass(), options, field)).append(", ");
            TaczDevSelfCheck.log("VOXELMAP " + when + ": " + all);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void letter(Minecraft client, net.minecraft.client.KeyMapping mapping) {
        int key = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(mapping).getValue();
        for (int action : new int[]{1, 0}) letter(client, key, 0, action);
    }

    private static void letter(Minecraft client, int key, int held, int action) {
        try {
            var press = net.minecraft.client.KeyboardHandler.class.getDeclaredMethod("keyPress", long.class, int.class, net.minecraft.client.input.KeyEvent.class);
            press.setAccessible(true);
            press.invoke(client.keyboardHandler, client.getWindow().handle(), action, new net.minecraft.client.input.KeyEvent(key, key, held));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    /** What the Bridge says to VoxelMap and JourneyMap (MinimapMods there), read by the client as if it came from a server. */
    private static void rules(Minecraft client, boolean map, boolean match) {
        rule(client, "voxelmap:settings", "{\"radarPlayersAllowed\":" + !match + ",\"minimapAllowed\":" + map + "}", false);
        rule(client, "journeymap:perm_req", "{\"worldPlayerRadar\":\"NONE\",\"viewOnlyServerProperties\":false" + (match ? ",\"playerRadarEnabled\":false,\"playerRadarNamesEnabled\":false" : "")
                + (map ? "" : ",\"minimapEnabled\":false") + "}", true);
    }

    private static void rule(Minecraft client, String channel, String json, boolean journeyMap) {
        if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(channel.substring(0, channel.indexOf(':')))) return;
        var bytes = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), client.player.registryAccess());
        bytes.writeUtf(channel);
        bytes.writeByte(0);
        if (journeyMap) bytes.writeBoolean(false);
        bytes.writeUtf(json);
        if (journeyMap) bytes.writeBoolean(false).writeBoolean(false);
        client.player.connection.handleCustomPayload(net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket.GAMEPLAY_STREAM_CODEC.decode(bytes));
    }

    private static void busy(Minecraft client) {
        client.player.addEffect(new MobEffectInstance(MobEffects.SPEED, 2_000, 1));
        client.player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 2_000, 0));
        for (int i = 0; i < 12; i++) TaczClientAccess.hud(client).getChat().addClientSystemMessage(Component.literal("<" + NAMES[i] + "> 第 " + i + " 行聊天：两个人去 B 点，剩下的守中路，注意看他们的狙击手"));
        for (int i = 0; i < 4; i++) CsgoKillFeed.add(person(client, 5 + i), person(client, i), null, "cs2_wt:ak47", "", i);
    }

    private static void radar(Minecraft client, int perTeam, boolean dead, RenderConfig.Cs2Radar mode, boolean right, double size) {
        play(client, perTeam, false, false);
        TaczDevRadar.coordinates(client, false);
        TaczDevRadar.settings(mode, right, size);
        client.player.setXRot(4.0f);
        TaczDevRadar.map(client);
        TaczDevRadar.bodies(client);
        TaczDevRadar.people(client, perTeam, dead, dead);
    }

    /** 另一个插件的 Boss 栏和右侧计分板，设置里选了不隐藏。 */
    private static void others(Minecraft client) {
        RenderConfig.CS2_HUD_HIDES_OTHERS.set(false);
        var bars = TaczClientAccess.hud(client).getBossOverlay();
        ServerBossEvent bar = new ServerBossEvent(UUID.randomUUID(), Component.literal("§d周年庆活动 §f还有 12 分钟"), BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.PROGRESS);
        bar.setProgress(0.4f);
        bars.update(ClientboundBossEventPacket.createAddPacket(bar));
        ServerBossEvent own = new ServerBossEvent(UUID.randomUUID(), Component.literal("§c正在安放 C4"), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_10);
        own.setProgress(0.7f);
        bars.update(ClientboundBossEventPacket.createAddPacket(own));
        var board = client.level.getScoreboard();
        var side = board.getObjective("side");
        if (side == null) {
            side = board.addObjective("side", net.minecraft.world.scores.criteria.ObjectiveCriteria.DUMMY, Component.literal("§b大厅"),
                    net.minecraft.world.scores.criteria.ObjectiveCriteria.RenderType.INTEGER, true, null);
            for (int i = 0; i < 6; i++) board.getOrCreatePlayerScore(net.minecraft.world.scores.ScoreHolder.forNameOnly("§7第 " + i + " 行内容"), side).set(6 - i);
        }
        board.setDisplayObjective(net.minecraft.world.scores.DisplaySlot.SIDEBAR, side);
        TaczClientAccess.hud(client).setOverlayMessage(Component.literal("§e其他插件的提示：拍卖行有新物品"), false);
    }

    static void scene(List<Shot> all, String only, String name, java.util.function.Consumer<Minecraft> scene, int wait) {
        scene(all, only, name, scene, wait, "");
    }

    /** @param press 画过一帧以后按的按钮，没有就是空的 */
    static void scene(List<Shot> all, String only, String name, java.util.function.Consumer<Minecraft> scene, int wait, String press) {
        if (!only.isEmpty() && !List.of(only.split(",")).contains(name)) return;
        for (int[] window : WINDOWS) {
            // 4K 的图很大，点名要才拍。
            if (window[0] == 3840 && !only.contains("3840x2160")) continue;
            // 名字当中有 guis 就把 1 到 4 倍的 GUI 缩放都拍一遍
            int[] guis = List.of(only.split(",")).contains("guis") ? new int[]{1, 2, 3, 4} : window[2] == window[3] ? new int[]{window[2]} : new int[]{window[2], window[3]};
            for (int gui : guis) all.add(new Shot(name, new Size(window[0], window[1], gui), scene, wait, press));
        }
    }

    static void force(Minecraft client, Size size) {
        var window = client.getWindow();
        boolean changed = !size.equals(forced) || window.getWidth() != size.width() || window.getHeight() != size.height() || window.getGuiScale() != size.gui();
        if (!changed) return;
        forced = size;
        window.setWidth(size.width());
        window.setHeight(size.height());
        window.setGuiScale(size.gui());
        try {
            // 26.1.2 的渲染只在真正的窗口事件后才换帧缓冲。
            client.gameRenderer.getClass().getMethod("resize", int.class, int.class).invoke(client.gameRenderer, size.width(), size.height());
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
        Screen screen = TaczClientAccess.screen(client);
        if (screen != null) screen.resize(window.getGuiScaledWidth(), window.getGuiScaledHeight());
    }

    static void save(Minecraft client, String name) {
        Object target;
        try {
            target = Minecraft.class.getMethod("getMainRenderTarget").invoke(client);
        } catch (NoSuchMethodException newer) {
            try {
                target = client.gameRenderer.getClass().getMethod("mainRenderTarget").invoke(client.gameRenderer);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
        Path file = client.gameDirectory.toPath().resolve("ui").resolve(name + ".png");
        Screenshot.takeScreenshot((RenderTarget) target, image -> {
            try (image) {
                Files.createDirectories(file.getParent());
                image.writeToFile(file);
                GunMod.LOGGER.info("[UI-SHOT] {} {}x{}", name, image.getWidth(), image.getHeight());
            } catch (IOException error) {
                GunMod.LOGGER.error("[UI-SHOT] {} failed", name, error);
            }
        });
    }

    private static ItemStack named(ItemStack stack, String name) {
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static ItemStack throwable(String id, int count) {
        ItemStack stack = ModItems.LRTACTICAL_THROWABLE.createStack(net.minecraft.resources.Identifier.fromNamespaceAndPath("lrtactical", id));
        stack.setCount(count);
        return stack;
    }

    /** 对局里每个人 100 血。 */
    private static void health(net.minecraft.world.entity.LivingEntity entity, float health) {
        entity.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100.0);
        entity.setHealth(health);
    }

    private static void equip(LocalPlayer player) {
        var server = Minecraft.getInstance().getSingleplayerServer();
        UUID self = player.getUUID();
        if (server != null) server.execute(() -> health(server.getPlayerList().getPlayer(self), 100.0f));
        var inventory = player.getInventory();
        inventory.setItem(0, TaczDevSelfCheck.bridgeGun("cs2_wt:ak47", Map.<AttachmentType, String>of()));
        inventory.setItem(1, TaczDevSelfCheck.bridgeGun("cs2_wt:deagle", Map.<AttachmentType, String>of()));
        inventory.setItem(2, TaczDevSelfCheck.bridgeGun("cs2knife:butterfly_knife", Map.<AttachmentType, String>of()));
        inventory.setItem(3, throwable("m67", 1));
        inventory.setItem(4, throwable("flash_grenade", 2));
        inventory.setItem(5, throwable("smoke_grenade", 1));
        inventory.setItem(6, throwable("c4", 1));
        inventory.setItem(7, named(new ItemStack(Items.SHEARS), "拆弹器"));
        inventory.setItem(8, named(new ItemStack(Items.EMERALD), "装备菜单"));
        inventory.setSelectedSlot(0);
        player.setItemSlot(EquipmentSlot.HEAD, named(new ItemStack(Items.LEATHER_HELMET), "凯夫拉头盔"));
        player.setItemSlot(EquipmentSlot.CHEST, named(new ItemStack(Items.LEATHER_CHESTPLATE), "凯夫拉护甲 87"));
        player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        player.setXRot(8.0f);
    }

    static UUID id(Minecraft client, int index) {
        return index == 0 ? client.player.getUUID() : new UUID(0L, index);
    }

    private static net.minecraft.client.player.RemotePlayer watched;

    /** 阵亡后看队友：旁观模式，镜头放在一个假的队友身上。 */
    private static void watch(Minecraft client, boolean mate) {
        var server = client.getSingleplayerServer();
        UUID self = client.player.getUUID();
        server.execute(() -> server.getPlayerList().getPlayer(self).setGameMode(net.minecraft.world.level.GameType.SPECTATOR));
        if (watched == null) {
            watched = new net.minecraft.client.player.RemotePlayer(client.level, new com.mojang.authlib.GameProfile(id(client, 2), NAMES[2]));
            watched.snapTo(client.player.getX(), client.player.getY(), client.player.getZ(), client.player.getYRot(), 8.0f);
        }
        health(watched, 76.0f);
        watched.setItemSlot(EquipmentSlot.MAINHAND, TaczDevSelfCheck.bridgeGun("cs2_wt:ak47", Map.<AttachmentType, String>of()));
        watched.setItemSlot(EquipmentSlot.HEAD, client.player.getItemBySlot(EquipmentSlot.HEAD));
        watched.setItemSlot(EquipmentSlot.CHEST, client.player.getItemBySlot(EquipmentSlot.CHEST));
        client.setCameraEntity(mate ? watched : client.player);
        alone = !mate;
    }

    private static int team = 5;
    private static boolean planted;
    private static boolean swapped;
    private static boolean deathmatch;
    private static String phase = "LIVE";
    private static int round;
    private static int terroristScore;
    private static int counterTerroristScore;
    private static int target;
    private static int seconds;
    /** 自己这一边的人都死了。 */
    private static boolean alone;

    private static void state(String now, int number, int t, int ct, int wins, int left, boolean tdm) {
        phase = now;
        round = number;
        terroristScore = t;
        counterTerroristScore = ct;
        target = wins;
        seconds = left;
        deathmatch = tdm;
        score(Minecraft.getInstance());
    }

    /** 拆弹时放下的枪。 */
    private static boolean lowered;

    /** 电击枪打空后十二秒。 */
    private static void zeus(Minecraft client) {
        ItemStack zeus = TaczDevSelfCheck.bridgeGun("x27:zeusx27", Map.<AttachmentType, String>of());
        CompoundTag tag = cn.sh1rocu.tacz.util.ItemNbt.getOrCreateTag(zeus);
        tag.putInt(com.tacz.guns.api.item.nbt.GunItemDataAccessor.GUN_CURRENT_AMMO_COUNT_TAG, 0);
        tag.putBoolean(com.tacz.guns.api.item.nbt.GunItemDataAccessor.GUN_HAS_BULLET_IN_BARREL, false);
        client.player.getInventory().setItem(2, zeus);
        client.player.getInventory().setSelectedSlot(2);
        try {
            set("com.tacz.guns.csgo.client.ZeusCharge", "loaded", false);
            set("com.tacz.guns.csgo.client.ZeusCharge", "emptySince", System.currentTimeMillis() - 12_000L);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    /** 以前打的几发留下的散布，不会消退。 */
    private static void missing(double units) {
        try {
            set("com.tacz.guns.client.event.Cs2Spread", "penalty", units);
            set("com.tacz.guns.client.event.Cs2Spread", "fired", System.nanoTime() / 1.0e9 + 1.0e6);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void set(String owner, String name, Object value) throws ReflectiveOperationException {
        var field = Class.forName(owner).getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }

    /** 回合结束后头像下面的伤害。 */
    private static void damage(Minecraft client) {
        int[][] numbers = {{97, 3, 0, 0}, {100, 2, 26, 1}, {0, 0, 0, 0}, {41, 2, 73, 2}, {0, 0, 1, 1}, {100, 12, 100, 11}};
        var self = client.player.getUUID();
        var terrorists = CsgoMatchHudState.terrorists();
        var enemies = terrorists.stream().anyMatch(face -> face.id().equals(self)) ? CsgoMatchHudState.counterTerrorists() : terrorists;
        List<com.tacz.guns.csgo.client.CsgoDamageReport.Entry> all = new ArrayList<>();
        for (int i = 0; i < enemies.size(); i++) {
            int[] n = numbers[(enemies.size() - 1 - i) % numbers.length];
            all.add(new com.tacz.guns.csgo.client.CsgoDamageReport.Entry(enemies.get(i).id(), n[0], n[1], n[2], n[3]));
        }
        com.tacz.guns.csgo.client.CsgoDamageReport.apply(all);
    }

    /** 队友的血量、护甲、枪和钱。 */
    static void mates(Minecraft client, List<CsgoMatchHudState.Face> own, String wish) {
        String[][] guns = {{"cs2_wt:usp"}, {"cs2_wt:awp", "cs2_wt:deagle", "lrtactical:m67"}, {"cs2_wt:ak47", "lrtactical:smoke_grenade", "lrtactical:flash_grenade", "lrtactical:flash_grenade"}, {"cs2_wt:p90", "cs2_wt:usp"}, {"cs2_wt:usp", "lrtactical:smoke_grenade"}};
        List<com.tacz.guns.csgo.client.CsgoMates.Mate> all = new ArrayList<>();
        for (int i = 0; i < own.size(); i++) {
            int k = i % 5;
            boolean alive = own.get(i).alive() || k == 2 && watched != null && client.getCameraEntity() == watched;
            all.add(new com.tacz.guns.csgo.client.CsgoMates.Mate(own.get(i).id(), alive ? new int[]{100, 64, 0, 7, 100}[k] : 0, 100, alive ? new int[]{100, 81, 0, 0, 100}[k] : 0,
                    k == 1, alive && k == 3, new int[]{3_150, 9_400, 1_900, 250, 4_100}[k], alive ? java.util.Arrays.stream(guns[k]).map(id -> new com.tacz.guns.csgo.client.CsgoMates.Thing(id, id.startsWith("lrtactical:") ? -1 : 90)).toList() : List.of(), k == 4 ? wish : ""));
        }
        com.tacz.guns.csgo.client.CsgoMates.apply(all);
    }

    static void score(Minecraft client) {
        List<CsgoMatchHudState.Face> terrorists = new ArrayList<>();
        List<CsgoMatchHudState.Face> counterTerrorists = new ArrayList<>();
        for (int i = 0; i < 2 * team; i++) {
            boolean ct = i >= team;
            (ct != swapped ? counterTerrorists : terrorists).add(new CsgoMatchHudState.Face(id(client, i), NAMES[i], alone ? ct : i % 4 != 2, i == 1 && !planted && !deathmatch));
        }
        CsgoMatchHudState.apply(true, deathmatch, phase, round, terroristScore, counterTerroristScore, target, seconds, planted, terrorists, counterTerrorists);
        mates(client, swapped ? counterTerrorists : terrorists, "");
    }

    static void warmup(int left, boolean host) {
        state("WARMUP", 0, 0, 0, 13, left, false);
        com.tacz.guns.csgo.client.CsgoMatchDetails.apply(0, 16_000, 15, 15);
        calls(com.tacz.guns.csgo.client.CsgoCalls.Break.WARMUP, 2, left, host, null);
    }

    static void calls(com.tacz.guns.csgo.client.CsgoCalls.Break now, int side, int left, boolean host, com.tacz.guns.csgo.client.CsgoCalls.Vote vote) {
        com.tacz.guns.csgo.client.CsgoCalls.apply(new com.tacz.guns.csgo.client.CsgoCalls.State(now, side, left, new int[]{2, 3}, 2, !host, !host, host, !host, vote));
    }

    static void vote(com.tacz.guns.csgo.client.CsgoCalls.Issue issue, int own) {
        calls(com.tacz.guns.csgo.client.CsgoCalls.Break.NONE, 2, 0, false, new com.tacz.guns.csgo.client.CsgoCalls.Vote(issue, NAMES[1], issue == com.tacz.guns.csgo.client.CsgoCalls.Issue.KICK ? NAMES[3] : "", own == 1 ? 2 : 1, 3, 11, own));
    }

    /** 回合已经分出胜负。 */
    private static void ended(Minecraft client) { state("ENDED", 21, 9, 11, 13, 0, false); }

    static void over(Minecraft client, int winner, int viewer, int t, int ct, int players, long reward, long stake) {
        state("ENDED", t + ct, t, ct, 13, 0, false);
        int[] values = {25, 112, 11, 9, 8};
        List<CsgoMatchEndScreen.Honor> honors = new ArrayList<>();
        // 赢的一队；平局时两队都有
        for (int i = 0; i < players; i++) {
            int index = winner == 2 ? 2 * i : winner == 1 ? team + i : i == 0 && players > 1 ? 1 : i == 1 ? 0 : i;
            // 三个人时最后一个什么都没领先，没有称号
            honors.add(new CsgoMatchEndScreen.Honor(person(client, index), players == 3 && i == 2 ? 6 : i, values[i], CsgoMatchEndScreen.Honor.UNKNOWN));
        }
        CsgoMatchEndScreen.show(new CsgoMatchEndScreen.Result(winner, viewer, t, ct, 12, honors, true,
                viewer == 2 ? null : new CsgoMatchEndScreen.Own(22, 12, 4, 10, 112, reward, stake)));
    }

    /** 服务器（或代理）自己的 Tab 列表：十个名字，带页眉页脚。 */
    static void list(Minecraft client) {
        try {
            var connection = client.getConnection();
            var known = connection.getClass().getDeclaredField("playerInfoMap");
            var listed = connection.getClass().getDeclaredField("listedPlayers");
            known.setAccessible(true);
            listed.setAccessible(true);
            for (int i = 1; i < 10; i++) {
                UUID id = id(client, i);
                if (connection.getPlayerInfo(id) != null) continue;
                var info = new net.minecraft.client.multiplayer.PlayerInfo(new com.mojang.authlib.GameProfile(id, NAMES[i]), false);
                ((Map<UUID, net.minecraft.client.multiplayer.PlayerInfo>) known.get(connection)).put(id, info);
                ((java.util.Set<net.minecraft.client.multiplayer.PlayerInfo>) listed.get(connection)).add(info);
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
        var tab = TaczClientAccess.hud(client).getTabList();
        tab.setHeader(Component.literal("§b§l瑶光服务器\n§7在线 10 人 · 延迟 23 ms\n"));
        tab.setFooter(Component.literal("\n§7官网 example.org\n§e周年庆活动进行中"));
        client.options.keyPlayerList.setDown(true);
    }

    /** 每 tick 都重发比分，像服务端那样。 */
    private static void keep(Minecraft client) {
        TaczDevSmokeShots.keep(client, shots.get(index).name());
        TaczDevFireShots.keep(client, shots.get(index).name());
        String scene = shots.get(index).name();
        if (scene.equals("hurtfrom")) {
            com.tacz.guns.csgo.client.CsgoHurtFrom.hit(client.player.getYRot() + 100.0f, 90);
            com.tacz.guns.csgo.client.CsgoHurtFrom.hit(client.player.getYRot() - 30.0f, 12);
        }
        if (List.of("c4planted", "c4far").contains(scene) && ticks > 2) bomb(client, scene.equals("c4far") ? 25.0 : 2.2, 15);
        // 拿出枪以后才能开镜
        if (List.of("markscoped", "scopemiss", "scopestill").contains(shots.get(index).name()) && ticks == 45) com.tacz.guns.client.input.AimKey.onAimControllerPress(true);
        if (lowered) try {
            set("com.tacz.guns.client.input.BombDefuseClient", "lowered", 1.0f);
            set("com.tacz.guns.client.input.BombDefuseClient", "loweredBefore", 1.0f);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
        if (TaczClientAccess.screen(client) instanceof com.tacz.guns.csgo.client.CsgoPage) return;
        if (CsgoMatchHudState.matchActive() || ticks == 0) score(client);
    }

    private static Person person(Minecraft client, int index) {
        return new Person(index >= team ? 1 : 0, id(client, index), NAMES[index]);
    }

    static void details() { CsgoMatchDetails.apply(1_900, 16_000, 20, 115); }

    static void play(Minecraft client, int perTeam, boolean busy, boolean bomb) {
        equip(client.player);
        TaczClientAccess.setScreen(client, null);
        client.options.keyPlayerList.setDown(false);
        client.options.keyAttack.setDown(false);
        team = perTeam;
        planted = bomb;
        swapped = false;
        alone = false;
        lowered = false;
        CsgoResultPanel.clear();
        CsgoMatchEndScreen.clear();
        CsgoBuyClientState.clear();
        com.tacz.guns.csgo.client.CsgoRadio.hide();
        details();
        TaczDevUiScreens.shop();
        RenderConfig.CS2_HUD_SIZE.set(1.0);
        TaczDevUiScreens.crosshair("ZX-4-1-2-0-FFFFFF-90-111");
        RenderConfig.CS2_HUD_HIDES_OTHERS.set(true);
        client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
        com.tacz.guns.client.input.AimKey.onAimControllerPress(false);
        BridgeBombClient.clear();
        CsgoKillFeed.clear();
        CsgoBuyClientState.setState(true, true, 4_750, "r21");
        state("LIVE", 21, 9, 11, 13, 74, false);
        var hud = TaczClientAccess.hud(client);
        hud.clearTitles();
        hud.getBossOverlay().reset();
        hud.getChat().clearMessages(false);
        CsgoToastOverlay.clear();
        client.player.removeAllEffects();
        client.player.getInventory().setSelectedSlot(bomb ? 6 : 0);
        health(client.player, bomb ? 23.0f : 100.0f);
        client.options.showSubtitles().set(false);
        if (!busy) return;
        String[] weapons = {"cs2_wt:awp", "cs2_wt:ak47", "cs2_wt:glock_18", "lrtactical:m67", "cs2_wt:m4a1", "c4"};
        int[] flags = {1 | 8, 1 | 2 | 32, 4, 0, 1 | 2 | 4 | 16 | 32, 0};
        for (int i = 0; i < weapons.length; i++) {
            CsgoKillFeed.add(person(client, i < 3 ? team + 2 + i % 2 : i % 5), weapons[i].equals("c4") ? null : person(client, i < 3 ? 0 : team + i % team),
                    i == 1 || i == 4 ? person(client, i == 1 ? 2 : team) : null, weapons[i], i == 3 ? "高爆手雷" : i == 5 ? "C4" : "", flags[i]);
        }
        client.options.showSubtitles().set(bomb);
        client.player.playSound(net.minecraft.sounds.SoundEvents.BELL_BLOCK, 0.01f, 1.0f);
        hud.setTimes(2, 200, 10);
        hud.setTitle(Component.literal("§e换边！"));
        hud.setSubtitle(Component.literal("§7双方互换，金钱与装备重置"));
        hud.setOverlayMessage(Component.literal("§e其他插件的提示：拍卖行有新物品"), false);
        CsgoToastOverlay.pushFromSnapshot("rgb:38D9A9:86F06C:已购买 AK-47，余额 $2050");
        CsgoToastOverlay.pushFromSnapshot("rgb:E56B6B:FB7299:无法购买：不在购买区内，请回到出生点附近再试一次");
        ServerBossEvent bar = new ServerBossEvent(UUID.randomUUID(), Component.literal(bomb ? "§b正在拆除 C4 5s" : "§c正在安放 C4 3.2s"),
                bomb ? BossEvent.BossBarColor.BLUE : BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_10);
        bar.setProgress(0.62f);
        hud.getBossOverlay().update(ClientboundBossEventPacket.createAddPacket(bar));
        for (int i = 0; i < 12; i++) {
            hud.getChat().addClientSystemMessage(Component.literal(i % 3 == 0 ? "§6[Arena] §f" + NAMES[i] + " 加入了比赛"
                    : "<" + NAMES[i] + "> 第 " + i + " 行聊天：两个人去 B 点，剩下的守中路，注意看他们的狙击手，不要一个人过去"));
        }
        if (bomb) {
            client.player.addEffect(new MobEffectInstance(MobEffects.SPEED, 2_000, 1));
            client.player.addEffect(new MobEffectInstance(MobEffects.GLOWING, 2_000, 0));
            client.player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 2_000, 0));
        }
    }
}
