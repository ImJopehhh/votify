package net.mappleproject.votify.bukkit.util;

import net.mappleproject.votify.platform.VotifyPlatform;
import net.mappleproject.votify.platform.YamlConfigAdapter;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Detects runtime server software (Folia / Purpur / Paper / Spigot / CraftBukkit)
 * and whether Velocity or BungeeCord proxy forwarding is active.
 */
public final class BukkitEnvironmentDetector {

    private BukkitEnvironmentDetector() {
    }

    public static VotifyPlatform.EnvironmentType detectEnvironment() {
        try {
            Path paperGlobal = Path.of("config", "paper-global.yml");
            if (Files.exists(paperGlobal)) {
                YamlConfigAdapter cfg = new YamlConfigAdapter();
                cfg.load(paperGlobal);
                if (cfg.getBoolean("proxies.velocity.enabled", false)) {
                    return VotifyPlatform.EnvironmentType.BRIDGED_BACKEND;
                }
            }
            Path spigotYml = Path.of("spigot.yml");
            if (Files.exists(spigotYml)) {
                YamlConfigAdapter cfg = new YamlConfigAdapter();
                cfg.load(spigotYml);
                if (cfg.getBoolean("settings.bungeecord", false)) {
                    return VotifyPlatform.EnvironmentType.BRIDGED_BACKEND;
                }
            }
        } catch (Exception ignored) {
        }
        return VotifyPlatform.EnvironmentType.STANDALONE_BUKKIT;
    }

    public static String detectServerPlatformName() {
        if (hasClass("io.papermc.paper.threadedregions.RegionizedServer")) {
            return "Folia";
        }
        if (hasClass("org.purpurmc.purpur.PurpurConfig")) {
            return "Purpur";
        }
        if (hasClass("com.destroystokyo.paper.PaperConfig") || hasClass("io.papermc.paper.configuration.Configuration")) {
            return "Paper";
        }
        if (hasClass("org.spigotmc.SpigotConfig")) {
            return "Spigot";
        }
        return "CraftBukkit";
    }

    private static boolean hasClass(String className) {
        try {
            Class.forName(className);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
