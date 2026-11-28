package net.kryvanta.survival.event;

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

public final class EventMenu extends Menu {
    private static final int[] SLOTS = {29, 30, 31, 32, 33};
    private final KSPlugin plugin;

    public EventMenu(KSPlugin plugin, Player viewer) {
        super(viewer, 6, Fmt.GOLD + "<b>✦ События KRYVANTA ✦</b>");
        this.plugin = plugin;
    }

    @Override
    protected void render() {
        frame();
        EventManager em = plugin.events();
        GameEvent cur = em.current();
        PlayerState s = plugin.players().get(viewer);
        if (cur != null && cur.running) {
            List<String> lore = new ArrayList<>();
            lore.add(Fmt.GRAY + cur.type.about);
            lore.add(Ui.LINE);
            lore.add(Ui.kv("Статус", cur.status()));
            lore.add(Ui.kv("Участников", String.valueOf(Math.max(cur.joined.size(), cur.scores.size()))));
            Long my = cur.scores.get(viewer.getUniqueId());
            if (my != null) lore.add(Ui.kv("Твой вклад", Fmt.num(my)));
            lore.add("");
            boolean inside = em.isEventsWorld(viewer.getWorld());
            if (cur.joinable()) lore.add(inside ? Ui.click("Покинуть арену") : Ui.click("Присоединиться"));
            else if (cur.type.arena) lore.add(Fmt.GRAY + "Скоро можно будет присоединиться…");
            else lore.add(Fmt.GRAY + "Событие идёт в основном мире");
            ItemStack it = Ui.glow(Ui.item(cur.type.icon, Fmt.GOLD + "<b>Сейчас: " + cur.type.label + "</b>", lore));
            set(13, it, e -> {
                if (!cur.joinable()) { KS.deny(viewer); return; }
                viewer.closeInventory();
                if (inside) em.leave(viewer);
                else em.join(viewer);
            });
        } else {
            long next = em.nextAutoAt() - System.currentTimeMillis();
            set(13, Ui.item(Material.CLOCK, Fmt.GOLD + "<b>Сейчас событий нет</b>",
                    Fmt.GRAY + "События начинаются по расписанию и случайно.",
                    Fmt.GRAY + "Следующее — примерно через " + Fmt.LIGHT + (next > 0 ? Fmt.duration(next) : "скоро"),
                    Fmt.GRAY + "О начале узнаешь в чате.",
                    Fmt.GRAY + "Кровавая луна случается ночью."));
        }
        set(4, Ui.item(Material.FIREWORK_STAR, Fmt.GOLD + "Твоя статистика",
                Ui.kv("Событий посещено", Fmt.num(s.eventsJoined)),
                Ui.kv("Метеоритов разбито", Fmt.num(s.meteors)),
                Ui.kv("Мировых боссов побеждено", Fmt.num(s.bossKills))));
        EventType[] all = EventType.values();
        for (int i = 0; i < all.length; i++) {
            EventType t = all[i];
            boolean on = em.typeEnabled(t);
            List<String> lore = new ArrayList<>();
            lore.add(Fmt.GRAY + t.about);
            lore.add(Ui.LINE);
            lore.add(Ui.kv("Где", t.arena ? "арена событий (вход через меню)" : "основной мир"));
            lore.add(Ui.kv("Награда", rewardHint(t)));
            long last = em.lastRun(t);
            if (last > 0) lore.add(Ui.kv("Последний раз", Fmt.dateTime(last, plugin.periods().zone())));
            if (!on) lore.add(Fmt.RED + "Отключено");
            set(SLOTS[i], Ui.item(on ? t.icon : Material.GRAY_DYE, (on ? Fmt.LIGHT : Fmt.GRAY) + t.label, lore));
        }
        back(45, () -> plugin.menus().main(viewer));
        close(53);
    }

    private static String rewardHint(EventType t) {
        return switch (t) {
            case METEOR -> "KRY + железо, золото, алмазы";
            case BLOOD_MOON -> "KRY за убийства, бонус топ-3";
            case SIEGE -> "KRY, изумруды, алмазы";
            case RARE_MINE -> "руды + KRY за добычу";
            case WORLD_BOSS -> "KRY по урону, алмазы, незерит";
        };
    }
}
