package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.gui.GunRefitScreen;
import com.tacz.guns.client.gui.overlay.GunHudOverlay;
import com.tacz.guns.client.input.RefitKey;
import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.client.util.ProxyGunRebuilder;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoBuyGroups;
import com.tacz.guns.csgo.client.CsgoBuyScreen;
import com.tacz.guns.csgo.client.CsgoBuySkins;
import com.tacz.guns.csgo.client.CsgoMatchDetails;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoNametagHider;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.ShopLayout;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * The shop, the equipment, what is dropped and the keys of a match. Roles shop (CT), mateshop1 (CT) and botshop (T) in a
 * defusal room of three rounds; roles shop2 (T) and botshop2 (CT) buy and shoot every gun in a team deathmatch.
 */
final class TaczDevShop {
    private static final String ROOM = "shoproom";
    private static final String HOST = "TaczSelfCheck";
    private static final String MATE = TaczDevSelfCheck.mate("mateshop1");
    private static final String ENEMY = "TaczBot";

    private static final String AK = "cs2_wt:ak47";
    private static final String M4 = "cs2_wt:m4a1";
    private static final String P250 = "lradd:p250";
    private static final String DEAGLE = "cs2_wt:deagle";
    private static final String HE = "lrtactical:m67";
    private static final String FLASH = "lrtactical:flash_grenade";
    private static final String SMOKE = "lrtactical:smoke_grenade";
    private static final String DECOY = "lrtactical:decoy_grenade";
    private static final String ZEUS = "x27:zeusx27";
    private static final String KIT = "DEFUSE_KIT";

    private static long since;
    private static int money;
    private static String inventory = "";
    private static int ammo;
    private static int reserve;
    private static float health;
    private static double outside;
    private static List<String> onGround = List.of();
    private static String chosenSkin = "";

    private TaczDevShop() {}

    // ── Small helpers ──

    private static void key(String name) {
        KeyMapping.click(InputConstants.getKey("key.keyboard." + name));
    }

    private static void press(Minecraft client, int code) {
        TaczDevFire.system(client, code, TaczKeys.PRESS, 0);
        TaczDevFire.system(client, code, TaczKeys.RELEASE, 0);
    }

    private static void press(Minecraft client, KeyMapping mapping) { press(client, KeyMappingHelper.getBoundKeyOf(mapping).getValue()); }

    private static String idOf(ItemStack proxy) {
        if (proxy.isEmpty()) return "";
        ItemStack stack = ProxyGunRebuilder.tryRebuild(proxy);
        return stack.getItem() instanceof IGun gun ? gun.getGunId(stack).toString()
                : stack.getItem() instanceof ThrowableCompatItem item ? String.valueOf(item.getThrowableId(stack)) : stack.getItem().toString();
    }

    /** The hotbar place of a gun or grenade, -1 without it. */
    private static int slotOf(Minecraft client, String id) {
        for (int i = 0; i < 9; i++) if (id.equals(idOf(client.player.getInventory().getItem(i)))) return i;
        return -1;
    }

