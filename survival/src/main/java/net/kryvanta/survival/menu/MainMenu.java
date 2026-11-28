package net.kryvanta.survival.menu;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.contract.ContractMenu;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.event.GameEvent;
import net.kryvanta.survival.gui.Menu;
import net.kryvanta.survival.gui.Ui;
import net.kryvanta.survival.prof.Profession;
import net.kryvanta.survival.quest.Category;
import net.kryvanta.survival.quest.QuestDef;
import net.kryvanta.survival.quest.QuestService;
import net.kryvanta.survival.settle.Settlement;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** /menu — главное меню KRYVANTA. */
public final class MainMenu extends Menu {
    private final KSPlugin plugin;

    public MainMenu(KSPlugin plugin, Player viewer) {
        super(viewer, 6, Fmt.GOLD + "<b>✦ KRYVANTA ✦</b> " + Fmt.DARK + "• " + Fmt.GRAY + "Главное меню");
        this.plugin = plugin;
    }

    @Override
    protected void render() {
        frame();
        PlayerState s = plugin.players().get(viewer);
        QuestService qs = plugin.quests();
        set(4, Ui.glow(Ui.head(viewer, Fmt.GOLD + "<b>✦ " + Fmt.esc(viewer.getName()) + " ✦</b>", List.of(
                Ui.kv("Баланс", Fmt.GOLD + Fmt.kry(plugin.eco().balance(viewer))),
                Ui.kv("Уровень заданий", String.valueOf(QuestService.level(s.questXp))),
                Ui.kv("Титул", plugin.achievements().titleOf(s).isEmpty() ? "—" : plugin.achievements().titleOf(s)),
                "", Fmt.GRAY + "Честное ванильное выживание", Fmt.GRAY + "без доната и Pay-to-Win"))));

        int ready = 0, daily = 0, dailyDone = 0;
        for (Category c : Category.values()) for (QuestDef d : qs.visible(viewer, c)) {
            QuestService.Status st = qs.status(viewer, d);
            if (st == QuestService.Status.READY) ready++;
            if (c == Category.DAILY) { daily++; if (st == QuestService.Status.CLAIMED) dailyDone++; }
        }
        ItemStack quests = Ui.item(Material.WRITABLE_BOOK, Fmt.GOLD + "<b>1. Задания</b>",
                Fmt.GRAY + "Ежедневные, еженедельные, особые,", Fmt.GRAY + "событийные и задания сообщества.",
                Ui.LINE, Ui.kv("Ежедневные", dailyDone + " / " + daily), Fmt.bar(dailyDone, Math.max(1, daily), 12),
                ready > 0 ? Fmt.GREEN + "Можно забрать наград: " + ready : Fmt.GRAY + "Награды: KRY и опыт заданий", "", Ui.click("Открыть /quests"));
        if (ready > 0) Ui.glow(Ui.amount(quests, ready));
        set(19, quests, e -> go(() -> plugin.menus().quests(viewer, Category.DAILY)));

        QuestDef vq = plugin.votes().quest();
        boolean voted = vq != null && qs.status(viewer, vq) == QuestService.Status.CLAIMED;
        set(20, Ui.item(Material.POPPY, Fmt.RED + "❤ " + Fmt.GOLD + "<b>2. Голосование</b>",
                Fmt.GRAY + "Поддержи KRYVANTA на Top-Minecrafter!",
                Ui.LINE, Ui.kv("Награда", Fmt.GOLD + Fmt.kry(vq == null ? 250 : vq.reward()) + Fmt.GRAY + " в день"),
                voted ? Fmt.GREEN + "✔ Сегодня ты уже проголосовал" : Fmt.LIGHT + "Сегодня ещё не голосовал", "", Ui.click("Открыть")),
                e -> go(() -> plugin.menus().vote(viewer)));

        GameEvent cur = plugin.events().current();
        set(21, Ui.item(Material.FIREWORK_ROCKET, Fmt.GOLD + "<b>3. События</b>",
                Fmt.GRAY + "Метеориты, кровавая луна, осады,", Fmt.GRAY + "редкие шахты и мировые боссы.",
                Ui.LINE, cur != null ? Fmt.GREEN + "Сейчас: " + cur.type.label : Fmt.GRAY + "Сейчас событий нет", "", Ui.click("Открыть /events")),
                e -> go(() -> plugin.menus().events(viewer)));

        Settlement st = plugin.settlements().of(viewer.getUniqueId());
        set(22, Ui.item(Material.BELL, Fmt.GOLD + "<b>4. Поселения</b>",
                Fmt.GRAY + "Своё поселение с казной,", Fmt.GRAY + "территорией и общими заданиями.",
                Ui.LINE, Ui.kv("Твоё поселение", st == null ? "нет" : Fmt.esc(st.name)), "", Ui.click("Открыть /settlement")),
                e -> go(() -> plugin.menus().settlements(viewer)));

        set(23, Ui.item(Material.OAK_SIGN, Fmt.GOLD + "<b>5. Контракты</b>",
                Fmt.GRAY + "Доска заказов между игроками.", Fmt.GRAY + "Оплата хранится безопасно до выполнения.",
                Ui.LINE, Ui.kv("Открытых заказов", String.valueOf(plugin.contracts().board().size())), "", Ui.click("Открыть /contracts")),
                e -> go(() -> plugin.menus().contracts(viewer, ContractMenu.View.BOARD)));

        set(24, Ui.item(Material.TRIAL_KEY, Fmt.GOLD + "<b>6. Подземелья</b>",
                Fmt.GRAY + "Случайные лабиринты с ловушками,", Fmt.GRAY + "головоломками, сокровищами и боссами.",
                Ui.LINE, Ui.kv("Пройдено", Fmt.num(s.dungeonsDone)), "", Ui.click("Открыть /dungeon")),
                e -> go(() -> plugin.menus().dungeons(viewer)));

        Profession prof = Profession.parse(s.profession);
        set(25, Ui.item(prof == null ? Material.IRON_PICKAXE : prof.icon, Fmt.GOLD + "<b>7. Профессии</b>",
                Fmt.GRAY + "Шахтёр, фермер, рыбак, кузнец, торговец.",
                Ui.LINE, Ui.kv("Профессия", prof == null ? "не выбрана" : prof.label + " • ур. " + plugin.professions().level(s, prof)), "", Ui.click("Открыть /profession")),
                e -> go(() -> plugin.menus().professions(viewer)));

        set(30, Ui.item(Material.NETHER_STAR, Fmt.GOLD + "<b>8. Достижения</b>",
                Fmt.GRAY + "Титулы, трофеи и награды KRY.",
                Ui.LINE, Ui.kv("Получено", s.achievements.size() + " / " + plugin.achievements().all().size()), "", Ui.click("Открыть /achievements")),
                e -> go(() -> plugin.menus().achievements(viewer)));

        set(31, Ui.head(viewer, Fmt.GOLD + "<b>9. Профиль игрока</b>", List.of(
                Fmt.GRAY + "Статистика, достижения, репутация.", Ui.LINE, Ui.kv("Уважение", Fmt.num(s.rep)), "", Ui.click("Открыть /profile"))),
                e -> go(() -> plugin.menus().profile(viewer, viewer.getUniqueId(), viewer.getName())));

        set(32, Ui.item(Material.GOLDEN_HELMET, Fmt.GOLD + "<b>10. Топ игроков</b>",
                Fmt.GRAY + "Богачи, задания, активность,", Fmt.GRAY + "голоса, профессии, поселения.", "", Ui.click("Открыть /leaders")),
                e -> go(() -> plugin.menus().leaders(viewer)));

        close(49);
    }

    private void go(Runnable r) {
        KS.click(viewer);
        r.run();
    }
}
