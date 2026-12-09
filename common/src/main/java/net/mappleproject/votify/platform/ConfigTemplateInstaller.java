package net.mappleproject.votify.platform;

import net.mappleproject.votify.votifier.VotifierKeyManager;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.logging.Logger;

/**
 * Installs environment-appropriate configuration templates on first startup
 * while preserving all explanatory comment sections and generating initial secrets securely.
 */
public final class ConfigTemplateInstaller {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private ConfigTemplateInstaller() {
    }

    public static String resolveTemplateResource(VotifyPlatform.EnvironmentType env) {
        return switch (env) {
            case PROXY_VELOCITY, PROXY_BUNGEECORD -> "configs/config-proxy.yml";
            case BRIDGED_BACKEND -> "configs/config-backend-bridge.yml";
            case STANDALONE_BUKKIT -> "configs/config-standalone.yml";
        };
    }

    public static void ensureConfigPresent(Path dataDir, VotifyPlatform.EnvironmentType env, Logger logger) throws IOException {
        Files.createDirectories(dataDir);
        Path configPath = dataDir.resolve("config.yml");
        if (Files.exists(configPath)) {
            return;
        }

        String resourcePath = resolveTemplateResource(env);
        try (InputStream in = ConfigTemplateInstaller.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IOException("Missing bundled configuration template: " + resourcePath);
            }
            String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            content = injectInitialSecrets(content, env);
            Files.writeString(configPath, content, StandardCharsets.UTF_8);
            if (logger != null) {
                logger.info("Installed default configuration profile '" + resourcePath + "' for " + env + ".");
            }
        }
    }

    public static void ensureResourcePresent(Path dataDir, String resourceName) throws IOException {
        Files.createDirectories(dataDir);
        Path target = dataDir.resolve(resourceName);
        if (Files.exists(target)) {
            return;
        }
        try (InputStream in = ConfigTemplateInstaller.class.getClassLoader().getResourceAsStream(resourceName)) {
            if (in == null) {
                throw new IOException("Missing bundled resource: " + resourceName);
            }
            Files.copy(in, target);
        }
    }

    /**
     * Replaces empty token/secret placeholders verbatim so YAML section comments remain untouched.
     */
    static String injectInitialSecrets(String rawYaml, VotifyPlatform.EnvironmentType env) {
        String updated = rawYaml;
        if (env != VotifyPlatform.EnvironmentType.BRIDGED_BACKEND) {
            String token = VotifierKeyManager.generateRandomToken(26);
            updated = updated.replaceFirst("(?m)^(\\s*default:\\s*)\"\"(.*)$", "$1\"" + token + "\"$2");
        }
        if (env == VotifyPlatform.EnvironmentType.PROXY_VELOCITY || env == VotifyPlatform.EnvironmentType.PROXY_BUNGEECORD) {
            byte[] secretBytes = new byte[24];
            SECURE_RANDOM.nextBytes(secretBytes);
            String hexSecret = HexFormat.of().formatHex(secretBytes);
            updated = updated.replaceFirst("(?m)^(\\s*shared-secret:\\s*)\"\"(.*)$", "$1\"" + hexSecret + "\"$2");
        }
        return updated;
    }
}
