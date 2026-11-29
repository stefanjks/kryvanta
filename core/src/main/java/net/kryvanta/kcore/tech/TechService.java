package net.kryvanta.kcore.tech;

import java.io.File;
import java.io.RandomAccessFile;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

/** Технические данные для меню Tech/TechAdmin: TPS, MSPT, память, плагины, конфигурации, ошибки из лога. */
public final class TechService {
    private final KryvantaCore plugin;

    public TechService(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    public double[] tps() {
        return Bukkit.getTPS();
    }

    public double mspt() {
        return Bukkit.getAverageTickTime();
    }

    public long[] memoryMb() {
        Runtime rt = Runtime.getRuntime();
        long used = (rt.totalMemory() - rt.freeMemory()) / 1_048_576L;
        return new long[]{used, rt.totalMemory() / 1_048_576L, rt.maxMemory() / 1_048_576L};
    }

    public long uptimeMs() {
        return ManagementFactory.getRuntimeMXBean().getUptime();
    }

    public static String tpsColor(double tps) {
        return tps >= 19.5 ? "&a" : tps >= 17 ? "&e" : "&c";
    }

    public List<String> serverLines() {
        List<String> l = new ArrayList<>();
        double[] t = tps();
        l.add("&7TPS (1м/5м/15м): " + tpsColor(t[0]) + String.format("%.1f", Math.min(20, t[0])) + " &8/ " + tpsColor(t[1])
                + String.format("%.1f", Math.min(20, t[1])) + " &8/ " + tpsColor(t[2]) + String.format("%.1f", Math.min(20, t[2])));
        double ms = mspt();
        l.add("&7MSPT: " + (ms < 40 ? "&a" : ms < 50 ? "&e" : "&c") + String.format("%.1f", ms) + " мс");
        long[] m = memoryMb();
        l.add("&7RAM: &f" + m[0] + " &8/ &7" + m[2] + " МБ &8(" + (m[2] == 0 ? 0 : m[0] * 100 / m[2]) + "%)");
        l.add("&7Аптайм: &f" + Text.duration(uptimeMs()));
        l.add("&7Игроков: &f" + Bukkit.getOnlinePlayers().size() + " &8/ " + Bukkit.getMaxPlayers());
        int chunks = 0, entities = 0;
        for (World w : Bukkit.getWorlds()) {
            chunks += w.getLoadedChunks().length;
            entities += w.getEntityCount();
        }
        l.add("&7Миров: &f" + Bukkit.getWorlds().size() + " &8| &7чанков: &f" + chunks + " &8| &7сущностей: &f" + entities);
        l.add("&7Java: &f" + System.getProperty("java.version") + " &8| &7Ядро: &f" + Bukkit.getName() + " " + Bukkit.getMinecraftVersion());
        l.add("&7Потоков: &f" + Thread.activeCount());
        return l;
    }

    /** Плагины: имя → строка состояния (выключен, не хватает зависимостей). */
    public Map<String, String> plugins() {
        Map<String, String> out = new LinkedHashMap<>();
        Plugin[] all = Bukkit.getPluginManager().getPlugins();
        java.util.Arrays.sort(all, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (Plugin p : all) {
            List<String> missing = new ArrayList<>();
            for (String d : p.getPluginMeta().getPluginDependencies()) {
                if (!Bukkit.getPluginManager().isPluginEnabled(d)) missing.add(d);
            }
            String state = (p.isEnabled() ? "&a● " : "&c● ") + "&f" + p.getName() + " &7" + p.getPluginMeta().getVersion()
                    + (missing.isEmpty() ? "" : " &cнет: " + String.join(", ", missing));
            out.put(p.getName(), state);
        }
        return out;
    }

    /** Проверка YAML-конфигов всех плагинов (только файлы верхнего уровня папки плагина). */
    public CompletableFuture<List<String>> checkConfigs() {
        File root = plugin.getDataFolder().getParentFile();
        return CompletableFuture.supplyAsync(() -> {
            List<String> bad = new ArrayList<>();
            int checked = 0;
            File[] dirs = root.listFiles(File::isDirectory);
            if (dirs == null) return bad;
            for (File d : dirs) {
                if (d.getName().startsWith(".")) continue;
                File[] ymls = d.listFiles((dir, n) -> n.endsWith(".yml") || n.endsWith(".yaml"));
                if (ymls == null) continue;
                for (File y : ymls) {
                    if (y.length() > 2_000_000) continue;
                    checked++;
                    try {
                        new YamlConfiguration().load(y);
                    } catch (Exception e) {
                        bad.add("&c" + d.getName() + "/" + y.getName() + " &7— " + Text.cut(String.valueOf(e.getMessage()).replace('\n', ' '), 80));
                    }
                }
            }
            bad.add(0, "&7Проверено файлов: &f" + checked + " &8| &7ошибок: " + (bad.isEmpty() ? "&a0" : "&c" + bad.size()));
            return bad;
        });
    }

    /** Последние строки logs/latest.log (IP скрываются). */
    public CompletableFuture<List<String>> tail(int lines, boolean onlyProblems) {
        File log = new File(Bukkit.getWorldContainer(), "logs/latest.log");
        return CompletableFuture.supplyAsync(() -> {
            List<String> out = new ArrayList<>();
            if (!log.exists()) return out;
            try (RandomAccessFile f = new RandomAccessFile(log, "r")) {
                long len = f.length();
                long from = Math.max(0, len - 512 * 1024);
                f.seek(from);
                byte[] buf = new byte[(int) (len - from)];
                f.readFully(buf);
                String[] all = new String(buf, StandardCharsets.UTF_8).split("\n");
                for (int i = all.length - 1; i >= 0 && out.size() < lines; i--) {
                    String l = all[i].replaceAll("\u001B\\[[0-9;]*m", "").trim();
                    if (l.isEmpty()) continue;
                    if (onlyProblems && !(l.contains("WARN]") || l.contains("ERROR]") || l.contains("Exception") || l.contains("SEVERE"))) continue;
                    l = l.replaceAll("\\b\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\b", "*.*.*.*");
                    out.add(0, l);
                }
            } catch (Exception e) {
                out.add("Не удалось прочитать лог: " + e.getMessage());
            }
            return out;
        });
    }

    /** Состояние интеграций для меню «Диагностика зависимостей». */
    public List<String> dependencies() {
        List<String> l = new ArrayList<>();
        dep(l, "LuckPerms", plugin.roles().luckPerms() ? "должности, контекст kryvanta-work" : "не подключён — запасной режим (OP = Owner)");
        dep(l, "TAB", plugin.tab().available() ? "рабочий префикс через API" : "нет — " + plugin.settings().s("integrations.tab-fallback", "playerlist"));
        dep(l, "PlaceholderAPI", plugin.papiHooked() ? "%kcore_*% зарегистрированы" : "нет");
        dep(l, "Essentials", plugin.essentials().available() ? "баны, муты, тюрьма, vanish" : "нет — команды наказаний недоступны");
        dep(l, "GrimAC", Bukkit.getPluginManager().isPluginEnabled("GrimAC") ? "флаги → журнал и уведомления" : "нет");
        dep(l, "CoreProtect", Bukkit.getPluginManager().isPluginEnabled("CoreProtect") ? "логи блоков (/co под контролем)" : "нет");
        dep(l, "Vault", Bukkit.getPluginManager().isPluginEnabled("Vault") ? "есть" : "нет");
        l.add("&7Под защитой Command Permission Manager: &f" + plugin.guard().wrappedCount() + " &7команд других плагинов");
        l.add("&7Правил команд: &f" + plugin.guard().rules().rules().size() + " &8| &7алиасов: &f" + plugin.guard().rules().labels().size());
        Plugin ss = Bukkit.getPluginManager().getPlugin("StaffSystem");
        if (ss != null && ss.isEnabled()) l.add("&c⚠ StaffSystem включён — конфликт команд /work, /staffmenu, /ownermenu");
        return l;
    }

    private static void dep(List<String> l, String name, String state) {
        boolean on = Bukkit.getPluginManager().isPluginEnabled(name);
        Plugin p = Bukkit.getPluginManager().getPlugin(name);
        l.add((on ? "&a✔ " : "&c✖ ") + "&f" + name + (p != null ? " &8" + p.getPluginMeta().getVersion() : "") + " &7— " + state);
    }
}
