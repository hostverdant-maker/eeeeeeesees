package com.soulssmp;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Ingredients are copies: real items never leave the admin's inventory, so nothing can duplicate. */
final class RecipeEditorGUI {
    private static final int[] GRID = {11, 12, 13, 20, 21, 22, 29, 30, 31};
    private final SoulsPlugin plugin;
    private final SoulRecipesGUI main;

    RecipeEditorGUI(SoulsPlugin plugin, SoulRecipesGUI main) {
        this.plugin = plugin;
        this.main = main;
    }

    void open(Player p, RecipeManager.Entry entry, int selected) {
        if (!SoulsPlugin.isAdmin(p)) { p.closeInventory(); return; }
        Menu menu = new Menu(54, "&8Recipe Editor");
        for (int i = 0; i < 9; i++) {
            final int index = i;
            ItemStack item = entry.grid[i];
            if (item == null) {
                menu.set(GRID[i], SoulItemManager.icon(
                        selected == i ? Material.LIME_STAINED_GLASS_PANE : Material.LIGHT_GRAY_STAINED_GLASS_PANE,
                        selected == i ? "&aSelected slot" : "&7Empty slot",
                        "&7Click to select, then click an item", "&7in your inventory"), c -> open(p, entry, index));
            } else {
                menu.set(GRID[i], item.clone(), c -> {
                    if (c.isRightClick()) { open(p, entry, index); return; }   // right-click: replace
                    entry.grid[index] = null;                                  // left-click: remove
                    open(p, entry, index);
                });
            }
        }
        menu.ownInventoryClick = clicked -> {
            if (plugin.items.isSoul(clicked)) return;
            put(entry, selected, clicked.asOne());
            open(p, entry, -1);
        };
        menu.set(15, SoulItemManager.icon(Material.GHAST_TEAR, "&bUse Soul Shard as ingredient"), c -> {
            put(entry, selected, plugin.items.shard(1));
            open(p, entry, -1);
        });
        ItemStack preview = plugin.items.shard(entry.amount);
        menu.set(24, preview);
        menu.set(23, SoulItemManager.icon(Material.ARROW, "&7Result preview"));
        menu.set(33, SoulItemManager.icon(Material.RED_DYE, "&cOutput -1"), c -> {
            entry.amount = Math.max(1, entry.amount - 1);
            open(p, entry, selected);
        });
        menu.set(34, SoulItemManager.icon(Material.LIME_DYE, "&aOutput +1"), c -> {
            entry.amount = Math.min(64, entry.amount + 1);
            open(p, entry, selected);
        });
        menu.set(38, SoulItemManager.icon(Material.CRAFTING_TABLE, "&fType: &e" + (entry.shaped ? "Shaped" : "Shapeless")), c -> {
            entry.shaped = !entry.shaped;
            open(p, entry, selected);
        });
        menu.set(40, SoulItemManager.icon(entry.enabled ? Material.LIME_CONCRETE : Material.RED_CONCRETE,
                entry.enabled ? "&aEnabled" : "&cDisabled"), c -> {
            entry.enabled = !entry.enabled;
            open(p, entry, selected);
        });
        menu.set(48, SoulItemManager.icon(Material.EMERALD_BLOCK, "&aSave"), c -> {
            String error = plugin.recipes.save(entry);
            if (error != null) { p.sendMessage(Text.of("&c" + error)); return; }
            p.sendMessage(Text.of("&aRecipe saved."));
            main.openMain(p, entry.id);
        });
        menu.set(50, SoulItemManager.icon(Material.BARRIER, "&cCancel"), c -> main.openMain(p, null));
        menu.open(p);
    }

    private void put(RecipeManager.Entry entry, int selected, ItemStack item) {
        int slot = selected;
        for (int i = 0; slot < 0 && i < 9; i++) if (entry.grid[i] == null) slot = i;
        if (slot >= 0) entry.grid[slot] = item;
    }
}
