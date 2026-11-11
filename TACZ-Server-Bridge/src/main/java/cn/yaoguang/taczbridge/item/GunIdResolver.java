package cn.yaoguang.taczbridge.item;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Shared exact/canonical lookup rules for generated TACZ gun-pack metadata. */
public final class GunIdResolver {
    private static final Pattern BUILD_SUFFIX = Pattern.compile("-[0-9a-fA-F]{12}$");

    public enum Source { EXACT, CANONICAL, DEFAULT }

    public record Lookup<T>(String requestedId, @Nullable String matchedId,
                            Source source, T value) {
        public boolean isDefault() { return source == Source.DEFAULT; }
    }

    private GunIdResolver() {}

    public static String normalize(@Nullable String id) {
        return id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
    }

    public static String stripBuildSuffix(@Nullable String id) {
        return BUILD_SUFFIX.matcher(normalize(id)).replaceFirst("");
    }

    public static List<String> candidates(@Nullable String requestedId,
                                          Map<String, String> aliases) {
        String exact = normalize(requestedId);
        Set<String> candidates = new LinkedHashSet<>();
        if (!exact.isEmpty()) candidates.add(exact);
        String stripped = stripBuildSuffix(exact);
        if (!stripped.isEmpty()) candidates.add(stripped);

        List<String> initial = new ArrayList<>(candidates);
        for (String candidate : initial) {
            String alias = aliases.get(candidate);
            if (alias != null && !alias.isBlank()) {
                candidates.add(normalize(alias));
                candidates.add(stripBuildSuffix(alias));
            }
        }
        return List.copyOf(candidates);
    }

    public static <T> Lookup<T> lookup(@Nullable String requestedId,
                                       Map<String, T> values,
                                       Map<String, String> aliases,
                                       T defaultValue) {
        String exact = normalize(requestedId);
        for (String candidate : candidates(exact, aliases)) {
            T value = values.get(candidate);
            if (value != null) {
                Source source = candidate.equals(exact) ? Source.EXACT : Source.CANONICAL;
                return new Lookup<>(exact, candidate, source, value);
            }
        }
        return new Lookup<>(exact, null, Source.DEFAULT, defaultValue);
    }
}
