package cn.yaoguang.csgoarena.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Arbor/Folia {@code /tpsbar} and {@code /regionbar} are toggles.
 * Hide and restore must remember the player's own preference: never send a
 * command that would turn on a bar the player did not already have open.
 * Arbor's {@code Enabled/Disabled Bar type} chat is the command-side truth;
 * Adventure {@code hideBossBar} leftovers must not be treated as "still on".
 */
public final class OverlayHudBarPolicy {
    private OverlayHudBarPolicy() {
    }

    public record Preference(boolean tps, boolean region) {
        public static final Preference NONE = new Preference(false, false);

        public boolean none() {
            return !tps && !region;
        }

        public Preference or(Preference other) {
            if (other == null) return this;
            return new Preference(tps || other.tps, region || other.region);
        }

        public String label() {
            if (none()) return "none";
            if (tps && region) return "tps,region";
            return tps ? "tps" : "region";
        }

        public static Preference fromTitles(Collection<String> titles) {
            boolean tps = false;
            boolean region = false;
            if (titles != null) {
                for (String title : titles) {
                    if (looksLikeTpsBar(title)) tps = true;
                    if (looksLikeRegionBar(title)) region = true;
                }
            }
            return new Preference(tps, region);
        }

        public static Preference fromCommands(Collection<String> commands) {
            boolean tps = false;
            boolean region = false;
            if (commands != null) {
                for (String command : commands) {
                    if (command == null) continue;
                    String label = command.trim().toLowerCase(Locale.ROOT);
                    if (label.equals("tpsbar")) tps = true;
                    if (label.equals("regionbar")) region = true;
                }
            }
            return new Preference(tps, region);
        }
    }

    public record Feedback(boolean enabled, boolean tps, boolean region) {
        public static Feedback parse(String message) {
            if (message == null || message.isBlank()) return null;
            boolean enabled;
            if (message.contains("Enabled Bar type")) enabled = true;
            else if (message.contains("Disabled Bar type")) enabled = false;
            else return null;
            String lower = message.toLowerCase(Locale.ROOT);
            boolean tps = lower.contains("tps");
            boolean region = lower.contains("region");
            if (!tps && !region) return null;
            return new Feedback(enabled, tps, region);
        }
    }

    public record CommandState(Boolean tpsOn, Boolean regionOn) {
        public static final CommandState UNKNOWN = new CommandState(null, null);

        public CommandState apply(Feedback feedback) {
            if (feedback == null) return this;
            return new CommandState(
                    feedback.tps() ? Boolean.valueOf(feedback.enabled()) : tpsOn,
                    feedback.region() ? Boolean.valueOf(feedback.enabled()) : regionOn);
        }

        public String label() {
            return "tps=" + token(tpsOn) + ",region=" + token(regionOn);
        }

        private static String token(Boolean value) {
            if (value == null) return "unknown";
            return value ? "on" : "off";
        }
    }

    public static boolean looksLikeTpsBar(String title) {
        if (title == null || title.isBlank()) return false;
        String upper = title.toUpperCase(Locale.ROOT);
        return upper.contains("TPS")
                && (upper.contains("MSPT") || title.contains("延迟") || upper.contains("PING"));
    }

    public static boolean looksLikeRegionBar(String title) {
        if (title == null || title.isBlank()) return false;
        boolean load = title.contains("负载") || title.toUpperCase(Locale.ROOT).contains("UTIL");
        boolean chunks = title.contains("区块") || title.toUpperCase(Locale.ROOT).contains("CHUNK");
        boolean entities = title.contains("实体") || title.toUpperCase(Locale.ROOT).contains("ENTIT");
        return load && (chunks || entities);
    }

    public static List<String> hideCommandsFor(Collection<String> titles) {
        return hideCommandsFor(Preference.fromTitles(titles));
    }

    public static List<String> hideCommandsFor(Preference preference) {
        return hideCommandsFor(preference, Preference.NONE);
    }

    public static List<String> hideCommandsFor(Preference visible, Preference alreadyHidden) {
        if (visible == null || visible.none()) return List.of();
        Preference hidden = alreadyHidden == null ? Preference.NONE : alreadyHidden;
        return commandsFor(new Preference(
                visible.tps() && !hidden.tps(),
                visible.region() && !hidden.region()));
    }

    public static List<String> restoreCommandsFor(Preference remembered, Collection<String> titles) {
        return restoreCommandsFor(remembered, titles, CommandState.UNKNOWN, Preference.NONE);
    }

    public static List<String> restoreCommandsFor(Preference remembered, Collection<String> titles,
                                                 CommandState commandState, Preference issuedHide) {
        if (remembered == null || remembered.none()) return List.of();
        Preference current = Preference.fromTitles(titles);
        CommandState arbor = commandState == null ? CommandState.UNKNOWN : commandState;
        Preference issued = issuedHide == null ? Preference.NONE : issuedHide;
        List<String> commands = new ArrayList<>(2);
        if (remembered.tps() && currentlyOff(current.tps(), arbor.tpsOn(), issued.tps())) {
            commands.add("tpsbar");
        }
        if (remembered.region() && currentlyOff(current.region(), arbor.regionOn(), issued.region())) {
            commands.add("regionbar");
        }
        return commands;
    }

    public static String feedbackPlayerName(String message) {
        if (message == null) return null;
        int index = message.lastIndexOf(" for ");
        if (index < 0) return null;
        String tail = message.substring(index + 5).trim();
        if (tail.isEmpty()) return null;
        int close = tail.lastIndexOf(']');
        if (close >= 0 && close + 1 < tail.length()) {
            String name = tail.substring(close + 1).trim();
            return name.isEmpty() ? null : name;
        }
        return tail;
    }

    private static List<String> commandsFor(Preference preference) {
        if (preference == null || preference.none()) return List.of();
        List<String> commands = new ArrayList<>(2);
        if (preference.tps()) commands.add("tpsbar");
        if (preference.region()) commands.add("regionbar");
        return commands;
    }

    private static boolean currentlyOff(boolean titleOn, Boolean arborOn, boolean issuedHide) {
        if (arborOn != null) return !arborOn;
        if (issuedHide) return true;
        return !titleOn;
    }
}
