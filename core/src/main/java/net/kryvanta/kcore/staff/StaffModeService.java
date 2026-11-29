package net.kryvanta.kcore.staff;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.db.Database;
import net.kryvanta.kcore.menu.Menu;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Staff Mode: /work включает и выключает смену, всё время пишется в staff_sessions. */
public final class StaffModeService implements Listener {
    private final KryvantaCore plugin;
    private final Database db;
    private final Map<UUID, StaffSession> active = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Long>> toggles = new ConcurrentHashMap<>();

    public StaffModeService(KryvantaCore plugin, Database db) {
        this.plugin = plugin;
        this.db = db;
    }

    public boolean isWorking(Player p) {
        return active.containsKey(p.getUniqueId());
    }

    public boolean isWorking(UUID uuid) {
        return active.containsKey(uuid);
    }

    public StaffSession session(UUID uuid) {
        return active.get(uuid);
    }

    public Collection<StaffSession> sessions() {
        return new ArrayList<>(active.values());
    }

    /** Почему нельзя начать смену (null — можно). */
    public String enterProblem(Player p) {
        Role role = plugin.roles().role(p);
        if (role == null) return "&cУ вас нет должности персонала.";
        if (!p.hasPermission("kryvanta.work")) return "&cНет права &7kryvanta.work&c в LuckPerms.";
        StaffAdmin.Block b = plugin.admin().block(p.getUniqueId());
        if (b != null) {
            plugin.journal().alert(p.getUniqueId(), p.getName(), "BLOCKED_TRY", null);
            return "&cВаш доступ персонала заблокирован &7(" + b.by() + (b.reason() == null ? "" : ": " + b.reason()) + ")&c.";
        }
        if (plugin.settings().bool("staff-mode.ip-binding", true)) {
            String ip = p.getAddress() == null ? null : p.getAddress().getAddress().getHostAddress();
            if (!plugin.admin().ipAllowed(p.getUniqueId(), ip)) {
                plugin.journal().alert(p.getUniqueId(), p.getName(), "IP_MISMATCH", Text.maskIp(ip));
                return "&cРабочий режим с этого IP запрещён &7(привязка /ipbind)&c.";
            }
        }
        if (plugin.freeze().isFrozen(p.getUniqueId())) return "&cВы заморожены.";
        return null;
    }

