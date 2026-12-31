package com.tacz.guns.csgo.client;

import com.tacz.guns.cs2data.Cs2WeaponRegistry;
import com.tacz.guns.csgo.client.CsgoBuyClientState.Entry;
import com.tacz.guns.csgo.client.CsgoBuyGroups.Group;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CsgoBuyGroupsTest {
    /** The shop.yml of the server plugin: category|id|name. */
    private static final String SHOP = """
            PISTOL|cs2guns:glock_17_gold|Glock-18 黄金
            PISTOL|cs2guns:glock_17_wave|Glock-18 水纹
            PISTOL|cs2_wt:glock_18|Glock-18
            PISTOL|cs2guns:usp_naodong|USP-S 脑洞
            PISTOL|cs2guns:usp_yeshou|USP-S 野兽
            PISTOL|cs2_wt:usp|USP-S
            PISTOL|lradd:p250|P250
            PISTOL|cs2guns:deagle_fire|Desert Eagle 火焰
            PISTOL|cs2guns:deagle_zongheng|Desert Eagle 纵横
            PISTOL|cs2guns:deagle_jumang|Desert Eagle 巨蟒
            PISTOL|cs2_wt:deagle|Desert Eagle
            RIFLE|cs2guns:ak47_red|AK-47 赤红
            RIFLE|cs2guns:ak47_yehe_gold|AK-47 野荷金
            RIFLE|cs2guns:ak47_sakura|AK-47 樱花
            RIFLE|cs2_wt:ak47|AK-47
            RIFLE|cs2_wt:galilar|Galil AR
            RIFLE|lradd:sg553|SG 553
            RIFLE|lradd:famas|FAMAS
            RIFLE|cs2guns:m4a4_fcjy|M4A4 飞翠流玉
            RIFLE|cs2guns:m4a4_fswj|M4A4 福寿万疆
            RIFLE|cs2guns:m4a4_paoxiao|M4A4 咆哮
            RIFLE|cs2guns:m4a1s_dhcl|M4A1-S 渐变
            RIFLE|cs2guns:m4a1s_taix|M4A1-S 太希
            RIFLE|cs2_wt:m4a1|M4A1-S
            RIFLE|lradd:aug|AUG
            SNIPER|cs2guns:awp_beng|AWP 崩
            SNIPER|cs2guns:awp_longju|AWP 龙狙
            SNIPER|cs2guns:awp_longju_gold|AWP 龙狙金
            SNIPER|cs2guns:awp_maomaogougou|AWP 猫狗
            SNIPER|cs2_wt:awp|AWP
            SMG|cs2_wt:mac10|MAC-10
            SMG|cs2_wt:mp9|MP9
            SMG|zyadd:ump45_fushe|UMP-45 辐射
            SMG|zyadd:ump45_jianbian|UMP-45 渐变
            SMG|zyadd:mp5_tanyuan|MP5-SD 碳元
            SMG|lradd:p90|P90
            SHOTGUN|cs2_wt:nova|Nova
            SHOTGUN|cs2_wt:xm1014|XM1014
            SHOTGUN|cs2_wt:sawedoff|截短霰弹枪
            SHOTGUN|cs2_wt:mag7|MAG-7
            GRENADE|lrtactical:m67|高爆手雷
            GRENADE|lrtactical:flash_grenade|闪光弹
            GRENADE|lrtactical:smoke_grenade|烟雾弹
            GEAR|KEVLAR|凯夫拉护甲
            GEAR|KEVLAR_HELMET|凯夫拉+头盔
            GEAR|DEFUSE_KIT|拆弹器
            GEAR|x27:zeusx27|电击枪 Zeus x27
            KNIFE|cs2knife:t_knife|T 默认小刀
            KNIFE|cs2knife:ct_knife|CT 默认小刀
            KNIFE|cs2knife:butterfly_knife|蝴蝶刀
            KNIFE|cs2knife:butterfly_knife_asiimov|蝴蝶刀 二西莫夫
            KNIFE|cs2knife:butterfly_knife_web|蝴蝶刀 深红之网
            KNIFE|cs2knife:karambit|爪刀
            KNIFE|cs2knife:karambit_fade|爪刀 渐变
            KNIFE|cs2knife:m9|M9 刺刀
            KNIFE|cs2knife:m9_dammadoppler_special|M9 大马多普勒
            KNIFE|cs2knife:m9_wet|M9 潮湿
            """;

    private static List<Entry> shop() {
        List<Entry> entries = new ArrayList<>();
        for (String line : SHOP.lines().toList()) {
            String[] p = line.split("\\|");
            entries.add(new Entry(p[1], p[2], p[0], 100, true));
        }
        return entries;
    }

    private static Function<String, String> weapons() throws IOException {
        return Cs2WeaponRegistry.loadFromClasspath().mapper()::weaponId;
    }

    private static Group of(List<Group> groups, String id) {
        return groups.stream().filter(group -> group.find(id) != null).findFirst().orElseThrow();
    }

    @Test
    void oneCardPerWeapon() throws IOException {
        List<Group> groups = CsgoBuyGroups.of(shop(), weapons());
        assertEquals(List.of("Glock-18", "USP-S", "P250", "Desert Eagle", "AK-47", "Galil AR", "SG 553", "FAMAS", "M4A4", "M4A1-S", "AUG", "AWP",
                        "MAC-10", "MP9", "UMP-45", "MP5-SD", "P90", "Nova", "XM1014", "截短霰弹枪", "MAG-7", "高爆手雷", "闪光弹", "烟雾弹",
                        "凯夫拉护甲", "凯夫拉+头盔", "拆弹器", "电击枪 Zeus x27", "T 默认小刀", "CT 默认小刀", "蝴蝶刀", "爪刀", "M9 刺刀"),
                groups.stream().map(Group::title).toList());
        assertEquals(4, of(groups, "cs2_wt:ak47").skins().size());
        assertEquals(5, of(groups, "cs2_wt:awp").skins().size());
        assertEquals(4, of(groups, "cs2_wt:deagle").skins().size());
        assertEquals(3, of(groups, "cs2knife:butterfly_knife").skins().size());
        assertEquals(2, of(groups, "cs2knife:karambit").skins().size());
        assertEquals(3, of(groups, "cs2knife:m9").skins().size());
        Group m9 = of(groups, "cs2knife:m9");
        assertEquals("潮湿", m9.skin(m9.find("cs2knife:m9_wet")));
        assertEquals("原版", m9.skin(m9.find("cs2knife:m9")));
    }

    @Test
    void unknownGunsGroupByModelOnly() {
        List<Entry> entries = List.of(new Entry("a:x_red", "X 红", "RIFLE", 1, true), new Entry("a:x", "X", "RIFLE", 2, true),
                new Entry("a:xy", "XY", "RIFLE", 1, true), new Entry("b:x_blue", "X 蓝", "RIFLE", 1, true), new Entry("a:x_p", "X P", "PISTOL", 1, true));
        List<Group> groups = CsgoBuyGroups.of(entries, id -> null);
        assertEquals(List.of("a:x", "a:xy", "b:x_blue", "a:x_p"), groups.stream().map(Group::key).toList());
        assertEquals(2, groups.getFirst().skins().size());
        assertEquals("X", groups.getFirst().title());
    }

    @Test
    void shownSkin() throws IOException {
        Group ak = of(CsgoBuyGroups.of(shop(), weapons()), "cs2_wt:ak47");
        Map<String, Integer> none = Map.of();
        assertEquals("cs2guns:ak47_red", ak.shown(null, id -> none.getOrDefault(id, 0)).id());
        assertEquals("cs2guns:ak47_red", ak.shown("cs2guns:ak47_gone", id -> 0).id());
        assertEquals("cs2_wt:ak47", ak.shown("cs2_wt:ak47", id -> 0).id());
        assertEquals("cs2guns:ak47_sakura", ak.shown("cs2_wt:ak47", id -> id.equals("cs2guns:ak47_sakura") ? 2700 : 0).id());
        assertEquals("cs2_wt:ak47", ak.step(ak.skins().getFirst(), -1).id());
        assertEquals("cs2guns:ak47_red", ak.step(ak.skins().getLast(), 1).id());
    }

    @Test
    void choiceSurvivesRestartAndBrokenFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("csgo_buy_skins.json");
        CsgoBuySkins skins = new CsgoBuySkins(file);
        assertNull(skins.get("ak_47"));
        skins.put("ak_47", "cs2guns:ak47_sakura");
        skins.save();
        assertEquals("cs2guns:ak47_sakura", new CsgoBuySkins(file).get("ak_47"));
        for (int i = 0; i < CsgoBuySkins.MOST; i++) skins.put("w" + i, "a:b");
        assertNull(skins.get("ak_47"));
        Files.writeString(file, "{broken");
        assertNull(new CsgoBuySkins(file).get("ak_47"));
        Files.writeString(file, "[1]");
        assertNull(new CsgoBuySkins(file).get("ak_47"));
    }
}
