package net.kryvanta.kcore.menu;

import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.staff.StaffSession;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;

/** Клики по меню: всё отменяется, действие выполняется только после повторной проверки доступа. */
public final class MenuListener implements Listener {
    private final KryvantaCore plugin;

    public MenuListener(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getView().getTopInventory()) return;
        if (!p.getUniqueId().equals(menu.viewer)) {
            p.closeInventory();
            return;
        }
        if (menu.needsWork) {
            StaffSession s = plugin.staff().session(p.getUniqueId());
            boolean ownerFree = plugin.roles().role(p) == net.kryvanta.kcore.role.Role.OWNER
                    && !plugin.settings().bool("staff-mode.owner-requires-work", true);
            if (!ownerFree && (s == null || menu.nonce == null || !menu.nonce.equals(s.nonce))) {
                p.closeInventory();
                p.sendMessage(Text.color("&cМеню устарело: рабочий режим выключен. &7/work"));
                return;
            }
        }
        Menu.Button b = menu.buttons.get(e.getRawSlot());
        if (b == null) return;
        String problem = plugin.access().problem(p, b.req());
        if (problem != null) {
            p.sendMessage(Text.color(problem));
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6f, 1f);
            return;
        }
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
        try {
            b.action().run(p, e.getClick());
        } catch (Throwable t) {
            plugin.getLogger().warning("Ошибка в меню: " + t);
            p.sendMessage(Text.color("&cОшибка меню, подробности в консоли."));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMove(InventoryMoveItemEvent e) {
        if (e.getDestination().getHolder() instanceof Menu || e.getSource().getHolder() instanceof Menu) e.setCancelled(true);
    }

    /** Закрыть меню KRYVANTA у всех (выключение плагина). */
    public static void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu) p.closeInventory();
        }
    }
}
