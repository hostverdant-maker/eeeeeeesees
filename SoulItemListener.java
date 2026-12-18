package com.soulssmp;

import org.bukkit.Material;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

/** Right-click activation and soulbound protection. */
final class SoulItemListener implements Listener {
    private final SoulsPlugin plugin;

    SoulItemListener(SoulsPlugin plugin) { this.plugin = plugin; }

    @EventHandler(priority = EventPriority.HIGH)
    public void use(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        if (!plugin.items.isSoul(e.getItem()) || e.useItemInHand() == Event.Result.DENY) return;
        // Chests, doors and the like still open normally unless the player sneaks.
        if (e.getClickedBlock() != null && e.getClickedBlock().getType().isInteractable() && !p.isSneaking()) return;
        e.setCancelled(true);
        if (plugin.items.isOwnSoul(p, e.getItem()) && plugin.abilities.claimClick(p)) plugin.abilities.activate(p);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void drop(PlayerDropItemEvent e) {
        if (plugin.items.isSoul(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void death(PlayerDeathEvent e) {
        if (e.isCancelled()) return;
        Player p = e.getEntity();
        if (!e.getKeepInventory()) {
            for (int i = 0; i < p.getInventory().getSize(); i++) {
                if (plugin.items.isSoul(p.getInventory().getItem(i))) {
                    PlayerData d = plugin.data.get(p.getUniqueId());
                    d.soulSlot = i;      // returned to the same slot on respawn
                    plugin.data.save(d);
                    break;
                }
            }
        }
        e.getDrops().removeIf(plugin.items::isSoul);
    }

    @EventHandler
    public void itemSpawn(ItemSpawnEvent e) {
        if (plugin.items.isSoul(e.getEntity().getItemStack())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void click(InventoryClickEvent e) {
        ItemStack current = e.getCurrentItem(), cursor = e.getCursor();
        ItemStack other = e.getHotbarButton() >= 0 ? e.getWhoClicked().getInventory().getItem(e.getHotbarButton()) : null;
        if (e.getClick() == ClickType.SWAP_OFFHAND) other = e.getWhoClicked().getInventory().getItemInOffHand();
        if (!plugin.items.isSoul(current) && !plugin.items.isSoul(cursor) && !plugin.items.isSoul(other)) return;
        InventoryType top = e.getView().getTopInventory().getType();
        boolean external = top != InventoryType.CRAFTING && top != InventoryType.CREATIVE;
        if (external || isBundle(current) || isBundle(cursor) || e.getClickedInventory() == null) e.setCancelled(true);
    }

    private boolean isBundle(ItemStack item) {
        return item != null && item.getType().name().endsWith("BUNDLE");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void drag(InventoryDragEvent e) {
        if (!plugin.items.isSoul(e.getOldCursor()) || e.getView().getTopInventory().getType() == InventoryType.CRAFTING) return;
        int size = e.getView().getTopInventory().getSize();
        if (e.getRawSlots().stream().anyMatch(s -> s < size)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void entity(PlayerInteractEntityEvent e) {
        if ((e.getRightClicked() instanceof ItemFrame || e.getRightClicked() instanceof ArmorStand
                || e.getRightClicked().getType().name().equals("ALLAY"))
                && plugin.items.isSoul(e.getPlayer().getInventory().getItem(e.getHand()))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void armorStand(PlayerArmorStandManipulateEvent e) {
        if (plugin.items.isSoul(e.getPlayerItem())) e.setCancelled(true);
    }

    void openInfo(Player p) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d.soul == null || !d.awakened) {
            p.sendMessage(Text.of("&7Your Soul has not awakened yet."));
            return;
        }
        Soul s = d.soul;
        Menu menu = new Menu(45, "&8" + s.plain);
        menu.set(4, plugin.items.soul(s, d.stage));
        int[] slots = s.passives.size() == 4 ? new int[]{19, 21, 23, 25} : s.passives.size() == 3 ? new int[]{20, 22, 24} : new int[]{21, 23};
        for (int i = 0; i < s.passives.size(); i++) {
            String[] parts = s.passives.get(i).split(": ", 2);
            menu.set(slots[i], SoulItemManager.icon(Material.PAPER, s.colorCode + parts[0], "&8&lPassive", "&7" + parts[1]));
        }
        double cooldown = plugin.getConfig().getDouble("souls." + s.id() + ".cooldown", s.cooldown);
        menu.set(31, SoulItemManager.icon(Material.NETHER_STAR, s.colorCode + s.active, "&7" + s.activeText,
                "&f&lCooldown: &7" + (int) cooldown + "s", "&f&lControl: &7Right-click while holding"));
        menu.set(33, SoulItemManager.icon(Material.GHAST_TEAR, "&b&lSoul Shard Bonus", "&7+1% active strength per stored shard",
                "&7Cooldown cut: 0.9 / 1 / 2 / 5 / 6%", "&7Stored: " + d.shards + "/5"));
        menu.set(29, SoulItemManager.icon(Material.EXPERIENCE_BOTTLE, "&e&lEnergy", "&f" + d.energy + " / " + d.maxEnergy,
                "&7Shattered stage: " + d.stage));
        menu.set(44, SoulItemManager.icon(Material.BARRIER, "&c&lClose"), c -> p.closeInventory());
        menu.open(p);
    }
}
