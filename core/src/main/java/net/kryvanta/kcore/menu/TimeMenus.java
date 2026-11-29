package net.kryvanta.kcore.menu;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.staff.StaffSession;
import net.kryvanta.kcore.stats.DailyReports;
import net.kryvanta.kcore.stats.StaffStats;
import net.kryvanta.kcore.util.Items;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** /stafftime и раздел STAFF ACTIVITY: периоды, сессии, входы/выходы, нарушения, график, дневные отчёты. */
public final class TimeMenus {
    private final KryvantaCore plugin;

    public TimeMenus(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    /** Owner или тот, кому владелец разрешил /stafftime. */
    public boolean hasAccess(Player p) {
        return plugin.roles().role(p) == Role.OWNER || plugin.admin().hasTimeAccess(p.getUniqueId());
    }

    public void main(Player p, Runnable back) {
        Runnable self = () -> main(p, back);
        Menu m = new Menu(plugin, p, 5, "&8✦ &6&lSTAFF ACTIVITY", false).frame();
        m.set(4, Items.of(Material.CLOCK).name("&6&lРабочее время персонала").lore("&7Время хранится в UTC,", "&7показывается по " + plugin.settings().zone,
                "&7Офлайн не считается.").glow(true).build());
        Menu.Req r = Menu.Req.NONE;
        StaffStats.Period[] ps = StaffStats.Period.values();
        int[] slots = {10, 11, 12, 13, 14};
        Material[] icons = {Material.CLOCK, Material.COMPASS, Material.MAP, Material.FILLED_MAP, Material.BOOKSHELF};
        for (int i = 0; i < ps.length; i++) {
            StaffStats.Period pd = ps[i];
            m.button(slots[i], Items.of(icons[i]).name("&e" + (i + 1) + ". " + pd.ru).build(), r, (pl, c) -> period(pl, pd, null, self));
        }
        m.button(15, Items.of(Material.LIME_DYE).name("&a6. Онлайн-персонал").lore("&7Кто сейчас на смене.").build(), r, (pl, c) -> online(pl, self));
        m.button(16, Items.of(Material.OAK_DOOR).name("&a7. История входов в Staff Mode").build(), r, (pl, c) -> entries(pl, true, self));
        m.button(19, Items.of(Material.IRON_DOOR).name("&c8. История выходов из Staff Mode").build(), r, (pl, c) -> entries(pl, false, self));
        m.button(20, Items.of(Material.REDSTONE_TORCH).name("&c9. Нарушения сотрудников").lore("&7Тревоги и отказы доступа.").build(), r, (pl, c) -> violations(pl, self));
        m.button(21, Items.of(Material.BARRIER).name("&7Не заходили сегодня").build(), r, (pl, c) -> notWorked(pl, self));
        m.button(22, Items.of(Material.LECTERN).name("&6График за 7 дней").lore("&7Столбики по дням, весь персонал.").build(), r, (pl, c) -> chart(pl, null, "весь персонал", self));
        m.button(23, Items.of(Material.FILLED_MAP).name("&6Дневные отчёты").build(), r, (pl, c) -> dailyReports(pl, self));
        m.button(24, Items.of(Material.WRITABLE_BOOK).name("&6Отчёт за сегодня в чат").lore("&8/stafftime today").build(), r, (pl, c) -> {
            pl.closeInventory();
            pl.performCommand("stafftime today");
        });
        m.button(25, Items.of(Material.SPYGLASS).name("&6Доступ к статистике").build(), new Menu.Req(Role.OWNER, Set.of(), null, false),
                (pl, c) -> plugin.staffMenus().timeAccess(pl, self));
        Gui.nav(m, back);
        m.button(36, Gui.back(), Menu.Req.NONE, (pl, c) -> {
            if (back != null) back.run();
            else pl.closeInventory();
        });
        m.button(44, Gui.close(), Menu.Req.NONE, (pl, c) -> pl.closeInventory());
        m.open(p);
    }

    /** Период: сотрудники по должностям; scope — только эти должности (для SRAdmin). */
    public void period(Player p, StaffStats.Period pd, Set<Role> scope, Runnable back) {
        StaffStats.Range r = plugin.stats().range(pd);
        plugin.stats().compute(r).thenAccept(rows -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            long total = 0;
            Runnable self = () -> period(p, pd, scope, back);
            for (StaffStats.Row x : rows) {
                if (scope != null && (x.role == null || !scope.contains(x.role))) continue;
                total += x.timeMs;
                e.add(new Gui.Entry(rowIcon(x), Menu.Req.NONE, (pl, c) -> staffDetail(pl, x.uuid, x.name, self)));
            }
            boolean work = scope != null;
            Gui.list(plugin, p, "&8✦ &e" + r.title(), e, 0, work, back,
                    Items.of(Material.CLOCK).name("&6" + r.title()).lore("&7Всего отработано: &e" + Text.duration(total), "&7Сотрудников: &f" + e.size()).build());
        }));
    }

    private org.bukkit.inventory.ItemStack rowIcon(StaffStats.Row x) {
        List<String> lore = new ArrayList<>();
        lore.add("&7Должность: " + (x.role == null ? "&8—" : x.role.color + x.role.title));
        lore.add("&7Время: " + (x.timeMs > 0 ? "&e" + Text.duration(x.timeMs) : "&8не заходил в рабочий режим"));
        lore.add("&7Смен: &f" + x.sessions + (x.incomplete > 0 ? " &8(&6незавершённых " + x.incomplete + "&8)" : ""));
        lore.add("&7Действий: &f" + x.actions + " &8| &7наказаний: &f" + x.punishments + " &8| &7жалоб: &f" + x.reports);
        if (x.denied > 0) lore.add("&cОтказов доступа: " + x.denied);
        if (x.online) lore.add("&a● работает сейчас");
        lore.add("");
        lore.add("&eНажмите — все сессии");
        UUID u = null;
        try {
            u = UUID.fromString(x.uuid);
        } catch (Exception ignored) {
        }
        return Items.head(u, x.name).name((x.role == null ? "&7" : x.role.color) + x.name).lore(lore).build();
    }

    public void staffDetail(Player p, String uuid, String name, Runnable back) {
        plugin.stats().sessions(uuid, 0, 112, true).thenAccept(list -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            Runnable self = () -> staffDetail(p, uuid, name, back);
            e.add(new Gui.Entry(Items.of(Material.LECTERN).name("&6График за 7 дней").build(), Menu.Req.NONE, (pl, c) -> chart(pl, uuid, name, self)));
            long total = 0;
            for (StaffStats.SessionRow s : list) {
                total += s.open() ? 0 : s.duration();
                e.add(Gui.Entry.info(sessionIcon(s)));
            }
            Gui.list(plugin, p, "&8✦ &eСмены: &f" + name, e, 0, false, back,
                    Items.of(Material.CLOCK).name("&6" + name).lore("&7Смен в списке: &f" + list.size(), "&7Сумма закрытых: &e" + Text.duration(total)).build());
        }));
    }

    private org.bukkit.inventory.ItemStack sessionIcon(StaffStats.SessionRow s) {
        var z = plugin.settings().zone;
        List<String> lore = new ArrayList<>();
        lore.add("&7Должность: &f" + s.role());
        lore.add("&7Вход: &f" + Text.dateTime(s.start(), z));
        lore.add("&7Выход: " + (s.open() ? "&aидёт сейчас" : "&f" + Text.dateTime(s.end(), z)));
        lore.add("&7Длительность: &e" + Text.duration(s.open() ? System.currentTimeMillis() - s.start() : s.duration()));
        lore.add("&7Завершена: &f" + StaffSession.EndReason.ru(s.reason()));
        lore.add("&7Действий: &f" + s.actions() + " &8| &7наказаний: &f" + s.punishments() + " &8| &7жалоб: &f" + s.reports());
        boolean incomplete = !s.open() && s.reason() != null && !"MANUAL".equals(s.reason());
        return Items.of(s.open() ? Material.LIME_DYE : incomplete ? Material.ORANGE_DYE : Material.CLOCK)
                .name("&f" + s.name() + " &8#" + s.id() + (incomplete ? " &6(незавершённая)" : "")).lore(lore).build();
    }

    public void online(Player p, Runnable back) {
        List<Gui.Entry> e = new ArrayList<>();
        for (StaffSession s : plugin.staff().sessions()) {
            e.add(new Gui.Entry(Items.head(s.uuid, s.name).name(s.role.color + s.name).lore("&7Должность: " + s.role.color + s.role.title,
                    "&7Начал: &f" + Text.time(s.start, plugin.settings().zone), "&7На смене: &a" + Text.duration(s.length()),
                    "&7Действий: &f" + s.actions.get() + " &8| &7наказаний: &f" + s.punishments.get()).build(), Menu.Req.NONE,
                    (pl, c) -> staffDetail(pl, s.uuid.toString(), s.name, () -> online(pl, back))));
        }
        Gui.list(plugin, p, "&8✦ &aОнлайн-персонал на смене", e, 0, false, back, null);
    }

    public void entries(Player p, boolean starts, Runnable back) {
        plugin.stats().sessions(null, System.currentTimeMillis() - 30L * 86_400_000L, 168, starts).thenAccept(list -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            for (StaffStats.SessionRow s : list) {
                if (!starts && s.open()) continue;
                e.add(Gui.Entry.info(sessionIcon(s)));
            }
            Gui.list(plugin, p, starts ? "&8✦ &aВходы в Staff Mode" : "&8✦ &cВыходы из Staff Mode", e, 0, false, back, null);
        }));
    }

    public void violations(Player p, Runnable back) {
        plugin.stats().alerts(84).thenCombine(plugin.stats().actions(null, true, 84), (alerts, denied) -> new Object[]{alerts, denied})
                .thenAccept(a -> Gui.main(plugin, () -> {
                    List<Gui.Entry> e = new ArrayList<>();
                    @SuppressWarnings("unchecked") List<StaffStats.AlertRow> alerts = (List<StaffStats.AlertRow>) a[0];
                    @SuppressWarnings("unchecked") List<StaffStats.ActionRow> denied = (List<StaffStats.ActionRow>) a[1];
                    for (StaffStats.AlertRow x : alerts) {
                        e.add(Gui.Entry.info(Items.of(Material.REDSTONE_TORCH).name("&c⚠ " + x.name()).lore("&e" + net.kryvanta.kcore.staff.Journal.alertTitle(x.type()),
                                x.details() == null ? "" : "&7" + x.details(), "&8" + Text.dateTime(x.time(), plugin.settings().zone)).build()));
                    }
                    for (StaffStats.ActionRow x : denied) {
                        e.add(Gui.Entry.info(Items.of(Material.RED_DYE).name("&cОтказ: &f" + x.name()).lore("&f" + Text.cut(x.command(), 40),
                                "&8" + Text.dateTime(x.time(), plugin.settings().zone)).build()));
                    }
                    Gui.list(plugin, p, "&8✦ &cНарушения сотрудников", e, 0, false, back, null);
                }));
    }

    public void notWorked(Player p, Runnable back) {
        plugin.stats().compute(plugin.stats().range(StaffStats.Period.TODAY)).thenAccept(rows -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            for (StaffStats.Row x : rows) if (x.timeMs <= 0 && x.role != null) e.add(Gui.Entry.info(rowIcon(x)));
            Gui.list(plugin, p, "&8✦ &7Не заходили в Staff Mode сегодня", e, 0, false, back, null);
        }));
    }

    /** График: 7 столбцов-дней, высота — время работы. */
    public void chart(Player p, String uuid, String title, Runnable back) {
        plugin.stats().daily(uuid, 7).thenAccept(days -> Gui.main(plugin, () -> {
            Menu m = new Menu(plugin, p, 6, "&8✦ &6График: &f" + title, false).frame();
            long max = 1;
            for (long d : days) max = Math.max(max, d);
            LocalDate today = LocalDate.now(plugin.settings().zone);
            DateTimeFormatter f = DateTimeFormatter.ofPattern("dd.MM");
            for (int i = 0; i < 7; i++) {
                int col = 1 + i;
                int height = days[i] <= 0 ? 0 : (int) Math.max(1, Math.round(days[i] * 4.0 / max));
                String day = today.minusDays(6 - i).format(f);
                Material bar = days[i] >= max * 0.75 ? Material.LIME_STAINED_GLASS_PANE : days[i] >= max * 0.4 ? Material.YELLOW_STAINED_GLASS_PANE : Material.ORANGE_STAINED_GLASS_PANE;
                for (int h = 0; h < 4; h++) {
                    int row = 4 - h; // ряды 4..1 снизу вверх
                    if (h < height) m.set(row * 9 + col, Items.of(bar).name("&f" + day + " &8— &e" + Text.duration(days[i])).build());
                    else m.set(row * 9 + col, Items.filler(Material.GRAY_STAINED_GLASS_PANE));
                }
                m.set(5 * 9 + col, Items.of(Material.CLOCK).name("&f" + day).lore("&e" + Text.duration(days[i])).amount(Math.max(1, (int) Math.min(64, days[i] / 3_600_000L))).build());
            }
            long sum = 0;
            for (long d : days) sum += d;
            m.set(4, Items.of(Material.LECTERN).name("&6За 7 дней: &e" + Text.duration(sum)).lore("&7В среднем в день: &f" + Text.duration(sum / 7)).build());
            m.button(45, Gui.back(), Menu.Req.NONE, (pl, c) -> back.run());
            m.button(53, Gui.close(), Menu.Req.NONE, (pl, c) -> pl.closeInventory());
            m.open(p);
        }));
    }

    public void dailyReports(Player p, Runnable back) {
        plugin.daily().list(60).thenAccept(list -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            for (DailyReports.Report r : list) {
                String[] lines = r.text().split("\n");
                List<String> lore = new ArrayList<>();
                for (int i = 1; i < Math.min(lines.length, 14); i++) lore.add(lines[i].isEmpty() ? " " : lines[i]);
                lore.add("&eНажмите — полный отчёт в чат");
                e.add(new Gui.Entry(Items.of(Material.FILLED_MAP).name("&6Отчёт за " + r.day()).lore(lore).build(), Menu.Req.NONE, (pl, c) -> {
                    pl.closeInventory();
                    for (String l : lines) pl.sendMessage(Text.color(l));
                }));
            }
            Gui.list(plugin, p, "&8✦ &6Дневные отчёты", e, 0, false, back, null);
        }));
    }

    /** «Мой рабочий день» для любого сотрудника. */
    public void self(Player p, Runnable back) {
        StaffStats.Range r = plugin.stats().range(StaffStats.Period.TODAY);
        plugin.stats().compute(r).thenAccept(rows -> Gui.main(plugin, () -> {
            StaffStats.Row me = null;
            for (StaffStats.Row x : rows) if (x.uuid.equals(p.getUniqueId().toString())) me = x;
            Menu m = new Menu(plugin, p, 3, "&8✦ &eМой рабочий день", false).frame();
            StaffSession s = plugin.staff().session(p.getUniqueId());
            m.set(11, Items.of(Material.CLOCK).name("&eСегодня: &f" + Text.duration(me == null ? 0 : me.timeMs)).lore("&7Смен: &f" + (me == null ? 0 : me.sessions)).build());
            m.set(13, Items.of(Material.IRON_SWORD).name("&cНаказаний: &f" + (me == null ? 0 : me.punishments)).lore("&7Действий: &f" + (me == null ? 0 : me.actions),
                    "&7Жалоб обработано: &f" + (me == null ? 0 : me.reports)).build());
            m.set(15, Items.of(s == null ? Material.GRAY_DYE : Material.LIME_DYE).name(s == null ? "&7Смена не идёт" : "&aТекущая смена: " + Text.duration(s.length())).build());
            m.button(18, Gui.back(), Menu.Req.NONE, (pl, c) -> back.run());
            m.button(26, Gui.close(), Menu.Req.NONE, (pl, c) -> pl.closeInventory());
            m.open(p);
        }));
    }
}
