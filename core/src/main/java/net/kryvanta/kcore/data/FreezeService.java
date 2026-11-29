package net.kryvanta.kcore.data;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.db.Database;
import net.kryvanta.kcore.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Заморозка игрока для проверки (/freeze, /unfreeze). Таблица freezes — та же, что у KryvantaCore 1.2.0.
 * Замороженный не двигается, не ломает и не ставит блоки, не бьёт и не получает урон, пишет только разрешённые команды.
 * Заморозка переживает перезаход и рестарт.
 */
public final class FreezeService implements Listener {
    public record Frozen(long id, UUID uuid, String name, String by, long since, long until, String reason) {}

    private final KryvantaCore plugin;
    private final Database db;
    private final Map<UUID, Frozen> frozen = new ConcurrentHashMap<>();

    public FreezeService(KryvantaCore plugin, Database db) {
        this.plugin = plugin;
        this.db = db;
    }

    public void load() {
        db.sync(c -> {
            for (Database.Row r : Database.query(c, "SELECT * FROM freezes WHERE ended IS NULL")) {
                try {
                    UUID u = UUID.fromString(r.str("uuid"));
                    frozen.put(u, new Frozen(r.lng("id"), u, r.str("name"), r.str("frozen_by"), r.lng("since"), r.lng("until_ms"), r.str("reason")));
                } catch (IllegalArgumentException ignored) {
                }
            }
            return null;
        });
    }

    public boolean isFrozen(UUID uuid) {
        return frozen.containsKey(uuid);
    }

    public Frozen get(UUID uuid) {
        return frozen.get(uuid);
    }

    public Map<UUID, Frozen> all() {
        return frozen;
    }

    public void freeze(Player target, String by, long durationMs, String reason) {
        long now = System.currentTimeMillis();
        long until = durationMs > 0 ? now + durationMs : 0;
        Frozen f = new Frozen(-1, target.getUniqueId(), target.getName(), by, now, until, reason);
        frozen.put(target.getUniqueId(), f);
        db.run(c -> {
            long id = Database.insert(c, "INSERT INTO freezes(uuid, name, frozen_by, since, quit_count, until_ms, reason) VALUES(?,?,?,?,0,?,?)",
                    target.getUniqueId().toString(), target.getName(), by, now, until > 0 ? until : null, reason);
            frozen.computeIfPresent(target.getUniqueId(), (k, old) -> new Frozen(id, old.uuid(), old.name(), old.by(), old.since(), old.until(), old.reason()));
        });
        target.setFallDistance(0);
        show(target);
        target.sendMessage(Text.color("&8&m                                                  "));
        target.sendMessage(Text.color("  " + plugin.settings().s("freeze.message", "&b&lВЫ ЗАМОРОЖЕНЫ")));
        if (reason != null && !reason.isBlank()) target.sendMessage(Text.color("  &7Причина: &f" + reason));
        if (until > 0) target.sendMessage(Text.color("  &7Время проверки: &f" + Text.duration(durationMs)));
        target.sendMessage(Text.color("  &7Можно писать: &f/" + String.join(", /", plugin.settings().list("freeze.allowed-commands"))));
        target.sendMessage(Text.color("&8&m                                                  "));
    }

    public boolean unfreeze(UUID uuid, String by) {
        Frozen f = frozen.remove(uuid);
        if (f == null) return false;
        long now = System.currentTimeMillis();
        db.run(c -> Database.update(c, "UPDATE freezes SET ended=?, ended_by=? WHERE uuid=? AND ended IS NULL", now, by, uuid.toString()));
        Player p = Bukkit.getPlayer(uuid);
        if (p != null) {
            p.clearTitle();
            p.sendMessage(Text.color("&8[&6KRYVANTA&8] &aВы разморожены. Спасибо за терпение!"));
        }
        return true;
    }

    private void show(Player p) {
        p.showTitle(Title.title(Text.c("&b&l❄ ЗАМОРОЖЕН"), Text.c("&7Не выходите с сервера"),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(2600), Duration.ofMillis(300))));
    }

    /** Каждые 2 секунды: напоминание и окончание таймера. */
    public void tick() {
        long now = System.currentTimeMillis();
        for (Frozen f : List.copyOf(frozen.values())) {
            Player p = Bukkit.getPlayer(f.uuid());
            if (f.until() > 0 && now >= f.until()) {
                unfreeze(f.uuid(), "таймер");
                plugin.notifyStaff("&8[&5Staff&8] &b❄ &7Время проверки &f" + f.name() + " &7вышло — игрок разморожен.", null);
                continue;
            }
            if (p != null) {
                show(p);
                if (f.until() > 0) p.sendActionBar(Text.c("&bОсталось: &f" + Text.duration(f.until() - now)));
            }
        }
    }

    // ---------------------------------------------------------------- ограничения

    private boolean frozen(Player p) {
        return frozen.containsKey(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!frozen(e.getPlayer())) return;
        Location from = e.getFrom(), to = e.getTo();
        if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
            Location back = from.clone();
            back.setYaw(to.getYaw());
            back.setPitch(to.getPitch());
            e.setTo(back);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (frozen(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (frozen(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        if (frozen(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (frozen(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && frozen(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent e) {
        Player attacker = e.getDamager() instanceof Player p ? p
                : e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player sp ? sp : null;
        if (attacker != null && frozen(attacker)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (!frozen(e.getPlayer())) return;
        String label = e.getMessage().substring(1).split("\\s+")[0].toLowerCase(Locale.ROOT);
        int i = label.indexOf(':');
        if (i >= 0) label = label.substring(i + 1);
        if (!plugin.settings().list("freeze.allowed-commands").contains(label)) {
            e.setCancelled(true);
            e.getPlayer().sendMessage(Text.color("&bВы заморожены: эта команда недоступна."));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Frozen f = frozen.get(e.getPlayer().getUniqueId());
        if (f == null) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            show(e.getPlayer());
            e.getPlayer().sendMessage(Text.color(plugin.settings().s("freeze.message", "&b&lВЫ ЗАМОРОЖЕНЫ")));
        }, 20L);
        plugin.notifyStaff("&8[&5Staff&8] &b❄ &f" + f.name() + " &7(заморожен) зашёл на сервер.", null);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Frozen f = frozen.get(e.getPlayer().getUniqueId());
        if (f == null) return;
        db.run(c -> Database.update(c, "UPDATE freezes SET quit_count = quit_count + 1 WHERE uuid=? AND ended IS NULL", f.uuid().toString()));
        plugin.notifyStaff("&8[&5Staff&8] &c⚠ &f" + f.name() + " &cвышел во время заморозки!", null);
        String cmd = plugin.settings().s("freeze.on-quit-command", "");
        if (cmd != null && !cmd.isBlank()) {
            Bukkit.getScheduler().runTask(plugin, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("{player}", f.name())));
        }
    }
}
