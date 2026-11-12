package com.tacz.guns.compat.lrtactical;

import net.minecraft.resources.Identifier;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MeleeCompatIdResolver {
    private static final Pattern HASHED_PATH = Pattern.compile("^(.+)-[0-9a-fA-F]{12}$");

    private MeleeCompatIdResolver() {
    }

    public static Identifier canonicalize(Identifier id) {
        if (id == null) {
            return null;
        }
        Matcher matcher = HASHED_PATH.matcher(id.getPath());
        if (!matcher.matches()) {
            return id;
        }
        return Identifier.fromNamespaceAndPath(id.getNamespace(), matcher.group(1));
    }

    public static boolean isCanonical(Identifier id) {
        return id != null && id.equals(canonicalize(id));
    }
}
