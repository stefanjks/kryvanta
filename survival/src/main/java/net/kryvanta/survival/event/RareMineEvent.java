package net.kryvanta.survival.event;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** Редкая шахта: на время события открывается шахта, богатая рудами (в мире событий). */
public final class RareMineEvent extends GameEvent {
    private final Random rnd = new Random();
    private boolean ready;
    private long duration;

    public RareMineEvent(KSPlugin plugin, EventManager mgr) { super(plugin, mgr, EventType.RARE_MINE); }

    @Override
    public boolean canStart(StringBuilder reason) {
        if (mgr.eventsWorld() == null) { reason.append("нет мира событий"); return false; }
        return true;
    }

    private Location spawn() {
        int[] c = Arenas.mine(plugin);
        Location l = new Location(mgr.eventsWorld(), c[0] + 0.5, c[1] + 1, c[2] - 12.5);
        l.setYaw(0);
        return l;
    }

    @Override
    public boolean start() {
        duration = cfg().getLong("duration-minutes", 10) * 60_000L;
        endsAt = System.currentTimeMillis() + duration + 30_000L;
        bar = BossBar.bossBar(Fmt.mm(Fmt.AQUA + "💎 Редкая шахта открывается…"), 1f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
        Arenas.fillMine(plugin, mgr.eventsWorld(), () -> {
            ready = true;
            endsAt = System.currentTimeMillis() + duration;
            broadcast(Fmt.AQUA + "💎 Открылась редкая шахта! " + Fmt.GRAY + "У тебя " + (duration / 60_000) + " минут, чтобы добыть побольше руды. "
                    + Fmt.GREEN + "<click:run_command:'/events join'><hover:show_text:'Телепорт в шахту'>[Отправиться в шахту]</hover></click>");
        });
        return true;
    }

    @Override
    public boolean joinable() { return running && ready; }

    @Override
    public void join(Player p) {
        joined.add(p.getUniqueId());
        names.put(p.getUniqueId(), p.getName());
        plugin.returns().teleport(p, spawn().add(rnd.nextInt(9) - 4, 0, 0));
        showBar(p);
        p.sendMessage(Fmt.msg(Fmt.AQUA + "Добро пожаловать в редкую шахту! " + Fmt.GRAY + "Копай, пока шахта открыта. Выйти: " + Fmt.LIGHT + "/events leave"));
    }

    @Override
    public void leave(Player p) { p.hideBossBar(bar); }

    @Override
    public boolean allowBreak(BlockBreakEvent e) {
        if (!ready || !joined.contains(e.getPlayer().getUniqueId())) return false;
        if (!Arenas.inMine(plugin, e.getBlock().getLocation())) return false;
        Material m = e.getBlock().getType();
        if (m.name().endsWith("_ORE") || m == Material.ANCIENT_DEBRIS) score(e.getPlayer(), 1);
        return true;
    }

    @Override
    public void tick() {
        if (!ready) return;
        float prog = Math.max(0f, Math.min(1f, (float) timeLeft() / Math.max(1, duration)));
        bar.progress(prog);
        bar.name(Fmt.mm(Fmt.AQUA + "💎 Редкая шахта " + Fmt.GRAY + "• закроется через " + Fmt.LIGHT + Fmt.duration(timeLeft() + 59_000)));
        for (Player p : onlineJoined()) showBar(p);
        if (timeLeft() <= 60_000 && timeLeft() > 59_000) {
            for (Player p : onlineJoined()) p.sendMessage(Fmt.msg(Fmt.RED + "Шахта закроется через минуту!"));
        }
    }

    @Override
    public void finish(boolean success) {
        if (!running) return;
        running = false;
        long min = cfg().getLong("min-ores", 5), base = cfg().getLong("reward-base", 30), per = cfg().getLong("reward-per-ore", 3), cap = cfg().getLong("reward-cap", 250);
        Map<UUID, Long> rewards = new HashMap<>();
        for (Map.Entry<UUID, Long> e : scores.entrySet()) {
            if (e.getValue() >= min) rewards.put(e.getKey(), Math.min(cap, base + per * e.getValue()));
        }
        broadcast(Fmt.AQUA + "💎 Редкая шахта закрылась. " + Fmt.GRAY + "Шахтёров: " + Fmt.LIGHT + scores.size() + Fmt.GRAY + ", награды выданы.");
        mgr.complete(this, !scores.isEmpty(), rewards, Map.of());
    }

    @Override
    public String status() { return ready ? "открыта, закроется через " + Fmt.duration(timeLeft()) : "готовится…"; }
}
