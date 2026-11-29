package net.kryvanta.kcore.menu;

import java.util.EnumSet;
import java.util.List;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.staff.StaffSession;
import net.kryvanta.kcore.stats.StaffStats;
import net.kryvanta.kcore.util.Items;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/**
 * Меню должностей: /helpermenu, /modmenu, /adminmenu, /sradminmenu, /techmenu, /techadminmenu, /ownermenu.
 * Каждое меню строится под свою должность. Owner может открыть любое — в режиме просмотра, при этом
 * каждая кнопка всё равно проверяет его собственные права.
 */
public final class RoleMenus {
    private final KryvantaCore plugin;

    public RoleMenus(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    /** Проверка открытия: настоящая должность, права, смена, блокировка. null — можно. */
    public String openProblem(Player p, Role menu) {
        Role role = plugin.roles().role(p);
        if (role == null) return net.kryvanta.kcore.guard.CommandGuard.noAccess(menu.upper());
        if (role != menu && role != Role.OWNER) {
            return "&cЭто меню другой должности.\n&7Необходимая должность: " + menu.upper() + ". Ваше меню: &e/" + role.menuCommand;
        }
        if (plugin.admin().isBlocked(p.getUniqueId())) return "&cВаш доступ персонала заблокирован.";
        String node = "kryvanta.menu." + menu.key;
        if (role != Role.OWNER && !p.hasPermission(node)) return "&cНет права &7" + node + "&c в LuckPerms.";
        boolean needWork = plugin.settings().bool("staff-mode.menus-require-work", true)
                && (role != Role.OWNER || plugin.settings().bool("staff-mode.owner-requires-work", true));
        if (needWork && !plugin.staff().isWorking(p)) return net.kryvanta.kcore.guard.CommandGuard.noWork();
        return null;
    }

    private static Material accent(Role r) {
        return switch (r) {
            case HELPER -> Material.LIME_STAINED_GLASS_PANE;
            case MODERATOR -> Material.LIGHT_BLUE_STAINED_GLASS_PANE;
            case ADMIN -> Material.RED_STAINED_GLASS_PANE;
            case SRADMIN -> Material.MAGENTA_STAINED_GLASS_PANE;
            case TECH -> Material.CYAN_STAINED_GLASS_PANE;
            case TECHADMIN -> Material.BLUE_STAINED_GLASS_PANE;
            case OWNER -> Material.YELLOW_STAINED_GLASS_PANE;
        };
    }

    public void open(Player p, Role menu) {
        Role viewer = plugin.roles().role(p);
        boolean viewMode = viewer != menu;
        Menu m = new Menu(plugin, p, 6, "&8✦ &6&lKRYVANTA &8| " + menu.color + "&l" + menu.title + (viewMode ? " &8(просмотр)" : ""), true).frame();
        for (int s : new int[]{1, 2, 3, 5, 6, 7, 46, 47, 51, 52}) m.set(s, Items.filler(accent(menu)));
        StaffSession ss = plugin.staff().session(p.getUniqueId());
        m.set(4, Items.of(menu.icon).name(menu.color + "&l" + menu.ru.toUpperCase())
                .lore("&7Сотрудник: &f" + p.getName(), "&7Должность: " + (viewer == null ? "&c—" : viewer.color + viewer.title),
                        ss == null ? "&7Смена: &cне идёт" : "&7Смена: &a" + Text.duration(ss.length()),
                        viewMode ? "&e⚠ Режим просмотра Owner: действия проверяют ваши права" : "&8KRYVANTA STAFF SYSTEM").glow(true).build());

        switch (menu) {
            case OWNER -> owner(m, p);
            case TECH, TECHADMIN -> tech(m, p, menu);
            default -> moderation(m, p, menu);
        }
        m.button(49, Items.of(Material.RED_BED).name("&cЗавершить смену").lore("&7С подтверждением.").build(), Menu.Req.NONE,
                (pl, c) -> plugin.workMenus().open(pl));
        m.button(53, Gui.close(), Menu.Req.NONE, (pl, c) -> pl.closeInventory());
        m.open(p);
    }

    // ---------------------------------------------------------------- модерация

    private void moderation(Menu m, Player p, Role menu) {
        Runnable back = () -> open(p, menu);
        m.button(10, Items.of(Material.PLAYER_HEAD).name("&aОнлайн-игроки").lore("&7Профиль и действия с игроком:", "&7мут, кик, freeze, тюрьма…").build(),
                Menu.Req.role(Role.HELPER, "kryvanta.punish.info"), (pl, c) -> plugin.playerMenus().online(pl, 0, back));
        m.button(13, Items.of(Material.CLOCK).name("&eМой рабочий день").lore("&7Время и действия за сегодня.").build(),
                Menu.Req.onDuty(), (pl, c) -> plugin.timeMenus().self(pl, back));
        m.button(14, Items.of(Material.PAPER).name("&dStaff-чат").lore(plugin.staffChat().toggled(p) ? "&aВключён: всё, что пишете, идёт персоналу" : "&7Нажмите: писать только персоналу",
                "&7Или: &e/sc <сообщение>").build(), Menu.Req.role(Role.HELPER, "kryvanta.staffchat"), (pl, c) -> {
            plugin.staffChat().toggle(pl);
            open(pl, menu);
        });
        m.button(15, Items.of(Material.PACKED_ICE).name("&bЗамороженные").lore("&7Кто сейчас заморожен.").build(),
                Menu.Req.role(Role.HELPER, "kryvanta.freeze"), (pl, c) -> plugin.playerMenus().frozen(pl, back));
        m.button(16, Items.of(Material.WRITTEN_BOOK).name("&dИнструкции").build(), Menu.Req.NONE, (pl, c) -> plugin.workMenus().instructions(pl, menu));
        m.button(21, Items.of(Material.TARGET).name("&4Алерты Grim").lore("&7Включить/выключить уведомления античита", "&8/grim alerts").build(),
                Menu.Req.role(Role.HELPER, null), (pl, c) -> pl.performCommand("grim alerts"));
        m.button(22, Items.of(Material.SPYGLASS).name("&6Инспектор CoreProtect").lore("&7Кто ломал и ставил блоки", "&8/co i").build(),
                Menu.Req.role(Role.HELPER, null), (pl, c) -> {
                    pl.closeInventory();
                    pl.performCommand("co i");
                });

        if (menu.covers(Role.MODERATOR) || menu == Role.OWNER) {
            m.button(11, Items.of(Material.WRITABLE_BOOK).name("&6Жалобы").lore("&7Новые и в работе.").build(),
                    Menu.Req.role(Role.MODERATOR, "kryvanta.reports"), (pl, c) -> plugin.reportMenus().list(pl, true, back));
            m.button(12, Items.of(Material.BOOK).name("&eИстория наказаний").lore("&7Последние наказания на сервере.").build(),
                    Menu.Req.role(Role.MODERATOR, "kryvanta.punish.history"), (pl, c) -> plugin.playerMenus().recent(pl, back));
            m.button(19, Items.of(Material.ENDER_EYE).name("&5Vanish").lore("&7Скрыться от игроков", "&8/vanish").build(),
                    Menu.Req.role(Role.MODERATOR, null), (pl, c) -> pl.performCommand("vanish"));
            m.button(20, Items.of(Material.ENDER_PEARL).name("&3Наблюдение").lore("&7Спектатор и обратно.", "&7При конце смены режим вернётся сам.").build(),
                    Menu.Req.role(Role.MODERATOR, null), (pl, c) -> {
                        pl.closeInventory();
                        plugin.staff().toggleSpectate(pl);
                    });
        } else {
            m.locked(11, "Жалобы", "с Moderator");
            m.locked(12, "История наказаний", "с Moderator");
            m.locked(19, "Vanish", "с Moderator");
            m.locked(20, "Наблюдение", "с Moderator");
        }
        if (menu.covers(Role.ADMIN)) {
            m.button(23, Items.of(Material.IRON_SWORD).name("&cБаны").lore("&7Список заблокированных игроков.").build(),
                    Menu.Req.role(Role.ADMIN, null), (pl, c) -> plugin.playerMenus().bans(pl, back));
            m.button(24, Items.of(Material.COMPASS).name("&cНайти игрока").lore("&7Профиль офлайн-игрока по нику.").build(),
                    Menu.Req.role(Role.ADMIN, "kryvanta.punish.info"), (pl, c) -> plugin.prompt().ask(pl, "Введите ник игрока:",
                            name -> plugin.playerMenus().actions(pl, name, back)));
        } else {
            m.locked(23, "Баны", "с Admin");
            m.locked(24, "Найти игрока", "с Admin");
        }
        if (menu.covers(Role.SRADMIN)) {
            EnumSet<Role> sub = EnumSet.of(Role.HELPER, Role.MODERATOR);
            m.button(28, Items.of(Material.SHIELD).name("&5Персонал: Helper и Moderator").lore("&7Должности, блокировка, смены.").build(),
                    Menu.Req.role(Role.SRADMIN, "kryvanta.staff.manage"), (pl, c) -> plugin.staffMenus().manage(pl, sub, back));
            m.button(29, Items.of(Material.IRON_CHESTPLATE).name("&5Контроль Admin").lore("&7Смены и действия администраторов.").build(),
                    Menu.Req.role(Role.SRADMIN, "kryvanta.staff.manage"), (pl, c) -> plugin.staffMenus().manage(pl, EnumSet.of(Role.ADMIN), back));
            m.button(30, Items.of(Material.LEVER).name("&5Контроль Staff Mode").lore("&7Кто сейчас на смене.", "&7Завершить чужую смену.").build(),
                    Menu.Req.role(Role.SRADMIN, "kryvanta.staff.control"), (pl, c) -> plugin.staffMenus().active(pl, back));
            m.button(31, Items.of(Material.REDSTONE_TORCH).name("&5Подозрительные действия").lore("&7Тревоги по сотрудникам.").build(),
                    Menu.Req.role(Role.SRADMIN, "kryvanta.staff.alerts"), (pl, c) -> plugin.staffMenus().alerts(pl, back));
            m.button(32, Items.of(Material.FILLED_MAP).name("&5Административные отчёты").lore("&7Дневные отчёты персонала.").build(),
                    Menu.Req.role(Role.SRADMIN, "kryvanta.staff.manage"), (pl, c) -> plugin.timeMenus().dailyReports(pl, back));
            m.button(33, Items.of(Material.CLOCK).name("&5Рабочее время персонала").lore("&7Helper, Moderator, Admin за сегодня.").build(),
                    Menu.Req.role(Role.SRADMIN, "kryvanta.staff.manage"), (pl, c) -> plugin.timeMenus().period(pl, StaffStats.Period.TODAY,
                            EnumSet.of(Role.HELPER, Role.MODERATOR, Role.ADMIN), back));
            m.button(34, Items.of(Material.CHISELED_BOOKSHELF).name("&5Все жалобы").lore("&7Включая закрытые.").build(),
                    Menu.Req.role(Role.SRADMIN, "kryvanta.reports"), (pl, c) -> plugin.reportMenus().list(pl, false, back));
            m.button(37, Items.of(Material.MILK_BUCKET).name("&5Отмена ошибочных наказаний").lore("&7Последние наказания → отменить.").build(),
                    Menu.Req.role(Role.SRADMIN, "kryvanta.punish.revoke"), (pl, c) -> plugin.playerMenus().recent(pl, back));
            m.button(38, Items.of(Material.NAME_TAG).name("&5Внутренние заметки").lore("&7Заметки об игроках (видит персонал).", "&7Добавить: через профиль игрока").build(),
                    Menu.Req.role(Role.SRADMIN, "kryvanta.notes"), (pl, c) -> plugin.playerMenus().online(pl, 0, back));
        } else if (menu != Role.OWNER) {
            m.locked(28, "Управление персоналом", "с SRAdmin");
            m.locked(30, "Контроль Staff Mode", "с SRAdmin");
            m.locked(31, "Подозрительные действия", "с SRAdmin");
        }
    }

    // ---------------------------------------------------------------- техническая ветка

    private void tech(Menu m, Player p, Role menu) {
        Runnable back = () -> open(p, menu);
        Menu.Req t = Menu.Req.role(Role.TECH, "kryvanta.tech");
        m.button(10, Items.of(Material.REDSTONE).name("&bДиагностика").lore("&7TPS, MSPT, RAM, чанки, сущности.").build(), t,
                (pl, c) -> plugin.techMenus().diag(pl, back));
        m.button(11, Items.of(Material.COMMAND_BLOCK).name("&bПлагины").lore("&7Список, версии, выключенные,", "&7недостающие зависимости.").build(), t,
                (pl, c) -> plugin.techMenus().plugins(pl, back));
        m.button(12, Items.of(Material.PAPER).name("&bПроверка конфигураций").lore("&7Ошибки YAML во всех плагинах.").build(), t,
                (pl, c) -> plugin.techMenus().configs(pl, back));
        m.button(13, Items.of(Material.TNT).name("&bТехнические ошибки").lore("&7WARN и ERROR из лога сервера.").build(), t,
                (pl, c) -> plugin.techMenus().errors(pl, back));
        m.button(14, Items.of(Material.OBSERVER).name("&bДиагностика сервера").lore("&7Ядро, Java, миры, потоки.").build(), t,
                (pl, c) -> plugin.techMenus().diag(pl, back));
        m.button(15, Items.of(Material.CLOCK).name("&eМой рабочий день").build(), Menu.Req.onDuty(), (pl, c) -> plugin.timeMenus().self(pl, back));
        m.button(16, Items.of(Material.PAPER).name("&dStaff-чат").lore("&e/sc <сообщение>").build(), Menu.Req.any("kryvanta.staffchat", Role.TECH),
                (pl, c) -> {
                    plugin.staffChat().toggle(pl);
                    open(pl, menu);
                });
        if (menu.covers(Role.TECHADMIN)) {
            Menu.Req ta = Menu.Req.role(Role.TECHADMIN, "kryvanta.tech.admin");
            m.button(19, Items.of(Material.COMPARATOR).name("&3Технические сотрудники").lore("&7Tech: должность, блокировка, смены.").build(), ta,
                    (pl, c) -> plugin.staffMenus().manage(pl, EnumSet.of(Role.TECH), back));
            m.button(20, Items.of(Material.REPEATER).name("&3Настройки KRYVANTA CORE").lore("&7Защита, отчёты, уведомления.").build(), ta,
                    (pl, c) -> plugin.techMenus().coreSettings(pl, back));
            m.button(21, Items.of(Material.LANTERN).name("&3Диагностика зависимостей").lore("&7LuckPerms, TAB, PAPI, Essentials, Grim.").build(), ta,
                    (pl, c) -> plugin.techMenus().deps(pl, back));
            m.button(22, Items.of(Material.TRIPWIRE_HOOK).name("&3Интеграции").lore("&7Включить или выключить.").build(), ta,
                    (pl, c) -> plugin.techMenus().integrations(pl, back));
            m.button(23, Items.of(Material.KNOWLEDGE_BOOK).name("&3Техническая конфигурация").lore("&7Текущие настройки ядра.").build(), ta,
                    (pl, c) -> plugin.techMenus().techConfig(pl, back));
            m.button(24, Items.of(Material.WRITABLE_BOOK).name("&3Технические логи").lore("&7Последние строки лога сервера.").build(), ta,
                    (pl, c) -> plugin.techMenus().logs(pl, back));
        } else {
            m.locked(19, "Технические сотрудники", "с TechAdmin");
            m.locked(20, "Настройки KRYVANTA CORE", "с TechAdmin");
            m.locked(21, "Диагностика зависимостей", "с TechAdmin");
            m.locked(24, "Технические логи", "с TechAdmin");
        }
        m.set(31, Items.of(Material.IRON_BARS).name("&7Наказания и должности").lore("&cНе входят в техническую ветку.").build());
    }

    // ---------------------------------------------------------------- Owner

    private void owner(Menu m, Player p) {
        Runnable back = () -> open(p, Role.OWNER);
        Role[] menus = {Role.HELPER, Role.MODERATOR, Role.ADMIN, Role.SRADMIN, Role.TECH, Role.TECHADMIN};
        int[] slots = {10, 11, 12, 13, 14, 15};
        for (int i = 0; i < menus.length; i++) {
            Role r = menus[i];
            m.button(slots[i], Items.of(r.icon).name(r.color + "Меню " + r.title).lore("&7Открыть для просмотра и контроля.", "&8/" + r.menuCommand).build(),
                    new Menu.Req(Role.OWNER, java.util.Set.of(), null, true), (pl, c) -> open(pl, r));
        }
        Menu.Req own = new Menu.Req(Role.OWNER, java.util.Set.of(), null, true);
        m.button(16, Items.of(Material.CLOCK).name("&6&lSTAFF ACTIVITY").lore("&7Рабочее время персонала:", "&7сегодня, вчера, 7/30 дней, графики,",
                "&7входы и выходы, нарушения.", "&8/stafftime").glow(true).build(), own, (pl, c) -> plugin.timeMenus().main(pl, back));
        m.button(19, Items.of(Material.BOOK).name("&6Все логи").lore("&7Действия всего персонала.").build(), own, (pl, c) -> plugin.staffMenus().actions(pl, null, false, back));
        m.button(20, Items.of(Material.REDSTONE).name("&6Попытки запрещённых действий").lore("&7Отказы Command Permission Manager.").build(), own,
                (pl, c) -> plugin.staffMenus().actions(pl, null, true, back));
        m.button(21, Items.of(Material.LEVER).name("&6Настройки Staff Mode").lore("&7Что меняется на смене.").build(), own,
                (pl, c) -> plugin.techMenus().staffModeSettings(pl, back));
        m.button(22, Items.of(Material.IRON_SWORD).name("&6Настройки наказаний и жалоб").lore("&7Лимиты жалоб, варны, freeze.").build(), own,
                (pl, c) -> plugin.techMenus().punishSettings(pl, back));
        m.button(23, Items.of(Material.BEACON).name("&6LuckPerms").lore("&7Веб-редактор прав.", "&8/lp editor").build(), own, (pl, c) -> {
            pl.closeInventory();
            pl.performCommand("lp editor");
        });
        m.button(24, Items.of(Material.PLAYER_HEAD).name("&6Должности").lore("&7Весь персонал: назначить, снять,", "&7заблокировать.").build(), own,
                (pl, c) -> plugin.staffMenus().manage(pl, EnumSet.allOf(Role.class), back));
        m.button(25, Items.of(Material.SPYGLASS).name("&6Доступ к статистике").lore("&7Кому разрешён /stafftime.").build(), own,
                (pl, c) -> plugin.staffMenus().timeAccess(pl, back));
        m.button(28, Items.of(Material.PLAYER_HEAD).name("&aОнлайн-игроки").build(), own, (pl, c) -> plugin.playerMenus().online(pl, 0, back));
        m.button(29, Items.of(Material.WRITABLE_BOOK).name("&6Жалобы").build(), own, (pl, c) -> plugin.reportMenus().list(pl, true, back));
        m.button(30, Items.of(Material.LEVER).name("&5Контроль Staff Mode").build(), own, (pl, c) -> plugin.staffMenus().active(pl, back));
        m.button(31, Items.of(Material.REDSTONE_TORCH).name("&5Подозрительные действия").build(), own, (pl, c) -> plugin.staffMenus().alerts(pl, back));
        m.button(32, Items.of(Material.FILLED_MAP).name("&5Дневные отчёты").build(), own, (pl, c) -> plugin.timeMenus().dailyReports(pl, back));
        m.button(33, Items.of(Material.MILK_BUCKET).name("&5Наказания и отмена").build(), own, (pl, c) -> plugin.playerMenus().recent(pl, back));
        m.button(34, Items.of(Material.LANTERN).name("&3Техническая система").lore("&7Зависимости и интеграции.").build(), own,
                (pl, c) -> plugin.techMenus().deps(pl, back));
        List<String> lore = plugin.tech().serverLines().subList(0, 3);
        m.set(40, Items.of(Material.NETHERITE_INGOT).name("&6&lСервер").lore(lore).build());
    }
}
