package net.kryvanta.survival.hook;

import net.kryvanta.survival.KSPlugin;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.lang.reflect.Method;

/**
 * Подключение к NuVotifier/Votifier без жёсткой зависимости: событие
 * com.vexsoftware.votifier.model.VotifierEvent слушается через рефлексию.
 * Если плагин Votifier не установлен — просто ничего не происходит.
 */
public final class VotifierHook implements Listener {
    private VotifierHook() {}

    @SuppressWarnings("unchecked")
    public static boolean tryHook(KSPlugin plugin) {
        if (Bukkit.getPluginManager().getPlugin("Votifier") == null && Bukkit.getPluginManager().getPlugin("NuVotifier") == null
                && Bukkit.getPluginManager().getPlugin("VotifierPlus") == null) return false;
        Class<? extends Event> evClass;
        try {
            evClass = (Class<? extends Event>) Class.forName("com.vexsoftware.votifier.model.VotifierEvent");
        } catch (ClassNotFoundException e) {
            try {
                evClass = (Class<? extends Event>) Class.forName("com.bencodez.votifierplus.events.VotifierEvent");
            } catch (ClassNotFoundException e2) {
                plugin.getLogger().warning("[Голосование] Votifier найден, но класс события не найден — автопроверка отключена");
                return false;
            }
        }
        final Class<? extends Event> cls = evClass;
        Bukkit.getPluginManager().registerEvent(cls, new VotifierHook(), EventPriority.MONITOR, (listener, event) -> {
            if (!cls.isInstance(event)) return;
            try {
                Object vote = event.getClass().getMethod("getVote").invoke(event);
                String service = str(vote, "getServiceName");
                String user = str(vote, "getUsername");
                String address = str(vote, "getAddress");
                long ts = System.currentTimeMillis();
                plugin.votes().onVotifierVote(service, user, address, ts);
            } catch (Throwable t) {
                plugin.getLogger().warning("[Голосование] Не удалось прочитать голос Votifier: " + t);
            }
        }, plugin, false);
        return true;
    }

    private static String str(Object o, String method) {
        try {
            Method m = o.getClass().getMethod(method);
            Object v = m.invoke(o);
            return v == null ? null : v.toString();
        } catch (Throwable t) {
            return null;
        }
    }
}
