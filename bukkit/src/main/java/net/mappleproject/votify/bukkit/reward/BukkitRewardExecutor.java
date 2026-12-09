package net.mappleproject.votify.bukkit.reward;

import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.platform.PlatformScheduler;
import net.mappleproject.votify.util.ChatUI;
import net.mappleproject.votify.util.ColorUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Executes reward strings on Bukkit/Paper/Folia/Spigot/CraftBukkit using Registry-based
 * enchantments (1.21.6+) and GlobalRegionScheduler for console commands.
 */
public class BukkitRewardExecutor {

    private final VotifyCore core;
    private final PlatformScheduler scheduler;
    private final Logger logger;

    public BukkitRewardExecutor(VotifyCore core, PlatformScheduler scheduler, Logger logger) {
        this.core = core;
        this.scheduler = scheduler;
        this.logger = logger;
    }

    public void executeForPlayer(Player player, String rewardString) {
        if (player == null || rewardString == null || rewardString.isBlank()) {
            return;
        }
        String[] parts = rewardString.split(":", 2);
        String type = parts[0].trim();
        String value = parts.length > 1 ? parts[1].trim() : "";

        switch (type.toLowerCase()) {
            case "command" -> scheduler.runGlobal(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), value));
            case "message" -> {
                String prefix = core.getConfig().getString("messages.prefix", ChatUI.BRAND_PREFIX);
                player.sendMessage(ColorUtil.colorize(value.replace("%prefix%", prefix)));
            }
            case "item" -> giveItem(player, value);
            default -> logger.warning("Unknown reward type: " + type);
        }
    }

    private void giveItem(Player player, String itemString) {
        String[] parts = itemString.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) return;

        Material material = Material.matchMaterial(parts[0].toUpperCase());
        if (material == null) {
            logger.warning("Invalid material for item reward: " + parts[0]);
            return;
        }

        int amount = 1;
        int startIndex = 1;
        if (parts.length > 1) {
            try {
                amount = Integer.parseInt(parts[1]);
                startIndex = 2;
            } catch (NumberFormatException ignored) {
            }
        }

        ItemStack item = new ItemStack(material, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            for (int i = startIndex; i < parts.length; i++) {
                String arg = parts[i];
                String lowerArg = arg.toLowerCase();
                if (lowerArg.startsWith("name:")) {
                    meta.setDisplayName(ColorUtil.colorize(arg.substring(5).replace("_", " ")));
                } else if (lowerArg.startsWith("lore:")) {
                    String[] loreLines = arg.substring(5).split("\\|");
                    List<String> lore = new ArrayList<>();
                    for (String line : loreLines) {
                        lore.add(ColorUtil.colorize(line.replace("_", " ")));
                    }
                    meta.setLore(lore);
                } else if (lowerArg.startsWith("enchant:")) {
                    String[] enchantParts = arg.substring(8).split(":");
                    if (enchantParts.length > 0) {
                        String enchantName = enchantParts[0];
                        int level = 1;
                        if (enchantParts.length > 1) {
                            try {
                                level = Integer.parseInt(enchantParts[1]);
                            } catch (NumberFormatException ignored) {
                            }
                        }
                        Enchantment enchantment = resolveEnchantment(enchantName);
                        if (enchantment != null) {
                            meta.addEnchant(enchantment, level, true);
                        } else {
                            logger.warning("Unknown enchantment: " + enchantName);
                        }
                    }
                } else if (lowerArg.startsWith("custommodeldata:")) {
                    try {
                        meta.setCustomModelData(Integer.parseInt(arg.substring(16)));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            item.setItemMeta(meta);
        }

        player.getInventory().addItem(item).forEach((index, remainingItem) -> {
            player.getWorld().dropItem(player.getLocation(), remainingItem);
            player.sendMessage(ChatUI.formatWarning("Your inventory was full, so some items were dropped on the ground."));
        });
    }

    @SuppressWarnings("deprecation")
    private static Enchantment resolveEnchantment(String rawName) {
        if (rawName == null || rawName.isBlank()) return null;
        try {
            NamespacedKey key = NamespacedKey.minecraft(rawName.trim().toLowerCase());
            Enchantment reg = Registry.ENCHANTMENT.get(key);
            if (reg != null) {
                return reg;
            }
        } catch (Throwable ignored) {
        }
        return Enchantment.getByName(rawName.trim().toUpperCase());
    }
}
