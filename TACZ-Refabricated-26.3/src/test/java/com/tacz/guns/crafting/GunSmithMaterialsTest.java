package com.tacz.guns.crafting;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.tacz.guns.crafting.GunSmithMaterials.Use.*;
import static org.junit.jupiter.api.Assertions.*;

class GunSmithMaterialsTest {
    @Test
    void rowsOfTheSameItemsAreOneRowWithTheSum() {
        List<GunSmithMaterials.Row> rows = GunSmithMaterials.merge(List.of("netherite", "iron", "netherite"), new int[]{9, 3, 50});
        assertEquals(List.of(new GunSmithMaterials.Row(0, 59), new GunSmithMaterials.Row(1, 3)), rows);
    }

    @Test
    void specialAndChangedStacksAreNotCounted() {
        var tally = GunSmithMaterials.tally(new int[]{10}, new int[]{4, 3, 64, 1},
                new GunSmithMaterials.Use[][]{{PLAIN, NAMED, SPECIAL, UNCLEAN}});
        assertEquals(7, tally.have()[0]);
        assertEquals(3, tally.missing()[0]);
        assertTrue(tally.special()[0]);
        assertTrue(tally.unclean()[0]);
        assertFalse(tally.enough());
    }

    @Test
    void aRowMovesSoThatAnotherOneIsFilled() {
        // Row 0 takes any of the two stacks, row 1 only the first.
        var tally = GunSmithMaterials.tally(new int[]{5, 5}, new int[]{5, 5},
                new GunSmithMaterials.Use[][]{{PLAIN, PLAIN}, {PLAIN, NONE}});
        assertTrue(tally.enough());
    }

    @Test
    void whatOneRowTakesIsGoneForTheNext() {
        var tally = GunSmithMaterials.tally(new int[]{4, 4}, new int[]{6},
                new GunSmithMaterials.Use[][]{{PLAIN}, {NAMED}});
        assertEquals(0, tally.missing()[0]);
        assertEquals(2, tally.missing()[1]);
    }

    @Test
    void whatIsTakenIsWhatIsNeeded() {
        // Two rows of 9 and 50 used to take only 50 of the 59 out of one stack.
        var rows = GunSmithMaterials.merge(List.of("netherite", "netherite"), new int[]{9, 50});
        var tally = GunSmithMaterials.tally(new int[]{rows.getFirst().need()}, new int[]{40, 64, 64},
                new GunSmithMaterials.Use[][]{{NAMED, SPECIAL, PLAIN}});
        assertTrue(tally.enough());
        assertArrayEquals(new int[]{0, 0, 59}, tally.used());
    }
}
