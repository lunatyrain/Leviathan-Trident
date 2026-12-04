package dev.leviathan;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class LeviathanPlugin extends JavaPlugin {

    private Settings settings;
    private CooldownManager cooldowns;
    private ItemManager items;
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
        whirlpools = new WhirlpoolManager(this);
        abilityListener = new AbilityListener(this);
        getServer().getPluginManager().registerEvents(abilityListener, this);

        CommandHandler handler = new CommandHandler(this);
        PluginCommand cmd = getCommand("leviathan");
        if (cmd != null) {
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }

        hudTask = new HudTask(this);
        hudTask.runTaskTimer(this, 10L, 5L);
    }

    @Override
    public void onDisable() {
        if (hudTask != null && !hudTask.isCancelled()) hudTask.cancel();
        if (abilityListener != null) abilityListener.shutdown();
        if (whirlpools != null) whirlpools.shutdown(); // also returns any tridents waiting on a whirlpool
        if (cooldowns != null) cooldowns.clearAll();
        getServer().getScheduler().cancelTasks(this);
    }

    public void reloadAll() {
        reloadConfig();
        settings.load(getConfig(), getLogger());
    }

    public Settings settings() { return settings; }
    public CooldownManager cooldowns() { return cooldowns; }
    public ItemManager items() { return items; }
    public WhirlpoolManager whirlpools() { return whirlpools; }
}
