package net.kryvanta.kcore;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kryvanta.kcore.command.Commands;
import net.kryvanta.kcore.config.Settings;
import net.kryvanta.kcore.data.FreezeService;
import net.kryvanta.kcore.data.PlayerData;
import net.kryvanta.kcore.data.ReportService;
import net.kryvanta.kcore.db.Database;
import net.kryvanta.kcore.guard.CommandGuard;
import net.kryvanta.kcore.guard.CommandRules;
import net.kryvanta.kcore.hook.EssentialsBridge;
import net.kryvanta.kcore.hook.LpBridge;
import net.kryvanta.kcore.hook.TabBridge;
import net.kryvanta.kcore.menu.MenuListener;
import net.kryvanta.kcore.menu.PlayerMenus;
import net.kryvanta.kcore.menu.Prompt;
import net.kryvanta.kcore.menu.ReportMenus;
import net.kryvanta.kcore.menu.RoleMenus;
import net.kryvanta.kcore.menu.StaffMenus;
import net.kryvanta.kcore.menu.TechMenus;
import net.kryvanta.kcore.menu.TimeMenus;
import net.kryvanta.kcore.menu.WorkMenus;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.role.RoleService;
import net.kryvanta.kcore.staff.Access;
import net.kryvanta.kcore.staff.Journal;
import net.kryvanta.kcore.staff.StaffAdmin;
import net.kryvanta.kcore.staff.StaffChat;
import net.kryvanta.kcore.staff.StaffModeService;
import net.kryvanta.kcore.stats.DailyReports;
import net.kryvanta.kcore.stats.StaffStats;
import net.kryvanta.kcore.tech.TechService;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * ✦ KRYVANTA CORE 2.0 ✦ — Staff Mode, меню должностей, Command Permission Manager, рабочее время персонала.
 * Наследник KryvantaCore 1.2.0: та же папка plugins/KryvantaCore и база kryvanta.db.
 */
public final class KryvantaCore extends JavaPlugin implements Listener {
    private Settings settings;
    private Database db;
    private LpBridge lp;
    private RoleService roles;
    private StaffAdmin admin;
    private Journal journal;
    private StaffModeService staff;
    private CommandRules rules;
    private CommandGuard guard;
    private FreezeService freeze;
    private ReportService reports;
    private PlayerData data;
    private StaffStats stats;
    private DailyReports daily;
    private TechService tech;
    private TabBridge tab;
    private final EssentialsBridge essentials = new EssentialsBridge();
    private Access access;
    private Prompt prompt;
    private StaffChat staffChat;
    private WorkMenus workMenus;
    private RoleMenus roleMenus;
    private PlayerMenus playerMenus;
    private ReportMenus reportMenus;
    private StaffMenus staffMenus;
    private TimeMenus timeMenus;
    private TechMenus techMenus;
    private boolean papi;
    private PluginCommand grimWrapped;

