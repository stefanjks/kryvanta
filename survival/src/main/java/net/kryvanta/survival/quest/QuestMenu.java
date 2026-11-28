package net.kryvanta.survival.quest;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.gui.Menu;
import net.kryvanta.survival.gui.Ui;
import net.kryvanta.survival.settle.Settlement;
import net.kryvanta.survival.vote.VoteMenu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

public final class QuestMenu extends Menu {
    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};
    private final KSPlugin plugin;
    private Category tab;

    public QuestMenu(KSPlugin plugin, Player viewer, Category tab) {
        super(viewer, 6, Fmt.GOLD + "<b>✦ Задания KRYVANTA ✦</b>");
        this.plugin = plugin;
        this.tab = tab;
    }

    @Override
    protected void render() {
        frame();
        QuestService qs = plugin.quests();
        PlayerState s = plugin.players().get(viewer);
        long lvl = QuestService.level(s.questXp);
        long cur = s.questXp - QuestService.xpForLevel(lvl), need = QuestService.xpForLevel(lvl + 1) - QuestService.xpForLevel(lvl);
        set(4, Ui.glow(Ui.item(Material.BOOK, Fmt.GOLD + "<b>Уровень заданий: " + lvl + "</b>",
                Ui.LINE,
                Ui.kv("Опыт", Fmt.num(cur) + " / " + Fmt.num(need)),
                Fmt.bar(cur, need, 14),
                Ui.kv("Выполнено заданий", Fmt.num(s.questsDone)),
                Ui.kv("Ежедневных выполнено", Fmt.num(s.dailyDone)),
                Ui.LINE,
                Fmt.GRAY + "Ежедневные обновятся через " + Fmt.LIGHT + Fmt.duration(plugin.periods().millisToNextDay()),
                Fmt.GRAY + "Еженедельные обновятся через " + Fmt.LIGHT + Fmt.duration(plugin.periods().millisToNextWeek()))));

        List<QuestDef> list = qs.visible(viewer, tab);
        if (tab == Category.PROFESSION && s.profession == null) {
            set(22, Ui.item(Material.IRON_PICKAXE, Fmt.GOLD + "Сначала выбери профессию",
                    Fmt.GRAY + "Задания профессии появляются", Fmt.GRAY + "после выбора профессии.", "", Ui.click("Открыть профессии")),
                    e -> plugin.menus().professions(viewer));
        } else if (tab == Category.SETTLEMENT && plugin.settlements().of(viewer.getUniqueId()) == null) {
            set(22, Ui.item(Material.BELL, Fmt.GOLD + "Ты не состоишь в поселении",
                    Fmt.GRAY + "Общие задания поселения выполняют", Fmt.GRAY + "все жители вместе. Награда — в казну.", "", Ui.click("Открыть поселения")),
                    e -> plugin.menus().settlements(viewer));
        } else if (list.isEmpty()) {
            set(22, Ui.item(Material.GRAY_DYE, Fmt.GRAY + "Сейчас заданий нет", Fmt.GRAY + "Загляни позже."));
        }
        for (int i = 0; i < list.size() && i < SLOTS.length; i++) {
            QuestDef d = list.get(i);
            set(SLOTS[i], questItem(d), e -> clicked(d));
        }

        Category[] tabs = Category.values();
        for (int i = 0; i < tabs.length; i++) {
            Category c = tabs[i];
            boolean sel = c == tab;
            int ready = 0;
            for (QuestDef d : qs.visible(viewer, c)) if (qs.status(viewer, d) == QuestService.Status.READY) ready++;
            List<String> lore = new ArrayList<>();
            lore.add(Fmt.GRAY + "Заданий: " + Fmt.LIGHT + qs.visible(viewer, c).size());
            if (ready > 0) lore.add(Fmt.GREEN + "Готово к получению: " + ready);
            lore.add(sel ? Fmt.GOLD + "● Открыто" : Ui.click("Открыть"));
            ItemStack it = Ui.item(c.icon, (sel ? Fmt.GOLD + "<b>" : Fmt.LIGHT) + c.label, lore);
            if (sel || ready > 0) Ui.glow(it);
            if (ready > 0) Ui.amount(it, ready);
            set(46 + i, it, e -> { KS.click(viewer); tab = c; refresh(); });
        }
        back(45, () -> plugin.menus().main(viewer));
        close(53);
    }

    private ItemStack questItem(QuestDef d) {
        QuestService qs = plugin.quests();
        QuestService.Status st = qs.status(viewer, d);
        List<String> lore = new ArrayList<>();
        for (String l : d.description()) lore.add(Fmt.GRAY + l);
        lore.add(Ui.LINE);
        long prog = qs.progressOf(viewer, d);
        switch (d.category()) {
            case COMMUNITY -> {
                long total = qs.communityTotal(d);
                lore.add(Fmt.GRAY + "Общий прогресс сервера: " + Fmt.LIGHT + Fmt.num(total) + " / " + Fmt.num(d.amount()));
                lore.add(Fmt.bar(total, d.amount(), 14));
                lore.add(Fmt.GRAY + "Твой вклад: " + Fmt.LIGHT + Fmt.num(prog) + Fmt.GRAY + " (нужно от " + d.minContribution() + ")");
            }
            case SETTLEMENT -> {
                Settlement st2 = plugin.settlements().of(viewer.getUniqueId());
                long total = st2 == null ? 0 : plugin.settlements().questTotal(st2, d);
                boolean done = st2 != null && plugin.settlements().questDone(st2, d);
                lore.add(Fmt.GRAY + "Прогресс поселения: " + Fmt.LIGHT + Fmt.num(total) + " / " + Fmt.num(d.amount()));
                lore.add(Fmt.bar(total, d.amount(), 14));
                lore.add(Fmt.GRAY + "Награда зачисляется в казну поселения");
                if (done) st = QuestService.Status.CLAIMED;
            }
            default -> {
                lore.add(Fmt.GRAY + "Прогресс: " + Fmt.LIGHT + Fmt.num(prog) + " / " + Fmt.num(d.amount()) + " " + d.type().unit);
                lore.add(Fmt.bar(prog, d.amount(), 14));
            }
        }
        lore.add(Fmt.GRAY + "Награда: " + Fmt.GOLD + Fmt.kry(d.reward()) + Fmt.GRAY + " + " + Fmt.AQUA + d.xp() + " опыта заданий");
        lore.add("");
        if (d.type() == QuestType.VOTE) {
            lore.add(st == QuestService.Status.CLAIMED ? Fmt.GREEN + "✔ Сегодня ты уже поддержал сервер" : Ui.click("Открыть голосование"));
        } else {
            lore.add(switch (st) {
                case CLAIMED -> Fmt.GREEN + "✔ Награда получена";
                case READY -> Fmt.GREEN + "▶ Нажми, чтобы забрать награду!";
                case IN_PROGRESS -> Fmt.GRAY + "⌛ Выполняется…";
            });
        }
        String color = switch (st) {
            case CLAIMED -> Fmt.DARK;
            case READY -> Fmt.GREEN;
            case IN_PROGRESS -> Fmt.LIGHT;
        };
        ItemStack it = Ui.item(st == QuestService.Status.CLAIMED ? Material.LIME_STAINED_GLASS_PANE : d.icon(), color + d.name(), lore);
        if (st == QuestService.Status.READY) Ui.glow(it);
        return it;
    }

    private void clicked(QuestDef d) {
        if (d.type() == QuestType.VOTE) {
            KS.click(viewer);
            new VoteMenu(plugin, viewer).open();
            return;
        }
        if (plugin.quests().status(viewer, d) == QuestService.Status.READY) {
            plugin.quests().claim(viewer, d, () -> { if (viewer.getOpenInventory().getTopInventory().getHolder(false) == this) refresh(); });
            refresh();
        } else {
            KS.deny(viewer);
        }
    }
}