    public boolean enter(Player p) {
        if (isWorking(p)) return true;
        String problem = enterProblem(p);
        if (problem != null) {
            p.sendMessage(Text.color(problem));
            return false;
        }
        Role role = plugin.roles().role(p);
        long now = System.currentTimeMillis();
        StaffSession s = new StaffSession(p.getUniqueId(), p.getName(), role, now, p.getGameMode(), p.getAllowFlight(), p.isFlying(),
                plugin.essentials().isVanished(p.getUniqueId()), p.getLocation().clone());
        active.put(p.getUniqueId(), s);
        db.run(c -> s.id(Database.insert(c, "INSERT INTO staff_sessions(uuid, name, role, start_ms, last_seen) VALUES(?,?,?,?,?)",
                s.uuid.toString(), s.name, role.name(), now, now)));
        plugin.journal().log(p.getUniqueId(), p.getName(), role, s, Journal.Kind.WORK_ON, "/work", null, true, null);
        applyPrefix(p, true);
        plugin.lpSignal(p);

        p.showTitle(Title.title(Text.c("&6&lKRYVANTA"), Text.c("&aРабочий режим включён &8• " + role.color + role.ru),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1800), Duration.ofMillis(400))));
        p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.2f);
        p.sendMessage(Text.color("&8&m                                                  "));
        p.sendMessage(Text.color("  &6&lKRYVANTA STAFF &8» &aсмена началась"));
        p.sendMessage(Text.color("  &7Должность: " + role.color + role.ru + " &8| &7меню: &e/" + role.menuCommand));
        p.sendMessage(Text.color("  &7Все действия записываются. Завершить смену: &e/work"));
        p.sendMessage(Text.color("&8&m                                                  "));
        if (plugin.settings().bool("staff-mode.announce-to-staff", true)) {
            plugin.notifyStaff("&8[&5Staff&8] &a▶ &f" + p.getName() + " &7(" + role.title + ") начал смену", p.getUniqueId());
        }
        checkToggles(p, role);
        return true;
    }

    private void checkToggles(Player p, Role role) {
        int max = plugin.settings().i("staff-mode.toggle-alert.max-toggles", 6);
        long win = plugin.settings().i("staff-mode.toggle-alert.window-minutes", 60) * 60_000L;
        Deque<Long> q = toggles.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
        long now = System.currentTimeMillis();
        q.addLast(now);
        while (!q.isEmpty() && now - q.peekFirst() > win) q.pollFirst();
        if (q.size() >= max) {
            plugin.journal().alert(p.getUniqueId(), p.getName(), "STAFF_TOGGLE", q.size() + " смен за " + win / 60_000 + " мин");
            q.clear();
        }
    }

    /** Завершить смену. Возвращает состояние игрока, если система его меняла. */
    public void exit(Player p, StaffSession.EndReason reason, String by) {
        StaffSession s = active.remove(p.getUniqueId());
        if (s == null) return;
        long now = System.currentTimeMillis();
        closeRow(s, now, reason, false);
        plugin.journal().log(p.getUniqueId(), p.getName(), s.role, s, Journal.Kind.WORK_OFF, "/work", by, true, reason.name());

        // вернуть состояние
        if (p.isOnline()) {
            if (plugin.settings().bool("staff-mode.restore-gamemode", true) && p.getGameMode() != s.gameMode) p.setGameMode(s.gameMode);
            if (plugin.settings().bool("staff-mode.restore-flight", true)) {
                p.setAllowFlight(s.allowFlight);
                if (s.allowFlight) p.setFlying(s.flying);
            }
            if (plugin.settings().bool("staff-mode.unvanish-on-exit", true) && !s.vanished && plugin.essentials().isVanished(p.getUniqueId())) {
                plugin.essentials().setVanished(p, false);
            }
            if (plugin.settings().bool("staff-mode.restore-location", false) && reason == StaffSession.EndReason.MANUAL && s.location != null) {
                p.teleport(s.location);
            }
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu) p.closeInventory();
            applyPrefix(p, false);
            plugin.lpSignal(p);
            if (reason != StaffSession.EndReason.QUIT && reason != StaffSession.EndReason.SHUTDOWN) {
                p.playSound(p.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 0.8f, 1.0f);
                p.showTitle(Title.title(Text.c("&6&lKRYVANTA"), Text.c("&cРабочий режим выключен"),
                        Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1500), Duration.ofMillis(400))));
                p.sendMessage(Text.color("&8[&6KRYVANTA&8] &7Смена завершена" + (by != null ? " &8(" + reason.ru + ": " + by + ")" : "")
                        + "&7. Отработано: &e" + Text.duration(now - s.start) + " &8| &7действий: &f" + s.actions.get()
                        + " &8| &7наказаний: &f" + s.punishments.get() + " &8| &7жалоб: &f" + s.reports.get()));
            }
        }
        if (plugin.settings().bool("staff-mode.announce-to-staff", true) && reason != StaffSession.EndReason.SHUTDOWN) {
            plugin.notifyStaff("&8[&5Staff&8] &c■ &f" + s.name + " &7закончил смену (" + reason.ru + ", " + Text.shortDuration(now - s.start) + ")", s.uuid);
        }
    }

    private void closeRow(StaffSession s, long end, StaffSession.EndReason reason, boolean sync) {
        Database.SqlFn<Void> fn = c -> {
            Database.update(c, "UPDATE staff_sessions SET end_ms=?, last_seen=?, duration_ms=?, end_reason=?, punishments=?, actions=?, reports=?, closed=1 WHERE id=?",
                    end, end, end - s.start, reason.name(), s.punishments.get(), s.actions.get(), s.reports.get(), s.id());
            return null;
        };
        if (sync) db.sync(fn);
        else db.run(fn::apply);
    }

    /** Принудительно завершить чужую смену (SRAdmin/Owner). */
    public boolean forceExit(UUID target, String by, StaffSession.EndReason reason) {
        Player p = Bukkit.getPlayer(target);
        if (p == null || !isWorking(p)) return false;
        exit(p, reason, by);
        return true;
    }

    public void onRoleChanged(Player p, Role before, Role now) {
        StaffSession s = active.get(p.getUniqueId());
        if (s != null && (now == null || now != s.role)) exit(p, StaffSession.EndReason.ROLE_CHANGED, null);
    }

    public void applyPrefix(Player p, boolean on) {
        Role r = plugin.roles().role(p);
        StaffSession s = active.get(p.getUniqueId());
        String prefix = on && s != null ? plugin.settings().workPrefix.get(s.role) : null;
        if (!plugin.settings().bool("integrations.tab", true)) prefix = on ? prefix : null;
        boolean done = plugin.settings().bool("integrations.tab", true) && plugin.tab().setPrefix(p, prefix);
        if (!done && "playerlist".equalsIgnoreCase(plugin.settings().s("integrations.tab-fallback", "playerlist"))) {
            net.kryvanta.kcore.hook.TabBridge.playerListFallback(p, prefix);
        }
        if (r == null && on) {
            // должность пропала — префикс не ставим
        }
    }

    /** Наблюдение (спектатор) из меню: включить или вернуть режим, который был до смены. */
    public void toggleSpectate(Player p) {
        StaffSession s = active.get(p.getUniqueId());
        if (s == null) return;
        if (p.getGameMode() == GameMode.SPECTATOR) {
            p.setGameMode(s.gameMode == GameMode.SPECTATOR ? GameMode.SURVIVAL : s.gameMode);
            p.sendMessage(Text.color("&8[&6KRYVANTA&8] &7Наблюдение выключено."));
        } else {
            p.setGameMode(GameMode.SPECTATOR);
            p.sendMessage(Text.color("&8[&6KRYVANTA&8] &7Наблюдение включено. Вернуться: та же кнопка или конец смены."));
            plugin.journal().log(p.getUniqueId(), p.getName(), s.role, s, Journal.Kind.COMMAND, "[меню] наблюдение (спектатор)", null, true, null);
            s.actions.incrementAndGet();
        }
    }

    // ---------------------------------------------------------------- жизненный цикл

    /** Смены, оставшиеся открытыми после сбоя: закрываются по последнему «пульсу» — время офлайн не считается. */
    public int closeStale() {
        Integer n = db.sync(c -> Database.update(c, "UPDATE staff_sessions SET end_ms=last_seen, duration_ms=last_seen-start_ms, end_reason='CRASH', closed=1 WHERE closed=0"));
        return n == null ? 0 : n;
    }

    /** Каждые 15 секунд: отметка «ещё работает» и счётчики (защита от потери времени при сбое). */
    public void heartbeat() {
        long now = System.currentTimeMillis();
        for (StaffSession s : active.values()) {
            db.run(c -> Database.update(c, "UPDATE staff_sessions SET last_seen=?, duration_ms=?, punishments=?, actions=?, reports=? WHERE id=? AND closed=0",
                    now, now - s.start, s.punishments.get(), s.actions.get(), s.reports.get(), s.id()));
            Player p = Bukkit.getPlayer(s.uuid);
            if (p != null) applyPrefix(p, true); // после /tab reload префикс вернётся сам
        }
    }

    public void shutdown() {
        long now = System.currentTimeMillis();
        for (StaffSession s : new ArrayList<>(active.values())) {
            active.remove(s.uuid);
            closeRow(s, now, StaffSession.EndReason.SHUTDOWN, true);
            Player p = Bukkit.getPlayer(s.uuid);
            if (p != null) {
                if (plugin.settings().bool("staff-mode.restore-gamemode", true) && p.getGameMode() != s.gameMode) p.setGameMode(s.gameMode);
                applyPrefix(p, false);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        if (isWorking(e.getPlayer())) exit(e.getPlayer(), StaffSession.EndReason.QUIT, null);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || !isWorking(victim)) return;
        if (!plugin.settings().bool("staff-mode.protect-from-players", true)) return;
        boolean byPlayer = e.getDamager() instanceof Player
                || (e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player);
        if (byPlayer) e.setCancelled(true);
    }
}
