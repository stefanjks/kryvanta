package net.kryvanta.survival.cmd;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.contract.Contract;
import net.kryvanta.survival.contract.ContractMenu;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.event.EventType;
import net.kryvanta.survival.event.GameEvent;
import net.kryvanta.survival.prof.Profession;
import net.kryvanta.survival.quest.Category;
import net.kryvanta.survival.settle.Settlement;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Все команды плагина. */
public final class Commands implements TabExecutor {
    private final KSPlugin plugin;

    public Commands(KSPlugin plugin) { this.plugin = plugin; }

    private static void msg(CommandSender s, String mm) { s.sendMessage(Fmt.msg(mm)); }

    private static String join(String[] a, int from) { return String.join(" ", Arrays.copyOfRange(a, Math.min(from, a.length), a.length)); }

    private static long num(String s) {
        try { return Long.parseLong(s.replace("_", "").replace(" ", "")); } catch (Exception e) { return -1; }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] a) {
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        if (name.equals("ksurv")) { admin(sender, a); return true; }
        if (!(sender instanceof Player p)) { msg(sender, "Команда только для игроков."); return true; }
        if (!p.hasPermission("kryvanta.survival.use")) { msg(p, Fmt.RED + "Нет доступа."); return true; }
        switch (name) {
            case "menu" -> plugin.menus().main(p);
            case "quests" -> {
                Category c = Category.DAILY;
                if (a.length > 0) for (Category x : Category.values()) if (x.name().equalsIgnoreCase(a[0])) c = x;
                plugin.menus().quests(p, c);
            }
            case "daily" -> plugin.menus().quests(p, Category.DAILY);
            case "vote" -> {
                if (a.length > 0 && a[0].equalsIgnoreCase("check")) plugin.votes().check(p, null);
                else if (a.length > 0 && a[0].equalsIgnoreCase("request")) plugin.votes().request(p);
                else plugin.menus().vote(p);
            }
            case "events" -> {
                if (a.length > 0 && a[0].equalsIgnoreCase("join")) plugin.events().join(p);
                else if (a.length > 0 && a[0].equalsIgnoreCase("leave")) plugin.events().leave(p);
                else plugin.menus().events(p);
            }
            case "settlement" -> settlement(p, a);
            case "contracts" -> plugin.menus().contracts(p, a.length > 0 && a[0].equalsIgnoreCase("mine") ? ContractMenu.View.MINE
                    : a.length > 0 && a[0].equalsIgnoreCase("create") ? ContractMenu.View.HELP : ContractMenu.View.BOARD);
            case "contract" -> contract(p, a);
            case "dungeon" -> dungeon(p, a);
            case "profession" -> {
                if (a.length > 0) {
                    Profession pr = parseProfession(a[0]);
                    if (pr != null) { plugin.professions().choose(p, pr); return true; }
                }
                plugin.menus().professions(p);
            }
            case "achievements" -> plugin.menus().achievements(p);
            case "profile" -> {
                if (a.length == 0) { plugin.menus().profile(p, p.getUniqueId(), p.getName()); return true; }
                Player t = Bukkit.getPlayerExact(a[0]);
                if (t != null) { plugin.menus().profile(p, t.getUniqueId(), t.getName()); return true; }
                plugin.players().findByName(a[0]).thenAccept(id -> KS.main(() -> {
                    if (id == null) msg(p, Fmt.RED + "Игрок не найден.");
                    else plugin.menus().profile(p, id, a[0]);
                }));
            }
            case "leaders" -> plugin.menus().leaders(p);
            case "rep" -> {
                if (a.length == 0) { msg(p, Fmt.GRAY + "Использование: " + Fmt.LIGHT + "/rep <ник>" + Fmt.GRAY + " — сказать спасибо игроку"); return true; }
                Player t = Bukkit.getPlayerExact(a[0]);
                if (t == null) { msg(p, Fmt.RED + "Игрок должен быть в сети."); return true; }
                plugin.rep().give(p, t);
            }
            default -> { return false; }
        }
        return true;
    }

    private static Profession parseProfession(String s) {
        Profession p = Profession.parse(s);
        if (p != null) return p;
        String l = s.toLowerCase(Locale.ROOT);
        for (Profession x : Profession.values()) if (x.label.toLowerCase(Locale.ROOT).startsWith(l)) return x;
        return null;
    }

    private void settlement(Player p, String[] a) {
        var ss = plugin.settlements();
        if (a.length == 0) { plugin.menus().settlements(p); return; }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "create" -> {
                if (!p.hasPermission("kryvanta.survival.settlement.create")) { msg(p, Fmt.RED + "Нет доступа."); return; }
                if (a.length < 2) { msg(p, Fmt.GRAY + "/settlement create <название>"); return; }
                ss.create(p, join(a, 1));
            }
            case "invite" -> {
                Player t = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : null;
                if (t == null) { msg(p, Fmt.RED + "Игрок должен быть в сети: /settlement invite <ник>"); return; }
                ss.invite(p, t);
            }
            case "accept" -> ss.accept(p);
            case "leave" -> ss.leave(p);
            case "kick" -> { if (a.length > 1) ss.kick(p, a[1]); }
            case "promote" -> { if (a.length > 1) ss.setRole(p, a[1], Settlement.Role.OFFICER); }
            case "demote" -> { if (a.length > 1) ss.setRole(p, a[1], Settlement.Role.MEMBER); }
            case "transfer" -> { if (a.length > 1) ss.setRole(p, a[1], Settlement.Role.OWNER); }
            case "desc" -> { if (a.length > 1) ss.setDescription(p, join(a, 1)); }
            case "deposit" -> ss.deposit(p, a.length > 1 ? num(a[1]) : -1);
            case "withdraw" -> ss.withdraw(p, a.length > 1 ? num(a[1]) : -1);
            case "claim" -> ss.claimHere(p);
            case "unclaim" -> ss.unclaimHere(p);
            case "disband" -> {
                if (a.length > 1 && a[1].equalsIgnoreCase("confirm")) ss.disband(p);
                else msg(p, Fmt.RED + "Это распустит поселение! Подтверди: " + Fmt.LIGHT + "/settlement disband confirm");
            }
            case "info" -> {
                Settlement s = a.length > 1 ? ss.byName(join(a, 1)) : ss.at(p.getLocation());
                if (s == null) { msg(p, Fmt.GRAY + "Поселение не найдено."); return; }
                msg(p, Fmt.GOLD + Fmt.esc(s.name) + Fmt.GRAY + " — " + Fmt.esc(s.descr == null ? "" : s.descr) + Fmt.GRAY + ". Уровень " + s.level
                        + ", жителей " + s.members.size() + ", чанков " + s.claims + ", казна " + Fmt.kry(s.treasury));
            }
            default -> plugin.menus().settlements(p);
        }
    }

    private void contract(Player p, String[] a) {
        if (!p.hasPermission("kryvanta.survival.contract.create")) { msg(p, Fmt.RED + "Нет доступа."); return; }
        if (a.length < 2) { plugin.menus().contracts(p, ContractMenu.View.HELP); return; }
        String t = a[0].toLowerCase(Locale.ROOT);
        var cs = plugin.contracts();
        if (t.equals("build")) {
            cs.createBuild(p, num(a[1]), join(a, 2));
            return;
        }
        Contract.Type type = switch (t) {
            case "gather" -> Contract.Type.GATHER;
            case "deliver" -> Contract.Type.DELIVER;
            case "find" -> Contract.Type.FIND;
            default -> null;
        };
        if (type == null || a.length < 3) { plugin.menus().contracts(p, ContractMenu.View.HELP); return; }
        long amount = num(a[1]), reward = num(a[2]);
        cs.createItems(p, type, p.getInventory().getItemInMainHand().getType(), (int) Math.min(Integer.MAX_VALUE, amount), reward, a.length > 3 ? join(a, 3) : null);
    }

    private void dungeon(Player p, String[] a) {
        var ds = plugin.dungeons();
        if (a.length == 0) { plugin.menus().dungeons(p); return; }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "invite" -> {
                Player t = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : null;
                if (t == null) { msg(p, Fmt.RED + "Игрок должен быть в сети."); return; }
                ds.invite(p, t);
            }
            case "accept" -> ds.accept(p);
            case "leave" -> ds.leaveParty(p);
            case "start" -> ds.start(p);
            default -> plugin.menus().dungeons(p);
        }
    }

    // ------------------------------------------------------------------ администрирование

    private void admin(CommandSender s, String[] a) {
        boolean console = s instanceof ConsoleCommandSender;
        if (a.length == 0) {
            msg(s, Fmt.GOLD + "KryvantaSurvival " + plugin.getPluginMeta().getVersion() + Fmt.GRAY + " — команды: reload, status, event, stream, vote, contract, settlement, dungeon, bypass, ledger");
            return;
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (sub.equals("stream")) {
            if (!s.hasPermission("kryvanta.survival.stream")) { msg(s, Fmt.RED + "Нет доступа."); return; }
            EventType t = a.length > 1 ? EventType.parse(a[1]) : null;
            if (t == null) { msg(s, "ksurv stream <meteor|siege|rare_mine|world_boss> [зритель]"); return; }
            plugin.events().streamStart(t, a.length > 2 ? join(a, 2) : "", s);
            return;
        }
        if (sub.equals("vote") && s.hasPermission("kryvanta.survival.vote.approve")) { vote(s, a); return; }
        if (!s.hasPermission("kryvanta.survival.admin")) { msg(s, Fmt.RED + "Нет доступа."); return; }
        switch (sub) {
            case "reload" -> { plugin.reloadAll(); msg(s, Fmt.GREEN + "Конфиги перезагружены (config.yml, quests.yml, achievements.yml)."); }
            case "status" -> {
                GameEvent cur = plugin.events().current();
                msg(s, Fmt.GRAY + "Экономика: " + Fmt.LIGHT + plugin.eco().providerName() + Fmt.GRAY + " | Votifier: " + Fmt.LIGHT + (plugin.votes().votifierHooked() ? "подключён" : "нет")
                        + Fmt.GRAY + " | Discord: " + Fmt.LIGHT + (plugin.discord().enabled() ? "вкл" : "выкл"));
                msg(s, Fmt.GRAY + "Событие: " + Fmt.LIGHT + (cur == null ? "нет" : cur.type.label + " — " + cur.status())
                        + Fmt.GRAY + " | Подземелий идёт: " + Fmt.LIGHT + plugin.dungeons().running()
                        + Fmt.GRAY + " | Поселений: " + Fmt.LIGHT + plugin.settlements().count()
                        + Fmt.GRAY + " | Контрактов на доске: " + Fmt.LIGHT + plugin.contracts().board().size());
            }
            case "event" -> {
                if (a.length < 2) { msg(s, "ksurv event start <тип> | stop | list"); return; }
                switch (a[1].toLowerCase(Locale.ROOT)) {
                    case "start" -> {
                        EventType t = a.length > 2 ? EventType.parse(a[2]) : null;
                        if (t == null) { msg(s, "Типы: meteor, blood_moon, siege, rare_mine, world_boss"); return; }
                        plugin.events().start(t, "admin:" + s.getName(), s);
                    }
                    case "stop" -> { plugin.events().stopCurrent(false); msg(s, "Событие остановлено."); }
                    default -> { for (EventType t : EventType.values()) msg(s, Fmt.LIGHT + t.key() + Fmt.GRAY + " — " + t.label); }
                }
            }
            case "contract" -> {
                if (a.length >= 4 && a[1].equalsIgnoreCase("resolve")) {
                    long id = num(a[2]);
                    plugin.contracts().adminResolve(id, a[3].equalsIgnoreCase("pay"), r -> msg(s, r));
                } else {
                    var list = plugin.contracts().disputes();
                    if (list.isEmpty()) msg(s, "Споров нет.");
                    for (Contract c : list) msg(s, Fmt.LIGHT + "#" + c.id + " " + Fmt.esc(c.title) + Fmt.GRAY + " — " + Fmt.esc(c.creatorName) + " → " + Fmt.esc(c.executorName) + ", " + Fmt.kry(c.reward));
                }
            }
            case "settlement" -> {
                if (a.length >= 3 && a[1].equalsIgnoreCase("disband")) plugin.settlements().adminDisband(join(a, 2), r -> msg(s, r));
                else msg(s, "ksurv settlement disband <название>");
            }
            case "dungeon" -> { plugin.dungeons().adminStopAll(); msg(s, "Все подземелья остановлены."); }
            case "bypass" -> {
                if (!(s instanceof Player p)) return;
                msg(p, plugin.settlements().toggleBypass(p) ? Fmt.GOLD + "Обход защиты поселений и арен включён." : Fmt.GRAY + "Обход защиты выключен.");
            }
            case "ledger" -> {
                if (a.length < 2) { msg(s, "ksurv ledger <ник>"); return; }
                ledger(s, a[1]);
            }
            case "selftest" -> {
                if (!console) { msg(s, "Только из консоли."); return; }
                new SelfTest(plugin).run(s);
            }
            default -> msg(s, "Неизвестная подкоманда.");
        }
    }

    private void vote(CommandSender s, String[] a) {
        var vs = plugin.votes();
        if (a.length >= 3 && a[1].equalsIgnoreCase("approve")) { vs.approve(s.getName(), a[2], r -> msg(s, r)); return; }
        if (a.length >= 3 && a[1].equalsIgnoreCase("deny")) { vs.deny(s.getName(), a[2], r -> msg(s, r)); return; }
        vs.pending().thenAccept(list -> KS.main(() -> {
            if (list.isEmpty()) { msg(s, "Заявок на голос за сегодня нет."); return; }
            for (var r : list) msg(s, Fmt.LIGHT + Fmt.esc(r.nick()) + Fmt.GRAY + " — " + Fmt.dateTime(r.created(), plugin.periods().zone())
                    + " " + Fmt.GREEN + "<click:run_command:'/ksurv vote approve " + r.nick() + "'>[✔]</click> " + Fmt.RED + "<click:run_command:'/ksurv vote deny " + r.nick() + "'>[✖]</click>");
        }));
    }

    private void ledger(CommandSender s, String nick) {
        plugin.db().submit(c -> {
            List<String> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT created,amount,kind,status,note FROM ledger WHERE lower(name)=? ORDER BY id DESC LIMIT 15")) {
                ps.setString(1, nick.toLowerCase(Locale.ROOT));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) out.add(Fmt.dateTime(rs.getLong(1), plugin.periods().zone()) + "  " + (rs.getLong(2) >= 0 ? "+" : "") + rs.getLong(2)
                            + " KRY  " + rs.getString(3) + " [" + rs.getString(4) + "] " + (rs.getString(5) == null ? "" : rs.getString(5)));
                }
            }
            return out;
        }).thenAccept(lines -> KS.main(() -> {
            msg(s, Fmt.GOLD + "Журнал KRY: " + Fmt.esc(nick) + " (последние 15)");
            if (lines.isEmpty()) msg(s, Fmt.GRAY + "Записей нет.");
            for (String l : lines) s.sendMessage(Fmt.mm(Fmt.GRAY + Fmt.esc(l)));
        }));
    }

    // ------------------------------------------------------------------ подсказки

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command cmd, @NotNull String label, @NotNull String[] a) {
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        List<String> opts = switch (name) {
            case "settlement" -> a.length == 1 ? List.of("create", "invite", "accept", "leave", "kick", "promote", "demote", "transfer", "desc", "deposit", "withdraw", "claim", "unclaim", "info", "disband")
                    : a.length == 2 && List.of("invite", "kick", "promote", "demote", "transfer").contains(a[0].toLowerCase(Locale.ROOT)) ? players() : List.of();
            case "contract" -> a.length == 1 ? List.of("gather", "deliver", "find", "build") : List.of();
            case "contracts" -> a.length == 1 ? List.of("mine", "create") : List.of();
            case "dungeon" -> a.length == 1 ? List.of("invite", "accept", "leave", "start") : a.length == 2 && a[0].equalsIgnoreCase("invite") ? players() : List.of();
            case "events" -> a.length == 1 ? List.of("join", "leave") : List.of();
            case "vote" -> a.length == 1 ? List.of("check", "request") : List.of();
            case "quests" -> {
                List<String> l = new ArrayList<>();
                if (a.length == 1) for (Category c : Category.values()) l.add(c.name().toLowerCase(Locale.ROOT));
                yield l;
            }
            case "profession" -> {
                List<String> l = new ArrayList<>();
                if (a.length == 1) for (Profession p : Profession.values()) l.add(p.name().toLowerCase(Locale.ROOT));
                yield l;
            }
            case "profile", "rep" -> a.length == 1 ? players() : List.of();
            case "ksurv" -> {
                if (a.length == 1) yield List.of("reload", "status", "event", "stream", "vote", "contract", "settlement", "dungeon", "bypass", "ledger");
                if (a.length == 2 && a[0].equalsIgnoreCase("event")) yield List.of("start", "stop", "list");
                if (a.length == 3 && a[0].equalsIgnoreCase("event") && a[1].equalsIgnoreCase("start") || a.length == 2 && a[0].equalsIgnoreCase("stream")) {
                    List<String> l = new ArrayList<>();
                    for (EventType t : EventType.values()) l.add(t.key());
                    yield l;
                }
                if (a.length == 2 && a[0].equalsIgnoreCase("vote")) yield List.of("approve", "deny", "pending");
                if (a.length == 3 && a[0].equalsIgnoreCase("vote")) yield players();
                yield List.of();
            }
            default -> List.of();
        };
        String last = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String o : opts) if (o.toLowerCase(Locale.ROOT).startsWith(last)) out.add(o);
        return out;
    }

    private static List<String> players() {
        List<String> l = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) l.add(p.getName());
        return l;
    }
}
