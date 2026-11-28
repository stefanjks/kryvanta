package net.kryvanta.survival.contract;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.gui.Menu;
import net.kryvanta.survival.gui.Ui;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

public final class ContractMenu extends Menu {
    public enum View { BOARD, MINE, DETAIL, HELP }

    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};
    private final KSPlugin plugin;
    private View view;
    private int page;
    private Contract detail;

    public ContractMenu(KSPlugin plugin, Player viewer, View view) {
        super(viewer, 6, Fmt.GOLD + "<b>✦ Доска контрактов ✦</b>");
        this.plugin = plugin;
        this.view = view;
    }

    private ContractService cs() { return plugin.contracts(); }

    private void go(View v) { KS.click(viewer); view = v; page = 0; refresh(); }

    @Override
    protected void render() {
        frame();
        switch (view) {
            case BOARD -> list(cs().board(), "Открытые контракты");
            case MINE -> list(cs().mine(viewer.getUniqueId()), "Мои контракты");
            case DETAIL -> detail();
            case HELP -> help();
        }
        if (view != View.DETAIL) {
            set(47, tab(Material.OAK_SIGN, "Доска", view == View.BOARD), e -> go(View.BOARD));
            set(48, tab(Material.CHEST, "Мои контракты", view == View.MINE), e -> go(View.MINE));
            set(50, tab(Material.WRITABLE_BOOK, "Создать контракт", view == View.HELP), e -> go(View.HELP));
            back(45, () -> plugin.menus().main(viewer));
            close(53);
        }
    }

    private ItemStack tab(Material m, String name, boolean sel) {
        ItemStack it = Ui.item(m, (sel ? Fmt.GOLD + "<b>" : Fmt.LIGHT) + name, sel ? Fmt.GOLD + "● Открыто" : Ui.click("Открыть"));
        return sel ? Ui.glow(it) : it;
    }

    private void list(List<Contract> list, String title) {
        set(4, Ui.item(Material.OAK_SIGN, Fmt.GOLD + "<b>" + title + "</b>",
                Fmt.GRAY + "Награда заказчика удерживается плагином",
                Fmt.GRAY + "и выплачивается только за выполнение.",
                Ui.kv("Всего", String.valueOf(list.size()))));
        if (list.isEmpty()) set(22, Ui.item(Material.GRAY_DYE, Fmt.GRAY + "Здесь пока пусто"));
        int from = page * SLOTS.length;
        for (int i = 0; i < SLOTS.length && from + i < list.size(); i++) {
            Contract c = list.get(from + i);
            set(SLOTS[i], item(c, true), e -> { KS.click(viewer); detail = c; view = View.DETAIL; refresh(); });
        }
        if (page > 0) set(46, Ui.item(Material.SPECTRAL_ARROW, Fmt.GOLD + "← Назад"), e -> { page--; refresh(); });
        if (from + SLOTS.length < list.size()) set(52, Ui.item(Material.SPECTRAL_ARROW, Fmt.GOLD + "Вперёд →"), e -> { page++; refresh(); });
    }

    private ItemStack item(Contract c, boolean hint) {
        List<String> lore = new ArrayList<>();
        lore.add(Ui.kv("Тип", c.type.label));
        if (c.type.items) lore.add(Ui.kv("Нужно", Fmt.material(c.material.name()) + " ×" + c.amount));
        lore.add(Ui.kv("Награда", Fmt.GOLD + Fmt.kry(c.reward)));
        lore.add(Ui.kv("Заказчик", Fmt.esc(c.creatorName)));
        if (c.executorName != null) lore.add(Ui.kv("Исполнитель", Fmt.esc(c.executorName)));
        lore.add(Ui.kv("Статус", c.status.label + (c.status == Contract.Status.COMPLETED && c.type.items && !c.collected ? " (предметы ждут заказчика)" : "")));
        if (c.status == Contract.Status.OPEN) lore.add(Ui.kv("Истекает", Fmt.dateTime(c.expires, plugin.periods().zone())));
        if (hint) { lore.add(""); lore.add(Ui.click("Подробнее")); }
        Material icon = c.type.items && c.material != null ? c.material : c.type.icon;
        return Ui.item(icon, Fmt.LIGHT + "#" + c.id + " " + Fmt.GOLD + Fmt.esc(c.title), lore);
    }

    private void detail() {
        Contract c = detail == null ? null : cs().get(detail.id);
        if (c == null) {
            set(22, Ui.item(Material.BARRIER, Fmt.RED + "Контракт закрыт"));
            back(45, () -> go(View.BOARD));
            return;
        }
        set(13, Ui.glow(item(c, false)));
        boolean creator = viewer.getUniqueId().equals(c.creator);
        boolean executor = viewer.getUniqueId().equals(c.executor);
        if (c.status == Contract.Status.OPEN && !creator) {
            set(30, Ui.item(Material.LIME_CONCRETE, Fmt.GREEN + "<b>Взять контракт</b>", Fmt.GRAY + "Контракт закрепится за тобой.", "", Ui.click("Взять")),
                    e -> { cs().accept(viewer, c); later(); });
        }
        if (c.status == Contract.Status.OPEN && creator) {
            set(32, Ui.item(Material.RED_CONCRETE, Fmt.RED + "<b>Отменить контракт</b>", Fmt.GRAY + "Награда вернётся тебе.", "", Ui.click("Отменить")),
                    e -> { cs().cancel(viewer, c); later(); });
        }
        if (c.status == Contract.Status.ACCEPTED && executor) {
            if (c.type.items) {
                int have = ContractService.countPlain(viewer.getInventory(), c.material);
                set(30, Ui.item(Material.HOPPER, Fmt.GREEN + "<b>Сдать предметы</b>",
                        Ui.kv("Нужно", c.amount + " шт."), Ui.kv("У тебя", have + " шт."),
                        Fmt.GRAY + "Подходят обычные предметы без", Fmt.GRAY + "зачарований, названий и повреждений.",
                        "", have >= c.amount ? Ui.click("Сдать и получить " + Fmt.kry(c.reward)) : Fmt.RED + "Не хватает предметов"),
                        e -> { cs().deliver(viewer, c); later(); });
            } else {
                set(30, Ui.item(Material.BRICKS, Fmt.GREEN + "<b>Сообщить о выполнении</b>", Fmt.GRAY + "Заказчик проверит постройку.", "", Ui.click("Сообщить")),
                        e -> { cs().submit(viewer, c); later(); });
                set(31, Ui.item(Material.BELL, Fmt.GOLD + "Открыть спор", Fmt.GRAY + "Если заказчик не принимает", Fmt.GRAY + "честно выполненную работу.", "", Ui.click("Открыть спор")),
                        e -> { cs().dispute(viewer, c); later(); });
            }
            set(32, Ui.item(Material.OAK_DOOR, Fmt.RED + "Отказаться", Fmt.GRAY + "Контракт вернётся на доску.", "", Ui.click("Отказаться")),
                    e -> { cs().abandon(viewer, c); later(); });
        }
        if (c.status == Contract.Status.SUBMITTED) {
            if (creator) {
                set(30, Ui.item(Material.EMERALD_BLOCK, Fmt.GREEN + "<b>Принять и оплатить</b>", Fmt.GRAY + "Исполнитель получит " + Fmt.kry(c.reward), "", Ui.click("Подтвердить")),
                        e -> { cs().confirm(viewer, c); later(); });
                set(32, Ui.item(Material.REDSTONE_BLOCK, Fmt.RED + "Не принять", Fmt.GRAY + "Вернуть контракт в работу.", "", Ui.click("Вернуть")),
                        e -> { cs().reject(viewer, c); later(); });
            }
            if (executor || creator) {
                set(31, Ui.item(Material.BELL, Fmt.GOLD + "Открыть спор", Fmt.GRAY + "Решит администрация.", "", Ui.click("Открыть спор")),
                        e -> { cs().dispute(viewer, c); later(); });
            }
        }
        if (c.status == Contract.Status.COMPLETED && creator && c.type.items && !c.collected) {
            set(31, Ui.glow(Ui.item(Material.CHEST, Fmt.GREEN + "<b>Забрать предметы</b>", Ui.kv("Получишь", Fmt.material(c.material.name()) + " ×" + c.amount), "", Ui.click("Забрать"))),
                    e -> { cs().collect(viewer, c); later(); });
        }
        if (c.status == Contract.Status.DISPUTED) {
            set(31, Ui.item(Material.CLOCK, Fmt.GOLD + "Спор рассматривается", Fmt.GRAY + "Администрация решит, кому достанется награда."));
        }
        back(45, () -> go(View.BOARD));
        close(53);
    }

    private void later() {
        KS.later(10, () -> { if (viewer.isOnline() && viewer.getOpenInventory().getTopInventory().getHolder(false) == this) refresh(); });
    }

    private void help() {
        long min = plugin.getConfig().getLong("contracts.min-reward", 10);
        set(20, Ui.item(Material.IRON_PICKAXE, Fmt.GOLD + "Добыть ресурсы",
                Fmt.GRAY + "Возьми нужный предмет в руку и напиши:", Fmt.LIGHT + "/contract gather <кол-во> <награда>",
                Fmt.GRAY + "Пример: " + Fmt.LIGHT + "/contract gather 64 500"), e -> suggest("/contract gather "));
        set(21, Ui.item(Material.CHEST_MINECART, Fmt.GOLD + "Доставить предметы",
                Fmt.GRAY + "Предмет в руке, затем:", Fmt.LIGHT + "/contract deliver <кол-во> <награда>"), e -> suggest("/contract deliver "));
        set(23, Ui.item(Material.SPYGLASS, Fmt.GOLD + "Найти редкий предмет",
                Fmt.GRAY + "Предмет в руке, затем:", Fmt.LIGHT + "/contract find <кол-во> <награда>"), e -> suggest("/contract find "));
        set(24, Ui.item(Material.BRICKS, Fmt.GOLD + "Построить сооружение",
                Fmt.LIGHT + "/contract build <награда> <описание>",
                Fmt.GRAY + "Оплата — после твоего подтверждения.", Fmt.GRAY + "Спор решает администрация."), e -> suggest("/contract build "));
        set(31, Ui.item(Material.SHIELD, Fmt.GOLD + "Защита от мошенничества",
                Fmt.GRAY + "• Награда списывается сразу и хранится до выполнения",
                Fmt.GRAY + "• Предметы плагин проверяет и забирает сам",
                Fmt.GRAY + "• Выплата и возврат — строго один раз",
                Fmt.GRAY + "• Не взят за " + plugin.getConfig().getLong("contracts.expire-days", 7) + " дн. — деньги возвращаются",
                Fmt.GRAY + "• Минимальная награда: " + Fmt.kry(min)));
    }

    private void suggest(String cmd) {
        viewer.closeInventory();
        viewer.sendMessage(Fmt.msg(Fmt.GRAY + "Команда: " + Fmt.GOLD + "<click:suggest_command:'" + cmd + "'>" + cmd + "…</click>"));
    }
}
