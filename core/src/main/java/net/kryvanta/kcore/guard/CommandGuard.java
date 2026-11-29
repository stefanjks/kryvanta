package net.kryvanta.kcore.guard;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.guard.CommandRules.Rule;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.staff.Journal;
import net.kryvanta.kcore.staff.StaffSession;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.ProxiedCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.entity.minecart.CommandMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.event.server.ServerCommandEvent;

/**
 * Command Permission Manager. Служебная команда выполняется, только если одновременно:
 * есть право её плагина (LuckPerms), есть должность нужного уровня, включён рабочий режим,
 * сотрудник не заблокирован и цель не защищена правилами безопасности.
 *
 * Где проверяется:
 * 1) PlayerCommandPreprocessEvent — всё, что игрок вводит в чат (алиасы и /плагин:команда сводятся к настоящей команде);
 * 2) обёртка исполнителя команд других плагинов — то, что GUI и другие плагины запускают через performCommand/dispatchCommand;
 * 3) ServerCommandEvent и отправитель-командный блок — командные блоки и вагонетки;
 * 4) свои команды KRYVANTA CORE проверяют то же самое в начале выполнения.
 * Команды, которых нет в commands.yml, не трогаются.
 */
public final class CommandGuard implements Listener {
    public record Verdict(boolean allowed, String message, Rule rule, Role role, String targetName) {
        static Verdict allow(Rule r, Role role, String target) {
            return new Verdict(true, null, r, role, target);
        }

        static Verdict deny(String msg, Rule r, Role role, String target) {
            return new Verdict(false, msg, r, role, target);
        }
    }

    private record Approval(Command cmd, int tick) {}

    private static final Pattern IP = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$|^[0-9a-fA-F:]+:[0-9a-fA-F:]*$");

    private final KryvantaCore plugin;
    private final CommandRules rules;
    private final Map<UUID, Approval> approved = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Long>> recent = new ConcurrentHashMap<>();
    private final Map<UUID, Long> macroUntil = new ConcurrentHashMap<>();
    private final List<PluginCommand> wrapped = new ArrayList<>();
    private boolean loggedOnce;

    public CommandGuard(KryvantaCore plugin, CommandRules rules) {
        this.plugin = plugin;
        this.rules = rules;
    }

    public CommandRules rules() {
        return rules;
    }

    // ================================================================ оценка

    public Verdict evaluate(Player p, Command cmd, String label, String[] args) {
        Rule rule = rules.find(cmd, label);
        if (rule == null) return Verdict.allow(null, null, null);
        Role role = plugin.roles().role(p);
        String lbl = CommandRules.strip(label);

        // особые правила /gamemode
        if ("gamemode".equals(rule.special())) return gamemode(p, role, rule, lbl, args);

        if (role == null) return Verdict.deny(noAccess(rule.needText()), rule, null, null);
        if (plugin.admin().isBlocked(p.getUniqueId())) return Verdict.deny("&cВаш доступ персонала заблокирован.", rule, role, null);
        if (!rule.allows(role)) return Verdict.deny(noAccess(rule.needText()), rule, role, null);
        if (needsWork(rule, role) && !plugin.staff().isWorking(p)) return Verdict.deny(noWork(), rule, role, null);

        String target = null;
        if (rule.target() >= 0 && args.length > rule.target()) {
            target = args[rule.target()];
            String why = protectedTarget(p, role, target);
            if (why != null) return Verdict.deny(why, rule, role, target);
            if ("mute-toggle".equals(rule.special()) && !role.covers(Role.ADMIN)) {
                UUID tu = resolve(target);
                if (tu != null && plugin.essentials().isMuted(tu)) {
                    return Verdict.deny("&cИгрок уже в муте. Снять мут может только &7ADMIN&c.", rule, role, target);
                }
            }
        }
        return Verdict.allow(rule, role, target);
    }

    private boolean needsWork(Rule rule, Role role) {
        if (!rule.work()) return false;
        return role != Role.OWNER || plugin.settings().bool("staff-mode.owner-requires-work", true);
    }

