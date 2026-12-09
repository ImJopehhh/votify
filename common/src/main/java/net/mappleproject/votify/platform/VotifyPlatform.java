package net.mappleproject.votify.platform;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Core platform adapter implemented independently by Bukkit (Paper/Folia/Purpur/Spigot/CraftBukkit),
 * Velocity, and BungeeCord modules.
 */
public interface VotifyPlatform {

    enum EnvironmentType {
        STANDALONE_BUKKIT,
        BRIDGED_BACKEND,
        PROXY_VELOCITY,
        PROXY_BUNGEECORD
    }

    EnvironmentType getEnvironmentType();

    String getPlatformLabel();

    String getPluginVersion();

    Path getDataDirectory();

    Logger getLogger();

    PlatformScheduler getScheduler();

    boolean isExternalVotifierPresent();

    PlatformPlayer getOnlinePlayer(UUID uuid);

    PlatformPlayer getOnlinePlayer(String name);

    Collection<PlatformPlayer> getOnlinePlayers();

    /**
     * Resolves UUID and canonical username of an online or known offline player case-insensitively.
     */
    PlayerIdentity resolveKnownPlayer(String username);

    String resolveKnownPlayerName(UUID uuid);

    void dispatchConsoleCommand(String command);

    void broadcast(String legacyColoredMessage);

    /**
     * Executes a single reward string (e.g. "command: ...", "message: ...", "item: ...")
     * for an online player on the appropriate thread/region.
     */
    void executeRewardForPlayer(PlatformPlayer player, String rewardString);

    int getPlayerEmptyInventorySlots(PlatformPlayer player);

    int countRequiredItemSlots(List<String> rewardStrings);

    /**
     * Sends signed bridge payload to a backend server (only implemented on Proxy platforms).
     */
    boolean sendBridgeMessage(String serverName, byte[] framedPayload);

    /**
     * Checks whether a given backend server currently has at least one online player.
     */
    boolean isServerPopulated(String serverName);

    void updateVotePartyBossBar(int current, int required);

    void reloadBossBar();

    record PlayerIdentity(UUID uuid, String name, boolean online) {
    }
}
