package cn.yaoguang.csgoarena.domain;

import cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * One setting of a custom room. Each has the value CS2 plays with and hard limits; a room
 * only stores what somebody has set, see {@link RoomRules}. Percentages, seconds and money
 * are whole numbers; {@link Unit#TENTHS} counts tenths of a second.
 */
public enum RoomRule {
    ROUNDS_TO_WIN("rounds-to-win", "获胜回合数", Unit.COUNT, 13, 2, 30, 1, GameMode.DEFUSAL),
    KILLS_TO_WIN("kills-to-win", "获胜击杀数", Unit.COUNT, 100, 50, 200, 10, GameMode.TEAM_DEATHMATCH),
    FREEZE_TIME("freeze-time", "准备时间", Unit.SECONDS, 15, 1, 300, 1, null) {
        @Override public int standard(GameMode mode) { return mode == GameMode.TEAM_DEATHMATCH ? 10 : 15; }
    },
    ROUND_TIME("round-time", "回合时间", Unit.SECONDS, 115, 20, 1800, 5, null) {
        @Override public int standard(GameMode mode) { return mode == GameMode.TEAM_DEATHMATCH ? 600 : 115; }
    },
    /** mp_buytime: how long the shop stays open after the freeze time. */
    BUY_TIME("buy-time", "开打后可购买", Unit.SECONDS, 20, 0, 300, 5, GameMode.DEFUSAL),
    PLANT_TIME("plant-time", "下包时间", Unit.TENTHS, 32, 5, 200, 1, GameMode.DEFUSAL),
    DEFUSE_TIME("defuse-time", "拆包时间", Unit.TENTHS, 100, 5, 300, 5, GameMode.DEFUSAL),
    DEFUSE_KIT_TIME("defuse-kit-time", "有钳子的拆包时间", Unit.TENTHS, 50, 5, 300, 5, GameMode.DEFUSAL),
    /** mp_warmuptime_all_players_connected: everybody is there and ready before a match of ours begins. */
    WARMUP("warmup", "热身时间", Unit.SECONDS, 15, 0, 120, 5, GameMode.DEFUSAL) {
        @Override public String text(int value) { return value == 0 ? "没有热身" : super.text(value); }
    },
    /** mp_halftime. */
    HALF_TIME("half-time", "半场换边", Unit.SWITCH, 1, 0, 1, 1, GameMode.DEFUSAL),
    /** mp_halftime_duration. */
    HALF_BREAK("half-time-break", "中场休息", Unit.SECONDS, 15, 0, 120, 5, GameMode.DEFUSAL) {
        @Override public String text(int value) { return value == 0 ? "不休息" : super.text(value); }
    },
    /** mp_team_timeout_max as the matchmaking plays it (gamemode_competitive_tmm.cfg). */
    TIMEOUTS("timeouts", "每队暂停次数", Unit.COUNT, 3, 0, 9, 1, GameMode.DEFUSAL) {
        @Override public String text(int value) { return value == 0 ? "不能暂停" : super.text(value); }
    },
    /** mp_team_timeout_time as the matchmaking plays it. */
    TIMEOUT_TIME("timeout-time", "每次暂停多久", Unit.SECONDS, 31, 10, 300, 1, GameMode.DEFUSAL),
    /** sv_vote_issue_surrrender_allowed (Valve writes it with three r). */
    SURRENDER("surrender", "可以投降", Unit.SWITCH, 1, 0, 1, 1, GameMode.DEFUSAL),
    /** sv_vote_issue_kick_allowed; never in a room with a stake. */
    VOTE_KICK("vote-kick", "可以投票踢人", Unit.SWITCH, 1, 0, 1, 1, GameMode.DEFUSAL),
    /** mp_overtime_enable; without it a match can end in a draw. */
    OVERTIME("overtime", "平分后打加时", Unit.SWITCH, 1, 0, 1, 1, GameMode.DEFUSAL),
    START_MONEY("start-money", "起始金钱", Unit.MONEY, 800, 0, 60000, 100, GameMode.DEFUSAL),
    OVERTIME_MONEY("overtime-money", "加时起始金钱", Unit.MONEY, 10000, 0, 60000, 500, GameMode.DEFUSAL),
    MAX_MONEY("max-money", "金钱上限", Unit.MONEY, 16000, 800, 60000, 1000, GameMode.DEFUSAL),
    /** What the shop sells and everybody starts with; see WeaponGroupPolicy. */
    WEAPONS("weapons", "可用武器", Unit.CHOICE, 0, 0, 3, 1, null, "全部", "只用手枪", "只用狙击枪", "只用刀"),
    /** mp_death_drop_grenade: gamemode_competitive.cfg sets 3, all of them. */
    DEATH_GRENADES("death-grenades", "阵亡时掉的手雷", Unit.CHOICE, 0, 0, 2, 1, null, "全部", "只掉一个", "不掉"),
    START_HEALTH("start-health", "起始生命", Unit.POINTS, 100, 10, 500, 10, null),
    /** mp_free_armor. */
    START_ARMOR("start-armor", "每回合送护甲", Unit.CHOICE, 0, 0, 2, 1, null, "不送", "防弹衣", "防弹衣和头盔"),
    FALL_DAMAGE("fall-damage", "摔落伤害", Unit.PERCENT, 100, 0, 200, 10, null),
    /** mp_round_restart_delay; 0 waits for the end of the music that belongs to the win. */
    ROUND_END_TIME("round-end-time", "回合结束后停顿", Unit.SECONDS, 7, 0, 30, 1, GameMode.DEFUSAL) {
        @Override public String text(int value) { return value == 0 ? "跟着胜利音乐" : super.text(value); }
    },
    BOMB_TIME("bomb-time", "C4 爆炸倒计时", Unit.SECONDS, 40, 5, 300, 5, GameMode.DEFUSAL),
    /** 0: the wave follows open paths as in CS2; 1: straight through walls, which only weaken it. */
    C4_BLAST("c4-blast", "C4 爆炸方式", Unit.CHOICE, 0, 0, 1, 1, GameMode.DEFUSAL, "冲击波，不穿墙", "直线，能穿墙"),
    /** Longest way at which the blast kills somebody who has the health the room starts with. */
    C4_RANGE("c4-range", "C4 致命距离", Unit.BLOCKS, 49, 10, 64, 1, GameMode.DEFUSAL),
    /** Share of the speed each weapon has in CS2. */
    RUN_SPEED("run-speed", "跑步速度", Unit.PERCENT, 100, 50, 200, 5, null),
    /** ff_damage_reduction_bullets; the deathmatch keeps teammates safe from guns and knives. */
    FRIENDLY_FIRE_GUNS("friendly-fire-guns", "队友枪伤", Unit.PERCENT, 33, 0, 100, 1, null) {
        @Override public int standard(GameMode mode) { return mode == GameMode.TEAM_DEATHMATCH ? 0 : 33; }
    },
    /** ff_damage_reduction_other. */
    FRIENDLY_FIRE_OTHER("friendly-fire-other", "队友刀伤和火伤", Unit.PERCENT, 40, 0, 100, 5, null) {
        @Override public int standard(GameMode mode) { return mode == GameMode.TEAM_DEATHMATCH ? 0 : 40; }
    },
    /** ff_damage_reduction_grenade. */
    FRIENDLY_FIRE_GRENADES("friendly-fire-grenades", "队友手雷伤害", Unit.PERCENT, 85, 0, 100, 5, null),
    /** ff_damage_reduction_grenade_self. */
    SELF_DAMAGE("self-damage", "自己手雷伤自己", Unit.PERCENT, 100, 0, 100, 5, null),
    /** mp_autokick for idling. Valve does not say after how long, so nobody is taken out unless the room asks for it. */
    IDLE_KICK("idle-kick", "踢出挂机的人", Unit.CHOICE, 0, 0, 5, 1, GameMode.DEFUSAL,
            "不踢", "1 回合后", "2 回合后", "3 回合后", "4 回合后", "5 回合后"),
    /** mp_autokick for damage to the own team, see {@link TeamDamage}. */
    TEAM_DAMAGE_KICK("team-damage-kick", "踢出打队友的人", Unit.SWITCH, 1, 0, 1, 1, GameMode.DEFUSAL),
    /** mp_forcecamera: whom dead players may watch. In a deathmatch they are back before they could watch anybody. */
    SPECTATE("spectate", "阵亡后观战", Unit.CHOICE, 0, 0, 1, 1, GameMode.DEFUSAL, "只看队友", "看所有人"),
    /** spec_freeze_time. */
    KILLER_VIEW("killer-view", "阵亡后看着击杀者", Unit.SECONDS, 2, 0, 5, 1, GameMode.DEFUSAL) {
        @Override public String text(int value) { return value == 0 ? "直接看队友" : super.text(value); }
    },
    /** sv_disable_radar, the other way round. */
    RADAR("radar", "雷达", Unit.SWITCH, 1, 0, 1, 1, null),
    /** sv_teamid_overhead. */
    TEAM_NAMES("team-names", "队友头顶的名字", Unit.SWITCH, 1, 0, 1, 1, null),
    /** CS2 has no such mark; it tells of hits through a smoke or a wall. */
    HIT_MARKER("hit-marker", "准星上的命中标记", Unit.SWITCH, 0, 0, 1, 1, null),
    /** Off, a barrier is what a player clip is in CS2: it stops players and nothing that flies. */
    BARRIERS("barriers-stop-shots", "隐形方块挡子弹和手雷", Unit.SWITCH, 0, 0, 1, 1, null),
    DOORS("doors", "可以开门", Unit.SWITCH, 0, 0, 1, 1, null);

    /** Headings of the rules screen, in its order. */
    public enum Group {
        ROUNDS("回合"), BOMB("C4"), MONEY("经济和武器"), PLAYER("玩家"), FRIENDLY_FIRE("队友和自己的伤害"), MAP("地图");

        private final String label;

        Group(String label) { this.label = label; }

        public String label() { return label; }
    }

    public enum Unit { COUNT, PERCENT, SECONDS, TENTHS, MONEY, POINTS, BLOCKS, SWITCH, CHOICE }

    private final String key;
    private final String label;
    private final Unit unit;
    private final int standard;
    private final int min;
    private final int max;
    private final int step;
    private final GameMode only;
    private final List<String> choices;

    RoomRule(String key, String label, Unit unit, int standard, int min, int max, int step, GameMode only,
             String... choices) {
        this.key = key;
        this.label = label;
        this.unit = unit;
        this.standard = standard;
        this.min = min;
        this.max = max;
        this.step = step;
        this.only = only;
        this.choices = List.of(choices);
    }

    /** The name it is stored under; never changes. */
    public String key() { return key; }

    public String label() { return label; }

    public Unit unit() { return unit; }

    /** The names of a {@link Unit#CHOICE}, in the order of its values. */
    public List<String> choices() { return choices; }

    public Group group() {
        return switch (this) {
            case ROUNDS_TO_WIN, KILLS_TO_WIN, WARMUP, FREEZE_TIME, ROUND_TIME, ROUND_END_TIME, HALF_TIME, HALF_BREAK, TIMEOUTS, TIMEOUT_TIME, SURRENDER, OVERTIME -> Group.ROUNDS;
            case PLANT_TIME, DEFUSE_TIME, DEFUSE_KIT_TIME, BOMB_TIME, C4_BLAST, C4_RANGE -> Group.BOMB;
            case BUY_TIME, START_MONEY, OVERTIME_MONEY, MAX_MONEY, WEAPONS, DEATH_GRENADES -> Group.MONEY;
            case START_HEALTH, START_ARMOR, FALL_DAMAGE, RUN_SPEED, IDLE_KICK, VOTE_KICK, SPECTATE, KILLER_VIEW, RADAR, TEAM_NAMES, HIT_MARKER -> Group.PLAYER;
            case FRIENDLY_FIRE_GUNS, FRIENDLY_FIRE_OTHER, FRIENDLY_FIRE_GRENADES, SELF_DAMAGE, TEAM_DAMAGE_KICK -> Group.FRIENDLY_FIRE;
            case BARRIERS, DOORS -> Group.MAP;
        };
    }

    /** One sentence for players about what it does. */
    public String hint() {
        return switch (this) {
            case ROUNDS_TO_WIN -> "先赢这么多回合的队伍赢得比赛";
            case KILLS_TO_WIN -> "先拿到这么多击杀的队伍赢得比赛";
            case FREEZE_TIME -> "回合开始前不能走动、只能买装备的时间";
            case ROUND_TIME -> "开打后到时间用完为止；下包后改为 C4 倒计时";
            case ROUND_END_TIME -> "分出胜负后到下一回合开始的时间，0 表示等胜利音乐放完";
            case WARMUP -> "比赛开始前先打一会儿：阵亡后马上重生，金钱是上限，不计分；房主可以提前结束";
            case HALF_TIME -> "打满一半回合后双方交换阵营";
            case HALF_BREAK -> "上下半场之间、进加时之前休息多久";
            case TIMEOUTS -> "队伍投票通过后，在准备时间里暂停比赛；每个加时另有一次";
            case TIMEOUT_TIME -> "一次暂停让准备时间多这么久";
            case SURRENDER -> "有队友离开比赛以后，剩下的人可以投票认输；押注和正常输掉一样算";
            case VOTE_KICK -> "队伍至少有三个人时，可以投票把一个队友请出比赛；押注的房间一律不能";
            case OVERTIME -> "关掉后，比分打平就算平局";
            case PLANT_TIME -> "按住多久才能装好 C4";
            case DEFUSE_TIME -> "没有拆弹钳时拆除 C4 要多久";
            case DEFUSE_KIT_TIME -> "有拆弹钳时拆除 C4 要多久";
            case BOMB_TIME -> "装好 C4 后过多久爆炸";
            case C4_BLAST -> "冲击波沿着能走通的路传播；直线会穿墙，墙只会减弱伤害";
            case C4_RANGE -> "满血不穿护甲时，离 C4 这么远以内会被炸死";
            case BUY_TIME -> "开打后还能在出生点买多久";
            case START_MONEY -> "上下半场第一回合有多少钱";
            case OVERTIME_MONEY -> "加时赛每半场开始时有多少钱";
            case MAX_MONEY -> "最多能存多少钱";
            case WEAPONS -> "商店只卖这一类，开局也只发这一类";
            case DEATH_GRENADES -> "只掉一个时是手里拿着的那个，没拿着就是最贵的；别人可以捡";
            case START_HEALTH -> "每回合开始时的生命值";
            case START_ARMOR -> "每回合开始时免费送的护甲";
            case FALL_DAMAGE -> "从高处落下受到的伤害，和 CS2 相比";
            case RUN_SPEED -> "所有武器的移动速度，和 CS2 相比";
            case IDLE_KICK -> "连续这么多回合完全没有操作就离开比赛；押注和自己离开一样算";
            case SPECTATE -> "阵亡后能看谁的视角";
            case KILLER_VIEW -> "先从倒下的地方看向击杀你的人，再去看队友；按换人的键可以跳过";
            case RADAR -> "左上角的雷达：队友一直看得到，敌人要有队友看见才出现";
            case TEAM_NAMES -> "隔着墙也能看到队友头顶的名字；敌人的名字从来不显示";
            case HIT_MARKER -> "打中人时准星上出现叉号；隔着烟和墙打中也看得到，所以平时关着";
            case FRIENDLY_FIRE_GUNS -> "打中队友时枪的伤害还剩多少";
            case FRIENDLY_FIRE_OTHER -> "刀和燃烧弹对队友的伤害还剩多少";
            case FRIENDLY_FIRE_GRENADES -> "手雷对队友的伤害还剩多少";
            case SELF_DAMAGE -> "自己的手雷对自己的伤害还剩多少";
            case TEAM_DAMAGE_KICK -> "整场打掉队友超过 200 点血会警告，超过 300 点就离开比赛；回合刚开打就打掉超过 50 点也是；押注和自己离开一样算";
            case BARRIERS -> "平时隐形方块（屏障）只挡人；把它当墙用的地图才打开";
            case DOORS -> "门、活板门和栅栏门可以开关，每回合开始时全部变回原样；关掉时地图上的东西都不能动";
        };
    }

    /** Only an admin sets it, for the map: it says how the map is built. Every room on it has the same, whatever its mode. */
    public boolean ofMap() { return group() == Group.MAP; }

    public int min() { return min; }

    public int max() { return max; }

    /** What one click changes. */
    public int step() { return step; }

    /** What CS2 plays with. */
    public int standard(GameMode mode) { return standard; }

    public boolean appliesTo(GameMode mode) { return only == null || only == mode; }

    public int clamp(int value) { return Math.max(min, Math.min(max, value)); }

    /** The value as players read it. */
    public String text(int value) {
        return switch (unit) {
            case COUNT, POINTS -> Integer.toString(value);
            case PERCENT -> value == 0 ? "关" : value + "%";
            case SECONDS -> value + " 秒";
            case TENTHS -> value % 10 == 0 ? value / 10 + " 秒" : String.format(Locale.ROOT, "%.1f 秒", value / 10.0);
            case MONEY -> "$" + value;
            case BLOCKS -> value + " 格";
            case SWITCH -> value == 0 ? "关" : "开";
            case CHOICE -> choices.get(clamp(value));
        };
    }

    public static Optional<RoomRule> byKey(String key) {
        return Arrays.stream(values()).filter(rule -> rule.key.equalsIgnoreCase(key)).findFirst();
    }

    /** The rules a room of this mode can set, in menu order. */
    public static List<RoomRule> of(GameMode mode) {
        return Arrays.stream(values()).filter(rule -> rule.appliesTo(mode)).toList();
    }
}
