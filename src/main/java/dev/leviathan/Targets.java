package dev.leviathan;

import org.bukkit.GameMode;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;

import java.util.UUID;

/** Shared "who can the Leviathan's area effects hurt" rule. */
public final class Targets {

    private Targets() {}

    public static boolean isEnemy(Entity e, UUID ownerId, boolean affectPassive) {
        if (!(e instanceof LivingEntity le)) return false;
        if (le.isDead() || !le.isValid() || le.isInvulnerable()) return false;
        if (le instanceof ArmorStand) return false;
        if (ownerId != null && le.getUniqueId().equals(ownerId)) return false;
        if (le instanceof Player p) {
            GameMode gm = p.getGameMode();
            return gm == GameMode.SURVIVAL || gm == GameMode.ADVENTURE;
        }
        if (le instanceof Tameable t && t.isTamed()) return false;
        if (le instanceof Enemy) return true;
        return affectPassive;
    }
}
