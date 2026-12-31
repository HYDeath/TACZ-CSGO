package cn.yaoguang.taczbridge.network;

/**
 * TACZ custom-payload channel IDs, extracted from the Fabric mod source.
 *
 * <p>C2S channels carry requests from the TACZ Fabric client to the server.
 * S2C channels carry state responses from the server to the TACZ Fabric client.
 *
 * <p>All IDs use the format {@code tacz:<action>}. Current clients receive every S2C
 * body on the single channel {@code tacz:mux}; these ids stay the logical names
 * inside that frame. Older clients still receive each id as its own channel.
 */
public final class TaczChannels {
    public static boolean isKnownC2S(String channel) {
        return channel != null && switch (channel) {
            case C2S_SHOOT, C2S_RELOAD, C2S_CANCEL_RELOAD, C2S_DRAW_GUN,
                    C2S_AIM, C2S_PLAYER_ZOOM, C2S_BOLT, C2S_FIRE_SELECT,
                    C2S_MELEE, C2S_LR_MELEE, C2S_LR_THROW, C2S_SYNC_TIMESTAMP,
                    C2S_PLAYER_REFIT, C2S_UNLOAD_ATTACHMENT, C2S_PROXY_LASER_COLOR, C2S_BOMB_PLANT,
                    C2S_BOMB_CANCEL_PLANT, C2S_BOMB_DEFUSE, C2S_BOMB_CANCEL_DEFUSE, C2S_CRAFT,
                    C2S_CSGO_ACTION, C2S_CSGO_WALK, C2S_CSGO_USE, C2S_CSGO_PIN, C2S_CSGO_PING, C2S_CSGO_RADIO, C2S_CSGO_SILENCER, C2S_CRAWL, C2S_SHOT_AIM -> true;
            default -> false;
        };
    }

    /**
     * Whether somebody has to be at the keyboard for it: a client reloads, bolts and draws by itself, and
     * tells twice a second that the key to walk is not held.
     */
    public static boolean isKeyPress(String channel, byte[] message) {
        return channel != null && switch (channel) {
            case C2S_SHOOT, C2S_PLAYER_ZOOM, C2S_FIRE_SELECT, C2S_MELEE, C2S_LR_MELEE, C2S_LR_THROW,
                    C2S_BOMB_PLANT, C2S_BOMB_DEFUSE, C2S_CSGO_USE, C2S_CSGO_PING, C2S_CSGO_RADIO, C2S_CSGO_SILENCER -> true;
            case C2S_AIM, C2S_CSGO_WALK, C2S_CSGO_PIN -> message != null && message.length > 0 && message[0] != 0;
            default -> false;
        };
    }

    private TaczChannels() {}


    // ── C2S (client → server) ─────────────────────────────────────────────────

    /** Player fires the gun. Payload: long timestamp, float chargeProgress. */
    public static final String C2S_SHOOT         = "tacz:c2s_player_shoot";
    /** Player starts or interrupts reload. Payload: empty. */
    public static final String C2S_RELOAD        = "tacz:c2s_player_reload";
    /** Player cancels reload mid-animation. Payload: empty. */
    public static final String C2S_CANCEL_RELOAD = "tacz:c2s_player_cancel_reload";
    /** Player draws / holsters gun. Payload: empty. */
    public static final String C2S_DRAW_GUN      = "tacz:c2s_player_draw_gun";
    /** Player starts or stops aiming (ADS). Payload: boolean isAim. */
    public static final String C2S_AIM           = "tacz:c2s_player_aim";
    /** Player switches the active scope zoom index. Payload: empty. */
    public static final String C2S_PLAYER_ZOOM   = "tacz:c2s_player_zoom";
    /** Player performs a bolt action (manual cycling). Payload: empty. */
    public static final String C2S_BOLT          = "tacz:c2s_player_bolt_gun";
    /** Player changes fire mode. Payload: empty (mode is derived server-side). */
    public static final String C2S_FIRE_SELECT   = "tacz:c2s_player_fire_select";
    /** Player performs melee strike. Payload: empty. */
    public static final String C2S_MELEE         = "tacz:c2s_player_melee";
    /**
     * LR Tactical melee weapon attack (knife left/right click).
     * Payload: VarInt sequence, VarInt action ordinal (0=LEFT, 1=RIGHT).
     */
    public static final String C2S_LR_MELEE      = "tacz:c2s_lrtactical_melee";
    /**
     * LR Tactical throwable throw request (no-MOD Folia server).
     * Payload: String throwableId, VarInt fuse, float speed,
     *          float yRot, float xRot, boolean crouching,
     *          String type, float radius, float damage,
     *          VarInt effectDuration, float gravity.
     */
    public static final String C2S_LR_THROW      = "tacz:c2s_lrtactical_throw";
    /** Timestamp sync baseline (sent once on join). Payload: long base. */
    public static final String C2S_SYNC_TIMESTAMP = "tacz:c2s_sync_base_timestamp";
    /** Installs or replaces an attachment. Payload: int attachmentSlot, int gunSlot, VarInt type. */
    public static final String C2S_PLAYER_REFIT = "tacz:c2s_player_refit";
    /** Removes an attachment. Payload: int gunSlot, VarInt type. */
    public static final String C2S_UNLOAD_ATTACHMENT = "tacz:c2s_unload_attachment";
    /** Player starts C4 plant. Payload: site ordinal. */
    public static final String C2S_BOMB_PLANT = "tacz:c2s_bomb_plant";
    /** Player released hold-to-plant. Payload: empty. */
    public static final String C2S_BOMB_CANCEL_PLANT = "tacz:c2s_bomb_cancel_plant";
    /** Player starts C4 defuse. Payload: empty. */
    public static final String C2S_BOMB_DEFUSE = "tacz:c2s_bomb_defuse";
    /** Player cancels C4 defuse. Payload: empty. */
    public static final String C2S_BOMB_CANCEL_DEFUSE = "tacz:c2s_bomb_cancel_defuse";


