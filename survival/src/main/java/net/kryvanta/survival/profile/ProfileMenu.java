package net.kryvanta.survival.profile;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.gui.Menu;
import net.kryvanta.survival.gui.Ui;
import net.kryvanta.survival.prof.Profession;
import net.kryvanta.survival.quest.QuestService;
import net.kryvanta.survival.settle.Settlement;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** /profile — карточка игрока. */
public final class ProfileMenu extends Menu {
    private final KSPlugin plugin;
    private final OfflinePlayer target;
    private final PlayerState ts;

    public ProfileMenu(KSPlugin plugin, Player viewer, OfflinePlayer target, PlayerState ts) {
        super(viewer, 6, Fmt.GOLD + "<b>✦ Профиль: " + Fmt.esc(ts.name == null ? "?" : ts.name) + " ✦</b>");
        this.plugin = plugin;
        this.target = target;
        this.ts = ts;
    }

    private long stat(Statistic s) {
        try {
            Player online = target.getPlayer();
            return online != null ? online.getStatistic(s) : target.getStatistic(s);
        } catch (Throwable t) {
            return -1;
        }
    }

    private static String statStr(long v) { return v < 0 ? "—" : Fmt.num(v); }

    @Override
    protected void render() {
        frame();
        boolean self = target.getUniqueId().equals(viewer.getUniqueId());
        String prefix = plugin.chatPrefix(target);
        String title = plugin.achievements().titleOf(ts);
        long play = stat(Statistic.PLAY_ONE_MINUTE);
        long first = target.getFirstPlayed() > 0 ? target.getFirstPlayed() : ts.firstSeen;
        Settlement st = plugin.settlements().of(target.getUniqueId());
        Profession prof = Profession.parse(ts.profession);

        List<String> head = new ArrayList<>();
        head.add(Ui.kv("Префикс", prefix.isEmpty() ? "—" : prefix));
        head.add(Ui.kv("Титул", title.isEmpty() ? "—" : title));
        head.add(Ui.kv("Поселение", st == null ? "—" : Fmt.esc(st.name)));
        head.add(Ui.kv("Статус", target.isOnline() ? Fmt.GREEN + "в игре" : Fmt.GRAY + "не в сети"));
        set(4, Ui.head(target, Fmt.GOLD + "<b>" + Fmt.esc(ts.name == null ? "?" : ts.name) + "</b>", head));

        set(19, Ui.item(Material.CLOCK, Fmt.GOLD + "Время",
                Ui.kv("Первый вход", Fmt.date(first, plugin.periods().zone())),
                Ui.kv("Время на сервере", play < 0 ? Fmt.minutes(ts.activeMinutes) : Fmt.minutes(play / 1200L)),
                Ui.kv("Активная игра", Fmt.minutes(ts.activeMinutes))));
        set(20, Ui.item(Material.IRON_SWORD, Fmt.GOLD + "Бои",
                Ui.kv("Убийства игроков", statStr(stat(Statistic.PLAYER_KILLS))),
                Ui.kv("Убийства мобов", statStr(stat(Statistic.MOB_KILLS))),
                Ui.kv("Смерти", statStr(stat(Statistic.DEATHS))),
                Ui.kv("Мировые боссы", Fmt.num(ts.bossKills))));
        set(21, Ui.item(Material.GOLD_INGOT, Fmt.GOLD + "Баланс",
                Ui.kv("KRY", Fmt.GOLD + Fmt.kry(plugin.eco().balance(target)))));
        set(22, Ui.item(Material.NETHER_STAR, Fmt.GOLD + "Достижения",
                Ui.kv("Получено", ts.achievements.size() + " / " + plugin.achievements().all().size()), "", self ? Ui.click("Открыть") : ""),
                self ? e -> plugin.menus().achievements(viewer) : null);
        set(23, Ui.item(Material.EMERALD, Fmt.GOLD + "Репутация",
                Ui.kv("Уважение", Fmt.num(ts.rep)),
                Ui.kv("Помощь новичкам", Fmt.num(ts.newbieHelps))));
        int lvl = prof == null ? 0 : plugin.professions().level(ts, prof);
        set(24, Ui.item(prof == null ? Material.WOODEN_PICKAXE : prof.icon, Fmt.GOLD + "Профессия",
                Ui.kv("Профессия", prof == null ? "не выбрана" : prof.label),
                Ui.kv("Уровень", prof == null ? "—" : String.valueOf(lvl)), "", self ? Ui.click("Открыть") : ""),
                self ? e -> plugin.menus().professions(viewer) : null);
        set(25, Ui.item(Material.WRITABLE_BOOK, Fmt.GOLD + "Задания",
                Ui.kv("Выполнено заданий", Fmt.num(ts.questsDone)),
                Ui.kv("Ежедневных", Fmt.num(ts.dailyDone)),
                Ui.kv("Уровень заданий", String.valueOf(QuestService.level(ts.questXp)))));
        set(30, Ui.item(Material.POPPY, Fmt.GOLD + "Голосования за KRYVANTA",
                Ui.kv("Голосов", Fmt.num(ts.votes)), "", self ? Ui.click("Проголосовать сегодня") : ""),
                self ? e -> plugin.menus().vote(viewer) : null);
        set(31, Ui.item(Material.IRON_BARS, Fmt.GOLD + "Приключения",
                Ui.kv("Подземелий пройдено", Fmt.num(ts.dungeonsDone)),
                Ui.kv("Событий посещено", Fmt.num(ts.eventsJoined)),
                Ui.kv("Метеоритов разбито", Fmt.num(ts.meteors)),
                Ui.kv("Контрактов выполнено", Fmt.num(ts.contractsDone))));
        if (!self && target.isOnline()) {
            set(32, Ui.item(Material.LIME_DYE, Fmt.GREEN + "+1 Уважение",
                    Fmt.GRAY + "Скажи спасибо игроку за помощь.", Fmt.GRAY + "До " + plugin.getConfig().getInt("rep.daily-limit", 3) + " раз в день.",
                    "", Ui.click("Выразить уважение")), e -> {
                Player tp = Bukkit.getPlayer(target.getUniqueId());
                if (tp != null) plugin.rep().give(viewer, tp);
                viewer.closeInventory();
            });
        } else if (self) {
            set(32, Ui.item(Material.GOLDEN_HELMET, Fmt.GOLD + "Топ игроков", Ui.click("Открыть")), e -> plugin.menus().leaders(viewer));
        }
        back(45, () -> plugin.menus().main(viewer));
        close(53);
    }
}
