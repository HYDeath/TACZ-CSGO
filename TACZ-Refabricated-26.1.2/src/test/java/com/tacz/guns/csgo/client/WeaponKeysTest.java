package com.tacz.guns.csgo.client;

import com.tacz.guns.csgo.client.WeaponKeys.Kind;
import org.junit.jupiter.api.Test;

import static com.tacz.guns.csgo.client.WeaponKeys.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class WeaponKeysTest {
    /** Everything a terrorist can carry; the decoy lies where the smoke was. */
    private static final Kind[] FULL = {PRIMARY, PISTOL, KNIFE, HE, FLASH, DECOY, C4, ZEUS, FIRE};

    @Test
    void everyKeyBringsUpItsKindWhereverItLies() {
        assertEquals(0, WeaponKeys.pick(FULL, 3, 1));
        assertEquals(1, WeaponKeys.pick(FULL, 3, 2));
        assertEquals(2, WeaponKeys.pick(FULL, 3, 3));
        assertEquals(6, WeaponKeys.pick(FULL, 3, 5));
        assertEquals(3, WeaponKeys.pick(FULL, 0, 6));
        assertEquals(4, WeaponKeys.pick(FULL, 0, 7));
        assertEquals(0, WeaponKeys.pick(FULL, 0, 8), "no smoke: what is in the hand stays there");
        assertEquals(5, WeaponKeys.pick(FULL, 0, 9));
        assertEquals(8, WeaponKeys.pick(FULL, 0, 10));
    }

    @Test
    void threeGoesBetweenKnifeAndZeus() {
        assertEquals(7, WeaponKeys.pick(FULL, 2, 3));
        assertEquals(2, WeaponKeys.pick(FULL, 7, 3));
        Kind[] plain = {PRIMARY, PISTOL, KNIFE, null, null, null, null, null, null};
        assertEquals(2, WeaponKeys.pick(plain, 2, 3), "no Zeus");
        assertEquals(1, WeaponKeys.pick(new Kind[]{PRIMARY, ZEUS}, 0, 3), "no knife");
    }

    @Test
    void theLastWeaponComesBack() {
        assertEquals(4, WeaponKeys.back(FULL, 0, 4));
        assertEquals(0, WeaponKeys.back(FULL, 4, 0), "and back again");
        assertEquals(0, WeaponKeys.back(FULL, 2, -1), "nothing was held before: the best one");
        assertEquals(1, WeaponKeys.back(new Kind[]{PRIMARY, PISTOL, KNIFE, null}, 0, 3), "that grenade is thrown");
        assertEquals(1, WeaponKeys.back(FULL, 0, 0));
        assertEquals(2, WeaponKeys.back(new Kind[]{null, null, KNIFE}, 2, 1), "nothing else is there");
    }

    @Test
    void fourGoesRoundTheGrenades() {
        int place = 0;
        StringBuilder order = new StringBuilder();
        for (int i = 0; i < 5; i++) {
            place = WeaponKeys.pick(FULL, place, 4);
            order.append(FULL[place]).append(' ');
        }
        assertEquals("HE FLASH DECOY FIRE HE ", order.toString());
        Kind[] one = {PRIMARY, PISTOL, KNIFE, null, null, SMOKE, null, null, null};
        assertEquals(5, WeaponKeys.pick(one, 0, 4));
        assertEquals(5, WeaponKeys.pick(one, 5, 4));
        assertEquals(0, WeaponKeys.pick(new Kind[]{PRIMARY, null, null, null, null, null, C4, null, null}, 0, 4), "the C4 is no grenade");
    }

    @Test
    void theWheelLeavesOutWhatIsEmpty() {
        assertArrayEquals(new int[]{0, 1, 2, 7, 3, 4, 5, 8, 6}, WeaponKeys.order(FULL));
        Kind[] some = {null, PISTOL, KNIFE, null, null, null, C4, null, FIRE};
        assertEquals(2, WeaponKeys.wheel(some, 1, 1));
        assertEquals(8, WeaponKeys.wheel(some, 2, 1));
        assertEquals(6, WeaponKeys.wheel(some, 8, 1));
        assertEquals(1, WeaponKeys.wheel(some, 6, 1));
        assertEquals(6, WeaponKeys.wheel(some, 1, -1));
        assertEquals(1, WeaponKeys.wheel(some, 0, 1), "from an empty hand");
        assertEquals(4, WeaponKeys.wheel(new Kind[9], 4, 1));
    }

    @Test
    void theNamesOfThePacks() {
        assertEquals(HE, WeaponKeys.throwable("lrtactical:m67"));
        assertEquals(FLASH, WeaponKeys.throwable("lrtactical:flash_grenade"));
        assertEquals(SMOKE, WeaponKeys.throwable("lrtactical:smoke_grenade"));
        assertEquals(FIRE, WeaponKeys.throwable("lrtactical:molotov"));
        assertEquals(FIRE, WeaponKeys.throwable("lrtactical:incendiary_grenade"));
        assertEquals(DECOY, WeaponKeys.throwable("lrtactical:decoy_grenade"));
        assertEquals(C4, WeaponKeys.throwable("lrtactical:c4"));
    }
}
