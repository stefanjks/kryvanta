package net.kryvanta.kcore.menu;

import java.util.List;
import java.util.function.Consumer;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.util.Items;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Общие элементы меню: списки со страницами, «назад», «закрыть», подтверждение. */
public final class Gui {
    private Gui() {}

    public record Entry(ItemStack icon, Menu.Req req, Menu.Action action) {
        public static Entry info(ItemStack icon) {
            return new Entry(icon, Menu.Req.NONE, null);
        }
    }

    /** 28 мест на странице: внутри рамки 54-слотового меню. */
    public static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};

    public static ItemStack back() {
        return Items.of(Material.ARROW).name("&e← Назад").build();
    }

    public static ItemStack close() {
        return Items.of(Material.BARRIER).name("&cЗакрыть").build();
    }

    public static void nav(Menu m, Runnable backAction) {
        if (backAction != null) m.button(45, back(), Menu.Req.NONE, (p, c) -> backAction.run());
        m.button(53, close(), Menu.Req.NONE, (p, c) -> p.closeInventory());
    }

    /** Список со страницами. */
    public static void list(KryvantaCore plugin, Player p, String title, List<Entry> entries, int page, boolean work, Runnable back, ItemStack header) {
        int pages = Math.max(1, (entries.size() + SLOTS.length - 1) / SLOTS.length);
        int pg = Math.max(0, Math.min(page, pages - 1));
        Menu m = new Menu(plugin, p, 6, title + (pages > 1 ? " &8(" + (pg + 1) + "/" + pages + ")" : ""), work).frame();
        if (header != null) m.set(4, header);
        int from = pg * SLOTS.length;
        for (int i = 0; i < SLOTS.length && from + i < entries.size(); i++) {
            Entry e = entries.get(from + i);
            if (e.action() == null) m.set(SLOTS[i], e.icon());
            else m.button(SLOTS[i], e.icon(), e.req(), e.action());
        }
        if (entries.isEmpty()) m.set(22, Items.of(Material.LIGHT_GRAY_STAINED_GLASS_PANE).name("&7Пусто").build());
        if (pg > 0) m.button(48, Items.of(Material.SPECTRAL_ARROW).name("&e← Страница " + pg).build(), Menu.Req.NONE,
                (pl, c) -> list(plugin, pl, title, entries, pg - 1, work, back, header));
        if (pg < pages - 1) m.button(50, Items.of(Material.SPECTRAL_ARROW).name("&eСтраница " + (pg + 2) + " →").build(), Menu.Req.NONE,
                (pl, c) -> list(plugin, pl, title, entries, pg + 1, work, back, header));
        nav(m, back);
        m.open(p);
    }

    /** Подтверждение действия. */
    public static void confirm(KryvantaCore plugin, Player p, String title, ItemStack info, String yes, boolean work, Consumer<Player> onYes, Runnable onNo) {
        Menu m = new Menu(plugin, p, 3, title, work).frame();
        m.set(13, info);
        m.button(11, Items.of(Material.LIME_CONCRETE).name("&a&l✔ " + yes).build(), Menu.Req.NONE, (pl, c) -> {
            pl.closeInventory();
            onYes.accept(pl);
        });
        m.button(15, Items.of(Material.RED_CONCRETE).name("&c&l✖ Отмена").build(), Menu.Req.NONE, (pl, c) -> {
            if (onNo != null) onNo.run();
            else pl.closeInventory();
        });
        m.open(p);
    }

    /** Выполнить на главном потоке (после фоновой загрузки). */
    public static void main(KryvantaCore plugin, Runnable r) {
        if (Bukkit.isPrimaryThread()) r.run();
        else Bukkit.getScheduler().runTask(plugin, r);
    }
}
