package com.soulssmp;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class SoulAdminGUI {
    private final SoulsPlugin plugin;

    SoulAdminGUI(SoulsPlugin plugin) { this.plugin = plugin; }

    private ItemStack head(Player target, String... lore) {
        ItemStack head = SoulItemManager.icon(Material.PLAYER_HEAD, "&f" + target.getName(), lore);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setOwningPlayer(target);
        head.setItemMeta(meta);
        return head;
    }

    void openPlayers(Player admin, int page) {
        if (!SoulsPlugin.isAdmin(admin)) { admin.closeInventory(); return; }
        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        Menu menu = new Menu(54, "&8Souls Admin");
        for (int i = 0; i < 45 && page * 45 + i < online.size(); i++) {
            Player target = online.get(page * 45 + i);
            PlayerData d = plugin.data.get(target.getUniqueId());
            menu.set(i, head(target, d.soul == null ? "&7Not awakened" : d.soul.display, "&7Shards: " + d.shards + "/5", "&7Stage: " + d.stage), c -> openPlayer(admin, target.getUniqueId()));
        }
        if (page > 0) menu.set(45, SoulItemManager.icon(Material.ARROW, "&fPrevious"), c -> openPlayers(admin, page - 1));
        if ((page + 1) * 45 < online.size()) menu.set(53, SoulItemManager.icon(Material.ARROW, "&fNext"), c -> openPlayers(admin, page + 1));
        menu.set(49, SoulItemManager.icon(Material.BARRIER, "&cClose"), c -> admin.closeInventory());
        menu.open(admin);
    }

    private void openPlayer(Player admin, UUID id) {
        Player target = Bukkit.getPlayer(id);
        if (!SoulsPlugin.isAdmin(admin) || target == null) { openPlayers(admin, 0); return; }
        PlayerData d = plugin.data.get(id);
        if (d.soul == null) {
            admin.sendMessage(Text.of("&7That player has not awakened yet. Use /soulstart."));
            openPlayers(admin, 0);
            return;
        }
        plugin.energy.init(d);
        Menu menu = new Menu(54, "&8Player: " + target.getName());
        long left = plugin.cooldowns.remainingMillis(d);
        String cooldown = left > 0 ? (left + 999) / 1000 + "s" : "Ready";
        double cut = Math.round(plugin.shards.cooldownReduction(d.shards) * 1000) / 10.0;
        menu.set(4, head(target, "&7Soul: " + d.soul.display, "&7Awakened: &f" + (d.awakened ? "Yes" : "No"),
                "&7Energy: &f" + d.energy + "/" + d.maxEnergy, "&7Shattered stage: &f" + d.stage,
                "&7Stored shards: &f" + d.shards + "/5", "&7" + d.soul.active + ": &f" + cooldown,
                "&7Bonus: &f+" + d.shards + "% strength, -" + cut + "% cooldown"), c -> openPlayer(admin, id));
        menu.set(11, SoulItemManager.icon(Material.RED_DYE, "&cEnergy -10"), c -> energy(admin, target, d.energy - 10));
        menu.set(13, SoulItemManager.icon(Material.EXPERIENCE_BOTTLE, "&eEnergy: " + d.energy + "/" + d.maxEnergy,
                "&7Shift-click to drain to 0"), c -> { if (c.isShiftClick()) energy(admin, target, 0); });
        menu.set(15, SoulItemManager.icon(Material.LIME_DYE, "&aEnergy +10"), c -> energy(admin, target, d.energy + 10));
        menu.set(19, SoulItemManager.icon(Material.ENDER_PEARL, "&dReroll Soul", "&7Current: " + d.soul.display,
                "&7Shift-click to confirm"), c -> { if (c.isShiftClick()) { reroll(target); openPlayer(admin, id); } });
        menu.set(21, plugin.items.soul(d.soul, d.stage));
        List<String> cds = new ArrayList<>();
        d.cooldowns.forEach((s, until) -> {
            long ms = until - System.currentTimeMillis();
            if (ms > 0) cds.add("&7" + s.active + ": &f" + (ms + 999) / 1000 + "s");
        });
        if (cds.isEmpty()) cds.add("&7No active cooldowns");
        menu.set(23, SoulItemManager.icon(Material.CLOCK, "&eCooldowns", cds.toArray(String[]::new)));
        menu.set(25, SoulItemManager.icon(Material.AMETHYST_CLUSTER, "&7Shattered stage: " + d.stage,
                "&7Deepest stage: " + d.depletions, "&7Shift-click to reset both"), c -> {
            if (!c.isShiftClick()) return;
            d.stage = 0;
            d.depletions = 0;
            d.energy = d.maxEnergy;
            apply(target, d);
            openPlayer(admin, id);
        });
        menu.set(29, SoulItemManager.icon(Material.LIME_DYE, "&aAdd a shard"), c -> shards(admin, target, d.shards + 1));
        menu.set(33, SoulItemManager.icon(Material.RED_DYE, "&cRemove a shard"), c -> shards(admin, target, d.shards - 1));
        int[] slots = {37, 38, 39, 41, 42, 43};
        for (int i = 0; i <= 5; i++) {
            final int amount = i;
            ItemStack icon = SoulItemManager.icon(Material.GHAST_TEAR, "&bSet shards to " + i);
            icon.setAmount(Math.max(1, i));
            menu.set(slots[i], icon, c -> shards(admin, target, amount));
        }
        menu.set(45, SoulItemManager.icon(Material.ARROW, "&fBack"), c -> openPlayers(admin, 0));
        menu.set(53, SoulItemManager.icon(Material.BARRIER, "&cClose"), c -> admin.closeInventory());
        menu.open(admin);
    }

    private void shards(Player admin, Player target, int amount) {
        if (target.isOnline() && SoulsPlugin.isAdmin(admin)) {
            plugin.shards.set(plugin.data.get(target.getUniqueId()), amount);
        }
        openPlayer(admin, target.getUniqueId());
    }

    private void energy(Player admin, Player target, int value) {
        if (target.isOnline() && SoulsPlugin.isAdmin(admin)) plugin.energy.set(target, value);
        openPlayer(admin, target.getUniqueId());
    }

    private void apply(Player target, PlayerData d) {
        plugin.data.save(d);
        plugin.items.sync(target);
        plugin.passives.refresh(target);
    }

    private void reroll(Player target) {
        if (!target.isOnline()) return;
        PlayerData d = plugin.data.get(target.getUniqueId());
        plugin.passives.clear(target);
        d.soul = Soul.random(d.soul);
        d.strikeArmed = false;
        d.wardUntil = 0;
        d.surgeLeft = 0;
        apply(target, d);
        target.sendMessage(Text.of("&7Your Soul was rerolled: " + d.soul.display));
    }
}