    private Verdict gamemode(Player p, Role role, Rule rule, String lbl, String[] args) {
        GameMode mode = switch (lbl) {
            case "creative", "gmc", "ecreative", "egmc" -> GameMode.CREATIVE;
            case "survival", "gms", "esurvival", "egms" -> GameMode.SURVIVAL;
            case "adventure", "gma", "eadventure", "egma" -> GameMode.ADVENTURE;
            case "spectator", "gmsp", "espectator", "egmsp" -> GameMode.SPECTATOR;
            case "gamemode", "gm", "egamemode", "egm" -> args.length > 0 ? parseMode(args[0]) : null;
            default -> null; // gmt и неизвестное — переключение режимов, только Owner
        };
        boolean explicitLabel = !Set.of("gamemode", "gm", "egamemode", "egm").contains(lbl);
        int targetIdx = explicitLabel ? 0 : 1;
        String target = args.length > targetIdx ? args[targetIdx] : null;
        Role need = mode == GameMode.SPECTATOR ? rules.gmSpectator : rules.gmOther;
        boolean other = target != null && !target.equalsIgnoreCase(p.getName());
        if (role == null) return Verdict.deny(noAccess(need.upper()), rule, null, target);
        if (plugin.admin().isBlocked(p.getUniqueId())) return Verdict.deny("&cВаш доступ персонала заблокирован.", rule, role, target);
        if (!role.covers(need)) {
            String extra = mode == null ? "" : " &8(режим " + mode.name().toLowerCase(Locale.ROOT) + ")";
            return Verdict.deny(noAccess(need.upper()) + extra, rule, role, target);
        }
        if (other && !role.covers(rules.gmOthers)) {
            return Verdict.deny(noAccess(rules.gmOthers.upper()) + " &8(режим другому игроку)", rule, role, target);
        }
        if (needsWork(rule, role) && !plugin.staff().isWorking(p)) return Verdict.deny(noWork(), rule, role, target);
        return Verdict.allow(rule, role, target);
    }

    private static GameMode parseMode(String s) {
        return switch (s.toLowerCase(Locale.ROOT)) {
            case "0", "s", "survival", "surv" -> GameMode.SURVIVAL;
            case "1", "c", "creative" -> GameMode.CREATIVE;
            case "2", "a", "adventure" -> GameMode.ADVENTURE;
            case "3", "sp", "spec", "spectator" -> GameMode.SPECTATOR;
            default -> null;
        };
    }

    /** Нельзя применять служебные команды к сотруднику своей или старшей должности. */
    private String protectedTarget(Player actor, Role actorRole, String target) {
        if (!plugin.settings().bool("security.protect-staff-targets", true)) return null;
        if (target == null || target.isEmpty() || target.startsWith("@") || target.equals("*") || IP.matcher(target).matches()) return null;
        UUID tu = resolve(target);
        if (tu == null || tu.equals(actor.getUniqueId())) return null;
        Role tr = plugin.roles().role(tu);
        if (tr == null) return null;
        if (!actorRole.outranks(tr)) return "&cНельзя применить к сотруднику с должностью &7" + tr.upper() + "&c.";
        return null;
    }

