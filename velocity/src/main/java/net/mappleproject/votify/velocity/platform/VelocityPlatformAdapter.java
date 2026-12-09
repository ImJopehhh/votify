package net.mappleproject.votify.velocity.platform;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.mappleproject.votify.bridge.BridgeConstants;
import net.mappleproject.votify.platform.PlatformPlayer;
import net.mappleproject.votify.platform.PlatformScheduler;
import net.mappleproject.votify.platform.VotifyPlatform;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.util.ColorUtil;
import net.mappleproject.votify.velocity.VotifyVelocityPlugin;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

public class VelocityPlatformAdapter implements VotifyPlatform {

    private static final MinecraftChannelIdentifier BRIDGE_CHANNEL = MinecraftChannelIdentifier.from(BridgeConstants.CHANNEL);

    private final VotifyVelocityPlugin plugin;
    private final ProxyServer proxy;
    private final Path dataDir;
    private final java.util.logging.Logger julLogger;
    private final VelocitySchedulerAdapter scheduler;
    private BossBar bossBar;

    public VelocityPlatformAdapter(VotifyVelocityPlugin plugin, ProxyServer proxy, Logger slf4jLogger, Path dataDir) {
        this.plugin = plugin;
        this.proxy = proxy;
        this.dataDir = dataDir;
        this.scheduler = new VelocitySchedulerAdapter(plugin, proxy);
        this.julLogger = createBridgedLogger(slf4jLogger);
    }

    public void shutdown() {
        clearBossBar();
        scheduler.shutdown();
    }

    @Override
    public EnvironmentType getEnvironmentType() {
        return EnvironmentType.PROXY_VELOCITY;
    }

    @Override
    public String getPlatformLabel() {
        return "Velocity " + proxy.getVersion().getVersion();
    }

    @Override
    public String getPluginVersion() {
        return "1.2.0";
    }

    @Override
    public Path getDataDirectory() {
        return dataDir;
    }

    @Override
    public java.util.logging.Logger getLogger() {
        return julLogger;
    }

    @Override
    public PlatformScheduler getScheduler() {
        return scheduler;
    }

    @Override
    public boolean isExternalVotifierPresent() {
        return proxy.getPluginManager().isLoaded("nuvotifier")
                || proxy.getPluginManager().isLoaded("votifier");
    }

    @Override
    public PlatformPlayer getOnlinePlayer(UUID uuid) {
        return proxy.getPlayer(uuid).map(VelocityPlatformPlayer::new).orElse(null);
    }

    @Override
    public PlatformPlayer getOnlinePlayer(String name) {
        Optional<Player> exact = proxy.getPlayer(name);
        if (exact.isPresent()) {
            return new VelocityPlatformPlayer(exact.get());
        }
        for (Player p : proxy.getAllPlayers()) {
            if (p.getUsername().equalsIgnoreCase(name)) {
                return new VelocityPlatformPlayer(p);
            }
        }
        return null;
    }

