package net.kryvanta.survival.dungeon;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.gui.Menu;
import net.kryvanta.survival.gui.Ui;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class DungeonMenu extends Menu {
    private final KSPlugin plugin;
    private long cooldown = -1;

    public DungeonMenu(KSPlugin plugin, Player viewer) {
        super(viewer, 5, Fmt.GOLD + "<b>✦ Секретные подземелья ✦</b>");
        this.plugin = plugin;
    }

    @Override
    public void open() {
        super.open();
        plugin.dungeons().cooldownLeft(viewer.getUniqueId()).thenAccept(cd -> KS.main(() -> {
            cooldown = cd;
            if (viewer.getOpenInventory().getTopInventory().getHolder(false) == this) refresh();
        }));
    }

    @Override
    protected void render() {
        frame();
        DungeonService ds = plugin.dungeons();
        PlayerState s = plugin.players().get(viewer);
        set(4, Ui.glow(Ui.item(Material.TRIAL_KEY, Fmt.GOLD + "<b>Секретные подземелья</b>",
                Fmt.GRAY + "Каждый раз — новый случайный лабиринт:",
                Fmt.GRAY + "бои, ловушки, сундуки, головоломка и босс.",
                Fmt.GRAY + "Подземелья находятся в отдельном мире —",
                Fmt.GRAY + "твои постройки в безопасности.",
                Ui.LINE,
                Ui.kv("Группа", "до " + plugin.getConfig().getInt("dungeons.max-party", 4) + " игроков"),
                Ui.kv("Время на прохождение", plugin.getConfig().getLong("dungeons.time-limit-minutes", 25) + " мин."),
                Ui.kv("Повтор", "раз в " + plugin.getConfig().getLong("dungeons.cooldown-hours", 12) + " ч."),
                Ui.kv("Ты прошёл", Fmt.num(s.dungeonsDone) + " подземелий"))));

        List<String> party = new ArrayList<>();
        for (UUID id : ds.party(viewer.getUniqueId())) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(id);
            party.add(Fmt.LIGHT + "• " + Fmt.esc(op.getName() == null ? "?" : op.getName()) + (ds.isLeader(id) ? Fmt.GOLD + " (лидер)" : ""));
        }
        party.add(Ui.LINE);
        party.add(Fmt.GRAY + "Пригласить: " + Fmt.LIGHT + "/dungeon invite <ник>");
        party.add(Fmt.GRAY + "Покинуть группу: " + Fmt.LIGHT + "/dungeon leave");
        set(20, Ui.item(Material.PLAYER_HEAD, Fmt.GOLD + "Твоя группа", party), e -> {
            viewer.closeInventory();
            viewer.sendMessage(Fmt.msg(Fmt.GRAY + "Пригласи друга: " + Fmt.GOLD + "<click:suggest_command:'/dungeon invite '>/dungeon invite <ник></click>"));
        });
        boolean leader = ds.isLeader(viewer.getUniqueId());
        boolean inside = ds.instanceOf(viewer.getUniqueId()) != null;
        String status = inside ? Fmt.GREEN + "Ты уже в подземелье"
                : cooldown < 0 ? Fmt.GRAY + "Проверяю…"
                : cooldown > 0 ? Fmt.RED + "Доступно через " + Fmt.duration(cooldown)
                : !leader ? Fmt.GRAY + "Начинает лидер группы" : Ui.click("Войти в подземелье");
        set(22, Ui.item(cooldown == 0 && leader && !inside ? Material.IRON_DOOR : Material.IRON_BARS, Fmt.GREEN + "<b>Начать прохождение</b>",
                Fmt.GRAY + "Тема и планировка — секрет до входа.", Ui.kv("Свободных подземелий",
                        String.valueOf(Math.max(0, plugin.getConfig().getInt("dungeons.max-instances", 6) - ds.running()))), "", status), e -> {
            if (inside || cooldown != 0 || !leader) { KS.deny(viewer); return; }
            viewer.closeInventory();
            ds.start(viewer);
        });
        set(24, Ui.item(Material.CHEST, Fmt.GOLD + "Награды",
                Fmt.GRAY + "• Сундуки с сокровищами — каждому своя доля",
                Fmt.GRAY + "• За босса: KRY + ценная добыча",
                Fmt.GRAY + "• Шанс на редкую реликвию подземелья",
                Fmt.GRAY + "• Достижение «Первое подземелье»"));
        back(36, () -> plugin.menus().main(viewer));
        close(44);
    }
}
