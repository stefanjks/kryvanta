package net.kryvanta.survival.core;

import net.kryvanta.survival.KSPlugin;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Единственная точка работы с деньгами. Сама валюта KRY живёт в EssentialsX Economy
 * (через Vault) — вторую экономику плагин не создаёт.
 *
 * Выплата: сначала в одной транзакции БД проверяется условие (guard) и записывается строка
 * журнала с уникальным ref, только потом деньги зачисляются. Повторная выплата с тем же ref
 * невозможна: UNIQUE(ref) + однопоточная БД.
 */
public final class Eco {
    public enum Result { OK, DUPLICATE, GUARD_FAILED, NO_MONEY, FAILED }

    @FunctionalInterface
    public interface Guard { boolean test(Connection c) throws SQLException; }

    private final KSPlugin plugin;
    private Economy econ;

    public Eco(KSPlugin plugin) { this.plugin = plugin; }

    public boolean hook() {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) return false;
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return false;
        econ = rsp.getProvider();
        return econ != null;
    }

    public boolean ready() { return econ != null; }

    public String providerName() { return econ == null ? "нет" : econ.getName(); }

    public long balance(OfflinePlayer p) {
        if (econ == null) return 0;
        try {
            return (long) Math.floor(econ.getBalance(p));
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Выплата с защитой от повторов. Колбэк вызывается в основном потоке. */
    public void reward(OfflinePlayer p, long amount, String kind, String ref, String note, Guard guard, Consumer<Result> cb) {
        final UUID id = p.getUniqueId();
        final String name = p.getName() == null ? id.toString() : p.getName();
        plugin.db().tx(c -> {
            if (guard != null && !guard.test(c)) { c.rollback(); return Result.GUARD_FAILED; }
            int n = Db.update(c, "INSERT INTO ledger(uuid,name,amount,kind,ref,status,created,note) VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(ref) DO NOTHING",
                    id.toString(), name, amount, kind, ref, amount > 0 ? "PENDING" : "DONE", System.currentTimeMillis(), note);
            if (n == 0) { c.rollback(); return Result.DUPLICATE; }
            return Result.OK;
        }).whenComplete((r, err) -> KS.main(() -> {
            if (err != null) { if (cb != null) cb.accept(Result.FAILED); return; }
            if (r != Result.OK || amount <= 0) { if (cb != null) cb.accept(r); return; }
            boolean ok = deposit(p, amount);
            plugin.db().run(c -> Db.update(c, "UPDATE ledger SET status=? WHERE ref=?", ok ? "DONE" : "FAILED", ref));
            if (!ok) plugin.getLogger().warning("[KRY] Не удалось зачислить " + amount + " KRY игроку " + name + " (ref " + ref + "), запись помечена FAILED");
            if (cb != null) cb.accept(ok ? Result.OK : Result.FAILED);
        }));
    }

    /**
     * Списание: деньги снимаются сразу (основной поток), затем в транзакции выполняется after
     * и пишется журнал. Если after не прошёл — деньги возвращаются.
     */
    public void charge(Player p, long amount, String kind, String note, Guard after, Consumer<Result> cb) {
        if (econ == null) { cb.accept(Result.FAILED); return; }
        if (amount < 0) { cb.accept(Result.FAILED); return; }
        if (amount > 0) {
            if (balance(p) < amount) { cb.accept(Result.NO_MONEY); return; }
            EconomyResponse resp = econ.withdrawPlayer(p, amount);
            if (resp == null || !resp.transactionSuccess()) { cb.accept(Result.NO_MONEY); return; }
        }
        final String ref = "charge:" + UUID.randomUUID();
        final String name = p.getName();
        final UUID id = p.getUniqueId();
        plugin.db().tx(c -> {
            if (after != null && !after.test(c)) { c.rollback(); return Result.GUARD_FAILED; }
            if (amount > 0) {
                Db.update(c, "INSERT INTO ledger(uuid,name,amount,kind,ref,status,created,note) VALUES(?,?,?,?,?,?,?,?)",
                        id.toString(), name, -amount, kind, ref, "DONE", System.currentTimeMillis(), note);
            }
            return Result.OK;
        }).whenComplete((r, err) -> KS.main(() -> {
            Result res = err != null ? Result.FAILED : r;
            if (res != Result.OK && amount > 0) {
                deposit(p, amount);
                plugin.db().run(c -> Db.update(c, "INSERT INTO ledger(uuid,name,amount,kind,ref,status,created,note) VALUES(?,?,?,?,?,?,?,?)",
                        id.toString(), name, 0, kind + "_REFUND", ref + ":refund", "DONE", System.currentTimeMillis(), "Возврат: операция не выполнена"));
            }
            cb.accept(res);
        }));
    }

    private boolean deposit(OfflinePlayer p, long amount) {
        if (econ == null) return false;
        try {
            EconomyResponse r = econ.depositPlayer(p, amount);
            return r != null && r.transactionSuccess();
        } catch (Throwable t) {
            plugin.getLogger().warning("[KRY] depositPlayer: " + t);
            return false;
        }
    }
}
