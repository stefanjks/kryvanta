package net.kryvanta.kcore.menu;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.staff.StaffSession;
import net.kryvanta.kcore.util.Items;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * Меню KRYVANTA. Каждый клик проверяется заново: тот ли игрок, та ли смена, хватает ли должности и прав.
 * Меню, открытое до конца смены, после неё не работает (ключ смены не совпадёт).
 */
public class Menu implements InventoryHolder {
    public interface Action {
        void run(Player p, ClickType click);
    }

    /** Требование кнопки: должность (или любая из списка), право, рабочий режим. */
    public record Req(Role role, Set<Role> anyOf, String perm, boolean work) {
        public static final Req NONE = new Req(null, Set.of(), null, false);

        public static Req role(Role r, String perm) {
            return new Req(r, Set.of(), perm, true);
        }

        public static Req any(String perm, Role... roles) {
            return new Req(null, Set.of(roles), perm, true);
        }

        public static Req onDuty() {
            return new Req(null, Set.of(), null, true);
        }
    }

    public record Button(ItemStack icon, Req req, Action action) {}

    protected final KryvantaCore plugin;
    final UUID viewer;
    final String nonce;
    final boolean needsWork;
    private final Inventory inv;
    final Map<Integer, Button> buttons = new HashMap<>();

    public Menu(KryvantaCore plugin, Player viewer, int rows, String title, boolean needsWork) {
        this.plugin = plugin;
        this.viewer = viewer.getUniqueId();
        StaffSession s = plugin.staff().session(viewer.getUniqueId());
        this.nonce = s == null ? null : s.nonce;
        this.needsWork = needsWork;
        this.inv = Bukkit.createInventory(this, rows * 9, Text.c(title));
    }

    @Override
    public Inventory getInventory() {
        return inv;
    }

    public Menu set(int slot, ItemStack item) {
        if (slot >= 0 && slot < inv.getSize()) inv.setItem(slot, item);
        return this;
    }

    public Menu button(int slot, ItemStack icon, Req req, Action action) {
        if (slot < 0 || slot >= inv.getSize()) return this;
        inv.setItem(slot, icon);
        buttons.put(slot, new Button(icon, req, action));
        return this;
    }

    /** Кнопка, которая видна, но заблокирована (нет должности/прав): серый предмет с причиной. */
    public Menu locked(int slot, String name, String why) {
        return set(slot, Items.of(Material.GRAY_STAINED_GLASS_PANE).name("&8" + Text.strip(Text.color(name))).lore("&c🔒 " + why).build());
    }

    /** Рамка KRYVANTA: чёрное стекло, золотые и фиолетовые углы. */
    public Menu frame() {
        int size = inv.getSize();
        ItemStack black = Items.filler(Material.BLACK_STAINED_GLASS_PANE);
        ItemStack gold = Items.filler(Material.ORANGE_STAINED_GLASS_PANE);
        ItemStack purple = Items.filler(Material.PURPLE_STAINED_GLASS_PANE);
        for (int i = 0; i < size; i++) {
            int r = i / 9, c = i % 9;
            if (r == 0 || r == size / 9 - 1 || c == 0 || c == 8) inv.setItem(i, black);
        }
        inv.setItem(0, gold);
        inv.setItem(8, gold);
        inv.setItem(size - 9, purple);
        inv.setItem(size - 1, purple);
        return this;
    }

    public Menu fillEmpty(Material m) {
        ItemStack f = Items.filler(m);
        for (int i = 0; i < inv.getSize(); i++) if (inv.getItem(i) == null) inv.setItem(i, f);
        return this;
    }

    public void open(Player p) {
        p.openInventory(inv);
    }
}
