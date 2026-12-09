package net.mappleproject.votify.universal;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Post-shade verification ensuring the Universal Fat-JAR bundles all descriptors,
 * config profiles, and relocated dependencies without leaking forbidden platform APIs.
 */
class UniversalJarVerificationTest {

    @Test
    void verifiesUniversalFatJarDescriptorsRelocationsAndExclusions() throws Exception {
        String jarPathProp = System.getProperty("votify.jar.path", "target/Votify-1.2.0.jar");
        Path jarPath = Path.of(jarPathProp);
        assertTrue(Files.exists(jarPath), "Expected shaded universal JAR at " + jarPath.toAbsolutePath());

        Set<String> entries = new HashSet<>();
        String pluginYmlContent = null;
        String velocityJsonContent = null;
        String bungeeYmlContent = null;

        try (ZipFile zip = new ZipFile(jarPath.toFile())) {
            var en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry entry = en.nextElement();
                String name = entry.getName();
                entries.add(name);

                if (name.equals("plugin.yml")) {
                    pluginYmlContent = readEntry(zip, entry);
                } else if (name.equals("velocity-plugin.json")) {
                    velocityJsonContent = readEntry(zip, entry);
                } else if (name.equals("bungee.yml")) {
                    bungeeYmlContent = readEntry(zip, entry);
                }
            }
        }

        // 1. Platform descriptors
        assertNotNull(pluginYmlContent, "plugin.yml missing from universal JAR");
        assertTrue(pluginYmlContent.contains("folia-supported: true"));
        assertTrue(pluginYmlContent.contains("api-version: '1.21'"));

        assertNotNull(velocityJsonContent, "velocity-plugin.json missing from universal JAR");
        assertTrue(velocityJsonContent.contains("\"id\":\"votify\""));

        assertNotNull(bungeeYmlContent, "bungee.yml missing from universal JAR");
        assertTrue(bungeeYmlContent.contains("VotifyBungeePlugin"));

        // 2. Config profiles and resources
        assertTrue(entries.contains("configs/config-standalone.yml"));
        assertTrue(entries.contains("configs/config-proxy.yml"));
        assertTrue(entries.contains("configs/config-backend-bridge.yml"));
        assertTrue(entries.contains("voterewards.yml"));
        assertTrue(entries.contains("votedata.yml"));

        // 3. Relocated third-party libraries (HikariCP, SnakeYAML, and all 3 bStats flavors)
        assertTrue(entries.stream().anyMatch(e -> e.startsWith("net/mappleproject/votify/libs/hikari/")));
        assertTrue(entries.stream().anyMatch(e -> e.startsWith("net/mappleproject/votify/libs/snakeyaml/")));
        assertTrue(entries.contains("net/mappleproject/votify/libs/bstats/bukkit/Metrics.class"));
        assertTrue(entries.contains("net/mappleproject/votify/libs/bstats/bungeecord/Metrics.class"));
        assertTrue(entries.contains("net/mappleproject/votify/libs/bstats/velocity/Metrics.class"));

        // 4. Forbidden unrelocated / server platform APIs must NOT leak into Fat-JAR
        assertFalse(entries.stream().anyMatch(e -> e.startsWith("org/bstats/")));
        assertFalse(entries.stream().anyMatch(e -> e.startsWith("org/bukkit/")));
        assertFalse(entries.stream().anyMatch(e -> e.startsWith("io/papermc/")));
        assertFalse(entries.stream().anyMatch(e -> e.startsWith("com/velocitypowered/")));
        assertFalse(entries.stream().anyMatch(e -> e.startsWith("net/md_5/bungee/")));
        assertFalse(entries.stream().anyMatch(e -> e.startsWith("net/kyori/")));
        assertFalse(entries.stream().anyMatch(e -> e.startsWith("org/sqlite/")));
        assertFalse(entries.stream().anyMatch(e -> e.startsWith("org/yaml/snakeyaml/")));
        assertFalse(entries.stream().anyMatch(e -> e.startsWith("com/zaxxer/hikari/")));
    }

    private static String readEntry(ZipFile zip, ZipEntry entry) throws Exception {
        try (InputStream in = zip.getInputStream(entry)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
