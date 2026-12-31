package cn.yaoguang.taczbridge.cs2data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Three-way merge of a data file: a number the owner left at its old default takes
 * the new default, a number the owner changed stays as it is.
 */
final class Cs2DataMerge {
    private Cs2DataMerge() {}

    /**
     * @param base  the old default, null when it had none here
     * @param disk  what the server has, null when it has nothing here
     * @param fresh the new default, null when it is gone
     * @param kept  receives the path of every value that stays the owner's
     */
    static @Nullable JsonElement merge(@Nullable JsonElement base, @Nullable JsonElement disk,
                                       @Nullable JsonElement fresh, String path, List<String> kept) {
        if (disk == null || disk.equals(base) || disk.equals(fresh)) return fresh;
        if (disk.isJsonObject() && fresh != null && fresh.isJsonObject()) {
            JsonObject merged = new JsonObject();
            JsonObject old = base != null && base.isJsonObject() ? base.getAsJsonObject() : new JsonObject();
            JsonObject mine = disk.getAsJsonObject();
            for (var entry : fresh.getAsJsonObject().entrySet()) {
                String key = entry.getKey();
                merged.add(key, merge(old.get(key), mine.get(key), entry.getValue(), join(path, key), kept));
            }
            for (var entry : mine.entrySet()) {
                String key = entry.getKey();
                if (merged.has(key)) continue;
                JsonElement value = merge(old.get(key), entry.getValue(), null, join(path, key), kept);
                if (value != null) merged.add(key, value);
            }
            return merged;
        }
        kept.add(path);
        return disk;
    }

    private static String join(String path, String key) {
        return path.isEmpty() ? key : path + "." + key;
    }
}
