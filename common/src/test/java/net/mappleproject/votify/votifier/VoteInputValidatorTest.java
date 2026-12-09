package net.mappleproject.votify.votifier;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VoteInputValidatorTest {

    @Test
    void acceptsValidJavaAndBedrockUsernames() {
        assertTrue(VoteInputValidator.isValidUsername("ImJopeh"));
        assertTrue(VoteInputValidator.isValidUsername("Player_123"));
        assertTrue(VoteInputValidator.isValidUsername(".BedrockUser"));
        assertTrue(VoteInputValidator.isValidUsername("*FloodgateUser1"));
    }

    @Test
    void rejectsCommandInjectionAndMalformedUsernames() {
        assertFalse(VoteInputValidator.isValidUsername(null));
        assertFalse(VoteInputValidator.isValidUsername(""));
        assertFalse(VoteInputValidator.isValidUsername("   "));
        assertFalse(VoteInputValidator.isValidUsername("Steve; op attacker"));
        assertFalse(VoteInputValidator.isValidUsername("Steve\nop attacker"));
        assertFalse(VoteInputValidator.isValidUsername("@a"));
        assertFalse(VoteInputValidator.isValidUsername("Steve Player"));
        assertFalse(VoteInputValidator.isValidUsername("TooLongUsername17"));
    }

    @Test
    void validatesServiceNamesAndBlocksTraversal() {
        assertTrue(VoteInputValidator.isValidServiceName("Minecraft-MP.com"));
        assertTrue(VoteInputValidator.isValidServiceName("PlanetMinecraft"));
        assertTrue(VoteInputValidator.isValidServiceName("top_g-1"));

        assertFalse(VoteInputValidator.isValidServiceName(null));
        assertFalse(VoteInputValidator.isValidServiceName(""));
        assertFalse(VoteInputValidator.isValidServiceName("../secret"));
        assertFalse(VoteInputValidator.isValidServiceName("a..b"));
        assertFalse(VoteInputValidator.isValidServiceName(".hidden"));
        assertFalse(VoteInputValidator.isValidServiceName("trailing."));
        assertFalse(VoteInputValidator.isValidServiceName("bad service"));
    }

    @Test
    void sanitizesWebhookMentionsAndAddresses() {
        assertEquals("unknown", VoteInputValidator.sanitizeAddress(null));
        assertEquals("198.51.100.24", VoteInputValidator.sanitizeAddress("198.51.100.24\r\n"));
        String sanitized = VoteInputValidator.sanitizeWebhookText("@everyone free @here\nvote");
        assertFalse(sanitized.contains("@everyone"));
        assertFalse(sanitized.contains("@here"));
        assertFalse(sanitized.contains("\n"));
    }
}
