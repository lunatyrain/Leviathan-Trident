package dev.leviathan;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class CommandHandler implements CommandExecutor, TabCompleter {

    private static final String ADMIN = "leviathan.admin";
    private final LeviathanPlugin plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();

    public CommandHandler(LeviathanPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            sender.sendMessage(mm.deserialize("<red>You don't have permission to do that."));
            return true;
        }
        if (args.length == 0) {
            usage(sender, label);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                plugin.reloadAll();
                sender.sendMessage(mm.deserialize("<aqua>Leviathan config reloaded."));
            }
            case "give" -> {
                Player target = resolveTarget(sender, args, 1, label);
                if (target == null) return true;
                give(target);
                sender.sendMessage(mm.deserialize("<aqua>Gave the Leviathan to <white><name></white>.",
                        Placeholder.unparsed("name", target.getName())));
            }
            case "pack" -> {
                if (args.length >= 2 && args[1].equalsIgnoreCase("send")) {
                    Player target = resolveTarget(sender, args, 2, label);
                    if (target == null) return true;
                    plugin.packs().send(target);
                    sender.sendMessage(mm.deserialize("<aqua>Sent the resource pack to <white><name></white>.",
                            Placeholder.unparsed("name", target.getName())));
                } else {
                    String url = plugin.packs().url();
                    sender.sendMessage(mm.deserialize("<aqua>Pack URL: <white><url>",
                            Placeholder.unparsed("url", url == null ? "(not being served)" : url)));
                    sender.sendMessage(mm.deserialize("<aqua>SHA-1: <white><sha>",
                            Placeholder.unparsed("sha", plugin.packs().sha1())));
                    sender.sendMessage(mm.deserialize("<aqua>Exported zip: <white><file>",
                            Placeholder.unparsed("file", plugin.packs().exportedFile().toString())));
                    sender.sendMessage(mm.deserialize("<gray>/" + label + " pack send [player] re-sends the pack."));
                }
            }
            default -> usage(sender, label);
        }
        return true;
    }

    private void usage(CommandSender sender, String label) {
        sender.sendMessage(mm.deserialize("<aqua>Usage: <white>/" + label + " <give [player]|reload|pack [send [player]]>"));
    }

    private Player resolveTarget(CommandSender sender, String[] args, int index, String label) {
        if (args.length > index) {
            Player target = Bukkit.getPlayerExact(args[index]);
            if (target == null) {
                sender.sendMessage(mm.deserialize("<red>Player <name> is not online.",
                        Placeholder.unparsed("name", args[index])));
            }
            return target;
        }
        if (sender instanceof Player self) return self;
        sender.sendMessage(mm.deserialize("<red>Console must specify a player."));
        return null;
    }

    private void give(Player target) {
        ItemStack item = plugin.items().create();
        Map<Integer, ItemStack> leftovers = target.getInventory().addItem(item);
        for (ItemStack extra : leftovers.values()) {
            target.getWorld().dropItem(target.getLocation(), extra);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (!sender.hasPermission(ADMIN)) return out;
        if (args.length == 1) {
            for (String s : List.of("give", "reload", "pack")) {
                if (s.startsWith(args[0].toLowerCase(Locale.ROOT))) out.add(s);
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            addPlayers(out, args[1]);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("pack")) {
            if ("send".startsWith(args[1].toLowerCase(Locale.ROOT))) out.add("send");
        } else if (args.length == 3 && args[0].equalsIgnoreCase("pack") && args[1].equalsIgnoreCase("send")) {
            addPlayers(out, args[2]);
        }
        return out;
    }

    private void addPlayers(List<String> out, String prefix) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))) out.add(p.getName());
        }
    }
}
