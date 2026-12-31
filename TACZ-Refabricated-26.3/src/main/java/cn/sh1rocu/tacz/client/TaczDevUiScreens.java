package cn.sh1rocu.tacz.client;

import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.csgo.client.CsgoAdminScreen;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoBuyClientState.RoomEntry;
import com.tacz.guns.csgo.client.CsgoBuyScreen;
import com.tacz.guns.csgo.client.CsgoLobbyScreen;
import com.tacz.guns.csgo.client.CsgoMatchDetails;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoPage;
import com.tacz.guns.csgo.client.CsgoRoomState;
import com.tacz.guns.csgo.client.CsgoRulesScreen;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 开发用：{@link TaczDevUiShots} 里全屏界面的部分。数据照 shop.yml 和 RoomRule 抄的，只用来看排版。 */
final class TaczDevUiScreens {
    private static final String SHOP = """
            PISTOL|cs2guns:glock_17_gold|Glock-18 黄金|200
            PISTOL|cs2guns:glock_17_wave|Glock-18 水纹|200
            PISTOL|cs2_wt:glock_18|Glock-18|200
            PISTOL|lradd:p250|P250|300
            PISTOL|cs2guns:deagle_fire|沙漠之鹰 火焰|700
            PISTOL|cs2guns:deagle_zongheng|沙漠之鹰 纵横|700
            PISTOL|cs2guns:deagle_jumang|沙漠之鹰 巨蟒|700
            PISTOL|cs2_wt:deagle|沙漠之鹰|700
            RIFLE|cs2guns:ak47_red|AK-47 赤红|2700
            RIFLE|cs2guns:ak47_yehe_gold|AK-47 野荷金|2700
            RIFLE|cs2guns:ak47_sakura|AK-47 樱花|2700
            RIFLE|cs2_wt:ak47|AK-47|2700
            RIFLE|cs2_wt:galilar|加利尔 AR|1800
            RIFLE|lradd:sg553|SG 553|3000
            SNIPER|cs2guns:awp_beng|AWP 崩|4750
            SNIPER|cs2guns:awp_longju|AWP 龙狙|4750
            SNIPER|cs2guns:awp_longju_gold|AWP 龙狙金|4750
            SNIPER|cs2guns:awp_maomaogougou|AWP 猫狗|4750
            SNIPER|cs2_wt:awp|AWP|4750
            SMG|cs2_wt:mac10|MAC-10|1050
            SMG|zyadd:ump45_fushe|UMP-45 辐射|1200
            SMG|zyadd:ump45_jianbian|UMP-45 渐变|1200
            SMG|zyadd:mp5_tanyuan|MP5-SD 碳元|1400
            SMG|lradd:p90|P90|2350
            SHOTGUN|cs2_wt:nova|Nova|1050
            SHOTGUN|cs2_wt:xm1014|XM1014|2000
            SHOTGUN|cs2_wt:sawedoff|截短霰弹枪|1100
            GRENADE|lrtactical:m67|高爆手雷|300
            GRENADE|lrtactical:flash_grenade|闪光震撼弹|200
            GRENADE|lrtactical:smoke_grenade|烟雾弹|300
            GRENADE|lrtactical:molotov|燃烧瓶|400
            GRENADE|lrtactical:decoy_grenade|诱饵手雷|50
            GEAR|KEVLAR|防弹背心|650
            GEAR|KEVLAR_HELMET|防弹衣和头盔|1000
            GEAR|x27:zeusx27|宙斯 x27|200
            KNIFE|cs2knife:t_knife|T 默认小刀|0
            KNIFE|cs2knife:butterfly_knife|蝴蝶刀|0
            KNIFE|cs2knife:butterfly_knife_asiimov|蝴蝶刀 二西莫夫|0
            KNIFE|cs2knife:butterfly_knife_damascussteel|蝴蝶刀 大马士革|0
            KNIFE|cs2knife:butterfly_knife_duopule|蝴蝶刀 多普勒|0
            KNIFE|cs2knife:butterfly_knife_forest|蝴蝶刀 森林|0
            KNIFE|cs2knife:butterfly_knife_gamaduopule|蝴蝶刀 伽玛多普勒|0
            KNIFE|cs2knife:butterfly_knife_graphene|蝴蝶刀 石墨烯|0
            KNIFE|cs2knife:butterfly_knife_lore|蝴蝶刀 传说|0
            KNIFE|cs2knife:butterfly_knife_pinkduopule|蝴蝶刀 粉多普勒|0
            KNIFE|cs2knife:butterfly_knife_slaughter|蝴蝶刀 屠杀|0
            KNIFE|cs2knife:butterfly_knife_sp|蝴蝶刀 表面淬火|0
            KNIFE|cs2knife:butterfly_knife_water|蝴蝶刀 水面|0
            KNIFE|cs2knife:butterfly_knife_web|蝴蝶刀 深红之网|0
            KNIFE|cs2knife:karambit|爪刀|0
            KNIFE|cs2knife:karambit_duopule|爪刀 多普勒|0
            KNIFE|cs2knife:karambit_fade|爪刀 渐变|0
            KNIFE|cs2knife:karambit_marblefade|爪刀 大理石渐变|0
            KNIFE|cs2knife:m9|M9 刺刀|0
            KNIFE|cs2knife:m9_dammadoppler_special|M9 大马多普勒|0
            KNIFE|cs2knife:m9_jianbian|M9 渐变|0
            KNIFE|cs2knife:m9_rusted|M9 锈蚀|0
            KNIFE|cs2knife:m9_wet|M9 潮湿|0
            """;
    /** 换成保卫者时不一样的那几样。 */
    private static final String SHOP_CT = """
            GRENADE|lrtactical:incendiary_grenade|燃烧弹|500
            PISTOL|cs2guns:usp_naodong|USP-S 脑洞|200
            PISTOL|cs2guns:usp_yeshou|USP-S 野兽|200
            PISTOL|cs2_wt:usp|USP-S|200
            RIFLE|lradd:famas|FAMAS|1950
            RIFLE|cs2guns:m4a4_fcjy|M4A4 飞翠流玉|2900
            RIFLE|cs2guns:m4a4_paoxiao|M4A4 咆哮|2900
            RIFLE|cs2guns:m4a1s_dhcl|M4A1-S 渐变|2900
            RIFLE|cs2_wt:m4a1|M4A1-S|2900
            RIFLE|lradd:aug|AUG|3300
            SMG|cs2_wt:mp9|MP9|1250
            SHOTGUN|cs2_wt:mag7|MAG-7|1300
            GEAR|DEFUSE_KIT|拆弹器|400
            KNIFE|cs2knife:ct_knife|CT 默认小刀|0
            """;
    private static final List<String> ONLY_T = List.of("molotov", "glock", "ak47", "galil", "sg553", "mac10", "sawedoff", "t_knife");
    private static final String RULES = """
            rounds-to-win|获胜回合数|回合|先赢这么多回合的队伍赢得比赛|COUNT|||2|30|1|13|13|0
            warmup|热身时间|回合|比赛开始前先打一会儿：阵亡后马上重生，金钱是上限，不计分；房主可以提前结束|SECONDS||没有热身|0|120|5|15|15|0
            freeze-time|准备时间|回合|回合开始前不能走动、只能买装备的时间|SECONDS|||1|300|1|15|15|0
            round-time|回合时间|回合|开打后到时间用完为止；下包后改为 C4 倒计时|SECONDS|||20|1800|5|115|90|1
            buy-time|开打后可购买|经济和武器|开打后还能在出生点买多久|SECONDS|||0|300|5|20|20|0
            plant-time|下包时间|C4|按住多久才能装好 C4|TENTHS|||5|200|1|32|32|0
            defuse-time|拆包时间|C4|没有拆弹钳时拆除 C4 要多久|TENTHS|||5|300|5|100|100|0
            defuse-kit-time|有钳子的拆包时间|C4|有拆弹钳时拆除 C4 要多久|TENTHS|||5|300|5|50|50|0
            half-time|半场换边|回合|打满一半回合后双方交换阵营|SWITCH|||0|1|1|1|1|0
            half-time-break|中场休息|回合|上下半场之间、进加时之前休息多久|SECONDS||不休息|0|120|5|15|15|0
            timeouts|每队暂停次数|回合|队伍投票通过后，在准备时间里暂停比赛；每个加时另有一次|COUNT||不能暂停|0|9|1|3|3|0
            timeout-time|每次暂停多久|回合|一次暂停让准备时间多这么久|SECONDS|||10|300|1|31|31|0
            surrender|可以投降|回合|有队友离开比赛以后，剩下的人可以投票认输；押注和正常输掉一样算|SWITCH|||0|1|1|1|1|0
            overtime|平分后打加时|回合|关掉后，比分打平就算平局|SWITCH|||0|1|1|1|1|0
            start-money|起始金钱|经济和武器|上下半场第一回合有多少钱|MONEY|||0|60000|100|800|16000|1
            overtime-money|加时起始金钱|经济和武器|加时赛每半场开始时有多少钱|MONEY|||0|60000|500|10000|10000|0
            max-money|金钱上限|经济和武器|最多能存多少钱|MONEY|||800|60000|1000|16000|16000|0
            weapons|可用武器|经济和武器|商店只卖这一类，开局也只发这一类|CHOICE|全部/只用手枪/只用狙击枪/只用刀||0|3|1|0|3|1
            start-health|起始生命|玩家|每回合开始时的生命值|POINTS|||10|500|10|100|100|0
            start-armor|每回合送护甲|玩家|每回合开始时免费送的护甲|CHOICE|不送/防弹衣/防弹衣和头盔||0|2|1|0|2|1
            fall-damage|摔落伤害|玩家|从高处落下受到的伤害，和 CS2 相比|PERCENT||关|0|200|10|100|100|0
            round-end-time|回合结束后停顿|回合|分出胜负后到下一回合开始的时间，0 表示等胜利音乐放完|SECONDS||跟着胜利音乐|0|30|1|7|0|1
            bomb-time|C4 爆炸倒计时|C4|装好 C4 后过多久爆炸|SECONDS|||5|300|5|40|40|0
            c4-blast|C4 爆炸方式|C4|冲击波沿着能走通的路传播；直线会穿墙，墙只会减弱伤害|CHOICE|冲击波，不穿墙/直线，能穿墙||0|1|1|0|1|1
            c4-range|C4 致命距离|C4|满血不穿护甲时，离 C4 这么远以内会被炸死|BLOCKS|||10|64|1|49|49|0
            run-speed|跑步速度|玩家|所有武器的移动速度，和 CS2 相比|PERCENT|||50|200|5|100|100|0
            friendly-fire-guns|队友枪伤|队友和自己的伤害|打中队友时枪的伤害还剩多少|PERCENT||关|0|100|1|33|0|1
            friendly-fire-other|队友刀伤和火伤|队友和自己的伤害|刀和燃烧弹对队友的伤害还剩多少|PERCENT||关|0|100|5|40|40|0
            friendly-fire-grenades|队友手雷伤害|队友和自己的伤害|手雷对队友的伤害还剩多少|PERCENT||关|0|100|5|85|85|0
            self-damage|自己手雷伤自己|队友和自己的伤害|自己的手雷对自己的伤害还剩多少|PERCENT||关|0|100|5|100|100|0
            spectate|阵亡后观战|玩家|阵亡后能看谁的视角|CHOICE|只看队友/看所有人||0|1|1|0|0|0
            """;

