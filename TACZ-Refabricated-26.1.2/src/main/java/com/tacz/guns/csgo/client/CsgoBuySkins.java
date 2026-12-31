package com.tacz.guns.csgo.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tacz.guns.GunMod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Which skin this client chose for each weapon of the buy menu. The file is read once, when first asked,
 * and written only when something changed; a missing or broken file is the same as no choice.
 */
public final class CsgoBuySkins {
    static final int MOST = 300;
    private static final long LARGEST = 64 * 1024;

    private final Path file;
    private Map<String, String> chosen;
    private boolean changed;

    public CsgoBuySkins(Path file) { this.file = file; }

    public String get(String weapon) { return map().get(weapon); }

    public void put(String weapon, String id) {
        if (id.equals(map().get(weapon))) return;
        // The newest at the end, so the oldest go first.
        map().remove(weapon);
        map().put(weapon, id);
        trim();
        changed = true;
    }

    public void save() {
        if (!changed) return;
        changed = false;
        JsonObject json = new JsonObject();
        chosen.forEach(json::addProperty);
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path next = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(next, json.toString(), StandardCharsets.UTF_8);
            Files.move(next, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            GunMod.LOGGER.warn("[TACZ] cannot write {}: {}", file, e.toString());
        }
    }

    private Map<String, String> map() {
        if (chosen != null) return chosen;
        chosen = new LinkedHashMap<>();
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > LARGEST) return chosen;
            JsonElement json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!json.isJsonObject()) return chosen;
            for (var entry : json.getAsJsonObject().entrySet()) {
                JsonElement value = entry.getValue();
                if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) chosen.put(entry.getKey(), value.getAsString());
            }
            trim();
        } catch (IOException | RuntimeException e) {
            GunMod.LOGGER.warn("[TACZ] cannot read {}: {}", file, e.toString());
        }
        return chosen;
    }

    private void trim() {
        Iterator<String> oldest = chosen.keySet().iterator();
        while (chosen.size() > MOST) {
            oldest.next();
            oldest.remove();
        }
    }
}
