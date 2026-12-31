package com.tacz.guns.crafting;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class GunSmithTagsTest {
    private static final Pattern QUOTED = Pattern.compile("'([^']+)'");

    private static String generator() throws IOException {
        return Files.readString(Path.of("../TACZ-Server-Bridge/extract_workbench_recipes.mjs"));
    }

    private static List<String> quoted(String text) {
        List<String> result = new ArrayList<>();
        Matcher matcher = QUOTED.matcher(text);
        while (matcher.find()) result.add(matcher.group(1));
        return result;
    }

    private static List<String> woods(String source, String name) {
        Matcher matcher = Pattern.compile("const " + name + " = \\[([^\\]]*)]").matcher(source);
        assertTrue(matcher.find(), name);
        return quoted(matcher.group(1));
    }

    /** Every tag the generator writes out item by item means the same here. */
    @Test
    void sameItemsAsTheGeneratorOfTheServer() throws IOException {
        String source = generator();
        int start = source.indexOf("const BUILTIN_TAGS");
        String block = source.substring(start, source.indexOf("}));", start));
        Matcher matcher = Pattern.compile("'([a-z]+:[a-z_/]+)':\\s*\\[([^\\]]*)]").matcher(block);
        int seen = 0;
        while (matcher.find()) {
            String tag = matcher.group(1);
            for (String item : quoted(matcher.group(2))) {
                if (item.startsWith("#")) continue;
                // No item has the id nether_quartz.
                String wanted = item.equals("minecraft:nether_quartz") ? "minecraft:quartz" : item;
                assertTrue(GunSmithTags.items(tag).contains(wanted), tag + " lacks " + wanted);
            }
            seen++;
        }
        assertTrue(seen > 80, "only " + seen + " tags read");
    }

    @Test
    void everyWoodOfTheGeneratorIsInTheVanillaTags() throws IOException {
        String source = generator();
        List<String> burning = woods(source, "LOG_WOODS");
        List<String> stems = woods(source, "STEM_WOODS");
        for (String wood : burning) {
            for (String tag : List.of("minecraft:logs", "minecraft:logs_that_burn")) {
                assertTrue(GunSmithTags.items(tag).contains("minecraft:stripped_" + wood + "_wood"), tag + " " + wood);
            }
            assertTrue(GunSmithTags.items("minecraft:planks").contains("minecraft:" + wood + "_planks"), wood);
        }
        for (String wood : stems) {
            assertTrue(GunSmithTags.items("minecraft:logs").contains("minecraft:" + wood + "_hyphae"), wood);
            assertFalse(GunSmithTags.items("minecraft:logs_that_burn").contains("minecraft:" + wood + "_stem"), wood);
        }
        assertEquals(GunSmithTags.items("minecraft:planks"), GunSmithTags.items("tacz:planks"));
        assertEquals(16, GunSmithTags.items("tacz:wool").size());
    }

    @Test
    void anUnknownTagIsNotIron() {
        assertEquals(List.of(), GunSmithTags.items("forge:something"));
        assertEquals(List.of(), GunSmithTags.items("forge:chests/wooden"));
        assertEquals(List.of("minecraft:glass"), GunSmithTags.items("forge:glass"));
    }
}
