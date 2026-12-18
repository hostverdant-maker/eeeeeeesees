package com.soulssmp;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

/**
 * The authority on which Soul Shards and Soul Energy items are real. An item only works while its
 * unique id is listed here, and using it removes the id first, so a copied item can never be used
 * a second time. Also holds items waiting to be returned to a player whose inventory was full.
 * Every change is written immediately (the files are tiny), so a crash cannot resurrect an item.
 */
final class ItemRegistry {
    private final SoulsPlugin plugin;
    private final File file;
    private final Map<UUID, UUID> shardOwner = new HashMap<>();
    private final Map<UUID, Integer> energyValue = new HashMap<>();
    private final Map<UUID, UUID> energyOwner = new HashMap<>();
    private final Map<UUID, List<ItemStack>> pending = new HashMap<>();
    private final Map<UUID, Long> lastNotice = new HashMap<>();

    ItemRegistry(SoulsPlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "items.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection shards = y.getConfigurationSection("shards");
        if (shards != null) for (String k : shards.getKeys(false)) {
            try { shardOwner.put(UUID.fromString(k), UUID.fromString(shards.getString(k, ""))); }
            catch (IllegalArgumentException ignored) { }
        }
        ConfigurationSection energy = y.getConfigurationSection("energy");
        if (energy != null) for (String k : energy.getKeys(false)) {
            try {
                UUID id = UUID.fromString(k);
                energyValue.put(id, energy.getInt(k + ".amount"));
                energyOwner.put(id, UUID.fromString(energy.getString(k + ".owner", "")));
            } catch (IllegalArgumentException ignored) { }
        }
        ConfigurationSection pend = y.getConfigurationSection("pending");
        if (pend != null) for (String k : pend.getKeys(false)) {
            try {
                List<ItemStack> list = new ArrayList<>();
                for (Object o : pend.getList(k, List.of())) if (o instanceof ItemStack item) list.add(item);
                if (!list.isEmpty()) pending.put(UUID.fromString(k), list);
            } catch (IllegalArgumentException ignored) { }
        }
    }

    // ------------------------------------------------------------------ shards

    void registerShard(UUID id, UUID owner) { shardOwner.put(id, owner); save(); }
    boolean activeShard(UUID id) { return shardOwner.containsKey(id); }
    UUID shardOwner(UUID id) { return shardOwner.get(id); }

    void transferShard(UUID id, UUID newOwner) {
        UUID old = shardOwner.get(id);
        if (old != null && !old.equals(newOwner)) { shardOwner.put(id, newOwner); save(); }
    }

    /** True exactly once per id. */
    boolean consumeShard(UUID id) {
        if (shardOwner.remove(id) == null) return false;
        save();
        return true;
    }

    // ------------------------------------------------------------------ energy items

    void registerEnergy(UUID id, UUID owner, int amount) {
        energyValue.put(id, amount);
        energyOwner.put(id, owner);
        save();
    }

    boolean activeEnergy(UUID id) { return energyValue.containsKey(id); }
    int energyAmount(UUID id) { return energyValue.getOrDefault(id, 0); }
    UUID energyOwner(UUID id) { return energyOwner.get(id); }

    /** Returns the value, or -1 when the id is not (or no longer) valid. */
    int consumeEnergy(UUID id) {
        Integer v = energyValue.remove(id);
        if (v == null) return -1;
        energyOwner.remove(id);
        save();
        return v;
    }

    // ------------------------------------------------------------------ pending returns

    void queue(UUID owner, ItemStack item) {
        pending.computeIfAbsent(owner, k -> new ArrayList<>()).add(item.clone());
        save();
    }

    boolean hasPending(UUID owner) { return pending.containsKey(owner); }

    /** Hands over as many waiting items as fit. Returns true when nothing is left. */
    boolean deliver(Player p) {
        List<ItemStack> list = pending.get(p.getUniqueId());
        if (list == null) return true;
        if (p.isDead()) return false;
        boolean changed = false;
        for (Iterator<ItemStack> it = list.iterator(); it.hasNext(); ) {
            ItemStack item = it.next();
            if (p.getInventory().firstEmpty() < 0) break;
            Map<Integer, ItemStack> left = p.getInventory().addItem(item.clone());
            if (left.isEmpty()) { it.remove(); changed = true; }
            else break;      // cannot happen with a free slot, but never lose the item
        }
        if (list.isEmpty()) pending.remove(p.getUniqueId());
        if (changed) save();
        if (!list.isEmpty()) {
            long now = System.currentTimeMillis();
            if (lastNotice.getOrDefault(p.getUniqueId(), 0L) + 30000 < now) {
                lastNotice.put(p.getUniqueId(), now);
                p.sendMessage(Text.of("&eSome of your Soul items are waiting for you. Free an inventory slot and they will be returned."));
            }
            return false;
        }
        p.sendMessage(Text.of("&aYour Soul items were returned to you."));
        return true;
    }

    void forgetPlayer(UUID id) { lastNotice.remove(id); }

    Set<UUID> pendingOwners() { return new HashSet<>(pending.keySet()); }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        shardOwner.forEach((id, owner) -> y.set("shards." + id, owner.toString()));
        energyValue.forEach((id, amount) -> {
            y.set("energy." + id + ".amount", amount);
            y.set("energy." + id + ".owner", energyOwner.get(id).toString());
        });
        pending.forEach((owner, items) -> y.set("pending." + owner, items));
        try {
            File tmp = new File(plugin.getDataFolder(), "items.tmp");
            y.save(tmp);
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save items.yml: " + e.getMessage());
        }
    }
}
