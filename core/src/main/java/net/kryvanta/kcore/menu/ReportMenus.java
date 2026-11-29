package net.kryvanta.kcore.menu;

import java.util.ArrayList;
import java.util.List;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.data.ReportService;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.util.Items;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** Жалобы: список (новые/все), карточка с действиями. Moderator — работа с жалобами, SRAdmin — архив. */
public final class ReportMenus {
    private final KryvantaCore plugin;

    public ReportMenus(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    public void list(Player p, boolean onlyOpen, Runnable back) {
        plugin.reports().list(onlyOpen, 168).thenAccept(list -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            for (ReportService.Report r : list) {
                Runnable self = () -> list(p, onlyOpen, back);
                e.add(new Gui.Entry(icon(r), Menu.Req.role(Role.MODERATOR, "kryvanta.reports"), (pl, c) -> card(pl, r.id(), self)));
            }
            Gui.list(plugin, p, onlyOpen ? "&8✦ &6Жалобы: новые и в работе" : "&8✦ &6Все жалобы", e, 0, true, back,
                    Items.of(Material.WRITABLE_BOOK).name("&6Жалобы игроков").lore("&7Всего в списке: &f" + list.size()).build());
        }));
    }

    private org.bukkit.inventory.ItemStack icon(ReportService.Report r) {
        List<String> lore = new ArrayList<>();
        lore.add("&7От: &f" + r.reporter() + " &7→ на: &c" + r.target());
        lore.add("&7Категория: &f" + r.category());
        if (r.description() != null && !r.description().isBlank()) lore.addAll(Text.wrap(r.description(), 34, "&f"));
        lore.add("&7Когда: &f" + Text.dateTime(r.created(), plugin.settings().zone));
        lore.add("&7Статус: " + r.statusRu() + (r.handler() != null ? " &8(" + r.handler() + ")" : ""));
        if (r.resolution() != null) lore.add("&7Итог: &f" + Text.cut(r.resolution(), 40));
        return Items.of(r.open() ? Material.WRITABLE_BOOK : Material.BOOK).name("&e#" + r.id() + " &f" + r.target()).lore(lore).glow(r.open()).build();
    }

    public void card(Player p, long id, Runnable back) {
        plugin.reports().get(id).thenAccept(r -> Gui.main(plugin, () -> {
            if (r == null) {
                p.sendMessage(Text.color("&cЖалоба #" + id + " не найдена."));
                return;
            }
            Runnable self = () -> card(p, id, back);
            Menu m = new Menu(plugin, p, 4, "&8✦ &6Жалоба #" + id, true).frame();
            m.set(4, icon(r));
            Menu.Req mod = Menu.Req.role(Role.MODERATOR, "kryvanta.reports");
            m.button(10, Items.of(Material.ORANGE_DYE).name("&6Взять в работу").build(), mod, (pl, c) -> {
                plugin.reports().setStatus(pl, id, "IN_PROGRESS", null);
                pl.closeInventory();
            });
            m.button(11, Items.of(Material.LIME_DYE).name("&aРешена: нарушитель наказан").build(), mod, (pl, c) -> {
                plugin.reports().setStatus(pl, id, "RESOLVED", "нарушитель наказан");
                pl.closeInventory();
            });
            m.button(12, Items.of(Material.LIGHT_GRAY_DYE).name("&aРешена: нарушений нет").build(), mod, (pl, c) -> {
                plugin.reports().setStatus(pl, id, "RESOLVED", "нарушений не найдено");
                pl.closeInventory();
            });
            m.button(13, Items.of(Material.RED_DYE).name("&cОтклонить").lore("&7Ложная или пустая жалоба.").build(), mod, (pl, c) -> {
                plugin.reports().setStatus(pl, id, "REJECTED", "отклонена");
                pl.closeInventory();
            });
            m.button(14, Items.of(Material.WRITABLE_BOOK).name("&eСвой итог").lore("&7Написать решение в чат.").build(), mod,
                    (pl, c) -> plugin.prompt().ask(pl, "Итог по жалобе #" + id + ":", t -> plugin.reports().setStatus(pl, id, "RESOLVED", t)));
            m.button(15, Items.head(null, r.target()).name("&fДействия с " + r.target()).lore("&7Профиль, мут, бан…").build(), Menu.Req.role(Role.HELPER, "kryvanta.punish.info"),
                    (pl, c) -> plugin.playerMenus().actions(pl, r.target(), self));
            m.button(16, Items.of(Material.ENDER_PEARL).name("&9Телепорт к нарушителю").lore("&8/tp (Admin)").build(), Menu.Req.role(Role.ADMIN, null), (pl, c) -> {
                pl.closeInventory();
                pl.performCommand("tp " + r.target());
            });
            Gui.nav(m, back);
            m.button(27, Gui.back(), Menu.Req.NONE, (pl, c) -> back.run());
            m.button(35, Gui.close(), Menu.Req.NONE, (pl, c) -> pl.closeInventory());
            m.open(p);
        }));
    }
}
