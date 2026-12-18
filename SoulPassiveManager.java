package com.soulssmp;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.world.GenericGameEvent;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.Vibration;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSprintEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

final class SoulPassiveManager implements Listener {
    private record Burn(UUID attacker, long until, boolean fireImmune) {}
    private record WaterScan(Block at, long time, boolean result) {}

    private final SoulsPlugin plugin;
    private final Map<String, Long> timers = new HashMap<>();
    private final Map<UUID, Burn> burns = new HashMap<>();
    private final Set<UUID> airborneBoost = new HashSet<>();   // Tuft: double jump or dash used, play a landing sound
    private static final Set<String> SNOWY = Set.of("snowy_plains", "ice_spikes", "snowy_taiga", "snowy_beach",
            "snowy_slopes", "frozen_peaks", "jagged_peaks", "grove", "frozen_river", "frozen_ocean", "deep_frozen_ocean");
    private final Map<UUID, Long> living = new HashMap<>();
    private final Map<UUID, WaterScan> water = new HashMap<>();
    private final Set<UUID> jumped = new HashSet<>();
    private final Set<UUID> jumpHeld = new HashSet<>();
    private final Set<UUID> frostLocked = new HashSet<>();

    SoulPassiveManager(SoulsPlugin plugin) { this.plugin = plugin; }

    private double cfg(String path, double def) { return plugin.getConfig().getDouble(path, def); }