    /** Ник → UUID без запросов в сеть (сервер в offline-mode). */
    public static UUID resolve(String name) {
        Player p = Bukkit.getPlayerExact(name);
        if (p != null) return p.getUniqueId();
        OfflinePlayer op = Bukkit.getOfflinePlayerIfCached(name);
        if (op != null) return op.getUniqueId();
        if (!name.matches("[A-Za-z0-9_]{1,16}")) return null;
        return Bukkit.getOnlineMode() ? null : UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public static String noAccess(String need) {
        return "&cУ вас нет доступа к этой команде.\n&7Необходимая должность: " + need + ".";
    }

    public static String noWork() {
        return "&cСлужебные команды работают только в рабочем режиме.\n&7Включите его: &e/work";
    }

    // ================================================================ выполнение

    /** Проверка + запись в журнал. false — команда запрещена (сообщение уже отправлено). */
    public boolean check(Player p, Command cmd, String label, String[] args, String via) {
        Verdict v = evaluate(p, cmd, label, args);
        String line = "/" + label + (args.length > 0 ? " " + String.join(" ", args) : "");
        if (!v.allowed()) {
            p.sendMessage(Text.color(v.message()));
            p.playSound(p.getLocation(), org.bukkit.Sound.ENTITY_VILLAGER_NO, 0.6f, 1f);
            StaffSession s = plugin.staff().session(p.getUniqueId());
            plugin.journal().log(p.getUniqueId(), p.getName(), v.role(), s, Journal.Kind.DENIED, line, v.targetName(), false, via);
            plugin.getLogger().info("[Доступ] " + p.getName() + " → " + line + " — запрещено (" + Text.strip(Text.color(v.message())).replace('\n', ' ') + ")");
            return false;
        }
        if (v.rule() != null && !p.getUniqueId().equals(silent)) record(p, v, cmd, label, args, line, via);
        return true;
    }

    private volatile UUID silent;

    /**
     * Выполнить команду от имени сотрудника без отдельной записи в журнал (её уже записала команда KRYVANTA,
     * например /tempmute → мут Essentials). Проверка доступа при этом всё равно выполняется.
     * Вызывать вне выполнения другой команды (иначе Minecraft отложит её до конца текущей).
     */
    public boolean runSilently(Player p, String line) {
        silent = p.getUniqueId();
        try {
            return p.performCommand(line);
        } finally {
            silent = null;
        }
    }

    private void record(Player p, Verdict v, Command cmd, String label, String[] args, String line, String via) {
        StaffSession s = plugin.staff().session(p.getUniqueId());
        if (s != null) s.actions.incrementAndGet();
        boolean own = cmd instanceof PluginCommand pc && pc.getPlugin() == plugin;
        String punish = v.rule().punish();
        if (punish != null && !own && v.targetName() != null) {
            String type = punish;
            String lbl = CommandRules.strip(label);
            UUID tu = resolve(v.targetName());
            boolean revoke = ("mute".equals(type) && tu != null && plugin.essentials().isMuted(tu))
                    || ("jail".equals(type) && (lbl.startsWith("unjail") || lbl.startsWith("eunjail") || (tu != null && plugin.essentials().isJailed(tu))));
            if (!revoke) {
                long dur = -1;
                String reason;
                switch (type) {
                    case "tempban" -> {
                        dur = args.length > 1 ? Text.parseDuration(args[1]) : -1;
                        reason = Text.join(args, 2);
                    }
                    case "mute" -> {
                        dur = args.length > 1 ? Text.parseDuration(args[1]) : -1;
                        reason = Text.join(args, dur > 0 ? 2 : 1);
                    }
                    case "jail" -> {
                        dur = args.length > 2 ? Text.parseDuration(args[2]) : -1;
                        reason = args.length > 1 ? "тюрьма " + args[1] : "";
                    }
                    default -> reason = Text.join(args, 1);
                }
                plugin.journal().punishment(type, tu, v.targetName(), reason.isEmpty() ? null : reason, dur, p.getName(), p.getUniqueId(), "kcore:" + lbl);
                plugin.journal().log(p.getUniqueId(), p.getName(), v.role(), s, Journal.Kind.PUNISH, line, v.targetName(), true, via);
                if (s != null) s.punishments.incrementAndGet();
                Role tr = tu == null ? null : plugin.roles().role(tu);
                if (tr != null) plugin.journal().alert(p.getUniqueId(), p.getName(), "PUNISH_STAFF", type + " → " + v.targetName() + " (" + tr.title + ")");
                return;
            }
            plugin.journal().log(p.getUniqueId(), p.getName(), v.role(), s, Journal.Kind.REVOKE, line, v.targetName(), true, via);
            return;
        }
        if (!own) plugin.journal().log(p.getUniqueId(), p.getName(), v.role(), s, Journal.Kind.COMMAND, line, v.targetName(), true, via);
    }

    private boolean macroBlocked(Player p) {
        long now = System.currentTimeMillis();
        Long until = macroUntil.get(p.getUniqueId());
        if (until != null && until > now) return true;
        int max = plugin.settings().i("security.macro.max-commands", 12);
        long win = plugin.settings().i("security.macro.window-seconds", 10) * 1000L;
        Deque<Long> q = recent.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
        synchronized (q) {
            q.addLast(now);
            while (!q.isEmpty() && now - q.peekFirst() > win) q.pollFirst();
            if (q.size() > max) {
                q.clear();
                macroUntil.put(p.getUniqueId(), now + plugin.settings().i("security.macro.cooldown-seconds", 30) * 1000L);
                plugin.journal().alert(p.getUniqueId(), p.getName(), "MACRO", max + "+ команд за " + win / 1000 + " с");
                return true;
            }
        }
        return false;
    }

    // ================================================================ точки перехвата

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerCommand(PlayerCommandPreprocessEvent e) {
        String msg = e.getMessage();
        if (msg.length() < 2) return;
        String[] parts = msg.substring(1).trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) return;
        String label = parts[0];
        Command cmd = Bukkit.getCommandMap().getCommand(label.toLowerCase(Locale.ROOT));
        if (cmd == null) return;
        if (cmd instanceof PluginCommand pc && pc.getPlugin() == plugin) return; // свои команды проверяют себя сами
        if (rules.find(cmd, label) == null) return;
        Player p = e.getPlayer();
        if (macroBlocked(p)) {
            p.sendMessage(Text.color("&cСлишком много служебных команд подряд. Подождите немного."));
            e.setCancelled(true);
            return;
        }
        String[] args = Arrays.copyOfRange(parts, 1, parts.length);
        if (!check(p, cmd, label, args, "chat")) {
            e.setCancelled(true);
            return;
        }
        approved.put(p.getUniqueId(), new Approval(cmd, Bukkit.getCurrentTick()));
    }

    /** Команда уже проверена в этом тике через чат — обёртка не проверяет второй раз. */
    boolean consumeApproval(Player p, Command cmd) {
        Approval a = approved.remove(p.getUniqueId());
        return a != null && a.cmd() == cmd && a.tick() == Bukkit.getCurrentTick();
    }

