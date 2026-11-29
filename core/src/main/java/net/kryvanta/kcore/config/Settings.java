package net.kryvanta.kcore.config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import net.kryvanta.kcore.role.Role;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/** Настройки config.yml. Перечитываются /kcore reload. */
public final class Settings {
    private final JavaPlugin plugin;
    private FileConfiguration cfg;

    public ZoneId zone = ZoneId.of("Europe/Moscow");
    public final Map<Role, List<String>> roleGroups = new EnumMap<>(Role.class);
    public final Map<Role, String> workPrefix = new EnumMap<>(Role.class);

    public Settings(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /** Загружает config.yml; конфиг KryvantaCore 1.2.0 переносится в формат 2.0 (старый файл сохраняется рядом). */
    public void load() {
        File file = new File(plugin.getDataFolder(), "config.yml");
        if (file.exists()) {
            YamlConfiguration existing = YamlConfiguration.loadConfiguration(file);
            if (existing.getInt("config-version", 0) < 2) migrateFrom12(file, existing, plugin.getLogger());
        }
        plugin.saveDefaultConfig();
        plugin.reloadConfig();
        cfg = plugin.getConfig();
        cfg.options().copyDefaults(true);
        plugin.saveConfig();

        try {
            zone = ZoneId.of(cfg.getString("timezone", "Europe/Moscow"));
        } catch (Exception e) {
            plugin.getLogger().warning("Неизвестный часовой пояс timezone, использую Europe/Moscow");
            zone = ZoneId.of("Europe/Moscow");
        }
        roleGroups.clear();
        workPrefix.clear();
        for (Role r : Role.values()) {
            List<String> groups = cfg.getStringList("roles." + r.key + ".groups");
            if (groups.isEmpty()) groups = List.of(r.key);
            List<String> lower = new ArrayList<>();
            for (String g : groups) lower.add(g.toLowerCase(Locale.ROOT));
            roleGroups.put(r, lower);
            workPrefix.put(r, cfg.getString("roles." + r.key + ".work-prefix", r.color + "&l[" + r.upper() + " WORK] &r"));
        }
    }

    /**
     * Перенос config.yml KryvantaCore 1.2.0: группы, лимиты жалоб, варны, freeze и причины.
     * Старый файл остаётся как config-1.2.0.yml — его функции (античит, worldlock, timber) в 2.0 не входят.
     */
    private void migrateFrom12(File file, YamlConfiguration old, Logger log) {
        try {
            File backup = new File(plugin.getDataFolder(), "config-1.2.0.yml");
            Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
            Files.delete(file.toPath());
            plugin.saveDefaultConfig();
            YamlConfiguration fresh = YamlConfiguration.loadConfiguration(file);
            String[][] groups = {{"helper", "helper"}, {"moderator", "moderator"}, {"admin", "admin"}, {"owner", "owner"}};
            for (String[] g : groups) {
                String v = old.getString("groups." + g[0]);
                if (v != null && !v.isBlank()) fresh.set("roles." + g[1] + ".groups", List.of(v));
            }
            for (String key : new String[]{"cooldown-seconds", "max-per-hour", "max-per-day", "duplicate-window-minutes",
                    "max-description", "max-rejected", "rejected-window-days"}) {
                if (old.contains("reports." + key)) fresh.set("reports." + key, old.get("reports." + key));
            }
            if (old.contains("warns.expire-days")) fresh.set("warns.expire-days", old.getInt("warns.expire-days"));
            if (old.contains("warns.notify-at")) fresh.set("warns.notify-at", old.getInt("warns.notify-at"));
            List<String> freeze = old.getStringList("freeze.allowed-commands");
            if (!freeze.isEmpty()) {
                List<String> merged = new ArrayList<>(freeze);
                for (String s : List.of("login", "l")) if (!merged.contains(s)) merged.add(s);
                fresh.set("freeze.allowed-commands", merged);
            }
            ConfigurationSection reasons = old.getConfigurationSection("reasons");
            if (reasons != null) {
                for (String k : reasons.getKeys(false)) {
                    List<String> l = reasons.getStringList(k);
                    if (!l.isEmpty()) fresh.set("reasons." + k, l);
                }
            }
            fresh.save(file);
            log.info("config.yml KryvantaCore 1.2.0 перенесён в формат 2.0. Старый файл: config-1.2.0.yml");
        } catch (IOException e) {
            log.severe("Не удалось перенести config.yml 1.2.0: " + e.getMessage());
        }
    }

    public FileConfiguration raw() {
        return cfg;
    }

    public boolean bool(String path, boolean def) {
        return cfg.getBoolean(path, def);
    }

    public int i(String path, int def) {
        return cfg.getInt(path, def);
    }

    public String s(String path, String def) {
        return cfg.getString(path, def);
    }

    public List<String> list(String path) {
        return cfg.getStringList(path);
    }

    public void set(String path, Object value) {
        cfg.set(path, value);
        plugin.saveConfig();
    }
}
