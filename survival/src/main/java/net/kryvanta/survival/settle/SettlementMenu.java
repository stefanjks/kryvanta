package net.kryvanta.survival.settle;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.gui.Menu;
import net.kryvanta.survival.gui.Ui;
import net.kryvanta.survival.quest.Category;
import net.kryvanta.survival.quest.QuestMenu;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class SettlementMenu extends Menu {
    private enum View { MAIN, MEMBERS, TOP, CONFIRM_DISBAND }

    private final KSPlugin plugin;
    private View view = View.MAIN;

    public SettlementMenu(KSPlugin plugin, Player viewer) {
        super(viewer, 6, Fmt.GOLD + "<b>✦ Поселения ✦</b>");
        this.plugin = plugin;
    }

    private SettlementService ss() { return plugin.settlements(); }

    @Override
    protected void render() {
        frame();
        switch (view) {
            case MAIN -> main();
            case MEMBERS -> members();
            case TOP -> top();
            case CONFIRM_DISBAND -> confirm();
        }
    }

    private void go(View v) { KS.click(viewer); view = v; refresh(); }

    private void main() {
        Settlement s = ss().of(viewer.getUniqueId());
        if (s == null) {
            long cost = plugin.getConfig().getLong("settlements.create-cost", 1000);
            set(13, Ui.glow(Ui.item(Material.BELL, Fmt.GOLD + "<b>Поселения KRYVANTA</b>",
                    Fmt.GRAY + "Объединяйся с друзьями: общая казна,",
                    Fmt.GRAY + "защищённая территория, общие задания",
                    Fmt.GRAY + "и рейтинг лучших поселений сервера.")));
            set(29, Ui.item(Material.OAK_SAPLING, Fmt.GREEN + "<b>Основать поселение</b>",
                    Ui.kv("Стоимость", Fmt.kry(cost)),
                    Fmt.GRAY + "Команда: " + Fmt.LIGHT + "/settlement create <название>",
                    "", Ui.click("Подсказка в чат")), e -> {
                viewer.closeInventory();
                viewer.sendMessage(Fmt.msg(Fmt.GRAY + "Напиши: " + Fmt.GOLD + "<click:suggest_command:'/settlement create '>/settlement create <название></click>"
                        + Fmt.GRAY + " (стоимость " + Fmt.kry(cost) + ")"));
            });
            set(31, Ui.item(Material.PAPER, Fmt.LIGHT + "Приглашение",
                    Fmt.GRAY + "Глава поселения может пригласить тебя:", Fmt.LIGHT + "/settlement invite <ник>",
                    Fmt.GRAY + "Принять: " + Fmt.LIGHT + "/settlement accept"), e -> { viewer.closeInventory(); ss().accept(viewer); });
            set(33, Ui.item(Material.GOLDEN_HELMET, Fmt.GOLD + "Лучшие поселения", Ui.click("Открыть рейтинг")), e -> go(View.TOP));
            back(45, () -> plugin.menus().main(viewer));
            close(53);
            return;
        }
        boolean manage = s.canManage(viewer.getUniqueId());
        boolean owner = s.role(viewer.getUniqueId()) == Settlement.Role.OWNER;
        long into = s.xp % Math.max(1, ss().xpPerLevel());
        set(4, Ui.glow(Ui.item(Material.BELL, Fmt.GOLD + "<b>" + Fmt.esc(s.name) + "</b>",
                Fmt.GRAY + Fmt.esc(s.descr == null ? "" : s.descr),
                Ui.LINE,
                Ui.kv("Глава", Fmt.esc(s.memberNames.getOrDefault(s.owner, "?"))),
                Ui.kv("Твоя роль", s.role(viewer.getUniqueId()).label),
                Ui.kv("Уровень", s.level + " / " + ss().maxLevel()),
                s.level >= ss().maxLevel() ? Fmt.GOLD + "Максимальный уровень" : Fmt.bar(into, ss().xpPerLevel(), 14),
                Ui.kv("Казна", Fmt.GOLD + Fmt.kry(s.treasury)),
                Ui.kv("Жители", s.members.size() + " / " + ss().maxMembers(s)),
                Ui.kv("Территория", s.claims + " / " + ss().maxClaims(s) + " чанков"),
                Ui.kv("Общих заданий выполнено", Fmt.num(s.questsDone)),
                Ui.kv("Основано", Fmt.date(s.created, plugin.periods().zone())))));

        Settlement here = ss().at(viewer.getLocation());
        long claimCost = s.claims == 0 ? 0 : plugin.getConfig().getLong("settlements.claim-cost", 200);
        String problem = here == null ? ss().claimProblem(viewer, viewer.getLocation()) : null;
        set(19, Ui.item(Material.GRASS_BLOCK, Fmt.GREEN + "Занять этот чанк",
                Ui.kv("Стоимость", claimCost == 0 ? "бесплатно (первый чанк)" : Fmt.kry(claimCost) + " из казны"),
                here != null ? (here == s ? Fmt.GREEN + "Чанк уже ваш" : Fmt.RED + "Занят: " + Fmt.esc(here.name))
                        : problem != null ? Fmt.RED + problem : Fmt.GRAY + "Чанк свободен",
                "", manage ? Ui.click("Занять") : Fmt.GRAY + "Только глава и старейшины"), e -> {
            if (!manage) { KS.deny(viewer); return; }
            ss().claimHere(viewer);
            KS.later(10, this::refreshIfOpen);
        });
        set(20, Ui.item(Material.COARSE_DIRT, Fmt.LIGHT + "Освободить этот чанк", Fmt.GRAY + "Без возврата денег.", "",
                manage ? Ui.click("Освободить") : Fmt.GRAY + "Только глава и старейшины"), e -> {
            if (!manage) { KS.deny(viewer); return; }
            ss().unclaimHere(viewer);
            KS.later(10, this::refreshIfOpen);
        });
        set(21, Ui.item(Material.GLOWSTONE_DUST, Fmt.LIGHT + "Показать границы", Fmt.GRAY + "Подсветит чанки поселения рядом с тобой.", "", Ui.click("Показать")), e -> {
            viewer.closeInventory();
            for (SettlementService.ChunkKey k : ss().claimsOf(s)) {
                if (!k.world().equals(viewer.getWorld().getName())) continue;
                if (Math.abs((k.x() << 4) - viewer.getLocation().getBlockX()) > 96 || Math.abs((k.z() << 4) - viewer.getLocation().getBlockZ()) > 96) continue;
                ss().showBorder(viewer, k);
            }
        });

        long bal = plugin.eco().balance(viewer);
        List<String> tLore = new ArrayList<>();
        tLore.add(Ui.kv("В казне", Fmt.GOLD + Fmt.kry(s.treasury)));
        tLore.add(Ui.kv("Твой баланс", Fmt.kry(bal)));
        tLore.add(Ui.LINE);
        tLore.add(Fmt.GRAY + "ЛКМ — внести 100 KRY");
        tLore.add(Fmt.GRAY + "ПКМ — внести 1 000 KRY");
        tLore.add(Fmt.GRAY + "Shift+ЛКМ — внести 10 000 KRY");
        tLore.add(Fmt.GRAY + "Любая сумма: " + Fmt.LIGHT + "/settlement deposit <сумма>");
        if (owner) tLore.add(Fmt.GRAY + "Снять (глава): " + Fmt.LIGHT + "/settlement withdraw <сумма>");
        set(23, Ui.item(Material.GOLD_BLOCK, Fmt.GOLD + "<b>Казна поселения</b>", tLore), e -> {
            long amount = e.isShiftClick() ? 10_000 : e.isRightClick() ? 1_000 : 100;
            ss().deposit(viewer, amount);
            KS.later(10, this::refreshIfOpen);
        });
        set(24, Ui.item(Material.PLAYER_HEAD, Fmt.LIGHT + "Жители", Ui.kv("Всего", s.members.size() + " / " + ss().maxMembers(s)),
                Fmt.GRAY + "Пригласить: " + Fmt.LIGHT + "/settlement invite <ник>", "", Ui.click("Открыть список")), e -> go(View.MEMBERS));
        set(25, Ui.item(Material.WRITABLE_BOOK, Fmt.GOLD + "Общие задания", Fmt.GRAY + "Награда идёт в казну, опыт — поселению.", "", Ui.click("Открыть")),
                e -> new QuestMenu(plugin, viewer, Category.SETTLEMENT).open());
        set(31, Ui.item(Material.GOLDEN_HELMET, Fmt.GOLD + "Лучшие поселения", Ui.click("Открыть рейтинг")), e -> go(View.TOP));
        if (owner) {
            set(40, Ui.item(Material.TNT, Fmt.RED + "Распустить поселение", Fmt.GRAY + "Казна вернётся главе, территория освободится.", "", Ui.click("Распустить…")),
                    e -> go(View.CONFIRM_DISBAND));
        } else {
            set(40, Ui.item(Material.OAK_DOOR, Fmt.RED + "Покинуть поселение", "", Ui.click("Покинуть")), e -> { viewer.closeInventory(); ss().leave(viewer); });
        }
        back(45, () -> plugin.menus().main(viewer));
        close(53);
    }

    private void refreshIfOpen() {
        if (viewer.isOnline() && viewer.getOpenInventory().getTopInventory().getHolder(false) == this) refresh();
    }

    private void members() {
        Settlement s = ss().of(viewer.getUniqueId());
        if (s == null) { view = View.MAIN; main(); return; }
        boolean owner = s.role(viewer.getUniqueId()) == Settlement.Role.OWNER;
        boolean manage = s.canManage(viewer.getUniqueId());
        int slot = 10;
        for (Map.Entry<UUID, Settlement.Role> e : s.members.entrySet()) {
            if (slot > 43) break;
            if (slot % 9 == 8) slot += 2;
            UUID id = e.getKey();
            String name = s.memberNames.getOrDefault(id, "?");
            List<String> lore = new ArrayList<>();
            lore.add(Ui.kv("Роль", e.getValue().label));
            lore.add(Ui.kv("Статус", Bukkit.getPlayer(id) != null ? Fmt.GREEN + "в игре" : Fmt.GRAY + "не в сети"));
            if (owner && e.getValue() != Settlement.Role.OWNER) {
                lore.add(Ui.LINE);
                lore.add(Fmt.GRAY + "ЛКМ — " + (e.getValue() == Settlement.Role.OFFICER ? "понизить до жителя" : "сделать старейшиной"));
                lore.add(Fmt.GRAY + "Shift+ПКМ — исключить");
                lore.add(Fmt.GRAY + "Передать главенство: " + Fmt.LIGHT + "/settlement transfer " + Fmt.esc(name));
            } else if (manage && e.getValue() == Settlement.Role.MEMBER) {
                lore.add(Fmt.GRAY + "Shift+ПКМ — исключить");
            }
            ItemStack head = Ui.head(Bukkit.getOfflinePlayer(id), Fmt.GOLD + Fmt.esc(name), lore);
            set(slot++, head, ev -> {
                if (ev.isShiftClick() && ev.isRightClick() && manage) { ss().kick(viewer, name); KS.later(10, this::refreshIfOpen); return; }
                if (owner && ev.isLeftClick() && e.getValue() != Settlement.Role.OWNER) {
                    ss().setRole(viewer, name, e.getValue() == Settlement.Role.OFFICER ? Settlement.Role.MEMBER : Settlement.Role.OFFICER);
                    KS.later(10, this::refreshIfOpen);
                }
            });
        }
        back(45, () -> go(View.MAIN));
        close(53);
    }

    private void top() {
        List<Settlement> top = ss().top(10);
        int[] slots = {13, 21, 22, 23, 29, 30, 31, 32, 33, 40};
        for (int i = 0; i < slots.length; i++) {
            if (i >= top.size()) { set(slots[i], Ui.item(Material.GRAY_STAINED_GLASS_PANE, Fmt.DARK + "#" + (i + 1) + " — свободно")); continue; }
            Settlement s = top.get(i);
            set(slots[i], Ui.item(i == 0 ? Material.GOLD_BLOCK : i < 3 ? Material.IRON_BLOCK : Material.BELL, Fmt.GOLD + "#" + (i + 1) + " " + Fmt.esc(s.name),
                    Fmt.GRAY + Fmt.esc(s.descr == null ? "" : s.descr),
                    Ui.kv("Уровень", String.valueOf(s.level)),
                    Ui.kv("Опыт", Fmt.num(s.xp)),
                    Ui.kv("Жители", String.valueOf(s.members.size())),
                    Ui.kv("Территория", s.claims + " чанков"),
                    Ui.kv("Казна", Fmt.kry(s.treasury)),
                    Ui.kv("Общих заданий", Fmt.num(s.questsDone))));
        }
        back(45, () -> go(View.MAIN));
        close(53);
    }

    private void confirm() {
        Settlement s = ss().of(viewer.getUniqueId());
        if (s == null) { view = View.MAIN; main(); return; }
        set(22, Ui.item(Material.TNT, Fmt.RED + "<b>Распустить «" + Fmt.esc(s.name) + "»?</b>",
                Fmt.GRAY + "Это нельзя отменить.", Fmt.GRAY + "Казна " + Fmt.kry(s.treasury) + " вернётся главе."));
        set(29, Ui.item(Material.RED_CONCRETE, Fmt.RED + "<b>Да, распустить</b>"), e -> { viewer.closeInventory(); ss().disband(viewer); });
        set(33, Ui.item(Material.LIME_CONCRETE, Fmt.GREEN + "<b>Нет, отмена</b>"), e -> go(View.MAIN));
    }
}
