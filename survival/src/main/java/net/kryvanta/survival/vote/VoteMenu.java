package net.kryvanta.survival.vote;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.gui.Menu;
import net.kryvanta.survival.gui.Ui;
import net.kryvanta.survival.quest.QuestDef;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** Меню задания «❤️ Поддержи KRYVANTA!». */
public final class VoteMenu extends Menu {
    private final KSPlugin plugin;
    private int today = -1; // -1 загрузка, 0 нет голоса, 1 голос пришёл, 2 награда получена
    private boolean checking;

    public VoteMenu(KSPlugin plugin, Player viewer) {
        super(viewer, 5, Fmt.RED + "❤ " + Fmt.GOLD + "<b>Поддержи KRYVANTA!</b>");
        this.plugin = plugin;
    }

    @Override
    public void open() {
        super.open();
        reload();
    }

    private void reload() {
        plugin.votes().todayStatus(viewer).thenAccept(st -> KS.main(() -> {
            today = st;
            if (viewer.getOpenInventory().getTopInventory().getHolder(false) == this) refresh();
        }));
    }

    @Override
    protected void render() {
        frame();
        VoteService vs = plugin.votes();
        QuestDef q = vs.quest();
        long reward = q == null ? plugin.getConfig().getLong("vote.reward", 250) : q.reward();
        long xp = q == null ? 0 : q.xp();
        PlayerState s = plugin.players().get(viewer);

        List<String> info = new ArrayList<>();
        info.add(Fmt.GRAY + "Поддержи наш сервер! Перейди на Top-Minecrafter");
        info.add(Fmt.GRAY + "и проголосуй за KRYVANTA. Каждый голос помогает");
        info.add(Fmt.GRAY + "серверу подниматься в рейтинге и привлекать");
        info.add(Fmt.GRAY + "новых игроков!");
        info.add(Ui.LINE);
        info.add(Fmt.GOLD + "Как получить награду:");
        info.add(Fmt.LIGHT + " 1. " + Fmt.GRAY + "Нажми «Проголосовать» — в чате будет ссылка");
        info.add(Fmt.LIGHT + " 2. " + Fmt.GRAY + "Проголосуй на сайте под ником " + Fmt.LIGHT + Fmt.esc(viewer.getName()));
        info.add(Fmt.LIGHT + " 3. " + Fmt.GRAY + "Вернись и нажми «Проверить голосование»");
        info.add(Ui.LINE);
        info.add(Ui.kv("Награда", Fmt.GOLD + Fmt.kry(reward) + Fmt.GRAY + " + " + Fmt.AQUA + xp + " опыта заданий"));
        info.add(Ui.kv("Твоих голосов всего", Fmt.num(s.votes)));
        info.add(Ui.kv("Сегодня", switch (today) {
            case 2 -> Fmt.GREEN + "награда получена ✔";
            case 1 -> Fmt.GREEN + "голос пришёл — забери награду!";
            case 0 -> Fmt.GRAY + "голоса пока нет";
            default -> Fmt.GRAY + "проверяю…";
        }));
        set(13, Ui.glow(Ui.item(Material.POPPY, Fmt.RED + "❤ " + Fmt.GOLD + "<b>Поддержи KRYVANTA!</b>", info)));

        set(29, Ui.item(Material.LIME_CONCRETE, Fmt.GREEN + "<b>Проголосовать</b>",
                Fmt.GRAY + "Откроется ссылка на Top-Minecrafter:",
                Fmt.AQUA + vs.url(), "", Ui.click("Получить ссылку в чат")), e -> {
            KS.click(viewer);
            viewer.closeInventory();
            viewer.sendMessage(Fmt.msg(Fmt.GOLD + "Нажми на ссылку, чтобы проголосовать:"));
            viewer.sendMessage(Fmt.mm("   " + Fmt.AQUA + "<u>" + Fmt.esc(vs.url()) + "</u>")
                    .clickEvent(ClickEvent.openUrl(vs.url()))
                    .hoverEvent(HoverEvent.showText(Fmt.mm(Fmt.GOLD + "Открыть Top-Minecrafter"))));
            viewer.sendMessage(Fmt.mm("   " + Fmt.GRAY + "После голосования вернись и " + Fmt.GOLD
                    + "<click:run_command:'/vote check'><hover:show_text:'Проверить голос'>[нажми «Проверить голосование»]</hover></click>"));
        });

        boolean done = today == 2;
        set(31, Ui.item(done ? Material.LIME_STAINED_GLASS : Material.GOLD_BLOCK, (done ? Fmt.GREEN : Fmt.GOLD) + "<b>Проверить голосование</b>",
                Fmt.GRAY + "Награда выдаётся только за голос,", Fmt.GRAY + "который реально пришёл с Top-Minecrafter.",
                Fmt.GRAY + "Одна награда в сутки.", "", done ? Fmt.GREEN + "✔ Сегодня уже получено" : Ui.click(checking ? "Проверяю…" : "Проверить")), e -> {
            if (checking || done) { KS.deny(viewer); return; }
            checking = true;
            KS.click(viewer);
            refresh();
            vs.check(viewer, r -> { checking = false; reload(); });
        });

        if (vs.manualEnabled()) {
            set(33, Ui.item(Material.WRITABLE_BOOK, Fmt.LIGHT + "Заявка администратору",
                    Fmt.GRAY + "Если голос не засчитался автоматически,", Fmt.GRAY + "администратор проверит его на сайте",
                    Fmt.GRAY + "и подтвердит вручную.", "", Ui.click("Отправить заявку")), e -> {
                KS.click(viewer);
                vs.request(viewer);
                viewer.closeInventory();
            });
        }
        set(40, Ui.item(vs.votifierHooked() ? Material.ENDER_EYE : Material.ENDER_PEARL, Fmt.GRAY + "Проверка голосов",
                vs.votifierHooked() ? Fmt.GREEN + "Автоматическая (Votifier)" : Fmt.LIGHT + "Через администратора",
                vs.votifierHooked() ? Fmt.GRAY + "Голос засчитывается сразу после прихода" : Fmt.GRAY + "Автопроверка подключается позже"));
        back(36, () -> plugin.menus().main(viewer));
        close(44);
    }
}
