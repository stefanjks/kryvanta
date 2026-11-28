package net.kryvanta.survival.core;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Discord-вебхуки (анонсы и сообщения для администрации). Отправка в отдельном потоке
 * с очередью и паузой между запросами, чтобы не упереться в лимиты Discord.
 * Координаты сюда никогда не передаются — вызывающий код пишет только общий текст.
 */
public final class Discord {
    private record Msg(String url, String json) {}

    private final Logger log;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final ConcurrentLinkedQueue<Msg> queue = new ConcurrentLinkedQueue<>();
    private final ScheduledExecutorService exec = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "KryvantaSurvival-Discord");
        t.setDaemon(true);
        return t;
    });
    private volatile String publicUrl = "";
    private volatile String staffUrl = "";
    private volatile String username = "KRYVANTA";
    private long lastErrorLog;

    public Discord(Logger log) {
        this.log = log;
        exec.scheduleWithFixedDelay(this::drain, 2, 1500, TimeUnit.MILLISECONDS);
    }

    public void configure(String publicUrl, String staffUrl, String username) {
        this.publicUrl = publicUrl == null ? "" : publicUrl.trim();
        this.staffUrl = staffUrl == null ? "" : staffUrl.trim();
        this.username = username == null || username.isBlank() ? "KRYVANTA" : username;
    }

    public boolean enabled() { return !publicUrl.isEmpty(); }

    public void announce(String title, String text, int color) {
        if (!publicUrl.isEmpty()) queue.add(new Msg(publicUrl, embed(title, text, color)));
    }

    public void staff(String title, String text) {
        String url = staffUrl.isEmpty() ? "" : staffUrl;
        if (!url.isEmpty()) queue.add(new Msg(url, embed(title, text, 0xF5C542)));
    }

    private String embed(String title, String text, int color) {
        return "{\"username\":" + q(username) + ",\"allowed_mentions\":{\"parse\":[]},\"embeds\":[{\"title\":" + q(title)
                + ",\"description\":" + q(text) + ",\"color\":" + color + ",\"footer\":{\"text\":\"✦ KRYVANTA ✦ Vanilla Survival\"}}]}";
    }

    static String q(String s) {
        if (s == null) return "\"\"";
        StringBuilder b = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> {}
                case '\t' -> b.append("\\t");
                default -> {
                    if (ch < 0x20) b.append(String.format("\\u%04x", (int) ch));
                    else b.append(ch);
                }
            }
        }
        return b.append('"').toString();
    }

    private void drain() {
        Msg m = queue.poll();
        if (m == null) return;
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(m.url())).timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(m.json())).build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 429) {
                queue.add(m);
            } else if (res.statusCode() >= 300) {
                warn("Discord ответил " + res.statusCode());
            }
        } catch (Exception e) {
            warn("Discord недоступен: " + e.getClass().getSimpleName());
        }
    }

    private void warn(String s) {
        long now = System.currentTimeMillis();
        if (now - lastErrorLog > 600_000) {
            lastErrorLog = now;
            log.warning("[Discord] " + s);
        }
    }

    public void shutdown() { exec.shutdownNow(); }
}
