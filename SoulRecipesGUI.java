package com.soulssmp;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

final class SoulRecipesGUI {
    private final SoulsPlugin plugin;
    private final RecipeEditorGUI editor;

    SoulRecipesGUI(SoulsPlugin plugin) {
        this.plugin = plugin;
        this.editor = new RecipeEditorGUI(plugin, this);
    }

    void openMain(Player p, String selected) {
        if (!SoulsPlugin.isAdmin(p)) { p.closeInventory(); return; }
        Menu menu = new Menu(54, "&8Soul Shard Recipes");
        menu.set(4, plugin.items.shard(1));
        int slot = 19;
        for (RecipeManager.Entry e : plugin.recipes.entries.values()) {
            if (slot > 34) break;
            if (slot == 26) slot = 28;
            boolean chosen = e.id.equals(selected);
            menu.set(slot++, SoulItemManager.icon(chosen ? Material.KNOWLEDGE_BOOK : Material.BOOK,
                    (chosen ? "&b» " : "&f") + "Recipe " + e.id,
                    e.enabled ? "&aEnabled" : "&cDisabled", "&7" + (e.shaped ? "Shaped" : "Shapeless") + ", makes " + e.amount,
                    "&8Click to select"), c -> openMain(p, e.id));
        }
        menu.set(45, SoulItemManager.icon(Material.ARROW, "&fBack", "&7Clear selection"), c -> openMain(p, null));
        menu.set(47, SoulItemManager.icon(Material.EMERALD, "&aCreate recipe"), c -> {
            if (plugin.recipes.entries.size() >= 14) { p.sendMessage(Text.of("&cRecipe limit is 14.")); return; }
            RecipeManager.Entry entry = new RecipeManager.Entry();
            entry.id = "r" + Long.toString(System.currentTimeMillis(), 36);
            editor.open(p, entry, -1);
        });
        RecipeManager.Entry current = selected == null ? null : plugin.recipes.entries.get(selected);
        if (current != null) {
            menu.set(48, SoulItemManager.icon(Material.WRITABLE_BOOK, "&eEdit recipe"), c -> editor.open(p, current.copy(), -1));
            menu.set(49, SoulItemManager.icon(current.enabled ? Material.LIME_DYE : Material.GRAY_DYE,
                    current.enabled ? "&aDisable recipe" : "&7Enable recipe"), c -> {
                plugin.recipes.toggle(current.id);
                openMain(p, current.id);
            });
            menu.set(50, SoulItemManager.icon(Material.LAVA_BUCKET, "&cDelete recipe", "&7Shift-click to confirm"), c -> {
                if (!c.isShiftClick()) return;
                plugin.recipes.delete(current.id);
                openMain(p, null);
            });
        }
        menu.set(53, SoulItemManager.icon(Material.BARRIER, "&cClose"), c -> p.closeInventory());
        menu.open(p);
    }
}
