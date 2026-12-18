package com.soulssmp;

import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Crafter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import java.io.File;
import java.io.IOException;
import java.util.*;

final class RecipeManager implements Listener {
    static final class Entry {
        String id;
        boolean enabled = true, shaped = true, builtin;
        int amount = 1;
        ItemStack[] grid = new ItemStack[9];

        Entry copy() {
            Entry c = new Entry();
            c.id = id; c.enabled = enabled; c.shaped = shaped; c.amount = amount; c.builtin = builtin;
            for (int i = 0; i < 9; i++) c.grid[i] = grid[i] == null ? null : grid[i].clone();
            return c;
        }
    }

    private final SoulsPlugin plugin;
    private final File file;
    final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Map<NamespacedKey, Long> registered = new HashMap<>();   // key -> shard ingredients

    RecipeManager(SoulsPlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "recipes.yml");
    }

    void load() {
        if (!file.exists()) plugin.saveResource("recipes.yml", false);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        entries.clear();
        ConfigurationSection all = y.getConfigurationSection("recipes");
        if (all != null) {
            for (String id : all.getKeys(false)) {
                Entry e = new Entry();
                e.id = id;
                e.enabled = all.getBoolean(id + ".enabled", true);
                e.shaped = all.getBoolean(id + ".shaped", true);
                e.amount = Math.max(1, Math.min(64, all.getInt(id + ".amount", 1)));
                for (int i = 0; i < 9; i++) e.grid[i] = all.getItemStack(id + ".slots." + i);
                if (Arrays.stream(e.grid).anyMatch(Objects::nonNull)) entries.put(id, e);
                else plugin.getLogger().warning("Skipping empty recipe " + id);
            }
        }
        register();
    }

    private Entry builtin() {
        Entry e = new Entry();
        e.id = "default";
        e.builtin = true;
        for (int i : new int[]{1, 3, 5, 7}) e.grid[i] = new ItemStack(Material.AMETHYST_SHARD);
        e.grid[4] = new ItemStack(Material.GHAST_TEAR);
        return e;
    }

    private void persist() {
        YamlConfiguration y = new YamlConfiguration();
        for (Entry e : entries.values()) {
            if (e.builtin) continue;
            String path = "recipes." + e.id;
            y.set(path + ".enabled", e.enabled);
            y.set(path + ".shaped", e.shaped);
            y.set(path + ".amount", e.amount);
            for (int i = 0; i < 9; i++) if (e.grid[i] != null) y.set(path + ".slots." + i, e.grid[i]);
        }
        try {
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save recipes.yml: " + ex.getMessage());
        }
    }

    private String ingredient(ItemStack item) {
        if (item == null) return "-";
        if (plugin.items.isShard(item)) return "shard";
        return item.hasItemMeta() ? item.getType() + Base64.getEncoder().encodeToString(item.asOne().serializeAsBytes())
                : item.getType().name();
    }

    /** Trimmed layout, so the same shape in another grid position counts as a duplicate. */
    private String signature(Entry e) {
        if (!e.shaped) return Arrays.stream(e.grid).filter(Objects::nonNull).map(this::ingredient).sorted().toList().toString();
        int[] b = bounds(e);
        StringBuilder s = new StringBuilder("s" + (b[3] - b[2]));
        for (int r = b[0]; r <= b[1]; r++) for (int c = b[2]; c <= b[3]; c++) s.append('|').append(ingredient(e.grid[r * 3 + c]));
        return s.toString();
    }

    private int[] bounds(Entry e) {
        int top = 2, bottom = 0, left = 2, right = 0;
        for (int i = 0; i < 9; i++) {
            if (e.grid[i] == null) continue;
            top = Math.min(top, i / 3); bottom = Math.max(bottom, i / 3);
            left = Math.min(left, i % 3); right = Math.max(right, i % 3);
        }
        return new int[]{top, bottom, left, right};
    }

    /** Returns an error message, or null when saved. */
    String save(Entry edited) {
        if (Arrays.stream(edited.grid).allMatch(Objects::isNull)) return "Add at least one ingredient.";
        for (Entry other : entries.values()) {
            if (!other.builtin && !other.id.equals(edited.id) && signature(other).equals(signature(edited))) {
                return "That recipe already exists.";
            }
        }
        edited.builtin = false;
        entries.values().removeIf(e -> e.builtin);     // the admin recipe replaces the default
        entries.put(edited.id, edited);
        persist();
        register();
        return null;
    }

    void delete(String id) {
        entries.remove(id);
        persist();
        register();
    }

    void toggle(String id) {
        Entry e = entries.get(id);
        if (e == null) return;
        e.enabled = !e.enabled;
        e.builtin = false;      // a disabled default must stay disabled after a restart
        persist();
        register();
    }

    void unregisterAll() {
        registered.keySet().forEach(Bukkit::removeRecipe);
        registered.clear();
    }

    private RecipeChoice choice(ItemStack item) {
        // Numbered shards differ item by item, so match the material; forbidden() then checks every
        // GHAST_TEAR in the grid really is a Soul Shard.
        if (plugin.items.isShard(item)) return new RecipeChoice.MaterialChoice(Material.GHAST_TEAR);
        return item.hasItemMeta() ? new RecipeChoice.ExactChoice(item.asOne()) : new RecipeChoice.MaterialChoice(item.getType());
    }

    private void register() {
        unregisterAll();
        if (entries.isEmpty() && plugin.getConfig().getBoolean("recipes.use-default-when-empty", true)) {
            entries.put("default", builtin());
        }
        if (!plugin.getConfig().getBoolean("recipes.enabled", true)) return;
        for (Entry e : entries.values()) {
            if (!e.enabled) continue;
            NamespacedKey key = new NamespacedKey(plugin, "shard_" + e.id);
            Bukkit.removeRecipe(key);
            try {
                Recipe recipe;
                if (e.shaped) {
                    ShapedRecipe shaped = new ShapedRecipe(key, plugin.items.shard(e.amount));
                    int[] b = bounds(e);
                    String[] rows = new String[b[1] - b[0] + 1];
                    for (int r = b[0]; r <= b[1]; r++) {
                        StringBuilder row = new StringBuilder();
                        for (int c = b[2]; c <= b[3]; c++) row.append(e.grid[r * 3 + c] == null ? ' ' : (char) ('a' + r * 3 + c));
                        rows[r - b[0]] = row.toString();
                    }
                    shaped.shape(rows);
                    for (int i = 0; i < 9; i++) if (e.grid[i] != null) shaped.setIngredient((char) ('a' + i), choice(e.grid[i]));
                    recipe = shaped;
                } else {
                    ShapelessRecipe shapeless = new ShapelessRecipe(key, plugin.items.shard(e.amount));
                    for (ItemStack item : e.grid) if (item != null) shapeless.addIngredient(choice(item));
                    recipe = shapeless;
                }
                Bukkit.addRecipe(recipe);
                registered.put(key, Arrays.stream(e.grid).filter(plugin.items::isShard).count());
            } catch (IllegalArgumentException | IllegalStateException ex) {
                plugin.getLogger().warning("Invalid recipe " + e.id + ": " + ex.getMessage());
            }
        }
        Bukkit.updateRecipes();
        Bukkit.getOnlinePlayers().forEach(this::discover);
    }

    private void discover(Player p) { p.discoverRecipes(registered.keySet()); }

    @EventHandler
    public void join(PlayerJoinEvent e) { discover(e.getPlayer()); }

    /** Soul items and shards must never pass as ordinary vanilla ingredients. */
    private boolean forbidden(Recipe recipe, ItemStack[] matrix) {
        long shards = 0;
        for (ItemStack item : matrix) {
            if (plugin.items.isSoul(item) || plugin.items.isEnergy(item)) return true;
            if (plugin.items.isShard(item)) shards++;
        }
        if (recipe instanceof Keyed keyed && registered.containsKey(keyed.getKey())) {
            return shards != registered.get(keyed.getKey());
        }
        return shards > 0;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void prepare(PrepareItemCraftEvent e) {
        if (e.getRecipe() != null && forbidden(e.getRecipe(), e.getInventory().getMatrix())) e.getInventory().setResult(null);
    }

    @EventHandler(ignoreCancelled = true)
    public void crafter(CrafterCraftEvent e) {
        if (e.getBlock().getState() instanceof Crafter c && forbidden(e.getRecipe(), c.getInventory().getContents())) {
            e.setCancelled(true);
        }
    }
}
