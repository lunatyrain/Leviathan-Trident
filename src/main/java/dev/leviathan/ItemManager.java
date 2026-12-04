package dev.leviathan;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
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
    private final NamespacedKey damageKey;
    private final NamespacedKey speedKey;
    private final MiniMessage mm = MiniMessage.miniMessage();

    public ItemManager(LeviathanPlugin plugin) {
        this.plugin = plugin;
        this.itemKey = new NamespacedKey(plugin, "leviathan");
        this.damageKey = new NamespacedKey(plugin, "leviathan_attack_damage");
        this.speedKey = new NamespacedKey(plugin, "leviathan_attack_speed");
    }

    public ItemStack create() {
        Settings s = plugin.settings();
        ItemStack item = new ItemStack(Material.TRIDENT);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(style(mm.deserialize(s.itemName)));

        List<Component> lore = new ArrayList<>();
        for (String line : s.itemLore) {
            lore.add(style(mm.deserialize(applyPlaceholders(line, s))));
        }
        meta.lore(lore);

        meta.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(
                damageKey, s.attackDamage - BASE_ATTACK_DAMAGE,
                AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        meta.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(
                speedKey, s.attackSpeed - BASE_ATTACK_SPEED,
                AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));

        meta.setUnbreakable(true);
        meta.setEnchantmentGlintOverride(true);
        if (s.hideAttributes) {
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        }
        meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
        if (s.customModelData > 0) {
            meta.setCustomModelData(s.customModelData);
        }

        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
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
                .replace("{surge_cooldown}", fmt(s.surgeCooldown));
    }

    private static String fmt(double v) {
        if (v == Math.rint(v)) return String.valueOf((long) v);
        return String.format(Locale.ROOT, "%.1f", v);
    }
}
