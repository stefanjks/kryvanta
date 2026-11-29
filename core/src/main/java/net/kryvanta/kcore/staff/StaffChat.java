package net.kryvanta.kcore.staff;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/** Staff-чат: /staffchat (/sc) или режим «всё в staff-чат» из меню. */
public final class StaffChat implements Listener {
    private final KryvantaCore plugin;
    private final Set<UUID> toggled = ConcurrentHashMap.newKeySet();

    public StaffChat(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    public boolean toggled(Player p) {
        return toggled.contains(p.getUniqueId());
    }

    public void toggle(Player p) {
        if (!toggled.remove(p.getUniqueId())) {
            toggled.add(p.getUniqueId());
            p.sendMessage(Text.color("&8[&5Staff&8] &7Режим staff-чата &aвключён&7: всё, что вы пишете, видит только персонал."));
        } else {
            p.sendMessage(Text.color("&8[&5Staff&8] &7Режим staff-чата &cвыключен&7."));
        }
    }

    public void send(String fromName, Role role, String message) {
        String line = Text.color("&8[&5Staff&8] " + (role == null ? "&7" : role.color + role.title + " ") + "&f" + fromName + " &8» &d") + message;
        for (Player p : Bukkit.getOnlinePlayers()) {
            Role r = plugin.roles().role(p);
            if (r != null && (r == Role.OWNER || p.hasPermission("kryvanta.staffchat"))) p.sendMessage(line);
        }
        Bukkit.getConsoleSender().sendMessage(line);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onChat(AsyncChatEvent e) {
        Player p = e.getPlayer();
        if (!toggled.contains(p.getUniqueId())) return;
        e.setCancelled(true);
        String msg = Text.plain(e.message());
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!plugin.staff().isWorking(p) && plugin.roles().role(p) != Role.OWNER) {
                toggled.remove(p.getUniqueId());
                p.sendMessage(Text.color("&cStaff-чат работает на смене. Режим выключен, сообщение не отправлено."));
                return;
            }
            send(p.getName(), plugin.roles().role(p), msg);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        toggled.remove(e.getPlayer().getUniqueId());
    }
}
