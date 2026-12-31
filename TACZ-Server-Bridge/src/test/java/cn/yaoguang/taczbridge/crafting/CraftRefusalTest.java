package cn.yaoguang.taczbridge.crafting;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CraftRefusalTest {
    @Test
    void theBodyIsSessionThenLengthThenText() {
        byte[] text = "还差：铁锭 ×12。".getBytes(StandardCharsets.UTF_8);
        byte[] body = CraftRefusal.encode(300, "还差：铁锭 ×12。");
        assertArrayEquals(new byte[]{(byte) 0xAC, 0x02, (byte) text.length}, Arrays.copyOf(body, 3));
        assertArrayEquals(text, Arrays.copyOfRange(body, 3, body.length));
    }

    @Test
    void aLongTextIsCutBetweenCharacters() {
        for (String start : new String[]{"", "a", "ab"}) {
            byte[] cut = CraftRefusal.cut(start + "铁".repeat(200)).getBytes(StandardCharsets.UTF_8);
            assertTrue(cut.length <= CraftRefusal.MAX_TEXT_BYTES && cut.length > CraftRefusal.MAX_TEXT_BYTES - 4);
            String back = new String(cut, StandardCharsets.UTF_8);
            assertTrue(back.endsWith("铁…"), back);
            assertEquals(-1, back.indexOf('\uFFFD'));
        }
        assertEquals("铁".repeat(85), CraftRefusal.cut("铁".repeat(85)));
    }

    @Test
    void groupsAndItemsOfTheModHaveNames() {
        assertEquals("铁锭", IngredientNames.of(Set.of("IRON_INGOT")));
        assertEquals("任意原木", IngredientNames.of(Set.of("OAK_LOG", "STRIPPED_OAK_WOOD", "WARPED_HYPHAE", "CRIMSON_STEM")));
        assertEquals("任意木板", IngredientNames.of(Set.of("OAK_PLANKS", "BAMBOO_PLANKS")));
        assertEquals("AK-47", IngredientNames.proxy("GUN", "mcs2:cs_ak"));
        assertEquals("爪子刀（★）", IngredientNames.proxy("GUN", "cs2knife:karambit"));
        assertEquals("other:gun", IngredientNames.proxy("GUN", "other:gun"));
    }
}
