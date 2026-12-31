package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.gameplay.KnifeGunClient;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoBuyClientState.RoomEntry;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * Maps and administration, with real matches. Three role sets:
 * admin + botadmin: drafts, publishing, editing, deleting, rooms made by command, admin commands, the map that nothing changes;
 * admin2 + botadmin2: stakes and the inventory backups of an admin;
 * admin3 + mateadmin3 + botadmin3: a map without a spectator point.
 * The first set makes its own maps (admina, adminb), the last one adminc; only those are deleted.
 */
final class TaczDevAdmin {
    private static final String ROOM = "adminroom";
    private static final String MAP = "admina";
    /** On the map all the other scripts play on. */
    private static final String OTHER = "adminother";
    private static String plan = "";
    private static final String BROKEN = "adminb";
    private static final String BLIND = "adminc";
    private static final String HOST = "TaczSelfCheck";
    private static final String ENEMY = "TaczBot";
    private static final String MATE = TaczDevSelfCheck.mate("mateadmin3");
    private static final String ZEUS = "x27:zeusx27";
    private static final int C4_SLOT = 6;
    private static final int KNIFE_SLOT = 2;

    private static float health;
    private static int money;
    private static List<String> blocks = List.of();

    private TaczDevAdmin() {}

    // ── helpers ──

    private static java.util.Set<?> lines() { return (java.util.Set<?>) secret(TaczDevSelfCheck.class, null, "heard"); }

    /** The chat so far is not proof of anything that comes now. */
    private static void forget() { lines().clear(); }

    /** A line with all of these parts has come since the last forget. */
    private static boolean line(String... parts) {
        return lines().stream().map(String::valueOf).anyMatch(text -> {
            for (String part : parts) if (!text.contains(part)) return false;
            return true;
        });
    }

    /** Types a command and checks that the server answers with a line holding all the parts. */
    private static void say(List<Step> steps, String name, String command, String... parts) {
        steps.add(new Step(500L, client -> { forget(); client.player.connection.sendCommand(command); }));
        steps.add(new Step(2_000L, client -> check(name, line(parts), command + " -> " + lines())));
    }

    private static void expect(List<Step> steps, long delay, String name, BooleanSupplier ok, java.util.function.Supplier<String> detail) {
        steps.add(new Step(delay, client -> check(name, ok.getAsBoolean(), detail.get())));
    }

    private static void when(List<Step> steps, String label, Predicate<Minecraft> gate, long most) {
        steps.add(new Step(0L, client -> log("reached " + label), label, gate, most, client -> arenaAction("refresh", "")));
    }

    /** Never starts a match by itself, unlike waitPhase. */
    private static void phase(List<Step> steps, int round, String phase, long most) {
        when(steps, "admin-r" + round + "-" + phase + "-" + steps.size(),
                client -> matchActive() && CsgoMatchHudState.roundNumber() == round && phase.equals(CsgoMatchHudState.phase()), most);
    }

