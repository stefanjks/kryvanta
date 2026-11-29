package net.kryvanta.kcore.util;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/** Цвета, длительности и даты. Всё на русском, время хранится в UTC, показывается в часовом поясе сервера. */
public final class Text {
    private Text() {}

    private static final LegacyComponentSerializer SECTION = LegacyComponentSerializer.builder()
            .character('§').hexColors().useUnusualXRepeatedCharacterHexFormat().build();
    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");

    /** &-коды и &#RRGGBB → §-коды. */
    public static String color(String s) {
        if (s == null) return "";
        Matcher m = HEX.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            StringBuilder rep = new StringBuilder("§x");
            for (char c : m.group(1).toCharArray()) rep.append('§').append(c);
            m.appendReplacement(out, Matcher.quoteReplacement(rep.toString()));
        }
        m.appendTail(out);
        char[] b = out.toString().toCharArray();
        for (int i = 0; i < b.length - 1; i++) {
            if (b[i] == '&' && "0123456789AaBbCcDdEeFfKkLlMmNnOoRrXx".indexOf(b[i + 1]) > -1) {
                b[i] = '§';
                b[i + 1] = Character.toLowerCase(b[i + 1]);
            }
        }
        return new String(b);
    }

    /** Строка с цветами → компонент без курсива (для предметов меню). */
    public static Component c(String s) {
        return SECTION.deserialize(color(s)).decoration(TextDecoration.ITALIC, false);
    }

    public static List<Component> lines(List<String> lines) {
        List<Component> out = new ArrayList<>(lines.size());
        for (String l : lines) out.add(c(l));
        return out;
    }

    public static String plain(Component c) {
        return c == null ? "" : PlainTextComponentSerializer.plainText().serialize(c);
    }

    public static String strip(String s) {
        return s == null ? "" : s.replaceAll("§[0-9a-fk-orx]", "").replaceAll("&[0-9a-fk-orx]", "");
    }

    // ---------------------------------------------------------------- длительности

    private static String plural(long n, String one, String few, String many) {
        long a = Math.abs(n) % 100, b = a % 10;
        if (a > 10 && a < 20) return many;
        if (b > 1 && b < 5) return few;
        if (b == 1) return one;
        return many;
    }

    /** 9 300 000 мс → «2 часа 35 минут». */
    public static String duration(long ms) {
        if (ms < 0) ms = 0;
        long totalMin = ms / 60_000;
        long d = totalMin / (60 * 24), h = (totalMin / 60) % 24, m = totalMin % 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) sb.append(d).append(' ').append(plural(d, "день", "дня", "дней"));
        if (h > 0) sb.append(sb.length() > 0 ? " " : "").append(h).append(' ').append(plural(h, "час", "часа", "часов"));
        if (m > 0 || sb.length() == 0) {
            if (ms < 60_000 && sb.length() == 0) {
                long s = ms / 1000;
                return s + " " + plural(s, "секунда", "секунды", "секунд");
            }
            sb.append(sb.length() > 0 ? " " : "").append(m).append(' ').append(plural(m, "минута", "минуты", "минут"));
        }
        return sb.toString();
    }

    /** Коротко: «2ч 35м». */
    public static String shortDuration(long ms) {
        if (ms < 0) ms = 0;
        long totalMin = ms / 60_000;
        long h = totalMin / 60, m = totalMin % 60;
        if (h == 0) return m + "м";
        return h + "ч " + m + "м";
    }

    private static final Pattern DUR = Pattern.compile("(\\d+)\\s*(mo|y|w|d|h|m|s|г|мес|н|д|ч|м|с)", Pattern.CASE_INSENSITIVE);

    /** «1d2h», «30m», «10м», «1h30m» → миллисекунды; -1 если это не длительность. */
    public static long parseDuration(String s) {
        if (s == null || s.isBlank()) return -1;
        String t = s.trim().toLowerCase(Locale.ROOT);
        Matcher m = DUR.matcher(t);
        long total = 0;
        int pos = 0;
        boolean any = false;
        while (m.find()) {
            if (m.start() != pos) return -1;
            pos = m.end();
            long n = Long.parseLong(m.group(1));
            total += n * switch (m.group(2)) {
                case "y", "г" -> 365L * 86_400_000L;
                case "mo", "мес" -> 30L * 86_400_000L;
                case "w", "н" -> 7L * 86_400_000L;
                case "d", "д" -> 86_400_000L;
                case "h", "ч" -> 3_600_000L;
                case "m", "м" -> 60_000L;
                default -> 1000L;
            };
            any = true;
        }
        return any && pos == t.length() ? total : -1;
    }

    // ---------------------------------------------------------------- время

    public static String dateTime(long utcMs, ZoneId zone) {
        return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(zone).format(Instant.ofEpochMilli(utcMs));
    }

    public static String date(long utcMs, ZoneId zone) {
        return DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(zone).format(Instant.ofEpochMilli(utcMs));
    }

    public static String time(long utcMs, ZoneId zone) {
        return DateTimeFormatter.ofPattern("HH:mm").withZone(zone).format(Instant.ofEpochMilli(utcMs));
    }

    /** Маска IP: 89.149.*.* */
    public static String maskIp(String ip) {
        if (ip == null || ip.isBlank()) return "—";
        String[] p = ip.split("\\.");
        if (p.length == 4) return p[0] + "." + p[1] + ".*.*";
        int i = ip.indexOf(':', ip.indexOf(':') + 1);
        return i > 0 ? ip.substring(0, i) + ":*" : "*";
    }

    public static String cut(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, Math.max(0, max - 1)) + "…";
    }

    /** Разбивает длинный текст на строки для lore. */
    public static List<String> wrap(String text, int width, String prefix) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) return out;
        StringBuilder line = new StringBuilder();
        for (String w : text.split("\\s+")) {
            if (line.length() + w.length() + 1 > width && line.length() > 0) {
                out.add(prefix + line);
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(w);
        }
        if (line.length() > 0) out.add(prefix + line);
        return out;
    }

    public static String join(String[] args, int from) {
        if (args == null || from >= args.length) return "";
        return String.join(" ", java.util.Arrays.copyOfRange(args, from, args.length)).trim();
    }
}
