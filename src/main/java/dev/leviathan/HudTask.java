package dev.leviathan;

import dev.leviathan.CooldownManager.Ability;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Locale;

/** Single global task that shows cooldown status in the action bar while a Leviathan is held. */
public final class HudTask extends BukkitRunnable {

    private final LeviathanPlugin plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();

    public HudTask(LeviathanPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        ItemManager items = plugin.items();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!items.isLeviathan(player.getInventory().getItemInMainHand())) continue;
            player.sendActionBar(build(player));
        }
    }

    private Component build(Player player) {
        Settings s = plugin.settings();
        CooldownManager cd = plugin.cooldowns();
        return mm.deserialize(s.hudFormat,
                Placeholder.parsed("whirlpool", state(s, cd.remainingMillis(player.getUniqueId(), Ability.WHIRLPOOL))),
                Placeholder.parsed("surge", state(s, cd.remainingMillis(player.getUniqueId(), Ability.SURGE))));
    }

    private String state(Settings s, long remainingMs) {
        if (remainingMs <= 0) return s.hudReady;
        String time = String.format(Locale.ROOT, "%.1f", remainingMs / 1000.0);
        return s.hudCooldown.replace("{time}", time);
    }
}
