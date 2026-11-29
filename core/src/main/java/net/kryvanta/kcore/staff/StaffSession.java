package net.kryvanta.kcore.staff;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.kryvanta.kcore.role.Role;
import org.bukkit.GameMode;
import org.bukkit.Location;

/** Текущая рабочая смена. Состояние живёт только на сервере, подделать его из клиента нельзя. */
public final class StaffSession {
    public enum EndReason {
        MANUAL("завершил сам"),
        QUIT("вышел с сервера"),
        SHUTDOWN("остановка сервера"),
        CRASH("сбой или рестарт сервера"),
        FORCED("завершена старшим"),
        BLOCKED("доступ заблокирован"),
        ROLE_CHANGED("сменилась должность");

        public final String ru;

        EndReason(String ru) {
            this.ru = ru;
        }

        public static String ru(String name) {
            try {
                return valueOf(name).ru;
            } catch (Exception e) {
                return name == null ? "идёт" : name;
            }
        }
    }

    private volatile long id = -1;
    public final UUID uuid;
    public final String name;
    public final Role role;
    public final long start;
    /** Ключ меню этой смены: меню, открытые до выхода со смены, после неё не работают. */
    public final String nonce = UUID.randomUUID().toString();
    public final AtomicInteger punishments = new AtomicInteger();
    public final AtomicInteger actions = new AtomicInteger();
    public final AtomicInteger reports = new AtomicInteger();

    // состояние до смены — вернётся при выходе
    public final GameMode gameMode;
    public final boolean allowFlight, flying, vanished;
    public final Location location;

    public StaffSession(UUID uuid, String name, Role role, long start, GameMode gm, boolean allowFlight, boolean flying, boolean vanished, Location loc) {
        this.uuid = uuid;
        this.name = name;
        this.role = role;
        this.start = start;
        this.gameMode = gm;
        this.allowFlight = allowFlight;
        this.flying = flying;
        this.vanished = vanished;
        this.location = loc;
    }

    public long id() {
        return id;
    }

    void id(long id) {
        this.id = id;
    }

    public long length() {
        return System.currentTimeMillis() - start;
    }
}
