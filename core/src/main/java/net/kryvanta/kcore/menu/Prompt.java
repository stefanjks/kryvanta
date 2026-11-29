package net.kryvanta.kcore.menu;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/** Ввод текста в чат после кнопки меню (причина, заметка). «отмена» — выйти. Сообщение в общий чат не уходит. */
public final class Prompt implements Listener {
    private record Wait(Consumer<String> then, long until) {}

    private final KryvantaCore plugin;
    private final Map<UUID, Wait> waits = new ConcurrentHashMap<>();

    public Prompt(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    public void ask(Player p, String question, Consumer<String> then) {
        p.closeInventory();
        waits.put(p.getUniqueId(), new Wait(then, System.currentTimeMillis() + 60_000));
        p.sendMessage(Text.color("&8[&6KRYVANTA&8] &e" + question + " &7(напишите в чат, «отмена» — выйти, 60 с)"));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        Wait w = waits.remove(e.getPlayer().getUniqueId());
        if (w == null) return;
        e.setCancelled(true);
        String msg = Text.plain(e.message()).trim();
        if (System.currentTimeMillis() > w.until()) {
            e.getPlayer().sendMessage(Text.color("&cВремя ввода вышло."));
            return;
        }
        if (msg.equalsIgnoreCase("отмена") || msg.equalsIgnoreCase("cancel")) {
            e.getPlayer().sendMessage(Text.color("&7Отменено."));
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> w.then().accept(msg));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        waits.remove(e.getPlayer().getUniqueId());
    }
}
