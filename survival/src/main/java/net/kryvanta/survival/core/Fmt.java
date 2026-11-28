package net.kryvanta.survival.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Оформление в стиле KRYVANTA: золото + тёмные тона + символ ✦. */
public final class Fmt {
    private Fmt() {}

    public static final MiniMessage MM = MiniMessage.miniMessage();

    public static final String GOLD = "<#F5C542>";
    public static final String LIGHT = "<#FFE3A3>";
    public static final String DARK = "<#4A4A4A>";
    public static final String GRAY = "<#B4B4B4>";
    public static final String RED = "<#FF6B6B>";
    public static final String GREEN = "<#7CFC8A>";
    public static final String AQUA = "<#7FD8FF>";
    public static final String PREFIX = "<#F5C542><b>✦ KRYVANTA</b></#F5C542> <#4A4A4A>»</#4A4A4A> <#E8E8E8>";

    public static Component mm(String s) {
        return MM.deserialize(s);
    }

    /** Текст для предметов: без курсива по умолчанию. */
    public static Component item(String s) {
        return MM.deserialize(s).decoration(TextDecoration.ITALIC, false);
    }

    public static List<Component> lore(List<String> lines) {
        List<Component> out = new ArrayList<>(lines.size());
        for (String l : lines) out.add(item(l));
        return out;
    }

    public static Component msg(String s) {
        return MM.deserialize(PREFIX + s);
    }

    /** Экранирует текст игрока, чтобы нельзя было вставить теги MiniMessage. */
    public static String esc(String raw) {
        if (raw == null) return "";
        return MM.escapeTags(raw);
    }

    public static String num(long n) {
        String s = Long.toString(Math.abs(n));
        StringBuilder b = new StringBuilder();
        int c = 0;
        for (int i = s.length() - 1; i >= 0; i--) {
            b.append(s.charAt(i));
            if (++c % 3 == 0 && i > 0) b.append(' ');
        }
        if (n < 0) b.append('-');
        return b.reverse().toString();
    }

    public static String kry(long n) {
        return num(n) + " KRY";
    }

    public static String bar(long cur, long max, int len) {
        if (max <= 0) max = 1;
        double f = Math.max(0, Math.min(1, (double) cur / max));
        int full = (int) Math.round(f * len);
        StringBuilder b = new StringBuilder(GOLD);
        for (int i = 0; i < full; i++) b.append('▰');
        b.append(DARK);
        for (int i = full; i < len; i++) b.append('▱');
        b.append(' ').append(GRAY).append((int) Math.floor(f * 100)).append('%');
        return b.toString();
    }

    public static String duration(long millis) {
        long totalMin = Math.max(0, millis / 60000);
        long d = totalMin / 1440, h = (totalMin % 1440) / 60, m = totalMin % 60;
        if (d > 0) return d + " д " + h + " ч";
        if (h > 0) return h + " ч " + m + " мин";
        return m + " мин";
    }

    public static String minutes(long totalMin) {
        return duration(totalMin * 60000L);
    }

    public static String date(long epochMillis, ZoneId zone) {
        if (epochMillis <= 0) return "—";
        return DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(zone).format(Instant.ofEpochMilli(epochMillis));
    }

    public static String dateTime(long epochMillis, ZoneId zone) {
        if (epochMillis <= 0) return "—";
        return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(zone).format(Instant.ofEpochMilli(epochMillis));
    }

    /** Человекочитаемое имя материала: DIAMOND_ORE -> Diamond Ore. */
    public static String material(String name) {
        String[] parts = name.toLowerCase().split("_");
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return b.toString();
    }
}
