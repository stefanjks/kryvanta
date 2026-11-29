package net.kryvanta.kcore.hook;

import java.lang.reflect.Method;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Essentials остаётся системой банов, мутов, тюрьмы и vanish. Отсюда только чтение статусов
 * и снятие vanish при выходе со смены. Без зависимости при сборке.
 */
public final class EssentialsBridge {
    private Plugin ess;
    private Method userByUuid, userByPlayer;

    public boolean available() {
        if (ess == null || !ess.isEnabled()) {
            ess = Bukkit.getPluginManager().getPlugin("Essentials");
            if (ess == null || !ess.isEnabled()) return false;
            try {
                userByUuid = ess.getClass().getMethod("getUser", UUID.class);
                userByPlayer = ess.getClass().getMethod("getUser", Player.class);
            } catch (Throwable t) {
                ess = null;
                return false;
            }
        }
        return true;
    }

    private Object user(UUID uuid) {
        if (!available()) return null;
        try {
            Player p = Bukkit.getPlayer(uuid);
            return p != null ? userByPlayer.invoke(ess, p) : userByUuid.invoke(ess, uuid);
        } catch (Throwable t) {
            return null;
        }
    }

    private boolean flag(UUID uuid, String method) {
        Object u = user(uuid);
        if (u == null) return false;
        try {
            return (boolean) u.getClass().getMethod(method).invoke(u);
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean isMuted(UUID uuid) {
        return flag(uuid, "isMuted");
    }

    public boolean isJailed(UUID uuid) {
        return flag(uuid, "isJailed");
    }

    public boolean isVanished(UUID uuid) {
        return flag(uuid, "isVanished");
    }

    public void setVanished(Player p, boolean v) {
        Object u = user(p.getUniqueId());
        if (u == null) return;
        try {
            u.getClass().getMethod("setVanished", boolean.class).invoke(u, v);
        } catch (Throwable ignored) {
        }
    }

    public long muteTimeout(UUID uuid) {
        Object u = user(uuid);
        if (u == null) return 0;
        try {
            return (long) u.getClass().getMethod("getMuteTimeout").invoke(u);
        } catch (Throwable t) {
            return 0;
        }
    }
}