    @Override
    public Collection<PlatformPlayer> getOnlinePlayers() {
        List<PlatformPlayer> list = new ArrayList<>();
        for (Player p : proxy.getAllPlayers()) {
            list.add(new VelocityPlatformPlayer(p));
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
        UUID offlineUuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return new PlayerIdentity(offlineUuid, username, false);
    }

    @Override
    public String resolveKnownPlayerName(UUID uuid) {
        Optional<Player> online = proxy.getPlayer(uuid);
        if (online.isPresent()) {
            return online.get().getUsername();
        }
        if (plugin.getCore().getDatabaseManager() != null) {
            return plugin.getCore().getDatabaseManager().findUsernameByUuid(uuid);
        }
        return null;
    }

    @Override
    public void dispatchConsoleCommand(String command) {
        proxy.getCommandManager().executeAsync(proxy.getConsoleCommandSource(), command);
    }

    @Override
    public void broadcast(String legacyColoredMessage) {
        Component comp = LegacyComponentSerializer.legacySection().deserialize(legacyColoredMessage);
        proxy.sendMessage(comp);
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
                // Item rewards on Proxy require Bridge mode to a Bukkit/Paper/Folia backend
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
        Optional<RegisteredServer> srv = proxy.getServer(serverName);
        return srv.map(registeredServer -> registeredServer.sendPluginMessage(BRIDGE_CHANNEL, framedPayload)).orElse(false);
    }

    @Override
    public boolean isServerPopulated(String serverName) {
        return proxy.getServer(serverName).map(s -> !s.getPlayersConnected().isEmpty()).orElse(false);
    }

    @Override
    public void updateVotePartyBossBar(int current, int required) {
        if (plugin.getCore() == null || !isGlobalBossBarEnabled()) return;
        if (bossBar == null) {
            initBossBar();
        }
        if (bossBar == null) return;
        float progress = required > 0 ? Math.min(1.0f, Math.max(0.0f, (float) current / (float) required)) : 0.0f;
        int percent = (int) (progress * 100);
        String template = plugin.getCore().getConfig().getString("voteparty.bossbar.title",
                "&#d946ef&lVOTE PARTY: &e%current%&7/&6%required% votes &8(&b%percent%%&8)");
        String title = ColorUtil.colorize(template
                .replace("%current%", String.valueOf(current))
                .replace("%required%", String.valueOf(required))
                .replace("%percent%", String.valueOf(percent)));
        bossBar.name(LegacyComponentSerializer.legacySection().deserialize(title));
        bossBar.progress(progress);
    }

    @Override
    public void reloadBossBar() {
        clearBossBar();
        if (isGlobalBossBarEnabled()) {
            initBossBar();
            int cur = plugin.getCore().getVoteDataService().getVotePartyCurrent();
            int req = plugin.getCore().getVoteDataService().getVotePartyRequired();
            updateVotePartyBossBar(cur, req);
        }
    }

    public void addPlayerToBossBar(Player player) {
        if (bossBar != null && isGlobalBossBarEnabled()) {
            player.showBossBar(bossBar);
        }
    }

    public void removePlayerFromBossBar(Player player) {
        if (bossBar != null) {
            player.hideBossBar(bossBar);
        }
    }

    private boolean isGlobalBossBarEnabled() {
        if (plugin.getCore() == null) return false;
        return plugin.getCore().getConfig().getBoolean("voteparty.bossbar.enabled", false)
                && plugin.getCore().getConfig().getString("voteparty.scope", "LOCAL").equalsIgnoreCase("GLOBAL");
    }

    private void initBossBar() {
        BossBar.Color color = BossBar.Color.PURPLE;
        try {
            color = BossBar.Color.valueOf(plugin.getCore().getConfig().getString("voteparty.bossbar.color", "PURPLE").toUpperCase());
        } catch (IllegalArgumentException ignored) {
        }
        BossBar.Overlay overlay = BossBar.Overlay.PROGRESS;
        String title = ColorUtil.colorize(plugin.getCore().getConfig().getString("voteparty.bossbar.title", "VOTE PARTY"));
        this.bossBar = BossBar.bossBar(LegacyComponentSerializer.legacySection().deserialize(title), 0.0f, color, overlay);
        for (Player p : proxy.getAllPlayers()) {
            p.showBossBar(bossBar);
        }
    }

    private void clearBossBar() {
        if (bossBar != null) {
            for (Player p : proxy.getAllPlayers()) {
                p.hideBossBar(bossBar);
            }
            bossBar = null;
        }
    }

    private static java.util.logging.Logger createBridgedLogger(Logger slf4j) {
        java.util.logging.Logger jul = java.util.logging.Logger.getLogger("Votify-Velocity");
        jul.setUseParentHandlers(false);
        for (Handler h : jul.getHandlers()) {
            jul.removeHandler(h);
        }
        jul.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.SEVERE.intValue()) {
                    slf4j.error(record.getMessage(), record.getThrown());
                } else if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    slf4j.warn(record.getMessage(), record.getThrown());
                } else {
                    slf4j.info(record.getMessage());
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        return jul;
    }
}
