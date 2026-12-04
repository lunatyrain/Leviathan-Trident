package dev.leviathan;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Spawns and ticks whirlpools. Every task removes itself on completion and is force-ended on shutdown. */
public final class WhirlpoolManager {

    private static final long PERIOD = 2L;
    private static final Particle.DustOptions CYAN = new Particle.DustOptions(Color.fromRGB(0, 220, 255), 1.2f);
    private static final Particle.DustOptions BLUE = new Particle.DustOptions(Color.fromRGB(0, 90, 255), 1.4f);

    private final LeviathanPlugin plugin;
    private final Set<WhirlpoolTask> active = new HashSet<>();

    public WhirlpoolManager(LeviathanPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * @param onFinish run once when the whirlpool ends (naturally or on plugin shutdown); may be null.
     *                 Must not schedule tasks (it can run during onDisable).
     */
    public void start(Location center, UUID ownerId, Runnable onFinish) {
        World world = center.getWorld();
        if (world == null) {
            if (onFinish != null) onFinish.run();
            return;
        }
        WhirlpoolTask task = new WhirlpoolTask(world, center.clone(), ownerId, onFinish,
                (int) Math.ceil(plugin.settings().whirlpoolDuration * 20.0));
        active.add(task);
        task.runTaskTimer(plugin, 0L, PERIOD);
        world.playSound(center, Sound.ITEM_TRIDENT_RIPTIDE_2, SoundCategory.PLAYERS, 1.6f, 0.7f);
        world.playSound(center, Sound.ENTITY_PLAYER_SPLASH_HIGH_SPEED, SoundCategory.PLAYERS, 1.4f, 0.8f);
    }

    public void shutdown() {
        for (WhirlpoolTask task : new ArrayList<>(active)) {
            task.finish(false);
        }
        active.clear();
    }

    private final class WhirlpoolTask extends BukkitRunnable {
        private final World world;
        private final Location center;
        private final UUID ownerId;
        private final Runnable onFinish;
        private final int totalTicks;
        private int age = 0;
        private boolean finished = false;

        WhirlpoolTask(World world, Location center, UUID ownerId, Runnable onFinish, int totalTicks) {
            this.world = world;
            this.center = center;
            this.ownerId = ownerId;
            this.onFinish = onFinish;
            this.totalTicks = totalTicks;
        }

        @Override
        public void run() {
            if (age >= totalTicks || !world.isChunkLoaded(center.getBlockX() >> 4, center.getBlockZ() >> 4)) {
                finish(true);
                return;
            }
            Settings s = plugin.settings();
            renderParticles(s);

            if (age % 20 == 0) {
                world.playSound(center, Sound.BLOCK_WATER_AMBIENT, SoundCategory.PLAYERS, 1.5f, 0.8f);
                world.playSound(center, Sound.ITEM_TRIDENT_RIPTIDE_1, SoundCategory.PLAYERS, 0.6f, 0.5f);
            }

            Player owner = Bukkit.getPlayer(ownerId);
            double r = s.whirlpoolRadius;
            for (Entity e : world.getNearbyEntities(center, r, r, r, en -> isTarget(en, s))) {
                LivingEntity le = (LivingEntity) e;
                if (horizontalDistanceSquared(le.getLocation()) > r * r) continue;

                applyForces(le, s);

                if (age % 10 == 0) {
                    le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30,
                            s.whirlpoolSlownessAmplifier, false, true, true));
                }
                if (age % 20 == 0 && s.whirlpoolDamage > 0) {
                    le.damage(s.whirlpoolDamage, owner);
                    world.spawnParticle(Particle.BUBBLE, le.getLocation().add(0, 1, 0), 8, 0.3, 0.4, 0.3, 0.02);
                }
            }
            age += (int) PERIOD;
        }

        void finish(boolean playEffects) {
            if (finished) return;
            finished = true;
            active.remove(this);
            if (!isCancelled()) cancel();
            if (playEffects) {
                world.spawnParticle(Particle.SPLASH, center.clone().add(0, 0.5, 0), 80, 1.5, 0.6, 1.5, 0.3);
                world.playSound(center, Sound.ENTITY_GENERIC_SPLASH, SoundCategory.PLAYERS, 1.5f, 0.8f);
            }
            if (onFinish != null) onFinish.run();
        }

        private double horizontalDistanceSquared(Location l) {
            double dx = l.getX() - center.getX();
            double dz = l.getZ() - center.getZ();
            return dx * dx + dz * dz;
        }

