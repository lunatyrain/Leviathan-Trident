package dev.leviathan;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Whirlpools: a stack of rotating swirl models forming a funnel, a water column, orbiting bubbles and real
 * gameplay forces. Every task removes its entities and itself on completion and is force-ended on shutdown.
 */
public final class WhirlpoolManager {

    private static final int PERIOD = 2;
    private static final int LAYERS = 5;
    private static final int BUBBLES = 10;
    private static final float[] LAYER_SCALE = {1.00f, 0.88f, 0.74f, 0.58f, 0.42f};
    private static final float LAYER_GAP = 0.75f;
    private static final Particle.DustOptions CYAN = new Particle.DustOptions(Color.fromRGB(0, 220, 255), 1.1f);

    private final LeviathanPlugin plugin;
    private final Set<WhirlpoolTask> active = new HashSet<>();

    public WhirlpoolManager(LeviathanPlugin plugin) {
        this.plugin = plugin;
    }

    public void start(Location center, UUID ownerId) {
        World world = center.getWorld();
        if (world == null) return;
        WhirlpoolTask task = new WhirlpoolTask(world, center.clone(), ownerId,
                (int) Math.ceil(plugin.settings().whirlpoolDuration * 20.0));
        active.add(task);
        task.runTaskTimer(plugin, 0L, PERIOD);
        float diameter = (float) (plugin.settings().whirlpoolRadius * 2.0);
        plugin.fx().ripple(center.clone().add(0, 0.04, 0), diameter * 1.1f, 12);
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
        private final int totalTicks;
        private final Fx fx = plugin.fx();

        private final ItemDisplay[] layers = new ItemDisplay[LAYERS];
        private final ItemDisplay column;
        private final ItemDisplay[] bubbles = new ItemDisplay[BUBBLES];
        private final double[] bPhase = new double[BUBBLES];
        private final double[] bRadius = new double[BUBBLES];
        private final double[] bSpeed = new double[BUBBLES];
        private final double[] bRise = new double[BUBBLES];
        private final double funnelHeight;

        private int age = 0;
        private boolean finished = false;

        WhirlpoolTask(World world, Location center, UUID ownerId, int totalTicks) {
            this.world = world;
            this.center = center;
            this.ownerId = ownerId;
            this.totalTicks = totalTicks;
            this.funnelHeight = LAYER_GAP * (LAYERS - 1) + 0.6;

            for (int i = 0; i < LAYERS; i++) {
                Location at = center.clone().add(0, 0.04 + i * LAYER_GAP, 0);
                layers[i] = fx.spawn(at, i % 2 == 0 ? "vortex" : "vortex2", Display.Billboard.FIXED,
                        0.01f, 1f, 0.01f, new Quaternionf());
            }
            column = fx.spawn(center.clone().add(0, funnelHeight / 2.0, 0), "column", Display.Billboard.FIXED,
                    0.01f, 0.01f, 0.01f, new Quaternionf());

            Random rnd = new Random(center.hashCode() * 31L + totalTicks);
            for (int i = 0; i < BUBBLES; i++) {
                bPhase[i] = rnd.nextDouble() * Math.PI * 2.0;
                bRadius[i] = 0.2 + rnd.nextDouble() * 0.75;
                bSpeed[i] = (0.12 + rnd.nextDouble() * 0.12) * (rnd.nextBoolean() ? 1 : -1);
                bRise[i] = 0.5 + rnd.nextDouble() * 0.9;
                bubbles[i] = fx.spawn(center.clone(), "bubble", Display.Billboard.CENTER,
                        0.01f, 0.01f, 0.01f, new Quaternionf());
                bubbles[i].setTeleportDuration(PERIOD);
            }
        }

        @Override
        public void run() {
            if (age >= totalTicks || !world.isChunkLoaded(center.getBlockX() >> 4, center.getBlockZ() >> 4)) {
                finish(true);
                return;
            }
            Settings s = plugin.settings();
            animateModels(s);
            fallbackParticles(s);

            if (age % 20 == 0) {
                world.playSound(center, Sound.BLOCK_WATER_AMBIENT, SoundCategory.PLAYERS, 1.5f, 0.8f);
                world.playSound(center, Sound.ITEM_TRIDENT_RIPTIDE_1, SoundCategory.PLAYERS, 0.6f, 0.5f);
            }

            Player owner = Bukkit.getPlayer(ownerId);
            double r = s.whirlpoolRadius;
            for (Entity e : world.getNearbyEntities(center, r, r, r,
                    en -> Targets.isEnemy(en, ownerId, s.whirlpoolAffectPassive))) {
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
            age += PERIOD;
        }

        void finish(boolean playEffects) {
            if (finished) return;
            finished = true;
            active.remove(this);
            if (!isCancelled()) cancel();
            for (ItemDisplay d : layers) fx.remove(d);
            for (ItemDisplay d : bubbles) fx.remove(d);
            fx.remove(column);
            if (playEffects) {
                fx.burst(center.clone().add(0, 0.9, 0), (float) (s().whirlpoolRadius * 0.9), 6);
                fx.ripple(center.clone().add(0, 0.04, 0), (float) (s().whirlpoolRadius * 2.4), 10);
                world.spawnParticle(Particle.SPLASH, center.clone().add(0, 0.5, 0), 60, 1.5, 0.6, 1.5, 0.3);
                world.playSound(center, Sound.ENTITY_GENERIC_SPLASH, SoundCategory.PLAYERS, 1.5f, 0.8f);
            }
        }

        private Settings s() {
            return plugin.settings();
        }

        // ───────────── model animation ─────────────

        private void animateModels(Settings s) {
            float grow = Fx.easeOutCubic(age / 10f);
            float fade = 1f - Fx.easeInOut((age - (totalTicks - 10)) / 10f);
            float k = grow * fade;
            float diameter = (float) (s.whirlpoolRadius * 2.0);

            for (int i = 0; i < LAYERS; i++) {
                float dir = (i % 2 == 0) ? 1f : -1f;
                float angle = dir * age * (0.09f + 0.035f * i);
                float size = Math.max(0.01f, diameter * LAYER_SCALE[i] * k);
                fx.transform(layers[i], new Quaternionf().rotateY(angle), size, 1f, size, PERIOD);
            }

            float colW = Math.max(0.01f, (float) (s.whirlpoolRadius * 0.28) * k);
            float colH = Math.max(0.01f, (float) funnelHeight * k);
            fx.transform(column, new Quaternionf().rotateY(age * 0.18f), colW, colH, colW, PERIOD);

            for (int i = 0; i < BUBBLES; i++) {
                double a = bPhase[i] + age * bSpeed[i];
                double rad = bRadius[i] * s.whirlpoolRadius * 0.85 * (0.6 + 0.4 * k);
                double y = (age * 0.045 * bRise[i] + bPhase[i]) % funnelHeight;
                float size = (float) (0.42 * Math.sin(Math.PI * y / funnelHeight)) * k;
                size = Math.max(0.01f, size);
                bubbles[i].teleport(new Location(world, center.getX() + Math.cos(a) * rad,
                        center.getY() + 0.1 + y, center.getZ() + Math.sin(a) * rad));
                fx.transform(bubbles[i], new Quaternionf(), size, size, size, PERIOD);
            }
        }

        /** Light particles so players without the resource pack still see a whirlpool. */
        private void fallbackParticles(Settings s) {
            double radius = s.whirlpoolRadius;
            double phase = age * 0.35;
            for (int arm = 0; arm < 2; arm++) {
                for (int i = 0; i < 7; i++) {
                    double f = i / 6.0;
                    double r = radius * (0.25 + 0.75 * f);
                    double ang = phase + f * 5.0 + arm * Math.PI;
                    double x = center.getX() + Math.cos(ang) * r;
                    double z = center.getZ() + Math.sin(ang) * r;
                    double y = center.getY() + f * funnelHeight;
                    if (i % 2 == 0) {
                        world.spawnParticle(Particle.BUBBLE, x, y, z, 1, 0.05, 0.05, 0.05, 0.0);
                    } else {
                        world.spawnParticle(Particle.DUST, x, y, z, 1, 0.05, 0.05, 0.05, 0.0, CYAN);
                    }
                }
            }
        }

        // ───────────── gameplay forces ─────────────

        private double horizontalDistanceSquared(Location l) {
            double dx = l.getX() - center.getX();
            double dz = l.getZ() - center.getZ();
            return dx * dx + dz * dz;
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

            double pullX = nx * s.whirlpoolPull * falloff;
            double pullZ = nz * s.whirlpoolPull * falloff;
            double spinX = -nz * s.whirlpoolSpin;
            double spinZ = nx * s.whirlpoolSpin;

            Vector current = le.getVelocity();
            double vx = current.getX() * 0.55 + pullX + spinX;
            double vz = current.getZ() * 0.55 + pullZ + spinZ;

            double lift = Math.max(-0.2, Math.min(0.2, (center.getY() + 0.8 - loc.getY()) * 0.12));
            double vy = Math.max(current.getY() * 0.5, lift);

            Vector v = new Vector(vx, vy, vz);
            double len = v.length();
            if (len > s.whirlpoolMaxSpeed) v.multiply(s.whirlpoolMaxSpeed / len);
            if (!Double.isFinite(v.getX()) || !Double.isFinite(v.getY()) || !Double.isFinite(v.getZ())) return;
            le.setVelocity(v);
            le.setFallDistance(0f);
        }
    }
}
