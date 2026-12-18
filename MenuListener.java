package com.soulssmp;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Menus are strictly read-only. While one is open, EVERY click, drag, hotkey, swap and drop is
 * cancelled, in the menu and in the player's own inventory, and any menu item that still ends up
 * on a player is deleted when the menu closes.
 */
final class MenuListener implements Listener {
    private final SoulsPlugin plugin;

    MenuListener(SoulsPlugin plugin) { this.plugin = plugin; }

    private static boolean inMenu(Player p) {
        return p.getOpenInventory().getTopInventory().getHolder() instanceof Menu;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void click(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);     // shift-click, number keys, offhand swap, drop, double-click collect, creative pick
        if (e.getResult() != org.bukkit.event.Event.Result.DENY) e.setResult(org.bukkit.event.Event.Result.DENY);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClick() == ClickType.DOUBLE_CLICK) return;
        int slot = e.getRawSlot();
        ClickType type = e.getClick();
        ItemStack current = e.getCurrentItem() == null ? null : e.getCurrentItem().clone();
        // Screens change on the next tick; Bukkit forbids reopening inside the click event.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.getOpenInventory().getTopInventory().getHolder() != menu) return;
            if (slot >= 0 && slot < menu.getInventory().getSize()) {
                var action = menu.actions.get(slot);
                if (action != null) action.accept(type);
            } else if (menu.ownInventoryClick != null && current != null && !current.getType().isAir()
                    && !SoulItemManager.isGuiItem(current)) {
                menu.ownInventoryClick.accept(current);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void drag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) {
            e.setCancelled(true);
            e.setResult(org.bukkit.event.Event.Result.DENY);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void drop(PlayerDropItemEvent e) {
        if (inMenu(e.getPlayer()) || SoulItemManager.isGuiItem(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void swap(PlayerSwapHandItemsEvent e) {
        if (inMenu(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void hopper(InventoryMoveItemEvent e) {
        if (e.getSource().getHolder() instanceof Menu || e.getDestination().getHolder() instanceof Menu
                || SoulItemManager.isGuiItem(e.getItem())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void close(InventoryCloseEvent e) {
        if (!(e.getPlayer() instanceof Player p) || !(e.getInventory().getHolder() instanceof Menu)) return;
        plugin.guard.purgeGuiItems(p);
        Bukkit.getScheduler().runTask(plugin, () -> plugin.guard.purgeGuiItems(p));
    }
}
