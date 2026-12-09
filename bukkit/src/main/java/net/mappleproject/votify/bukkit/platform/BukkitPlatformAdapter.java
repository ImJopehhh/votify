package net.mappleproject.votify.bukkit.platform;

import net.mappleproject.votify.bukkit.VotifyBukkitPlugin;
import net.mappleproject.votify.bukkit.reward.BukkitRewardExecutor;
import net.mappleproject.votify.bukkit.scheduler.ClassicBukkitSchedulerAdapter;
import net.mappleproject.votify.bukkit.scheduler.FoliaSchedulerAdapter;
import net.mappleproject.votify.bukkit.util.BukkitEnvironmentDetector;
import net.mappleproject.votify.platform.PlatformPlayer;
import net.mappleproject.votify.platform.PlatformScheduler;
import net.mappleproject.votify.platform.VotifyPlatform;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

public class BukkitPlatformAdapter implements VotifyPlatform {

    private final VotifyBukkitPlugin plugin;
    private final EnvironmentType environmentType;
    private final String serverPlatformName;
    private final PlatformScheduler scheduler;
    private BukkitRewardExecutor rewardExecutor;

    public BukkitPlatformAdapter(VotifyBukkitPlugin plugin) {
        this.plugin = plugin;
        this.environmentType = BukkitEnvironmentDetector.detectEnvironment();
        this.serverPlatformName = BukkitEnvironmentDetector.detectServerPlatformName();
        this.scheduler = FoliaSchedulerAdapter.isSupported()
                ? new FoliaSchedulerAdapter(plugin)
                : new ClassicBukkitSchedulerAdapter(plugin);
    }

    public void initRewardExecutor() {
        this.rewardExecutor = new BukkitRewardExecutor(plugin.getCore(), scheduler, plugin.getLogger());
    }

    public String getServerPlatformName() {
        return serverPlatformName;
    }

    @Override
    public EnvironmentType getEnvironmentType() {
        return environmentType;
    }

    @Override
    public String getPlatformLabel() {
        return serverPlatformName + " (" + Bukkit.getBukkitVersion() + ")";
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
        return Bukkit.getPluginManager().getPlugin("Votifier") != null
                || Bukkit.getPluginManager().getPlugin("NuVotifier") != null;
    }

    @Override
    public PlatformPlayer getOnlinePlayer(UUID uuid) {
        Player p = Bukkit.getPlayer(uuid);
        return p != null ? new BukkitPlatformPlayer(p, getConfiguredServerName()) : null;
    }

    @Override
    public PlatformPlayer getOnlinePlayer(String name) {
        Player p = Bukkit.getPlayerExact(name);
        if (p == null) p = Bukkit.getPlayer(name);
        return p != null ? new BukkitPlatformPlayer(p, getConfiguredServerName()) : null;
    }

    @Override
    public Collection<PlatformPlayer> getOnlinePlayers() {
        List<PlatformPlayer> list = new ArrayList<>();
        String srv = getConfiguredServerName();
        for (Player p : Bukkit.getOnlinePlayers()) {
            list.add(new BukkitPlatformPlayer(p, srv));
        }
        return list;
    }

    @Override
    public PlayerIdentity resolveKnownPlayer(String username) {
        Player online = Bukkit.getPlayerExact(username);
        if (online == null) {
            online = Bukkit.getPlayer(username);
        }
        if (online != null) {
            return new PlayerIdentity(online.getUniqueId(), online.getName(), true);
        }

        OfflinePlayer op = Bukkit.getOfflinePlayer(username);
        if (op.hasPlayedBefore()) {
            return new PlayerIdentity(op.getUniqueId(), op.getName() != null ? op.getName() : username, false);
        }

        for (OfflinePlayer candidate : Bukkit.getOfflinePlayers()) {
            if (candidate.getName() != null && candidate.getName().equalsIgnoreCase(username)) {
                return new PlayerIdentity(candidate.getUniqueId(), candidate.getName(), false);
            }
        }
        return null;
    }

    @Override
    public String resolveKnownPlayerName(UUID uuid) {
        OfflinePlayer op = Bukkit.getOfflinePlayer(uuid);
        return op.getName();
    }

    @Override
    public void dispatchConsoleCommand(String command) {
        scheduler.runGlobal(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command));
    }

    @Override
    public void broadcast(String legacyColoredMessage) {
        Bukkit.broadcastMessage(legacyColoredMessage);
    }

    @Override
    public void executeRewardForPlayer(PlatformPlayer player, String rewardString) {
        if (rewardExecutor == null) {
            initRewardExecutor();
        }
        if (player instanceof BukkitPlatformPlayer bp) {
            rewardExecutor.executeForPlayer(bp.getHandle(), rewardString);
        }
    }

    @Override
    public int getPlayerEmptyInventorySlots(PlatformPlayer player) {
        if (!(player instanceof BukkitPlatformPlayer bp)) {
            return Integer.MAX_VALUE;
        }
        int empty = 0;
        for (org.bukkit.inventory.ItemStack item : bp.getHandle().getInventory().getStorageContents()) {
            if (item == null || item.getType() == org.bukkit.Material.AIR) {
                empty++;
            }
        }
        return empty;
    }

    @Override
    public int countRequiredItemSlots(List<String> rewardStrings) {
        int slots = 0;
        for (String r : rewardStrings) {
            if (r != null && r.toLowerCase().startsWith("item:")) {
                slots++;
            }
        }
        return slots;
    }

    @Override
    public boolean sendBridgeMessage(String serverName, byte[] framedPayload) {
        return false;
    }

    @Override
    public boolean isServerPopulated(String serverName) {
        return !Bukkit.getOnlinePlayers().isEmpty();
    }

    @Override
    public void updateVotePartyBossBar(int current, int required) {
        if (plugin.getBossBar() != null) {
            plugin.getBossBar().update(current, required);
        }
    }

    @Override
    public void reloadBossBar() {
        if (plugin.getBossBar() != null) {
            plugin.getBossBar().init();
        }
    }

    private String getConfiguredServerName() {
        return plugin.getCore() != null ? plugin.getCore().getConfig().getString("server-name", "backend") : "backend";
    }
}
