package com.tacz.guns.resource.manager;

import com.google.gson.JsonElement;
import net.minecraft.resources.Identifier;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 去掉枪包里的「构建副本」。
 *
 * <p>有些枪包打包时把同一个文件多留了一份带 12 位十六进制后缀的拷贝
 * （{@code scope_awp.json} 旁边还有 {@code scope_awp-58e76db18511.json}）。
 * 放在 index 目录下的拷贝会被当成另一个 id 加载进来，于是创造栏里多出一批同名的
 * 「幽灵」配件 / 弹药，服务端的表里却没有它们。原 id 存在时，这些拷贝一律不加载。</p>
 */
public final class BuildCopyFilter {
    private static final Pattern BUILD_SUFFIX = Pattern.compile("-[0-9a-f]{12}$");

    private BuildCopyFilter() {
    }

    /** @return the id without its build suffix, or {@code null} when it has none. */
    public static Identifier original(Identifier id) {
        String path = id.getPath();
        if (!BUILD_SUFFIX.matcher(path).find()) {
            return null;
        }
        return Identifier.fromNamespaceAndPath(id.getNamespace(), path.substring(0, path.length() - 13));
    }

    public static Map<Identifier, JsonElement> withoutBuildCopies(Map<Identifier, JsonElement> objects) {
        Map<Identifier, JsonElement> filtered = null;
        for (Identifier id : objects.keySet()) {
            Identifier original = original(id);
            if (original != null && objects.containsKey(original)) {
                if (filtered == null) {
                    filtered = new LinkedHashMap<>(objects);
                }
                filtered.remove(id);
            }
        }
        return filtered == null ? objects : filtered;
    }
}
