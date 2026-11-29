package net.kryvanta.kcore.guard;

import java.io.File;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import net.kryvanta.kcore.role.Role;
import org.bukkit.command.Command;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/** Правила commands.yml: какая должность нужна для какой команды. */
public final class CommandRules {
    public record Rule(String key, Role role, Set<Role> roles, boolean work, String punish, int target, String special) {
        /** Подходит ли должность под правило (без учёта смены). */
        public boolean allows(Role r) {
            if (r == null) return false;
            if (r == Role.OWNER) return true;
            if (!roles.isEmpty()) {
                for (Role need : roles) if (r.covers(need)) return true;
                return false;
            }
            return role == null || r.covers(role);
        }

        public String needText() {
            if (!roles.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (Role x : roles) sb.append(sb.length() > 0 ? " или " : "").append(x.upper());
                return sb.toString();
            }
            return role == null ? "персонал" : role.upper();
        }
    }

    private final Map<String, Rule> byName = new HashMap<>();
    private final Map<String, Rule> byLabel = new HashMap<>();
    public Role gmSpectator = Role.MODERATOR, gmOther = Role.OWNER, gmOthers = Role.OWNER;

    public void load(File file, Logger log) {
        byName.clear();
        byLabel.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        read(y.getConfigurationSection("commands"), byName, log);
        read(y.getConfigurationSection("labels"), byLabel, log);
        gmSpectator = role(y.getString("gamemode.spectator-role"), Role.MODERATOR);
        gmOther = role(y.getString("gamemode.other-modes-role"), Role.OWNER);
        gmOthers = role(y.getString("gamemode.others-role"), Role.OWNER);
        log.info("Command Permission Manager: правил команд " + byName.size() + ", алиасов " + byLabel.size());
    }

    private static Role role(String s, Role def) {
        Role r = Role.parse(s);
        return r == null ? def : r;
    }

    private static void read(ConfigurationSection sec, Map<String, Rule> into, Logger log) {
        if (sec == null) return;
        for (String key : sec.getKeys(false)) {
            ConfigurationSection s = sec.getConfigurationSection(key);
            if (s == null) continue;
            Role role = Role.parse(s.getString("role"));
            Set<Role> roles = EnumSet.noneOf(Role.class);
            for (String x : s.getStringList("roles")) {
                Role r = Role.parse(x);
                if (r != null) roles.add(r);
            }
            String special = s.getString("special");
            if (role == null && roles.isEmpty() && special == null) {
                log.warning("commands.yml: у «" + key + "» не указана должность — правило пропущено");
                continue;
            }
            into.put(key.toLowerCase(Locale.ROOT), new Rule(key.toLowerCase(Locale.ROOT), role, roles, s.getBoolean("work", true),
                    s.getString("punish"), s.getInt("target", -1), special));
        }
    }

    public static String strip(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        int i = l.indexOf(':');
        return i >= 0 ? l.substring(i + 1) : l;
    }

    /** Правило для введённой команды: сначала по названию (алиасы со своим смыслом), потом по настоящему имени. */
    public Rule find(Command cmd, String label) {
        Rule r = byLabel.get(strip(label));
        if (r != null) return r;
        if (cmd != null) {
            r = byName.get(cmd.getName().toLowerCase(Locale.ROOT));
            if (r != null) return r;
        }
        return byName.get(strip(label));
    }

    public boolean hasName(String name) {
        return byName.containsKey(name.toLowerCase(Locale.ROOT));
    }

    public boolean hasLabel(String label) {
        return byLabel.containsKey(strip(label));
    }

    public Map<String, Rule> rules() {
        return byName;
    }

    public Map<String, Rule> labels() {
        return byLabel;
    }
}
