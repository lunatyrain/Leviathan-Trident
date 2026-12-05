package dev.leviathan;

import dev.leviathan.CooldownManager.Ability;
import dev.leviathan.Settings.Trigger;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class AbilityListener implements Listener {

    private static final Particle.DustOptions TRAIL_DUST = new Particle.DustOptions(Color.fromRGB(0, 230, 255), 1.4f);
    private static final float BODY_SCALE = 1.9f;
    private static final float TRAIL_SCALE = 3.4f;
    private static final double TRAIL_OFFSET = 2.6;
    /** Orbiting water swooshes around the flying trident. */
    private static final int SWOOSH_ARMS = 3;
    private static final float SWOOSH_HEIGHT = 2.1f;   // blocks (plane height; the crescent orbits ~0.5 blocks out)
    private static final float SWOOSH_LENGTH = 4.2f;   // blocks along the flight axis (texture is 2:1)
    private static final double SWOOSH_OFFSET = 0.9;   // centre sits this far behind the trident
    private static final float SWOOSH_SPIN = (float) Math.toRadians(65.0); // radians per tick

    private final LeviathanPlugin plugin;
    /** Marks a thrown trident entity as a Leviathan throw. */
    private final NamespacedKey thrownKey;
    /** Marks a thrown trident entity whose impact becomes a Whirlpool. */
    private final NamespacedKey armedKey;
    private final Map<UUID, Long> fallImmunity = new HashMap<>();
    private final Set<TrailTask> trailTasks = new HashSet<>();
    private final Map<UUID, FlightTask> flights = new HashMap<>();

    public AbilityListener(LeviathanPlugin plugin) {
        this.plugin = plugin;
        this.thrownKey = new NamespacedKey(plugin, "leviathan_thrown");
        this.armedKey = new NamespacedKey(plugin, "whirlpool_armed");
    }

    // ───────────────────────── Throw ─────────────────────────

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof Trident trident)) return;
        if (!(trident.getShooter() instanceof Player player)) return;
        ItemStack original = trident.getItemStack();
        if (!plugin.items().isLeviathan(original)) return;
        if (!player.hasPermission("leviathan.use")) return;

        Settings s = plugin.settings();
        CooldownManager cd = plugin.cooldowns();
        UUID id = player.getUniqueId();
        PersistentDataContainer pdc = trident.getPersistentDataContainer();
        pdc.set(thrownKey, PersistentDataType.BYTE, (byte) 1);

        if (cd.isReady(id, Ability.WHIRLPOOL)) {
            cd.start(id, Ability.WHIRLPOOL, s.whirlpoolCooldownMs());
            pdc.set(armedKey, PersistentDataType.BYTE, (byte) 1);
        }
        if (!s.infiniteThrow) return;

        // Infinity behaviour: nothing to pick up, and the item goes straight back into the throwing hand.
        trident.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        boolean visual = s.customThrownVisual;
        if (visual) trident.setVisibleByDefault(false); // the server resource pack shows the custom model instead

        EquipmentSlot hand = player.getHandRaised() == EquipmentSlot.OFF_HAND ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
        boolean creative = player.getGameMode() == GameMode.CREATIVE;

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!creative && player.isOnline() && !player.isDead()) {
                ItemStack now = player.getInventory().getItem(hand);
                if (now == null || now.getType().isAir()) {
                    player.getInventory().setItem(hand, original); // vanilla consumed it: put it back
                    player.updateInventory();
                }
            }
            if (!trident.isValid()) return;
            if (visual) {
                if (trident.getPersistentDataContainer().has(thrownKey, PersistentDataType.BYTE)) {
                    flights.put(trident.getUniqueId(), new FlightTask(trident, s));
                }
            }
            if (trident.getPersistentDataContainer().has(thrownKey, PersistentDataType.BYTE)) {
                scheduleDespawn(trident, s);
            }
        });
    }

    /** Safety net for throws that never hit anything (flew into the void / unloaded chunks). */
    private void scheduleDespawn(Trident trident, Settings s) {
        long ticks = (long) (s.maxFlightSeconds * 20.0);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (trident.isValid() && trident.getPersistentDataContainer().has(thrownKey, PersistentDataType.BYTE)) {
                FlightTask ft = flights.remove(trident.getUniqueId());
                if (ft != null) ft.stop();
                trident.remove();
            }
        }, ticks);
    }

    @EventHandler(ignoreCancelled = true)
    public void onHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof Trident trident)) return;
        PersistentDataContainer pdc = trident.getPersistentDataContainer();
        if (!pdc.has(thrownKey, PersistentDataType.BYTE)) return;
        boolean armed = pdc.has(armedKey, PersistentDataType.BYTE);
        pdc.remove(thrownKey);
        pdc.remove(armedKey);

        Settings s = plugin.settings();
        UUID ownerId = trident.getShooter() instanceof Player p ? p.getUniqueId() : null;
        Location raw = impactLocation(event, trident);
        Location ground = groundPoint(raw);

        FlightTask flight = flights.remove(trident.getUniqueId());
        if (flight != null) flight.finishAt(raw);

        tidalImpact(ground, ownerId, event.getHitEntity());
        if (armed) plugin.whirlpools().start(ground, ownerId);

        if (s.infiniteThrow) {
            // Next tick: the hit (damage, channeling, ...) is still being processed this tick.
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (trident.isValid()) trident.remove();
            });
        }
    }

    private Location impactLocation(ProjectileHitEvent event, Trident trident) {
        Entity hitEntity = event.getHitEntity();
        if (hitEntity != null) return hitEntity.getLocation().add(0, hitEntity.getHeight() * 0.5, 0);
        Block block = event.getHitBlock();
        if (block != null) {
            BlockFace face = event.getHitBlockFace();
            Location loc = block.getLocation().add(0.5, 0.5, 0.5);
            if (face != null) loc.add(face.getDirection().multiply(0.6));
            return loc;
        }
        return trident.getLocation();
    }

    /** Drops an impact point onto the floor beneath it so ripples and whirlpools lie on the ground. */
    private Location groundPoint(Location from) {
        World world = from.getWorld();
        if (world == null) return from;
        RayTraceResult r = world.rayTraceBlocks(from.clone().add(0, 0.3, 0), new Vector(0, -1, 0), 8.0,
                FluidCollisionMode.NEVER, true);
        if (r == null) return from.clone();
        return r.getHitPosition().toLocation(world).add(0, 0.05, 0);
    }

    /** Every Leviathan throw: a real shockwave that damages, shoves, soaks and slows enemies. */
    private void tidalImpact(Location at, UUID ownerId, Entity directHit) {
        Settings s = plugin.settings();
        World world = at.getWorld();
        if (world == null) return;

        float diameter = (float) (s.impactRadius * 2.0);
        plugin.fx().ripple(at.clone().add(0, 0.03, 0), diameter, 10);
        // Triple-claw water slash, rooted on the ground at the impact point.
        plugin.fx().slash(at.clone().add(0, 0.02, 0), (float) Math.max(3.5, s.impactRadius * 1.9));

        world.playSound(at, Sound.ITEM_TRIDENT_HIT_GROUND, SoundCategory.PLAYERS, 1.6f, 0.8f);
        world.playSound(at, Sound.ENTITY_GENERIC_SPLASH, SoundCategory.PLAYERS, 1.4f, 0.9f);
        world.spawnParticle(Particle.SPLASH, at.clone().add(0, 0.4, 0), 30, 0.8, 0.3, 0.8, 0.2);
        world.spawnParticle(Particle.BUBBLE_POP, at.clone().add(0, 0.6, 0), 10, 0.6, 0.4, 0.6, 0.02);

        Player owner = ownerId == null ? null : Bukkit.getPlayer(ownerId);
        double r = s.impactRadius;
        for (Entity e : new ArrayList<>(world.getNearbyEntities(at, r, r, r,
                en -> Targets.isEnemy(en, ownerId, s.impactAffectPassive)))) {
            LivingEntity le = (LivingEntity) e;
            Location mid = le.getLocation().add(0, le.getHeight() * 0.5, 0);
            double dist = mid.distance(at);
            if (dist > r) continue;
            double falloff = 1.0 - 0.5 * (dist / r);

            if (s.impactDamage > 0 && !le.equals(directHit)) {
                le.damage(s.impactDamage * falloff, owner);
            }
            if (!le.isValid() || le.isDead()) continue;

            Vector kb = le.getLocation().toVector().subtract(at.toVector());
            kb.setY(0);
            if (kb.lengthSquared() > 1.0E-4) {
                kb.normalize().multiply(s.impactKnockback * falloff);
            } else {
                kb = new Vector(0, 0, 0);
            }
            kb.setY(0.35);
            Vector v = le.getVelocity().add(kb);
            if (Double.isFinite(v.getX()) && Double.isFinite(v.getY()) && Double.isFinite(v.getZ())) {
                le.setVelocity(v);
            }
            if (s.impactSlowSeconds > 0) {
                le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,
                        (int) (s.impactSlowSeconds * 20.0), 0, false, true, true));
            }
            le.setFireTicks(0); // soaked
        }
    }

    /** Follows a flying trident with the Leviathan model and a water streak. */
    private final class FlightTask extends BukkitRunnable {
        private final Trident trident;
        private final ItemDisplay body;
        private final ItemDisplay trail;
        private final ItemDisplay[] swoosh = new ItemDisplay[SWOOSH_ARMS];
        private final boolean reverse;
        private Vector dir;
        private float spin = 0f;
        private boolean done = false;

        FlightTask(Trident trident, Settings s) {
            this.trident = trident;
            this.reverse = s.reverseThrownModel;
            Vector v = trident.getVelocity();
            this.dir = v.lengthSquared() > 1.0E-4 ? v.clone().normalize() : new Vector(0, 0, 1);
            Location loc = trident.getLocation();
            this.body = plugin.fx().spawn(orient(loc, dir), "thrown", Display.Billboard.FIXED,
                    BODY_SCALE, BODY_SCALE, BODY_SCALE, new Quaternionf());
            this.trail = plugin.fx().spawn(orient(loc.clone().subtract(dir.clone().multiply(TRAIL_OFFSET)), dir),
                    "streak", Display.Billboard.FIXED, TRAIL_SCALE, TRAIL_SCALE, TRAIL_SCALE, new Quaternionf());
            body.setTeleportDuration(1);
            trail.setTeleportDuration(1);
            for (int i = 0; i < SWOOSH_ARMS; i++) {
                swoosh[i] = plugin.fx().spawn(orient(swooshAnchor(loc), dir), "swoosh", Display.Billboard.FIXED,
                        1f, SWOOSH_HEIGHT, SWOOSH_LENGTH, armRotation(i));
                swoosh[i].setTeleportDuration(1);
            }
            runTaskTimer(plugin, 1L, 1L);
        }

        /** Centre of the swooshes for a trident at {@code base}: a little behind it, along the flight axis. */
        private Location swooshAnchor(Location base) {
            return base.clone().subtract(dir.clone().multiply(SWOOSH_OFFSET));
        }

        /** Rotation about the flight axis (model Z): evenly spaced arms, all advanced by the current spin. */
        private Quaternionf armRotation(int arm) {
            return new Quaternionf().rotateZ(spin + arm * (float) (2.0 * Math.PI / SWOOSH_ARMS));
        }

        private void spinSwooshes(Location trident) {
            spin += SWOOSH_SPIN;
            for (int i = 0; i < SWOOSH_ARMS; i++) {
                swoosh[i].teleport(orient(swooshAnchor(trident), dir));
                plugin.fx().transform(swoosh[i], armRotation(i), 1f, SWOOSH_HEIGHT, SWOOSH_LENGTH, 1);
            }
        }

        private Location orient(Location base, Vector direction) {
            Location l = base.clone();
            l.setDirection(reverse ? direction.clone().multiply(-1) : direction);
            return l;
        }

        @Override
        public void run() {
            if (done) return;
            if (!trident.isValid()) {
                stop();
                return;
            }
            Vector v = trident.getVelocity();
            if (v.lengthSquared() > 1.0E-4) dir = v.clone().normalize();
            // Aim one tick ahead so the 1-tick interpolation lands exactly where the trident will be.
            Location next = trident.getLocation().add(v);
            body.teleport(orient(next, dir));
            trail.teleport(orient(next.clone().subtract(dir.clone().multiply(TRAIL_OFFSET)), dir));
            spinSwooshes(next);
            // Small bubble trail.
            trident.getWorld().spawnParticle(Particle.BUBBLE, trident.getLocation(), 2, 0.1, 0.1, 0.1, 0.0);
        }

        void finishAt(Location impact) {
            if (done) return;
            done = true;
            cancel();
            body.teleport(orient(impact, dir));
            trail.teleport(orient(impact.clone().subtract(dir.clone().multiply(TRAIL_OFFSET)), dir));
            for (ItemDisplay sw : swoosh) {
                sw.teleport(orient(swooshAnchor(impact), dir));
                plugin.fx().removeLater(sw, 2L);
            }
            plugin.fx().removeLater(body, 2L);
            plugin.fx().removeLater(trail, 3L);
        }

        void stop() {
            if (done) return;
            done = true;
            flights.remove(trident.getUniqueId());
            if (!isCancelled()) cancel();
            plugin.fx().remove(body);
            plugin.fx().remove(trail);
            for (ItemDisplay sw : swoosh) plugin.fx().remove(sw);
        }
    }

    // ───────────────────────── Abyssal Surge (dash) ─────────────────────────

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        Trigger trigger = plugin.settings().trigger;
        if (trigger == Trigger.SWAP_HAND) return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        if (!player.isSneaking() || player.isHandRaised()) return; // never interrupt a normal throw wind-up
        if (!plugin.items().isLeviathan(player.getInventory().getItemInMainHand())) return;

        // Sneaking + right-click with the Leviathan always means "dash", so it can never start a throw.
        event.setCancelled(true);
        tryDash(player);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        Trigger trigger = plugin.settings().trigger;
        if (trigger == Trigger.SNEAK_RIGHT_CLICK) return;
        // getOffHandItem() is the item that was in the main hand.
        if (!plugin.items().isLeviathan(event.getOffHandItem())) return;

        event.setCancelled(true);
        tryDash(event.getPlayer());
    }

    private void tryDash(Player player) {
        if (player.isDead() || player.isInsideVehicle() || !player.hasPermission("leviathan.use")) return;

        Settings s = plugin.settings();
        CooldownManager cd = plugin.cooldowns();
        UUID id = player.getUniqueId();
        if (!cd.isReady(id, Ability.SURGE)) return;
        cd.start(id, Ability.SURGE, s.surgeCooldownMs());

        Vector dir = player.getLocation().getDirection().normalize().multiply(s.surgeVelocity);
        if (player.isOnGround() && dir.getY() < s.surgeGroundBoost) {
            dir.setY(s.surgeGroundBoost);
        }
        player.setVelocity(dir);
        player.setFallDistance(0f);

        if (s.surgeFallImmunity > 0) {
            fallImmunity.put(id, System.currentTimeMillis() + (long) (s.surgeFallImmunity * 1000.0));
        }

        Location loc = player.getLocation();
        player.getWorld().playSound(loc, Sound.ITEM_TRIDENT_RIPTIDE_3, SoundCategory.PLAYERS, 2.0f, 1.0f);
        plugin.fx().burst(loc.clone().add(0, 1.0, 0), 2.6f, 6);
        plugin.fx().ripple(loc.clone().add(0, 0.05, 0), 5.0f, 8);

        int ticks = (int) Math.ceil(s.surgeTrail * 20.0);
        if (ticks > 0) {
            TrailTask task = new TrailTask(player, ticks);
            trailTasks.add(task);
            task.runTaskTimer(plugin, 0L, 1L);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFallDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!(event.getEntity() instanceof Player player)) return;
        Long until = fallImmunity.get(player.getUniqueId());
        if (until == null) return;
        if (System.currentTimeMillis() <= until) {
            event.setCancelled(true);
        } else {
            fallImmunity.remove(player.getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        fallImmunity.remove(id);
        plugin.cooldowns().purge(id);
    }

    public void shutdown() {
        for (FlightTask ft : new ArrayList<>(flights.values())) {
            Trident t = ft.trident;
            ft.stop();
            if (plugin.settings().infiniteThrow && t.isValid()) t.remove();
        }
        flights.clear();
        for (TrailTask task : new HashSet<>(trailTasks)) task.stop();
        trailTasks.clear();
        fallImmunity.clear();
    }

    private final class TrailTask extends BukkitRunnable {
        private final Player player;
        private int remaining;

        TrailTask(Player player, int ticks) {
            this.player = player;
            this.remaining = ticks;
        }

        @Override
        public void run() {
            if (!player.isOnline() || player.isDead() || remaining-- <= 0) {
                stop();
                return;
            }
            Location loc = player.getLocation().add(0, 0.9, 0);
            World world = loc.getWorld();
            if (world == null) {
                stop();
                return;
            }
            world.spawnParticle(Particle.BUBBLE_POP, loc, 5, 0.3, 0.4, 0.3, 0.01);
            world.spawnParticle(Particle.SPLASH, loc, 8, 0.3, 0.3, 0.3, 0.1);
            world.spawnParticle(Particle.DUST, loc, 6, 0.25, 0.35, 0.25, 0.0, TRAIL_DUST);
            if (remaining % 4 == 0) plugin.fx().burst(loc, 1.6f, 4);
        }

        void stop() {
            trailTasks.remove(this);
            if (!isCancelled()) cancel();
        }
    }
}
