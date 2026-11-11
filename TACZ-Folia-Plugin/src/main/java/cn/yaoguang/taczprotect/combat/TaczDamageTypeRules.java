package cn.yaoguang.taczprotect.combat;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

public final class TaczDamageTypeRules {
    private static final Pattern KEY_PATTERN = Pattern.compile("[a-z0-9._-]+:[a-z0-9/._-]+");
    private static final Set<String> STANDARD_BULLET_TYPES = Set.of(
            "tacz:bullet",
            "tacz:bullet_ignore_armor",
            "tacz:bullet_void",
            "tacz:bullet_void_ignore_armor"
    );

    private final Set<String> allowedTypes;
    private final boolean usedFallback;

    public TaczDamageTypeRules(Collection<?> configuredTypes) {
        var validated = new LinkedHashSet<String>();
        boolean invalid = configuredTypes == null || configuredTypes.isEmpty();
        if (!invalid) {
            for (Object configuredType : configuredTypes) {
                if (!(configuredType instanceof String value)) {
                    invalid = true;
                    break;
                }
                String candidate = value.trim();
                if (!KEY_PATTERN.matcher(candidate).matches()) {
                    invalid = true;
                    break;
                }
                validated.add(candidate);
            }
        }
        usedFallback = invalid || validated.isEmpty();
        allowedTypes = usedFallback ? STANDARD_BULLET_TYPES : Set.copyOf(validated);
    }

    public Set<String> allowedTypes() {
        return allowedTypes;
    }

    public boolean usedFallback() {
        return usedFallback;
    }

    public GunDamageClassifier.Verdict classify(String damageTypeKey) {
        if (damageTypeKey == null || damageTypeKey.isBlank()) {
            return GunDamageClassifier.Verdict.UNKNOWN;
        }
        return allowedTypes.contains(damageTypeKey)
                ? GunDamageClassifier.Verdict.GUN
                : GunDamageClassifier.Verdict.NOT_GUN;
    }
}
