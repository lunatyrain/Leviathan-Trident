package dev.leviathan;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Builds and identifies the Leviathan. Identity lives in the item's PersistentDataContainer. */
public final class ItemManager {

    /** Player base stats; modifiers are ADD_NUMBER on top of these. */
    private static final double BASE_ATTACK_DAMAGE = 1.0;
    private static final double BASE_ATTACK_SPEED = 4.0;

    private final LeviathanPlugin plugin;
    private final NamespacedKey itemKey;
    private final NamespacedKey revKey;
    private final NamespacedKey damageKey;
    private final NamespacedKey speedKey;
    private final MiniMessage mm = MiniMessage.miniMessage();

    public ItemManager(LeviathanPlugin plugin) {
        this.plugin = plugin;
        this.itemKey = new NamespacedKey(plugin, "leviathan");
        this.revKey = new NamespacedKey(plugin, "leviathan_rev");
        this.damageKey = new NamespacedKey(plugin, "leviathan_attack_damage");
        this.speedKey = new NamespacedKey(plugin, "leviathan_attack_speed");
    }

    public ItemStack create() {
        ItemStack item = new ItemStack(Material.TRIDENT);
        ItemMeta meta = item.getItemMeta();
        applyManaged(meta, plugin.settings());
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    /** Writes only the fields the config controls, so enchantments, anvil changes etc. survive a refresh. */
    private void applyManaged(ItemMeta meta, Settings s) {
        meta.displayName(style(mm.deserialize(s.itemName)));

        List<Component> lore = new ArrayList<>();
        for (String line : s.itemLore) {
            lore.add(style(mm.deserialize(applyPlaceholders(line, s))));
        }
        meta.lore(lore);

        meta.removeAttributeModifier(Attribute.ATTACK_DAMAGE);
        meta.removeAttributeModifier(Attribute.ATTACK_SPEED);
        meta.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(
                damageKey, s.attackDamage - BASE_ATTACK_DAMAGE,
                AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        meta.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(
                speedKey, s.attackSpeed - BASE_ATTACK_SPEED,
                AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));

        meta.setUnbreakable(true);
        meta.setEnchantmentGlintOverride(true);
        meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
        if (s.hideAttributes) {
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        } else {
            meta.removeItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        }

        NamespacedKey model = NamespacedKey.fromString(s.itemModel);
        if (model != null) {
            meta.setItemModel(model);
        }
        meta.getPersistentDataContainer().set(revKey, PersistentDataType.STRING, s.itemRevision);
    }

    /** Brings a Leviathan up to date with config.yml. @return true if the stack was modified. */
    public boolean refresh(ItemStack stack) {
        if (!isLeviathan(stack)) return false;
        ItemMeta meta = stack.getItemMeta();
        String rev = meta.getPersistentDataContainer().get(revKey, PersistentDataType.STRING);
        if (plugin.settings().itemRevision.equals(rev)) return false;
        applyManaged(meta, plugin.settings());
        stack.setItemMeta(meta);
        return true;
    }

    public void refreshInventory(Player player) {
        PlayerInventory inv = player.getInventory();
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack it = contents[i];
            if (it != null && it.getType() == Material.TRIDENT && refresh(it)) {
                inv.setItem(i, it);
            }
        }
    }

    public boolean isLeviathan(ItemStack stack) {
        if (stack == null || stack.getType() != Material.TRIDENT || !stack.hasItemMeta()) return false;
        return stack.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
    }

    private Component style(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private String applyPlaceholders(String line, Settings s) {
        return line
                .replace("{damage}", fmt(s.attackDamage))
                .replace("{speed}", fmt(s.attackSpeed))
                .replace("{whirlpool_cooldown}", fmt(s.whirlpoolCooldown))
                .replace("{whirlpool_duration}", fmt(s.whirlpoolDuration))
                .replace("{whirlpool_radius}", fmt(s.whirlpoolRadius))
                .replace("{surge_cooldown}", fmt(s.surgeCooldown))
                .replace("{impact_damage}", fmt(s.impactDamage))
                .replace("{impact_radius}", fmt(s.impactRadius));
    }

    private static String fmt(double v) {
        if (v == Math.rint(v)) return String.valueOf((long) v);
        return String.format(Locale.ROOT, "%.1f", v);
    }
}
