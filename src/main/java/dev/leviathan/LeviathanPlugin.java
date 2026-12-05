package dev.leviathan;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class LeviathanPlugin extends JavaPlugin {

    private Settings settings;
    private CooldownManager cooldowns;
    private ItemManager items;
    private PackManager packs;
    private Fx fx;
    private WhirlpoolManager whirlpools;
    private AbilityListener abilityListener;
    private HudTask hudTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = new Settings();
        settings.load(getConfig(), getLogger());

        cooldowns = new CooldownManager();
        items = new ItemManager(this);
        packs = new PackManager(this);
        fx = new Fx(this);
        whirlpools = new WhirlpoolManager(this);
        abilityListener = new AbilityListener(this);

        packs.enable();
        getServer().getPluginManager().registerEvents(packs, this);
        getServer().getPluginManager().registerEvents(abilityListener, this);

        CommandHandler handler = new CommandHandler(this);
        PluginCommand cmd = getCommand("leviathan");
        if (cmd != null) {
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }

        hudTask = new HudTask(this);
        hudTask.runTaskTimer(this, 10L, 5L);

        // Keeps every Leviathan's name/lore/stats in sync with config.yml (cheap: only touches outdated items).
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) items.refreshInventory(p);
        }, 40L, 40L);
    }

    @Override
    public void onDisable() {
        if (hudTask != null && !hudTask.isCancelled()) hudTask.cancel();
        if (abilityListener != null) abilityListener.shutdown();
        if (whirlpools != null) whirlpools.shutdown();
        if (fx != null) fx.removeAll();
        if (packs != null) packs.disable();
        if (cooldowns != null) cooldowns.clearAll();
        getServer().getScheduler().cancelTasks(this);
    }

    public void reloadAll() {
        reloadConfig();
        settings.load(getConfig(), getLogger());
        packs.restart();
        for (Player p : Bukkit.getOnlinePlayers()) items.refreshInventory(p);
    }

    public Settings settings() { return settings; }
    public CooldownManager cooldowns() { return cooldowns; }
    public ItemManager items() { return items; }
    public PackManager packs() { return packs; }
    public Fx fx() { return fx; }
    public WhirlpoolManager whirlpools() { return whirlpools; }
}
