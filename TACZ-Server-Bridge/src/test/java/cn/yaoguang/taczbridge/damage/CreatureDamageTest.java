package cn.yaoguang.taczbridge.damage;

import cn.yaoguang.taczbridge.damage.GunDamageResolver.HitZone;
import cn.yaoguang.taczbridge.item.FireModes;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** The owner, 2026-12-31: outside of a match a creature takes from every gun what a player without armour takes. */
class CreatureDamageTest {
    /** The limits of the shot loop for one trigger pull. */
    private static final double MOST = 50.0, MOST_OF_A_SNIPER = 150.0;
    private static final double PLAYER = 1.8, ZOMBIE = 1.95, COW = 1.4;

    @TempDir
    static Path folder;
    private static OutsideGuns guns;

    @BeforeAll
    static void read() throws Exception { guns = new OutsideGuns(folder); }

    private static double creature(String id, double raw, boolean head, int power) {
        return guns.balance.creature(false, id, raw, 1.0, 0.0, head, power, MOST);
    }

    private static double player(String id, double raw, boolean head) {
        return guns.after(id, raw, head, 0.0, 0, FirearmProtection.Worn.NOTHING);
    }

    /** What comes of a level shot at this height of somebody who stands five blocks away. */
    private static double shot(String id, double height, double at, boolean creature) {
        HitZone zone = HitZones.resolve(0, at, 0, 0, 0, 1, 0, 0, 5, height, at);
        OutsideGuns.Raw raw = guns.raw(id, 5.0);
        double points = switch (zone) { case HEAD -> raw.head(); case CHEST -> raw.body(); case LIMB -> raw.limb(); default -> fail(id + " " + zone); };
        return creature ? creature(id, points, zone == HitZone.HEAD, 0) : player(id, points, zone == HitZone.HEAD);
    }

    @Test
    void aZombieAndACowTakeWhatAPlayerTakes() throws Exception {
        for (String id : guns.ids(folder)) {
            for (double part : new double[]{0.2, 0.7, 0.9}) {
                double player = shot(id, PLAYER, part * PLAYER, false);
                assertEquals(player, shot(id, ZOMBIE, part * ZOMBIE, true), 1.0e-9, id);
                assertEquals(player, shot(id, COW, part * COW, true), 1.0e-9, id);
            }
        }
    }

    @Test
    void theSameAtEveryDistanceAndInEveryMode() throws Exception {
        for (String id : guns.ids(folder)) for (FireModes.Mode mode : guns.modes(id)) for (double distance : new double[]{0, 5, 25, 60, 120}) {
            OutsideGuns.Raw raw = guns.raw(id, distance, mode);
            assertEquals(player(id, raw.body(), false), creature(id, raw.body(), false, 0), 1.0e-9, id);
            assertEquals(player(id, raw.head(), true), creature(id, raw.head(), true, 0), 1.0e-9, id);
        }
    }

    @Test
    void theGunsTheOwnerNamed() {
        for (String id : new String[]{"tacz:ak47", "cs2_wt:ak47"}) {
            int hits = OutsideGuns.shots(creature(id, guns.raw(id, 5.0).body(), false, 0));
            assertTrue(hits == 7 || hits == 8, id + " " + hits);
        }
        for (String id : new String[]{"tacz:m95", "tacz:m107", "vvip:huimie"}) {
            assertEquals(20.0, creature(id, guns.raw(id, 5.0).body(), false, 0), 1.0e-9, id);
        }
        OutsideGuns.Raw small = guns.raw("tacz:p90", 5.0);
        assertTrue(creature("tacz:p90", small.head(), true, 0) > 1.4 * creature("tacz:p90", small.body(), false, 0));
    }

    /** Attachments and explosive rounds as well: the same limits as for a player. */
    @Test
    void attachmentsAndExplosiveRoundsCountTheSame() throws Exception {
        for (String id : guns.ids(folder)) {
            double raw = guns.raw(id, 5.0).body();
            GunBalance.Blast blast = guns.balance.blast(id, true);
            double more = blast == null ? 0.0 : blast.damage();
            assertEquals(guns.balance.bullet(id, raw * 3.0, 3.0, more, false, 0.0, 0, FirearmProtection.Worn.NOTHING, 0.0),
                    guns.balance.creature(false, id, raw * 3.0, 3.0, more, false, 0, MOST), 1.0e-9, id);
        }
    }

    @Test
    void powerAddsToACreatureWhatItAlwaysAdded() {
        double raw = guns.raw("tacz:ak47", 5.0).body();
        double none = creature("tacz:ak47", raw, false, 0);
        for (int level : new int[]{1, 5, 10, 100}) {
            assertEquals(50.0 * level / 255.0, creature("tacz:ak47", raw, false, level) - none, 1.0e-9);
        }
        assertEquals(MOST, creature("tacz:ak47", raw, false, 255), 1.0e-9);
        assertEquals(MOST, creature("tacz:ak47", raw, false, Integer.MAX_VALUE), 1.0e-9);
        assertEquals(none, creature("tacz:ak47", raw, false, -5), 1.0e-9);
        // Twenty and fifty: the limit of a sniper rifle leaves room for both.
        assertEquals(70.0, guns.balance.creature(false, "tacz:m95", 100.0, 1.0, 0.0, false, 255, MOST_OF_A_SNIPER), 1.0e-9);
    }

    /** In a match, and with the balance off: the numbers of the gun and nothing else, whatever the file says about it. */
    @Test
    void aMatchKeepsItsOwnWay(@TempDir Path off) throws Exception {
        String text = java.nio.file.Files.readString(folder.resolve("gun_balance.yml"));
        java.nio.file.Files.writeString(off.resolve("gun_balance.yml"), text.replaceFirst("(?m)^enabled: true", "enabled: false"));
        GunBalance none = new OutsideGuns(off).balance;
        assertFalse(none.enabled());
        for (String id : guns.ids(folder)) for (boolean head : new boolean[]{false, true}) for (int power : new int[]{0, 5, 255}) {
            for (double raw : new double[]{0.0, 8.94, 28.6, 92.0, 200.0}) for (double most : new double[]{MOST, MOST_OF_A_SNIPER}) {
                double before = Math.max(0.0, Math.min(most, raw + 50.0 * power / 255.0));
                assertEquals(before, guns.balance.creature(true, id, raw, 1.0, 0.0, head, power, most), 0.0, id);
                assertEquals(before, none.creature(false, id, raw, 1.0, 0.0, head, power, most), 0.0, id);
            }
        }
        assertNotEquals(8.94, guns.balance.creature(false, "cs2_wt:ak47", 8.94, 1.0, 0.0, false, 0, MOST), 1.0);
    }
}
