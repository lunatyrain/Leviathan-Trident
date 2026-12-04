package dev.leviathan;

import dev.leviathan.CooldownManager.Ability;
import dev.leviathan.Settings.ReturnMode;
import dev.leviathan.Settings.Trigger;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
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
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class AbilityListener implements Listener {

    private static final Particle.DustOptions TRAIL_DUST = new Particle.DustOptions(Color.fromRGB(0, 230, 255), 1.4f);

    private final LeviathanPlugin plugin;
    /** Marks a thrown trident entity as "whirlpool armed". */
    private final NamespacedKey armedKey;
    private final Map<UUID, Long> fallImmunity = new HashMap<>();
    private final Set<TrailTask> trailTasks = new HashSet<>();

    public AbilityListener(LeviathanPlugin plugin) {
        this.plugin = plugin;
        this.armedKey = new NamespacedKey(plugin, "whirlpool_armed");
    }

    // ───────────────────────── Whirlpool (throw) ─────────────────────────

    @EventHandler(ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof Trident trident)) return;
        if (!(trident.getShooter() instanceof Player player)) return;
        if (!plugin.items().isLeviathan(trident.getItemStack())) return;
        if (!player.hasPermission("leviathan.use")) return;

        CooldownManager cd = plugin.cooldowns();
        UUID id = player.getUniqueId();
        if (!cd.isReady(id, Ability.WHIRLPOOL)) return; // thrown as a normal (still Leviathan-damage) trident

        cd.start(id, Ability.WHIRLPOOL, plugin.settings().whirlpoolCooldownMs());
        trident.getPersistentDataContainer().set(armedKey, PersistentDataType.BYTE, (byte) 1);
    }

    @EventHandler(ignoreCancelled = true)
    public void onHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof Trident trident)) return;
        PersistentDataContainer pdc = trident.getPersistentDataContainer();
        if (!pdc.has(armedKey, PersistentDataType.BYTE)) return;
        pdc.remove(armedKey); // one whirlpool per throw, even if the hit event fires again

        Location impact = impactLocation(event, trident);
        UUID ownerId = trident.getShooter() instanceof Player p ? p.getUniqueId() : null;
        ItemStack stack = trident.getItemStack();
        Settings s = plugin.settings();

        if (s.returnMode == ReturnMode.IMPACT) {
            plugin.whirlpools().start(impact, ownerId, null);
            // Next tick: removing during the hit event could interfere with damage processing.
            Bukkit.getScheduler().runTask(plugin, () -> returnTrident(trident, stack, ownerId, impact));
        } else {
            plugin.whirlpools().start(impact, ownerId, () -> returnTrident(trident, stack, ownerId, impact));
        }
    }

    private Location impactLocation(ProjectileHitEvent event, Trident trident) {
        Entity hitEntity = event.getHitEntity();
        if (hitEntity != null) return hitEntity.getLocation();
        Block block = event.getHitBlock();
        if (block != null) {
            BlockFace face = event.getHitBlockFace();
            Location loc = block.getLocation().add(0.5, 0.5, 0.5);
            if (face != null) loc.add(face.getDirection().multiply(0.6));
            return loc;
        }
        return trident.getLocation();
    }

    /** Removes the trident entity and hands the item back so it can never be lost or duplicated. */
    private void returnTrident(Trident trident, ItemStack stack, UUID ownerId, Location fallback) {
        if (!trident.isValid()) return; // already picked up / despawned: nothing to return

        Location where = trident.getLocation();
        trident.remove();

        Player owner = ownerId == null ? null : Bukkit.getPlayer(ownerId);
        if (owner != null && owner.getGameMode() == GameMode.CREATIVE) return; // creative throws don't consume the item

        if (owner != null && owner.isOnline() && !owner.isDead()) {
            Map<Integer, ItemStack> leftovers = owner.getInventory().addItem(stack);
            for (ItemStack extra : leftovers.values()) {
                owner.getWorld().dropItem(owner.getLocation(), extra);
            }
            owner.playSound(owner.getLocation(), Sound.ITEM_TRIDENT_RETURN, SoundCategory.PLAYERS, 1.0f, 1.0f);
        } else {
            World world = where.getWorld() != null ? where.getWorld() : fallback.getWorld();
            if (world != null) world.dropItemNaturally(where.getWorld() != null ? where : fallback, stack);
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
        }

        void stop() {
            trailTasks.remove(this);
            if (!isCancelled()) cancel();
        }
    }
}
