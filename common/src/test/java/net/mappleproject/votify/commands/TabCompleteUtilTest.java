package net.mappleproject.votify.commands;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TabCompleteUtilTest {

    private static final List<String> PLAYER_SUBS = List.of(
            "help", "sites", "links", "leaderboard", "top", "info", "stats", "claim"
    );
    private static final List<String> ADMIN_SUBS = List.of(
            "help", "testvote", "party", "setvotes", "resetplayer", "topvoter",
            "webhook", "votifier", "bridge", "update", "reload", "editor", "rewardsettings"
    );

    @Test
    void returnsAllSortedWhenInputIsEmpty() {
        List<String> result = TabCompleteUtil.filterClosest(PLAYER_SUBS, "");
        assertEquals(PLAYER_SUBS.size(), result.size());
        assertEquals("claim", result.get(0));
        assertEquals("top", result.get(result.size() - 1));
    }

    @Test
    void matchesPrefixStrictlyWhenAvailable() {
        assertEquals(List.of("info"), TabCompleteUtil.filterClosest(PLAYER_SUBS, "inf"));
        assertEquals(List.of("sites", "stats"), TabCompleteUtil.filterClosest(PLAYER_SUBS, "s"));
        assertEquals(List.of("help"), TabCompleteUtil.filterClosest(ADMIN_SUBS, "he"));
        assertEquals(List.of("help"), TabCompleteUtil.filterClosest(ADMIN_SUBS, "HELP"));
        assertEquals(List.of("testvote"), TabCompleteUtil.filterClosest(ADMIN_SUBS, "te"));
    }

    @Test
    void returnsEmptyWhenNoCandidateMatches() {
        assertEquals(List.of(), TabCompleteUtil.filterClosest(PLAYER_SUBS, "aakddwfnd"));
        assertEquals(List.of(), TabCompleteUtil.filterClosest(ADMIN_SUBS, "hepl"));
        assertEquals(List.of(), TabCompleteUtil.filterClosest(PLAYER_SUBS, "infz"));
        assertEquals(List.of(), TabCompleteUtil.filterClosest(PLAYER_SUBS, "board"));
    }
}
