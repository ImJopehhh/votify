package net.mappleproject.votify.bukkit.gui;

import net.mappleproject.votify.bukkit.VotifyBukkitPlugin;
import net.mappleproject.votify.util.ColorUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class PlayerGui implements InventoryHolder {

    private final VotifyBukkitPlugin plugin;
    private final Inventory inv;
    private final Player viewer;
    private final GuiType type;
    private final boolean openedFromMain;
    private final Map<Integer, String> siteSlotMap = new HashMap<>();

    public enum GuiType {
        MAIN, STATS, LEADERBOARD, CLAIM, SITES
    }

    public PlayerGui(VotifyBukkitPlugin plugin, Player viewer, GuiType type) {
        this(plugin, viewer, type, false);
    }

    public PlayerGui(VotifyBukkitPlugin plugin, Player viewer, GuiType type, boolean openedFromMain) {
        this.plugin = plugin;
        this.viewer = viewer;
        this.type = type;
        this.openedFromMain = openedFromMain;
        int size = (type == GuiType.LEADERBOARD) ? 54 : 27;
        this.inv = Bukkit.createInventory(this, size, getTitle(type));
        initializeItems();
    }

    private String getTitle(GuiType type) {
        return switch (type) {
            case SITES -> ColorUtil.colorize("&2&lVote Sites");
            case STATS -> ColorUtil.colorize("&3&lYour Statistics");
            case LEADERBOARD -> ColorUtil.colorize("&6&lTop Voters (Monthly)");
            case CLAIM -> ColorUtil.colorize("&a&lClaim Reward");
            default -> ColorUtil.colorize("&9&lVotify Menu");
        };
    }

    @Override
    public Inventory getInventory() {
        return inv;
    }

    public void initializeItems() {
        inv.clear();
        siteSlotMap.clear();

        ItemStack filler = createGuiItem(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < inv.getSize(); i++) {
            inv.setItem(i, filler);
        }

        if (type == GuiType.MAIN) {
            inv.setItem(11, createGuiItem(Material.BEACON, "&a&lVote Sites",
                    "&7Click to view voting links",
                    "&7and open in browser."));
            inv.setItem(13, createHeadItem(viewer, "&b&lYour Stats",
                    "&7Click to view your",
                    "&7voting statistics."));
            inv.setItem(15, createGuiItem(Material.GOLD_INGOT, "&6&lLeaderboard",
                    "&7Click to view the",
                    "&7monthly top voters."));
        } else if (type == GuiType.SITES) {
            Set<String> keys = plugin.getCore().getConfig().getKeys("vote-sites");
            int[] slots = {11, 13, 15, 10, 12, 14, 16};
            int idx = 0;
            for (String key : keys) {
                if (idx >= slots.length) break;
                int slot = slots[idx++];
                String name = plugin.getCore().getConfig().getString("vote-sites." + key + ".name", key);
                String matName = plugin.getCore().getConfig().getString("vote-sites." + key + ".material", "PAPER");
                Material mat = Material.matchMaterial(matName.toUpperCase());
                if (mat == null) mat = Material.PAPER;
                List<String> lore = plugin.getCore().getConfig().getStringList("vote-sites." + key + ".description");
                if (lore.isEmpty()) {
                    lore = new ArrayList<>();
                    lore.add("&7Click to open vote link!");
                }
                inv.setItem(slot, createGuiItem(mat, name, lore.toArray(new String[0])));
                siteSlotMap.put(slot, key);
            }
            inv.setItem(22, createNavigationArrow());
        } else if (type == GuiType.STATS) {
            int total = plugin.getCore().getVoteDataService().getPlayerStat(viewer.getUniqueId(), "total");
            int monthly = plugin.getCore().getVoteDataService().getPlayerStat(viewer.getUniqueId(), "monthly");
            int wins = plugin.getCore().getVoteDataService().getPlayerStat(viewer.getUniqueId(), "wins");

            List<Map.Entry<UUID, Integer>> topVoters = plugin.getCore().getVoteDataService().getTopVoters();
            int rank = -1;
            for (int i = 0; i < topVoters.size(); i++) {
                if (topVoters.get(i).getKey().equals(viewer.getUniqueId())) {
                    rank = i + 1;
                    break;
                }
            }
            String rankStr = (rank != -1) ? "#" + rank : "Unranked";

            inv.setItem(13, createHeadItem(viewer, "&b&l" + viewer.getName(),
                    "&7Total Votes: &f" + total,
                    "&7Monthly Votes: &f" + monthly,
                    "&7Current Rank: &e" + rankStr,
                    "&7Monthly Wins: &6" + wins));
            inv.setItem(22, createNavigationArrow());
        } else if (type == GuiType.LEADERBOARD) {
            List<Map.Entry<UUID, Integer>> topVoters = plugin.getCore().getVoteDataService().getTopVoters();
            // Podium layout: #1 at 13, #2 at 21, #3 at 23, #4-#10 at 28..34
            int[] slots = {13, 21, 23, 28, 29, 30, 31, 32, 33, 34};

            for (int i = 0; i < Math.min(topVoters.size(), slots.length); i++) {
                Map.Entry<UUID, Integer> entry = topVoters.get(i);
                OfflinePlayer p = Bukkit.getOfflinePlayer(entry.getKey());
                String name = p.getName() != null ? p.getName() : "Unknown";
                int rank = i + 1;
                String rankColor = (rank == 1) ? "&6&l" : ((rank == 2) ? "&f&l" : ((rank == 3) ? "&c&l" : "&e&l"));

                inv.setItem(slots[i], createHeadItem(p, rankColor + "#" + rank + " " + name,
                        "&7Monthly Votes: &f" + entry.getValue(),
                        "&7Rank: " + rankColor + "#" + rank));
            }
            for (int i = topVoters.size(); i < slots.length; i++) {
                int rank = i + 1;
                inv.setItem(slots[i], createGuiItem(Material.GRAY_DYE, "&8#" + rank + " Empty", "&7No votes recorded yet."));
            }
            inv.setItem(49, createNavigationArrow());
        } else if (type == GuiType.CLAIM) {
            int rank = plugin.getCore().getVoteDataService().getUnclaimedRewardRank(viewer.getUniqueId());
            if (rank != -1) {
                inv.setItem(13, createGuiItem(Material.EMERALD, "&a&lClaim Reward",
                        "&7You were the &e#" + rank + " Top Voter",
                        "&7last month!",
                        "",
                        "&eClick to claim your reward!"));
            } else {
                inv.setItem(13, createGuiItem(Material.BARRIER, "&c&lNo Rewards",
                        "&7You do not have any",
                        "&7unclaimed rewards."));
            }
        }
    }

    private ItemStack createNavigationArrow() {
        if (openedFromMain) {
            return createGuiItem(Material.ARROW, "&cBack", "&7Return to main menu");
        }
        return createGuiItem(Material.ARROW, "&cClose", "&7Close this menu");
    }

    private ItemStack createGuiItem(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material, 1);
        ItemMeta meta = item.getItemMeta();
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

    private ItemStack createHeadItem(OfflinePlayer player, String name, String... lore) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD, 1);
        SkullMeta meta = (SkullMeta) item.getItemMeta();
        if (meta != null) {
            meta.setOwningPlayer(player);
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

    public void open() {
        viewer.openInventory(inv);
    }

    public GuiType getType() {
        return type;
    }

    public boolean isOpenedFromMain() {
        return openedFromMain;
    }

    public String getSiteKeyForSlot(int slot) {
        return siteSlotMap.get(slot);
    }
}
