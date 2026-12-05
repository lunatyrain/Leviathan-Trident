package dev.leviathan;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.logging.Logger;

/** Cached, validated view of config.yml. Reloaded via {@link #load}. */
public final class Settings {

    public enum Trigger { SNEAK_RIGHT_CLICK, SWAP_HAND, BOTH }

    public enum PackMode { BUILTIN, URL, NONE }

    // Resource pack
    public PackMode packMode;
    public String packHost;
    public int packPort;
    public String packBind;
    public String packUrl;
    public String packUrlSha1;
    public boolean packForce;
    public String packPrompt;

    // Item
    public String itemName;
    public List<String> itemLore;
    public String itemModel;
    public boolean hideAttributes;
    public double attackDamage;
    public double attackSpeed;
    /** Changes whenever anything that affects the item's managed fields changes (drives lore refresh). */
    public String itemRevision;

    // Throw / impact
    public boolean infiniteThrow;
    public boolean customThrownVisual;
    public boolean reverseThrownModel;
    public double maxFlightSeconds;
    public double impactRadius;
    public double impactDamage;
    public double impactKnockback;
    public double impactSlowSeconds;
    public boolean impactAffectPassive;

    // Whirlpool
    public double whirlpoolCooldown;
    public double whirlpoolDuration;
    public double whirlpoolRadius;
    public double whirlpoolPull;
    public double whirlpoolSpin;
    public double whirlpoolMaxSpeed;
    public double whirlpoolDamage;
    public int whirlpoolSlownessAmplifier;
    public boolean whirlpoolAffectPassive;

    // Surge
    public Trigger trigger;
    public double surgeCooldown;
    public double surgeVelocity;
    public double surgeGroundBoost;
    public double surgeFallImmunity;
    public double surgeTrail;

    // HUD
    public String hudFormat;
    public String hudReady;
    public String hudCooldown;

    public void load(FileConfiguration c, Logger log) {
        packMode = parseEnum(PackMode.class, c.getString("resource-pack.mode"), PackMode.BUILTIN, log);
        packHost = c.getString("resource-pack.host", "").trim();
        packPort = (int) clamp(c.getInt("resource-pack.port", 8165), 1, 65535);
        packBind = c.getString("resource-pack.bind", "0.0.0.0").trim();
        packUrl = c.getString("resource-pack.url", "").trim();
        packUrlSha1 = c.getString("resource-pack.url-sha1", "").trim();
        packForce = c.getBoolean("resource-pack.force", false);
        packPrompt = c.getString("resource-pack.prompt", "<aqua>The Leviathan</aqua> uses custom models and effects.");

        itemName = c.getString("item.name", "<gradient:#00FFFF:#0055FF><bold>Leviathan</bold></gradient>");
        itemLore = new ArrayList<>(c.getStringList("item.lore"));
        itemModel = c.getString("item.model", "leviathan:leviathan").trim();
        hideAttributes = c.getBoolean("item.hide-attributes", true);
        attackDamage = clamp(c.getDouble("item.attack-damage", 8.0), 1.0, 1024.0);
        attackSpeed = clamp(c.getDouble("item.attack-speed", 1.6), 0.1, 1024.0);

        infiniteThrow = c.getBoolean("throw.infinite", true);
        customThrownVisual = c.getBoolean("throw.custom-visual", true);
        reverseThrownModel = c.getBoolean("throw.reverse-model", false);
        maxFlightSeconds = clamp(c.getDouble("throw.max-flight-seconds", 8.0), 1.0, 60.0);

        impactRadius = clamp(c.getDouble("impact.radius", 3.0), 0.5, 16.0);
        impactDamage = clamp(c.getDouble("impact.damage", 4.0), 0.0, 1000.0);
        impactKnockback = clamp(c.getDouble("impact.knockback", 0.9), 0.0, 4.0);
        impactSlowSeconds = clamp(c.getDouble("impact.slow-seconds", 3.0), 0.0, 60.0);
        impactAffectPassive = c.getBoolean("impact.affect-passive-mobs", false);

        whirlpoolCooldown = clamp(c.getDouble("whirlpool.cooldown", 15.0), 0.0, 86400.0);
        whirlpoolDuration = clamp(c.getDouble("whirlpool.duration", 5.0), 0.5, 120.0);
        whirlpoolRadius = clamp(c.getDouble("whirlpool.radius", 4.5), 1.0, 32.0);
        whirlpoolPull = clamp(c.getDouble("whirlpool.pull-strength", 0.12), 0.0, 2.0);
        whirlpoolSpin = clamp(c.getDouble("whirlpool.spin-strength", 0.18), 0.0, 2.0);
        whirlpoolMaxSpeed = clamp(c.getDouble("whirlpool.max-speed", 0.8), 0.1, 3.0);
        whirlpoolDamage = clamp(c.getDouble("whirlpool.damage", 2.0), 0.0, 1000.0);
        whirlpoolSlownessAmplifier = (int) clamp(c.getInt("whirlpool.slowness-amplifier", 1), 0, 9);
        whirlpoolAffectPassive = c.getBoolean("whirlpool.affect-passive-mobs", false);

        trigger = parseEnum(Trigger.class, c.getString("surge.trigger"), Trigger.SNEAK_RIGHT_CLICK, log);
        surgeCooldown = clamp(c.getDouble("surge.cooldown", 8.0), 0.0, 86400.0);
        surgeVelocity = clamp(c.getDouble("surge.velocity-multiplier", 2.6), 0.1, 8.0);
        surgeGroundBoost = clamp(c.getDouble("surge.ground-boost", 0.35), 0.0, 2.0);
        surgeFallImmunity = clamp(c.getDouble("surge.fall-immunity-seconds", 4.0), 0.0, 60.0);
        surgeTrail = clamp(c.getDouble("surge.trail-seconds", 1.5), 0.0, 10.0);

        hudFormat = c.getString("hud.format",
                "<aqua><bold>Whirlpool</bold> <whirlpool> <dark_gray>•</dark_gray> <aqua><bold>Abyssal Surge</bold> <surge>");
        hudReady = c.getString("hud.ready", "<green>READY</green>");
        hudCooldown = c.getString("hud.cooldown", "<red>{time}s</red>");

        itemRevision = Integer.toHexString(Objects.hash(itemName, itemLore, itemModel, hideAttributes,
                attackDamage, attackSpeed, whirlpoolCooldown, whirlpoolDuration, whirlpoolRadius,
                surgeCooldown, impactDamage, impactRadius));
    }

    public long whirlpoolCooldownMs() {
        return (long) (whirlpoolCooldown * 1000.0);
    }

    public long surgeCooldownMs() {
        return (long) (surgeCooldown * 1000.0);
    }

    private static double clamp(double v, double min, double max) {
        if (Double.isNaN(v)) return min;
        return Math.max(min, Math.min(max, v));
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String raw, E fallback, Logger log) {
        if (raw == null) return fallback;
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            log.warning("Invalid value '" + raw + "' for " + type.getSimpleName() + ", using " + fallback);
            return fallback;
        }
    }
}
