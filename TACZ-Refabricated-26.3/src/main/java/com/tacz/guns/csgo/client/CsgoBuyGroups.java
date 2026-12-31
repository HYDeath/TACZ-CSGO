package com.tacz.guns.csgo.client;

import com.tacz.guns.csgo.client.CsgoBuyClientState.Entry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/**
 * The shop sells every skin as an item of its own, but the menu has one card per weapon, so the number keys
 * reach all of them. No classes of the game here, so tests can run it.
 */
public final class CsgoBuyGroups {
    /** The skins of one weapon in the order of the shop. {@code key} stays the same between matches. */
    public record Group(String key, String title, List<Entry> skins) {
        public String category() { return skins.getFirst().category(); }

        public Entry find(String id) {
            for (Entry entry : skins) if (entry.id().equals(id)) return entry;
            return null;
        }

        /** What tells this skin apart from the others, for the line below the name of the weapon. */
        public String skin(Entry entry) {
            String rest = entry.name().substring(commonWords(title, entry.name()).length()).strip();
            return rest.isEmpty() ? "原版" : rest;
        }

        /** Whether the name of the skin says anything: there are several, or the only one has a name. */
        public boolean named() { return skins.size() > 1 || !skins.getFirst().name().equals(title); }

        /**
         * The skin the card shows: one that can be given back, so that the right button sells what is seen,
         * else the remembered one, else the first, also when the server no longer sells the remembered one.
         */
        public Entry shown(String remembered, ToIntFunction<String> refund) {
            Entry chosen = find(remembered);
            if (chosen != null && refund.applyAsInt(chosen.id()) > 0) return chosen;
            for (Entry entry : skins) if (refund.applyAsInt(entry.id()) > 0) return entry;
            return chosen != null ? chosen : skins.getFirst();
        }

        /** The skin {@code by} places further, around the end. */
        public Entry step(Entry from, int by) {
            return skins.get(Math.floorMod(skins.indexOf(from) + by, skins.size()));
        }
    }

    private CsgoBuyGroups() {}

    /**
     * @param weapon the CS2 weapon of a gun id, or null. Guns without one and all knives are put together by
     *               model: the id of the model is the beginning of the ids of its skins.
     */
    public static List<Group> of(List<Entry> entries, Function<String, String> weapon) {
        Map<String, List<Entry>> skins = new LinkedHashMap<>();
        Map<String, Entry> models = new LinkedHashMap<>();
        for (Entry entry : entries) {
            // KEVLAR_HELMET is not a skin of KEVLAR.
            boolean alone = entry.category().equals("GRENADE") || entry.category().equals("GEAR");
            String known = alone || entry.category().equals("KNIFE") ? null : weapon.apply(entry.id());
            String key = known;
            if (key == null) {
                Entry model = alone ? entry : model(entry, entries, weapon);
                key = model.id();
                models.put(key, model);
            }
            skins.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);
        }
        List<Group> groups = new ArrayList<>(skins.size());
        skins.forEach((key, list) -> groups.add(new Group(key, models.containsKey(key) ? models.get(key).name() : title(list), List.copyOf(list))));
        return groups;
    }

    private static Entry model(Entry entry, List<Entry> all, Function<String, String> weapon) {
        Entry model = entry;
        for (Entry other : all) {
            // The beginning includes the namespace, as it is part of the id.
            if (other.category().equals(entry.category()) && other.id().indexOf(':') >= 0 && other.id().length() < model.id().length()
                    && entry.id().startsWith(other.id() + "_") && (entry.category().equals("KNIFE") || weapon.apply(other.id()) == null)) {
                model = other;
            }
        }
        return model;
    }

    /**
     * The words all names begin with; the shortest name when they share none. A weapon sold with one skin only
     * is told apart by the writing: "MP5-SD 碳元" is the MP5-SD with the skin 碳元.
     */
    private static String title(List<Entry> skins) {
        if (skins.size() == 1) {
            String[] words = skins.getFirst().name().split(" ");
            int latin = 0;
            while (latin < words.length && words[latin].chars().allMatch(c -> c < 0x80)) latin++;
            return latin == 0 ? skins.getFirst().name() : String.join(" ", List.of(words).subList(0, latin));
        }
        String common = skins.getFirst().name();
        String shortest = common;
        for (Entry entry : skins) {
            common = commonWords(common, entry.name());
            if (entry.name().length() < shortest.length()) shortest = entry.name();
        }
        return common.isEmpty() ? shortest : common;
    }

    private static String commonWords(String a, String b) {
        String[] left = a.split(" ");
        String[] right = b.split(" ");
        int same = 0;
        while (same < left.length && same < right.length && left[same].equals(right[same])) same++;
        return String.join(" ", List.of(left).subList(0, same));
    }
}