    private static int count(Minecraft client, String id) {
        int sum = 0;
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
            ItemStack stack = client.player.getInventory().getItem(i);
            if (id.equals(idOf(stack))) sum += stack.getCount();
        }
        return sum;
    }

    private static boolean hasKit(Minecraft client) { return client.player.getInventory().contains(stack -> stack.is(Items.SHEARS)); }

    /** Hotbar and armor, without spare ammo. */
    private static String carried(Minecraft client) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = client.player.getInventory().getItem(i);
            if (!stack.isEmpty()) text.append(i + 1).append('=').append(idOf(stack)).append('x').append(stack.getCount()).append(' ');
        }
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.CHEST, EquipmentSlot.HEAD}) {
            if (!client.player.getItemBySlot(slot).isEmpty()) text.append(slot.getName()).append(' ');
        }
        return text.toString();
    }

    private static List<ItemEntity> lying(Minecraft client) {
        return client.level.getEntitiesOfClass(ItemEntity.class, client.player.getBoundingBox().inflate(64.0));
    }

    private static List<ItemEntity> lying(Minecraft client, String id) {
        return lying(client).stream().filter(item -> idOf(item.getItem()).equals(id)).toList();
    }

    private static List<String> items(Minecraft client) {
        return lying(client).stream().map(item -> idOf(item.getItem()) + "x" + item.getItem().getCount()).sorted().toList();
    }

    private static List<ItemEntity> kits(Minecraft client) {
        return lying(client).stream().filter(item -> item.getItem().is(Items.SHEARS)).toList();
    }

    /** Waits for something that is only tested: after the time it goes on, and the action says what it found. */
    private static void within(List<Step> steps, String label, Predicate<Minecraft> done, long most, Consumer<Minecraft> then) {
        steps.add(new Step(0L, client -> since = System.currentTimeMillis()));
        steps.add(new Step(0L, then, label, client -> done.test(client) || System.currentTimeMillis() - since > most, most + 15_000L, null));
    }

    private static void remember(Minecraft client) {
        money = CsgoBuyClientState.balance();
        inventory = carried(client);
        CsgoBuyClientState.message("");
    }

    private static String state(Minecraft client) {
        return "'" + CsgoBuyClientState.message() + "', $" + money + " -> $" + CsgoBuyClientState.balance() + ", " + inventory + "-> " + carried(client);
    }

    /** An action the server has to turn down: its answer says why, and neither money nor things change. */
    private static void refused(List<Step> steps, String name, String action, String value, String why) {
        steps.add(new Step(500L, client -> { remember(client); arenaAction(action, value); }));
        within(steps, name, client -> CsgoBuyClientState.message().contains(why), 3_000L, client -> check(name,
                CsgoBuyClientState.message().contains(why) && CsgoBuyClientState.balance() == money && carried(client).equals(inventory), state(client)));
    }

    private static void bought(List<Step> steps, String name, String id, int price) {
        steps.add(new Step(500L, client -> { remember(client); arenaAction("buy_item", id); }));
        within(steps, name, client -> CsgoBuyClientState.message().contains("购买成功"), 3_000L, client -> check(name,
                CsgoBuyClientState.message().contains("购买成功") && money - CsgoBuyClientState.balance() == price, state(client)));
    }

    private static void refresh(List<Step> steps, long delay) {
        steps.add(new Step(delay, client -> arenaAction("buy", "refresh")));
    }

    private static CsgoBuyClientState.Entry entry(String id) {
        return CsgoBuyClientState.entries().stream().filter(entry -> entry.id().equals(id)).findFirst().orElse(null);
    }

    private static String nameOfEntry(String id) {
        var entry = entry(id);
        return entry == null ? "not listed" : entry.name();
    }

    private static void put(List<Step> steps, long delay, String who, double x, double y, double z, int yaw) {
        steps.add(new Step(delay, client -> consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d 0", who, baseX + x, baseY + y, baseZ + z, yaw))));
    }

    /** Q with what lies at this hotbar place. */
    private static void throwAway(List<Step> steps, java.util.function.ToIntFunction<Minecraft> place, float yaw) {
        steps.add(new Step(400L, client -> {
            int slot = place.applyAsInt(client);
            if (slot >= 0) arenaSelect(client, slot);
            client.player.setYRot(yaw);
            client.player.setXRot(0.0f);
        }));
        steps.add(new Step(600L, client -> key("q")));
        steps.add(new Step(600L, client -> { }));
    }

    private static int shearsAt(Minecraft client) {
        for (int i = 0; i < 9; i++) if (client.player.getInventory().getItem(i).is(Items.SHEARS)) return i;
        return -1;
    }

    private static void numberKey(List<Step> steps, int number, String id, String name) {
        steps.add(new Step(400L, client -> arenaSelect(client, 2)));
        steps.add(new Step(400L, client -> KeyMapping.click(KeyMappingHelper.getBoundKeyOf(client.options.keyHotbarSlots[number - 1]))));
        steps.add(new Step(400L, client -> {
            String held = idOf(client.player.getMainHandItem());
            check(name, held.equals(id), "held " + held + " of " + carried(client));
        }));
    }

    private static CsgoBuyScreen shop(Minecraft client) {
        return TaczClientAccess.screen(client) instanceof CsgoBuyScreen screen ? screen : null;
    }

    private static int chosen(Minecraft client) {
        var screen = shop(client);
        return screen == null ? -2 : (int) secret(CsgoBuyScreen.class, screen, "chosen");
    }

    /** The card of the Deagle: its column, its place in it, and the skins behind it. */
    private static CsgoBuyGroups.Group card;
    private static int column = -1;
    private static int row = -1;

    private static boolean findCard(Minecraft client) {
        card = null;
        column = row = -1;
        var screen = shop(client);
        if (screen == null) return false;
        List<?> columns = (List<?>) secret(CsgoBuyScreen.class, screen, "columns");
        for (int i = 0; i < columns.size(); i++) {
            List<?> cards = (List<?>) columns.get(i);
            for (int k = 0; k < cards.size(); k++) {
                var group = (CsgoBuyGroups.Group) cards.get(k);
                if (group.find(DEAGLE) == null) continue;
                card = group;
                column = i;
                row = k;
                return true;
            }
        }
        return false;
    }

    private static void hover(Minecraft client) {
        if (!findCard(client)) return;
        ShopLayout at = (ShopLayout) secret(CsgoBuyScreen.class, shop(client), "at");
        Rect r = at.card(column, row);
        var window = client.getWindow();
        TaczDevUiScreens.mouse(client, (r.x() + r.w() / 2.0) / window.getWidth(), (r.y() + r.h() / 2.0) / window.getHeight());
    }

    private static String skin() {
        var skins = (CsgoBuySkins) secret(CsgoBuyScreen.class, null, "skins");
        return skins == null || card == null ? "" : String.valueOf(skins.get(card.key()));
    }

    /** The skin the card shows now. */
    private static String shownSkin() {
        return card == null ? "" : card.shown(skin(), CsgoBuyClientState::refund).id();
    }

    private static String after(String id, int by) {
        var from = card == null ? null : card.find(id);
        return from == null ? "no card" : card.step(from, by).id();
    }

    private static void openShop(List<Step> steps, String name) {
        steps.add(new Step(400L, client -> press(client, TaczKeys.code("key.keyboard.b"))));
        steps.add(new Step(600L, client -> {
            check(name, shop(client) != null, String.valueOf(TaczClientAccess.screen(client)));
            if (shop(client) == null) TaczClientAccess.setScreen(client, new CsgoBuyScreen());
        }));
        steps.add(new Step(800L, client -> { }));
    }

    // ── The defusal room ──

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        command(steps, 500L, "gamemode survival");
        waitMark(steps, "mateshop1-online", 400_000L);
        waitMark(steps, "botshop-online", 400_000L);
        // Behind the player before the match: the match has to bring him back
        steps.add(new Step(500L, client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK)));
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|13|0|false|true|true|selftest");
        act(steps, 1_500L, "team_ct", "");
        openRules(steps);
        ruleClicks(steps, "起始金钱", true, true, 16);
        ruleClicks(steps, "准备时间", true, true, 5);
        steps.add(new Step(1_700L, client -> client.player.closeContainer()));
        mark(steps, "shop-room");
        waitMark(steps, "mateshop1-ready", 90_000L);
        waitMark(steps, "botshop-ready", 90_000L);

        firstFreeze(steps);
        firstLive(steps);
        secondRound(steps);
        thirdRound(steps);

        mark(steps, "shop-end");
        command(steps, 500L, "csgo admin close " + ROOM);
        steps.add(new Step(2_000L, client -> { }, "shop-over", client -> !CsgoNametagHider.matchActive(), 40_000L, null));
        afterTheMatch(steps);
        return steps;
    }

    private static void firstFreeze(List<Step> steps) {
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        refresh(steps, 1_500L);
        steps.add(new Step(1_000L, client -> {
            check("shop-ct-list-has-no-terrorist-things", entry(M4) != null && entry(KIT) != null && entry(AK) == null && entry("cs2_wt:mac10") == null,
                    "m4a1 " + nameOfEntry(M4) + ", kit " + nameOfEntry(KIT) + ", ak47 " + nameOfEntry(AK));
            check("shop-ct-knife-name", "保卫者默认小刀".equals(nameOfEntry("cs2knife:ct_knife")), nameOfEntry("cs2knife:ct_knife"));
            check("shop-camera-comes-back-to-first-person", client.options.getCameraType() == CameraType.FIRST_PERSON, String.valueOf(client.options.getCameraType()));
            press(client, client.options.keyTogglePerspective);
        }));
        steps.add(new Step(600L, client -> check("shop-no-third-person-in-a-match", client.options.getCameraType() == CameraType.FIRST_PERSON, String.valueOf(client.options.getCameraType()))));
        refused(steps, "shop-ct-cannot-buy-an-ak", "buy_item", AK, "TEAM_RESTRICTED");

        // The knife stays, by the key and by the bare packet
        steps.add(new Step(300L, client -> arenaSelect(client, 2)));
        steps.add(new Step(1_000L, client -> { inventory = idOf(client.player.getInventory().getItem(2)); key("q"); }));
        steps.add(new Step(1_000L, client -> check("shop-q-keeps-the-knife", inventory.startsWith("cs2knife:") && idOf(client.player.getInventory().getItem(2)).equals(inventory)
                && client.player.getInventory().getSelectedSlot() == 2 && lying(client).stream().noneMatch(item -> idOf(item.getItem()).startsWith("cs2knife:")),
                "slot 3 " + idOf(client.player.getInventory().getItem(2)) + ", on the ground " + items(client))));
        steps.add(new Step(100L, client -> client.player.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS,
                net.minecraft.core.BlockPos.ZERO, net.minecraft.core.Direction.DOWN))));
        steps.add(new Step(1_200L, client -> check("shop-the-server-keeps-the-knife", idOf(client.player.getInventory().getItem(2)).equals(inventory)
                && lying(client).stream().noneMatch(item -> idOf(item.getItem()).startsWith("cs2knife:")),
                "slot 3 " + idOf(client.player.getInventory().getItem(2)) + ", on the ground " + items(client))));

        // The key that takes the parts off a gun
        steps.add(new Step(300L, client -> arenaSelect(client, 1)));
        steps.add(new Step(1_200L, client -> {
            inventory = idOf(client.player.getMainHandItem());
            press(client, RefitKey.REFIT_KEY);
        }));
        steps.add(new Step(700L, client -> check("shop-refit-key-does-nothing-in-a-match", IGun.getIGunOrNull(client.player.getMainHandItem()) != null && TaczClientAccess.screen(client) == null,
                inventory + ", screen " + TaczClientAccess.screen(client))));

        // Number keys
        bought(steps, "shop-bought-the-m4", M4, 2900);
        bought(steps, "shop-bought-the-he", HE, 300);
        bought(steps, "shop-bought-a-flash", FLASH, 200);
        bought(steps, "shop-bought-a-second-flash", FLASH, 200);
        numberKey(steps, 6, HE, "shop-key-6-brings-the-he");
        numberKey(steps, 7, FLASH, "shop-key-7-brings-the-flash");
        numberKey(steps, 1, M4, "shop-key-1-brings-the-primary");

        // Two equal grenades on one spot are both taken up
        throwAway(steps, client -> slotOf(client, FLASH), 90.0f);
        steps.add(new Step(100L, client -> key("q")));
        steps.add(new Step(3_000L, client -> {
            var two = lying(client, FLASH);
            check("shop-two-flashes-lie-on-each-other", two.size() == 2 && two.get(0).getItem().getCount() == 1 && two.get(1).getItem().getCount() == 1
                    && two.get(0).distanceTo(two.get(1)) < 1.2f && count(client, FLASH) == 0, two.size() + " lie, " + items(client) + ", carried " + count(client, FLASH));
            if (!two.isEmpty()) consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 0", HOST, two.get(0).getX(), two.get(0).getY(), two.get(0).getZ()));
        }));
        within(steps, "shop-took-the-flashes", client -> count(client, FLASH) == 2, 5_000L, client -> check("shop-both-flashes-are-taken-up",
                count(client, FLASH) == 2 && lying(client, FLASH).isEmpty(), "carried " + count(client, FLASH) + ", on the ground " + items(client)));
        put(steps, 200L, HOST, 0.5, 8.0, 2.3, 180);
        steps.add(new Step(800L, client -> arenaSelect(client, 0)));
    }

    private static void firstLive(List<Step> steps) {
        steps.add(waitPhase(1, "LIVE", 90_000L));
        refresh(steps, 300L);
        steps.add(new Step(700L, client -> {
            check("shop-unfired-gun-can-be-given-back", CsgoBuyClientState.refund(M4) == 2900, "refund " + CsgoBuyClientState.refund(M4));
            arenaSelect(client, 0);
            client.player.setYRot(180.0f);
            client.player.setXRot(-45.0f);
        }));
        steps.add(new Step(300L, client -> { ammo = heldRounds(client); IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot(); }));
        refresh(steps, 700L);
        steps.add(new Step(700L, client -> check("shop-fired-gun-has-no-refund", heldRounds(client) < ammo && CsgoBuyClientState.refund(M4) <= 0,
                ammo + " -> " + heldRounds(client) + " rounds, refund " + CsgoBuyClientState.refund(M4))));
        refused(steps, "shop-fired-gun-cannot-be-sold", "sell_item", M4, "只能退");

        // In the spawn within the buy time, then far from it, then back
        bought(steps, "shop-buys-in-the-spawn-while-the-round-runs", "KEVLAR", 650);
        steps.add(new Step(500L, client -> { remember(client); arenaAction("sell_item", "KEVLAR"); }));
        within(steps, "shop-sold-the-vest", client -> CsgoBuyClientState.message().contains("已退货"), 3_000L, client -> check("shop-unused-thing-is-sold-while-the-round-runs",
                CsgoBuyClientState.balance() - money == 650 && client.player.getItemBySlot(EquipmentSlot.CHEST).isEmpty(), state(client)));
        put(steps, 100L, HOST, 14.5, 0.0, 2.5, 90);
        refresh(steps, 800L);
        steps.add(new Step(700L, client -> check("shop-closed-away-from-the-spawn", !CsgoBuyClientState.canBuy(), "canBuy " + CsgoBuyClientState.canBuy())));
        refused(steps, "shop-no-buying-away-from-the-spawn", "buy_item", SMOKE, "NOT_IN_BUYZONE");
        put(steps, 100L, HOST, 0.5, 8.0, 2.3, 180);
        steps.add(new Step(700L, client -> { }));
        bought(steps, "shop-buys-again-back-in-the-spawn", SMOKE, 300);
        within(steps, "shop-buy-time-over", client -> live(1) && CsgoMatchDetails.buySecondsLeft("LIVE", CsgoMatchHudState.secondsLeft()) == 0, 45_000L,
                client -> log("buy time left " + CsgoMatchDetails.buySecondsLeft("LIVE", CsgoMatchHudState.secondsLeft())));
        refresh(steps, 1_500L);
        steps.add(new Step(700L, client -> check("shop-closed-after-the-buy-time", !CsgoBuyClientState.canBuy(), "canBuy " + CsgoBuyClientState.canBuy())));
        refused(steps, "shop-no-buying-after-the-buy-time", "buy_item", "KEVLAR", "NOT_FREEZE");
        refused(steps, "shop-no-selling-after-the-buy-time", "sell_item", SMOKE, "只能退");
        console(steps, 300L, "kill @a");
    }

    private static void secondRound(List<Step> steps) {
        steps.add(waitPhase(2, "FREEZE", 90_000L));
        refresh(steps, 1_500L);

        // Skins by the wheel and the arrows, remembered, and bought with the number keys
        openShop(steps, "shop-b-opens-the-shop");
        steps.add(new Step(100L, TaczDevShop::hover));
        steps.add(new Step(500L, client -> {
            chosenSkin = shownSkin();
            shop(client).mouseScrolled(0.0, 0.0, 0.0, -1.0);
        }));
        steps.add(new Step(500L, client -> {
            check("shop-wheel-changes-the-skin", card != null && card.skins().size() > 1 && skin().equals(after(chosenSkin, 1)), chosenSkin + " -> " + skin());
            chosenSkin = shownSkin();
        }));
        steps.add(new Step(100L, client -> shop(client).press(card.key() + " >", false)));
        steps.add(new Step(500L, client -> {
            check("shop-right-arrow-changes-the-skin", skin().equals(after(chosenSkin, 1)), chosenSkin + " -> " + skin());
            chosenSkin = shownSkin();
        }));
        steps.add(new Step(100L, client -> shop(client).press(card.key() + " <", false)));
        steps.add(new Step(500L, client -> {
            check("shop-left-arrow-goes-back", skin().equals(after(chosenSkin, -1)), chosenSkin + " -> " + skin());
            // Not the plain one, so that a forgotten choice shows
            if (skin().equals(DEAGLE)) shop(client).press(card.key() + " >", false);
        }));
        steps.add(new Step(500L, client -> { chosenSkin = skin(); shot(client, "shop_skin"); TaczClientAccess.setScreen(client, null); }));
        steps.add(new Step(500L, client -> {
            String file;
            try {
                file = Files.readString(Path.of("config/csgo_buy_skins.json"));
            } catch (IOException error) {
                file = error.toString();
            }
            check("shop-skin-is-written-down", !chosenSkin.equals(DEAGLE) && file.contains("\"" + chosenSkin + "\""), chosenSkin + " in " + file);
        }));
        openShop(steps, "shop-b-opens-it-again");
        // 0 and Backspace take the chosen column back
        steps.add(new Step(100L, client -> { findCard(client); press(client, TaczKeys.code("key.keyboard." + (column + 1))); }));
        steps.add(new Step(400L, client -> {
            check("shop-number-chooses-the-column", chosen(client) == column, "chosen " + chosen(client) + ", column " + column);
            press(client, TaczKeys.code("key.keyboard.0"));
        }));
        steps.add(new Step(400L, client -> {
            check("shop-0-goes-back", chosen(client) == -1, "chosen " + chosen(client));
            press(client, TaczKeys.code("key.keyboard." + (column + 1)));
        }));
        steps.add(new Step(400L, client -> press(client, TaczKeys.code("key.keyboard.backspace"))));
        steps.add(new Step(400L, client -> {
            check("shop-backspace-goes-back", chosen(client) == -1, "chosen " + chosen(client));
            remember(client);
            press(client, TaczKeys.code("key.keyboard." + (column + 1)));
        }));
        steps.add(new Step(400L, client -> press(client, TaczKeys.code("key.keyboard." + (row + 1)))));
        within(steps, "shop-bought-by-number", client -> slotOf(client, chosenSkin) >= 0 && CsgoBuyClientState.balance() != money, 4_000L, client -> {
            check("shop-numbers-buy-the-gun", slotOf(client, chosenSkin) == 1 && money - CsgoBuyClientState.balance() == 700, chosenSkin + ", " + state(client));
            TaczClientAccess.setScreen(client, null);
        });

        // One defusal kit a round
        bought(steps, "shop-bought-a-kit", KIT, 400);
        throwAway(steps, TaczDevShop::shearsAt, 90.0f);
        steps.add(new Step(0L, client -> check("shop-kit-thrown-away", !hasKit(client) && !kits(client).isEmpty(), carried(client) + ", on the ground " + items(client))));
        refused(steps, "shop-one-kit-a-round", "buy_item", KIT, "CATEGORY_LIMIT");

        // Five Zeus a round
        for (int i = 1; i <= 5; i++) {
            bought(steps, "shop-bought-zeus-" + i, ZEUS, 200);
            throwAway(steps, client -> slotOf(client, ZEUS), 90.0f);
            int now = i;
            steps.add(new Step(0L, client -> check("shop-zeus-" + now + "-thrown-away", slotOf(client, ZEUS) < 0, carried(client))));
        }
        refused(steps, "shop-five-zeus-a-round", "buy_item", ZEUS, "CATEGORY_LIMIT");

        // Four grenades a round, the thrown ones too
        bought(steps, "shop-grenade-1", HE, 300);
        bought(steps, "shop-grenade-2", FLASH, 200);
        bought(steps, "shop-grenade-3", FLASH, 200);
        bought(steps, "shop-grenade-4", SMOKE, 300);
        throwAway(steps, client -> slotOf(client, SMOKE), 90.0f);
        steps.add(new Step(0L, client -> check("shop-three-grenades-left", slotOf(client, SMOKE) < 0 && count(client, FLASH) == 2 && count(client, HE) == 1, carried(client))));
        refused(steps, "shop-four-grenades-a-round", "buy_item", DECOY, "CATEGORY_LIMIT");

        // The dead buy and drop nothing
        steps.add(waitPhase(2, "LIVE", 90_000L));
        console(steps, 500L, "kill " + MATE);
        waitMark(steps, "shop-mate-dead", 15_000L);
        steps.add(new Step(100L, client -> onGround = items(client)));
        mark(steps, "shop-counted");
        waitMark(steps, "shop-mate-tried", 15_000L);
        steps.add(new Step(500L, client -> check("shop-a-dead-player-drops-nothing", items(client).equals(onGround), onGround + " -> " + items(client))));

        // A gun outside of the map is cleared with the round
        steps.add(new Step(100L, client -> arenaSelect(client, 1)));
        put(steps, 100L, HOST, -14.5, 0.0, 6.0, 90);
        steps.add(new Step(1_200L, client -> { client.player.setYRot(90.0f); client.player.setXRot(-15.0f); }));
        steps.add(new Step(400L, client -> key("q")));
        steps.add(new Step(2_500L, client -> {
            var guns = lying(client, chosenSkin);
            outside = guns.isEmpty() ? 0.0 : guns.getFirst().getX() - baseX;
            check("shop-gun-lies-outside-the-map", guns.size() == 1 && outside < -16.5, guns.size() + " of " + chosenSkin + " at x " + outside);
        }));
        console(steps, 200L, "kill @a");
    }

    private static void thirdRound(List<Step> steps) {
        steps.add(waitPhase(3, "FREEZE", 90_000L));
        steps.add(new Step(2_000L, client -> check("shop-gun-outside-the-map-is-cleared", outside < -16.5 && lying(client, chosenSkin).isEmpty(),
                "lay at x " + outside + ", now " + items(client))));
        bought(steps, "shop-bought-the-zeus", ZEUS, 200);
        bought(steps, "shop-bought-the-m4-again", M4, 2900);
        waitMark(steps, "shop-mate-has-a-kit", 30_000L);
        steps.add(new Step(500L, client -> arenaSelect(client, 0)));
        steps.add(waitPhase(3, "LIVE", 90_000L));

        // Another gun and a grenade fill up nothing of the first gun
        steps.add(new Step(200L, client -> { arenaSelect(client, 0); client.player.setYRot(180.0f); client.player.setXRot(-45.0f); }));
        for (int i = 0; i < 5; i++) steps.add(new Step(i == 0 ? 1_200L : 250L, client -> IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot()));
        steps.add(new Step(1_200L, client -> { ammo = heldRounds(client); reserve = GunHudOverlay.reserve(); log("m4 " + ammo + "+" + reserve); }));
        bought(steps, "shop-bought-a-p250-after-shooting", P250, 300);
        bought(steps, "shop-bought-a-flash-after-shooting", FLASH, 200);
        steps.add(new Step(300L, client -> arenaSelect(client, 0)));
        steps.add(new Step(1_500L, client -> {
            var weapon = Cs2Match.weapon(Identifier.parse(M4));
            check("shop-buying-fills-no-other-gun", idOf(client.player.getMainHandItem()).equals(M4) && weapon != null && ammo < weapon.magazine
                            && heldRounds(client) == ammo && GunHudOverlay.reserve() == reserve,
                    ammo + "+" + reserve + " -> " + heldRounds(client) + "+" + GunHudOverlay.reserve());
        }));

        // The kit of a dead mate, taken up by somebody who has a Zeus
        console(steps, 300L, "kill " + MATE);
        within(steps, "shop-kit-lies", client -> kits(client).stream().anyMatch(item -> item.onGround() && item.tickCount > 30), 8_000L, client -> {
            var found = kits(client);
            check("shop-a-dead-mate-leaves-the-kit", !found.isEmpty() && !hasKit(client), found.size() + " kits, " + items(client));
            if (!found.isEmpty()) consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 0", HOST, found.getFirst().getX(), found.getFirst().getY(), found.getFirst().getZ()));
        });
        within(steps, "shop-kit-taken", TaczDevShop::hasKit, 5_000L, client -> check("shop-a-zeus-is-no-hindrance-for-the-kit",
                hasKit(client) && slotOf(client, ZEUS) >= 0 && kits(client).isEmpty(), carried(client) + ", on the ground " + items(client)));
        console(steps, 500L, "kill " + ENEMY);
    }

    /** The same keys outside of a match do what they always do: without this the checks above would prove nothing. */
    private static void afterTheMatch(List<Step> steps) {
        steps.add(new Step(1_000L, client -> TaczClientAccess.setScreen(client, null)));
        steps.add(new Step(500L, client -> {
            client.options.setCameraType(CameraType.FIRST_PERSON);
            press(client, client.options.keyTogglePerspective);
        }));
        steps.add(new Step(600L, client -> {
            check("shop-f5-works-after-the-match", client.options.getCameraType() != CameraType.FIRST_PERSON, String.valueOf(client.options.getCameraType()));
            client.options.setCameraType(CameraType.FIRST_PERSON);
            client.player.getInventory().setItem(client.player.getInventory().getSelectedSlot(), bridgeGun("tacz:ak47", Map.of()));
        }));
        steps.add(new Step(200L, client -> press(client, RefitKey.REFIT_KEY)));
        steps.add(new Step(700L, client -> {
            check("shop-refit-key-works-outside-of-a-match", TaczClientAccess.screen(client) instanceof GunRefitScreen, String.valueOf(TaczClientAccess.screen(client)));
            TaczClientAccess.setScreen(client, null);
        }));
    }

    private static void join(List<Step> steps, String role, String side, String room) {
        mark(steps, role + "-online");
        waitMark(steps, room, 400_000L);
        sameBase(steps);
        act(steps, 1_000L, side, ROOM);
        act(steps, 3_000L, "ready", "");
        mark(steps, role + "-ready");
    }

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "mateshop1", "join_ct", "shop-room");
        steps.add(waitPhase(2, "LIVE", 300_000L));
        within(steps, "shop-mate-dies", client -> client.player.isSpectator() || !client.player.isAlive(), 10_000L,
                client -> check("shop-the-mate-is-dead", client.player.isSpectator() || !client.player.isAlive(), "health " + client.player.getHealth()));
        steps.add(new Step(1_500L, client -> { }));
        mark(steps, "shop-mate-dead");
        waitMark(steps, "shop-counted", 20_000L);
        refused(steps, "shop-the-dead-cannot-buy", "buy_item", "KEVLAR", "NOT_ALIVE");
        refresh(steps, 100L);
        steps.add(new Step(700L, client -> {
            check("shop-closed-for-the-dead", !CsgoBuyClientState.canBuy(), "canBuy " + CsgoBuyClientState.canBuy());
            key("q");
            client.player.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS,
                    net.minecraft.core.BlockPos.ZERO, net.minecraft.core.Direction.DOWN));
        }));
        steps.add(new Step(1_200L, client -> { }));
        mark(steps, "shop-mate-tried");
        steps.add(waitPhase(3, "FREEZE", 120_000L));
        steps.add(new Step(2_000L, client -> arenaAction("buy_item", KIT)));
        steps.add(new Step(1_200L, client -> check("shop-the-mate-has-a-kit", hasKit(client), carried(client))));
        mark(steps, "shop-mate-has-a-kit");
        waitMark(steps, "shop-end", 200_000L);
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "botshop", "join_t", "shop-room");
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        refresh(steps, 1_500L);
        steps.add(new Step(1_000L, client -> {
            check("shop-t-list-has-no-ct-things", entry(AK) != null && entry(M4) == null && entry(KIT) == null && entry("cs2_wt:mp9") == null,
                    "ak47 " + nameOfEntry(AK) + ", m4a1 " + nameOfEntry(M4) + ", kit " + nameOfEntry(KIT));
            check("shop-t-knife-name", "潜伏者默认小刀".equals(nameOfEntry("cs2knife:t_knife")), nameOfEntry("cs2knife:t_knife"));
            shot(client, "shop_t_list");
        }));
        refused(steps, "shop-t-cannot-buy-an-m4", "buy_item", M4, "TEAM_RESTRICTED");
        refused(steps, "shop-t-cannot-buy-a-kit", "buy_item", KIT, "TEAM_RESTRICTED");
        waitMark(steps, "shop-end", 500_000L);
        return steps;
    }

    // ── Every gun, in a team deathmatch where all of it is free ──

    private static final String[] T_GUNS = {P250, DEAGLE, "cs2_wt:cz75", "cs2_wt:galilar", "lradd:sg553", "cs2_wt:ssg08", "cs2_wt:g3sg1", "cs2_wt:mac10",
            "zyadd:ump45_fushe", "zyadd:mp5_tanyuan", "lradd:p90", "lradd:pp19", "tacz:m249", "cs2_wt:xm1014", "cs2_wt:sawedoff"};
    private static final String[] CT_GUNS = {"lradd:famas", "cs2guns:m4a4_fcjy", "lradd:aug", "cs2_wt:scar_20", "cs2_wt:mp9", "cs2_wt:mag7"};

    private static float otherHealth(Minecraft client) {
        var other = otherPlayer(client);
        return other == null ? 0.0f : other.getHealth();
    }

    /** Buys it, shoots the other one once from four blocks, and reloads. */
    private static void gun(List<Step> steps, String id, String me, String other) {
        String name = "shop-" + id.substring(id.indexOf(':') + 1).replace('_', '-');
        // A new life when this one could not take the hit
        steps.add(new Step(200L, client -> {
            if (otherHealth(client) < 90.0f) consoleNow("kill " + other);
        }));
        steps.add(new Step(300L, client -> arenaAction("buy_item", id)));
        steps.add(new Step(3_200L, client -> { }));
        put(steps, 100L, me, -2.0, 0.0, -13.0, -90);
        put(steps, 100L, other, 2.0, 0.0, -13.0, 90);
        within(steps, name + "-bought", client -> slotOf(client, id) >= 0, 4_000L, client -> {
            int slot = slotOf(client, id);
            check(name + "-is-bought", slot >= 0 && Cs2Match.weapon(Identifier.parse(id)) != null, carried(client));
            if (slot >= 0) arenaSelect(client, slot);
        });
        steps.add(new Step(1_800L, client -> aimAtOther(client, 1.2)));
        steps.add(new Step(400L, client -> {
            aimAtOther(client, 1.2);
            ammo = heldRounds(client);
        }));
        steps.add(new Step(200L, client -> {
            health = otherHealth(client);
            IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot();
        }));
        steps.add(new Step(400L, client -> damage(client, name, id)));
        steps.add(new Step(800L, client -> IClientPlayerGunOperator.fromLocalPlayer(client.player).reload()));
        within(steps, name + "-reloaded", client -> {
            var weapon = Cs2Match.weapon(Identifier.parse(id));
            return weapon != null && heldRounds(client) == weapon.magazine;
        }, 12_000L, client -> {
            var weapon = Cs2Match.weapon(Identifier.parse(id));
            check(name + "-reloads", weapon != null && ammo == weapon.magazine && idOf(client.player.getMainHandItem()).equals(id) && heldRounds(client) == weapon.magazine,
                    ammo + " rounds before the shot, " + heldRounds(client) + " now, magazine " + (weapon == null ? -1 : weapon.magazine));
        });
    }

    /** What one shot from four blocks takes: the chest number of the CS2 table, less the way and the armor. */
    private static void damage(Minecraft client, String name, String id) {
        Cs2WeaponDefinition weapon = Cs2Match.weapon(Identifier.parse(id));
        var other = otherPlayer(client);
        if (weapon == null || other == null) {
            check(name + "-damage", false, "nobody to hit or no table");
            return;
        }
        double far = Math.max(0.0, client.player.distanceTo(other) - 0.3);
        double each = weapon.baseDamage * Math.pow(weapon.rangeModifier, far / 0.0254 / weapon.rangeIntervalCsUnits) * weapon.chestMultiplier;
        if (!other.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) each *= weapon.healthDamageFactor > 0 ? weapon.healthDamageFactor : weapon.ratioVdata * 0.5;
        double lost = health - other.getHealth();
        // Pellets spread over the body; a single bullet hits the chest.
        boolean right = weapon.pellets > 1 ? lost >= Math.floor(each * 0.5) && lost <= Math.min(health, weapon.pellets * each * weapon.headMultiplier + 1.0)
                : Math.abs(lost - Math.floor(each)) <= 1.5;
        check(name + "-damage", right, String.format(Locale.ROOT, "%.1f lost of %.1f, one bullet %.1f, %d pellets, %.1f blocks, shot with %s",
                lost, health, each, weapon.pellets, far, idOf(client.player.getMainHandItem())));
    }

    private static final List<String> todo = new ArrayList<>();
    private static final List<String> failed = new ArrayList<>();
    private static int done;
    private static long asked;
    private static long held;

    /** Buys one after the other what the list of this side has, and takes a picture of each in the hand. */
    private static void every(List<Step> steps, String name, Predicate<CsgoBuyClientState.Entry> which, int least) {
        refresh(steps, 500L);
        steps.add(new Step(1_000L, client -> {
            todo.clear();
            failed.clear();
            done = 0;
            asked = held = 0L;
            CsgoBuyClientState.entries().stream().filter(which).forEach(entry -> todo.add(entry.id()));
            log(name + ": " + todo);
        }));
        steps.add(new Step(0L, client -> check(name, todo.isEmpty() && failed.isEmpty() && done >= least, done + " bought, at least " + least + ", failed " + failed),
                name, client -> {
            if (todo.isEmpty()) return true;
            String id = todo.getFirst();
            long now = System.currentTimeMillis();
            if (asked == 0L) {
                asked = now;
                arenaAction("buy_item", id);
                return false;
            }
            int slot = slotOf(client, id);
            if (slot >= 0 && held == 0L) {
                held = now;
                arenaSelect(client, slot);
            }
            if (held != 0L && now - held > 1_300L) {
                if (idOf(client.player.getMainHandItem()).equals(id) && Cs2Match.weapon(Identifier.parse(id)) != null) done++;
                else if (id.startsWith("cs2knife:") && idOf(client.player.getMainHandItem()).equals(id)) done++;
                else failed.add(id + " held " + idOf(client.player.getMainHandItem()));
                shot(client, "shop_" + id.substring(id.indexOf(':') + 1));
            } else if (held == 0L && now - asked > 4_000L) {
                failed.add(id + " never came, " + CsgoBuyClientState.message());
            } else {
                return false;
            }
            todo.removeFirst();
            asked = held = 0L;
            return todo.isEmpty();
        }, 240_000L, null));
    }

    private static boolean skinGun(CsgoBuyClientState.Entry entry) {
        return entry.id().startsWith("cs2guns:") || entry.id().startsWith("zyadd:");
    }

    static List<Step> gunsHostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        command(steps, 500L, "gamemode survival");
        waitMark(steps, "botshop2-online", 400_000L);
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|TEAM_DEATHMATCH|2|10|50|0|false|false|true|selftest");
        act(steps, 1_500L, "team_t", "");
        mark(steps, "shop2-room");
        waitMark(steps, "botshop2-ready", 90_000L);
        hostStart(steps, "shop2-runs");
        steps.add(new Step(300L, client -> { }, "shop2-live", tdmGate("LIVE"), 90_000L, client -> arenaAction("refresh", "")));
        for (String id : T_GUNS) gun(steps, id, HOST, ENEMY);
        mark(steps, "shop2-turn");
        waitMark(steps, "botshop2-shot", 240_000L);
        every(steps, "shop-every-t-gun-skin", TaczDevShop::skinGun, 12);
        every(steps, "shop-every-t-knife", entry -> entry.category().equals("KNIFE"), 20);
        waitMark(steps, "botshop2-done", 300_000L);
        command(steps, 500L, "csgo admin close " + ROOM);
        mark(steps, "shop2-end");
        return steps;
    }

    static List<Step> gunsEnemySteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "botshop2", "join_ct", "shop2-room");
        waitMark(steps, "shop2-turn", 400_000L);
        for (String id : CT_GUNS) gun(steps, id, ENEMY, HOST);
        mark(steps, "botshop2-shot");
        every(steps, "shop-every-ct-gun-skin", TaczDevShop::skinGun, 14);
        every(steps, "shop-every-ct-knife", entry -> entry.category().equals("KNIFE"), 20);
        mark(steps, "botshop2-done");
        waitMark(steps, "shop2-end", 300_000L);
        return steps;
    }
}
