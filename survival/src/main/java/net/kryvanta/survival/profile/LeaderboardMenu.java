package net.kryvanta.survival.profile;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.gui.Menu;
import net.kryvanta.survival.gui.Ui;
import net.kryvanta.survival.prof.ProfessionService;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

public final class LeaderboardMenu extends Menu {
    private static final int[] SLOTS = {13, 21, 22, 23, 29, 30, 31, 32, 33, 40};
    private final KSPlugin plugin;
    private LeaderboardService.Board board;

    public LeaderboardMenu(KSPlugin plugin, Player viewer) {
        super(viewer, 6, Fmt.GOLD + "<b>✦ Топ игроков KRYVANTA ✦</b>");
        this.plugin = plugin;
        this.board = LeaderboardService.Board.KRY;
    }

    @Override
    protected void render() {
        frame();
        LeaderboardService ls = plugin.leaders();
        List<LeaderboardService.Entry> list = ls.get(board);
        set(4, Ui.item(board.icon, Fmt.GOLD + "<b>" + board.label + "</b>",
                Fmt.GRAY + "Обновляется каждые 10 минут",
                Fmt.GRAY + "Обновлено: " + Fmt.LIGHT + Fmt.dateTime(ls.updatedAt(), plugin.periods().zone())));
        String[] medals = {Fmt.GOLD + "🥇 1", "<#D9D9D9>🥈 2", "<#CD7F32>🥉 3"};
        ProfessionService ps = plugin.professions();
        for (int i = 0; i < SLOTS.length; i++) {
            if (i >= list.size()) {
                set(SLOTS[i], Ui.item(Material.GRAY_STAINED_GLASS_PANE, Fmt.DARK + "#" + (i + 1) + " — свободно"));
                continue;
            }
            LeaderboardService.Entry e = list.get(i);
            String place = i < 3 ? medals[i] : Fmt.LIGHT + "#" + (i + 1);
            String value = switch (board) {
                case KRY -> Fmt.kry(e.value());
                case ACTIVE -> Fmt.minutes(e.value());
                case PROFESSION -> "ур. " + ps.level(e.value()) + " (" + Fmt.num(e.value()) + " опыта)";
                default -> Fmt.num(e.value()) + " " + board.unit;
            };
            ItemStack it = e.uuid() == null
                    ? Ui.item(Material.BELL, place + " " + Fmt.GOLD + Fmt.esc(e.name()), Ui.kv("Результат", value))
                    : Ui.head(Bukkit.getOfflinePlayer(e.uuid()), place + " " + Fmt.GOLD + Fmt.esc(e.name() == null ? "?" : e.name()), List.of(Ui.kv("Результат", value)));
            set(SLOTS[i], it, e.uuid() == null ? null : ev -> plugin.menus().profile(viewer, e.uuid(), e.name()));
        }
        LeaderboardService.Board[] all = LeaderboardService.Board.values();
        for (int i = 0; i < all.length; i++) {
            LeaderboardService.Board b = all[i];
            ItemStack it = Ui.item(b.icon, (b == board ? Fmt.GOLD + "<b>" : Fmt.LIGHT) + b.label, b == board ? Fmt.GOLD + "● Открыто" : Ui.click("Показать"));
            if (b == board) Ui.glow(it);
            set(45 + i + (i >= 4 ? 1 : 0), it, ev -> { KS.click(viewer); board = b; refresh(); });
        }
        set(49, Ui.item(Material.ARROW, Fmt.GOLD + "← Главное меню"), ev -> plugin.menus().main(viewer));
    }
}
