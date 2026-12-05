package dev.leviathan;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Per-player, per-ability cooldown tracking using absolute expiry timestamps. */
public final class CooldownManager {

    public enum Ability { WHIRLPOOL, SURGE }

    private final Map<UUID, EnumMap<Ability, Long>> cooldowns = new HashMap<>();

    public void start(UUID id, Ability ability, long millis) {
        if (millis <= 0) return;
        cooldowns.computeIfAbsent(id, k -> new EnumMap<>(Ability.class))
                .put(ability, System.currentTimeMillis() + millis);
    }

    public long remainingMillis(UUID id, Ability ability) {
        EnumMap<Ability, Long> map = cooldowns.get(id);
        if (map == null) return 0L;
        Long until = map.get(ability);
        if (until == null) return 0L;
        long remaining = until - System.currentTimeMillis();
        if (remaining <= 0) {
            map.remove(ability);
            if (map.isEmpty()) cooldowns.remove(id);
            return 0L;
        }
        return remaining;
    }

    public boolean isReady(UUID id, Ability ability) {
        return remainingMillis(id, ability) <= 0L;
    }

    /** Drops expired entries for a player (called on quit; active cooldowns are kept so relogging doesn't reset them). */
    public void purge(UUID id) {
        for (Ability a : Ability.values()) remainingMillis(id, a);
    }

    public void clearAll() {
        cooldowns.clear();
    }
}