    /**
     * Where the player looks when the next shot leaves; sent right before {@link #C2S_SHOOT}, by clients
     * that know the channel. Payload: float yaw, float pitch.
     */
    public static final String C2S_SHOT_AIM = "tacz:c2s_shot_aim";

    /** Requests a recipe craft from the currently open authoritative workbench session. */
    public static final String C2S_CRAFT = "tacz:c2s_craft";
    /** Client requests CSGO room/shop/admin state or invokes a CSGO action. */
    public static final String C2S_CSGO_ACTION = "tacz:c2s_csgo_action";
    /** Client reports CSGO walk/silent-step key. Payload: boolean walking. */
    public static final String C2S_CSGO_WALK = "tacz:c2s_csgo_walk";
    /** The use key on a gun that lies there, by clients that know the channel. Payload: int entity. */
    public static final String C2S_CSGO_USE = "tacz:c2s_csgo_use";
    /** In a match: the pin of the grenade in the hand is out, or no longer. Payload: boolean. */
    public static final String C2S_CSGO_PIN = "tacz:c2s_csgo_pin";
    /** The key for a ping; the server knows where the player looks. */
    public static final String C2S_CSGO_PING = "tacz:c2s_csgo_ping";
    /** One byte: which line of the radio the own side is to read. */
    public static final String C2S_CSGO_RADIO = "tacz:c2s_csgo_radio";
    /** In a match: the silencer of the gun in the hand is to go on, or off. Payload: boolean. */
    public static final String C2S_CSGO_SILENCER = "tacz:c2s_csgo_silencer";
    /**
     * The colours chosen for the lasers on the gun in the hand. Not {@code tacz:c2s_laser_color}: a client takes a server
     * that listens there for one with the items of the mod.
     */
    public static final String C2S_PROXY_LASER_COLOR = "tacz:c2s_proxy_laser_color";
    /** In a match: whether the minimap of another mod is off, by clients that know the channel. Payload: boolean. */
    public static final String C2S_CSGO_MINIMAP = "tacz:c2s_csgo_minimap";
    /** Player enters or leaves crawl. Payload: boolean crawling. */
    public static final String C2S_CRAWL = "tacz:c2s_player_crawl";

    // ── S2C (server → client) ─────────────────────────────────────────────────

    /**
     * Confirms a gun shot to the shooter and nearby spectators.
     * Payload: VarInt shooterEntityId, ItemStack gunItem.
     * The Fabric client uses this to trigger the shoot animation callback.
     */
    public static final String S2C_GUN_SHOOT = "tacz:s2c_gun_shoot";

    /**
     * Reports a gun hit to the attacker's HUD (hit-marker / damage indicator).
     * Payload: int bulletId, int hurtEntityId, int attackerId,
     *          Identifier gunId, Identifier gunDisplayId,
     *          float amount, boolean isHeadShot, float headshotMultiplier.
     */
    public static final String S2C_GUN_HURT = "tacz:s2c_gunhurt";
    public static final String S2C_GUN_KILL = "tacz:s2c_gunkill";

