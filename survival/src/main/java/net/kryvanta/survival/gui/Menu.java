package net.kryvanta.survival.gui;

import net.kryvanta.survival.core.Fmt;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Меню-сундук. Любые клики внутри меню отменяются (MenuListener), поэтому предметы
 * из меню нельзя забрать или продублировать; действия выполняются только через обработчики.
 */
public abstract class Menu implements InventoryHolder {
    protected final Player viewer;
    protected final Inventory inv;
    private final Map<Integer, Consumer<InventoryClickEvent>> handlers = new HashMap<>();

    protected Menu(Player viewer, int rows, String titleMM) {
        this.viewer = viewer;
        this.inv = Bukkit.createInventory(this, rows * 9, Fmt.mm(titleMM));
    }

    @Override
    public @NotNull Inventory getInventory() { return inv; }

    protected abstract void render();

    public void open() {
        refresh();
        viewer.openInventory(inv);
    }

    public void refresh() {
        inv.clear();
        handlers.clear();
        render();
    }

    protected void set(int slot, ItemStack item) {
        if (slot < 0 || slot >= inv.getSize()) return;
        inv.setItem(slot, item);
        handlers.remove(slot);
    }

    protected void set(int slot, ItemStack item, Consumer<InventoryClickEvent> handler) {
        if (slot < 0 || slot >= inv.getSize()) return;
        inv.setItem(slot, item);
        if (handler != null) handlers.put(slot, handler);
    }

    void handle(InventoryClickEvent e) {
        Consumer<InventoryClickEvent> h = handlers.get(e.getRawSlot());
        if (h != null) h.accept(e);
    }

    public void onClose() {}

    public Player viewer() { return viewer; }

    /** Рамка: тёмные стёкла по краям, золотые уголки. */
    protected void frame() {
        int size = inv.getSize();
        int rows = size / 9;
        org.bukkit.inventory.ItemStack dark = Ui.pane(org.bukkit.Material.BLACK_STAINED_GLASS_PANE);
        org.bukkit.inventory.ItemStack gold = Ui.pane(org.bukkit.Material.ORANGE_STAINED_GLASS_PANE);
        for (int i = 0; i < size; i++) {
            int r = i / 9, c = i % 9;
            boolean edge = r == 0 || r == rows - 1 || c == 0 || c == 8;
            if (!edge) continue;
            boolean corner = (r == 0 || r == rows - 1) && (c == 0 || c == 8);
            inv.setItem(i, corner ? gold : dark);
        }
    }

    protected void back(int slot, Runnable action) {
        set(slot, Ui.item(org.bukkit.Material.ARROW, Fmt.GOLD + "← Назад", Fmt.GRAY + "Вернуться в предыдущее меню"), e -> {
            net.kryvanta.survival.core.KS.click(viewer);
            action.run();
        });
    }

    protected void close(int slot) {
        set(slot, Ui.item(org.bukkit.Material.BARRIER, Fmt.RED + "Закрыть"), e -> viewer.closeInventory());
    }
}
