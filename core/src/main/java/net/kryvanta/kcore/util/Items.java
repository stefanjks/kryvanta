package net.kryvanta.kcore.util;

import com.destroystokyo.paper.profile.PlayerProfile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

/** Конструктор предметов для меню. */
public final class Items {
    private final ItemStack item;
    private final List<String> lore = new ArrayList<>();
    private String name;
    private boolean glow;

    private Items(Material m) {
        this.item = new ItemStack(m);
    }

    public static Items of(Material m) {
        return new Items(m);
    }

    public static Items head(UUID uuid, String playerName) {
        Items b = new Items(Material.PLAYER_HEAD);
        if (uuid != null) {
            try {
                SkullMeta sm = (SkullMeta) b.item.getItemMeta();
                PlayerProfile profile = Bukkit.createProfile(uuid, playerName);
                sm.setPlayerProfile(profile);
                b.item.setItemMeta(sm);
            } catch (Throwable ignored) {
                // голова без скина — не страшно
            }
        }
        return b;
    }

    public Items name(String n) {
        this.name = n;
        return this;
    }

    public Items lore(String... l) {
        lore.addAll(Arrays.asList(l));
        return this;
    }

    public Items lore(List<String> l) {
        lore.addAll(l);
        return this;
    }

    public Items glow(boolean g) {
        this.glow = g;
        return this;
    }

    public Items amount(int a) {
        item.setAmount(Math.max(1, Math.min(64, a)));
        return this;
    }

    public ItemStack build() {
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            if (name != null) meta.displayName(Text.c(name));
            if (!lore.isEmpty()) meta.lore(Text.lines(lore));
            meta.addItemFlags(ItemFlag.values());
            if (glow) meta.setEnchantmentGlintOverride(true);
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Чёрное стекло для рамки. */
    public static ItemStack filler(Material m) {
        return of(m).name(" ").build();
    }
}
