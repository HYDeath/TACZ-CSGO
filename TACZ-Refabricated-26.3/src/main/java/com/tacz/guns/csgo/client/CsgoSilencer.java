package com.tacz.guns.csgo.client;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.gameplay.LocalPlayerDataHolder;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoSilencer;
import com.tacz.guns.sound.SoundManager;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;

/**
 * The silencer of the USP-S and the M4A1-S: in a match the right button takes it off and puts it on. The gun goes
 * down meanwhile, as no pack has an animation for it. The server decides, and has the same time.
 */
public final class CsgoSilencer {
    /** In the place of the muzzle: the silencer is off, whether it is an attachment or a part of the model. */
    private static final Identifier OFF = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "silencer_off");
    /** The part of the USP-S in cs2_wt. */
    public static final String MODEL_PART = "muffler";

    private static final long MILLIS = 1_500L;
    private static final long LOWER = 250L;
    /** The server may refuse without a word. */
    private static final long GIVE_UP = MILLIS + 1_000L;

    /** Some packs have only the shot with the silencer. */
    private static final Map<String, String> UNSILENCED = Map.of("usp_s", "mcs2:cs_usp/usp_unsilenced_01", "m4a1_s", "cs2guns:cs_m4a1s/cs_m4a1s_shoot");
    private static final Map<String, String> UNSILENCED_3P = Map.of("usp_s", "mcs2:cs_usp/usp_unsilenced_3p", "m4a1_s", "cs2guns:cs_m4a1s/cs_m4a1s_shoot_3p");
    private static final String[] ON_SOUNDS = {"on", "screw_on_start", "screw_1", "screw_3"};
    private static final String[] OFF_SOUNDS = {"screw_1", "screw_3", "screw_off_end", "off"};
    private static final long[] SOUND_AT = {200L, 500L, 800L, 1_050L};

    private static long since;
    private static long changed;
    private static boolean wanted;
    private static int slot;
    private static @Nullable String instance;
    private static int sounds;

    private CsgoSilencer() {}

    /** Whether the right button is for the silencer of this gun. An older server does not know it. */
    public static boolean canSwitch(ItemStack stack) {
        Cs2WeaponDefinition weapon = weapon(stack);
        return weapon != null && weapon.usesSecondaryWhenSilenced() && ClientPlayNetworking.canSend(ClientMessageCsgoSilencer.TYPE.payloadType());
    }

    private static @Nullable Cs2WeaponDefinition weapon(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        return gun == null ? null : Cs2Match.weapon(gun.getGunId(stack));
    }

    /** Whether there is a silencer that was taken off. */
    public static boolean off(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        return gun != null && OFF.equals(gun.getAttachmentId(stack, AttachmentType.MUZZLE));
    }

    public static void press(LocalPlayer player) {
        ItemStack held = player.getMainHandItem();
        LocalPlayerDataHolder data = IClientPlayerGunOperator.fromLocalPlayer(player).getDataHolder();
        if (busy() || !MatchDraw.ready(player) || data.isReloadBlockingActions() || data.isReloadRequestLatched()) return;
        since = System.currentTimeMillis();
        changed = 0L;
        wanted = off(held);
        slot = player.getInventory().getSelectedSlot();
        instance = LocalPlayerDataHolder.readGunInstanceId(held);
        sounds = 0;
        NetworkHandler.sendToServer(new ClientMessageCsgoSilencer(wanted));
    }

    /** Nobody shoots or reloads meanwhile. */
    public static boolean busy() {
        if (since == 0L) return false;
        LocalPlayer player = Minecraft.getInstance().player;
        long now = System.currentTimeMillis();
        ItemStack held = player == null ? ItemStack.EMPTY : player.getMainHandItem();
        if (!Cs2Match.active || held.isEmpty() || slot != player.getInventory().getSelectedSlot()
                || !Objects.equals(instance, LocalPlayerDataHolder.readGunInstanceId(held))) {
            since = 0L;
            return false;
        }
        if (changed == 0L && off(held) != wanted) changed = now;
        if (over(now - since, changed == 0L ? -1L : now - changed)) since = 0L;
        return since != 0L;
    }

    /** @param after since the silencer has changed, or -1 */
    static boolean over(long time, long after) { return time >= GIVE_UP || time >= MILLIS && after >= LOWER; }

    /** @return how far the gun is down, 0 to 1 */
    static float lowered(long time, long after) {
        return after >= 0L ? Math.max(0.0f, 1.0f - after / (float) LOWER) : Math.min(1.0f, Math.min(time, GIVE_UP - time) / (float) LOWER);
    }

    public static float lowered() {
        if (!busy()) return 0.0f;
        long now = System.currentTimeMillis();
        return lowered(now - since, changed == 0L ? -1L : now - changed);
    }

    public static void tick(Minecraft client) {
        if (!busy() || sounds >= SOUND_AT.length || System.currentTimeMillis() - since < SOUND_AT[sounds]) return;
        String name = (wanted ? ON_SOUNDS : OFF_SOUNDS)[sounds++];
        SoundPlayManager.playClientSound(client.player, Identifier.fromNamespaceAndPath("cs2_wt", "gun/m4a1/m4a1_silencer_" + name), 0.8f, 1.0f, 16);
    }

    /**
     * The sound of a shot in a match.
     *
     * @param name as the server says it, or for the own shot without "_3p"
     */
    public static @Nullable Identifier sound(GunDisplayInstance display, Identifier gunId, String name) {
        boolean others = name.endsWith("_3p");
        String plain = others ? SoundManager.SHOOT_3P_SOUND : SoundManager.SHOOT_SOUND;
        if (name.startsWith("unsilenced")) {
            Cs2WeaponDefinition weapon = Cs2Match.weapon(gunId);
            String sound = weapon == null ? null : (others ? UNSILENCED_3P : UNSILENCED).get(weapon.id);
            return sound == null ? display.getSounds(plain) : Identifier.parse(sound);
        }
        Identifier own = display.getSounds(name);
        return own == null && name.startsWith("silence") ? display.getSounds(plain) : own;
    }
}
