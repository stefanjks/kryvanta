package net.kryvanta.survival.prof;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Eco;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Профессии. Опыт идёт только активной профессии, награды — KRY за уровни (честно, без
 * боевых бонусов и без покупки за деньги). Дневной лимит опыта защищает от АФК-ферм.
 */
public final class ProfessionService {
    private final KSPlugin plugin;

    public ProfessionService(KSPlugin plugin) { this.plugin = plugin; }

    public int maxLevel() { return plugin.getConfig().getInt("professions.max-level", 50); }

    public long totalXpFor(int level) {
        if (level <= 1) return 0;
        double base = plugin.getConfig().getDouble("professions.xp-base", 100);
        double exp = plugin.getConfig().getDouble("professions.xp-exponent", 1.6);
        return Math.round(base * Math.pow(level - 1, exp));
    }

    public int level(long xp) {
        int max = maxLevel();
        int l = 1;
        while (l < max && totalXpFor(l + 1) <= xp) l++;
        return l;
    }

    public int level(PlayerState s, Profession p) {
        PlayerState.ProfXp px = s.prof.get(p.name());
        return level(px == null ? 0 : px.xp);
    }

    public long xp(PlayerState s, Profession p) {
        PlayerState.ProfXp px = s.prof.get(p.name());
        return px == null ? 0 : px.xp;
    }

    public Profession active(PlayerState s) { return Profession.parse(s.profession); }

    /** Начислить опыт профессии (только если она активна). */
    public void addXp(Player p, Profession prof, long amount) {
        if (amount <= 0) return;
        PlayerState s = plugin.players().get(p);
        if (!prof.name().equalsIgnoreCase(s.profession)) return;
        PlayerState.ProfXp px = s.profXp(prof.name());
        String day = plugin.periods().day();
        if (!day.equals(px.day)) { px.day = day; px.dayXp = 0; }
        long cap = plugin.getConfig().getLong("professions.daily-xp-cap", 4000);
        if (px.dayXp >= cap) {
            if (px.dayXp == cap) {
                px.dayXp++;
                p.sendActionBar(Fmt.mm(Fmt.GRAY + "Дневной лимит опыта профессии исчерпан. Завтра — снова!"));
            }
            return;
        }
        amount = Math.min(amount, cap - px.dayXp);
        int before = level(px.xp);
        if (before >= maxLevel()) return;
        px.xp += amount;
        px.dayXp += amount;
        px.dirty = true;
        int after = level(px.xp);
        long into = px.xp - totalXpFor(after), need = totalXpFor(after + 1) - totalXpFor(after);
        p.sendActionBar(Fmt.mm(Fmt.GOLD + "+" + amount + " " + Fmt.LIGHT + prof.label + Fmt.GRAY + " • ур. " + after + " " + (after >= maxLevel() ? Fmt.GOLD + "МАКС" : Fmt.bar(into, need, 10))));
        for (int lvl = before + 1; lvl <= after; lvl++) levelUp(p, s, prof, lvl);
    }

    private void levelUp(Player p, PlayerState s, Profession prof, int lvl) {
        long reward = lvl * plugin.getConfig().getLong("professions.reward-per-level", 40);
        String ref = "prof:" + p.getUniqueId() + ":" + prof.name() + ":" + lvl;
        plugin.eco().reward(p, reward, "PROFESSION", ref, prof.name() + " " + lvl, null, r -> {
            if (r == Eco.Result.OK) {
                p.sendMessage(Fmt.msg(Fmt.GOLD + "✦ " + prof.label + ": уровень " + lvl + "! " + Fmt.GRAY + "Награда: " + Fmt.GOLD + Fmt.kry(reward)));
                KS.success(p);
                if (lvl % 10 == 0 || lvl == maxLevel()) {
                    Bukkit.broadcast(Fmt.msg(Fmt.LIGHT + Fmt.esc(p.getName()) + Fmt.GRAY + " достиг " + Fmt.GOLD + lvl + " уровня" + Fmt.GRAY + " профессии " + Fmt.LIGHT + prof.label + "!"));
                }
            }
            plugin.achievements().check(p);
        });
    }

    public long cooldownLeft(PlayerState s) {
        long cd = plugin.getConfig().getLong("professions.change-cooldown-hours", 72) * 3_600_000L;
        if (s.profession == null || s.profChanged <= 0) return 0;
        return Math.max(0, s.profChanged + cd - System.currentTimeMillis());
    }

    public boolean choose(Player p, Profession prof) {
        PlayerState s = plugin.players().get(p);
        if (prof.name().equalsIgnoreCase(s.profession)) {
            p.sendMessage(Fmt.msg(Fmt.GRAY + "Ты уже " + prof.label.toLowerCase() + "."));
            return false;
        }
        long left = cooldownLeft(s);
        if (left > 0) {
            p.sendMessage(Fmt.msg(Fmt.RED + "Сменить профессию можно через " + Fmt.duration(left) + "."));
            KS.deny(p);
            return false;
        }
        s.profession = prof.name();
        s.profChanged = System.currentTimeMillis();
        s.dirty = true;
        p.sendMessage(Fmt.msg(Fmt.GOLD + "Твоя профессия: " + Fmt.LIGHT + prof.label + Fmt.GRAY + ". Прогресс прошлых профессий сохраняется."));
        KS.success(p);
        return true;
    }
}
