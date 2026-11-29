package net.kryvanta.kcore.menu;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.guard.CommandRules;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.staff.StaffSession;
import net.kryvanta.kcore.util.Items;
import net.kryvanta.kcore.util.Text;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** /work: меню KRYVANTA STAFF SYSTEM, подтверждение начала и конца смены. */
public final class WorkMenus {
    private final KryvantaCore plugin;

    public WorkMenus(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    public void open(Player p) {
        StaffSession s = plugin.staff().session(p.getUniqueId());
        if (s != null) {
            confirmExit(p, s);
            return;
        }
        Role role = plugin.roles().role(p);
        Menu m = new Menu(plugin, p, 5, "&8✦ &6&lKRYVANTA &5STAFF SYSTEM", false).frame();
        m.set(4, Items.of(Material.NETHER_STAR).name("&6&lKRYVANTA STAFF SYSTEM")
                .lore("&7Рабочий режим персонала.", "&7Служебные команды и меню работают", "&7только на смене. Всё время и действия", "&7записываются в журнал.").glow(true).build());
        if (role == null) {
            m.set(22, Items.of(Material.BARRIER).name("&cУ вас нет должности персонала").lore("&7Должность выдаётся группой LuckPerms.").build());
            Gui.nav(m, null);
            m.open(p);
            return;
        }
        String problem = plugin.staff().enterProblem(p);
        m.button(20, Items.of(problem == null ? Material.LIME_CONCRETE : Material.GRAY_CONCRETE)
                        .name(problem == null ? "&a&l▶ Войти в рабочий режим" : "&7Войти в рабочий режим")
                        .lore(problem == null ? List.of("&7Нажмите, чтобы начать смену.", "", "&eПотребуется подтверждение.")
                                : List.of(Text.color(problem).replace("\n", " "))).build(),
                Menu.Req.NONE, (pl, c) -> confirmEnter(pl));
        m.button(21, Items.of(role.icon).name("&6Моя должность").lore(roleLore(p, role)).build(), Menu.Req.NONE, (pl, c) -> {});
        m.button(22, Items.of(Material.SHIELD).name("&9Мои разрешения").lore("&7Какие служебные команды", "&7доступны вашей должности.").build(),
                Menu.Req.NONE, (pl, c) -> permissions(pl, role));
        m.button(23, Items.of(Material.CLOCK).name("&eРабочее время сегодня").lore("&7Загрузка…").build(), Menu.Req.NONE, (pl, c) -> {});
        m.button(24, Items.of(Material.WRITTEN_BOOK).name("&dИнструкции").lore("&7Правила работы для вашей должности.").build(),
                Menu.Req.NONE, (pl, c) -> instructions(pl, role));
        m.button(40, Items.of(Material.BARRIER).name("&cВыйти из меню").build(), Menu.Req.NONE, (pl, c) -> pl.closeInventory());
        m.open(p);
        plugin.stats().daily(p.getUniqueId().toString(), 1).thenAccept(d -> Gui.main(plugin, () -> {
            if (p.getOpenInventory().getTopInventory().getHolder() == m) {
                m.set(23, Items.of(Material.CLOCK).name("&eРабочее время сегодня").lore("&f" + Text.duration(d[0])).build());
            }
        }));
    }

    private List<String> roleLore(Player p, Role role) {
        List<String> l = new ArrayList<>();
        l.add("&7Должность: " + role.color + role.ru + " &8(" + role.title + ")");
        l.add("&7Ветка: &f" + (role.track == Role.Track.TECH ? "техническая" : role.track == Role.Track.MOD ? "модерация" : "все"));
        l.add("&7Меню: &e/" + role.menuCommand);
        l.add("&7Рабочий префикс: " + plugin.settings().workPrefix.get(role));
        if (plugin.admin().isBlocked(p.getUniqueId())) l.add("&c⚠ Доступ заблокирован");
        return l;
    }

    public void confirmEnter(Player p) {
        Role role = plugin.roles().role(p);
        if (role == null) return;
        Gui.confirm(plugin, p, "&8✦ &6Начать смену?", Items.of(Material.CLOCK).name("&6Начать рабочую смену")
                        .lore("&7Должность: " + role.color + role.ru, "", "&7• служебные команды станут доступны",
                                "&7• в табе появится " + plugin.settings().workPrefix.get(role), "&7• время смены начнёт считаться",
                                "&7• все действия пишутся в журнал").build(),
                "Начать смену", false, pl -> plugin.staff().enter(pl), () -> open(p));
    }

    public void confirmExit(Player p, StaffSession s) {
        Gui.confirm(plugin, p, "&8✦ &cЗавершить смену?", Items.of(Material.CLOCK).name("&cЗавершить рабочую смену?")
                        .lore("&7Вы на смене: &e" + Text.duration(s.length()), "&7Действий: &f" + s.actions.get() + " &8| &7наказаний: &f" + s.punishments.get()
                                        + " &8| &7жалоб: &f" + s.reports.get(), "",
                                "&c⚠ Служебные команды и меню будут отключены.", "&7Игровой режим и состояние вернутся.").build(),
                "Завершить смену", false, pl -> plugin.staff().exit(pl, StaffSession.EndReason.MANUAL, null), null);
    }

    private void permissions(Player p, Role role) {
        List<Gui.Entry> e = new ArrayList<>();
        for (Role r : new Role[]{Role.HELPER, Role.MODERATOR, Role.ADMIN, Role.SRADMIN, Role.TECH, Role.TECHADMIN, Role.OWNER}) {
            for (Map.Entry<String, CommandRules.Rule> en : plugin.guard().rules().rules().entrySet()) {
                CommandRules.Rule rule = en.getValue();
                Role level = rule.role() != null ? rule.role() : rule.roles().isEmpty() ? null : rule.roles().iterator().next();
                if (level != r || "gamemode".equals(rule.special())) continue;
                boolean ok = rule.allows(role);
                e.add(Gui.Entry.info(Items.of(ok ? Material.LIME_DYE : Material.GRAY_DYE).name((ok ? "&a/" : "&8/") + en.getKey())
                        .lore("&7Должность: &f" + rule.needText(), "&7Рабочий режим: " + (rule.work() ? "&eнужен" : "&7не нужен"),
                                ok ? "&a✔ доступно" : "&c✖ недоступно").build()));
            }
        }
        boolean spec = role.covers(plugin.guard().rules().gmSpectator);
        e.add(0, Gui.Entry.info(Items.of(spec ? Material.ENDER_EYE : Material.GRAY_DYE).name((spec ? "&a" : "&8") + "/gamemode 3")
                .lore("&7Спектатор — с " + plugin.guard().rules().gmSpectator.upper(), "&7Режимы 0, 1, 2 — только " + plugin.guard().rules().gmOther.upper()).build()));
        Gui.list(plugin, p, "&8✦ &9Мои разрешения", e, 0, false, () -> open(p),
                Items.of(Material.SHIELD).name("&9Разрешения: " + role.color + role.title).lore("&7Зелёные — доступны на смене.").build());
    }

    public void instructions(Player p, Role role) {
        List<Component> pages = new ArrayList<>();
        pages.add(Text.c("&6&lKRYVANTA STAFF\n\n&0Должность: " + role.ru + "\n\n&0Смена: /work\nМеню: /" + role.menuCommand
                + "\n\n&0Без рабочего режима служебные команды не работают."));
        pages.add(Text.c("&4&lПравила\n\n&01. Наказывай только по правилам и с причиной.\n2. Не наказывай без проверки.\n"
                + "3. Не трогай сотрудников своей и старшей должности.\n4. Всё пишется в журнал."));
        String text = switch (role) {
            case HELPER -> "&2&lHelper\n\n&0Мут, кик, freeze, тюрьма, staff-чат, профиль игрока. Помогай новичкам. Баны — к Admin.";
            case MODERATOR -> "&9&lModerator\n\n&0Всё Helper + жалобы, история, варны, временный мут, vanish, /gamemode 3, invsee.";
            case ADMIN -> "&c&lAdmin\n\n&0Всё Moderator + баны (в т.ч. IP), разбан, снятие мута, телепорты, heal/feed/clear, полный профиль.";
            case SRADMIN -> "&5&lSRAdmin\n\n&0Всё Admin + управление Helper и Moderator, контроль Admin и смен, отмена ошибочных наказаний, заметки, подозрительные действия.";
            case TECH -> "&3&lTech\n\n&0TPS, MSPT, RAM, плагины, конфиги, ошибки, диагностика. Наказаний и смены должностей нет.";
            case TECHADMIN -> "&3&lTechAdmin\n\n&0Всё Tech + технические сотрудники, настройки KRYVANTA CORE, зависимости, интеграции, логи.";
            case OWNER -> "&4&lOwner\n\n&0Полный доступ. /stafftime — статистика персонала. /op, /lp — только у Owner.";
        };
        pages.add(Text.c(text));
        p.closeInventory();
        p.openBook(Book.book(Text.c("Инструкции KRYVANTA"), Text.c("KRYVANTA"), pages));
    }
}
