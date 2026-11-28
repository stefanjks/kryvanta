package net.kryvanta.survival.profile;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Db;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.quest.QuestType;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;

import java.net.InetSocketAddress;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Objects;

/**
 * Репутация (/rep <ник>). Если «спасибо» говорит новичок — помогшему игроку засчитывается
 * задание «Помочь новичку». Защита: лимит в сутки, один раз в сутки одному игроку, не с одного IP.
 */
public final class RepService {
    private final KSPlugin plugin;

    public RepService(KSPlugin plugin) { this.plugin = plugin; }

    public static long playMinutes(Player p) {
        try { return p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 1200L; } catch (Throwable t) { return 0; }
    }

    public boolean isNewbie(Player p) {
        return playMinutes(p) < plugin.getConfig().getLong("rep.newbie-hours", 5) * 60L;
    }

    public void give(Player giver, Player target) {
        if (giver.equals(target)) { giver.sendMessage(Fmt.msg(Fmt.RED + "Нельзя дать уважение самому себе.")); return; }
        long minMin = plugin.getConfig().getLong("rep.min-playtime-minutes", 30);
        if (playMinutes(giver) < minMin) {
            giver.sendMessage(Fmt.msg(Fmt.RED + "Давать уважение можно после " + minMin + " минут игры на сервере."));
            return;
        }
        if (sameIp(giver, target)) {
            giver.sendMessage(Fmt.msg(Fmt.RED + "Нельзя дать уважение игроку с того же подключения."));
            return;
        }
        final int limit = plugin.getConfig().getInt("rep.daily-limit", 3);
        final String day = plugin.periods().day();
        final String g = giver.getUniqueId().toString(), t = target.getUniqueId().toString();
        final boolean newbieHelp = isNewbie(giver) && !isNewbie(target)
                && giver.getWorld().equals(target.getWorld()) && giver.getLocation().distanceSquared(target.getLocation()) <= 64 * 64;
        plugin.db().tx(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM rep_log WHERE giver=? AND day=?")) {
                ps.setString(1, g);
                ps.setString(2, day);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next() && rs.getInt(1) >= limit) return -1; }
            }
            int n = Db.update(c, "INSERT INTO rep_log(giver,target,day,at) VALUES(?,?,?,?) ON CONFLICT DO NOTHING", g, t, day, System.currentTimeMillis());
            if (n == 1) Db.update(c, "UPDATE players SET rep=rep+1" + (newbieHelp ? ", newbie_helps=newbie_helps+1" : "") + " WHERE uuid=?", t);
            return n;
        }).thenAccept(n -> KS.main(() -> {
            if (n < 0) { giver.sendMessage(Fmt.msg(Fmt.RED + "Сегодня ты уже дал уважение " + limit + " раз(а).")); return; }
            if (n == 0) { giver.sendMessage(Fmt.msg(Fmt.GRAY + "Сегодня ты уже давал уважение этому игроку.")); return; }
            if (target.isOnline()) {
                PlayerState ts = plugin.players().get(target);
                ts.rep++;
                if (newbieHelp) {
                    ts.newbieHelps++;
                    plugin.quests().progress(target, QuestType.HELP_NEWBIE, null, 1);
                }
                // Поля уже увеличены в БД — не помечаем dirty ради них, но следующий save запишет то же значение.
                target.sendMessage(Fmt.msg(Fmt.GOLD + "+1 уважение " + Fmt.GRAY + "от " + Fmt.LIGHT + Fmt.esc(giver.getName())
                        + (newbieHelp ? Fmt.GREEN + " — спасибо за помощь новичку!" : "")));
                KS.coin(target);
                plugin.achievements().check(target);
            }
            giver.sendMessage(Fmt.msg(Fmt.GRAY + "Ты выразил уважение игроку " + Fmt.LIGHT + Fmt.esc(target.getName()) + Fmt.GRAY + "."));
        }));
    }

    private static boolean sameIp(Player a, Player b) {
        InetSocketAddress x = a.getAddress(), y = b.getAddress();
        if (x == null || y == null || x.getAddress() == null || y.getAddress() == null) return false;
        if (x.getAddress().isLoopbackAddress()) return false;
        return Objects.equals(x.getAddress(), y.getAddress());
    }
}
