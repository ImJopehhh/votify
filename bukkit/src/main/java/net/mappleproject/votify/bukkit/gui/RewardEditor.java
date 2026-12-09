package net.mappleproject.votify.bukkit.gui;

import net.mappleproject.votify.bukkit.VotifyBukkitPlugin;
import net.mappleproject.votify.util.ColorUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class RewardEditor implements InventoryHolder {

    private final VotifyBukkitPlugin plugin;
    private final Inventory inv;

    public RewardEditor(VotifyBukkitPlugin plugin) {
        this.plugin = plugin;
        this.inv = Bukkit.createInventory(this, 54, "Vote Reward Editor");
        initializeItems();
    }

    @Override
    public Inventory getInventory() {
        return inv;
    }

    public void initializeItems() {
        inv.clear();
        Set<String> services = plugin.getCore().getVoteRewardsConfig().getKeys("rewards");
        for (String service : services) {
            List<String> rewards = plugin.getCore().getVoteRewardsConfig().getStringList("rewards." + service);
            inv.addItem(createGuiItem(
                    Material.PAPER,
                    "&e" + service,
                    "&7Click to edit rewards.",
                    "&7Rewards: &b" + rewards.size()
            ));
        }

        ItemStack filler = createGuiItem(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 45; i < 53; i++) {
            inv.setItem(i, filler);
        }
        inv.setItem(49, createGuiItem(Material.COMPASS, "&b&lVotify Reward Editor",
                "&7Click any service paper above to configure its rewards.",
                "&7Click &aAdd New Service &7to add a new voting platform."));
        inv.setItem(53, createGuiItem(Material.EMERALD, "&aAdd New Service", "&7Click to add a new vote service."));
    }

    protected ItemStack createGuiItem(final Material material, final String name, final String... lore) {
        final ItemStack item = new ItemStack(material, 1);
        final ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ColorUtil.colorize(name));
            List<String> loreList = new ArrayList<>();
            for (String line : lore) {
                loreList.add(ColorUtil.colorize(line));
            }
            meta.setLore(loreList);
            item.setItemMeta(meta);
        }
        return item;
    }

    public void openInventory(Player p) {
        p.openInventory(inv);
    }
}
