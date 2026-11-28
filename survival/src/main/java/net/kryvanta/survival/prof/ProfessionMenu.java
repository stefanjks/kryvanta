package net.kryvanta.survival.prof;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.gui.Menu;
import net.kryvanta.survival.gui.Ui;
import net.kryvanta.survival.quest.Category;
import net.kryvanta.survival.quest.QuestMenu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

public final class ProfessionMenu extends Menu {
    private static final int[] SLOTS = {20, 21, 22, 23, 24};
    private final KSPlugin plugin;

    public ProfessionMenu(KSPlugin plugin, Player viewer) {
        super(viewer, 5, Fmt.GOLD + "<b>✦ Профессии ✦</b>");
        this.plugin = plugin;
    }

    @Override
    protected void render() {
        frame();
        ProfessionService ps = plugin.professions();
        PlayerState s = plugin.players().get(viewer);
        Profession active = ps.active(s);
        long cd = ps.cooldownLeft(s);
        set(4, Ui.item(Material.BOOK, Fmt.GOLD + "<b>Как работают профессии</b>",
                Fmt.GRAY + "Выбери одну профессию — опыт идёт только ей.",
                Fmt.GRAY + "За каждый уровень — награда в KRY,",
                Fmt.GRAY + "на 10/25/50 уровне — достижения и титулы.",
                Fmt.GRAY + "Опыт дают только природные блоки и честная игра.",
                Ui.LINE,
                Ui.kv("Активная", active == null ? "не выбрана" : active.label),
                Ui.kv("Смена профессии", cd > 0 ? "через " + Fmt.duration(cd) : "доступна"),
                Ui.kv("Дневной лимит опыта", Fmt.num(plugin.getConfig().getLong("professions.daily-xp-cap", 4000)))));
        Profession[] all = Profession.values();
        for (int i = 0; i < all.length; i++) {
            Profession p = all[i];
            int lvl = ps.level(s, p);
            long xp = ps.xp(s, p);
            long into = xp - ps.totalXpFor(lvl), need = ps.totalXpFor(lvl + 1) - ps.totalXpFor(lvl);
            boolean isActive = p == active;
            List<String> lore = new ArrayList<>();
            lore.add(Fmt.GRAY + p.about);
            lore.add(Ui.LINE);
            lore.add(Ui.kv("Уровень", lvl + " / " + ps.maxLevel()));
            lore.add(lvl >= ps.maxLevel() ? Fmt.GOLD + "Максимальный уровень!" : Fmt.bar(into, need, 14));
            lore.add(Ui.kv("Опыт", Fmt.num(xp)));
            lore.add(Ui.kv("Награда за следующий уровень", Fmt.kry((lvl + 1) * plugin.getConfig().getLong("professions.reward-per-level", 40))));
            lore.add(Fmt.GRAY + "Опыт за: " + Fmt.LIGHT + sources(p));
            lore.add("");
            lore.add(isActive ? Fmt.GREEN + "● Твоя профессия" : cd > 0 ? Fmt.RED + "Смена через " + Fmt.duration(cd) : Ui.click("Выбрать профессию"));
            ItemStack it = Ui.item(p.icon, (isActive ? Fmt.GOLD + "<b>" : Fmt.LIGHT) + p.label, lore);
            if (isActive) Ui.glow(it);
            set(SLOTS[i], it, e -> {
                if (isActive) { KS.deny(viewer); return; }
                if (ps.choose(viewer, p)) refresh();
            });
        }
        set(31, Ui.item(Material.WRITABLE_BOOK, Fmt.GOLD + "Задания профессии",
                Fmt.GRAY + "Каждый день — особое задание", Fmt.GRAY + "для твоей профессии.", "", Ui.click("Открыть")),
                e -> new QuestMenu(plugin, viewer, Category.PROFESSION).open());
        back(36, () -> plugin.menus().main(viewer));
        close(44);
    }

    private static String sources(Profession p) {
        return switch (p) {
            case MINER -> "природные руды";
            case FARMER -> "спелый урожай, разведение";
            case FISHER -> "рыба и сокровища";
            case SMITH -> "крафт брони/инструментов, наковальня";
            case TRADER -> "сделки с жителями, контракты";
        };
    }
}
