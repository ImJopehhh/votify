package net.mappleproject.votify.bungee.platform;

import net.mappleproject.votify.bridge.BridgeConstants;
import net.mappleproject.votify.bungee.VotifyBungeePlugin;
import net.mappleproject.votify.platform.PlatformPlayer;
import net.mappleproject.votify.platform.PlatformScheduler;
import net.mappleproject.votify.platform.VotifyPlatform;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.util.ColorUtil;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.ProxiedPlayer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

public class BungeePlatformAdapter implements VotifyPlatform {

    private final VotifyBungeePlugin plugin;
    private final BungeeSchedulerAdapter scheduler;

    public BungeePlatformAdapter(VotifyBungeePlugin plugin) {
        this.plugin = plugin;
        this.scheduler = new BungeeSchedulerAdapter(plugin);
    }

    public void shutdown() {
        scheduler.shutdown();
    }

    @Override
    public EnvironmentType getEnvironmentType() {
        return EnvironmentType.PROXY_BUNGEECORD;
    }

    @Override
    public String getPlatformLabel() {
        return "BungeeCord " + ProxyServer.getInstance().getVersion();
    }

    @Override
    public String getPluginVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public Path getDataDirectory() {
        return plugin.getDataFolder().toPath();
    }

    @Override
    public Logger getLogger() {
        return plugin.getLogger();
    }

    @Override
    public PlatformScheduler getScheduler() {
        return scheduler;
    }

    @Override
    public boolean isExternalVotifierPresent() {
        return ProxyServer.getInstance().getPluginManager().getPlugin("NuVotifier") != null
                || ProxyServer.getInstance().getPluginManager().getPlugin("Votifier") != null;
    }

    @Override
    public PlatformPlayer getOnlinePlayer(UUID uuid) {
        ProxiedPlayer p = ProxyServer.getInstance().getPlayer(uuid);
        return p != null ? new BungeePlatformPlayer(p) : null;
    }

    @Override
    public PlatformPlayer getOnlinePlayer(String name) {
        ProxiedPlayer exact = ProxyServer.getInstance().getPlayer(name);
        if (exact != null) {
            return new BungeePlatformPlayer(exact);
        }
        for (ProxiedPlayer p : ProxyServer.getInstance().getPlayers()) {
            if (p.getName().equalsIgnoreCase(name)) {
                return new BungeePlatformPlayer(p);
            }
        }
        return null;
    }

    @Override
    public Collection<PlatformPlayer> getOnlinePlayers() {
        List<PlatformPlayer> list = new ArrayList<>();
        for (ProxiedPlayer p : ProxyServer.getInstance().getPlayers()) {
            list.add(new BungeePlatformPlayer(p));
        }
        return list;
    }

    @Override
    public PlayerIdentity resolveKnownPlayer(String username) {
        PlatformPlayer online = getOnlinePlayer(username);
        if (online != null) {
            return new PlayerIdentity(online.getUniqueId(), online.getName(), true);
        }
        if (plugin.getCore().getDatabaseManager() != null) {
            PlayerIdentity fromDb = plugin.getCore().getDatabaseManager().findPlayerByUsername(username);
            if (fromDb != null) {
                return fromDb;
            }
        }
        UUID offlineUuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
        return new PlayerIdentity(offlineUuid, username, false);
    }

    @Override
    public String resolveKnownPlayerName(UUID uuid) {
        ProxiedPlayer online = ProxyServer.getInstance().getPlayer(uuid);
        if (online != null) {
            return online.getName();
        }
        if (plugin.getCore().getDatabaseManager() != null) {
            return plugin.getCore().getDatabaseManager().findUsernameByUuid(uuid);
        }
        return null;
    }

    @Override
    public void dispatchConsoleCommand(String command) {
        ProxyServer.getInstance().getPluginManager().dispatchCommand(ProxyServer.getInstance().getConsole(), command);
    }

    @Override
    public void broadcast(String legacyColoredMessage) {
        ProxyServer.getInstance().broadcast(TextComponent.fromLegacyText(legacyColoredMessage));
    }

    @Override
    public void executeRewardForPlayer(PlatformPlayer player, String rewardString) {
        if (player == null || rewardString == null || rewardString.isBlank()) return;
        String[] parts = rewardString.split(":", 2);
        String type = parts[0].trim();
        String value = parts.length > 1 ? parts[1].trim() : "";
        switch (type.toLowerCase()) {
            case "command" -> dispatchConsoleCommand(value);
            case "message" -> {
                String prefix = plugin.getCore().getConfig().getString("messages.prefix", ChatUI.BRAND_PREFIX);
                player.sendMessage(ColorUtil.colorize(value.replace("%prefix%", prefix)));
            }
            default -> {
            }
        }
    }

    @Override
    public int getPlayerEmptyInventorySlots(PlatformPlayer player) {
        return Integer.MAX_VALUE;
    }

    @Override
    public int countRequiredItemSlots(List<String> rewardStrings) {
        return 0;
    }

    @Override
    public boolean sendBridgeMessage(String serverName, byte[] framedPayload) {
        ServerInfo info = ProxyServer.getInstance().getServerInfo(serverName);
        if (info == null || info.getPlayers().isEmpty()) {
            return false;
        }
        info.sendData(BridgeConstants.CHANNEL, framedPayload);
        return true;
    }

    @Override
    public boolean isServerPopulated(String serverName) {
        ServerInfo info = ProxyServer.getInstance().getServerInfo(serverName);
        return info != null && !info.getPlayers().isEmpty();
    }

    @Override
    public void updateVotePartyBossBar(int current, int required) {
        // BungeeCord API does not expose a native BossBar API; backend servers render BossBars
    }

    @Override
    public void reloadBossBar() {
    }
}
