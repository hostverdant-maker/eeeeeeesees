package com.soulssmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class SoulItemManager {
    private static final String[] ROMAN = {"", "I", "II", "III", "IV", "V"};
    private final SoulsPlugin plugin;
    private final NamespacedKey soulKey, shardKey, ownerKey, stageKey, shardIdKey, shardOwnerKey,
            energyIdKey, energyAmountKey;
    /** Marks every item that exists only to be displayed in a menu. */
    static NamespacedKey guiKey;

    SoulItemManager(SoulsPlugin plugin) {
        this.plugin = plugin;
        soulKey = new NamespacedKey(plugin, "soul");
        shardKey = new NamespacedKey(plugin, "shard");
        ownerKey = new NamespacedKey(plugin, "owner");
        stageKey = new NamespacedKey(plugin, "stage");
        shardIdKey = new NamespacedKey(plugin, "shard_id");
        shardOwnerKey = new NamespacedKey(plugin, "shard_owner");
        energyIdKey = new NamespacedKey(plugin, "energy_id");
        energyAmountKey = new NamespacedKey(plugin, "energy_amount");
        guiKey = new NamespacedKey(plugin, "gui_item");
    }

    // ------------------------------------------------------------------ menu items

    static ItemStack tagGui(ItemStack item) {
        if (item == null || item.getType().isAir()) return item;
        ItemStack copy = item.clone();
        ItemMeta meta = copy.getItemMeta();
        if (meta == null) return copy;
        meta.getPersistentDataContainer().set(guiKey, PersistentDataType.BYTE, (byte) 1);
        copy.setItemMeta(meta);
        return copy;
    }

    static boolean isGuiItem(ItemStack item) {
        return item != null && !item.getType().isAir() && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(guiKey, PersistentDataType.BYTE);
    }

    /** Looks like the Soul gem but carries no Soul data, so it can never act as a Soul. */
    ItemStack guiIcon(Soul soul, String... extraLore) {
        List<String> lore = new ArrayList<>();
        lore.add("&7" + soul.description);
        lore.add("");
        lore.addAll(java.util.Arrays.asList(extraLore));
        ItemStack item = icon(Material.PAPER, soul.display, lore.toArray(String[]::new));
        ItemMeta meta = item.getItemMeta();
        meta.setItemModel(new NamespacedKey("soulssmp", soul.id() + "_soul"));
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
        return item;
    }

    // ------------------------------------------------------------------ shard identity

    /** A real shard: unique id, recorded owner, registered in {@link ItemRegistry}. */
    ItemStack issueShard(UUID owner) {
        UUID id = UUID.randomUUID();
        ItemStack item = shard(1);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(shardIdKey, PersistentDataType.STRING, id.toString());
        meta.getPersistentDataContainer().set(shardOwnerKey, PersistentDataType.STRING, owner.toString());
        meta.setMaxStackSize(1);
        item.setItemMeta(meta);
        plugin.registry.registerShard(id, owner);
        return item;
    }

    UUID shardId(ItemStack item) {
        if (!isShard(item)) return null;
        return parse(item.getItemMeta().getPersistentDataContainer().get(shardIdKey, PersistentDataType.STRING));
    }

    private static UUID parse(String s) {
        if (s == null) return null;
        try { return UUID.fromString(s); } catch (IllegalArgumentException e) { return null; }
    }

    // ------------------------------------------------------------------ Soul Energy items

    ItemStack energyItem(UUID id, UUID owner, int amount) {
        ItemStack item = icon(Material.AMETHYST_SHARD, "&e&lSoul Energy &7(" + amount + ")",
                "&f&lWhat it is", "&7Condensed Soul Energy.", "",
                "&f&lHow to use", "&7Right-click to absorb &f" + amount + " &7energy.");
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(energyIdKey, PersistentDataType.STRING, id.toString());
        meta.getPersistentDataContainer().set(energyAmountKey, PersistentDataType.INTEGER, amount);
        meta.setEnchantmentGlintOverride(true);
        meta.setMaxStackSize(1);
        item.setItemMeta(meta);
        return item;
    }

    boolean isEnergy(ItemStack item) {
        return item != null && item.getType() == Material.AMETHYST_SHARD && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(energyIdKey, PersistentDataType.STRING);
    }

    UUID energyId(ItemStack item) {
        if (!isEnergy(item)) return null;
        return parse(item.getItemMeta().getPersistentDataContainer().get(energyIdKey, PersistentDataType.STRING));
    }

    /** Anything that belongs to the Soul system and must not leave a shattered player. */
    boolean isSoulRelated(ItemStack item) { return isSoul(item) || isShard(item) || isEnergy(item); }

    static ItemStack icon(Material type, String name, String... lore) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Text.of(name));
        meta.lore(java.util.Arrays.stream(lore).map(Text::of).toList());
        item.setItemMeta(meta);
        return item;
    }

    ItemStack shard(int amount) {
        ItemStack item = icon(Material.GHAST_TEAR, "&b&lSoul Shard",
                "&f&lWhat it is", "&7A crystal fragment of a lost soul.", "",
                "&f&lWhat it restores", "&7One stage of a Shattered Soul.", "",
                "&f&lHow to use", "&7Right-click while shattered to restore a stage.", "&7Carry up to 5 for bonuses. Never used up.");
        ItemMeta meta = item.getItemMeta();
        meta.setItemModel(new NamespacedKey("soulssmp", "soul_shard"));
        meta.getPersistentDataContainer().set(shardKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        item.setAmount(amount);
        return item;
    }

    ItemStack soul(Soul soul, int stage) {
        List<String> lore = new ArrayList<>();
        if (stage == 0) {
            lore.add("&7" + soul.description);
            lore.add("");
            lore.add("&f&lPassives");
            for (String passive : soul.passives) {
                String[] parts = passive.split(": ", 2);
                lore.add(soul.colorCode.replace("&l", "") + parts[0]);
                lore.add("&7" + parts[1]);
            }
            lore.add("");
            lore.add("&f&lActive: " + soul.colorCode + soul.active);
            lore.add("&7" + soul.activeText);
            lore.add("&8Right-click while holding");
            lore.add("");
            lore.add("&f&lEnergy");
            lore.add("&7Your Soul shatters if it reaches 0.");
        } else {
            lore.add("&f&lOriginal Soul: " + soul.display);
            lore.add("&f&lStage: &7" + ROMAN[stage] + " of V");
            lore.add("");
            lore.add("&c&lPowers disabled");
            lore.add("&7No active or passive abilities.");
            lore.add("");
            lore.add("&f&lRestoration");
            lore.add("&7Right-click a Soul Shard. Each one");
            lore.add("&7restores exactly one stage.");
        }
        ItemStack item = icon(Material.PAPER, soul.display, lore.toArray(String[]::new));
        ItemMeta meta = item.getItemMeta();
        if (stage > 0) {
            // Mostly grey, with a little of the original colour.
            TextColor tint = TextColor.color(mix(soul.main.getRed()), mix(soul.main.getGreen()), mix(soul.main.getBlue()));
            meta.displayName(Component.text("Shattered " + soul.plain + " — Stage " + ROMAN[stage], tint)
                    .decorate(TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
        }
        meta.setItemModel(new NamespacedKey("soulssmp", soul.id() + "_soul" + (stage > 0 ? "_" + stage : "")));
        meta.setMaxStackSize(1);
        meta.getPersistentDataContainer().set(soulKey, PersistentDataType.STRING, soul.name());
        meta.getPersistentDataContainer().set(stageKey, PersistentDataType.INTEGER, stage);
        item.setItemMeta(meta);
        return item;
    }

    private static int mix(int channel) { return (int) (150 * 0.7 + channel * 0.3); }

    private ItemStack owned(Player p, PlayerData d) {
        ItemStack item = soul(d.soul, d.stage);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, p.getUniqueId().toString());
        item.setItemMeta(meta);
        return item;
    }

    boolean isSoul(ItemStack item) {
        return item != null && item.getType() == Material.PAPER && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(soulKey, PersistentDataType.STRING);
    }

    /** True only for this player's own assigned Soul. */
    boolean isOwnSoul(Player p, ItemStack item) {
        if (!isSoul(item)) return false;
        PlayerData d = plugin.data.get(p.getUniqueId());
        var tags = item.getItemMeta().getPersistentDataContainer();
        return d.soul != null && d.soul.name().equals(tags.get(soulKey, PersistentDataType.STRING))
                && p.getUniqueId().toString().equals(tags.get(ownerKey, PersistentDataType.STRING));
    }

    boolean isShard(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(shardKey, PersistentDataType.BYTE);
    }

    boolean carries(Player p, String mode) {
        var inv = p.getInventory();
        if (isOwnSoul(p, inv.getItemInMainHand()) || isOwnSoul(p, inv.getItemInOffHand())) return true;
        if (mode.equalsIgnoreCase("held")) return false;
        for (ItemStack item : inv.getContents()) if (isOwnSoul(p, item)) return true;
        return isOwnSoul(p, p.getItemOnCursor());
    }

    /**
     * Updates the Soul item where it is. Nothing is ever moved: outdated copies are replaced in
     * their own slot and extra copies are removed.
     */
    void sync(Player p) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        var inv = p.getInventory();
        ItemStack wanted = d.soul == null || !d.rewarded ? null : owned(p, d);
        boolean kept = false;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (!isSoul(item)) continue;
            if (wanted == null || kept) inv.setItem(i, null);
            else {
                if (!item.isSimilar(wanted)) inv.setItem(i, wanted.clone());
                kept = true;
            }
        }
        if (isSoul(p.getItemOnCursor())) {
            p.setItemOnCursor(wanted == null || kept ? null : wanted.clone());
            kept = wanted != null;
        }
        if (kept || wanted == null) return;
        int slot = d.soulSlot >= 0 && d.soulSlot < inv.getSize() && inv.getItem(d.soulSlot) == null
                ? d.soulSlot : inv.firstEmpty();
        if (slot < 0) p.sendMessage(Text.of("&cInventory full. Free a slot and run &f/soul&c."));
        else inv.setItem(slot, wanted);
        d.soulSlot = -1;
    }
}
