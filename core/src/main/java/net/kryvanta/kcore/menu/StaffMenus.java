package net.kryvanta.kcore.menu;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.role.RoleService;
import net.kryvanta.kcore.staff.Journal;
import net.kryvanta.kcore.staff.StaffAdmin;
import net.kryvanta.kcore.staff.StaffSession;
import net.kryvanta.kcore.stats.StaffStats;
import net.kryvanta.kcore.util.Items;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** Управление персоналом: должности, блокировка, контроль смен, журнал, тревоги, доступ к статистике. */
public final class StaffMenus {
    private final KryvantaCore plugin;

    public StaffMenus(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    /** Какие должности может выдавать/снимать этот сотрудник. */
    public static Set<Role> assignable(Role actor) {
        if (actor == null) return EnumSet.noneOf(Role.class);
        return switch (actor) {
            case OWNER -> EnumSet.allOf(Role.class);
            case SRADMIN -> EnumSet.of(Role.HELPER, Role.MODERATOR);
            case TECHADMIN -> EnumSet.of(Role.TECH);
            default -> EnumSet.noneOf(Role.class);
        };
    }

    /** Может ли actor управлять сотрудником с должностью target (блокировка, завершение смены). */
    public static boolean canManage(Role actor, Role target) {
        if (actor == null) return false;
        if (actor == Role.OWNER) return target != Role.OWNER;
        if (target == null) return false;
        if (actor == Role.SRADMIN) return target == Role.HELPER || target == Role.MODERATOR || target == Role.ADMIN;
        if (actor == Role.TECHADMIN) return target == Role.TECH;
        return false;
    }

    public void manage(Player p, Set<Role> roles, Runnable back) {
        plugin.roles().reloadRoster().thenRun(() -> Gui.main(plugin, () -> {
            List<RoleService.Staff> list = new ArrayList<>();
            for (RoleService.Staff s : plugin.roles().roster()) if (roles.contains(s.role())) list.add(s);
            list.sort(Comparator.comparingInt((RoleService.Staff s) -> -s.role().weight).thenComparing(RoleService.Staff::name, String.CASE_INSENSITIVE_ORDER));
            List<Gui.Entry> e = new ArrayList<>();
            Runnable self = () -> manage(p, roles, back);
            Role me = plugin.roles().role(p);
            if (!assignable(me).isEmpty()) {
                e.add(new Gui.Entry(Items.of(Material.EMERALD).name("&a+ Назначить должность").lore("&7Ввести ник игрока.").build(), Menu.Req.onDuty(),
                        (pl, c) -> plugin.prompt().ask(pl, "Ник игрока для назначения:", n -> chooseRole(pl, n, self))));
            }
            for (RoleService.Staff s : list) e.add(new Gui.Entry(staffIcon(s), Menu.Req.onDuty(), (pl, c) -> staff(pl, s.uuid(), s.name(), self)));
            Gui.list(plugin, p, "&8✦ &5Персонал", e, 0, true, back, null);
        }));
    }

    private org.bukkit.inventory.ItemStack staffIcon(RoleService.Staff s) {
        StaffSession ss = plugin.staff().session(s.uuid());
        boolean online = Bukkit.getPlayer(s.uuid()) != null;
        List<String> lore = new ArrayList<>();
        lore.add("&7Должность: " + s.role().color + s.role().title);
        lore.add(online ? (ss != null ? "&a● на смене " + Text.shortDuration(ss.length()) : "&e● онлайн, не на смене") : "&8● офлайн");
        StaffAdmin.Block b = plugin.admin().block(s.uuid());
        if (b != null) lore.add("&c⛔ заблокирован: " + b.by());
        if (!plugin.admin().ips(s.uuid()).isEmpty()) lore.add("&7IP-привязка: &f" + plugin.admin().ips(s.uuid()).size());
        lore.add("");
        lore.add("&eНажмите — управление");
        return Items.head(s.uuid(), s.name()).name(s.role().color + s.name()).lore(lore).build();
    }

    public void staff(Player p, UUID uuid, String name, Runnable back) {
        Role me = plugin.roles().role(p);
        Role target = plugin.roles().role(uuid);
        Runnable self = () -> staff(p, uuid, name, back);
        Menu m = new Menu(plugin, p, 4, "&8✦ &5Сотрудник: &f" + name, true).frame();
        m.set(4, staffIcon(new RoleService.Staff(uuid, name, target == null ? Role.HELPER : target)));
        m.button(10, Items.of(Material.CLOCK).name("&eСмены и время").build(), Menu.Req.onDuty(), (pl, c) -> plugin.timeMenus().staffDetail(pl, uuid.toString(), name, self));
        m.button(11, Items.of(Material.BOOK).name("&6Действия").lore("&7Журнал сотрудника.").build(), Menu.Req.onDuty(), (pl, c) -> actions(pl, uuid.toString(), false, self));
        boolean manage = canManage(me, target) && !uuid.equals(p.getUniqueId());
        if (manage) {
            boolean working = plugin.staff().isWorking(uuid);
            m.button(12, Items.of(working ? Material.LEVER : Material.GRAY_DYE).name(working ? "&cЗавершить смену" : "&7Не на смене").build(),
                    Menu.Req.any("kryvanta.staff.control", Role.SRADMIN, Role.TECHADMIN), (pl, c) -> {
                        if (plugin.staff().forceExit(uuid, pl.getName(), StaffSession.EndReason.FORCED)) {
                            plugin.journal().log(pl.getUniqueId(), pl.getName(), me, plugin.staff().session(pl.getUniqueId()), Journal.Kind.BLOCK, "завершил смену", name, true, null);
                            pl.sendMessage(Text.color("&7Смена &f" + name + " &7завершена."));
                        }
                        self.run();
                    });
            boolean blocked = plugin.admin().isBlocked(uuid);
            m.button(13, Items.of(blocked ? Material.LIME_CONCRETE : Material.BARRIER).name(blocked ? "&aРазблокировать" : "&cЗаблокировать доступ")
                            .lore(blocked ? "&7Вернуть доступ к рабочему режиму." : "&7Сотрудник не сможет войти в рабочий режим", "&7и открыть меню. Должность не снимается.").build(),
                    Menu.Req.any("kryvanta.staff.manage", Role.SRADMIN, Role.TECHADMIN), (pl, c) -> {
                        if (blocked) {
                            plugin.admin().unblock(uuid);
                            plugin.journal().log(pl.getUniqueId(), pl.getName(), me, plugin.staff().session(pl.getUniqueId()), Journal.Kind.BLOCK, "разблокировал", name, true, null);
                            self.run();
                        } else {
                            plugin.prompt().ask(pl, "Причина блокировки " + name + ":", reason -> {
                                plugin.admin().setBlocked(uuid, name, pl.getName(), reason);
                                plugin.staff().forceExit(uuid, pl.getName(), StaffSession.EndReason.BLOCKED);
                                plugin.journal().log(pl.getUniqueId(), pl.getName(), me, plugin.staff().session(pl.getUniqueId()), Journal.Kind.BLOCK, "заблокировал", name, true, reason);
                                pl.sendMessage(Text.color("&7Доступ &f" + name + " &cзаблокирован&7."));
                            });
                        }
                    });
        } else {
            m.locked(12, "Завершить смену", "нет полномочий над этой должностью");
            m.locked(13, "Заблокировать", "нет полномочий над этой должностью");
        }
        if (!assignable(me).isEmpty() && (target == null || assignable(me).contains(target)) && !uuid.equals(p.getUniqueId())) {
            m.button(14, Items.of(Material.NAME_TAG).name("&dИзменить должность").build(), Menu.Req.onDuty(), (pl, c) -> chooseRole(pl, name, self));
        } else {
            m.locked(14, "Изменить должность", "нельзя");
        }
        if (me == Role.OWNER) {
            Set<String> ips = plugin.admin().ips(uuid);
            m.button(15, Items.of(Material.TRIPWIRE_HOOK).name("&6Привязка IP").lore(ips.isEmpty() ? List.of("&7Нет привязки.", "&8/ipbind " + name + " <ip>")
                            : List.of("&7Привязано IP: &f" + ips.size(), "&cНажмите — снять привязку")).build(),
                    new Menu.Req(Role.OWNER, Set.of(), null, true), (pl, c) -> {
                        plugin.admin().unbindIps(uuid);
                        pl.sendMessage(Text.color("&7Привязка IP для &f" + name + " &7снята."));
                        self.run();
                    });
        }
        m.button(27, Gui.back(), Menu.Req.NONE, (pl, c) -> back.run());
        m.button(35, Gui.close(), Menu.Req.NONE, (pl, c) -> pl.closeInventory());
        m.open(p);
    }

    /** Выбор должности для игрока: только из тех, что можно выдавать. Выполняется через /setrole. */
    public void chooseRole(Player p, String name, Runnable back) {
        Role me = plugin.roles().role(p);
        List<Gui.Entry> e = new ArrayList<>();
        for (Role r : Role.PRIORITY) {
            if (!assignable(me).contains(r)) continue;
            e.add(new Gui.Entry(Items.of(r.icon).name(r.color + r.title).lore("&7Назначить &f" + name + " &7должность " + r.ru).build(), Menu.Req.onDuty(),
                    (pl, c) -> {
                        pl.closeInventory();
                        pl.performCommand("setrole " + name + " " + r.key);
                    }));
        }
        e.add(new Gui.Entry(Items.of(Material.BARRIER).name("&cСнять должность").build(), Menu.Req.onDuty(), (pl, c) -> {
            pl.closeInventory();
            pl.performCommand("setrole " + name + " none");
        }));
        Gui.list(plugin, p, "&8✦ &dДолжность для &f" + name, e, 0, true, back, null);
    }

    public void active(Player p, Runnable back) {
        List<Gui.Entry> e = new ArrayList<>();
        Role me = plugin.roles().role(p);
        for (StaffSession s : plugin.staff().sessions()) {
            boolean can = canManage(me, s.role) && !s.uuid.equals(p.getUniqueId());
            e.add(new Gui.Entry(Items.head(s.uuid, s.name).name(s.role.color + s.name).lore("&7Должность: " + s.role.color + s.role.title,
                    "&7На смене: &a" + Text.duration(s.length()), "&7Действий: &f" + s.actions.get() + " &8| &7наказаний: &f" + s.punishments.get(),
                    can ? "&cНажмите — завершить смену" : "&8нет полномочий").build(),
                    can ? Menu.Req.any("kryvanta.staff.control", Role.SRADMIN, Role.TECHADMIN) : Menu.Req.onDuty(), (pl, c) -> {
                        if (!can) return;
                        Gui.confirm(plugin, pl, "&cЗавершить смену " + s.name + "?", Items.head(s.uuid, s.name).name(s.name).build(), "Завершить", true, x -> {
                            plugin.staff().forceExit(s.uuid, x.getName(), StaffSession.EndReason.FORCED);
                            plugin.journal().log(x.getUniqueId(), x.getName(), me, plugin.staff().session(x.getUniqueId()), Journal.Kind.BLOCK, "завершил смену", s.name, true, null);
                        }, () -> active(pl, back));
                    }));
        }
        Gui.list(plugin, p, "&8✦ &5На смене сейчас &8(" + e.size() + ")", e, 0, true, back, null);
    }

    public void alerts(Player p, Runnable back) {
        plugin.stats().alerts(112).thenAccept(list -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            for (StaffStats.AlertRow a : list) {
                e.add(Gui.Entry.info(Items.of(Material.REDSTONE_TORCH).name("&c" + a.name()).lore("&e" + Journal.alertTitle(a.type()),
                        a.details() == null ? "" : "&7" + a.details(), "&8" + Text.dateTime(a.time(), plugin.settings().zone)).build()));
            }
            Gui.list(plugin, p, "&8✦ &cПодозрительные действия", e, 0, true, back, null);
        }));
    }

    public void actions(Player p, String uuid, boolean deniedOnly, Runnable back) {
        plugin.stats().actions(uuid, deniedOnly, 168).thenAccept(list -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            for (StaffStats.ActionRow a : list) {
                Material icon = !a.allowed() ? Material.RED_DYE : switch (a.kind()) {
                    case "PUNISH" -> Material.IRON_SWORD;
                    case "REPORT" -> Material.WRITABLE_BOOK;
                    case "WORK_ON" -> Material.LIME_DYE;
                    case "WORK_OFF" -> Material.GRAY_DYE;
                    case "CMDBLOCK" -> Material.COMMAND_BLOCK;
                    case "CONSOLE" -> Material.OBSERVER;
                    default -> Material.PAPER;
                };
                List<String> lore = new ArrayList<>();
                lore.add("&7Кто: &f" + a.name() + (a.role() != null ? " &8(" + a.role() + ")" : ""));
                if (a.command() != null) lore.addAll(Text.wrap(a.command(), 36, "&f"));
                if (a.target() != null) lore.add("&7Цель: &f" + a.target());
                if (a.details() != null) lore.add("&8" + Text.cut(a.details(), 40));
                lore.add(a.allowed() ? "&aразрешено" : "&cзапрещено");
                lore.add("&8" + Text.dateTime(a.time(), plugin.settings().zone));
                e.add(Gui.Entry.info(Items.of(icon).name("&f" + kindRu(a.kind())).lore(lore).build()));
            }
            Gui.list(plugin, p, deniedOnly ? "&8✦ &cОтказы доступа" : "&8✦ &6Журнал действий", e, 0, true, back, null);
        }));
    }

    private static String kindRu(String k) {
        return switch (k) {
            case "COMMAND" -> "Команда";
            case "PUNISH" -> "Наказание";
            case "REPORT" -> "Жалоба";
            case "DENIED" -> "Отказ";
            case "WORK_ON" -> "Начал смену";
            case "WORK_OFF" -> "Закончил смену";
            case "ROLE" -> "Должность";
            case "BLOCK" -> "Управление персоналом";
            case "CONSOLE" -> "Консоль";
            case "CMDBLOCK" -> "Командный блок";
            case "NOTE" -> "Заметка";
            case "FREEZE" -> "Заморозка";
            case "REVOKE" -> "Отмена наказания";
            case "SETTING" -> "Настройка";
            default -> k;
        };
    }

    public void timeAccess(Player p, Runnable back) {
        List<Gui.Entry> e = new ArrayList<>();
        Menu.Req own = new Menu.Req(Role.OWNER, Set.of(), null, true);
        e.add(new Gui.Entry(Items.of(Material.EMERALD).name("&a+ Разрешить просмотр").lore("&7Ввести ник.").build(), own,
                (pl, c) -> plugin.prompt().ask(pl, "Ник, кому разрешить /stafftime:", n -> pl.performCommand("stafftime grant " + n))));
        for (Map.Entry<UUID, String> en : plugin.admin().timeAccess().entrySet()) {
            e.add(new Gui.Entry(Items.head(en.getKey(), en.getValue()).name("&f" + en.getValue()).lore("&cНажмите — запретить").build(), own, (pl, c) -> {
                pl.performCommand("stafftime revoke " + en.getValue());
                timeAccess(pl, back);
            }));
        }
        Gui.list(plugin, p, "&8✦ &6Доступ к /stafftime", e, 0, true, back, null);
    }
}
