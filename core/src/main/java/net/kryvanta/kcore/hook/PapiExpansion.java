package net.kryvanta.kcore.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.staff.StaffSession;
import net.kryvanta.kcore.util.Text;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * %kcore_work% — true/false, %kcore_role% — должность, %kcore_work_prefix% — рабочий префикс (пусто вне смены),
 * %kcore_prefix% — рабочий префикс на смене, иначе префикс LuckPerms, %kcore_worktime% — длительность текущей смены.
 */
public final class PapiExpansion extends PlaceholderExpansion {
    private final KryvantaCore plugin;

    public PapiExpansion(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "kcore";
    }

    @Override
    public String getAuthor() {
        return "KRYVANTA";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer op, String params) {
        if (op == null) return "";
        Player p = op.getPlayer();
        StaffSession s = plugin.staff().session(op.getUniqueId());
        Role r = p != null ? plugin.roles().role(p) : plugin.roles().role(op.getUniqueId());
        return switch (params.toLowerCase()) {
            case "work" -> s != null ? "true" : "false";
            case "role" -> r == null ? "" : r.title;
            case "role_ru" -> r == null ? "" : r.ru;
            case "work_prefix" -> s == null ? "" : Text.color(plugin.settings().workPrefix.get(s.role));
            case "prefix" -> s != null ? Text.color(plugin.settings().workPrefix.get(s.role))
                    : (p != null && plugin.roles().lp() != null ? Text.color(plugin.roles().lp().prefix(p)) : "");
            case "worktime" -> s == null ? "" : Text.shortDuration(s.length());
            default -> null;
        };
    }
}
