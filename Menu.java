package com.soulssmp;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** A read-only inventory screen. MenuListener cancels every item movement while one is open. */
final class Menu implements InventoryHolder {
    private final Inventory inventory;
    final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
    Consumer<ItemStack> ownInventoryClick;     // receives a copy, the real item never moves

    Menu(int size, String title) {
        inventory = Bukkit.createInventory(this, size, Text.of(title));
    }

    void set(int slot, ItemStack item, Consumer<ClickType> action) {
        inventory.setItem(slot, item);
        if (action != null) actions.put(slot, action);
    }

    void set(int slot, ItemStack item) { set(slot, item, null); }

    void open(Player p) {
        ItemStack pane = SoulItemManager.icon(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < inventory.getSize(); i++) {
            ItemStack item = inventory.getItem(i);
            // Every displayed item is tagged, so a copy that ever escapes is deleted again.
            inventory.setItem(i, SoulItemManager.tagGui(item == null ? pane : item));
        }
        p.openInventory(inventory);
    }

    @Override
    public Inventory getInventory() { return inventory; }
}
