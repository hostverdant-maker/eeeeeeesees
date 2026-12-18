package com.soulssmp;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import java.util.UUID;

final class SoulShardManager implements Listener {
    private static final double[] DEFAULT_REDUCTION = {0, 0.9, 1, 2, 5, 6};
    private final SoulsPlugin plugin;

    SoulShardManager(SoulsPlugin plugin) { this.plugin = plugin; }

    double cooldownReduction(int shards) {
        return plugin.getConfig().getDouble("shards.cooldown-reduction-percent." + shards, DEFAULT_REDUCTION[shards]) / 100.0;
    }

    /** Multiplier for active ability strength: 1.00 to 1.05. */
    double power(PlayerData d) {
        return 1.0 + d.shards * plugin.getConfig().getDouble("shards.bonus-percent-each", 1) / 100.0;
    }

    void set(PlayerData d, int amount) {
        d.shards = Math.max(0, Math.min(5, amount));
        plugin.data.save(d);
    }

    /** Right-click: repairs one shattered stage, otherwise stores the shard in the Soul. */
    @EventHandler(priority = EventPriority.HIGH)
    public void use(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = e.getItem();
        if (!plugin.items.isShard(item) || e.useItemInHand() == Event.Result.DENY) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!plugin.abilities.claimClick(p)) return;
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d.soul == null || !d.awakened) return;
        UUID id = plugin.items.shardId(item);
        if (id != null && !plugin.registry.activeShard(id)) {
            item.setAmount(0);
            p.sendMessage(Text.of("&cThis Soul Shard is not valid."));
            return;
        }
        if (d.stage == 0) {
            p.sendActionBar(Text.of("&bShards strengthen your Soul while you carry them &7(" + d.shards + "/5)"));
            return;
        }
        // Shards are never consumed. One right-click restores exactly one stage; the short delay stops
        // click spam or double events from restoring several stages from a single interaction.
        long now = System.currentTimeMillis();
        if (lastRestore.getOrDefault(p.getUniqueId(), 0L) + 3000 > now) {
            p.sendActionBar(Text.of("&7Your Soul is still recovering."));
            return;
        }
        lastRestore.put(p.getUniqueId(), now);
        plugin.energy.restoreStage(p);
    }

    private final java.util.Map<UUID, Long> lastRestore = new java.util.HashMap<>();

    void forget(UUID id) { lastRestore.remove(id); }

    @EventHandler
    public void death(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        // With Keep Inventory on, no shard may hit the ground (see ItemGuard for the shards already carried).
        if (e.getKeepInventory() && !plugin.getConfig().getBoolean("shards.drop-on-keep-inventory", false)) return;
        if (killedByPlayer(victim)) {
            Player killer = victim.getKiller();
            ItemStack shard = plugin.items.issueShard(killer != null ? killer.getUniqueId() : victim.getUniqueId());
            victim.getWorld().dropItemNaturally(victim.getLocation(), shard);
        }
    }

    boolean killedByPlayer(Player victim) {
        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) return false;
        if (plugin.getConfig().getBoolean("shards.count-assisted-deaths", true)) return true;
        var source = victim.getLastDamageCause();
        return source != null && killer.equals(source.getDamageSource().getCausingEntity());
    }

    @EventHandler(ignoreCancelled = true)
    public void noBrewing(BrewEvent e) {
        if (plugin.items.isShard(e.getContents().getIngredient())) e.setCancelled(true);
    }
}