        private boolean isTarget(Entity e, Settings s) {
            if (!(e instanceof LivingEntity le)) return false;
            if (le.isDead() || !le.isValid() || le.isInvulnerable()) return false;
            if (le instanceof ArmorStand) return false;
            if (le.getUniqueId().equals(ownerId)) return false;
            if (le instanceof Player p) {
                GameMode gm = p.getGameMode();
                return gm == GameMode.SURVIVAL || gm == GameMode.ADVENTURE;
            }
            if (le instanceof Tameable t && t.isTamed()) return false;
            if (le instanceof Enemy) return true;
            return s.whirlpoolAffectPassive;
        }

        private void applyForces(LivingEntity le, Settings s) {
            Location loc = le.getLocation();
            double dx = center.getX() - loc.getX();
            double dz = center.getZ() - loc.getZ();
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist < 0.05) return; // already at the eye; avoid zero-length vectors

            double nx = dx / dist;
            double nz = dz / dist;
            double falloff = Math.min(1.0, 0.35 + dist / s.whirlpoolRadius);

            // Inward pull + tangential spin (perpendicular to the inward direction)
            double pullX = nx * s.whirlpoolPull * falloff;
            double pullZ = nz * s.whirlpoolPull * falloff;
            double spinX = -nz * s.whirlpoolSpin;
            double spinZ = nx * s.whirlpoolSpin;

            Vector current = le.getVelocity();
            double vx = current.getX() * 0.55 + pullX + spinX;
            double vz = current.getZ() * 0.55 + pullZ + spinZ;

            // Gently lift toward the vortex core so entities swirl instead of scraping the ground
            double lift = Math.max(-0.2, Math.min(0.2, (center.getY() + 0.8 - loc.getY()) * 0.12));
            double vy = Math.max(current.getY() * 0.5, lift);

            Vector v = new Vector(vx, vy, vz);
            double len = v.length();
            if (len > s.whirlpoolMaxSpeed) v.multiply(s.whirlpoolMaxSpeed / len);
            if (!Double.isFinite(v.getX()) || !Double.isFinite(v.getY()) || !Double.isFinite(v.getZ())) return;
            le.setVelocity(v);
            le.setFallDistance(0f);
        }

        private void renderParticles(Settings s) {
            double radius = s.whirlpoolRadius;
            double height = Math.max(2.5, radius * 0.9);
            double phase = age * 0.35;
            int arms = 3;
            int steps = 10;
            double cx = center.getX();
            double cy = center.getY();
            double cz = center.getZ();

            for (int arm = 0; arm < arms; arm++) {
                for (int i = 0; i < steps; i++) {
                    double f = (double) i / (steps - 1);
                    double y = cy + f * height;
                    double r = radius * (0.25 + 0.75 * f); // funnel: narrow at the base
                    double ang = phase + f * 5.0 + arm * (2.0 * Math.PI / arms);
                    double x = cx + Math.cos(ang) * r;
                    double z = cz + Math.sin(ang) * r;

                    world.spawnParticle(Particle.BUBBLE, x, y, z, 1, 0.05, 0.05, 0.05, 0.0);
                    switch ((i + arm) % 3) {
                        case 0 -> world.spawnParticle(Particle.NAUTILUS, x, y, z, 1, 0.1, 0.1, 0.1, 0.3);
                        case 1 -> world.spawnParticle(Particle.SOUL_FIRE_FLAME, x, y, z, 1, 0.03, 0.03, 0.03, 0.0);
                        default -> world.spawnParticle(Particle.DUST, x, y, z, 1, 0.05, 0.05, 0.05, 0.0,
                                (i & 1) == 0 ? CYAN : BLUE);
                    }
                }
            }

            // Rotating ring along the outer edge on the impact plane
            int ringPoints = 12;
            for (int i = 0; i < ringPoints; i++) {
                double ang = -phase + i * (2.0 * Math.PI / ringPoints);
                world.spawnParticle(Particle.DUST, cx + Math.cos(ang) * radius, cy + 0.1,
                        cz + Math.sin(ang) * radius, 1, 0, 0, 0, 0.0, CYAN);
            }
            // Core column
            world.spawnParticle(Particle.BUBBLE, cx, cy + 0.5, cz, 4, 0.2, height * 0.3, 0.2, 0.02);
        }
    }
}
