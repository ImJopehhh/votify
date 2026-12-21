package net.mappleproject.votify.bukkit.listeners;

import net.mappleproject.votify.bukkit.VotifyBukkitPlugin;
import net.mappleproject.votify.bukkit.gui.PlayerGui;
import net.mappleproject.votify.bukkit.gui.RewardEditor;
import net.mappleproject.votify.bukkit.gui.RewardTypeSelectGui;
import net.mappleproject.votify.bukkit.gui.ServiceRewardEditor;
import net.mappleproject.votify.bukkit.platform.BukkitPlatformPlayer;
import net.mappleproject.votify.bukkit.util.ChatLinkDispatcher;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.util.ColorUtil;
import net.mappleproject.votify.util.FloodgateHook;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class GuiListener implements Listener {

    private final VotifyBukkitPlugin plugin;

    public GuiListener(VotifyBukkitPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent e) {
        InventoryHolder holder = e.getInventory().getHolder();
        if (!(e.getWhoClicked() instanceof Player player)) return;

        if (holder instanceof RewardEditor) {
            e.setCancelled(true);
            ItemStack clickedItem = e.getCurrentItem();
            if (clickedItem == null || clickedItem.getType() == Material.AIR) return;

            int slot = e.getRawSlot();
            if (slot == 53 || clickedItem.getType() == Material.EMERALD) {
                plugin.getChatPromptManager().startPrompt(player, "&a&lEnter New Vote Service Name &7(e.g. PlanetMinecraft):", (p, input) -> {
                    String serviceName = input.trim().replace(" ", "_");
                    if (serviceName.isEmpty() || serviceName.contains(".")) {
                        p.sendMessage(ChatUI.formatError("Invalid service name! Cannot contain dots or be empty."));
                        return;
                    }
                    if (plugin.getCore().getVoteRewardsConfig().contains("rewards." + serviceName)) {
                        p.sendMessage(ChatUI.formatError("A service with that name already exists!"));
                        new RewardEditor(plugin).openInventory(p);
                        return;
                    }
                    plugin.getCore().getVoteRewardsConfig().set("rewards." + serviceName, new ArrayList<String>());
                    plugin.getCore().saveVoteRewardsConfig();
                    p.sendMessage(ChatUI.formatSuccess("Service &e'" + serviceName + "' &fcreated! Opening editor..."));
                    new ServiceRewardEditor(plugin, serviceName).openInventory(p);
                });
                return;
            }

            if (clickedItem.getType() == Material.PAPER && clickedItem.hasItemMeta() && clickedItem.getItemMeta().hasDisplayName()) {
                String serviceName = ColorUtil.stripColor(clickedItem.getItemMeta().getDisplayName());
                new ServiceRewardEditor(plugin, serviceName).openInventory(player);
            }
            return;
        }

        if (holder instanceof ServiceRewardEditor editor) {
            e.setCancelled(true);
            String serviceName = editor.getServiceName();
            ItemStack clickedItem = e.getCurrentItem();
            if (clickedItem == null || clickedItem.getType() == Material.AIR) return;

            int slot = e.getRawSlot();
            if (slot == 45 || (clickedItem.getType() == Material.ARROW && clickedItem.getItemMeta() != null
                    && clickedItem.getItemMeta().getDisplayName().contains("Go Back"))) {
                new RewardEditor(plugin).openInventory(player);
                return;
            }

            if (slot == 49 || (clickedItem.getType() == Material.BARRIER && clickedItem.getItemMeta() != null
                    && clickedItem.getItemMeta().getDisplayName().contains("Delete Service"))) {
                if (e.isRightClick()) {
                    if (serviceName.equalsIgnoreCase("default")) {
                        player.sendMessage(ChatUI.formatError("The 'default' service cannot be deleted!"));
                        return;
                    }
                    plugin.getCore().getVoteRewardsConfig().set("rewards." + serviceName, null);
                    plugin.getCore().saveVoteRewardsConfig();
                    player.sendMessage(ChatUI.formatSuccess("Service &e'" + serviceName + "' &fhas been successfully deleted."));
                    new RewardEditor(plugin).openInventory(player);
                } else {
                    player.sendMessage(ChatUI.formatWarning("Please &cRight-Click &fon the barrier to confirm deleting service: &e" + serviceName));
                }
                return;
            }

            if (slot == 53 || (clickedItem.getType() == Material.EMERALD && clickedItem.getItemMeta() != null
                    && clickedItem.getItemMeta().getDisplayName().contains("Add New Reward"))) {
                new RewardTypeSelectGui(plugin, player, serviceName).open();
                return;
            }

            if (slot >= 0 && slot < 45 && e.isRightClick()) {
                List<String> rewards = plugin.getCore().getVoteRewardsConfig().getStringList("rewards." + serviceName);
                if (slot < rewards.size()) {
                    String removed = rewards.remove(slot);
                    plugin.getCore().getVoteRewardsConfig().set("rewards." + serviceName, rewards);
                    plugin.getCore().saveVoteRewardsConfig();
                    player.sendMessage(ChatUI.formatSuccess("Deleted reward #" + (slot + 1) + " (&7" + removed + "&f)"));
                    new ServiceRewardEditor(plugin, serviceName).openInventory(player);
                }
            }
            return;
        }

        if (holder instanceof RewardTypeSelectGui selectGui) {
            e.setCancelled(true);
            String serviceName = selectGui.getServiceName();
            int slot = e.getRawSlot();

            if (slot == 22) {
                new ServiceRewardEditor(plugin, serviceName).openInventory(player);
                return;
            }

            if (slot == 11) {
                plugin.getChatPromptManager().startPrompt(player, "&e&lEnter Console Command &7(use %player% placeholder):", (p, input) -> {
                    String cmd = input.startsWith("/") ? input.substring(1) : input;
                    List<String> list = plugin.getCore().getVoteRewardsConfig().getStringList("rewards." + serviceName);
                    list.add("command: " + cmd);
                    plugin.getCore().getVoteRewardsConfig().set("rewards." + serviceName, list);
                    plugin.getCore().saveVoteRewardsConfig();
                    p.sendMessage(ChatUI.formatSuccess("Added command reward: &e" + cmd));
                    new ServiceRewardEditor(plugin, serviceName).openInventory(p);
                });
                return;
            }

            if (slot == 13) {
                plugin.getChatPromptManager().startPrompt(player, "&a&lEnter Message Reward &7(color codes like &a supported):", (p, input) -> {
                    List<String> list = plugin.getCore().getVoteRewardsConfig().getStringList("rewards." + serviceName);
                    list.add("message: " + input);
                    plugin.getCore().getVoteRewardsConfig().set("rewards." + serviceName, list);
                    plugin.getCore().saveVoteRewardsConfig();
                    p.sendMessage(ChatUI.formatSuccess("Added message reward: &e" + input));
                    new ServiceRewardEditor(plugin, serviceName).openInventory(p);
                });
                return;
            }

            if (slot == 15) {
                if (e.isLeftClick()) {
                    ItemStack hand = player.getInventory().getItemInMainHand();
                    if (hand == null || hand.getType() == Material.AIR) {
                        player.sendMessage(ChatUI.formatError("You are not holding any item in your main hand!"));
                        return;
                    }
                    String itemString = RewardTypeSelectGui.serializeItem(hand);
                    List<String> list = plugin.getCore().getVoteRewardsConfig().getStringList("rewards." + serviceName);
                    list.add(itemString);
                    plugin.getCore().getVoteRewardsConfig().set("rewards." + serviceName, list);
                    plugin.getCore().saveVoteRewardsConfig();
                    player.sendMessage(ChatUI.formatSuccess("Added item reward: &e" + itemString));
                    new ServiceRewardEditor(plugin, serviceName).openInventory(player);
                } else if (e.isRightClick()) {
                    plugin.getChatPromptManager().startPrompt(player, "&6&lEnter Item Reward String &7(e.g. DIAMOND 5 name:&bLucky_Diamond):", (p, input) -> {
                        String itemString = input.toLowerCase().startsWith("item:") ? input : "item: " + input;
                        List<String> list = plugin.getCore().getVoteRewardsConfig().getStringList("rewards." + serviceName);
                        list.add(itemString);
                        plugin.getCore().getVoteRewardsConfig().set("rewards." + serviceName, list);
                        plugin.getCore().saveVoteRewardsConfig();
                        p.sendMessage(ChatUI.formatSuccess("Added item reward: &e" + itemString));
                        new ServiceRewardEditor(plugin, serviceName).openInventory(p);
                    });
                }
            }
            return;
        }

        ItemStack clickedItem = e.getCurrentItem();
        if (clickedItem == null || clickedItem.getType() == Material.AIR) return;

        if (holder instanceof PlayerGui gui) {
            e.setCancelled(true);
            int rawSlot = e.getRawSlot();
            if (rawSlot < 0 || rawSlot >= e.getInventory().getSize()) {
                return;
            }
            BukkitPlatformPlayer wrapped = new BukkitPlatformPlayer(player, plugin.getCore().getConfig().getString("server-name", "backend"));

            if (gui.getType() == PlayerGui.GuiType.MAIN) {
                if (clickedItem.getType() == Material.BEACON) {
                    if (!plugin.getCore().getVotifyCommandCore().hasPlayerPerm(wrapped, "sites")) {
                        player.sendMessage(plugin.getCore().getMessage("no-permission"));
                        return;
                    }
                    new PlayerGui(plugin, player, PlayerGui.GuiType.SITES, true).open();
                } else if (clickedItem.getType() == Material.PLAYER_HEAD && clickedItem.getItemMeta() != null
                        && clickedItem.getItemMeta().getDisplayName().contains("Your Stats")) {
                    if (!plugin.getCore().getVotifyCommandCore().hasPlayerPerm(wrapped, "info")) {
                        player.sendMessage(plugin.getCore().getMessage("no-permission"));
                        return;
                    }
                    new PlayerGui(plugin, player, PlayerGui.GuiType.STATS, true).open();
                } else if (clickedItem.getType() == Material.GOLD_INGOT) {
                    if (!plugin.getCore().getVotifyCommandCore().hasPlayerPerm(wrapped, "leaderboard")) {
                        player.sendMessage(plugin.getCore().getMessage("no-permission"));
                        return;
                    }
                    new PlayerGui(plugin, player, PlayerGui.GuiType.LEADERBOARD, true).open();
                }
            } else if (gui.getType() == PlayerGui.GuiType.SITES) {
                if (rawSlot == 22 && clickedItem.getType() == Material.ARROW) {
                    handleNavigationArrow(player, gui);
                    return;
                }
                String key = gui.getSiteKeyForSlot(rawSlot);
                if (key == null) {
                    return;
                }
                String rawName = plugin.getCore().getConfig().getString("vote-sites." + key + ".name", key);
                String siteName = ColorUtil.colorize(rawName);
                String url = plugin.getCore().getConfig().getString("vote-sites." + key + ".url", "").trim();
                player.closeInventory();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1.0f, 1.0f);

                if (url.isEmpty()) {
                    ChatUI.sendError(wrapped, "No URL configured for vote site &e" + ColorUtil.stripColor(siteName) + "&f.");
                    return;
                }

                ChatUI.sendHeader(wrapped, "VOTIFY", "VOTE LINK");
                if (FloodgateHook.isBedrockPlayer(player.getUniqueId())) {
                    ChatUI.sendItem(wrapped, ColorUtil.stripColor(siteName), "&b" + url);
                } else {
                    ChatLinkDispatcher.sendClickableUrl(
                            player,
                            ColorUtil.colorize("  " + ChatUI.CHEVRON_HEX + "» &7Site: &f" + siteName + " "),
                            ColorUtil.colorize("&#2ed573&l[Click Me]"),
                            ColorUtil.colorize("&#ffa502» &bClick to open:\n&f" + url),
                            url,
                            ColorUtil.stripColor(siteName)
                    );
                }
                ChatUI.sendFooter(wrapped);
            } else if (gui.getType() == PlayerGui.GuiType.STATS || gui.getType() == PlayerGui.GuiType.LEADERBOARD) {
                int arrowSlot = (gui.getType() == PlayerGui.GuiType.LEADERBOARD) ? 49 : 22;
                if (rawSlot == arrowSlot && clickedItem.getType() == Material.ARROW) {
                    handleNavigationArrow(player, gui);
                }
            } else if (gui.getType() == PlayerGui.GuiType.CLAIM) {
                if (clickedItem.getType() == Material.EMERALD) {
                    boolean success = plugin.getCore().getVoteDataService().claimReward(player.getUniqueId());
                    player.closeInventory();
                    if (success) {
                        player.sendMessage(ChatUI.formatSuccess("Reward claimed successfully!"));
                    } else {
                        player.sendMessage(ChatUI.formatError("Failed to claim reward! Your inventory might be full. Please clear some space and try again."));
                    }
                }
            }
        }
    }

    private void handleNavigationArrow(Player player, PlayerGui gui) {
        if (gui.isOpenedFromMain()) {
            new PlayerGui(plugin, player, PlayerGui.GuiType.MAIN).open();
        } else {
            player.closeInventory();
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent e) {
        InventoryHolder holder = e.getInventory().getHolder();
        if (holder instanceof PlayerGui || holder instanceof RewardEditor
                || holder instanceof ServiceRewardEditor || holder instanceof RewardTypeSelectGui) {
            e.setCancelled(true);
        }
    }
}
