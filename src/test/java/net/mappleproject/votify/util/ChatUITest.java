package net.mappleproject.votify.util;

import net.md_5.bungee.api.ChatColor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChatUITest {

    private static String plain(String colored) {
        return ChatColor.stripColor(colored);
    }

    @Test
    void gradientProducesColoredBoldCharacters() {
        String result = ColorUtil.gradient("VOTIFY", "#f5af19", "#e17055", true);
        assertNotNull(result);
        assertEquals("VOTIFY", plain(result));
        // Contains bold code and Bungee hex color marker
        assertTrue(result.contains("§x"));
        assertTrue(result.contains("§l"));
    }

    @Test
    void headerContainsBlankLineDividersAndBulletSubtitle() {
        String[] lines = ChatUI.formatHeader("VOTIFY", "YOUR STATISTICS");
        assertEquals(4, lines.length);
        assertEquals("", lines[0]);
        assertEquals("----------------------------------------", plain(lines[1]));
        assertEquals("  VOTIFY • YOUR STATISTICS", plain(lines[2]));
        assertEquals("----------------------------------------", plain(lines[3]));
    }

    @Test
    void footerContainsDividerAndBlankLine() {
        String[] lines = ChatUI.formatFooter();
        assertEquals(2, lines.length);
        assertEquals("----------------------------------------", plain(lines[0]));
        assertEquals("", lines[1]);
    }

    @Test
    void itemEnforcesStrictColonRuleAndTwoSpaceIndentation() {
        String line = ChatUI.formatItem("Total Votes", "42");
        assertEquals("  » Total Votes: 42", plain(line));
        assertFalse(plain(line).contains(" :"));

        // Even if caller passes trailing space or colon in label, strict colon rule prevents " :"
        String sanitized = ChatUI.formatItem("Monthly Votes : ", "12");
        assertEquals("  » Monthly Votes: 12", plain(sanitized));
    }

    @Test
    void commandItemFollowsStandardIndentationAndChevron() {
        String line = ChatUI.formatCommand("/vote stats", "View your vote statistics.");
        assertEquals("  » /vote stats: View your vote statistics.", plain(line));
        assertFalse(plain(line).contains(" :"));
    }

    @Test
    void feedbackAlertsFollowMappleProjectFormat() {
        assertEquals("» SUCCESS: Configuration reloaded.", plain(ChatUI.formatSuccess("Configuration reloaded.")));
        assertEquals("» WARNING: Inventory was full.", plain(ChatUI.formatWarning("Inventory was full.")));
        assertEquals("» ERROR: Player not found.", plain(ChatUI.formatError("Player not found.")));
        assertEquals("» INFO: Rewards are queued.", plain(ChatUI.formatInfo("Rewards are queued.")));
    }

    @Test
    void numberedSitePrefixFollowsChevronAndStrictColonRule() {
        String prefix = ChatUI.formatSiteEntryPrefix(1, "&#38bdf8PlanetMinecraft");
        assertEquals("  » 1. PlanetMinecraft ", plain(prefix));
    }

    @Test
    void handlesNullAndEdgeCaseInputsSafely() {
        assertEquals("", ColorUtil.gradient(null, "#f5af19", "#e17055", true));
        assertEquals("", ColorUtil.gradient("", "#f5af19", "#e17055", false));
        assertEquals("A", plain(ColorUtil.gradient("A", "#f5af19", "#e17055", true)));

        String[] headerNoSub = ChatUI.formatHeader("VOTIFY", "");
        assertEquals("  VOTIFY", plain(headerNoSub[2]));

        assertDoesNotThrow(() -> {
            ChatUI.sendHeader(null, "VOTIFY", "TEST");
            ChatUI.sendFooter(null);
            ChatUI.sendItem(null, "K", "V");
            ChatUI.sendCommand(null, "/v", "Desc");
            ChatUI.sendSuccess(null, "OK");
            ChatUI.sendWarning(null, "WARN");
            ChatUI.sendError(null, "ERR");
            ChatUI.sendInfo(null, "INFO");
        });
    }
}
