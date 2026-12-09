package net.mappleproject.votify.votifier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PublicKey;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VotifierKeyManagerTest {

    @TempDir
    Path tempDir;

    @Test
    void generatesAndReloadsRsa2048KeypairAndDefaultToken() throws Exception {
        Path rsaDir = tempDir.resolve("rsa");
        Map<String, String> tokens = new HashMap<>();
        tokens.put("default", "");

        VotifierKeyManager manager = new VotifierKeyManager(rsaDir, tokens);
        manager.loadOrGenerateKeys();
        String token = manager.getOrGenerateDefaultToken();

        assertTrue(Files.exists(rsaDir.resolve("public.key")));
        assertTrue(Files.exists(rsaDir.resolve("private.key")));
        assertNotNull(manager.getPublicKey());
        assertNotNull(manager.getPrivateKey());
        assertEquals("RSA", manager.getPublicKey().getAlgorithm());
        assertNotNull(token);
        assertTrue(token.length() >= 26);

        // Reload with second instance and verify identical public key
        PublicKey originalPublic = manager.getPublicKey();
        Map<String, String> reloadTokens = new HashMap<>();
        reloadTokens.put("default", token);
        VotifierKeyManager reloaded = new VotifierKeyManager(rsaDir, reloadTokens);
        reloaded.loadOrGenerateKeys();

        assertArrayEquals(originalPublic.getEncoded(), reloaded.getPublicKey().getEncoded());
        assertEquals(token, reloaded.resolveToken("Minecraft-MP.com"));
        assertTrue(reloaded.getMaskedDefaultToken().contains("••••"));
        assertFalse(reloaded.getMaskedDefaultToken().equals(token));
    }

    @Test
    void rejectsShortTokensWhenResolving() {
        Path rsaDir = tempDir.resolve("rsa2");
        Map<String, String> tokens = new HashMap<>();
        tokens.put("default", "short");
        tokens.put("PlanetMinecraft", "StrongTokenWithSufficientLength123");

        VotifierKeyManager manager = new VotifierKeyManager(rsaDir, tokens);
        assertNull(manager.resolveToken("UnknownSite"));
        assertEquals("StrongTokenWithSufficientLength123", manager.resolveToken("PlanetMinecraft"));
        assertEquals("StrongTokenWithSufficientLength123", manager.resolveToken("planetminecraft"));
    }
}