    /** Passives work while the Soul is carried (or held, see config) and not shattered. */
    Soul active(Player p) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d.soul == null || !d.awakened || d.stage > 0 || plugin.awakening.isAwakening(p)) return null;
        return plugin.items.carries(p, plugin.getConfig().getString("passives.require", "inventory")) ? d.soul : null;
    }

    /** True once per interval for this key. */
    private boolean ready(String key, long millis) {
        long now = System.currentTimeMillis();
        if (timers.getOrDefault(key, 0L) > now) return false;
        timers.put(key, now + millis);
        return true;
    }

    private void trigger(Player p, Soul s, String name, String sound, float pitch, long minGap) {
        if (!ready(p.getUniqueId() + name, minGap)) return;
        plugin.particles.passive(p, s);
        plugin.sounds.play(p, sound, pitch);
    }

    // ---------------------------------------------------------------- effects and attributes

    /** Our effects are infinite and ambient, so we never remove beacon or potion effects. */
    void effect(Player p, PotionEffectType type, int amplifier, boolean wanted) {
        PotionEffect current = p.getPotionEffect(type);
        boolean ours = current != null && current.isInfinite() && current.isAmbient() && current.getAmplifier() == amplifier;
        if (wanted && !ours && (current == null || current.getAmplifier() <= amplifier)) {
            p.addPotionEffect(new PotionEffect(type, PotionEffect.INFINITE_DURATION, amplifier, true, false, true));
        } else if (!wanted && ours) {
            p.removePotionEffect(type);
        }
    }

    private void modifier(Player p, Attribute attribute, String name, double amount, AttributeModifier.Operation op, boolean wanted) {
        AttributeInstance inst = p.getAttribute(attribute);
        if (inst == null) return;
        NamespacedKey key = new NamespacedKey(plugin, name);
        AttributeModifier existing = null;
        for (AttributeModifier m : inst.getModifiers()) if (m.getKey().equals(key)) existing = m;
        if (wanted && existing == null) inst.addTransientModifier(new AttributeModifier(key, amount, op, EquipmentSlotGroup.ANY));
        else if (!wanted && existing != null) inst.removeModifier(existing);
    }

    /** Marks a Tuft player as airborne after a boost so landing plays its sound. */
    void airborne(Player p) { airborneBoost.add(p.getUniqueId()); }

    void refresh(Player p) {
        apply(p, active(p));
    }

    private void apply(Player p, Soul s) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        boolean inWater = p.isInWater();
        effect(p, PotionEffectType.SPEED, 0, s == Soul.SPEED);
        effect(p, PotionEffectType.HASTE, 0, s == Soul.SPEED);
        effect(p, PotionEffectType.FIRE_RESISTANCE, 0, s == Soul.FLAME);
        effect(p, PotionEffectType.DOLPHINS_GRACE, 0, s == Soul.TIDE && inWater);
        effect(p, PotionEffectType.WATER_BREATHING, 0, s == Soul.TIDE && p.isUnderWater());
        modifier(p, Attribute.MAX_HEALTH, "vitality", 2, AttributeModifier.Operation.ADD_NUMBER, s == Soul.LIFE);
        modifier(p, Attribute.MOVEMENT_SPEED, "windrunner", cfg("souls.tuft.sprint-speed-bonus", 0.05),
                AttributeModifier.Operation.MULTIPLY_SCALAR_1, s == Soul.TUFT && p.isSprinting());
        modifier(p, Attribute.WATER_MOVEMENT_EFFICIENCY, "aquatic", cfg("souls.speed.water-efficiency", 0.03),
                AttributeModifier.Operation.ADD_NUMBER, s == Soul.SPEED);
        modifier(p, Attribute.KNOCKBACK_RESISTANCE, "steadfast", 0.05,
                AttributeModifier.Operation.ADD_NUMBER, false);     // Steadfast was replaced by Focus; clears any leftover
        modifier(p, Attribute.ATTACK_SPEED, "tidal_rhythm", cfg("souls.tide.attack-speed-bonus", 0.10),
                AttributeModifier.Operation.MULTIPLY_SCALAR_1, s == Soul.TIDE && nearWater(p));
        modifier(p, Attribute.ATTACK_SPEED, "frozen_guard", cfg("souls.frost.guard-attack-speed", 1.0),
                AttributeModifier.Operation.ADD_NUMBER, s == Soul.FROST && snowy(p));
        if (s == Soul.FROST) {
            if (!plugin.freezes.isFrozen(p)) p.setFreezeTicks(0);
            p.lockFreezeTicks(true);
            frostLocked.add(p.getUniqueId());
        } else if (frostLocked.remove(p.getUniqueId())) {
            p.lockFreezeTicks(false);
        }
        if (s != Soul.LIFE) living.remove(p.getUniqueId());
    }

    /** Removes everything the plugin has applied (quit, disable, reroll, shatter). */
    void clear(Player p) {
        apply(p, null);
        airborneBoost.remove(p.getUniqueId());
        water.remove(p.getUniqueId());
        living.remove(p.getUniqueId());
        jumped.remove(p.getUniqueId());
        jumpHeld.remove(p.getUniqueId());
        burns.values().removeIf(b -> b.attacker.equals(p.getUniqueId()));
    }

    /**
     * Dread Presence: at or below the trigger health (35% by default) every player within 20-25 blocks
     * gets Darkness. Lower health means a longer effect (5s at the trigger, up to 8s near death).
     * The cooldown starts only when it actually fires, and it can fire again once the cooldown is over
     * even if the Ward player never left the low-health band.
     */
    private void checkDread(Player p) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d.soul != Soul.WARD || p.isDead()) return;
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        if (max == null || max.getValue() <= 0) return;
        double percent = p.getHealth() / max.getValue() * 100;
        double trigger = Math.max(1, Math.min(100, cfg("souls.ward.dread.trigger-percent", 35)));
        boolean inside = percent <= trigger + 1e-6;
        boolean changed = inside != d.dreadInside;
        d.dreadInside = inside;
        long now = System.currentTimeMillis();
        if (!inside || d.dreadReady > now || active(p) != Soul.WARD) {
            if (changed) plugin.data.save(d);
            return;
        }
        d.dreadReady = now + (long) (cfg("souls.ward.dread.cooldown", 120) * 1000);
        double radius = Math.max(20, Math.min(25, cfg("souls.ward.dread.radius", 22)));
        double minSeconds = cfg("souls.ward.dread.min-seconds", 5), maxSeconds = cfg("souls.ward.dread.max-seconds", 8);
        double low = Math.max(0, Math.min(1, 1 - percent / trigger));          // 0 at the trigger, 1 at no health
        int ticks = (int) Math.round((minSeconds + (maxSeconds - minSeconds) * low) * 20);
        int amplifier = (int) Math.max(0, Math.min(255, cfg("souls.ward.dread.amplifier", 255)));
        int hit = 0;
        for (Player other : p.getWorld().getPlayers()) {
            if (other.equals(p) || other.isDead() || other.getGameMode() == GameMode.SPECTATOR
                    || other.getGameMode() == GameMode.CREATIVE || !other.canSee(p)
                    || other.getLocation().distanceSquared(p.getLocation()) > radius * radius
                    || plugin.friends.isFriend(p.getUniqueId(), other.getUniqueId())) continue;
            PotionEffect current = other.getPotionEffect(PotionEffectType.DARKNESS);
            // One Darkness at a time: never replace a stronger or longer one with a weaker one.
            if (current != null && current.getAmplifier() >= amplifier && current.getDuration() >= ticks) continue;
            other.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, ticks, amplifier, false, true, true));
            hit++;
        }
        p.sendMessage(Text.of("&7&lDread Presence &7awakens around you" + (hit > 0 ? " &8(" + hit + " affected)" : "") + "."));
        plugin.particles.dread(p, radius);
        plugin.sounds.play(p, "entity.warden.sonic_charge", 0.9f);
        plugin.data.save(d);
    }

    // ---------------------------------------------------------------- periodic work

    void tick(Player p, long ticks) {
        refresh(p);
        if (onGround(p)) {
            jumped.remove(p.getUniqueId());
            if (airborneBoost.remove(p.getUniqueId()) && active(p) == Soul.TUFT) {
                plugin.sounds.play(p, "block.wool.fall", 1.3f);
                p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation().add(0, 0.1, 0), 6, 0.35, 0.05, 0.35, 0.01);
            }
        }
        PlayerData d = plugin.data.get(p.getUniqueId());
        Soul s = active(p);
        checkDread(p);
        if (s != null) tickSurge(p, d, ticks);
        if (d.wardUntil > 0 && d.wardUntil <= System.currentTimeMillis()) {
            d.wardUntil = 0;
            plugin.data.save(d);
            plugin.particles.wardBreak(p);
        }
        if (s == null || p.getGameMode() == GameMode.SPECTATOR) return;
        if (ticks % 10 == 0) plugin.particles.ambient(p, s, ticks);
        if (d.wardUntil > 0) plugin.particles.passive(p, Soul.WARD);

        switch (s) {
            case FROST -> {
                if (ticks % 20 == 0 && coldAt(p)) trigger(p, s, "zero", "block.amethyst_block.chime", 1.8f, 8000);
                if (ticks % 40 == 0 && coldAt(p)) plugin.particles.passive(p, s);
            }
            case LIFE -> {
                UUID id = p.getUniqueId();
                if (p.getHealth() >= cfg("souls.life.living-essence-threshold", 12)) living.remove(id);
                else {
                    long elapsed = living.merge(id, 5L, Long::sum);
                    if (elapsed >= cfg("souls.life.living-essence-seconds", 16) * 20) {
                        heal(p, 1);
                        living.put(id, 0L);
                        trigger(p, s, "essence", "block.amethyst_block.resonate", 1.2f, 1000);
                    }
                }
                if (ticks % 200 == 0) trigger(p, s, "vitality", "block.azalea_leaves.place", 1.3f, 60000);
            }
            case FLAME -> {
                if (ticks % 20 == 0 && p.getNearbyEntities(8, 8, 8).stream()
                        .anyMatch(e -> e instanceof LivingEntity && e.getFireTicks() > 0)) {
                    p.getWorld().spawnParticle(Particle.FLAME, p.getLocation().add(0, 1.5, 0), 4, 0.45, 0.15, 0.45, 0.01);
                    trigger(p, s, "spirit", "block.fire.ambient", 1.2f, 6000);
                }
                if (ticks % 40 == 0 && nearHeat(p)) trigger(p, s, "volcanic", "block.lava.pop", 0.8f, 6000);
            }
            case TIDE -> {
                if (p.isInWater() && ticks % 10 == 0) p.getWorld().spawnParticle(Particle.BUBBLE_POP, p.getLocation().add(0, 0.5, 0), 4, 0.3, 0.3, 0.3, 0);
                if (p.isInWater()) trigger(p, s, "grace", "block.bubble_column.upwards_inside", 1.3f, 10000);
                if (p.isUnderWater()) trigger(p, s, "breath", "block.bubble_column.upwards_ambient", 1.0f, 15000);
                if (ticks % 40 == 0 && nearWater(p)) trigger(p, s, "rhythm", "block.water.ambient", 1.4f, 20000);
            }
            case SPEED -> {
                if (p.isSprinting()) {
                    p.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, p.getLocation().add(0, 0.5, 0), 3, 0.2, 0.3, 0.2, 0);
                    trigger(p, s, "quickstep", "block.lever.click", 1.9f, 8000);
                }
                if (p.isInWater()) trigger(p, s, "aquatic", "block.amethyst_block.chime", 1.6f, 10000);
                if (ticks % 200 == 0) trigger(p, s, "haste", "block.beacon.ambient", 2.0f, 30000);
            }
            case TUFT -> {
                if (p.getFallDistance() > 3 && ticks % 10 == 0) {
                    p.getWorld().spawnParticle(Particle.WHITE_ASH, p.getLocation().add(0, 1.2, 0), 8, 0.4, 0.4, 0.4, 0);
                }
                if (p.isSprinting()) trigger(p, s, "windrunner", "entity.parrot.step", 1.4f, 12000);
                if (ticks % 20 == 0) enchantMaces(p);
            }
            default -> {}
        }
    }

    void tickGlobal(long ticks) {
        long now = System.currentTimeMillis();
        if (ticks % 20 == 0) {
            // Iterate a copy: the damage below can kill and change the map.
            for (var entry : new HashMap<>(burns).entrySet()) {
                Burn b = entry.getValue();
                Entity e = Bukkit.getEntity(entry.getKey());
                if (!(e instanceof LivingEntity target) || b.until < now || target.getFireTicks() <= 0) {
                    burns.remove(entry.getKey());
                } else if (b.fireImmune) {
                    Player attacker = Bukkit.getPlayer(b.attacker);
                    DamageSource.Builder src = DamageSource.builder(DamageType.MAGIC);
                    if (attacker != null) src.withCausingEntity(attacker).withDirectEntity(attacker);
                    target.damage(1.0, src.build());
                }
            }
        }
        if (ticks % 1200 == 0) timers.values().removeIf(v -> v < now);
    }

    private void tickSurge(Player p, PlayerData d, long ticks) {
        if (d.surgeLeft <= 0 || ticks % 10 != 0) return;
        double step = Math.min(d.surgeLeft, plugin.shards.power(d));
        heal(p, step);
        d.surgeLeft -= step;
        if (d.surgeLeft < 0.01) d.surgeLeft = 0;
        p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, p.getLocation().add(0, 1, 0), 6, 0.25, 0.6, 0.25, 0);
        if (d.surgeLeft == 0) plugin.data.save(d);
    }

    private void heal(Player p, double amount) {
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        if (max != null && !p.isDead()) p.setHealth(Math.min(max.getValue(), p.getHealth() + amount));
    }

    // ---------------------------------------------------------------- environment checks

    private boolean onGround(Player p) {
        if (p.isInWater() || p.isClimbing()) return true;
        Block below = p.getLocation().subtract(0, 0.2, 0).getBlock();
        return !below.isPassable() || !p.getLocation().getBlock().isPassable();
    }

    /** Snowy or icy biome (by biome key, so it works with any biome registry). */
    boolean snowy(Player p) {
        return SNOWY.contains(p.getLocation().getBlock().getBiome().getKey().getKey());
    }

    private boolean coldAt(Player p) {
        return p.getLocation().getBlock().getTemperature() < 0.15;
    }

    private boolean nearWater(Player p) {
        Block at = p.getLocation().getBlock();
        WaterScan last = water.get(p.getUniqueId());
        long now = System.currentTimeMillis();
        if (last != null && now - last.time < 10000 && last.at.getWorld().equals(at.getWorld())
                && (now - last.time < 2000 || last.at.getLocation().distanceSquared(at.getLocation()) < 4)) {
            return last.result;
        }
        boolean found = p.isInWater() || scan(at, (int) cfg("souls.tide.water-radius", 20), EnumSet.of(Material.WATER));
        water.put(p.getUniqueId(), new WaterScan(at, now, found));
        return found;
    }

    private boolean nearHeat(Player p) {
        if (p.getWorld().getEnvironment() == World.Environment.NETHER) return true;
        return scan(p.getLocation().getBlock(), (int) cfg("souls.flame.heat-radius", 6),
                EnumSet.of(Material.LAVA, Material.FIRE, Material.SOUL_FIRE));
    }

    /** Searches outward in shells so nearby matches return quickly. Never loads chunks. */
    private boolean scan(Block c, int radius, Set<Material> wanted) {
        World w = c.getWorld();
        for (int r = 0; r <= radius; r++) {
            for (int x = -r; x <= r; x++) for (int y = -r; y <= r; y++) {
                boolean edge = Math.abs(x) == r || Math.abs(y) == r;
                for (int z = -r; z <= r; z += (edge || r == 0) ? 1 : 2 * r) {
                    if (x * x + y * y + z * z > radius * radius) continue;
                    int bx = c.getX() + x, by = c.getY() + y, bz = c.getZ() + z;
                    if (by < w.getMinHeight() || by >= w.getMaxHeight() || !w.isChunkLoaded(bx >> 4, bz >> 4)) continue;
                    if (wanted.contains(w.getType(bx, by, bz))) return true;
                }
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- combat

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void damage(EntityDamageEvent e) {
        if (plugin.abilities.probing) return;
        var cause = e.getCause();
        double mult = 1.0;

        // Attacker bonuses
        Player attacker = e.getDamageSource().getCausingEntity() instanceof Player a && !a.equals(e.getEntity()) && !plugin.fireballs.damaging ? a : null;
        boolean melee = cause == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || cause == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK;
        boolean attack = melee || cause == EntityDamageEvent.DamageCause.PROJECTILE;
        // Soul bonuses and side effects never apply to the attacker's Soul Friends.
        boolean friendly = attacker != null && plugin.friends.isFriend(attacker.getUniqueId(), e.getEntity().getUniqueId());
        if (attacker != null) {
            Soul as = active(attacker);
            if (as == Soul.FROST && !friendly && attack && snowy(attacker)) {
                mult *= 1 + cfg("souls.frost.guard-damage-bonus", 0.02);
                trigger(attacker, as, "guard", "block.amethyst_block.resonate", 1.8f, 4000);
            }
            if (as == Soul.TUFT && melee && attacker.getInventory().getItemInMainHand().getType() == Material.MACE) {
                mult *= 1 - cfg("souls.tuft.mace-damage-reduction", 0.05);      // Maces only; swords and axes untouched
            }
        }
        if (attacker != null && !friendly && attack && active(attacker) == Soul.FLAME) {
            if (nearHeat(attacker)) mult *= 1 + cfg("souls.flame.volcanic-bonus", 0.05);
            Burn b = burns.get(e.getEntity().getUniqueId());
            if (b != null && b.attacker.equals(attacker.getUniqueId()) && e.getEntity().getFireTicks() > 0) {
                mult *= 1 + cfg("souls.flame.burning-bonus", 0.03);
            }
        }
        if (attacker != null && !friendly && cause == EntityDamageEvent.DamageCause.ENTITY_ATTACK && e.getEntity() instanceof LivingEntity) {
            PlayerData ad = plugin.data.get(attacker.getUniqueId());
            if (active(attacker) == Soul.DETERMINATION && ad.strikeArmed) {
                mult *= 1 + cfg("souls.determination.strike-bonus", 0.10) * plugin.shards.power(ad);
                ad.strikeArmed = false;
                plugin.data.save(ad);
                plugin.particles.targetHit(e.getEntity(), Soul.DETERMINATION);
            }
        }

        // Victim reductions
        if (e.getEntity() instanceof Player victim) {
            PlayerData vd = plugin.data.get(victim.getUniqueId());
            Soul s = active(victim);
            if (s == Soul.FROST) {
                if (cause == EntityDamageEvent.DamageCause.FREEZE) { e.setCancelled(true); return; }
            }
            if (s == Soul.TUFT && cause == EntityDamageEvent.DamageCause.FALL) {
                double cut = Math.max(0, Math.min(1, cfg("souls.tuft.fall-reduction", 1.0)));
                trigger(victim, s, "featherfall", "entity.parrot.fly", 1.5f, 3000);
                victim.getWorld().spawnParticle(Particle.CLOUD, victim.getLocation().add(0, 0.2, 0), 8, 0.4, 0.1, 0.4, 0.02);
                if (cut >= 1.0) { e.setCancelled(true); return; }      // no fall damage at all
                mult *= 1 - cut;                                       // one fixed multiplier, never stacks
            }
            if (s == Soul.DETERMINATION) {
                var max = victim.getAttribute(Attribute.MAX_HEALTH);
                if (max != null && victim.getHealth() < max.getValue() * 0.30) {
                    mult *= 1 - cfg("souls.determination.last-stand-reduction", 0.05);
                    trigger(victim, s, "laststand", "block.beacon.deactivate", 0.6f, 5000);
                }
            }
            if (s == Soul.WARD) {
                if (cause == EntityDamageEvent.DamageCause.PROJECTILE) {
                    mult *= 1 - cfg("souls.ward.projectile-reduction", 0.05);
                    trigger(victim, s, "guardian", "block.note_block.bell", 1.6f, 2000);
                }
                if (cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION || cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) {
                    mult *= 1 - cfg("souls.ward.explosion-reduction", 0.05);
                    trigger(victim, s, "reinforced", "block.chain.hit", 0.8f, 2000);
                }
            }
            // Protective Ward never stacks with Resistance.
            if (s == Soul.WARD && vd.wardUntil > System.currentTimeMillis() && !victim.hasPotionEffect(PotionEffectType.RESISTANCE)) {
                mult *= 1 - Math.min(0.9, cfg("souls.ward.shield-reduction", 0.15) * plugin.shards.power(vd));
                plugin.particles.passive(victim, Soul.WARD);
            }
        }
        if (mult != 1.0) e.setDamage(e.getDamage() * mult);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void after(EntityDamageEvent e) {
        if (plugin.abilities.probing) return;
        if (e.getEntity() instanceof Player hurt) Bukkit.getScheduler().runTask(plugin, () -> { if (hurt.isOnline()) checkDread(hurt); });
        if (e.getEntity() instanceof Player victim && active(victim) == Soul.DETERMINATION) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                PlayerData d = plugin.data.get(victim.getUniqueId());
                if (active(victim) != Soul.DETERMINATION || victim.isDead() || victim.getHealth() >= 10 || d.unbrokenReady > System.currentTimeMillis()) return;
                d.unbrokenReady = System.currentTimeMillis() + (long) (cfg("souls.determination.unbroken-cooldown", 60) * 1000);
                victim.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE,
                        (int) (cfg("souls.determination.unbroken-duration", 5) * 20), 0));
                plugin.data.save(d);
                plugin.particles.passive(victim, Soul.DETERMINATION);
                plugin.sounds.play(victim, "entity.warden.heartbeat", 0.8f);
            });
        }
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || !(e.getEntity() instanceof LivingEntity target)
                || !(e.getDamageSource().getCausingEntity() instanceof Player attacker) || attacker.equals(target)) return;
        if (plugin.friends.isFriend(attacker.getUniqueId(), target.getUniqueId())) return;
        Soul s = active(attacker);
        if (s == Soul.FROST && ThreadLocalRandom.current().nextDouble() < cfg("souls.frost.touch-chance", 0.05)
                && ready("touch" + target.getUniqueId(), (long) (cfg("souls.frost.touch-cooldown", 8) * 1000))) {
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,
                    (int) (cfg("souls.frost.touch-duration", 1.5) * 20), 0));
            plugin.particles.targetHit(target, s);
        }
        if (s == Soul.FLAME && ThreadLocalRandom.current().nextDouble() < cfg("souls.flame.ember-chance", 0.05)) {
            int fire = (int) (cfg("souls.flame.ember-seconds", 5) * 20);
            target.setFireTicks(Math.max(target.getFireTicks(), fire));
            burns.put(target.getUniqueId(), new Burn(attacker.getUniqueId(), System.currentTimeMillis() + fire * 50L,
                    target.hasPotionEffect(PotionEffectType.FIRE_RESISTANCE)));
            plugin.particles.targetHit(target, s);
            trigger(attacker, s, "ember", "block.fire.ambient", 1.6f, 1000);
        }
    }

    // ---------------------------------------------------------------- movement and hunger

    @EventHandler
    public void input(PlayerInputEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        if (!e.getInput().isJump()) { jumpHeld.remove(id); return; }
        if (!jumpHeld.add(id)) return;              // only a fresh press counts
        if (onGround(p)) { jumped.remove(id); return; }      // landing re-arms the extra jump
        if (active(p) != Soul.TUFT || jumped.contains(id) || p.isFlying() || p.isGliding()
                || p.isInsideVehicle() || p.isInLava() || p.isDead() || p.getGameMode() == GameMode.SPECTATOR
                || plugin.freezes.isFrozen(p) || plugin.awakening.isAwakening(p)
                || p.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING) return;
        jumped.add(id);                              // one extra jump per airborne period
        airborneBoost.add(id);
        Vector v = p.getVelocity();
        v.setY(cfg("souls.tuft.double-jump-power", 0.9));    // about as high as a Wind Charge jump
        p.setVelocity(v);
        p.setFallDistance(0);
        plugin.particles.doubleJump(p);
        plugin.sounds.play(p, "entity.bat.takeoff", 1.3f);
        plugin.sounds.play(p, "entity.parrot.fly", 1.5f);
    }

    // ---------------------------------------------------------------- Ward: Focus

    private static final Set<String> VIBRATIONS = Set.of("step", "block_place", "block_destroy", "block_open", "block_close",
            "container_open", "container_close", "projectile_launch", "projectile_land", "entity_damage", "entity_interact",
            "hit_ground", "eat", "drink", "splash", "swim", "explode", "item_interact_finish", "entity_place", "shear");

    private void give(Player p, PotionEffectType type, int ticks) {
        PotionEffect cur = p.getPotionEffect(type);
        if (cur != null && (cur.getAmplifier() > 0 || cur.getDuration() >= ticks)) return;   // never weaken an existing effect
        p.addPotionEffect(new PotionEffect(type, ticks, 0, false, true, true));
    }

    /** Sculk-sensor style: player activity within 16 blocks of a Ward player sets Focus off. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void focusDetect(GenericGameEvent e) {
        if (!(e.getEntity() instanceof Player actor) || actor.isDead()
                || actor.getGameMode() == GameMode.SPECTATOR || actor.getGameMode() == GameMode.CREATIVE) return;
        if (!VIBRATIONS.contains(e.getEvent().getKey().getKey())) return;
        Location origin = e.getLocation();
        double radius = cfg("souls.ward.focus.radius", 16);
        for (Player ward : origin.getWorld().getPlayers()) {
            if (ward.equals(actor) || ward.isDead()
                    || ward.getLocation().distanceSquared(origin) > radius * radius) continue;
            PlayerData d = plugin.data.get(ward.getUniqueId());
            if (d.soul != Soul.WARD || active(ward) != Soul.WARD) continue;
            // Friends never trigger Focus, and the cooldown is checked (and started) before anything happens,
            // so several vibrations in the same tick cannot activate it twice.
            if (plugin.friends.isFriend(ward.getUniqueId(), actor.getUniqueId())) continue;
            if (d.focusReady > System.currentTimeMillis()) continue;
            focus(ward, d, origin, radius);
        }
    }

    private void focus(Player ward, PlayerData d, Location origin, double radius) {
        d.focusReady = System.currentTimeMillis() + (long) (cfg("souls.ward.focus.cooldown", 30) * 1000);
        plugin.data.save(d);
        int ticks = (int) (cfg("souls.ward.focus.seconds", 3) * 20);
        // Vibration from where the activity happened, travelling to the Ward player: shows origin and direction.
        int travel = (int) Math.max(6, Math.min(40, origin.distance(ward.getLocation()) * 1.5));
        origin.getWorld().spawnParticle(Particle.VIBRATION, origin, 1, 0, 0, 0, 0,
                new Vibration(new Vibration.Destination.EntityDestination(ward), travel));
        ward.getWorld().playSound(ward.getLocation(), "minecraft:block.respawn_anchor.charge", SoundCategory.PLAYERS, 1.0f, 1.0f);
        give(ward, PotionEffectType.BLINDNESS, ticks);          // the user is blinded even when nobody else is near
        ward.sendActionBar(Text.of("&b&lFocus &7senses movement nearby."));
        for (Player other : ward.getWorld().getPlayers()) {
            if (other.equals(ward) || other.isDead() || other.getGameMode() == GameMode.SPECTATOR
                    || other.getGameMode() == GameMode.CREATIVE || !ward.canSee(other)
                    || other.getLocation().distanceSquared(ward.getLocation()) > radius * radius
                    || plugin.friends.isFriend(ward.getUniqueId(), other.getUniqueId())) continue;
            give(other, PotionEffectType.BLINDNESS, ticks);
            plugin.glow.apply(other, "focus", net.kyori.adventure.text.format.NamedTextColor.AQUA, ticks);   // light blue
        }
    }

    // ---------------------------------------------------------------- Tuft: Wind Burst II on every Mace

    private static boolean unenchanted(ItemStack item) {
        return item != null && item.getType() == Material.MACE && item.getEnchantmentLevel(Enchantment.WIND_BURST) < 2;
    }

    /** Sets (never adds) Wind Burst to level 2 on every Mace carried, so it can never be applied twice. */
    void enchantMaces(Player p) {
        if (active(p) != Soul.TUFT) return;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (!unenchanted(item)) continue;
            ItemStack fixed = item.clone();
            fixed.addUnsafeEnchantment(Enchantment.WIND_BURST, 2);     // other enchantments are untouched
            inv.setItem(i, fixed);
        }
        ItemStack cursor = p.getItemOnCursor();
        if (unenchanted(cursor)) {
            ItemStack fixed = cursor.clone();
            fixed.addUnsafeEnchantment(Enchantment.WIND_BURST, 2);
            p.setItemOnCursor(fixed);
        }
    }

    private void soonEnchant(Player p) {
        Bukkit.getScheduler().runTask(plugin, () -> { if (p.isOnline()) enchantMaces(p); });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void maceFromGround(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && e.getItem().getItemStack().getType() == Material.MACE) soonEnchant(p);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void maceFromCrafting(CraftItemEvent e) {
        if (e.getWhoClicked() instanceof Player p && e.getRecipe().getResult().getType() == Material.MACE) soonEnchant(p);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void maceFromInventory(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if ((e.getCurrentItem() != null && e.getCurrentItem().getType() == Material.MACE)
                || e.getCursor().getType() == Material.MACE) soonEnchant(p);     // trades, chests, creative menu, commands
    }

    @EventHandler(ignoreCancelled = true)
    public void sprint(PlayerToggleSprintEvent e) {
        Bukkit.getScheduler().runTask(plugin, () -> { if (e.getPlayer().isOnline()) refresh(e.getPlayer()); });
    }

    @EventHandler(ignoreCancelled = true)
    public void food(FoodLevelChangeEvent e) {
        if (!(e.getEntity() instanceof Player p) || active(p) != Soul.LIFE) return;
        int gain = e.getFoodLevel() - p.getFoodLevel();
        if (gain <= 0) return;
        PlayerData d = plugin.data.get(p.getUniqueId());
        d.hungerCarry += gain * cfg("souls.life.natural-recovery-bonus", 0.05);
        int extra = (int) d.hungerCarry;
        if (extra > 0) {
            d.hungerCarry -= extra;
            e.setFoodLevel(Math.min(20, e.getFoodLevel() + extra));
        }
        trigger(p, Soul.LIFE, "recovery", "block.moss.place", 1.3f, 5000);
    }

    // ---------------------------------------------------------------- session handling

    @EventHandler
    public void join(PlayerJoinEvent e) { plugin.join(e.getPlayer()); }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        plugin.awakening.abort(p);
        plugin.glow.remove(p);
        clear(p);
        plugin.abilities.forget(p.getUniqueId());
        plugin.awakening.forget(p.getUniqueId());
        plugin.shards.forget(p.getUniqueId());
        plugin.data.unload(p.getUniqueId());
    }

    @EventHandler
    public void respawn(PlayerPostRespawnEvent e) {
        PlayerData d = plugin.data.get(e.getPlayer().getUniqueId());
        d.surgeLeft = 0;
        d.wardUntil = 0;
        plugin.join(e.getPlayer());
    }

    @EventHandler
    public void world(PlayerChangedWorldEvent e) {
        water.remove(e.getPlayer().getUniqueId());
        refresh(e.getPlayer());
    }
}
