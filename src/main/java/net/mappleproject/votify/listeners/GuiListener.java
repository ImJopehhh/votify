package net.mappleproject.votify.listeners;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import net.mappleproject.votify.Votify;
import net.mappleproject.votify.gui.PlayerGui;
import net.mappleproject.votify.gui.RewardEditor;
import net.mappleproject.votify.gui.RewardTypeSelectGui;
import net.mappleproject.votify.gui.ServiceRewardEditor;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.util.ColorUtil;

import java.util.ArrayList;
import java.util.List;

public class GuiListener implements Listener {

    private final Votify plugin = Votify.getInstance();

    @EventHandler
    public void onInventoryClick(InventoryClickEvent e) {
        InventoryHolder holder = e.getInventory().getHolder();
        if (!(e.getWhoClicked() instanceof Player)) return;
        Player player = (Player) e.getWhoClicked();

        // 1. RewardEditor Click Handling
        if (holder instanceof RewardEditor) {
            e.setCancelled(true);
            ItemStack clickedItem = e.getCurrentItem();
            if (clickedItem == null || clickedItem.getType() == Material.AIR) return;

            int slot = e.getRawSlot();
            if (slot == 53 || clickedItem.getType() == Material.EMERALD) {
                plugin.getChatPromptManager().startPrompt(player, "&a&lEnter New Vote Service Name &7(e.g. PlanetMinecraft):", (p, input) -> {
                    String serviceName = input.trim().replace(" ", "_");
                    if (serviceName.isEmpty() || serviceName.contains(".")) {
                        ChatUI.sendError(p, "Invalid service name! Cannot contain dots or be empty.");
                        return;
                    }
                    if (plugin.getVoteRewardsConfig().contains("rewards." + serviceName)) {
                        ChatUI.sendError(p, "A service with that name already exists!");
                        new RewardEditor(plugin).openInventory(p);
                        return;
                    }
                    plugin.getVoteRewardsConfig().set("rewards." + serviceName, new ArrayList<String>());
                    plugin.saveVoteRewardsConfig();
                    ChatUI.sendSuccess(p, "Service &e'" + serviceName + "' &fcreated! Opening editor...");
                    new ServiceRewardEditor(plugin, serviceName).openInventory(p);
                });
                return;
            }

            if (clickedItem.getType() == Material.PAPER && clickedItem.hasItemMeta() && clickedItem.getItemMeta().hasDisplayName()) {
                String serviceName = ChatColor.stripColor(clickedItem.getItemMeta().getDisplayName());
                new ServiceRewardEditor(plugin, serviceName).openInventory(player);
            }
            return;
        }

        // 2. ServiceRewardEditor Click Handling
        if (holder instanceof ServiceRewardEditor) {
            e.setCancelled(true);
            ServiceRewardEditor editor = (ServiceRewardEditor) holder;
            String serviceName = editor.getServiceName();
            ItemStack clickedItem = e.getCurrentItem();
            if (clickedItem == null || clickedItem.getType() == Material.AIR) return;

            int slot = e.getRawSlot();

            // Go Back
            if (slot == 45 || (clickedItem.getType() == Material.ARROW && clickedItem.getItemMeta() != null && clickedItem.getItemMeta().getDisplayName().contains("Go Back"))) {
                new RewardEditor(plugin).openInventory(player);
                return;
            }

            // Delete Service
            if (slot == 49 || (clickedItem.getType() == Material.BARRIER && clickedItem.getItemMeta() != null && clickedItem.getItemMeta().getDisplayName().contains("Delete Service"))) {
                if (e.isRightClick()) {
                    if (serviceName.equalsIgnoreCase("default")) {
                        ChatUI.sendError(player, "The 'default' service cannot be deleted!");
                        return;
                    }
                    plugin.getVoteRewardsConfig().set("rewards." + serviceName, null);
                    plugin.saveVoteRewardsConfig();
                    ChatUI.sendSuccess(player, "Service &e'" + serviceName + "' &fhas been successfully deleted.");
                    new RewardEditor(plugin).openInventory(player);
                } else {
                    ChatUI.sendWarning(player, "Please &cRight-Click &fon the barrier to confirm deleting service: &e" + serviceName);
                }
                return;
            }

            // Add New Reward
            if (slot == 53 || (clickedItem.getType() == Material.EMERALD && clickedItem.getItemMeta() != null && clickedItem.getItemMeta().getDisplayName().contains("Add New Reward"))) {
                new RewardTypeSelectGui(plugin, player, serviceName).open();
                return;
            }

            // Reward Item Slot (0-44)
            if (slot >= 0 && slot < 45) {
                if (e.isRightClick()) {
                    List<String> rewards = plugin.getVoteRewardsConfig().getStringList("rewards." + serviceName);
                    if (slot < rewards.size()) {
                        String removed = rewards.remove(slot);
                        plugin.getVoteRewardsConfig().set("rewards." + serviceName, rewards);
                        plugin.saveVoteRewardsConfig();
                        player.sendMessage(ChatUI.formatSuccess("Deleted reward #" + (slot + 1) + " (&7" + removed + "&f)"));
                        new ServiceRewardEditor(plugin, serviceName).openInventory(player);
                    }
                }
            }
            return;
        }

        // 3. RewardTypeSelectGui Click Handling
        if (holder instanceof RewardTypeSelectGui) {
            e.setCancelled(true);
            RewardTypeSelectGui selectGui = (RewardTypeSelectGui) holder;
            String serviceName = selectGui.getServiceName();
            int slot = e.getRawSlot();

            // Back
            if (slot == 22) {
                new ServiceRewardEditor(plugin, serviceName).openInventory(player);
                return;
            }

            // Command Reward
            if (slot == 11) {
                plugin.getChatPromptManager().startPrompt(player, "&e&lEnter Console Command &7(use %player% placeholder):", (p, input) -> {
                    String cmd = input.startsWith("/") ? input.substring(1) : input;
                    List<String> list = plugin.getVoteRewardsConfig().getStringList("rewards." + serviceName);
                    list.add("command: " + cmd);
                    plugin.getVoteRewardsConfig().set("rewards." + serviceName, list);
                    plugin.saveVoteRewardsConfig();
                    ChatUI.sendSuccess(p, "Added command reward: &e" + cmd);
                    new ServiceRewardEditor(plugin, serviceName).openInventory(p);
                });
                return;
            }

            // Message Reward
            if (slot == 13) {
                plugin.getChatPromptManager().startPrompt(player, "&a&lEnter Message Reward &7(color codes like &a supported):", (p, input) -> {
                    List<String> list = plugin.getVoteRewardsConfig().getStringList("rewards." + serviceName);
                    list.add("message: " + input);
                    plugin.getVoteRewardsConfig().set("rewards." + serviceName, list);
                    plugin.saveVoteRewardsConfig();
                    ChatUI.sendSuccess(p, "Added message reward: &e" + input);
                    new ServiceRewardEditor(plugin, serviceName).openInventory(p);
                });
                return;
            }

            // Item Reward
            if (slot == 15) {
                if (e.isLeftClick()) {
                    ItemStack hand = player.getInventory().getItemInMainHand();
                    if (hand == null || hand.getType() == Material.AIR) {
                        ChatUI.sendError(player, "You are not holding any item in your main hand!");
                        return;
                    }
                    String itemString = RewardTypeSelectGui.serializeItem(hand);
                    List<String> list = plugin.getVoteRewardsConfig().getStringList("rewards." + serviceName);
                    list.add(itemString);
                    plugin.getVoteRewardsConfig().set("rewards." + serviceName, list);
                    plugin.saveVoteRewardsConfig();
                    ChatUI.sendSuccess(player, "Added item reward: &e" + itemString);
                    new ServiceRewardEditor(plugin, serviceName).openInventory(player);
                } else if (e.isRightClick()) {
                    plugin.getChatPromptManager().startPrompt(player, "&6&lEnter Item Reward String &7(e.g. DIAMOND 5 name:&bLucky_Diamond):", (p, input) -> {
                        String itemString = input.toLowerCase().startsWith("item:") ? input : "item: " + input;
                        List<String> list = plugin.getVoteRewardsConfig().getStringList("rewards." + serviceName);
                        list.add(itemString);
                        plugin.getVoteRewardsConfig().set("rewards." + serviceName, list);
                        plugin.saveVoteRewardsConfig();
                        ChatUI.sendSuccess(p, "Added item reward: &e" + itemString);
                        new ServiceRewardEditor(plugin, serviceName).openInventory(p);
                    });
                }
                return;
            }
            return;
        }

        // 4. PlayerGui Click Handling
        ItemStack clickedItem = e.getCurrentItem();
        if (clickedItem == null || clickedItem.getType() == Material.AIR) return;

        if (holder instanceof PlayerGui) {
            e.setCancelled(true);
            PlayerGui gui = (PlayerGui) holder;

            if (gui.getType() == PlayerGui.GuiType.MAIN) {
                if (clickedItem.getType() == Material.BEACON) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.SITES).open();
                } else if (clickedItem.getType() == Material.PLAYER_HEAD && clickedItem.getItemMeta() != null && clickedItem.getItemMeta().getDisplayName().contains("Your Stats")) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.STATS).open();
                } else if (clickedItem.getType() == Material.GOLD_INGOT) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.LEADERBOARD).open();
                }
            } else if (gui.getType() == PlayerGui.GuiType.SITES) {
                if (clickedItem.getType() == Material.ARROW && clickedItem.getItemMeta() != null && clickedItem.getItemMeta().getDisplayName().contains("Back")) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.MAIN).open();
                    return;
                }

                ConfigurationSection sitesSec = plugin.getConfig().getConfigurationSection("vote-sites");
                if (sitesSec != null && clickedItem.hasItemMeta() && clickedItem.getItemMeta().hasDisplayName()) {
                    String itemName = clickedItem.getItemMeta().getDisplayName();
                    for (String key : sitesSec.getKeys(false)) {
                        String siteName = net.mappleproject.votify.util.ColorUtil.colorize(sitesSec.getString(key + ".name", key));
                        if (itemName.equals(siteName)) {
                            String url = sitesSec.getString(key + ".url", "");
                            player.closeInventory();
                            player.playSound(player.getLocation(), org.bukkit.Sound.UI_BUTTON_CLICK, 1.0f, 1.0f);

                            ChatUI.sendHeader(player, "VOTIFY", "VOTE LINK");
                            net.md_5.bungee.api.chat.TextComponent msg = new net.md_5.bungee.api.chat.TextComponent(
                                    net.md_5.bungee.api.chat.TextComponent.fromLegacyText(
                                            ColorUtil.colorize("  " + ChatUI.CHEVRON_HEX + "» &7Site: &f" + siteName + " ")));
                            net.md_5.bungee.api.chat.TextComponent linkBtn = new net.md_5.bungee.api.chat.TextComponent(
                                    net.md_5.bungee.api.chat.TextComponent.fromLegacyText(
                                            ColorUtil.colorize("&#2ed573&l[CLICK TO OPEN LINK]")));
                            linkBtn.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(
                                    net.md_5.bungee.api.chat.ClickEvent.Action.OPEN_URL, url));
                            linkBtn.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(
                                    net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT,
                                    new net.md_5.bungee.api.chat.ComponentBuilder(ColorUtil.colorize("&#ffa502» &bClick to open:\n&f" + url)).create()));
                            msg.addExtra(linkBtn);
                            player.spigot().sendMessage(msg);
                            ChatUI.sendFooter(player);
                            return;
                        }
                    }
                }
            } else if (gui.getType() == PlayerGui.GuiType.STATS || gui.getType() == PlayerGui.GuiType.LEADERBOARD) {
                if (clickedItem.getType() == Material.ARROW && clickedItem.getItemMeta() != null && clickedItem.getItemMeta().getDisplayName().contains("Back")) {
                    new PlayerGui(plugin, player, PlayerGui.GuiType.MAIN).open();
                }
            } else if (gui.getType() == PlayerGui.GuiType.CLAIM) {
                if (clickedItem.getType() == Material.EMERALD) {
                    boolean success = plugin.getVoteDataHandler().claimReward(player.getUniqueId());
                    if (success) {
                        player.closeInventory();
                        ChatUI.sendSuccess(player, "Reward claimed successfully!");
                    } else {
                        player.closeInventory();
                        ChatUI.sendError(player, "Failed to claim reward! Your inventory might be full. Please clear some space and try again.");
                    }
                }
            }
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent e) {
        InventoryHolder holder = e.getInventory().getHolder();
        if (holder instanceof PlayerGui || holder instanceof RewardEditor || holder instanceof ServiceRewardEditor || holder instanceof RewardTypeSelectGui) {
            e.setCancelled(true);
        }
    }
}