    private static void put(List<Step> steps, long delay, String who, double x, double y, double z, int yaw, int pitch) {
        steps.add(new Step(delay, client -> consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d %d", who, baseX + x, baseY + y, baseZ + z, yaw, pitch))));
    }

    private static boolean stands(Minecraft client, double x, double z) {
        return Math.hypot(client.player.getX() - baseX - x, client.player.getZ() - baseZ - z) < 0.4 && Math.abs(client.player.getY() - baseY) < 0.6;
    }

    private static String where(Minecraft client) {
        return String.format(Locale.ROOT, "at %.2f %.2f %.2f from the base", client.player.getX() - baseX, client.player.getY() - baseY, client.player.getZ() - baseZ);
    }

    private static boolean inside(Entity entity) {
        return Math.abs(entity.getX() - baseX) <= 16.6 && Math.abs(entity.getZ() - baseZ) <= 16.6 && entity.getY() >= baseY - 2 && entity.getY() <= baseY + 31;
    }

    private static RoomEntry entry(String id, boolean template) {
        return CsgoBuyClientState.rooms().stream().filter(room -> room.id().equalsIgnoreCase(id) && room.isTemplate() == template).findFirst().orElse(null);
    }

    private static boolean published(String id) {
        RoomEntry map = entry(id, true);
        return map != null && "MAP_TEMPLATE".equals(map.state());
    }

    private static String listed() { return String.valueOf(CsgoBuyClientState.rooms().stream().map(room -> room.id() + " " + room.state()).toList()); }

    private static void refresh(List<Step> steps) { act(steps, 800L, "refresh", ""); }

    private static int diamonds(Minecraft client) {
        int count = 0;
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
            var stack = client.player.getInventory().getItem(i);
            if (stack.is(Items.DIAMOND)) count += stack.getCount();
        }
        return count;
    }

    private static int slotOf(Minecraft client, String gun) {
        for (int i = 0; i < 9; i++) if (gun.equals(gunIdAt(client, i))) return i;
        return -1;
    }

    private static boolean carries(Minecraft client) { return isThrowable(client.player.getInventory().getItem(C4_SLOT), "lrtactical:c4"); }

    /** One step of the draft: the admin flies to the place, then types. */
    private static void draftAt(List<Step> steps, String name, double x, double y, double z, int yaw, String command, String... parts) {
        steps.add(new Step(500L, client -> client.player.connection.sendCommand(String.format(Locale.ROOT, "tp @s %.1f %.1f %.1f %d 0", baseX + x, baseY + y, baseZ + z, yaw))));
        if (parts.length == 0) command(steps, 800L, command);
        else say(steps, name, command, parts);
    }

    private static void fly(List<Step> steps) {
        steps.add(new Step(800L, client -> {
            client.player.connection.sendCommand("gamemode creative");
            client.player.getAbilities().flying = true;
            client.player.onUpdateAbilities();
        }));
    }

    /** Bounds, both sites, the reset point and one spawn a side; the spectator point only if asked for. */
    private static void rest(List<Step> steps, boolean spectator) {
        draftAt(steps, "", 13.5, 0, 0.5, 0, "csgo admin draft point A");
        draftAt(steps, "", -12.5, 0, 0.5, 0, "csgo admin draft point B");
        draftAt(steps, "", 0.5, 0, -5.5, 0, "csgo admin draft point BOMB_RESET");
        if (spectator) draftAt(steps, "", 0.5, 4, 0.5, 0, "csgo admin draft point SPECTATOR");
    }

    // ══ set 1: maps and rooms ══

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        for (String old : new String[]{ROOM, MAP, BROKEN}) command(steps, 700L, "csgo admin delete " + old);
        command(steps, 700L, "csgo admin edit confirm");
        waitMark(steps, "botadmin-online", 400_000L);
        console(steps, 200L, "gamemode survival " + ENEMY);
        console(steps, 300L, "clear " + ENEMY);
        console(steps, 300L, "give " + ENEMY + " minecraft:diamond 7");
        fly(steps);

        // A draft with things missing and a point outside is refused and leaves nothing behind
        say(steps, "admin-draft-begin", "csgo admin draft begin " + BROKEN, "草稿", BROKEN, "已创建");
        say(steps, "admin-status-counts-what-is-missing", "csgo admin draft status", "个问题");
        expect(steps, 100L, "admin-status-names-what-is-missing", () -> line("缺少 T 出生点") && line("缺少 A 包点") && line("缺少地图边界"), () -> String.valueOf(lines()));
        draftAt(steps, "", -16, -2, -16, 0, "csgo admin draft bounds min");
        draftAt(steps, "", 16, 30, 16, 0, "csgo admin draft bounds max");
        rest(steps, true);
        draftAt(steps, "", 24.5, 0, 0.5, 0, "csgo admin draft spawn T");
        draftAt(steps, "", 0.5, 0, 10.5, 180, "csgo admin draft spawn CT");
        say(steps, "admin-publish-refuses-a-spawn-outside", "csgo admin draft publish", "发布被拒绝");
        expect(steps, 100L, "admin-publish-says-which-point-is-outside", () -> line("T 出生点 1", "位于地图边界之外"), () -> String.valueOf(lines()));
        refresh(steps);
        expect(steps, 1_500L, "admin-refused-map-is-not-published", () -> !published(BROKEN), TaczDevAdmin::listed);
        say(steps, "admin-discard-says-so", "csgo admin draft discard", "草稿已丢弃");
        say(steps, "admin-discard-leaves-no-draft", "csgo admin draft status", "你没有进行中的草稿");
        refresh(steps);
        expect(steps, 1_500L, "admin-discarded-draft-is-gone-from-the-list", () -> entry(BROKEN, true) == null, TaczDevAdmin::listed);

        // The map: a T spawn that is cleared again, so nobody may ever appear there
        say(steps, "admin-second-draft-begins", "csgo admin draft begin " + MAP, "草稿", MAP, "已创建");
        draftAt(steps, "", -16, -2, -16, 0, "csgo admin draft bounds min");
        draftAt(steps, "", 16, 30, 16, 0, "csgo admin draft bounds max");
        draftAt(steps, "admin-t-spawn-is-added", -10.5, 0, 10.5, 0, "csgo admin draft spawn T", "T 出生点 +1（共 1");
        say(steps, "admin-t-spawns-are-cleared", "csgo admin draft spawn T clear", "已清空 T 出生点");
        draftAt(steps, "admin-t-spawn-count-starts-again", 0.5, 0, -10.0, 0, "csgo admin draft spawn T", "T 出生点 +1（共 1");
        draftAt(steps, "admin-ct-spawn-is-added", 0.5, 0, 10.5, 180, "csgo admin draft spawn CT", "CT 出生点 +1（共 1");
        rest(steps, true);
        draftAt(steps, "admin-lobby-point-is-taken", 0.5, 0, 0.5, 0, "csgo admin draft point LOBBY", "已记录", "LOBBY");
        say(steps, "admin-timings-are-taken", "csgo admin draft timings 14 95 40", "时间参数已记录");
        say(steps, "admin-limits-are-taken", "csgo admin draft limits 2 8 6", "人数/目标已记录");
        say(steps, "admin-status-ready", "csgo admin draft status", "可发布");
        say(steps, "admin-publish-works", "csgo admin draft publish", "已完整发布");
        refresh(steps);
        expect(steps, 1_500L, "admin-published-map-has-its-limits", () -> published(MAP) && entry(MAP, true).maxPlayers() == 8 && entry(MAP, true).winTarget() == 6,
                () -> String.valueOf(entry(MAP, true)));

        // Editing a published map and throwing the edit away
        say(steps, "admin-published-map-can-be-drafted", "csgo admin draft begin " + MAP, "草稿", MAP, "已创建");
        say(steps, "admin-edit-draft-clears-spawns", "csgo admin draft spawn T clear", "已清空 T 出生点");
        draftAt(steps, "", -10.5, 0, 10.5, 0, "csgo admin draft spawn T");
        draftAt(steps, "", -10.5, 0, 9.5, 0, "csgo admin draft spawn T");
        // Another draft in between: the first one waits as it was, with two spawns and not with the published one
        command(steps, 1_000L, "csgo admin draft begin " + BROKEN);
        command(steps, 1_000L, "csgo admin draft discard");
        say(steps, "admin-no-other-draft-opens-by-itself", "csgo admin draft status", "你没有进行中的草稿");
        command(steps, 1_000L, "csgo admin draft begin " + MAP);
        draftAt(steps, "admin-a-draft-waits-while-another-is-open", -10.5, 0, 8.5, 0, "csgo admin draft spawn T", "T 出生点 +1（共 3");
        say(steps, "admin-edit-is-thrown-away", "csgo admin draft discard", "草稿已丢弃");

        // What the match must not change or use: plate, wire, sand in the air, coral, frame, stand; the same outside the map
        steps.add(new Step(800L, client -> {
            var server = client.player.connection;
            server.sendCommand(block(-8, 0, 6, "oak_pressure_plate"));
            server.sendCommand(block(-6, 0, 6, "tripwire[attached=true]"));
            server.sendCommand(block(-8, 3, 9, "sand"));
            server.sendCommand(block(-6, 0, 9, "brain_coral_block"));
            server.sendCommand(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", baseX + 18, baseY - 1, baseZ - 4, baseX + 26, baseY - 1, baseZ + 4));
            server.sendCommand(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", baseX + 18, baseY, baseZ - 4, baseX + 26, baseY + 5, baseZ + 4));
            server.sendCommand(block(20, 3, 0, "sand"));
            server.sendCommand(block(22, 0, 0, "brain_coral_block"));
            server.sendCommand(String.format(Locale.ROOT, "summon minecraft:armor_stand %.1f %d %.1f", baseX - 9.5, baseY, baseZ + 6.5));
            server.sendCommand(String.format(Locale.ROOT, "summon minecraft:item_frame %d %d %d {Facing:1b,Item:{id:\"minecraft:diamond_sword\",count:1}}", baseX - 13, baseY, baseZ + 6));
        }));

        // A room made by command: a map that is not there is refused
        say(steps, "admin-create-refuses-an-unknown-map", "csgo admin create " + ROOM + " nosuchmap 2 10", "没有已发布的地图模板");
        say(steps, "admin-create-refuses-the-name-of-a-map", "csgo admin create " + MAP + " " + MAP + " 2 10", "同名的地图");
        say(steps, "admin-create-makes-a-room", "csgo admin create " + ROOM + " " + MAP + " 2 10", "房间已创建");
        draftAt(steps, "admin-no-spawn-outside-of-the-map", 24.5, 0, 0.5, 0, "csgo admin point " + ROOM + " T_SPAWN", "地图边界之外");
        draftAt(steps, "admin-no-site-outside-of-the-map", 24.5, 0, 0.5, 0, "csgo admin setsite " + ROOM + " A", "地图边界之外");
        draftAt(steps, "admin-a-point-goes-to-the-map-of-the-room", 0.5, 4, 0.5, 0, "csgo admin point " + ROOM + " SPECTATOR", "已保存 SPECTATOR");
        // Before he is in the room: there he cannot use tp himself.
        draftAt(steps, "admin-setsite-answers", 9.5, 0, 10.5, 0, "csgo admin setsite " + ROOM + " A", "已保存 A 包点");
        act(steps, 1_000L, "join_t", ROOM);
        put(steps, 300L, HOST, 0.5, 0, 0.5, 0, 0);
        mark(steps, "admin-room1");
        waitMark(steps, "botadmin-joined1", 90_000L);
        act(steps, 500L, "ready", "");

        // Start by command: not with somebody unready, not while the map is edited
        say(steps, "admin-start-waits-for-the-unready", "csgo admin start " + ROOM, "还有选手未准备");
        expect(steps, 2_000L, "admin-no-match-with-somebody-unready", () -> !matchActive(), () -> "match " + matchActive());
        mark(steps, "admin-get-ready1");
        waitMark(steps, "botadmin-ready1", 60_000L);
        say(steps, "admin-edit-locks-the-map", "csgo admin edit " + MAP, "已锁定地图", MAP);
        say(steps, "admin-no-start-on-a-map-under-edit", "csgo admin start " + ROOM, "该地图正在被其他房间使用");
        expect(steps, 3_000L, "admin-no-match-on-a-map-under-edit", () -> !matchActive(), () -> "match " + matchActive());
        say(steps, "admin-edit-confirm-frees-the-map", "csgo admin edit confirm", "地图编辑已确认保存");
        steps.add(new Step(1_500L, client -> blocks = blocksNow(client)));
        say(steps, "admin-start-command-starts", "csgo admin start " + ROOM, "比赛已开始");
        when(steps, "admin-match1-runs", client -> matchActive(), 30_000L);
        mark(steps, "admin-match1");

        // Freeze: everybody where the draft said
        phase(steps, 1, "FREEZE", 60_000L);
        steps.add(new Step(2_000L, client -> {
            check("admin-host-stands-on-the-t-spawn", stands(client, 0.5, -10.0) && !CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()), where(client));
            money = CsgoBuyClientState.balance();
        }));
        // Live: the admin commands while the match runs
        phase(steps, 1, "LIVE", 60_000L);
        expect(steps, 300L, "admin-draft-timings-are-played", () -> CsgoMatchHudState.secondsLeft() >= 86 && CsgoMatchHudState.secondsLeft() <= 95,
                () -> "seconds left " + CsgoMatchHudState.secondsLeft());
        // Nobody walks in the freeze time, so the zone counts from now on
        put(steps, 100L, HOST, 0.5, 0, 2.0, 0, 0);
        steps.add(new Step(800L, client -> { CsgoBuyClientState.message(""); arenaAction("buy_item", ZEUS); }));
        steps.add(new Step(1_200L, client -> check("admin-no-buying-12-blocks-from-the-spawn",
                CsgoBuyClientState.balance() == money && slotOf(client, ZEUS) < 0 && CsgoBuyClientState.message().contains("NOT_IN_BUYZONE"),
                money + " -> " + CsgoBuyClientState.balance() + " " + CsgoBuyClientState.message())));
        put(steps, 100L, HOST, 0.5, 0, -4.0, 0, 0);
        // The console needs up to some seconds on a busy machine
        when(steps, "admin-6-blocks-from-the-spawn", client -> Math.abs(client.player.getZ() - baseZ + 4.0) < 0.6, 8_000L);
        steps.add(new Step(300L, client -> { }));
        buyStep(steps, ZEUS);
        steps.add(new Step(1_500L, client -> check("admin-buying-6-blocks-from-the-spawn", CsgoBuyClientState.balance() == money - 200 && slotOf(client, ZEUS) >= 0,
                money + " -> " + CsgoBuyClientState.balance())));
        say(steps, "admin-no-start-while-running", "csgo admin start " + ROOM, "当前房间状态无法开赛");
        say(steps, "admin-rooms-lists-the-running-room", "csgo admin rooms", ROOM, "进行中");
        say(steps, "admin-reload-answers", "csgo admin reload", "已重载");
        expect(steps, 2_000L, "admin-reload-leaves-the-match", () -> matchActive() && "LIVE".equals(CsgoMatchHudState.phase()) && CsgoMatchHudState.roundNumber() == 1,
                () -> matchActive() + " " + CsgoMatchHudState.phase() + " round " + CsgoMatchHudState.roundNumber());
        say(steps, "admin-no-edit-while-running", "csgo admin edit " + MAP, "正在被房间占用");
        say(steps, "admin-no-delete-while-running", "csgo admin delete " + MAP, "该地图有正在进行的对局");
        refresh(steps);
        expect(steps, 2_000L, "admin-refused-delete-leaves-map-and-match", () -> matchActive() && published(MAP) && entry(ROOM, false) != null, TaczDevAdmin::listed);

        // Plate and wire under somebody in a match, frame and stand hit by him
        put(steps, 100L, HOST, -7.5, 0.1, 6.5, 0, 0);
        steps.add(new Step(1_500L, client -> check("admin-plate-is-not-pressed-in-a-match", stands(client, -7.5, 6.5) && !powered(client, -8, 0, 6), where(client) + " " + at(client, -8, 0, 6))));
        put(steps, 100L, HOST, -5.5, 0.1, 6.5, 0, 0);
        steps.add(new Step(1_500L, client -> check("admin-tripwire-is-not-tripped-in-a-match", stands(client, -5.5, 6.5) && !powered(client, -6, 0, 6), where(client) + " " + at(client, -6, 0, 6))));
        put(steps, 100L, HOST, -9.5, 0, 5.0, 0, 30);
        steps.add(new Step(1_500L, client -> hit(client, false)));
        put(steps, 500L, HOST, -12.5, 0, 5.0, 0, 45);
        steps.add(new Step(1_500L, client -> hit(client, true)));
        steps.add(new Step(1_500L, client -> {
            check("admin-armor-stand-survives-a-hit-in-a-match", stand(client) != null, "stand " + stand(client));
            ItemFrame frame = frame(client);
            check("admin-frame-keeps-its-item-when-hit-in-a-match", frame != null && frame.getItem().is(Items.DIAMOND_SWORD), "frame " + (frame == null ? "gone" : frame.getItem()));
            long items = 0;
            for (Entity entity : client.level.entitiesForRendering()) if (entity instanceof ItemEntity && entity.distanceTo(client.player) < 8.0f) items++;
            check("admin-nothing-drops-from-frame-or-stand", items == 0, items + " items");
        }));
        expect(steps, 100L, "admin-sand-stays-in-the-air-in-the-map", () -> "sand".equals(at(Minecraft.getInstance(), -8, 3, 9)), () -> at(Minecraft.getInstance(), -8, 3, 9));
        expect(steps, 100L, "admin-sand-falls-outside-the-map", () -> "air".equals(at(Minecraft.getInstance(), 20, 3, 0)) && "sand".equals(at(Minecraft.getInstance(), 20, 0, 0)),
                () -> at(Minecraft.getInstance(), 20, 3, 0) + " over " + at(Minecraft.getInstance(), 20, 0, 0));
        expect(steps, 100L, "admin-coral-lives-in-the-map", () -> "brain_coral_block".equals(at(Minecraft.getInstance(), -6, 0, 9)), () -> at(Minecraft.getInstance(), -6, 0, 9));
        expect(steps, 100L, "admin-coral-dies-outside-the-map", () -> "dead_brain_coral_block".equals(at(Minecraft.getInstance(), 22, 0, 0)), () -> at(Minecraft.getInstance(), 22, 0, 0));

        // Knife and Zeus through an invisible wall; the knife also without the wall, so the place is in reach
        put(steps, 100L, HOST, 0.5, 0, -3.31, 0, 10);
        put(steps, 100L, ENEMY, 0.5, 0, -1.69, 180, 0);
        steps.add(new Step(300L, client -> arenaSelect(client, KNIFE_SLOT)));
        mark(steps, "admin-knife-open");
        waitMark(steps, "botadmin-noted-open", 20_000L);
        steps.add(new Step(1_300L, client -> { aimAtOther(client, 1.2); log("swing " + KnifeGunClient.swing(KnifeGunClient.LIGHT)); }));
        mark(steps, "admin-knife-open-done");
        waitMark(steps, "botadmin-checked-open", 20_000L);
        steps.add(new Step(200L, client -> wall("barrier")));
        when(steps, "admin-wall", client -> "barrier".equals(at(client, 0, 1, -3)), 8_000L);
        steps.add(new Step(300L, client -> check("admin-the-wall-stands", "barrier".equals(at(client, 0, 1, -3)), at(client, 0, 1, -3))));
        mark(steps, "admin-knife-wall");
        waitMark(steps, "botadmin-noted-wall", 20_000L);
        steps.add(new Step(300L, client -> { aimAtOther(client, 1.2); log("swing " + KnifeGunClient.swing(KnifeGunClient.LIGHT)); }));
        mark(steps, "admin-knife-wall-done");
        waitMark(steps, "botadmin-checked-wall", 20_000L);
        steps.add(new Step(300L, client -> arenaSelect(client, Math.max(0, slotOf(client, ZEUS)))));
        mark(steps, "admin-zeus");
        waitMark(steps, "botadmin-noted-zeus", 20_000L);
        steps.add(new Step(1_600L, client -> { aimAtOther(client, 1.0); log("zeus " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot()); }));
        mark(steps, "admin-zeus-done");
        waitMark(steps, "botadmin-checked-zeus", 20_000L);
        steps.add(new Step(100L, client -> wall("air")));

        // Round 2: the site is where setsite put it, not where the draft had it
        phase(steps, 2, "LIVE", 90_000L);
        steps.add(new Step(300L, client -> check("admin-the-host-has-the-c4", carries(client), "")));
        // Inside of the old site, 17 blocks from the new one
        put(steps, 100L, HOST, 13.5, 0, -6.5, 0, 0);
        steps.add(new Step(800L, client -> arenaSelect(client, C4_SLOT)));
        steps.add(new Step(1_600L, client -> plant()));
        expect(steps, 5_000L, "admin-no-plant-at-the-old-site", () -> !CsgoMatchHudState.bombPlanted(), () -> "planted " + CsgoMatchHudState.bombPlanted());
        put(steps, 100L, HOST, 9.5, 0, 10.5, 0, 0);
        steps.add(new Step(1_000L, client -> arenaSelect(client, C4_SLOT)));
        steps.add(new Step(1_600L, client -> plant()));
        steps.add(new Step(6_000L, client -> check("admin-plant-at-the-site-set-by-command", CsgoMatchHudState.bombPlanted(), where(client))));
        say(steps, "admin-close-ends-the-match", "csgo admin close " + ROOM, "房间已强制关闭");
        when(steps, "admin-match1-over", client -> !matchActive(), 30_000L);
        mark(steps, "admin-match1-over");
        waitMark(steps, "botadmin-out1", 60_000L);

        // The map is as it was, and outside a match the same things do react
        fly(steps);
        put(steps, 300L, HOST, 0.5, 0, 0.5, 0, 0);
        steps.add(new Step(3_000L, client -> {
            List<String> now = blocksNow(client);
            int differ = 0;
            for (int i = 0; i < now.size(); i++) if (!now.get(i).equals(blocks.get(i))) { if (differ++ < 10) log("block changed: " + blocks.get(i) + " -> " + now.get(i)); }
            check("admin-no-block-of-the-map-changed", blocks.size() == now.size() && differ == 0, differ + " of " + now.size() + " differ");
        }));
        put(steps, 100L, HOST, -7.5, 0.1, 6.5, 0, 0);
        steps.add(new Step(1_500L, client -> check("admin-plate-is-pressed-outside-a-match", powered(client, -8, 0, 6), at(client, -8, 0, 6))));
        put(steps, 100L, HOST, -5.5, 0.1, 6.5, 0, 0);
        steps.add(new Step(1_500L, client -> check("admin-tripwire-trips-outside-a-match", powered(client, -6, 0, 6), at(client, -6, 0, 6))));
        put(steps, 100L, HOST, -9.5, 0, 5.0, 0, 30);
        steps.add(new Step(1_500L, client -> hit(client, false)));
        put(steps, 500L, HOST, -12.5, 0, 5.0, 0, 45);
        steps.add(new Step(1_500L, client -> hit(client, true)));
        steps.add(new Step(1_500L, client -> {
            ItemFrame frame = frame(client);
            check("admin-the-same-hit-breaks-a-stand-outside-a-match", stand(client) == null, "stand " + stand(client));
            check("admin-the-same-hit-empties-a-frame-outside-a-match", frame == null || frame.getItem().isEmpty(), "frame " + (frame == null ? "gone" : frame.getItem()));
        }));

        // Publishing the same map a second time moves the spawn
        fly(steps);
        say(steps, "admin-published-map-is-drafted-again", "csgo admin draft begin " + MAP, "草稿", MAP, "已创建");
        say(steps, "admin-old-spawn-is-cleared", "csgo admin draft spawn T clear", "已清空 T 出生点");
        draftAt(steps, "admin-new-spawn-is-added", -6.5, 0, -10.0, 0, "csgo admin draft spawn T", "T 出生点 +1（共 1");
        say(steps, "admin-published-a-second-time", "csgo admin draft publish", "已完整发布");
        say(steps, "admin-create-after-republish", "csgo admin create " + ROOM + " " + MAP + " 2 10", "房间已创建");
        act(steps, 1_000L, "join_t", ROOM);
        put(steps, 300L, HOST, 0.5, 0, 0.5, 0, 0);
        mark(steps, "admin-room2");
        waitMark(steps, "botadmin-ready2", 90_000L);
        act(steps, 500L, "ready", "");
        say(steps, "admin-second-match-starts", "csgo admin start " + ROOM, "比赛已开始");
        when(steps, "admin-match2-runs", client -> matchActive(), 30_000L);
        phase(steps, 1, "FREEZE", 60_000L);
        steps.add(new Step(2_000L, client -> check("admin-second-publish-is-played", stands(client, -6.5, -10.0), where(client))));
        steps.add(new Step(2_500L, client -> { plan = plan(); shot(client, "admin_first_map"); }));
        command(steps, 500L, "csgo admin close " + ROOM);
        when(steps, "admin-match2-over", client -> !matchActive(), 30_000L);
        mark(steps, "admin-match2-over");
        waitMark(steps, "botadmin-out2", 60_000L);

        // Another map in the same session: nothing of the first one is left on the screen
        say(steps, "admin-a-room-on-the-other-map", "csgo admin create " + OTHER + " selftest 2 10", "房间已创建");
        act(steps, 1_000L, "join_t", OTHER);
        mark(steps, "admin-other-room");
        waitMark(steps, "botadmin-other-ready", 90_000L);
        act(steps, 500L, "ready", "");
        say(steps, "admin-the-other-map-starts", "csgo admin start " + OTHER, "比赛已开始");
        when(steps, "admin-other-runs", client -> matchActive(), 30_000L);
        phase(steps, 1, "FREEZE", 60_000L);
        steps.add(new Step(4_500L, client -> {
            check("admin-the-radar-shows-the-other-map", !plan.equals("none") && !plan().equals("none") && !plan().substring(plan().indexOf(' ')).equals(plan.substring(plan.indexOf(' '))),
                    plan + " -> " + plan());
            check("admin-the-other-map-starts-at-nil", CsgoMatchHudState.tScore() + CsgoMatchHudState.ctScore() == 0 && CsgoMatchHudState.roundNumber() == 1, "round " + CsgoMatchHudState.roundNumber());
            shot(client, "admin_other_map");
        }));
        command(steps, 500L, "csgo admin close " + OTHER);
        when(steps, "admin-other-over", client -> !matchActive(), 30_000L);
        mark(steps, "admin-other-over");
        waitMark(steps, "botadmin-other-out", 60_000L);

        // Deleting a map with somebody waiting in its room
        say(steps, "admin-create-a-third-room", "csgo admin create " + ROOM + " " + MAP + " 2 10", "房间已创建");
        mark(steps, "admin-room3");
        waitMark(steps, "botadmin-joined3", 60_000L);
        say(steps, "admin-delete-map", "csgo admin delete " + MAP, "地图已删除");
        refresh(steps);
        expect(steps, 3_000L, "admin-deleted-map-is-not-listed", () -> entry(MAP, true) == null, TaczDevAdmin::listed);
        expect(steps, 100L, "admin-delete-closes-the-waiting-room", () -> entry(ROOM, false) == null, TaczDevAdmin::listed);
        mark(steps, "admin-deleted");
        say(steps, "admin-no-room-from-a-deleted-map", "csgo admin create adminlost " + MAP + " 2 10", "没有已发布的地图模板");
        steps.add(new Step(100L, client -> log("the copy that create made, after its map is gone: " + entry(ROOM, true))));
        say(steps, "admin-the-copy-went-with-its-map", "csgo admin delete " + ROOM, "找不到地图");
        say(steps, "admin-delete-nothing", "csgo admin delete " + MAP, "找不到地图");
        steps.add(new Step(500L, client -> {
            var server = client.player.connection;
            server.sendCommand(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", baseX - 8, baseY, baseZ + 6, baseX - 6, baseY + 3, baseZ + 9));
            server.sendCommand(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", baseX + 18, baseY, baseZ - 4, baseX + 26, baseY + 5, baseZ + 4));
            server.sendCommand(String.format(Locale.ROOT, "kill @e[type=!minecraft:player,x=%d,y=%d,z=%d,distance=..24]", baseX, baseY, baseZ));
        }));
        mark(steps, "admin-over");
        return steps;
    }

    /** The number of the picture, its corner, its size and the sites, or "none". */
    private static String plan() {
        Object painted = secret(com.tacz.guns.csgo.client.CsgoRadarMap.class, null, "painted");
        if (painted == null) return "none";
        var now = (com.tacz.guns.csgo.client.hud.RadarPlan) secret(painted.getClass(), painted, "plan");
        return secret(painted.getClass(), painted, "version") + " at " + now.x + " " + now.z + ", " + now.wide + " x " + now.deep + " " + now.sites;
    }

    private static void joinSteps(List<Step> steps, String side, String room, long wait, String mark) {
        waitMark(steps, mark, wait);
        sameBase(steps);
        act(steps, 1_000L, side, room);
    }

    private static void noteAndCheck(List<Step> steps, String mark, String noted, String done, String name) {
        waitMark(steps, mark, 200_000L);
        steps.add(new Step(300L, client -> health = client.player.getHealth()));
        mark(steps, noted);
        waitMark(steps, done, 30_000L);
        steps.add(new Step(1_200L, client -> check(name, client.player.getHealth() < health || client.player.isSpectator() || client.player.isDeadOrDying(),
                health + " -> " + client.player.getHealth())));
    }

    static List<Step> guestSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botadmin-online");
        joinSteps(steps, "join_ct", ROOM, 500_000L, "admin-room1");
        mark(steps, "botadmin-joined1");
        waitMark(steps, "admin-get-ready1", 60_000L);
        act(steps, 500L, "ready", "");
        mark(steps, "botadmin-ready1");
        waitMark(steps, "admin-match1", 90_000L);
        phase(steps, 1, "FREEZE", 60_000L);
        steps.add(new Step(2_000L, client -> check("admin-guest-stands-on-the-ct-spawn", stands(client, 0.5, 10.5) && CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()), where(client))));
        noteAndCheck(steps, "admin-knife-open", "botadmin-noted-open", "admin-knife-open-done", "admin-knife-reaches-from-there");
        mark(steps, "botadmin-checked-open");
        noteAndCheck(steps, "admin-knife-wall", "botadmin-noted-wall", "admin-knife-wall-done", "admin-knife-goes-through-an-invisible-wall");
        mark(steps, "botadmin-checked-wall");
        noteAndCheck(steps, "admin-zeus", "botadmin-noted-zeus", "admin-zeus-done", "admin-zeus-goes-through-an-invisible-wall");
        mark(steps, "botadmin-checked-zeus");
        waitMark(steps, "admin-match1-over", 200_000L);
        when(steps, "admin-guest-out1", client -> !matchActive(), 30_000L);
        steps.add(new Step(2_000L, client -> check("admin-guest-has-his-things-after-close", diamonds(client) == 7 && !client.player.isSpectator(), "diamonds " + diamonds(client))));
        mark(steps, "botadmin-out1");

        waitMark(steps, "admin-room2", 150_000L);
        act(steps, 1_000L, "join_ct", ROOM);
        act(steps, 2_000L, "ready", "");
        mark(steps, "botadmin-ready2");
        waitMark(steps, "admin-match2-over", 150_000L);
        when(steps, "admin-guest-out2", client -> !matchActive(), 30_000L);
        steps.add(new Step(2_000L, client -> { }));
        mark(steps, "botadmin-out2");

        waitMark(steps, "admin-other-room", 90_000L);
        act(steps, 1_000L, "join_ct", OTHER);
        act(steps, 2_000L, "ready", "");
        mark(steps, "botadmin-other-ready");
        waitMark(steps, "admin-other-over", 150_000L);
        when(steps, "admin-guest-other-out", client -> !matchActive(), 30_000L);
        steps.add(new Step(2_000L, client -> { }));
        mark(steps, "botadmin-other-out");

        waitMark(steps, "admin-room3", 90_000L);
        act(steps, 1_000L, "join_ct", ROOM);
        refresh(steps);
        steps.add(new Step(2_000L, client -> check("admin-guest-waits-in-the-room", entry(ROOM, false) != null && entry(ROOM, false).member(), listed())));
        mark(steps, "botadmin-joined3");
        waitMark(steps, "admin-deleted", 60_000L);
        refresh(steps);
        steps.add(new Step(2_500L, client -> check("admin-deleting-the-map-costs-the-waiting-player-nothing",
                entry(ROOM, false) == null && diamonds(client) == 7 && !client.player.isSpectator(), "diamonds " + diamonds(client) + " " + listed())));
        waitMark(steps, "admin-over", 90_000L);
        return steps;
    }

    private static String block(int x, int y, int z, String kind) {
        return "setblock " + (baseX + x) + " " + (baseY + y) + " " + (baseZ + z) + " minecraft:" + kind;
    }

    private static void wall(String kind) {
        consoleNow(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:%s", baseX - 3, baseY, baseZ - 3, baseX + 3, baseY + 2, baseZ - 3, kind));
    }

    private static BlockState state(Minecraft client, int x, int y, int z) { return client.level.getBlockState(new BlockPos(baseX + x, baseY + y, baseZ + z)); }

    private static String at(Minecraft client, int x, int y, int z) { return BuiltInRegistries.BLOCK.getKey(state(client, x, y, z).getBlock()).getPath(); }

    private static boolean powered(Minecraft client, int x, int y, int z) {
        BlockState state = state(client, x, y, z);
        return state.hasProperty(BlockStateProperties.POWERED) && state.getValue(BlockStateProperties.POWERED);
    }

    private static List<String> blocksNow(Minecraft client) {
        List<String> all = new ArrayList<>();
        for (int x = -16; x <= 16; x++) for (int y = -1; y <= 9; y++) for (int z = -16; z <= 16; z++) all.add(x + " " + y + " " + z + " " + state(client, x, y, z));
        return all;
    }

    private static ArmorStand stand(Minecraft client) {
        for (Entity entity : client.level.entitiesForRendering()) {
            if (entity instanceof ArmorStand stand && !stand.isRemoved() && stand.isAlive() && Math.hypot(stand.getX() - baseX + 9.5, stand.getZ() - baseZ - 6.5) < 1.0) return stand;
        }
        return null;
    }

    private static ItemFrame frame(Minecraft client) {
        for (Entity entity : client.level.entitiesForRendering()) {
            if (entity instanceof ItemFrame frame && !frame.isRemoved() && Math.hypot(frame.getX() - baseX + 12.5, frame.getZ() - baseZ - 6.5) < 1.0) return frame;
        }
        return null;
    }

    /** As the game does it and as a client without our mod would. */
    private static void hit(Minecraft client, boolean frame) {
        Entity entity = frame ? frame(client) : stand(client);
        check("admin-there-is-something-to-hit-" + (frame ? "frame" : "stand"), entity != null && entity.distanceTo(client.player) < 3.0f,
                entity == null ? "none" : "distance " + entity.distanceTo(client.player));
        if (entity == null) return;
        client.player.connection.send(new net.minecraft.network.protocol.game.ServerboundAttackPacket(entity.getId()));
    }

    private static void plant() {
        com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.compat.lrtactical.ClientMessageBombPlant(0));
    }

    // ══ set 2: stakes and backups ══

    static List<Step> moneyHostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        command(steps, 700L, "csgo admin delete " + ROOM);
        waitMark(steps, "botadmin2-online", 400_000L);
        console(steps, 200L, "gamemode survival " + ENEMY);
        console(steps, 300L, "clear " + ENEMY);
        console(steps, 300L, "give " + ENEMY + " minecraft:diamond 7");
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|5|100|false|false|true|selftest");
        act(steps, 1_500L, "team_t", "");
        mark(steps, "admin2-room");
        waitMark(steps, "botadmin2-joined", 90_000L);
        act(steps, 500L, "ready", "");
        say(steps, "admin-start-command-wants-the-stakes-confirmed", "csgo admin start " + ROOM, "必须先确认押注");
        expect(steps, 2_000L, "admin-no-match-without-stakes", () -> !matchActive(), () -> "match " + matchActive());
        act(steps, 500L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        mark(steps, "admin2-confirm");
        waitMark(steps, "botadmin2-confirmed", 60_000L);
        say(steps, "admin-staked-match-starts-by-command", "csgo admin start " + ROOM, "比赛已开始");
        when(steps, "admin2-match-runs", client -> matchActive(), 30_000L);
        phase(steps, 1, "LIVE", 90_000L);
        say(steps, "admin-stake-list-answers", "csgo admin stake " + ROOM + " list", "押注状态");
        steps.add(new Step(100L, client -> {
            long locked = lines().stream().map(String::valueOf).filter(text -> text.contains("100") && text.contains("LOCKED")).count();
            check("admin-stake-list-shows-both-locked", locked == 2 && line(client.player.getUUID().toString(), "LOCKED"), locked + " " + lines());
        }));
        say(steps, "admin-approve-finds-nothing-to-review", "csgo admin stake " + ROOM + " approve", "没有等待审核的押注");
        say(steps, "admin-approve-leaves-the-stakes-locked", "csgo admin stake " + ROOM + " list", "LOCKED");
        expect(steps, 100L, "admin-approve-settles-nothing", () -> lines().stream().map(String::valueOf).filter(text -> text.contains("LOCKED")).count() == 2 && matchActive(),
                () -> String.valueOf(lines()));

        // Nothing is written over the things of somebody who plays
        mark(steps, "admin2-live");
        waitMark(steps, "botadmin2-in-match", 30_000L);
        say(steps, "admin-backup-restore-refused-in-a-match", "csgo admin backup restore " + ENEMY + " 1", "拒绝覆盖背包");
        say(steps, "admin-restore-refused-in-a-match", "csgo admin restore " + ENEMY, "拒绝覆盖背包");
        say(steps, "admin-restores-lists-who-plays", "csgo admin restores", ENEMY, "match=");
        mark(steps, "admin2-refused");
        waitMark(steps, "botadmin2-kept", 30_000L);
        command(steps, 500L, "csgo admin close " + ROOM);
        when(steps, "admin2-match-over", client -> !matchActive(), 30_000L);
        mark(steps, "admin2-closed");

        // The things from before the match, once more, from the backup
        waitMark(steps, "botadmin2-emptied", 60_000L);
        say(steps, "admin-backup-list-shows-a-record", "csgo admin backup list " + ENEMY, "#1");
        say(steps, "admin-backup-restore-answers", "csgo admin backup restore " + ENEMY + " 1", "覆盖到当前背包");
        mark(steps, "admin2-restored");
        waitMark(steps, "botadmin2-has-them", 30_000L);

        // Somebody who lost the line while the room was closed
        steps.add(new Step(3_000L, client -> { }));
        act(steps, 500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|5|0|false|false|true|selftest");
        act(steps, 1_500L, "team_t", "");
        mark(steps, "admin2-room-again");
        waitMark(steps, "botadmin2-ready-again", 90_000L);
        act(steps, 500L, "ready", "");
        say(steps, "admin-match-for-the-one-who-leaves", "csgo admin start " + ROOM, "比赛已开始");
        when(steps, "admin2-second-runs", client -> matchActive(), 30_000L);
        phase(steps, 1, "LIVE", 90_000L);
        mark(steps, "admin2-unplug");
        waitMark(steps, "botadmin2-going", 30_000L);
        command(steps, 4_000L, "csgo admin close " + ROOM);
        steps.add(new Step(5_000L, client -> { }));
        say(steps, "admin-restores-lists-the-one-offline", "csgo admin restores", ENEMY, "match=");
        say(steps, "admin-restore-marks-the-one-offline", "csgo admin restore " + ENEMY, "已标记为下次登录时恢复");
        waitMark(steps, "botadmin2-back", 120_000L);
        steps.add(new Step(3_000L, client -> { }));
        steps.add(new Step(500L, client -> { forget(); client.player.connection.sendCommand("csgo admin restores"); }));
        expect(steps, 2_000L, "admin-restores-is-clean-afterwards", () -> !line(ENEMY, "match=") && (line("待恢复记录") || line("没有待恢复的背包记录")), () -> String.valueOf(lines()));
        mark(steps, "admin2-over");
        return steps;
    }

    static List<Step> moneyGuestSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botadmin2-online");
        joinSteps(steps, "join_ct", ROOM, 500_000L, "admin2-room");
        act(steps, 2_000L, "ready", "");
        mark(steps, "botadmin2-joined");
        waitMark(steps, "admin2-confirm", 60_000L);
        act(steps, 500L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        mark(steps, "botadmin2-confirmed");
        waitMark(steps, "admin2-live", 150_000L);
        steps.add(new Step(300L, client -> check("admin-guest-plays-without-his-diamonds", matchActive() && diamonds(client) == 0, "diamonds " + diamonds(client))));
        mark(steps, "botadmin2-in-match");
        waitMark(steps, "admin2-refused", 60_000L);
        steps.add(new Step(1_500L, client -> check("admin-refused-restore-changes-nothing",
                matchActive() && diamonds(client) == 0 && !client.player.getInventory().getItem(KNIFE_SLOT).isEmpty(), "diamonds " + diamonds(client))));
        mark(steps, "botadmin2-kept");
        waitMark(steps, "admin2-closed", 60_000L);
        when(steps, "admin2-guest-out", client -> !matchActive(), 30_000L);
        steps.add(new Step(2_500L, client -> check("admin-guest-has-his-things-after-the-staked-close", diamonds(client) == 7, "diamonds " + diamonds(client))));
        console(steps, 500L, "clear " + ENEMY);
        steps.add(new Step(2_000L, client -> check("admin-guest-has-lost-his-things", diamonds(client) == 0, "diamonds " + diamonds(client))));
        mark(steps, "botadmin2-emptied");
        waitMark(steps, "admin2-restored", 60_000L);
        steps.add(new Step(2_000L, client -> check("admin-backup-brings-the-things-back", diamonds(client) == 7, "diamonds " + diamonds(client))));
        mark(steps, "botadmin2-has-them");
        waitMark(steps, "admin2-room-again", 90_000L);
        act(steps, 1_000L, "join_ct", ROOM);
        act(steps, 2_000L, "ready", "");
        mark(steps, "botadmin2-ready-again");
        waitMark(steps, "admin2-unplug", 150_000L);
        mark(steps, "botadmin2-going");
        goOffline(steps, true, 40_000L);
        steps.add(new Step(10_000L, client -> check("admin-offline-player-comes-back-with-his-things",
                !matchActive() && diamonds(client) == 7 && client.player.getInventory().getItem(KNIFE_SLOT).isEmpty(), "diamonds " + diamonds(client))));
        mark(steps, "botadmin2-back");
        waitMark(steps, "admin2-over", 90_000L);
        return steps;
    }

    // ══ set 3: a map without a spectator point ══

    static List<Step> viewHostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        command(steps, 700L, "csgo admin delete " + ROOM);
        command(steps, 700L, "csgo admin delete " + BLIND);
        fly(steps);
        command(steps, 700L, "csgo admin draft discard");
        command(steps, 700L, "csgo admin draft begin " + BLIND);
        draftAt(steps, "", -16, -2, -16, 0, "csgo admin draft bounds min");
        draftAt(steps, "", 16, 30, 16, 0, "csgo admin draft bounds max");
        draftAt(steps, "", 0.5, 0, -10.0, 0, "csgo admin draft spawn T");
        draftAt(steps, "", 0.5, 0, 10.5, 180, "csgo admin draft spawn CT");
        rest(steps, false);
        command(steps, 700L, "csgo admin draft timings 12 70 40");
        say(steps, "admin-publishes-without-a-spectator-point", "csgo admin draft publish", "已完整发布");
        for (String who : new String[]{"mateadmin3", "botadmin3"}) waitMark(steps, who + "-online", 400_000L);
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|5|0|false|true|true|" + BLIND);
        act(steps, 1_500L, "team_t", "");
        mark(steps, "admin3-room");
        for (String who : new String[]{"mateadmin3", "botadmin3"}) waitMark(steps, who + "-ready", 90_000L);
        act(steps, 500L, "ready", "");
        say(steps, "admin-match-on-the-map-without-a-spectator-point", "csgo admin start " + ROOM, "比赛已开始");
        when(steps, "admin3-runs", client -> matchActive(), 30_000L);
        phase(steps, 1, "LIVE", 90_000L);
        console(steps, 1_500L, "kill " + HOST);
        steps.add(new Step(6_000L, client -> {
            Entity camera = client.getCameraEntity();
            check("admin-dead-looks-through-the-mate", client.player.isSpectator() && camera != null && camera != client.player && MATE.equals(camera.getScoreboardName()) && inside(camera),
                    "spectator " + client.player.isSpectator() + ", camera " + (camera == null ? "none" : camera.getScoreboardName() + " " + camera.position()));
        }));
        console(steps, 500L, "kill " + MATE);
        steps.add(new Step(2_000L, client -> check("admin-dead-with-nobody-left-stays-in-the-map", client.player.isSpectator() && inside(client.getCameraEntity()),
                "camera " + client.getCameraEntity().getScoreboardName() + " " + client.getCameraEntity().position())));
        phase(steps, 2, "LIVE", 90_000L);
        mark(steps, "admin3-watch");
        waitMark(steps, "mateadmin3-watched", 60_000L);
        command(steps, 500L, "csgo admin close " + ROOM);
        when(steps, "admin3-over", client -> !matchActive(), 30_000L);
        say(steps, "admin-delete-the-map-without-a-spectator-point", "csgo admin delete " + BLIND, "地图已删除");
        mark(steps, "admin3-over");
        return steps;
    }

    private static void viewJoin(List<Step> steps, String role, String side) {
        mark(steps, role + "-online");
        joinSteps(steps, side, ROOM, 500_000L, "admin3-room");
        act(steps, 3_000L, "ready", "");
        mark(steps, role + "-ready");
    }

    static List<Step> viewMateSteps() {
        List<Step> steps = new ArrayList<>();
        viewJoin(steps, "mateadmin3", "join_t");
        waitMark(steps, "admin3-watch", 250_000L);
        command(steps, 500L, "csgo leave");
        when(steps, "admin3-mate-out", client -> !matchActive(), 20_000L);
        act(steps, 2_000L, "spectate", ROOM);
        steps.add(new Step(6_000L, client -> {
            Entity camera = client.getCameraEntity();
            check("admin-watcher-sees-a-player-inside-the-map", client.player.isSpectator() && camera != null && camera != client.player
                            && (HOST.equals(camera.getScoreboardName()) || ENEMY.equals(camera.getScoreboardName())) && inside(camera),
                    "spectator " + client.player.isSpectator() + ", camera " + (camera == null ? "none" : camera.getScoreboardName() + " " + camera.position()));
        }));
        mark(steps, "mateadmin3-watched");
        waitMark(steps, "admin3-over", 90_000L);
        return steps;
    }

    static List<Step> viewEnemySteps() {
        List<Step> steps = new ArrayList<>();
        viewJoin(steps, "botadmin3", "join_ct");
        waitMark(steps, "admin3-over", 500_000L);
        return steps;
    }
}