    @Override
    public void onEnable() {
        getDataFolder().mkdirs();
        settings = new Settings(this);
        settings.load();
        if (!new File(getDataFolder(), "commands.yml").exists()) saveResource("commands.yml", false);

        db = new Database(new File(getDataFolder(), "kryvanta.db"), getLogger());
        try {
            db.open();
        } catch (Exception e) {
            getLogger().severe("База не открылась, KRYVANTA CORE выключается: " + e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
            try {
                lp = new LpBridge();
            } catch (Throwable t) {
                getLogger().warning("LuckPerms API недоступен: " + t);
            }
        } else {
            getLogger().warning("LuckPerms не найден — должности в запасном режиме (" +
                    (settings.bool("security.fallback-op-is-owner", true) ? "OP = Owner" : "только kryvanta.role.*") + ").");
        }

        roles = new RoleService(this, lp);
        admin = new StaffAdmin(db);
        admin.load();
        journal = new Journal(this, db);
        staff = new StaffModeService(this, db);
        rules = new CommandRules();
        rules.load(new File(getDataFolder(), "commands.yml"), getLogger());
        guard = new CommandGuard(this, rules);
        freeze = new FreezeService(this, db);
        freeze.load();
        reports = new ReportService(this, db);
        data = new PlayerData(this, db);
        stats = new StaffStats(this, db);
        daily = new DailyReports(this, db);
        tech = new TechService(this);
        tab = new TabBridge(getLogger());
        access = new Access(this);
        prompt = new Prompt(this);
        staffChat = new StaffChat(this);
        workMenus = new WorkMenus(this);
        roleMenus = new RoleMenus(this);
        playerMenus = new PlayerMenus(this);
        reportMenus = new ReportMenus(this);
        staffMenus = new StaffMenus(this);
        timeMenus = new TimeMenus(this);
        techMenus = new TechMenus(this);

        int stale = staff.closeStale();
        if (stale > 0) getLogger().info("Закрыто незавершённых смен после рестарта/сбоя: " + stale + " (время — до последней отметки, офлайн не считается).");
        int imported = data.importStaffSystem(new File(getDataFolder().getParentFile(), "StaffSystem/data.yml"));
        if (imported > 0) getLogger().info("Перенесено записей истории StaffSystem: " + imported);

        var pm = getServer().getPluginManager();
        pm.registerEvents(this, this);
        pm.registerEvents(guard, this);
        pm.registerEvents(staff, this);
        pm.registerEvents(freeze, this);
        pm.registerEvents(data, this);
        pm.registerEvents(new MenuListener(this), this);
        pm.registerEvents(prompt, this);
        pm.registerEvents(staffChat, this);

        Commands cmds = new Commands(this);
        for (String c : getDescription().getCommands().keySet()) {
            PluginCommand pc = getCommand(c);
            if (pc == null) continue;
            pc.setExecutor(cmds);
            pc.setTabCompleter(cmds);
        }

        if (lp != null) {
            if (settings.bool("integrations.luckperms-context", true)) lp.registerContext(staff::isWorking);
            lp.onUserChange(this, uuid -> Bukkit.getScheduler().runTask(this, () -> {
                Player p = Bukkit.getPlayer(uuid);
                if (p != null) roles.refresh(p);
            }));
        }
        if (settings.bool("integrations.placeholderapi", true) && pm.isPluginEnabled("PlaceholderAPI")) {
            try {
                papi = new net.kryvanta.kcore.hook.PapiExpansion(this).register();
            } catch (Throwable t) {
                getLogger().warning("PlaceholderAPI: " + t);
            }
        }

        Bukkit.getScheduler().runTaskTimer(this, staff::heartbeat, 300L, 300L);
        Bukkit.getScheduler().runTaskTimer(this, freeze::tick, 40L, 40L);
        Bukkit.getScheduler().runTaskTimer(this, daily::tick, 200L, 1200L);
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> roles.reloadRoster(), 100L, 6000L);

        // после загрузки всех плагинов
        Bukkit.getScheduler().runTask(this, () -> {
            guard.wrapAll();
            hookGrim();
            for (Player p : Bukkit.getOnlinePlayers()) roles.refresh(p);
            roles.reloadRoster();
            Plugin ss = pm.getPlugin("StaffSystem");
            if (ss != null && ss.isEnabled()) {
                getLogger().warning("ВНИМАНИЕ: включён StaffSystem — он перехватывает /work, /staffmenu, /ownermenu. Отключите его (см. docs/AUDIT.md).");
            }
            Command work = Bukkit.getCommandMap().getCommand("work");
            if (work instanceof PluginCommand pc && pc.getPlugin() != this) {
                getLogger().warning("/work занят плагином " + pc.getPlugin().getName() + ". Рабочий режим доступен как /kryvantacore:work");
            }
        });
        getLogger().info("KRYVANTA CORE " + getPluginMeta().getVersion() + " включён. LuckPerms: " + (lp != null ? "да" : "нет")
                + ", TAB: " + (tab.available() ? "да" : "нет") + ", PlaceholderAPI: " + (papi ? "да" : "нет"));
    }

