package net.kryvanta.survival.ach;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.gui.Menu;
import net.kryvanta.survival.gui.Ui;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

public final class AchievementMenu extends Menu {
    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};
    private final KSPlugin plugin;
    private int page;

    public AchievementMenu(KSPlugin plugin, Player viewer) {
        super(viewer, 6, Fmt.GOLD + "<b>✦ Достижения ✦</b>");
        this.plugin = plugin;
    }

    @Override
    protected void render() {
        frame();
        AchievementService as = plugin.achievements();
        PlayerState s = plugin.players().get(viewer);
        List<AchievementDef> list = new ArrayList<>(as.all());
        int done = 0;
        for (AchievementDef d : list) if (s.achievements.contains(d.id())) done++;
        set(4, Ui.glow(Ui.item(Material.NETHER_STAR, Fmt.GOLD + "<b>Твои достижения</b>",
                Ui.kv("Получено", done + " / " + list.size()), Fmt.bar(done, Math.max(1, list.size()), 14),
                Ui.kv("Титул", as.titleOf(s).isEmpty() ? "нет" : as.titleOf(s)),
                "", Fmt.GRAY + "Нажми на полученное достижение", Fmt.GRAY + "с титулом, чтобы надеть его.")));
        int from = page * SLOTS.length;
        for (int i = 0; i < SLOTS.length && from + i < list.size(); i++) {
            AchievementDef d = list.get(from + i);
            boolean has = s.achievements.contains(d.id());
            long val = as.value(viewer, s, d.type());
            List<String> lore = new ArrayList<>();
            lore.add(Fmt.GRAY + d.description());
            lore.add(Ui.LINE);
            if (!has) {
                lore.add(Ui.kv("Прогресс", Fmt.num(Math.min(val, d.value())) + " / " + Fmt.num(d.value())));
                lore.add(Fmt.bar(val, d.value(), 14));
            }
            if (d.reward() > 0) lore.add(Ui.kv("Награда", Fmt.GOLD + Fmt.kry(d.reward())));
            if (d.title() != null) lore.add(Ui.kv("Титул", d.title()));
            if (d.cosmetic()) lore.add(Ui.kv("Трофей", "косметическая голова"));
            lore.add("");
            boolean equipped = d.id().equals(s.title);
            if (has) lore.add(d.title() == null ? Fmt.GREEN + "✔ Получено" : equipped ? Fmt.GOLD + "● Титул надет" : Ui.click("Надеть титул"));
            else lore.add(Fmt.GRAY + "🔒 Ещё не получено");
            ItemStack it = Ui.item(has ? d.icon() : Material.GRAY_DYE, (has ? Fmt.GOLD : Fmt.GRAY) + d.name(), lore);
            if (has) Ui.glow(it);
            set(SLOTS[i], it, e -> {
                if (!has || d.title() == null) { KS.deny(viewer); return; }
                s.title = d.id();
                s.dirty = true;
                KS.success(viewer);
                viewer.sendMessage(Fmt.msg(Fmt.GRAY + "Титул надет: " + d.title()));
                refresh();
            });
        }
        if (s.title != null) {
            set(49, Ui.item(Material.SHEARS, Fmt.LIGHT + "Снять титул", Ui.click("Снять")), e -> {
                s.title = null;
                s.dirty = true;
                KS.click(viewer);
                refresh();
            });
        }
        if (page > 0) set(48, Ui.item(Material.SPECTRAL_ARROW, Fmt.GOLD + "← Страница " + page), e -> { page--; refresh(); });
        if (from + SLOTS.length < list.size()) set(50, Ui.item(Material.SPECTRAL_ARROW, Fmt.GOLD + "Страница " + (page + 2) + " →"), e -> { page++; refresh(); });
        back(45, () -> plugin.menus().main(viewer));
        close(53);
    }
}
