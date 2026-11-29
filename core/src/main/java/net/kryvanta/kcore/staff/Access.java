package net.kryvanta.kcore.staff;

import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.guard.CommandGuard;
import net.kryvanta.kcore.menu.Menu;
import net.kryvanta.kcore.role.Role;
import org.bukkit.entity.Player;

/**
 * Проверка доступа к функциям KRYVANTA CORE (команды и кнопки меню):
 * должность + право LuckPerms + рабочий режим + отсутствие блокировки.
 */
public final class Access {
    private final KryvantaCore plugin;

    public Access(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    /** null — доступ есть, иначе текст причины. */
    public String problem(Player p, Menu.Req req) {
        if (req == null || req == Menu.Req.NONE) return null;
        Role role = plugin.roles().role(p);
        if (req.role() != null || !req.anyOf().isEmpty()) {
            if (role == null) return CommandGuard.noAccess(need(req));
            boolean ok = role == Role.OWNER;
            if (!ok && req.role() != null) ok = role.covers(req.role());
            if (!ok) for (Role r : req.anyOf()) if (role.covers(r)) ok = true;
            if (!ok) return CommandGuard.noAccess(need(req));
        }
        if (role != null && plugin.admin().isBlocked(p.getUniqueId())) return "&cВаш доступ персонала заблокирован.";
        if (req.perm() != null && role != Role.OWNER && !p.hasPermission(req.perm())) {
            return "&cНет права &7" + req.perm() + "&c в LuckPerms.";
        }
        if (req.work() && !plugin.staff().isWorking(p)) {
            if (role == Role.OWNER && !plugin.settings().bool("staff-mode.owner-requires-work", true)) return null;
            return CommandGuard.noWork();
        }
        return null;
    }

    private static String need(Menu.Req req) {
        if (req.role() != null) return req.role().upper();
        StringBuilder sb = new StringBuilder();
        for (Role r : req.anyOf()) sb.append(sb.length() > 0 ? " или " : "").append(r.upper());
        return sb.toString();
    }

    public boolean can(Player p, Menu.Req req) {
        return problem(p, req) == null;
    }
}