    private TaczDevUiScreens() {}

    static void add(List<TaczDevUiShots.Shot> all, String only) {
        TaczDevUiShots.scene(all, only, "buy", client -> buy(client, false), 14);
        TaczDevUiShots.scene(all, only, "buyct", client -> buy(client, true), 14);
        TaczDevUiShots.scene(all, only, "buyhover", client -> { buy(client, false); mouse(client, 0.545, 0.44); }, 14);
        TaczDevUiShots.scene(all, only, "buymates", client -> mates(client, true, "cs2_wt:awp"), 14);
        TaczDevUiShots.scene(all, only, "buymatesask", client -> mates(client, false, "cs2_wt:ak47"), 14);
        TaczDevUiShots.scene(all, only, "crosshair", client -> lobby(client, false, 9), 14, "准星");
        TaczDevUiShots.scene(all, only, "crosshairown", client -> { lobby(client, false, 9); crosshair("ZX-3-0.5-1-0.5-32FF32-100-010"); }, 14, "准星");
        TaczDevUiShots.scene(all, only, "grenades", client -> buy(client, false), 14, "5 ");
        TaczDevUiShots.scene(all, only, "rooms", client -> lobby(client, false, 9), 14);
        TaczDevUiShots.scene(all, only, "norooms", client -> lobby(client, false, 0), 14);
        TaczDevUiShots.scene(all, only, "room", client -> lobby(client, true, 1), 14);
        TaczDevUiShots.scene(all, only, "roomready", client -> {
            lobby(client, true, 1);
            details(client, "room0", true, true);
        }, 14);
        TaczDevUiShots.scene(all, only, "roomwarm", client -> {
            lobby(client, true, 1);
            CsgoBuyClientState.setRooms(List.of(room(0, true, "LIVE")));
            CsgoMatchHudState.apply(true, false, "WARMUP", 0, 0, 0, 13, 12, false, List.of(), List.of());
            TaczDevUiShots.calls(com.tacz.guns.csgo.client.CsgoCalls.Break.WARMUP, 2, 12, true, null);
        }, 14);
        TaczDevUiShots.scene(all, only, "roomlive", client -> { running(client); TaczDevUiShots.calls(com.tacz.guns.csgo.client.CsgoCalls.Break.NONE, 2, 0, false, null); }, 14);
        TaczDevUiShots.scene(all, only, "roomkick", client -> { running(client); TaczDevUiShots.calls(com.tacz.guns.csgo.client.CsgoCalls.Break.NONE, 2, 0, false, null); }, 14, "投票踢人");
        TaczDevUiShots.scene(all, only, "roomvote", client -> { running(client); TaczDevUiShots.vote(com.tacz.guns.csgo.client.CsgoCalls.Issue.TIMEOUT, 0); }, 14);
        TaczDevUiShots.scene(all, only, "form", client -> lobby(client, false, 0), 14, "创建房间");
        TaczDevUiShots.scene(all, only, "rules", client -> rules(client, true), 14);
        TaczDevUiShots.scene(all, only, "guest", client -> rules(client, false), 14);
        TaczDevUiShots.scene(all, only, "admin", client -> admin(client), 14);
        TaczDevUiShots.scene(all, only, "editor", client -> admin(client), 14, "创建地图");
    }

