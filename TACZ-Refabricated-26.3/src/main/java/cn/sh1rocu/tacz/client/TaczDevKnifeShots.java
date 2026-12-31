package cn.sh1rocu.tacz.client;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.gameplay.KnifeGunClient;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.Map;

/** 开发用：每把刀左键两下、右键一下，每 tick 拍一张，先第一人称再从正面看自己（{@code -PtaczShots=ui -PtaczShotsOnly=knives}，只看几把就 {@code knives=cs2knife:m9,…}）。 */
final class TaczDevKnifeShots {
    private static final List<String> KNIVES = System.getProperty("tacz.dev.shots.only", "").startsWith("knives=")
            ? List.of(System.getProperty("tacz.dev.shots.only").substring(7).split(",")) : List.of("cs2knife:ct_knife", "cs2knife:t_knife", "cs2knife:m9", "cs2knife:karambit",
            "cs2knife:butterfly_knife", "mcs2:ct_knife", "mcs2:t_knife");
    private static final String[] NAMES = {"slash1", "slash2", "stab"};
    private static final int FRAMES = 14;
    private static int knife;
    private static int attack;
    private static int frame = -1;
    private static long waitUntil;
    private static boolean equipped;
    private static boolean seen;

    private TaczDevKnifeShots() {}

    static boolean tick(Minecraft client) {
        TaczDevUiShots.force(client, new TaczDevUiShots.Size(854, 480, 2));
        if (knife >= KNIVES.size()) return true;
        long now = System.currentTimeMillis();
        if (!equipped) {
            TaczClientAccess.setScreen(client, null);
            client.options.setCameraType(seen ? CameraType.THIRD_PERSON_FRONT : CameraType.FIRST_PERSON);
            client.player.getInventory().setItem(0, TaczDevSelfCheck.bridgeGun(KNIVES.get(knife), Map.<AttachmentType, String>of()));
            client.player.getInventory().setSelectedSlot(0);
            client.player.setXRot(0.0f);
            equipped = true;
            waitUntil = now + 2_500L;
        }
        if (now < waitUntil) return false;
        if (frame < 0) {
            TaczDevUiShots.save(client, name("idle"));
            if (!KnifeGunClient.swing(attack == 2 ? KnifeGunClient.HEAVY : KnifeGunClient.LIGHT)) GunMod.LOGGER.error("[UI-SHOT] no swing {}", KNIVES.get(knife));
            frame = 0;
            return false;
        }
        TaczDevUiShots.save(client, name(String.format(java.util.Locale.ROOT, "%02d", frame)));
        if (++frame < FRAMES) return false;
        frame = -1;
        waitUntil = now + 1_300L;
        if (++attack == NAMES.length) {
            attack = 0;
            if (seen) knife++;
            seen = !seen;
            equipped = false;
        }
        return false;
    }

    private static String name(String at) {
        return (seen ? "seen_" : "knife_") + KNIVES.get(knife).replace(':', '_') + "_" + NAMES[attack] + "_" + at;
    }
}