    /** Confirms reload start / state to the client. */
    public static final String S2C_GUN_RELOAD = "tacz:s2c_gun_reload";

    /**
     * Confirms draw animation to the client.
     * NOTE: TACZ registers this as "s2c_gundraw" (no underscore before "draw").
     */
    public static final String S2C_GUN_DRAW = "tacz:s2c_gundraw";

    /**
     * Authoritative third-person action timeline for observers (protocol v1, see {@link ActionTimeline}).
     * Sent to observers before the legacy reload/shoot/melee packet; never to the acting player.
     */
    public static final String S2C_ACTION_TIMELINE = "tacz:s2c_action_timeline";

    /** Confirms melee hit animation to the client. */
    public static final String S2C_GUN_MELEE = "tacz:s2c_gun_melee";

    /**
     * Confirms fire-mode change to the client.
     * NOTE: TACZ registers this as "s2c_gunfire_select" (no underscore before "fire").
     */
    public static final String S2C_GUN_FIRE_SELECT = "tacz:s2c_gunfire_select";

    /** Confirms a true firearm event for recoil and muzzle consumers. */
    public static final String S2C_GUN_FIRE = "tacz:s2c_gunfire";

    /** Plays a positional sound effect. */
    public static final String S2C_SOUND = "tacz:s2c_sound";

