package net.kryvanta.survival.ach;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Db;
import net.kryvanta.survival.core.Eco;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.prof.Profession;
import net.kryvanta.survival.quest.QuestService;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Достижения: условия, награды (KRY, титулы, косметические трофеи), объявления. */
public final class AchievementService {
    private final KSPlugin plugin;
    private final Map<String, AchievementDef> defs = new LinkedHashMap<>();
    private final Set<String> unlocking = new HashSet<>();

    public AchievementService(KSPlugin plugin) { this.plugin = plugin; }

    public void load(YamlConfiguration cfg) {
        defs.clear();
        ConfigurationSection sec = cfg.getConfigurationSection("achievements");
        if (sec == null) return;
        for (String id : sec.getKeys(false)) {
            ConfigurationSection a = sec.getConfigurationSection(id);
            if (a == null) continue;
            try {
                Material icon = Material.matchMaterial(a.getString("icon", "GOLD_INGOT"));
                defs.put(id, new AchievementDef(id, a.getString("name", id), a.getString("description", ""),
                        icon == null ? Material.GOLD_INGOT : icon, AchType.valueOf(a.getString("type", "QUESTS").toUpperCase(Locale.ROOT)),
                        a.getLong("value", 1), a.getLong("reward", 0), a.getString("title", null), a.getBoolean("cosmetic", false), a.getBoolean("announce", false)));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("[Достижения] Пропущено " + id + ": " + e.getMessage());
            }
        }
        plugin.getLogger().info("[Достижения] Загружено: " + defs.size());
    }

    public Collection<AchievementDef> all() { return defs.values(); }

    public AchievementDef get(String id) { return defs.get(id); }

    public long value(Player p, PlayerState s, AchType t) {
        return switch (t) {
            case BALANCE -> plugin.eco().balance(p);
            case SETTLEMENT -> plugin.settlements().of(p.getUniqueId()) != null ? 1 : 0;
            case DUNGEON -> s.dungeonsDone;
            case PLAYTIME_HOURS -> {
                try { yield p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L / 3600L; } catch (Throwable e) { yield s.activeMinutes / 60; }
            }
            case BOSS -> s.bossKills;
            case VOTES -> s.votes;
            case DAILY -> s.dailyDone;
            case QUESTS -> s.questsDone;
            case QUEST_LEVEL -> QuestService.level(s.questXp);
            case PROF_LEVEL -> {
                int max = 0;
                for (Profession pr : Profession.values()) max = Math.max(max, plugin.professions().level(s, pr));
                yield max;
            }
            case CONTRACTS -> s.contractsDone;
            case EVENTS -> s.eventsJoined;
            case REP -> s.rep;
            case METEOR -> s.meteors;
            case NEWBIE_HELP -> s.newbieHelps;
        };
    }

    public void check(Player p) {
        if (p == null || !p.isOnline()) return;
        PlayerState s = plugin.players().get(p);
        for (AchievementDef d : defs.values()) {
            if (s.achievements.contains(d.id())) continue;
            if (value(p, s, d.type()) >= d.value()) unlock(p, s, d);
        }
    }

    private void unlock(Player p, PlayerState s, AchievementDef d) {
        String key = p.getUniqueId() + ":" + d.id();
        if (!unlocking.add(key)) return;
        final String uuid = p.getUniqueId().toString();
        final long now = System.currentTimeMillis();
        plugin.eco().reward(p, d.reward(), "ACHIEVEMENT", "ach:" + uuid + ":" + d.id(), d.id(),
                c -> Db.update(c, "INSERT INTO achievements(uuid,ach,at) VALUES(?,?,?) ON CONFLICT DO NOTHING", uuid, d.id(), now) == 1,
                r -> {
                    unlocking.remove(key);
                    s.achievements.add(d.id());
                    if (r != Eco.Result.OK) return;
                    p.showTitle(Title.title(Fmt.mm(Fmt.GOLD + "✦ Достижение! ✦"), Fmt.mm(Fmt.LIGHT + d.name()),
                            Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofMillis(600))));
                    KS.sound(p, "minecraft:ui.toast.challenge_complete", 0.8f, 1f);
                    StringBuilder sb = new StringBuilder(Fmt.GOLD + "✦ Достижение получено: " + Fmt.LIGHT + d.name());
                    if (d.reward() > 0) sb.append(Fmt.GRAY).append(" • ").append(Fmt.GOLD).append("+").append(Fmt.kry(d.reward()));
                    if (d.title() != null) sb.append(Fmt.GRAY).append(" • титул ").append(d.title());
                    p.sendMessage(Fmt.msg(sb.toString()));
                    if (d.title() != null && s.title == null) {
                        s.title = d.id();
                        s.dirty = true;
                        p.sendMessage(Fmt.msg(Fmt.GRAY + "Титул надет. Сменить: " + Fmt.GOLD + "<click:run_command:'/achievements'>[/achievements]</click>"));
                    }
                    if (d.cosmetic()) giveTrophy(p, d);
                    if (d.announce()) {
                        Bukkit.broadcast(Fmt.msg(Fmt.LIGHT + Fmt.esc(p.getName()) + Fmt.GRAY + " получил достижение " + Fmt.GOLD + "«" + d.name() + "»" + Fmt.GRAY + "!"));
                        plugin.discord().announce("🏆 Новое достижение", p.getName() + " получил достижение «" + Fmt.MM.stripTags(d.name()) + "»", 0xF5C542);
                    }
                });
    }

    /** Косметический трофей: голова игрока с подписью. Ничего не даёт, кроме красоты. */
    public void giveTrophy(Player p, AchievementDef d) {
        ItemStack it = new ItemStack(Material.PLAYER_HEAD);
        if (it.getItemMeta() instanceof SkullMeta sm) {
            sm.setOwningPlayer(p);
            sm.displayName(Fmt.item(Fmt.GOLD + "✦ Трофей: " + Fmt.LIGHT + d.name() + Fmt.GOLD + " ✦"));
            sm.lore(Fmt.lore(List.of(Fmt.GRAY + d.description(), Fmt.GRAY + "Владелец: " + Fmt.LIGHT + Fmt.esc(p.getName()),
                    Fmt.DARK + "Косметический предмет KRYVANTA")));
            sm.setEnchantmentGlintOverride(true);
            sm.getPersistentDataContainer().set(KS.key("trophy"), PersistentDataType.STRING, d.id());
            it.setItemMeta(sm);
        }
        for (ItemStack left : p.getInventory().addItem(it).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
    }

    public String titleOf(PlayerState s) {
        if (s == null || s.title == null) return "";
        AchievementDef d = defs.get(s.title);
        return d == null || d.title() == null ? "" : d.title();
    }

    public List<AchievementDef> unlockedTitles(PlayerState s) {
        List<AchievementDef> out = new ArrayList<>();
        for (AchievementDef d : defs.values()) if (d.title() != null && s.achievements.contains(d.id())) out.add(d);
        return out;
    }

    public void checkAllOnline() {
        for (Player p : Bukkit.getOnlinePlayers()) check(p);
    }

    public int count(UUID id) {
        PlayerState s = plugin.players().cached(id);
        return s == null ? 0 : s.achievements.size();
    }
}
