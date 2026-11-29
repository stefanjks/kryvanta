package net.kryvanta.kcore.hook;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Logger;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Рабочий префикс через API TAB (без зависимости при сборке).
 * TAB по-прежнему сам рисует таб: в обычном состоянии префикс = %luckperms_prefix% из groups.yml.
 * На смене ставится временный префикс, при выходе — сбрасывается (null), и TAB возвращает свой.
 * Группы LuckPerms не меняются.
 */
public final class TabBridge {
    private final Logger log;
    private boolean ok;
    private Method getInstance, getPlayer, getFormat, getTags, formatSet, tagSet;

    public TabBridge(Logger log) {
        this.log = log;
        try {
            Class<?> api = Class.forName("me.neznamy.tab.api.TabAPI");
            Class<?> tp = Class.forName("me.neznamy.tab.api.TabPlayer");
            getInstance = api.getMethod("getInstance");
            getPlayer = api.getMethod("getPlayer", UUID.class);
            getFormat = api.getMethod("getTabListFormatManager");
            getTags = api.getMethod("getNameTagManager");
            formatSet = Class.forName("me.neznamy.tab.api.tablist.TabListFormatManager").getMethod("setPrefix", tp, String.class);
            tagSet = Class.forName("me.neznamy.tab.api.nametag.NameTagManager").getMethod("setPrefix", tp, String.class);
            ok = true;
        } catch (Throwable t) {
            ok = false;
        }
    }

    public boolean available() {
        return ok && Bukkit.getPluginManager().isPluginEnabled("TAB");
    }

    /** prefix = null → вернуть префикс из конфигурации TAB. true — если TAB принял. */
    public boolean setPrefix(Player p, String prefix) {
        if (!available()) return false;
        try {
            Object api = getInstance.invoke(null);
            Object tp = getPlayer.invoke(api, p.getUniqueId());
            if (tp == null) return false;
            String v = prefix == null ? null : prefix.replace('§', '&');
            Object fmt = getFormat.invoke(api);
            if (fmt != null) formatSet.invoke(fmt, tp, v);
            Object tags = getTags.invoke(api);
            if (tags != null) tagSet.invoke(tags, tp, v);
            return true;
        } catch (Throwable t) {
            log.warning("TAB: не удалось поставить префикс " + p.getName() + ": " + t);
            return false;
        }
    }

    /** Запасной вариант без TAB: имя в списке игроков. */
    public static void playerListFallback(Player p, String prefix) {
        if (prefix == null) p.playerListName(null);
        else p.playerListName(Text.c(prefix + p.getName()));
    }
}