    /**
     * Server-side timestamp sync response to {@link #C2S_SYNC_TIMESTAMP}.
     * Payload: empty. Client uses receipt time as its base timestamp for all
     * gun timing (cooldowns, reload windows, etc.). Without this the client's
     * base timestamp stays 0 and all gun timing calculations break after ~60s.
     */
    public static final String S2C_SYNC_BASE_TIMESTAMP = "tacz:s2c_sync_base_timestamp";
    /** Requests the client refit screen to reread the authoritative inventory state. */
    public static final String S2C_REFRESH_REFIT_SCREEN = "tacz:s2c_refresh_refit_screen";
    /** Opens a local TACZ workbench screen. Payload: Identifier BlockId, VarInt session id. */
    public static final String S2C_OPEN_WORKBENCH = "tacz:s2c_open_workbench";
    /** Confirms an authoritative craft and refreshes the matching client menu. */
    public static final String S2C_CRAFT = "tacz:s2c_craft";
    /**
     * Why nothing was made, by clients that know the channel; the others read it in the chat.
     * Payload: VarInt session id, VarInt length in bytes (at most 256), UTF-8 text.
     */
    public static final String S2C_CRAFT_REFUSED = "tacz:s2c_craft_refused";
    /** What guns do outside of matches, for the text on the gun: see {@link cn.yaoguang.taczbridge.damage.GunNumbers}. */
    public static final String S2C_GUN_NUMBERS = "tacz:s2c_gun_numbers";
    /** Sends authoritative CSGO room/shop snapshot to the Java 2D client UI. */
    public static final String S2C_CSGO_SNAPSHOT = "tacz:s2c_csgo_snapshot";
    /** Arena-authoritative CSGO top HUD: round, timer, team faces, death state. */
    public static final String S2C_CSGO_MATCH_HUD = "tacz:s2c_csgo_match_hud";
    /** One line of the kill feed. Clients that do not listen on it get the line in the chat. */
    public static final String S2C_CSGO_KILL = "tacz:s2c_csgo_kill";
    /** Who won the round or the match, why, and who was the best. Clients that do not listen on it get a title. */
    public static final String S2C_CSGO_RESULT = "tacz:s2c_csgo_result";
    /** The money of the viewer, sent when it changes. */
    public static final String S2C_CSGO_MONEY = "tacz:s2c_csgo_money";
    /** What the viewer can give back in the shop now, sent right before the snapshot of the shop. */
    public static final String S2C_CSGO_REFUNDS = "tacz:s2c_csgo_refunds";
    /** The money after a loss and the times of the running match, sent when they change for the viewer. */
    public static final String S2C_CSGO_MATCH_DETAILS = "tacz:s2c_csgo_match_details";
    /** Breaks between the rounds, timeouts and votes. */
    public static final String S2C_CSGO_CALLS = "tacz:s2c_csgo_calls";
    /** What the player and the enemies did to each other, from the end of a round to the next one; otherwise empty. */
    public static final String S2C_CSGO_DAMAGE = "tacz:s2c_csgo_damage";
    /** Health, armor, guns and money of the own side, and the gun that somebody of them asks for. */
    public static final String S2C_CSGO_MATES = "tacz:s2c_csgo_mates";
    /** To those who watch: this player has been blinded, long two of its id, then the body of {@link #S2C_CS2_FLASH_V1}. */
    public static final String S2C_CSGO_FLASH_SEEN = "tacz:s2c_csgo_flash_seen";
    /** To the victim: from which side a hit came, {@link HitNews#from}. */
    public static final String S2C_CSGO_HURT_FROM = "tacz:s2c_csgo_hurt_from";
    /** Somebody of the own side has pinged a place or an enemy. */
    public static final String S2C_CSGO_PING = "tacz:s2c_csgo_ping";
    /** Whoever listens to this one also reads where a sound was made, at the end of {@link #S2C_SOUND}. An older client fails at more bytes than it knows. */
    public static final String READS_THE_PLACE_OF_A_SOUND = S2C_CSGO_PING;
    /** What a kill with each gun and knife of the shop pays, sent after the snapshot of the shop when it changes. */
    public static final String S2C_CSGO_SHOP_DETAILS = "tacz:s2c_csgo_shop_details";
    /** Where the own side is and what it sees; ten times a second while something moves. */
    public static final String S2C_CSGO_RADAR = "tacz:s2c_csgo_radar";
    /** The floor plan of a map, once for each. */
    public static final String S2C_CSGO_RADAR_MAP = "tacz:s2c_csgo_radar_map";
    /** How a map looks on the radar, or why it does not, for the page of an admin. */
    public static final String S2C_CSGO_RADAR_PAGE = "tacz:s2c_csgo_radar_page";
    /** The room with its members and rules, for the lobby and the rules screen. */
    public static final String S2C_CSGO_ROOM = "tacz:s2c_csgo_room";
    /** Never sent: a client that listens on it has the recorded beep and explosion of the C4. */
    public static final String S2C_C4_SOUNDS = "tacz:s2c_c4_sounds";
    /** Bridge-only ballistic trail v6: start/end, v0, duration, gravity/friction and visual asset ids. */
    public static final String S2C_BRIDGE_BALLISTIC_TRAIL = "tacz:s2c_bridge_ballistic_trail";
    /** Bridge-only authoritative throwable state: entity id, id, position, velocity, alive. */
    public static final String S2C_BRIDGE_THROWABLE_STATE = "tacz:s2c_bridge_throwable_state";
    /** Arena-authoritative planted C4 visual state protocol v1. */
    public static final String S2C_BOMB_STATE_V1 = "tacz:s2c_bomb_state_v1";
    /** Tells the planter client whether an authoritative C4 plant is in progress. */
    public static final String S2C_BOMB_PLANT_STATE = "tacz:s2c_bomb_plant_state";
    /** Arena death marker: op 1 add, op 2 clear the round. No possessable entity. */
    public static final String S2C_CORPSE_V1 = "tacz:s2c_corpse_v1";
    /** Bridge-authoritative smoke volume visual protocol v1 (START/SNAPSHOT/REMOVE). */
    /** Where the flames of a molotov or an incendiary grenade are, protocol 1. */
    public static final String S2C_FIRE = "tacz:s2c_fire";
    /** The room a smoke fills; who does not listen to it gets the ball of the next one. */
    public static final String S2C_SMOKE_CELLS = "tacz:s2c_smoke_cells";
    public static final String S2C_SMOKE_VOLUME_V1 = "tacz:s2c_smoke_volume_v1";
    /** Bridge-authoritative CS2 flash. Payload: u8 version, f32 hold, f32 fade, f32 maxAlpha. */
    public static final String S2C_CS2_FLASH_V1 = "tacz:s2c_cs2_flash_v1";
    /** Bridge-only authoritative per-pellet block impacts for client bullet-hole particles. */
    public static final String S2C_BRIDGE_BLOCK_IMPACTS = "tacz:s2c_bridge_block_impacts";

    public static final String S2C_SYNC_GUNPACK = "tacz:s2c_sync_gunpack";

    /** Chunked gunpack sync for payloads above the 32767-byte plugin message limit. */
    public static final String S2C_SYNC_GUNPACK_CHUNK = "tacz:s2c_sync_gunpack_chunk";
}