    private static void calm(Minecraft client) {
        TaczDevUiShots.play(client, 5, false, false);
        CsgoMatchHudState.clear();
        client.options.keyPlayerList.setDown(false);
    }

    /** 鼠标放在窗口的这个位置（0 到 1）；窗口本身不动，所以改的是游戏记下来的位置。 */
    static void mouse(Minecraft client, double x, double y) {
        var window = client.getWindow();
        try {
            for (String axis : new String[] {"xpos", "ypos"}) {
                var field = client.mouseHandler.getClass().getDeclaredField(axis);
                field.setAccessible(true);
                field.setDouble(client.mouseHandler, axis.equals("xpos") ? x * window.getScreenWidth() : y * window.getScreenHeight());
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    /** 商店里的名字，HUD 也用。 */
    static void shop() {
        CsgoBuyClientState.setEntries(SHOP.lines().map(line -> line.split("\\|"))
                .map(p -> new CsgoBuyClientState.Entry(p[1], p[2], p[0], Integer.parseInt(p[3]), true)).toList());
    }

    /** 五个人的队：其中一个想要一把枪，买得起或者买不起。 */
    private static void mates(Minecraft client, boolean ct, String wish) {
        buy(client, ct);
        List<CsgoMatchHudState.Face> own = new ArrayList<>();
        for (int i = 0; i < 5; i++) own.add(new CsgoMatchHudState.Face(i == 0 ? client.player.getUUID() : new java.util.UUID(77L, i), TaczDevUiShots.NAMES[i], i != 2, i == 1 && !ct));
        CsgoMatchHudState.apply(true, false, "FREEZE", 4, 1, 2, 13, 12, false, ct ? List.of() : own, ct ? own : List.of());
        TaczDevUiShots.mates(client, own, wish);
    }

    /** 准星的设置，写成给朋友的代码。 */
    static void crosshair(String code) {
        var look = com.tacz.guns.csgo.client.hud.Crosshair.read(code);
        RenderConfig.CS2_CROSSHAIR_LENGTH.set(look.arm());
        RenderConfig.CS2_CROSSHAIR_THICKNESS.set(look.thick());
        RenderConfig.CS2_CROSSHAIR_GAP.set(look.gap());
        RenderConfig.CS2_CROSSHAIR_OUTLINE.set(look.outline());
        RenderConfig.CS2_CROSSHAIR_COLOR.set(String.format("%06X", look.color()));
        RenderConfig.CS2_CROSSHAIR_ALPHA.set(look.alpha());
        RenderConfig.CS2_CROSSHAIR_DOT.set(look.dot());
        RenderConfig.CS2_CROSSHAIR_TOP.set(look.top());
        RenderConfig.CS2_CROSSHAIR_OPENS.set(look.opens());
    }

    private static void buy(Minecraft client, boolean ct) {
        calm(client);
        List<CsgoMatchHudState.Face> own = List.of(new CsgoMatchHudState.Face(client.player.getUUID(), "TaczSelfCheck", true));
        CsgoMatchHudState.apply(true, false, "FREEZE", 4, 1, 2, 13, 12, false, ct ? List.of() : own, ct ? own : List.of());
        List<CsgoBuyClientState.Entry> entries = new ArrayList<>();
        Map<String, Integer> rewards = new java.util.HashMap<>();
        for (String line : (ct ? SHOP_CT + SHOP : SHOP).lines().toList()) {
            String[] p = line.split("\\|");
            if (ct && ONLY_T.stream().anyMatch(p[1]::contains)) continue;
            entries.add(new CsgoBuyClientState.Entry(p[1], p[2], p[0], Integer.parseInt(p[3]), !p[1].equals("KEVLAR")));
            rewards.put(p[1], p[0].equals("SMG") ? 600 : p[0].equals("SHOTGUN") ? 900 : p[0].equals("KNIFE") ? 1_500 : p[0].equals("SNIPER") ? 100 : 300);
        }
        CsgoBuyClientState.setState(true, true, 3_150, "r4");
        CsgoBuyClientState.setEntries(entries);
        CsgoBuyClientState.setRefunds(ct ? Map.of("cs2_wt:usp", 200, "KEVLAR_HELMET", 1_000) : Map.of("cs2_wt:glock_18", 200, "KEVLAR_HELMET", 1_000));
        TaczDevUiShots.details();
        CsgoMatchDetails.applyRewards(rewards);
        client.player.getInventory().setItem(0, net.minecraft.world.item.ItemStack.EMPTY);
        client.player.getInventory().setItem(1, TaczDevSelfCheck.bridgeGun(ct ? "cs2_wt:usp" : "cs2_wt:glock_18", Map.of()));
        client.player.getInventory().setItem(5, net.minecraft.world.item.ItemStack.EMPTY);
        client.player.getInventory().setItem(3, net.minecraft.world.item.ItemStack.EMPTY);
        client.player.getInventory().getItem(4).setCount(1);
        TaczClientAccess.setScreen(client, new CsgoBuyScreen());
        // 打开界面时鼠标会回到正中间
        mouse(client, 0.0, 0.0);
    }

    private static RoomEntry room(int i, boolean member, String state) {
        return new RoomEntry("room" + i, i % 3 == 2 ? "很长很长的房间名字用来看看会不会超出去" : "玩家房间 " + i, i % 2 == 0 ? "dust2" : "mirage", state, 3 + i % 7, 10,
                2, 1 + i % 7, "LOBBY".equals(state), member, member, i % 4 == 3 ? "TEAM_DEATHMATCH" : "DEFUSAL", i % 3 == 0 ? 500 : 0, i % 3 != 0,
                i % 2 == 0, i % 5 != 4, true, 13, false);
    }

    private static RoomEntry map(String id, boolean draft) {
        return new RoomEntry(id, id, "world_" + id, draft ? "MAP_DRAFT" : "MAP_TEMPLATE", 0, 10, 0, 0, false, false, false, "DEFUSAL", 0, true, true, true,
                true, 13, true);
    }

    private static void lobby(Minecraft client, boolean member, int rooms) {
        calm(client);
        CsgoBuyClientState.clear();
        CsgoBuyClientState.setAdmin(true);
        List<RoomEntry> all = new ArrayList<>(List.of(map("dust2", false), map("mirage", false)));
        for (int i = 0; i < rooms; i++) all.add(room(i, member && i == 0, i % 4 == 1 ? "LIVE" : i % 4 == 2 ? "STARTING" : "LOBBY"));
        CsgoBuyClientState.setRooms(all);
        if (member) details(client, "room0", true);
        TaczClientAccess.setScreen(client, new CsgoLobbyScreen());
    }

    /** 房间页，比赛正在进行。 */
    private static void running(Minecraft client) {
        lobby(client, true, 1);
        CsgoBuyClientState.setRooms(List.of(room(0, true, "LIVE")));
        CsgoMatchHudState.apply(true, false, "LIVE", 8, 3, 4, 13, 74, false, List.of(new CsgoMatchHudState.Face(client.player.getUUID(), "TaczSelfCheck", true)), List.of());
    }

    private static void details(Minecraft client, String scope, boolean owner) { details(client, scope, owner, false); }

    /** @param ready 所有人都准备好并确认了押注 */
    private static void details(Minecraft client, String scope, boolean owner, boolean ready) {
        List<CsgoRoomState.Member> members = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            members.add(new CsgoRoomState.Member(TaczDevUiShots.id(client, i), TaczDevUiShots.NAMES[i == 7 ? 10 : i], i % 2, ready || i % 3 != 2, i == 0, i != 5, ready || i == 1));
        }
        List<CsgoRoomState.Rule> rules = new ArrayList<>();
        for (String line : RULES.lines().toList()) {
            String[] p = line.split("\\|");
            rules.add(new CsgoRoomState.Rule(p[0], p[1], p[2], p[3], CsgoRoomState.Unit.valueOf(p[4]), p[5].isEmpty() ? List.of() : List.of(p[5].split("/")),
                    p[6], Integer.parseInt(p[7]), Integer.parseInt(p[8]), Integer.parseInt(p[9]), Integer.parseInt(p[10]), Integer.parseInt(p[11]),
                    p[12].equals("1")));
        }
        CsgoRoomState.set(new CsgoRoomState.Room(scope, "玩家房间 0", "DEFUSAL", owner ? "改过规则的房间没有官方奖励" : "只有房主可以改规则", owner, true, false,
                members, rules));
    }

    private static void rules(Minecraft client, boolean owner) {
        lobby(client, true, 1);
        details(client, "room0", owner);
        CsgoRulesScreen.open();
    }

    private static void admin(Minecraft client) {
        lobby(client, false, 3);
        List<RoomEntry> all = new ArrayList<>(CsgoBuyClientState.rooms());
        all.add(map("new_map_with_a_long_name", true));
        CsgoBuyClientState.setRooms(all);
        CsgoBuyClientState.setAdminDraftArenaId("map1234");
        TaczClientAccess.setScreen(client, new CsgoAdminScreen());
    }

    /** 画过一帧以后按一个按钮。 */
    static boolean press(Minecraft client, String button) {
        if (!(TaczClientAccess.screen(client) instanceof CsgoPage screen) || !screen.press(button, false)) return false;
        CsgoBuyClientState.setDraftChecklist("map1234 | T×5 CT×5 A✓ B✗ RESET✗ SPEC✓ 边界✗ | 冻结15s 回合115s C4 40s");
        CsgoBuyClientState.setAdminDraftPoint("T_SPAWN", "world 128.5 64.0 -220.5");
        return true;
    }
}
