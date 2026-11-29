package net.kryvanta.kcore.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.data.PlayerData;
import net.kryvanta.kcore.guard.CommandGuard;
import net.kryvanta.kcore.menu.Gui;
import net.kryvanta.kcore.menu.Menu;
import net.kryvanta.kcore.menu.StaffMenus;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.staff.Journal;
import net.kryvanta.kcore.staff.StaffSession;
import net.kryvanta.kcore.stats.StaffStats;
import net.kryvanta.kcore.util.Items;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

/** Все команды KRYVANTA CORE. Служебные сначала проходят Command Permission Manager (commands.yml), потом право плагина. */
public final class Commands implements TabExecutor {
    private final KryvantaCore plugin;

    public Commands(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    private static void msg(CommandSender s, String m) {
        s.sendMessage(Text.color(m));
    }

    /** Должность/смена/цель по commands.yml + право плагина. */
    private boolean gate(Player p, Command cmd, String label, String[] args, String perm) {
        if (!plugin.guard().check(p, cmd, label, args, "chat")) return false;
        if (perm != null && plugin.roles().role(p) != Role.OWNER && !p.hasPermission(perm)) {
            msg(p, "&cНет права &7" + perm + "&c в LuckPerms.");
            plugin.journal().log(p.getUniqueId(), p.getName(), plugin.roles().role(p), plugin.staff().session(p.getUniqueId()),
                    Journal.Kind.DENIED, "/" + label + " " + String.join(" ", args), null, false, "нет права " + perm);
            return false;
        }
        return true;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        Player p = sender instanceof Player pl ? pl : null;
        switch (name) {
            case "work" -> {
                if (p == null) return msgPlayers(sender);
                plugin.workMenus().open(p);
            }
            case "ownermenu", "techadminmenu", "sradminmenu", "adminmenu", "modmenu", "helpermenu", "techmenu" -> {
                if (p == null) return msgPlayers(sender);
                Role menu = switch (name) {
                    case "ownermenu" -> Role.OWNER;
                    case "techadminmenu" -> Role.TECHADMIN;
                    case "sradminmenu" -> Role.SRADMIN;
                    case "adminmenu" -> Role.ADMIN;
                    case "modmenu" -> Role.MODERATOR;
                    case "techmenu" -> Role.TECH;
                    default -> Role.HELPER;
                };
                String problem = plugin.roleMenus().openProblem(p, menu);
                if (problem != null) {
                    msg(p, problem);
                    p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6f, 1f);
                    plugin.journal().log(p.getUniqueId(), p.getName(), plugin.roles().role(p), plugin.staff().session(p.getUniqueId()),
                            Journal.Kind.DENIED, "/" + label, null, false, "меню " + menu.title);
                    return true;
                }
                plugin.roleMenus().open(p, menu);
            }
            case "stafftime" -> stafftime(sender, p, args);
            case "staffchat" -> {
                if (p == null) {
                    if (args.length > 0) plugin.staffChat().send("Консоль", null, Text.join(args, 0));
                    return true;
                }
                if (!gate(p, cmd, label, args, "kryvanta.staffchat")) return true;
                if (args.length == 0) plugin.staffChat().toggle(p);
                else plugin.staffChat().send(p.getName(), plugin.roles().role(p), Text.join(args, 0));
            }
            case "report" -> report(sender, p, args);
            case "reports" -> {
                if (p == null) return msgPlayers(sender);
                if (!gate(p, cmd, label, args, "kryvanta.reports")) return true;
                if (args.length > 0) {
                    try {
                        plugin.reportMenus().card(p, Long.parseLong(args[0].replace("#", "")), () -> plugin.reportMenus().list(p, true, null));
                        return true;
                    } catch (NumberFormatException ignored) {
                    }
                }
                plugin.reportMenus().list(p, !(args.length > 0 && args[0].equalsIgnoreCase("all")), null);
            }
            case "freeze" -> freeze(sender, p, cmd, label, args);
            case "unfreeze" -> {
                if (args.length < 1) return usage(sender, "/unfreeze <ник>");
                if (p != null && !gate(p, cmd, label, args, "kryvanta.freeze")) return true;
                UUID u = uuid(args[0]);
                if (u == null || !plugin.freeze().unfreeze(u, sender.getName())) {
                    msg(sender, "&cИгрок не заморожен.");
                    return true;
                }
                if (p != null) staffLog(p, Journal.Kind.FREEZE, "/unfreeze " + args[0], args[0], null);
                msg(sender, "&8[&6KRYVANTA&8] &f" + args[0] + " &7разморожен.");
            }
            case "playerinfo" -> {
                if (args.length < 1) return usage(sender, "/playerinfo <ник>");
                if (p != null && !gate(p, cmd, label, args, "kryvanta.punish.info")) return true;
                playerInfo(sender, p, args[0]);
            }
            case "warn" -> {
                if (p == null) return msgPlayers(sender);
                if (args.length < 2) return usage(sender, "/warn <ник> <причина>");
                if (!gate(p, cmd, label, args, "kryvanta.punish.warn")) return true;
                UUID u = uuid(args[0]);
                if (u == null) return notFound(sender);
                plugin.data().warn(p, u, displayName(args[0]), Text.join(args, 1));
            }
            case "history" -> {
                if (p == null) return msgPlayers(sender);
                if (args.length < 1) return usage(sender, "/history <ник>");
                if (!gate(p, cmd, label, args, "kryvanta.punish.history")) return true;
                UUID u = uuid(args[0]);
                if (u == null) return notFound(sender);
                plugin.playerMenus().history(p, u, displayName(args[0]), null);
            }
            case "tempmute" -> {
                if (p == null) return msgPlayers(sender);
                if (args.length < 2) return usage(sender, "/tempmute <ник> <время: 10m, 1h, 1d> [причина]");
                if (!gate(p, cmd, label, args, "kryvanta.punish.mute")) return true;
                long ms = Text.parseDuration(args[1]);
                if (ms <= 0) {
                    msg(p, "&cНеверное время. Примеры: &f10m, 1h, 1d, 1h30m");
                    return true;
                }
                UUID u = uuid(args[0]);
                if (u == null) return notFound(sender);
                if (plugin.essentials().isMuted(u)) {
                    msg(p, "&cИгрок уже в муте.");
                    return true;
                }
                String reason = Text.join(args, 2);
                String line = "essentials:mute " + args[0] + " " + args[1] + (reason.isEmpty() ? "" : " " + reason);
                // Вложенная команда внутри команды выполняется Minecraft только после текущей — поэтому следующим тиком.
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!p.isOnline() || !plugin.guard().runSilently(p, line)) return;
                    StaffSession s = plugin.staff().session(p.getUniqueId());
                    plugin.journal().punishment("TEMPMUTE", u, displayName(args[0]), reason.isEmpty() ? null : reason, ms, p.getName(), p.getUniqueId(), "kcore:tempmute");
                    plugin.journal().log(p.getUniqueId(), p.getName(), plugin.roles().role(p), s, Journal.Kind.PUNISH, "/tempmute " + String.join(" ", args), args[0], true, null);
                    if (s != null) s.punishments.incrementAndGet();
                });
            }
            case "setrole" -> setrole(sender, p, cmd, label, args);
            case "staffnote" -> {
                if (p == null) return msgPlayers(sender);
                if (args.length < 2) return usage(sender, "/staffnote <ник> <текст>");
                if (!gate(p, cmd, label, args, "kryvanta.notes")) return true;
                UUID u = uuid(args[0]);
                if (u == null) return notFound(sender);
                plugin.data().addNote(p, u, displayName(args[0]), Text.join(args, 1));
            }
            case "ipbind", "ipunbind" -> {
                if (p != null && !gate(p, cmd, label, args, null)) return true;
                if (name.equals("ipbind")) {
                    if (args.length < 2) return usage(sender, "/ipbind <ник> <ip>");
                    UUID u = uuid(args[0]);
                    if (u == null) return notFound(sender);
                    plugin.admin().bindIp(u, displayName(args[0]), args[1], sender.getName());
                    msg(sender, "&7IP &f" + args[1] + " &7привязан к &f" + args[0] + "&7. Рабочий режим — только с этого IP.");
                } else {
                    if (args.length < 1) return usage(sender, "/ipunbind <ник>");
                    UUID u = uuid(args[0]);
                    if (u == null) return notFound(sender);
                    plugin.admin().unbindIps(u);
                    msg(sender, "&7Привязка IP для &f" + args[0] + " &7снята.");
                }
            }
            case "kcore" -> kcore(sender, p, cmd, label, args);
            default -> {
                return false;
            }
        }
        return true;
    }

    private static boolean msgPlayers(CommandSender s) {
        msg(s, "&cТолько для игроков.");
        return true;
    }

    private static boolean usage(CommandSender s, String u) {
        msg(s, "&7Использование: &e" + u);
        return true;
    }

    private static boolean notFound(CommandSender s) {
        msg(s, "&cИгрок не найден.");
        return true;
    }

    private static UUID uuid(String name) {
        return CommandGuard.resolve(name);
    }

    private static String displayName(String name) {
        Player p = Bukkit.getPlayerExact(name);
        if (p != null) return p.getName();
        OfflinePlayer op = Bukkit.getOfflinePlayerIfCached(name);
        return op != null && op.getName() != null ? op.getName() : name;
    }

    private void staffLog(Player p, Journal.Kind kind, String line, String target, String details) {
        StaffSession s = plugin.staff().session(p.getUniqueId());
        plugin.journal().log(p.getUniqueId(), p.getName(), plugin.roles().role(p), s, kind, line, target, true, details);
    }

    // ---------------------------------------------------------------- /stafftime

    private void stafftime(CommandSender sender, Player p, String[] args) {
        boolean access = p == null || plugin.timeMenus().hasAccess(p);
        if (!access) {
            msg(sender, CommandGuard.noAccess("OWNER") + "\n&7Владелец может разрешить просмотр: /stafftime grant <ник>");
            if (p != null) plugin.journal().log(p.getUniqueId(), p.getName(), plugin.roles().role(p), plugin.staff().session(p.getUniqueId()),
                    Journal.Kind.DENIED, "/stafftime", null, false, null);
            return;
        }
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        switch (sub) {
            case "" -> {
                if (p == null) printPeriod(sender, StaffStats.Period.TODAY);
                else plugin.timeMenus().main(p, null);
            }
            case "today", "сегодня" -> printPeriod(sender, StaffStats.Period.TODAY);
            case "yesterday", "вчера" -> printPeriod(sender, StaffStats.Period.YESTERDAY);
            case "week", "7d" -> printPeriod(sender, StaffStats.Period.WEEK);
            case "month", "30d" -> printPeriod(sender, StaffStats.Period.MONTH);
            case "all" -> printPeriod(sender, StaffStats.Period.ALL);
            case "online" -> {
                msg(sender, "&6&lНА СМЕНЕ СЕЙЧАС");
                if (plugin.staff().sessions().isEmpty()) msg(sender, "&7Никого.");
                for (StaffSession s : plugin.staff().sessions()) {
                    msg(sender, s.role.color + s.role.title + " &f" + s.name + " &7— " + Text.duration(s.length()) + " &8(с " + Text.time(s.start, plugin.settings().zone) + ")");
                }
            }
            case "grant", "revoke" -> {
                if (p != null && plugin.roles().role(p) != Role.OWNER) {
                    msg(sender, CommandGuard.noAccess("OWNER"));
                    return;
                }
                if (args.length < 2) {
                    usage(sender, "/stafftime " + sub + " <ник>");
                    return;
                }
                UUID u = uuid(args[1]);
                if (u == null) {
                    notFound(sender);
                    return;
                }
                if (sub.equals("grant")) {
                    plugin.admin().grantTime(u, displayName(args[1]), sender.getName());
                    msg(sender, "&7Просмотр /stafftime разрешён &f" + args[1] + "&7.");
                } else {
                    plugin.admin().revokeTime(u);
                    msg(sender, "&7Просмотр /stafftime для &f" + args[1] + " &7запрещён.");
                }
                if (p != null) staffLog(p, Journal.Kind.SETTING, "/stafftime " + sub + " " + args[1], args[1], null);
            }
            default -> usage(sender, "/stafftime [today|yesterday|week|month|all|online|grant|revoke]");
        }
    }

    private void printPeriod(CommandSender sender, StaffStats.Period pd) {
        StaffStats.Range r = plugin.stats().range(pd);
        plugin.stats().compute(r).thenAccept(rows -> Gui.main(plugin, () -> {
            for (String l : StaffStats.format(r, rows, pd == StaffStats.Period.TODAY)) msg(sender, l.isEmpty() ? " " : l);
        }));
    }

    // ---------------------------------------------------------------- /report

    private void report(CommandSender sender, Player p, String[] args) {
        if (p == null) {
            msgPlayers(sender);
            return;
        }
        if (!p.hasPermission("kryvanta.report")) {
            msg(p, "&cНет права kryvanta.report.");
            return;
        }
        if (args.length < 1) {
            usage(p, "/report <ник> [причина]");
            return;
        }
        UUID u = uuid(args[0]);
        if (u == null) {
            notFound(p);
            return;
        }
        String target = displayName(args[0]);
        if (args.length > 1) {
            plugin.reports().create(p, target, u, "Другое", Text.join(args, 1));
            return;
        }
        List<Gui.Entry> e = new ArrayList<>();
        for (String cat : plugin.settings().list("reports.categories")) {
            e.add(new Gui.Entry(Items.of(Material.PAPER).name("&f" + cat).lore("&eНажмите — выбрать", "&7Потом можно описать в чат").build(), Menu.Req.NONE,
                    (pl, c) -> plugin.prompt().ask(pl, "Опишите нарушение " + target + " (или «-», если нечего добавить):",
                            d -> plugin.reports().create(pl, target, u, cat, d.equals("-") ? null : d))));
        }
        Gui.list(plugin, p, "&8✦ &6Жалоба на &f" + target, e, 0, false, null,
                Items.of(Material.WRITABLE_BOOK).name("&6Выберите причину жалобы").lore("&7Ложные жалобы ограничивают", "&7возможность жаловаться.").build());
    }

    // ---------------------------------------------------------------- /freeze

    private void freeze(CommandSender sender, Player p, Command cmd, String label, String[] args) {
        if (args.length < 1) {
            usage(sender, "/freeze <ник> [минуты] [причина]");
            return;
        }
        if (p != null && !gate(p, cmd, label, args, "kryvanta.freeze")) return;
        Player t = Bukkit.getPlayerExact(args[0]);
        if (t == null) {
            msg(sender, "&cИгрок должен быть онлайн.");
            return;
        }
        if (plugin.freeze().isFrozen(t.getUniqueId())) {
            msg(sender, "&cИгрок уже заморожен. Снять: /unfreeze " + t.getName());
            return;
        }
        long ms = 0;
        int reasonFrom = 1;
        if (args.length > 1) {
            try {
                ms = Long.parseLong(args[1]) * 60_000L;
                reasonFrom = 2;
            } catch (NumberFormatException ex) {
                long d = Text.parseDuration(args[1]);
                if (d > 0) {
                    ms = d;
                    reasonFrom = 2;
                }
            }
        }
        String reason = Text.join(args, reasonFrom);
        plugin.freeze().freeze(t, sender.getName(), ms, reason.isEmpty() ? null : reason);
        if (p != null) {
            StaffSession s = plugin.staff().session(p.getUniqueId());
            plugin.journal().punishment("FREEZE", t.getUniqueId(), t.getName(), reason.isEmpty() ? null : reason, ms, p.getName(), p.getUniqueId(), "kcore:freeze");
            plugin.journal().log(p.getUniqueId(), p.getName(), plugin.roles().role(p), s, Journal.Kind.PUNISH, "/freeze " + String.join(" ", args), t.getName(), true, null);
            if (s != null) s.punishments.incrementAndGet();
        }
        msg(sender, "&8[&6KRYVANTA&8] &b❄ &f" + t.getName() + " &7заморожен" + (ms > 0 ? " на " + Text.duration(ms) : "") + ". Снять: &e/unfreeze " + t.getName());
        plugin.notifyStaff("&8[&5Staff&8] &b❄ &f" + sender.getName() + " &7заморозил &f" + t.getName(), p == null ? null : p.getUniqueId());
    }

    // ---------------------------------------------------------------- /playerinfo

    private void playerInfo(CommandSender sender, Player p, String name) {
        UUID u = uuid(name);
        if (u == null) {
            notFound(sender);
            return;
        }
        Role me = p == null ? Role.OWNER : plugin.roles().role(p);
        boolean full = me != null && me.covers(Role.ADMIN) && (me == Role.OWNER || p == null || p.hasPermission("kryvanta.punish.info.full"));
        String us = u.toString();
        OfflinePlayer op = Bukkit.getOfflinePlayer(u);
        Player online = op.getPlayer();
        var zone = plugin.settings().zone;
        plugin.data().activeWarns(us).thenCombine(plugin.data().history(us, full ? 8 : 0), (w, h) -> new Object[]{w, h})
                .thenCombine(plugin.data().logins(us, full ? 5 : 0), (a, l) -> new Object[]{a[0], a[1], l})
                .thenCombine(plugin.data().flagsSince(us, System.currentTimeMillis() - 86_400_000L), (a, f) -> new Object[]{a[0], a[1], a[2], f})
                .thenCombine(plugin.reports().countOpenAgainst(us), (a, r) -> new Object[]{a[0], a[1], a[2], a[3], r})
                .thenAccept(a -> Gui.main(plugin, () -> {
                    Role tr = plugin.roles().role(u);
                    String n = online != null ? online.getName() : (op.getName() != null ? op.getName() : name);
                    msg(sender, "&8&m                                                  ");
                    msg(sender, "  &6&lПРОФИЛЬ &f" + n + (tr != null ? " &8| " + tr.color + tr.title : ""));
                    msg(sender, "  &7UUID: &f" + u);
                    msg(sender, "  &7Статус: " + (online != null ? "&aонлайн &8(пинг " + online.getPing() + " мс, " + online.getWorld().getName() + ")" : "&7офлайн"));
                    if (op.getFirstPlayed() > 0) msg(sender, "  &7Первый вход: &f" + Text.dateTime(op.getFirstPlayed(), zone));
                    if (online == null && op.getLastSeen() > 0) msg(sender, "  &7Был: &f" + Text.dateTime(op.getLastSeen(), zone));
                    try {
                        long ticks = online != null ? online.getStatistic(Statistic.PLAY_ONE_MINUTE) : op.getStatistic(Statistic.PLAY_ONE_MINUTE);
                        msg(sender, "  &7Наиграно: &f" + Text.duration(ticks * 50L));
                    } catch (Exception ignored) {
                    }
                    msg(sender, "  &7Активных варнов: &e" + a[0] + " &8| &7жалоб на него: &f" + a[4] + " &8| &7флагов Grim (24ч): " + ((Integer) a[3] > 0 ? "&c" : "&a") + a[3]);
                    List<String> st = new ArrayList<>();
                    if (plugin.freeze().isFrozen(u)) st.add("&b❄ заморожен");
                    if (plugin.essentials().isMuted(u)) st.add("&c✉ мут");
                    if (plugin.essentials().isJailed(u)) st.add("&c▦ тюрьма");
                    if (op.isBanned()) st.add("&4⛔ бан");
                    if (!st.isEmpty()) msg(sender, "  &7Сейчас: " + String.join(" &8| ", st));
                    if (full) {
                        @SuppressWarnings("unchecked") List<PlayerData.Punishment> h = (List<PlayerData.Punishment>) a[1];
                        if (!h.isEmpty()) {
                            msg(sender, "  &6Последние наказания:");
                            for (PlayerData.Punishment x : h) {
                                msg(sender, "   &8#" + x.id() + " &c" + x.type() + " &7" + Text.date(x.time(), zone) + " &8от &f" + x.actor()
                                        + (x.reason() != null ? " &8— &7" + Text.cut(x.reason(), 40) : "") + (x.revokedBy() != null ? " &8(отменено)" : ""));
                            }
                        }
                        @SuppressWarnings("unchecked") List<PlayerData.Login> l = (List<PlayerData.Login>) a[2];
                        if (!l.isEmpty()) {
                            msg(sender, "  &9Входы:");
                            for (PlayerData.Login x : l) {
                                msg(sender, "   &f" + Text.dateTime(x.joined(), zone) + " &8IP " + (me == Role.OWNER ? x.ip() : Text.maskIp(x.ip())));
                            }
                        }
                    } else {
                        msg(sender, "  &8Полный профиль, история наказаний и входов — с должности Admin.");
                    }
                    msg(sender, "&8&m                                                  ");
                }));
    }

    // ---------------------------------------------------------------- /setrole

    private void setrole(CommandSender sender, Player p, Command cmd, String label, String[] args) {
        if (args.length < 2) {
            usage(sender, "/setrole <ник> <helper|moderator|admin|sradmin|tech|techadmin|owner|none>");
            return;
        }
        if (p != null && !gate(p, cmd, label, args, "kryvanta.setrole")) return;
        Role me = p == null ? Role.OWNER : plugin.roles().role(p);
        UUID u = uuid(args[0]);
        if (u == null) {
            notFound(sender);
            return;
        }
        Role want = args[1].equalsIgnoreCase("none") || args[1].equalsIgnoreCase("снять") ? null : Role.parse(args[1]);
        if (want == null && !(args[1].equalsIgnoreCase("none") || args[1].equalsIgnoreCase("снять"))) {
            msg(sender, "&cНеизвестная должность: " + args[1]);
            return;
        }
        if (p != null && u.equals(p.getUniqueId())) {
            msg(sender, "&cНельзя менять свою должность.");
            return;
        }
        Role current = plugin.roles().role(u);
        if (current == null && !plugin.roles().luckPerms()) current = null;
        Set<Role> allowed = StaffMenus.assignable(me);
        if (want != null && !allowed.contains(want)) {
            msg(sender, "&cВы не можете выдать должность &7" + want.upper() + "&c." + (me == Role.SRADMIN ? " &7SRAdmin выдаёт только Helper и Moderator." : ""));
            denied(p, args);
            return;
        }
        if (current != null && !allowed.contains(current)) {
            msg(sender, "&cВы не можете менять должность сотрудника &7" + current.upper() + "&c.");
            denied(p, args);
            return;
        }
        if (current == Role.OWNER && p != null) {
            msg(sender, "&cДолжность владельца меняется только через консоль или LuckPerms.");
            denied(p, args);
            return;
        }
        String tn = displayName(args[0]);
        plugin.roles().setRole(u, want).whenComplete((v, e) -> Gui.main(plugin, () -> {
            if (e != null) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                msg(sender, "&cНе удалось: " + cause.getMessage());
                return;
            }
            msg(sender, "&8[&6KRYVANTA&8] &f" + tn + " &7теперь: " + (want == null ? "&fигрок" : want.color + want.title));
            if (p != null) staffLog(p, Journal.Kind.ROLE, "/setrole " + tn + " " + (want == null ? "none" : want.key), tn, null);
            Player t = Bukkit.getPlayer(u);
            if (t != null) msg(t, "&8[&6KRYVANTA&8] &7Ваша должность: " + (want == null ? "&fигрок" : want.color + want.ru) + (want != null ? " &8| &e/work" : ""));
        }));
    }

    private void denied(Player p, String[] args) {
        if (p == null) return;
        plugin.journal().log(p.getUniqueId(), p.getName(), plugin.roles().role(p), plugin.staff().session(p.getUniqueId()), Journal.Kind.DENIED,
                "/setrole " + String.join(" ", args), args.length > 0 ? args[0] : null, false, "запрещённая должность");
    }

    // ---------------------------------------------------------------- /kcore

    private void kcore(CommandSender sender, Player p, Command cmd, String label, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "status";
        if (sub.equals("acflag")) {
            if (p != null) {
                msg(sender, "&cТолько из консоли (Grim).");
                return;
            }
            plugin.grimFlag(args);
            return;
        }
        if (p != null && !gate(p, cmd, label, args, null)) return;
        Role me = p == null ? Role.OWNER : plugin.roles().role(p);
        switch (sub) {
            case "reload" -> {
                if (me != Role.OWNER && me != Role.TECHADMIN) {
                    msg(sender, CommandGuard.noAccess("TECHADMIN"));
                    return;
                }
                plugin.reloadAll();
                msg(sender, "&8[&6KRYVANTA&8] &aКонфигурация перечитана: config.yml и commands.yml.");
            }
            case "selftest" -> {
                if (me != Role.OWNER) {
                    msg(sender, CommandGuard.noAccess("OWNER"));
                    return;
                }
                for (String l : plugin.selftest()) msg(sender, l);
            }
            default -> {
                msg(sender, "&6&lKRYVANTA CORE &f" + plugin.getPluginMeta().getVersion());
                msg(sender, "&7На смене: &f" + plugin.staff().sessions().size() + " &8| &7заморожено: &f" + plugin.freeze().all().size()
                        + " &8| &7персонал: &f" + plugin.roles().roster().size());
                for (String l : plugin.tech().dependencies()) msg(sender, " " + l);
            }
        }
    }

    // ---------------------------------------------------------------- подсказки

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String label, String[] args) {
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        String last = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        switch (name) {
            case "stafftime" -> {
                if (args.length == 1) out.addAll(List.of("today", "yesterday", "week", "month", "all", "online", "grant", "revoke"));
                else if (args.length == 2) players(out);
            }
            case "kcore" -> {
                if (args.length == 1) out.addAll(List.of("status", "reload", "selftest"));
            }
            case "setrole" -> {
                if (args.length == 1) players(out);
                else if (args.length == 2) out.addAll(List.of("helper", "moderator", "admin", "sradmin", "tech", "techadmin", "owner", "none"));
            }
            case "tempmute" -> {
                if (args.length == 1) players(out);
                else if (args.length == 2) out.addAll(List.of("10m", "30m", "1h", "6h", "1d"));
            }
            case "freeze" -> {
                if (args.length == 1) players(out);
                else if (args.length == 2) out.addAll(List.of("5", "10", "15", "30"));
            }
            case "reports" -> {
                if (args.length == 1) out.add("all");
            }
            case "work", "ownermenu", "techadminmenu", "sradminmenu", "adminmenu", "modmenu", "helpermenu", "techmenu" -> {
            }
            default -> {
                if (args.length == 1) players(out);
            }
        }
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }

    private static void players(List<String> out) {
        for (Player pl : Bukkit.getOnlinePlayers()) out.add(pl.getName());
    }
}