    /** Проверка внутри обёртки исполнителя (GUI, performCommand, командные блоки, консоль). */
    boolean checkWrapped(CommandSender sender, Command cmd, String label, String[] args) {
        if (rules.find(cmd, label) == null) return true;
        if (sender instanceof Player p) {
            if (consumeApproval(p, cmd)) return true;
            return check(p, cmd, label, args, "gui");
        }
        if (sender instanceof ProxiedCommandSender px) {
            if (px.getCaller() instanceof Player p) return check(p, cmd, label, args, "execute");
            return checkWrapped(px.getCaller(), cmd, label, args);
        }
        if (sender instanceof BlockCommandSender || sender instanceof CommandMinecart) {
            return commandBlock(sender, label + " " + String.join(" ", args));
        }
        // консоль и RCON — доверенные, только запись
        Rule r = rules.find(cmd, label);
        if (r != null && r.punish() != null) {
            plugin.journal().log(null, sender.getName(), null, null, Journal.Kind.CONSOLE, "/" + label + " " + String.join(" ", args), null, true, "console");
        }
        return true;
    }

    private boolean commandBlock(CommandSender sender, String line) {
        if (!"block".equalsIgnoreCase(plugin.settings().s("security.command-blocks", "block"))) return true;
        String where = sender instanceof BlockCommandSender b
                ? b.getBlock().getWorld().getName() + " " + b.getBlock().getX() + " " + b.getBlock().getY() + " " + b.getBlock().getZ()
                : "вагонетка";
        plugin.journal().log(null, "Командный блок", null, null, Journal.Kind.CMDBLOCK, "/" + line, where, false, null);
        plugin.journal().alert(null, "Командный блок (" + where + ")", "CMDBLOCK", Text.cut(line, 60));
        return false;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onServerCommand(ServerCommandEvent e) {
        CommandSender s = e.getSender();
        if (!(s instanceof BlockCommandSender) && !(s instanceof CommandMinecart)) return;
        String line = e.getCommand().startsWith("/") ? e.getCommand().substring(1) : e.getCommand();
        for (String sub : nested(line)) {
            String[] parts = sub.trim().split("\\s+");
            if (parts.length == 0) continue;
            Command cmd = Bukkit.getCommandMap().getCommand(parts[0].toLowerCase(Locale.ROOT));
            Rule r = rules.find(cmd, parts[0]);
            if (r == null || "execute".equals(r.key())) continue;
            if (!commandBlock(s, sub)) {
                e.setCancelled(true);
                return;
            }
        }
    }

    /** «execute as @p run ban X» → [«execute …», «ban X»]: вложенные команды тоже проверяются. */
    static List<String> nested(String line) {
        List<String> out = new ArrayList<>();
        out.add(line);
        String rest = line;
        int i;
        while ((i = rest.indexOf(" run ")) >= 0) {
            rest = rest.substring(i + 5).trim();
            out.add(rest);
        }
        return out;
    }

    // ================================================================ обёртки исполнителей

    /** Обернуть исполнителей команд других плагинов, для которых есть правила. */
    public void wrapAll() {
        Set<Command> seen = new HashSet<>();
        int added = 0;
        for (Command c : Bukkit.getCommandMap().getKnownCommands().values()) {
            if (!seen.add(c) || !(c instanceof PluginCommand pc) || pc.getPlugin() == plugin) continue;
            boolean controlled = rules.hasName(pc.getName());
            if (!controlled) for (String a : pc.getAliases()) if (rules.hasLabel(a)) controlled = true;
            if (!controlled) continue;
            CommandExecutor ex = pc.getExecutor();
            if (ex instanceof GuardedExecutor) continue;
            pc.setExecutor(new GuardedExecutor(this, ex));
            wrapped.add(pc);
            added++;
        }
        // Пишем в лог только когда появились новые команды — иначе при запуске сервера строка повторяется на каждый плагин.
        if (added > 0 || !loggedOnce) {
            loggedOnce = true;
            plugin.getLogger().info("Command Permission Manager: под защитой " + wrapped.size() + " команд других плагинов.");
        }
    }

    public void unwrapAll() {
        for (PluginCommand pc : wrapped) {
            if (pc.getExecutor() instanceof GuardedExecutor g) pc.setExecutor(g.delegate());
        }
        wrapped.clear();
    }

    @EventHandler
    public void onPluginEnable(PluginEnableEvent e) {
        if (e.getPlugin() == plugin) return;
        Bukkit.getScheduler().runTask(plugin, this::wrapAll);
    }

    public int wrappedCount() {
        return wrapped.size();
    }
}
