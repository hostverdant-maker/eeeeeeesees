package com.soulssmp;

import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * The Soul awakening.
 *
 * 1. Every Soul appears around the player in a circle, each in its own colour, and they orbit.
 * 2. One Soul is selected: the others burst away one by one while the chosen one spirals in.
 * 3. When it reaches the player the selection is confirmed (this is the only moment ownership changes).
 * 4. The player floats slowly to the ground, then gets 1s Blindness and 3s coloured Glowing.
 *
 * The Souls floating around are purely visual displays. They are never items and grant nothing.
 */
final class AwakeningManager implements Listener {
    private static final class Session {
        final Soul selected;
        final Map<Soul, ItemDisplay> orbs = new EnumMap<>(Soul.class);
        BukkitRunnable task;
        Session(Soul selected) { this.selected = selected; }
        void removeOrbs() {
            for (Entity e : orbs.values()) e.remove();
            orbs.clear();
        }
    }

    private final SoulsPlugin plugin;
    private final File file;
    private boolean started;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, Long> fallImmune = new HashMap<>();
    private final List<Soul> bag = new ArrayList<>();

    AwakeningManager(SoulsPlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "state.yml");
        started = YamlConfiguration.loadConfiguration(file).getBoolean("awakening-started");
    }

    boolean started() { return started; }

    boolean isAwakening(Player p) { return sessions.containsKey(p.getUniqueId()); }

    private double cfg(String path, double def) { return plugin.getConfig().getDouble("awakening." + path, def); }

    /** /soulstart. Returns how many awakenings began. */
    int startEvent() {
        if (!started) {
            started = true;
            YamlConfiguration y = new YamlConfiguration();
            y.set("awakening-started", true);
            try {
                y.save(file);
            } catch (IOException e) {
                plugin.getLogger().severe("Could not save state.yml: " + e.getMessage());
            }
        }
        int count = 0;
        for (Player p : Bukkit.getOnlinePlayers()) if (begin(p)) count++;
        return count;
    }

    /** Draws from a shuffled set of all eight, so a group does not end up with one Soul. */
    private Soul draw() {
        if (bag.isEmpty()) {
            bag.addAll(Arrays.asList(Soul.values()));
            Collections.shuffle(bag);
        }
        return bag.remove(bag.size() - 1);
    }

    private static Transformation scaled(float scale) {
        return new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(scale, scale, scale), new AxisAngle4f());
    }

    boolean begin(Player p) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (!started || d.awakened || !p.isOnline() || p.isDead() || isAwakening(p)
                || p.getGameMode() == GameMode.SPECTATOR) return false;
        // The result is decided and remembered now, so leaving cannot reroll it. It only becomes the
        // player's Soul (d.soul) when the selection is confirmed at the end of the animation.
        Soul chosen = d.soul != null ? d.soul : d.pendingSoul != null ? d.pendingSoul : draw();
        d.pendingSoul = chosen;
        plugin.energy.init(d);
        if (p.isInsideVehicle()) p.leaveVehicle();
        d.floating = true;
        d.flightBefore = p.getAllowFlight();
        plugin.data.save(d);

        Location start = p.getLocation();
        double height = cfg("float-height", 3);
        double room = 0;       // do not push the player into a ceiling
        while (room < height && start.clone().add(0, 2 + room, 0).getBlock().isPassable()) room += 0.5;
        Location anchor = start.clone().add(0, Math.min(room, height), 0);

        p.setGravity(false);
        p.setAllowFlight(true);     // prevents the "flying is not enabled" kick
        p.setFallDistance(0);

        Session session = new Session(chosen);
        sessions.put(p.getUniqueId(), session);
        Soul[] all = Soul.values();
        double radius = cfg("orbit-radius", 2.6);
        for (int i = 0; i < all.length; i++) {
            Soul s = all[i];
            double a = Math.PI * 2 * i / all.length;
            Location at = start.clone().add(Math.cos(a) * radius, 1.0, Math.sin(a) * radius);
            ItemDisplay orb = p.getWorld().spawn(at, ItemDisplay.class, display -> {
                display.setItemStack(plugin.items.guiIcon(s));
                display.setPersistent(false);                       // never saved: a crash cannot leave one behind
                display.setTeleportDuration(2);
                display.setBrightness(new Display.Brightness(15, 15));
                display.setBillboard(Display.Billboard.CENTER);
                display.setGlowing(true);
                display.setGlowColorOverride(s.main);               // exact colour, no scoreboard team needed
                display.setTransformation(scaled(0.05f));
            });
            session.orbs.put(s, orb);
        }
        plugin.sounds.play(p, "block.beacon.activate", 1.4f, 0.8f);

        final int orbitTicks = Math.max(40, (int) (cfg("orbit-seconds", 5) * 20));
        final int selectTicks = Math.max(40, (int) (cfg("select-seconds", 3.5) * 20));
        final double maxDescent = cfg("descent-speed", 0.07);
        final Soul selected = chosen;

        session.task = new BukkitRunnable() {
            int t;
            double angle;
            int phase;                 // 0 orbit, 1 selection, 2 floating down
            int phaseStart;
            double groundY;
            final List<Soul> leaving = new ArrayList<>();
            final Map<Soul, Integer> leaveAt = new EnumMap<>(Soul.class);

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead() || !p.getWorld().equals(anchor.getWorld()) || sessions.get(p.getUniqueId()) != session) {
                    abort(p);
                    return;
                }
                t++;
                p.setFallDistance(0);
                if (t == 1) for (ItemDisplay orb : session.orbs.values()) {
                    orb.setInterpolationDelay(0);
                    orb.setInterpolationDuration(20);
                    orb.setTransformation(scaled(0.85f));           // grows in smoothly
                }
                if (phase < 2) hold();
                Location center = p.getLocation().add(0, 1.0, 0);
                angle += 0.03 + 0.07 * Math.min(1.0, t / 40.0);    // spins up, then keeps a steady pace

                if (phase == 0) {
                    orbit(center);
                    if (t % 20 == 0) plugin.sounds.play(p, "block.amethyst_block.chime", 0.6f + 0.5f * t / orbitTicks, 0.7f);
                    if (t >= orbitTicks) startSelection();
                } else if (phase == 1) {
                    select(center);
                } else {
                    floatDown();
                }
            }

            private void hold() {
                Vector pull = anchor.toVector().subtract(p.getLocation().toVector()).multiply(0.2);
                if (pull.length() > 0.18) pull.normalize().multiply(0.18);
                p.setVelocity(pull);
            }

            private Location position(Soul s, Location center, double r, double lift) {
                double a = angle + Math.PI * 2 * s.ordinal() / Soul.values().length;
                return center.clone().add(Math.cos(a) * r, lift + 0.18 * Math.sin(t * 0.09 + s.ordinal()), Math.sin(a) * r);
            }

            private void orbit(Location center) {
                for (var entry : session.orbs.entrySet()) {
                    Location at = position(entry.getKey(), center, radius, 0.2);
                    entry.getValue().teleport(at);
                    if ((t + entry.getKey().ordinal()) % 2 == 0) plugin.particles.soulOrb(at, entry.getKey(), t, false);
                }
            }

            private void startSelection() {
                phase = 1;
                phaseStart = t;
                for (Soul s : Soul.values()) if (s != selected) leaving.add(s);
                Collections.shuffle(leaving);
                double window = selectTicks * 0.55;                 // the others are all gone by 55% of the phase
                for (int i = 0; i < leaving.size(); i++) leaveAt.put(leaving.get(i), phaseStart + 8 + (int) (window * i / leaving.size()));
                ItemDisplay chosenOrb = session.orbs.get(selected);
                if (chosenOrb != null) {
                    chosenOrb.setInterpolationDelay(0);
                    chosenOrb.setInterpolationDuration(selectTicks);
                    chosenOrb.setTransformation(scaled(1.7f));      // swells as it approaches
                }
                plugin.sounds.play(p, "block.respawn_anchor.charge", 0.8f, 0.9f);
            }

            private void select(Location center) {
                double q = Math.min(1.0, (double) (t - phaseStart) / selectTicks);
                for (Iterator<Map.Entry<Soul, ItemDisplay>> it = session.orbs.entrySet().iterator(); it.hasNext(); ) {
                    var entry = it.next();
                    Soul s = entry.getKey();
                    ItemDisplay orb = entry.getValue();
                    if (s == selected) continue;
                    Integer when = leaveAt.get(s);
                    if (when != null && t >= when) {
                        Location at = orb.getLocation();
                        plugin.particles.vanish(at, s);
                        plugin.sounds.at(at, "block.amethyst_block.break", 0.7f + 0.15f * (s.ordinal() % 4), 0.7f);
                        orb.remove();
                        it.remove();
                        continue;
                    }
                    Location at = position(s, center, radius, 0.2);
                    orb.teleport(at);
                    if ((t + s.ordinal()) % 2 == 0) plugin.particles.soulOrb(at, s, t, false);
                }
                ItemDisplay chosenOrb = session.orbs.get(selected);
                if (chosenOrb != null) {
                    double r = radius * (1 - q * q);                // spirals in and slows near the end
                    Location at = position(selected, center, r, 0.2 * (1 - q));
                    chosenOrb.teleport(at);
                    plugin.particles.soulOrb(at, selected, t, true);
                    if ((t - phaseStart) % 4 == 0) {
                        chosenOrb.setGlowColorOverride(((t - phaseStart) / 4) % 2 == 0 ? selected.light : selected.main);
                    }
                    if ((t - phaseStart) % 10 == 0) plugin.sounds.play(p, "block.amethyst_block.resonate", 0.7f + (float) q, 0.6f);
                }
                if (q >= 1.0) {
                    // The selected Soul reached the player: the choice is now final.
                    session.removeOrbs();
                    confirm(p, selected);
                    phase = 2;
                    phaseStart = t;
                    RayTraceResult ground = p.getWorld().rayTraceBlocks(p.getLocation(), new Vector(0, -1, 0), 128,
                            FluidCollisionMode.NEVER, true);
                    groundY = ground != null ? ground.getHitPosition().getY() : start.getY();
                }
            }

            private void floatDown() {
                Location loc = p.getLocation();
                double above = loc.getY() - groundY;
                double speed = Math.max(0.035, Math.min(maxDescent, above * 0.05));   // eases out near the ground
                Vector v = new Vector((anchor.getX() - loc.getX()) * 0.2, -speed, (anchor.getZ() - loc.getZ()) * 0.2);
                if (Math.hypot(v.getX(), v.getZ()) > 0.1) {
                    double scale = 0.1 / Math.hypot(v.getX(), v.getZ());
                    v.setX(v.getX() * scale);
                    v.setZ(v.getZ() * scale);
                }
                p.setVelocity(v);
                int elapsed = t - phaseStart;
                if (elapsed % 2 == 0) plugin.particles.descent(loc, selected, elapsed);
                if (elapsed % 14 == 0) plugin.sounds.play(p, "block.amethyst_block.chime", 1.3f - Math.min(0.5f, elapsed / 200f), 0.35f);
                boolean landed = above <= 0.2 || (elapsed > 6 && p.isOnGround());
                if (landed || elapsed > 300) {            // the cap stops a stuck animation from floating forever
                    cancel();
                    land(p, selected);
                }
            }
        };
        session.task.runTaskTimer(plugin, 1L, 1L);
        return true;
    }

    /** Ownership changes here and nowhere else. */
    private void confirm(Player p, Soul selected) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        d.soul = selected;
        d.pendingSoul = null;
        d.awakened = true;
        plugin.particles.absorb(p, selected);
        plugin.sounds.play(p, "block.respawn_anchor.charge", 1.5f, 0.8f);
        plugin.sounds.play(p, "entity.player.levelup", 1.3f, 0.6f);
        if (!d.rewarded) {
            d.rewarded = true;          // saved before handing anything out
            plugin.data.save(d);
            for (int i = 0; i < 3; i++) {
                for (ItemStack left : p.getInventory().addItem(plugin.items.issueShard(p.getUniqueId())).values()) {
                    p.getWorld().dropItem(p.getLocation(), left).setOwner(p.getUniqueId());
                }
            }
        }
        plugin.data.save(d);
        plugin.items.sync(p);
        p.sendMessage(Text.of("&7Your Soul has bonded with you: " + selected.display));
    }

    /** The player is on the ground: restore everything, then the final effects. */
    private void land(Player p, Soul selected) {
        stop(p);
        plugin.passives.refresh(p);
        plugin.particles.landing(p.getLocation(), selected);
        plugin.sounds.play(p, "block.amethyst_block.resonate", 1.0f, 0.8f);
        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 20, 0, false, false, false));   // exactly 1 second
        plugin.glow.apply(p, selected, 60);                                                             // exactly 3 seconds
    }

    /** Ends the animation and restores movement. Safe to call when nothing is running. */
    private void stop(Player p) {
        Session session = sessions.remove(p.getUniqueId());
        if (session != null) {
            if (session.task != null) session.task.cancel();
            session.removeOrbs();
        }
        restore(p);
    }

    /** Also used on join, in case the server stopped during an animation. */
    void restore(Player p) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (!d.floating) return;
        d.floating = false;
        p.setGravity(true);
        boolean creative = p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR;
        p.setAllowFlight(creative || d.flightBefore);
        if (!p.getAllowFlight()) p.setFlying(false);
        p.setVelocity(new Vector());
        p.setFallDistance(0);
        fallImmune.put(p.getUniqueId(), System.currentTimeMillis() + 6000);
        plugin.data.save(d);
    }

    /** Disconnect or death: the Soul stays pending and the sequence replays later. */
    void abort(Player p) { if (isAwakening(p)) stop(p); }

    /** Plugin disable: no display or task may outlive the plugin. */
    void abortAll() {
        for (UUID id : new ArrayList<>(sessions.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) abort(p);
            else {
                Session s = sessions.remove(id);
                if (s != null) { if (s.task != null) s.task.cancel(); s.removeOrbs(); }
            }
        }
    }

    void forget(UUID id) { fallImmune.remove(id); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void protect(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (isAwakening(p) && plugin.getConfig().getBoolean("awakening.invulnerable", true)) e.setCancelled(true);
        else if (e.getCause() == EntityDamageEvent.DamageCause.FALL
                && (isAwakening(p) || fallImmune.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis())) {
            e.setCancelled(true);
        }
    }
}
