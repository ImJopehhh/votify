package net.mappleproject.votify.commands;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Shared smart tab-completion filter across Bukkit, BungeeCord, and Velocity.
 * Priority: prefix match -> substring match -> closest Levenshtein distance match.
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

        // 1. Prefix match (e.g. "inf" -> ["info"])
        List<String> prefixMatches = new ArrayList<>();
        for (String candidate : uniqueSorted) {
            if (candidate.toLowerCase(Locale.ROOT).startsWith(input)) {
                prefixMatches.add(candidate);
            }
        }
        if (!prefixMatches.isEmpty()) {
            return prefixMatches;
        }

        // 2. Substring match fallback (e.g. "board" -> ["leaderboard"])
        List<String> containsMatches = new ArrayList<>();
        for (String candidate : uniqueSorted) {
            if (candidate.toLowerCase(Locale.ROOT).contains(input)) {
                containsMatches.add(candidate);
            }
        }
        if (!containsMatches.isEmpty()) {
            return containsMatches;
        }

        // 3. Closest Levenshtein distance fallback so minor typos never return an empty list
        int bestDistance = Integer.MAX_VALUE;
        List<String> closest = new ArrayList<>();
        for (String candidate : uniqueSorted) {
            int dist = levenshtein(input, candidate.toLowerCase(Locale.ROOT));
            if (dist < bestDistance) {
                bestDistance = dist;
                closest.clear();
                closest.add(candidate);
            } else if (dist == bestDistance) {
                closest.add(candidate);
            }
        }
        closest.sort(Comparator.comparing(String::toLowerCase));
        return closest;
    }

    static int levenshtein(String a, String b) {
        int m = a.length();
        int n = b.length();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            for (int j = 1; j <= n; j++) {
                int cost = (a.charAt(i - 1) == b.charAt(j - 1)) ? 0 : 1;
                curr[j] = Math.min(
                        Math.min(curr[j - 1] + 1, prev[j] + 1),
                        prev[j - 1] + cost
                );
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[n];
    }
}
