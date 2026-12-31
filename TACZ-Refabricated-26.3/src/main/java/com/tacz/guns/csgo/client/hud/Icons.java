package com.tacz.guns.csgo.client.hud;

import com.tacz.guns.csgo.client.hud.Shape.Icon;

/** Own icons of the match UI, drawn from outlines in a square of 100 units; see {@link Mask#outline}. */
public final class Icons {
    private static final String VEST_PATH = "M29 6L40 6C41 19 59 19 60 6L71 6C71 20 77 29 90 33L86 58C84 63 83 68 83 73L83 91C66 97 34 97 17 91L17 73"
            + "C17 68 16 63 14 58L10 33C23 29 29 20 29 6Z M48 28H52V56H48Z M22 62H78V66H22Z M27 72H45V84H27Z M55 72H73V84H55Z";

    public static final Shape VEST = new Icon(VEST_PATH);
    public static final Shape VEST_HELMET = new Icon("M27 33C24 12 36 3 51 3C67 3 77 14 75 31L78 40L67 41L64 30L41 30C38 32 37 36 36 41L27 41Z T0.58 21 41 " + VEST_PATH);
    public static final Shape KIT = new Icon("M47 43L36 32C30 23 33 11 41 4L45 7L45 25L49 31Z M53 43L64 32C70 23 67 11 59 4L55 7L55 25L51 31Z O50 50 10 O50 50 4 "
            + "M41 56L46 61C39 71 35 82 34 96L22 95C23 79 30 66 41 56Z M59 56L54 61C61 71 65 82 66 96L78 95C77 79 70 66 59 56Z");
    public static final Shape FLASH = new Icon("M42 5H56V13H42Z M59 5L71 10L68 47L63 47L64 16L59 14Z O30 14 9 O30 14 5.5 M38 16H60V25H38Z M35 28H60V86H35Z "
            + "O42 37 3.2 O53 37 3.2 O42 49 3.2 O53 49 3.2 O42 61 3.2 O53 61 3.2 O42 73 3.2 O53 73 3.2 M32 89H63V96H32Z");
    public static final Shape SMOKE = new Icon("M42 4H56V11H42Z M59 4L72 9L69 48L64 48L65 15L59 13Z O30 12 8 O30 12 4.8 M36 14H60V22H36Z M31 25H61V44H31Z M31 48H61V57H31Z M31 61H61V96H31Z");
    public static final Shape HE = new Icon("M41 5H57V14H41Z M60 5L75 11L72 44L66 40L67 17L60 14Z O28 15 9 O28 15 5.5 M38 17H60V26C54 24 44 24 38 26Z "
            + "M22 56C24 41 35 30 49 30C63 30 74 41 76 56Z M22 60H76C76 64 75 67 74 70H24C23 67 22 64 22 60Z M26 74H72C67 84 59 90 49 90C39 90 31 84 26 74Z");
    public static final Shape FIRE = new Icon("M52 4C56 22 78 34 78 62C78 82 66 95 50 95C33 95 21 82 21 64C21 50 29 42 35 32C38 40 40 44 45 46C48 34 44 18 52 4Z "
            + "M50 55C52 64 62 68 62 78C62 85 57 89 50 89C43 89 38 85 38 77C38 70 42 67 44 62C46 65 47 66 48 66C49 62 49 59 50 55Z");
    /** A can with a flame on it, and one with the waves of a sound. */
    public static final Shape INCENDIARY = new Icon("M38 3H62V13H72L80 40H73L66 22V26H34V13H38Z M30 30H70V94H30Z M50 38C52 47 62 52 62 65C62 75 57 82 50 82C43 82 38 75 38 66C38 59 42 56 43 51C45 54 46 55 47 55C49 49 49 44 50 38Z");
    public static final Shape DECOY = new Icon("M28 3H52V13H62L70 40H63L56 22V26H24V13H28Z M20 30H60V94H20Z M28 40H52V46H28Z M28 54H52V60H28Z M67 47L73 43C80 55 80 69 73 81L67 77C72 68 72 56 67 47Z M79 39L85 35C95 52 95 72 85 89L79 85C87 71 87 53 79 39Z");
    public static final Shape C4 = new Icon("M32 12H68V22H32Z M8 25H92V82H8Z M17 33V51H52V33Z M58 33V41H66V33Z M74 33V41H82V33Z M58 45V53H66V45Z M74 45V53H82V45Z M17 60V73H82V60Z M25 64H74V69H25Z");
    public static final Shape SHIELD = new Icon("M50 4L88 17V48C88 71 74 87 50 97C26 87 12 71 12 48V17Z");
    /** Armour with a helmet. */
    public static final Shape SHIELD_HELMET = new Icon("M50 4L88 17V48C88 71 74 87 50 97C26 87 12 71 12 48V17Z "
            + "M30 55C27 35 37 24 51 24C66 24 74 35 72 50L75 59L64 60L61 50H42C39 53 38 57 38 62H30Z");
    public static final Shape BULLET = new Icon("M50 3C61 13 66 25 66 38V42H34V38C34 25 39 13 50 3Z M34 46H66V86H34Z M31 89H69V97H31Z");
    public static final Shape MAGAZINE = new Icon("M30 4H68V16H30Z M29 21H69L79 90L41 97Z");
    public static final Shape HEADSHOT = new Icon("M50 6C73 6 87 21 87 42C87 54 81 63 74 70V90H34V77H20V60L9 54L20 38C22 18 33 6 50 6Z O54 40 17 O54 40 11 M51 18H57V33H51Z M51 47H57V62H51Z M32 37H47V43H32Z M61 37H76V43H61Z");
    public static final Shape SKULL = new Icon("M50 6C75 6 89 22 89 43C89 57 83 65 75 70V90H63V78H56V90H44V78H37V90H25V70C17 65 11 57 11 43C11 22 25 6 50 6Z O33 47 10 O67 47 10 M50 58L56 69H44Z");
    public static final Shape STAR = new Icon("M50 5L63 35L96 38L71 60L78 92L50 75L22 92L29 60L4 38L37 35Z");
    public static final Shape UNDO = new Icon("M40 14V32C72 32 90 48 90 82C80 62 66 55 40 56V76L8 45Z");
    public static final Shape LEFT = new Icon("M72 12L26 50L72 88Z");
    public static final Shape RIGHT = new Icon("M28 12L74 50L28 88Z");
    /** A thinner one for the edge of the screen; it points to the right. */
    public static final Shape ARROW = new Icon("M20 10L88 50L20 90L36 50Z");
    /** The same for what is below it, wider than high. */
    public static final Shape DOWN = new Icon("M4 24H96L50 84Z");
    /** A ping: a pin whose tip stands on the place, and a diamond with a sign in it for an enemy. */
    public static final Shape PIN = new Icon("M50 96L22 52C5 25 24 2 50 2C76 2 95 25 78 52Z");
    public static final Shape PIN_HOLE = new Icon("O50 35 13");
    public static final Shape DIAMOND = new Icon("M50 1L99 50L50 99L1 50Z");
    public static final Shape DIAMOND_INSIDE = new Icon("M50 9L91 50L50 91L9 50Z");
    public static final Shape WARNING = new Icon("M45 24H55V56H45Z M45 64H55V75H45Z");
    /** Around something at its left. */
    public static final Shape ARC = new Icon("M56 2C84 26 84 74 56 98L48 90C70 68 70 32 48 10Z");
    public static final Shape DOT = new Icon("O50 50 48");
    /** On the radar in front of a {@link #DOT}, where the player looks; it points to the right. */
    public static final Shape NOSE = new Icon("M69 27L99 50L69 73Z");
    public static final Shape CROSS = new Icon("M22 8L50 36L78 8L92 22L64 50L92 78L78 92L50 64L22 92L8 78L36 50L8 22Z");
    public static final Shape CLOCK = new Icon("O50 50 44 O50 50 35 M46 24H54V47L69 59L64 65L46 52Z");
    public static final Shape CHECK = new Icon("M10 52L22 40L42 60L80 18L92 30L42 84Z");
    public static final Shape PLUS = new Icon("M43 12H57V43H88V57H57V88H43V57H12V43H43Z");
    public static final Shape CART = new Icon("M4 12H20L25 26H94L84 64H32L15 20H4Z M36 35L40 55H77L82 35Z O40 82 8 O75 82 8");
    public static final Shape BLIND = new Icon("M4 50C16 28 32 18 50 18C68 18 84 28 96 50C84 72 68 82 50 82C32 82 16 72 4 50Z O50 50 21 O50 50 10");
    /** Through smoke, through a wall, without the scope, in the air. */
    public static final Shape THROUGH_SMOKE = new Icon("M22 78C8 78 2 66 8 55C2 40 18 28 30 34C36 14 66 14 71 34C88 30 99 46 92 58C98 68 90 78 78 78Z");
    public static final Shape WALL = new Icon("M6 14H46V34H6Z M52 14H94V34H52Z M6 40H24V60H6Z M30 40H70V60H30Z M76 40H94V60H76Z M6 66H46V86H6Z M52 66H94V86H52Z");
    public static final Shape NO_SCOPE = new Icon("O50 50 44 O50 50 36 M46 18H54V44H46Z M46 56H54V82H46Z M18 46H44V54H18Z M56 46H82V54H56Z");
    public static final Shape JUMP = new Icon("M50 6L78 38H60V62H40V38H22Z M20 74H80V86H20Z");
    /** The sign of the counter-terrorists; the terrorists have the {@link #STAR} alone. */
    public static final Shape COUNTER_TERRORISTS = new Icon("M50 3L88 16V48C88 71 74 87 50 97C26 87 12 71 12 48V16Z M50 11L19 22V48C19 67 30 80 50 89C70 80 81 67 81 48V22Z "
            + "M50 24L57 41L75 42L61 54L66 72L50 62L34 72L39 54L25 42L43 41Z");

    private Icons() {}

    /** What stands for something the shop sells or a kill was made with; null when the client has no picture. */
    public static Shape of(String item) {
        return switch (item) {
            case "KEVLAR" -> VEST;
            case "KEVLAR_HELMET" -> VEST_HELMET;
            case "DEFUSE_KIT" -> KIT;
            case "c4", "lrtactical:c4" -> C4;
            case "lrtactical:m67" -> HE;
            case "lrtactical:flash_grenade" -> FLASH;
            case "lrtactical:smoke_grenade" -> SMOKE;
            case "lrtactical:molotov" -> FIRE;
            case "lrtactical:incendiary_grenade" -> INCENDIARY;
            case "lrtactical:decoy_grenade" -> DECOY;
            default -> Silhouette.of(item);
        };
    }
}
