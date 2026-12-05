package dev.leviathan;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Model-based visual effects: ItemDisplay entities that render the models of the server's resource pack.
 * The resource pack is installed on the server by the owner; this plugin does not load or send any pack.
 */
public final class Fx {

    private final LeviathanPlugin plugin;
    /** Frames in the landing slash animation (impact_00 .. impact_19 in the resource pack). */
    public static final int SLASH_FRAMES = 20;
    /** Ticks each slash frame stays on screen (20 frames x 2 ticks = 2 seconds). */
    public static final int SLASH_TICKS_PER_FRAME = 2;

    private final Set<ItemDisplay> live = new HashSet<>();
    private final Map<String, ItemStack> stacks = new HashMap<>();

    public Fx(LeviathanPlugin plugin) {
        this.plugin = plugin;
    }

    /** A paper item that renders the given model of the server's resource pack (cached per model). */
    private ItemStack stackFor(String model) {
        ItemStack cached = stacks.get(model);
        if (cached == null) {
            cached = new ItemStack(Material.PAPER);
            ItemMeta meta = cached.getItemMeta();
            meta.setItemModel(NamespacedKey.fromString("leviathan:" + model));
            cached.setItemMeta(meta);
            stacks.put(model, cached);
        }
        return cached.clone();
    }

    /** Swaps the model a display renders (used to play frame animations). */
    public void setModel(ItemDisplay d, String model) {
        if (d == null || !d.isValid()) return;
        d.setItemStack(stackFor(model));
    }

    public ItemDisplay spawn(Location loc, String model, Display.Billboard billboard,
                             float sx, float sy, float sz, Quaternionf rotation) {
        ItemStack stack = stackFor(model);

        World world = loc.getWorld();
        ItemDisplay d = world.spawn(loc, ItemDisplay.class, e -> {
            e.setItemStack(stack);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setBillboard(billboard);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setViewRange(3.0f);
            e.setShadowRadius(0f);
            e.setPersistent(false);
            e.setTeleportDuration(0);
            e.setInterpolationDelay(0);
            e.setInterpolationDuration(0);
            e.setTransformation(new Transformation(new Vector3f(), rotation, new Vector3f(sx, sy, sz), new Quaternionf()));
        });
        live.add(d);
        return d;
    }

    /** Smoothly animates rotation and scale over {@code ticks} ticks. */
    public void transform(ItemDisplay d, Quaternionf rotation, float sx, float sy, float sz, int ticks) {
        if (d == null || !d.isValid()) return;
        d.setInterpolationDuration(ticks);
        d.setInterpolationDelay(0);
        d.setTransformation(new Transformation(new Vector3f(), rotation, new Vector3f(sx, sy, sz), new Quaternionf()));
    }

    public void remove(ItemDisplay d) {
        if (d == null) return;
        live.remove(d);
        if (d.isValid()) d.remove();
    }

    public void removeLater(ItemDisplay d, long ticks) {
        if (d == null) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> remove(d), ticks);
    }

    public void removeAll() {
        for (ItemDisplay d : new ArrayList<>(live)) {
            if (d.isValid()) d.remove();
        }
        live.clear();
    }

    /** An expanding water ripple lying on the ground. */
    public void ripple(Location at, float diameter, int ticks) {
        ItemDisplay d = spawn(at, "ripple", Display.Billboard.FIXED, 0.3f, 1f, 0.3f, new Quaternionf());
        transform(d, new Quaternionf().rotateY(1.2f), diameter, 1f, diameter, ticks);
        removeLater(d, ticks + 3L);
    }

    /** A splash burst that faces the viewer and swells quickly. */
    public void burst(Location at, float size, int ticks) {
        ItemDisplay d = spawn(at, "splash", Display.Billboard.CENTER, 0.4f, 0.4f, 0.4f, new Quaternionf());
        transform(d, new Quaternionf(), size, size, size, ticks);
        removeLater(d, ticks + 3L);
    }

    /**
     * The Tidal Impact landing animation: a triple-claw water slash. The claws' base sits on {@code at};
     * {@code width} is the size in blocks of the whole (square) effect. It always faces the viewer
     * (vertical billboard) and plays {@link #SLASH_FRAMES} pre-rendered frames from frame 0.
     */
    public void slash(Location at, float width) {
        ItemDisplay d = spawn(at, "impact_00", Display.Billboard.VERTICAL, width, width, width, new Quaternionf());
        new BukkitRunnable() {
            int frame = 0;

            @Override
            public void run() {
                frame++;
                if (frame >= SLASH_FRAMES || !d.isValid()) {
                    cancel();
                    remove(d);
                    return;
                }
                setModel(d, String.format("impact_%02d", frame));
            }
        }.runTaskTimer(plugin, SLASH_TICKS_PER_FRAME, SLASH_TICKS_PER_FRAME);
    }

    public static float easeInOut(float t) {
        t = clamp01(t);
        return t * t * (3f - 2f * t);
    }

    public static float easeOutCubic(float t) {
        t = clamp01(t);
        float u = 1f - t;
        return 1f - u * u * u;
    }

    public static float clamp01(float t) {
        return Math.max(0f, Math.min(1f, t));
    }
}
