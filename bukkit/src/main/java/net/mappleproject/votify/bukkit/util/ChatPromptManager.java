package net.mappleproject.votify.bukkit.util;

import net.mappleproject.votify.bukkit.VotifyBukkitPlugin;
import net.mappleproject.votify.bukkit.platform.BukkitPlatformPlayer;
import net.mappleproject.votify.util.ChatUI;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ChatPromptManager implements Listener {

    public interface PromptCallback {
        void onResponse(Player player, String input);
    }

    private final VotifyBukkitPlugin plugin;
    private final Map<UUID, PromptCallback> activePrompts = new ConcurrentHashMap<>();

    public ChatPromptManager(VotifyBukkitPlugin plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public void startPrompt(Player player, String promptTitle, PromptCallback callback) {
        activePrompts.put(player.getUniqueId(), callback);
        player.closeInventory();
        BukkitPlatformPlayer sender = new BukkitPlatformPlayer(player, "");
        ChatUI.sendHeader(sender, "VOTIFY", "CHAT INPUT");
        ChatUI.sendBullet(sender, promptTitle);
        ChatUI.sendLine(sender, "&7Type your input in chat, or type &c&ncancel&7 to abort.");
        ChatUI.sendFooter(sender);
    }

    public void cancelPrompt(Player player) {
        activePrompts.remove(player.getUniqueId());
        player.sendMessage(ChatUI.formatWarning("Prompt cancelled."));
    }

    public boolean hasPrompt(Player player) {
        return activePrompts.containsKey(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        PromptCallback callback = activePrompts.remove(player.getUniqueId());

        if (callback != null) {
            event.setCancelled(true);
            String message = event.getMessage().trim();

            if (message.equalsIgnoreCase("cancel")) {
                player.sendMessage(ChatUI.formatWarning("Operation cancelled."));
                return;
            }

            plugin.getPlatformAdapter().getScheduler().runForPlayer(player.getUniqueId(), () -> {
                if (player.isOnline()) {
                    callback.onResponse(player, message);
                }
            });
        }
    }
}
