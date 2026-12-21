package net.mappleproject.votify.commands;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Shared prefix-based tab-completion filter across Bukkit, BungeeCord, and Velocity.
 * Returns an empty list when no candidate matches what the user typed.
 */
public final class TabCompleteUtil {

    private TabCompleteUtil() {
    }

    public static List<String> filterClosest(List<String> candidates, String rawInput) {
        if (candidates == null || candidates.isEmpty()) {
            return Collections.emptyList();
        }
        String input = (rawInput == null) ? "" : rawInput.trim().toLowerCase(Locale.ROOT);

        List<String> uniqueSorted = new ArrayList<>();
        for (String c : candidates) {
            if (c != null && !c.isBlank() && !uniqueSorted.contains(c)) {
                uniqueSorted.add(c);
            }
        }
        uniqueSorted.sort(String.CASE_INSENSITIVE_ORDER);

        if (input.isEmpty()) {
            return uniqueSorted;
        }

        List<String> prefixMatches = new ArrayList<>();
        for (String candidate : uniqueSorted) {
            if (candidate.toLowerCase(Locale.ROOT).startsWith(input)) {
                prefixMatches.add(candidate);
            }
        }
        return prefixMatches;
    }
}
