package net.kryvanta.survival.gui;

import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Предметы для меню в едином стиле KRYVANTA. */
public final class Ui {
    private Ui() {}

    public static final String LINE = Fmt.DARK + "━━━━━━━━━━━━━━━━━━━━";

    public static ItemStack item(Material m, String name, String... lore) {
        return item(m, name, Arrays.asList(lore));
    }

    public static ItemStack item(Material m, String name, List<String> lore) {
        ItemStack it = new ItemStack(m == null || m.isAir() ? Material.PAPER : m);
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            meta.displayName(Fmt.item(name));
            if (lore != null && !lore.isEmpty()) meta.lore(Fmt.lore(lore));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
            meta.getPersistentDataContainer().set(KS.key("menu_item"), PersistentDataType.BYTE, (byte) 1);
            it.setItemMeta(meta);
        }
        return it;
    }

    public static ItemStack glow(ItemStack it) {
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            meta.setEnchantmentGlintOverride(true);
            it.setItemMeta(meta);
        }
        return it;
    }

    public static ItemStack amount(ItemStack it, int n) {
        it.setAmount(Math.max(1, Math.min(64, n)));
        return it;
    }

    public static ItemStack head(OfflinePlayer p, String name, List<String> lore) {
        ItemStack it = item(Material.PLAYER_HEAD, name, lore);
        if (it.getItemMeta() instanceof SkullMeta sm) {
            sm.setOwningPlayer(p);
            it.setItemMeta(sm);
        }
        return it;
    }

    public static ItemStack pane(Material m) {
        return item(m, " ");
    }

    public static List<String> lines(String... l) {
        return new ArrayList<>(Arrays.asList(l));
    }

    /** Строка подсказки действия. */
    public static String click(String action) {
        return Fmt.GOLD + "▶ " + Fmt.LIGHT + action;
    }

    public static String kv(String key, String value) {
        return Fmt.GRAY + key + ": " + Fmt.LIGHT + value;
    }
}
