package net.kryvanta.kcore.menu;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.staff.Journal;
import net.kryvanta.kcore.util.Items;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** Техническая панель и настройки (Tech, TechAdmin, Owner). */
public final class TechMenus {
    private final KryvantaCore plugin;

    public TechMenus(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    private static final Menu.Req TECH = Menu.Req.role(Role.TECH, "kryvanta.tech");
    private static final Menu.Req TECHADMIN = Menu.Req.role(Role.TECHADMIN, "kryvanta.tech.admin");
    private static final Menu.Req OWNER = new Menu.Req(Role.OWNER, Set.of(), null, true);

    public void diag(Player p, Runnable back) {
        Menu m = new Menu(plugin, p, 3, "&8✦ &bДиагностика сервера", true).frame();
        List<String> lines = plugin.tech().serverLines();
        double tps = plugin.tech().tps()[0];
        m.set(10, Items.of(tps >= 19.5 ? Material.LIME_CONCRETE : tps >= 17 ? Material.YELLOW_CONCRETE : Material.RED_CONCRETE).name("&fTPS / MSPT")
                .lore(lines.get(0), lines.get(1)).build());
        m.set(12, Items.of(Material.REDSTONE_BLOCK).name("&fПамять").lore(lines.get(2)).build());
        m.set(14, Items.of(Material.GRASS_BLOCK).name("&fМиры и сущности").lore(lines.get(4), lines.get(5)).build());
        m.set(16, Items.of(Material.OBSERVER).name("&fСервер").lore(lines.get(3), lines.get(6), lines.get(7)).build());
        m.button(22, Items.of(Material.SUNFLOWER).name("&eОбновить").build(), TECH, (pl, c) -> diag(pl, back));
        m.button(18, Gui.back(), Menu.Req.NONE, (pl, c) -> back.run());
        m.button(26, Gui.close(), Menu.Req.NONE, (pl, c) -> pl.closeInventory());
        m.open(p);
    }

    public void plugins(Player p, Runnable back) {
        List<Gui.Entry> e = new ArrayList<>();
        for (Map.Entry<String, String> en : plugin.tech().plugins().entrySet()) {
            boolean ok = en.getValue().startsWith("&a") && !en.getValue().contains("нет:");
            e.add(Gui.Entry.info(Items.of(ok ? Material.LIME_DYE : Material.RED_DYE).name(en.getValue()).build()));
        }
        Gui.list(plugin, p, "&8✦ &bПлагины &8(" + e.size() + ")", e, 0, true, back, null);
    }

    public void configs(Player p, Runnable back) {
        p.sendMessage(Text.color("&7Проверяю конфигурации…"));
        plugin.tech().checkConfigs().thenAccept(lines -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            for (String l : lines) e.add(Gui.Entry.info(Items.of(l.startsWith("&c") ? Material.RED_DYE : Material.PAPER).name(l).build()));
            Gui.list(plugin, p, "&8✦ &bПроверка конфигураций", e, 0, true, back, null);
        }));
    }

    public void errors(Player p, Runnable back) {
        plugin.tech().tail(56, true).thenAccept(lines -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            for (int i = lines.size() - 1; i >= 0; i--) {
                String l = lines.get(i);
                boolean err = l.contains("ERROR]") || l.contains("Exception");
                e.add(Gui.Entry.info(Items.of(err ? Material.TNT : Material.ORANGE_DYE).name(err ? "&cОшибка" : "&6Предупреждение")
                        .lore(Text.wrap(l, 40, "&7")).build()));
            }
            Gui.list(plugin, p, "&8✦ &bОшибки из лога", e, 0, true, back, null);
        }));
    }

    public void deps(Player p, Runnable back) {
        List<Gui.Entry> e = new ArrayList<>();
        for (String l : plugin.tech().dependencies()) {
            e.add(Gui.Entry.info(Items.of(l.startsWith("&a") ? Material.LIME_DYE : l.startsWith("&c") ? Material.RED_DYE : Material.PAPER).name(l).build()));
        }
        Gui.list(plugin, p, "&8✦ &3Зависимости и интеграции", e, 0, true, back, null);
    }

    public void techConfig(Player p, Runnable back) {
        List<Gui.Entry> e = new ArrayList<>();
        String[] keys = {"timezone", "security.command-blocks", "security.protect-staff-targets", "security.fallback-op-is-owner", "staff-mode.restore-gamemode",
                "staff-mode.owner-requires-work", "staff-mode.menus-require-work", "staff-mode.ip-binding", "integrations.tab", "integrations.tab-fallback",
                "integrations.luckperms-context", "integrations.placeholderapi", "integrations.grim", "reports.max-per-day", "warns.expire-days", "daily-report.enabled"};
        for (String k : keys) e.add(Gui.Entry.info(Items.of(Material.PAPER).name("&f" + k).lore("&e" + plugin.settings().raw().get(k)).build()));
        Gui.list(plugin, p, "&8✦ &3Техническая конфигурация", e, 0, true, back, null);
    }

    public void logs(Player p, Runnable back) {
        plugin.tech().tail(56, false).thenAccept(lines -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            for (int i = lines.size() - 1; i >= 0; i--) e.add(Gui.Entry.info(Items.of(Material.PAPER).name("&7" + Text.cut(lines.get(i), 40)).lore(Text.wrap(lines.get(i), 40, "&8")).build()));
            Gui.list(plugin, p, "&8✦ &3Технические логи", e, 0, true, back, null);
        }));
    }

    // ---------------------------------------------------------------- настройки

    private record Toggle(String path, String title, String desc) {}

    private void toggles(Player p, String title, List<Toggle> list, Menu.Req req, Runnable back) {
        List<Gui.Entry> e = new ArrayList<>();
        Runnable self = () -> toggles(p, title, list, req, back);
        for (Toggle t : list) {
            Object v = plugin.settings().raw().get(t.path());
            boolean bool = v instanceof Boolean;
            boolean on = bool && (Boolean) v;
            String shown = bool ? (on ? "&aвключено" : "&cвыключено") : "&e" + v;
            e.add(new Gui.Entry(Items.of(bool ? (on ? Material.LIME_DYE : Material.GRAY_DYE) : Material.PAPER).name("&f" + t.title())
                    .lore("&7" + t.desc(), "&8" + t.path(), "", "&7Сейчас: " + shown, bool ? "&eНажмите — переключить" : "&eНажмите — изменить").build(), req, (pl, c) -> {
                if (bool) {
                    plugin.settings().set(t.path(), !on);
                    after(pl, t.path(), String.valueOf(!on));
                    self.run();
                } else {
                    plugin.prompt().ask(pl, "Новое значение для " + t.path() + ":", val -> {
                        Object nv = val;
                        try {
                            nv = Integer.parseInt(val);
                        } catch (NumberFormatException ignored) {
                        }
                        if ("security.command-blocks".equals(t.path()) && !val.equalsIgnoreCase("block") && !val.equalsIgnoreCase("allow")) {
                            pl.sendMessage(Text.color("&cТолько block или allow."));
                            return;
                        }
                        plugin.settings().set(t.path(), nv);
                        after(pl, t.path(), val);
                        self.run();
                    });
                }
            }));
        }
        Gui.list(plugin, p, title, e, 0, true, back, null);
    }

    private void after(Player p, String path, String val) {
        plugin.reloadAll();
        plugin.journal().log(p.getUniqueId(), p.getName(), plugin.roles().role(p), plugin.staff().session(p.getUniqueId()), Journal.Kind.SETTING, path + " = " + val, null, true, null);
        p.sendMessage(Text.color("&8[&6KRYVANTA&8] &7Настройка &f" + path + " &7= &e" + val));
    }

    public void coreSettings(Player p, Runnable back) {
        toggles(p, "&8✦ &3Настройки KRYVANTA CORE", List.of(
                new Toggle("security.command-blocks", "Командные блоки", "block — служебные команды из командных блоков запрещены"),
                new Toggle("security.protect-staff-targets", "Защита сотрудников", "Нельзя наказать сотрудника своей или старшей должности"),
                new Toggle("staff-mode.announce-to-staff", "Сообщать о сменах", "Персонал видит начало и конец чужих смен"),
                new Toggle("daily-report.enabled", "Дневные отчёты", "Автоматический отчёт за прошедшие сутки"),
                new Toggle("grim.notify-threshold", "Порог уведомлений Grim", "Сколько флагов за окно — сообщение персоналу"),
                new Toggle("security.macro.max-commands", "Защита от макросов", "Служебных команд за 10 секунд")), TECHADMIN, back);
    }

    public void integrations(Player p, Runnable back) {
        toggles(p, "&8✦ &3Интеграции", List.of(
                new Toggle("integrations.tab", "TAB", "Рабочий префикс через API TAB"),
                new Toggle("integrations.luckperms-context", "Контекст LuckPerms", "kryvanta-work=true/false для прав «только на смене»"),
                new Toggle("integrations.placeholderapi", "PlaceholderAPI", "%kcore_*% (после изменения — /kcore reload)"),
                new Toggle("integrations.essentials", "Essentials", "Проверка мута, тюрьмы, vanish"),
                new Toggle("integrations.grim", "Grim", "Флаги Grim → журнал и уведомления")), TECHADMIN, back);
    }

    public void staffModeSettings(Player p, Runnable back) {
        toggles(p, "&8✦ &6Настройки Staff Mode", List.of(
                new Toggle("staff-mode.restore-gamemode", "Вернуть игровой режим", "После смены режим как до неё"),
                new Toggle("staff-mode.restore-flight", "Вернуть полёт", "После смены полёт как до неё"),
                new Toggle("staff-mode.unvanish-on-exit", "Снять vanish", "Если vanish включили на смене"),
                new Toggle("staff-mode.restore-location", "Вернуть на место", "Телепорт туда, где началась смена"),
                new Toggle("staff-mode.protect-from-players", "Защита от игроков", "Игроки не бьют сотрудника на смене"),
                new Toggle("staff-mode.owner-requires-work", "Owner тоже по /work", "Служебные команды Owner только на смене"),
                new Toggle("staff-mode.menus-require-work", "Меню только на смене", "Меню должностей без смены не открываются"),
                new Toggle("staff-mode.ip-binding", "Привязка IP", "Учитывать /ipbind при входе в смену"),
                new Toggle("staff-mode.toggle-alert.max-toggles", "Частые смены", "Сколько смен за час — тревога")), OWNER, back);
    }

    public void punishSettings(Player p, Runnable back) {
        toggles(p, "&8✦ &6Наказания и жалобы", List.of(
                new Toggle("reports.cooldown-seconds", "Пауза между жалобами", "секунд"),
                new Toggle("reports.max-per-hour", "Жалоб в час", "на одного игрока"),
                new Toggle("reports.max-per-day", "Жалоб в сутки", "на одного игрока"),
                new Toggle("reports.max-rejected", "Отклонённых жалоб до запрета", "0 — без ограничения"),
                new Toggle("warns.expire-days", "Срок предупреждения", "дней"),
                new Toggle("warns.notify-at", "Сообщать при варнах", "столько активных — сообщение персоналу"),
                new Toggle("security.mass-punish-alert.count", "Массовые наказания", "столько за 10 минут — тревога")), OWNER, back);
    }
}