    @Override
    public void onDisable() {
        MenuListener.closeAll();
        if (staff != null) staff.shutdown();
        if (data != null) data.shutdown();
        if (guard != null) guard.unwrapAll();
        if (grimWrapped != null && grimWrapped.getExecutor() instanceof GrimHook h) grimWrapped.setExecutor(h.delegate);
        if (lp != null) lp.close();
        if (db != null) db.close();
    }

    // ---------------------------------------------------------------- события

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        roles.refresh(e.getPlayer());
        Role r = roles.role(e.getPlayer());
        if (r != null) {
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (e.getPlayer().isOnline() && !staff.isWorking(e.getPlayer())) {
                    e.getPlayer().sendMessage(Text.color("&8[&6KRYVANTA&8] &7Вы " + r.color + r.ru + "&7. Начать смену: &e/work"));
                }
            }, 60L);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (Bukkit.getPlayer(e.getPlayer().getUniqueId()) == null) roles.forget(e.getPlayer().getUniqueId());
        }, 1L);
    }

    // ---------------------------------------------------------------- Grim

    /** Флаги Grim идут командой «kryvanta acflag …» (punishments.yml). Команду /kryvanta держит плагин Kryvanta — перехватываем только acflag. */
    private void hookGrim() {
        if (!settings.bool("integrations.grim", true)) return;
        Command c = Bukkit.getCommandMap().getCommand("kryvanta");
        if (c instanceof PluginCommand pc && pc.getPlugin() != this) {
            if (!(pc.getExecutor() instanceof GrimHook)) {
                pc.setExecutor(new GrimHook(this, pc.getExecutor()));
                grimWrapped = pc;
            }
        } else if (c == null) {
            Bukkit.getCommandMap().register("kryvantacore", new Command("kryvanta") {
                @Override
                public boolean execute(CommandSender sender, String label, String[] args) {
                    if (args.length > 0 && args[0].equalsIgnoreCase("acflag") && !(sender instanceof Player)) grimFlag(args);
                    else sender.sendMessage(Text.color("&7KRYVANTA CORE: &e/kcore"));
                    return true;
                }
            });
        }
    }

    public void grimFlag(String[] args) {
        if (args.length < 3 || !settings.bool("integrations.grim", true)) return;
        double vl = 0;
        try {
            vl = Double.parseDouble(args.length > 3 ? args[3] : "0");
        } catch (NumberFormatException ignored) {
        }
        data.grimFlag(args[1], args[2], vl, Text.join(args, 4));
    }

    static final class GrimHook implements TabExecutor {
        private final KryvantaCore plugin;
        final CommandExecutor delegate;

        GrimHook(KryvantaCore plugin, CommandExecutor delegate) {
            this.plugin = plugin;
            this.delegate = delegate;
        }

        @Override
        public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
            if (args.length > 0 && args[0].equalsIgnoreCase("acflag") && !(sender instanceof Player)) {
                plugin.grimFlag(args);
                return true;
            }
            return delegate.onCommand(sender, command, label, args);
        }

        @Override
        public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
            return delegate instanceof TabCompleter tc ? tc.onTabComplete(sender, command, label, args) : null;
        }
    }

    // ---------------------------------------------------------------- общее

    /** Сообщение персоналу онлайн (с правом kryvanta.staff.notify или Owner). */
    public void notifyStaff(String msg, UUID except) {
        String m = Text.color(msg);
        Runnable r = () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (except != null && p.getUniqueId().equals(except)) continue;
                Role role = roles.role(p);
                if (role != null && (role == Role.OWNER || p.hasPermission("kryvanta.staff.notify"))) p.sendMessage(m);
            }
        };
        if (Bukkit.isPrimaryThread()) r.run();
        else Bukkit.getScheduler().runTask(this, r);
    }

    public void lpSignal(Player p) {
        if (lp != null && settings.bool("integrations.luckperms-context", true)) lp.signal(p);
    }

    public void reloadAll() {
        settings.load();
        rules.load(new File(getDataFolder(), "commands.yml"), getLogger());
        guard.wrapAll();
        for (Player p : Bukkit.getOnlinePlayers()) {
            roles.refresh(p);
            staff.applyPrefix(p, staff.isWorking(p));
        }
    }

    public List<String> selftest() {
        List<String> out = new ArrayList<>();
        out.add("&6&lKRYVANTA CORE — самопроверка");
        Integer ok = db.sync(c -> Database.update(c, "INSERT OR REPLACE INTO kcore_meta(key, value) VALUES('selftest', ?)", String.valueOf(System.currentTimeMillis())));
        out.add((ok != null && ok > 0 ? "&a✔" : "&c✖") + " &7База kryvanta.db: запись");
        if (lp != null) {
            for (Role r : Role.values()) {
                String g = roles.primaryGroup(r);
                boolean ex = lp.groupExists(g);
                out.add((ex ? "&a✔" : "&e!") + " &7Группа LuckPerms для " + r.title + ": &f" + g + (ex ? "" : " &e(нет — создайте, см. docs/LUCKPERMS.md)"));
            }
        } else {
            out.add("&e! &7LuckPerms не подключён");
        }
        out.add((tab.available() ? "&a✔" : "&e!") + " &7TAB API");
        out.add("&a✔ &7Правил команд: &f" + rules.rules().size() + "&7, под защитой команд других плагинов: &f" + guard.wrappedCount());
        for (String c : new String[]{"work", "ownermenu", "staffchat", "freeze", "report", "stafftime"}) {
            Command cmd = Bukkit.getCommandMap().getCommand(c);
            boolean mine = cmd instanceof PluginCommand pc && pc.getPlugin() == this;
            out.add((mine ? "&a✔" : "&c✖") + " &7/" + c + (mine ? "" : " &cзанят: " + (cmd instanceof PluginCommand pc2 ? pc2.getPlugin().getName() : String.valueOf(cmd))));
        }
        Plugin ss = Bukkit.getPluginManager().getPlugin("StaffSystem");
        out.add((ss == null || !ss.isEnabled() ? "&a✔" : "&c✖") + " &7StaffSystem " + (ss == null || !ss.isEnabled() ? "не мешает" : "включён — конфликт"));
        out.add("&a✔ &7Часовой пояс: &f" + settings.zone);
        return out;
    }

    // ---------------------------------------------------------------- доступ к сервисам

    public Settings settings() { return settings; }
    public RoleService roles() { return roles; }
    public StaffAdmin admin() { return admin; }
    public Journal journal() { return journal; }
    public StaffModeService staff() { return staff; }
    public CommandGuard guard() { return guard; }
    public FreezeService freeze() { return freeze; }
    public ReportService reports() { return reports; }
    public PlayerData data() { return data; }
    public StaffStats stats() { return stats; }
    public DailyReports daily() { return daily; }
    public TechService tech() { return tech; }
    public TabBridge tab() { return tab; }
    public EssentialsBridge essentials() { return essentials; }
    public Access access() { return access; }
    public Prompt prompt() { return prompt; }
    public StaffChat staffChat() { return staffChat; }
    public WorkMenus workMenus() { return workMenus; }
    public RoleMenus roleMenus() { return roleMenus; }
    public PlayerMenus playerMenus() { return playerMenus; }
    public ReportMenus reportMenus() { return reportMenus; }
    public StaffMenus staffMenus() { return staffMenus; }
    public TimeMenus timeMenus() { return timeMenus; }
    public TechMenus techMenus() { return techMenus; }
    public boolean papiHooked() { return papi; }
    public Database db() { return db; }
}
