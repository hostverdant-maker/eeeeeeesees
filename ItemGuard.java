package com.soulssmp;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import java.util.*;

/**
 * Everything that keeps Soul Shards and Soul Energy items honest: unique ids, duplicate removal,
 * keep-inventory return, shattered-soul restrictions, /withdraw and redeeming energy.
 */
final class ItemGuard implements Listener {
    private final SoulsPlugin plugin;
    private final Map<UUID, Long> lastWithdraw = new HashMap<>();

    ItemGuard(SoulsPlugin plugin) { this.plugin = plugin; }

    private boolean shattered(Player p) { return plugin.data.get(p.getUniqueId()).stage > 0; }

    // ------------------------------------------------------------------ menu leftovers

    /** Deletes any menu-only item that ended up on the player. */
    void purgeGuiItems(Player p) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (SoulItemManager.isGuiItem(inv.getItem(i))) inv.setItem(i, null);
        }
        if (SoulItemManager.isGuiItem(p.getItemOnCursor())) p.setItemOnCursor(null);
    }

    // ------------------------------------------------------------------ periodic sweep

    /**
     * Gives every un-numbered shard its own id, deletes shards whose id is unknown or was already
     * used, and deletes second copies of one id. Runs about once a second per player.
     */
    void sweep(Player p) {
        if (p.isDead()) return;
        PlayerInventory inv = p.getInventory();
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType().isAir()) continue;
            if (SoulItemManager.isGuiItem(item)) { inv.setItem(i, null); continue; }
            if (plugin.items.isShard(item)) {
                UUID id = plugin.items.shardId(item);
                if (id == null) { register(p, inv, i, item); continue; }
                if (!plugin.registry.activeShard(id)) {
                    plugin.getLogger().warning("Removed an invalid Soul Shard from " + p.getName());
                    inv.setItem(i, null);
                } else if (!seen.add(id)) {
                    plugin.getLogger().warning("Removed a duplicated Soul Shard from " + p.getName());
                    inv.setItem(i, null);
                } else {
                    plugin.registry.transferShard(id, p.getUniqueId());    // legitimate holder is the owner
                }
            } else if (plugin.items.isEnergy(item)) {
                UUID id = plugin.items.energyId(item);
                if (id == null || !plugin.registry.activeEnergy(id) || !seen.add(id)) {
                    plugin.getLogger().warning("Removed an invalid Soul Energy item from " + p.getName());
                    inv.setItem(i, null);
                }
            }
        }
        countShards(p);
    }

    /** Shards are never used up: the Soul's shard count is how many valid shards the player carries (max 5). */
    private void countShards(Player p) {
        int n = 0;
        for (ItemStack item : p.getInventory().getContents()) if (plugin.items.isShard(item)) n += item.getAmount();
        PlayerData d = plugin.data.get(p.getUniqueId());
        int wanted = Math.min(5, n);
        if (d.shards != wanted) plugin.shards.set(d, wanted);
    }

    /** Turns a stack of plain shards (crafted, admin-given) into individually numbered shards. */
    private void register(Player p, PlayerInventory inv, int slot, ItemStack item) {
        int n = item.getAmount();
        if (n <= 1) { inv.setItem(slot, plugin.items.issueShard(p.getUniqueId())); return; }
        int free = 0;
        for (ItemStack s : inv.getStorageContents()) if (s == null || s.getType().isAir()) free++;
        if (free < n - 1) return;                       // wait until there is room for the split
        inv.setItem(slot, plugin.items.issueShard(p.getUniqueId()));
        for (int k = 1; k < n; k++) inv.addItem(plugin.items.issueShard(p.getUniqueId()));
    }

    void tick(long ticks) {
        if (ticks % 20 == 0) {
            for (Player p : Bukkit.getOnlinePlayers()) sweep(p);
        }
        if (ticks % 100 == 0) {
            for (UUID id : plugin.registry.pendingOwners()) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) plugin.registry.deliver(p);
            }
            long now = System.currentTimeMillis();
            lastWithdraw.values().removeIf(t -> now - t > 60000);
        }
    }

    // ------------------------------------------------------------------ sessions

    @EventHandler(priority = EventPriority.HIGH)
    public void join(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        purgeGuiItems(p);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            sweep(p);
            plugin.registry.deliver(p);
        }, 20L);
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        lastWithdraw.remove(e.getPlayer().getUniqueId());
        plugin.registry.forgetPlayer(e.getPlayer().getUniqueId());
        purgeGuiItems(e.getPlayer());
    }

    @EventHandler
    public void respawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) plugin.registry.deliver(p); }, 5L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void pickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        ItemStack item = e.getItem().getItemStack();
        if (SoulItemManager.isGuiItem(item)) { e.setCancelled(true); e.getItem().remove(); return; }
        if (plugin.items.isShard(item) || plugin.items.isEnergy(item)) {
            Bukkit.getScheduler().runTask(plugin, () -> { if (p.isOnline()) sweep(p); });
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void spawn(ItemSpawnEvent e) {
        if (SoulItemManager.isGuiItem(e.getEntity().getItemStack())) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ shattered restrictions

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void drop(PlayerDropItemEvent e) {
        Player p = e.getPlayer();
        if (plugin.items.isSoulRelated(e.getItemDrop().getItemStack()) && shattered(p)) {
            e.setCancelled(true);
            p.sendActionBar(Text.of("&cA shattered Soul cannot let go of Soul items."));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void click(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !shattered(p)) return;
        ClickType type = e.getClick();
        boolean dropping = type == ClickType.DROP || type == ClickType.CONTROL_DROP;
        boolean outside = e.getSlotType() == org.bukkit.event.inventory.InventoryType.SlotType.OUTSIDE;
        if ((dropping && plugin.items.isSoulRelated(e.getCurrentItem()))
                || (outside && plugin.items.isSoulRelated(e.getCursor()))) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ death handling

    /**
     * Keep Inventory or a shattered Soul: Soul Shards and Energy never hit the ground. They go back
     * to their owner, immediately or through the persistent queue when there is no room.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void death(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        boolean protect = e.getKeepInventory() || shattered(victim);
        if (!protect) return;
        for (Iterator<ItemStack> it = e.getDrops().iterator(); it.hasNext(); ) {
            ItemStack item = it.next();
            if (!plugin.items.isShard(item) && !plugin.items.isEnergy(item)) continue;
            it.remove();
            UUID owner = victim.getUniqueId();
            UUID shardId = plugin.items.shardId(item);
            if (shardId != null && plugin.registry.shardOwner(shardId) != null) owner = plugin.registry.shardOwner(shardId);
            UUID energyId = plugin.items.energyId(item);
            if (energyId != null && plugin.registry.energyOwner(energyId) != null) owner = plugin.registry.energyOwner(energyId);
            plugin.registry.queue(owner, item);
        }
    }

    // ------------------------------------------------------------------ Soul Energy items

    @EventHandler(priority = EventPriority.HIGH)
    public void use(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = e.getItem();
        if (!plugin.items.isEnergy(item) || e.useItemInHand() == Event.Result.DENY) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!plugin.abilities.claimClick(p)) return;
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d.soul == null || !d.awakened) { p.sendActionBar(Text.of("&cYour Soul has not awakened yet.")); return; }
        if (d.stage > 0) { p.sendActionBar(Text.of("&cRestore your shattered Soul first.")); return; }
        UUID id = plugin.items.energyId(item);
        if (id == null || !plugin.registry.activeEnergy(id)) {
            item.setAmount(0);
            p.sendMessage(Text.of("&cThis Soul Energy is not valid."));
            return;
        }
        plugin.energy.init(d);
        int amount = plugin.registry.energyAmount(id);
        if (d.energy + amount > d.maxEnergy) {
            p.sendActionBar(Text.of("&cYour Soul can only hold " + (d.maxEnergy - d.energy) + " more energy."));
            return;
        }
        if (plugin.registry.consumeEnergy(id) < 0) return;     // consumed first: a copy can never pay out twice
        item.setAmount(0);
        plugin.energy.set(p, d.energy + amount);
        plugin.sounds.play(p, "block.amethyst_block.resonate", 1.4f);
        p.sendActionBar(Text.of("&e+" + amount + " Soul Energy &7(" + d.energy + "/" + d.maxEnergy + ")"));
    }

    /** /withdraw <amount>. Returns the message to show. */
    void withdraw(Player p, String[] args) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d.soul == null || !d.awakened) { p.sendMessage(Text.of("&cYour Soul has not awakened yet.")); return; }
        if (d.stage > 0) { p.sendMessage(Text.of("&cA shattered Soul cannot withdraw Soul Energy.")); return; }
        if (args.length != 1) { p.sendMessage(Text.of("&cUsage: /withdraw <amount>")); return; }
        int amount;
        try {
            amount = Integer.parseInt(args[0]);
        } catch (NumberFormatException ex) {
            p.sendMessage(Text.of("&c\"" + args[0] + "\" is not a whole number."));
            return;
        }
        if (amount <= 0) { p.sendMessage(Text.of("&cThe amount must be at least 1.")); return; }
        long now = System.currentTimeMillis();
        long wait = plugin.getConfig().getLong("withdraw.cooldown-millis", 3000);
        Long last = lastWithdraw.get(p.getUniqueId());
        if (last != null && now - last < wait) {
            p.sendMessage(Text.of("&cSlow down. Wait " + ((wait - (now - last)) / 1000 + 1) + "s before withdrawing again."));
            return;
        }
        plugin.energy.init(d);
        int keep = Math.max(1, plugin.getConfig().getInt("withdraw.min-remaining", 1));
        if (amount > d.energy - keep) {
            p.sendMessage(Text.of("&cYou have " + d.energy + " Soul Energy and must keep at least " + keep
                    + ", so you can withdraw up to " + Math.max(0, d.energy - keep) + "."));
            return;
        }
        if (p.getInventory().firstEmpty() < 0) { p.sendMessage(Text.of("&cFree an inventory slot first.")); return; }
        lastWithdraw.put(p.getUniqueId(), now);
        // Order matters: take the energy, record the item, then hand it over. Never the reverse.
        plugin.energy.set(p, d.energy - amount);
        UUID id = UUID.randomUUID();
        plugin.registry.registerEnergy(id, p.getUniqueId(), amount);
        Map<Integer, ItemStack> left = p.getInventory().addItem(plugin.items.energyItem(id, p.getUniqueId(), amount));
        if (!left.isEmpty()) {          // cannot happen after the free-slot check, but never lose energy
            plugin.registry.consumeEnergy(id);
            plugin.energy.set(p, d.energy + amount);
            p.sendMessage(Text.of("&cCould not withdraw. Your energy was returned."));
            return;
        }
        plugin.sounds.play(p, "block.amethyst_block.chime", 1.2f);
        p.sendMessage(Text.of("&aWithdrew &e" + amount + " Soul Energy&a. You have " + d.energy + "/" + d.maxEnergy + " left."));
    }
}
