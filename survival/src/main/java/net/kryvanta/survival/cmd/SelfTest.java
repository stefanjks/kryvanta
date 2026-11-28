package net.kryvanta.survival.cmd;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Db;
import net.kryvanta.survival.core.Eco;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.dungeon.DungeonInstance;
import net.kryvanta.survival.dungeon.Theme;
import net.kryvanta.survival.event.Arenas;
import net.kryvanta.survival.quest.Category;
import net.kryvanta.survival.quest.QuestDef;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.CommandSender;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** /ksurv selftest (только консоль): проверка систем без игроков. Ничего не платит и не трогает основной мир. */
final class SelfTest {
    private final KSPlugin plugin;
    private final List<String> report = new ArrayList<>();
    private int failed;

    SelfTest(KSPlugin plugin) { this.plugin = plugin; }

    private void ok(boolean cond, String what) {
        report.add((cond ? "[OK]   " : "[FAIL] ") + what);
        if (!cond) failed++;
    }

    void run(CommandSender s) {
        ok(plugin.eco().ready(), "Экономика через Vault: " + plugin.eco().providerName());
        for (Category c : Category.values()) {
            List<String> ids = new ArrayList<>();
            for (QuestDef d : plugin.quests().active(c)) ids.add(d.id());
            report.add("       " + c + " (" + plugin.quests().period(c) + "): " + ids);
        }
        ok(plugin.votes().quest() != null, "Задание голосования vote_kryvanta активно");
        World ew = plugin.events().eventsWorld();
        ok(ew != null, "Мир событий создан");
        if (ew != null) {
            int[] c = Arenas.siege(plugin);
            ok(ew.getBlockAt(c[0] + 5, c[1] - 1, c[2] + 5).getType() == Material.GRASS_BLOCK, "Арена осады построена");
            int[] b = Arenas.boss(plugin);
            ok(ew.getBlockAt(b[0] + 5, b[1] - 2, b[2]).getType() == Material.BLACKSTONE, "Арена босса построена");
        }
        World dw = plugin.dungeons().world();
        ok(dw != null, "Мир подземелий создан");
        // Журнал: повторная выплата с тем же ref невозможна (сумма 0 — денег не трогаем)
        OfflinePlayer fake = Bukkit.getOfflinePlayer(UUID.nameUUIDFromBytes("ksurv-selftest".getBytes()));
        String ref = "selftest:" + System.nanoTime();
        plugin.eco().reward(fake, 0, "SELFTEST", ref, "test", null, r1 -> {
            ok(r1 == Eco.Result.OK, "Журнал: первая запись принята");
            plugin.eco().reward(fake, 0, "SELFTEST", ref, "test", null, r2 -> {
                ok(r2 == Eco.Result.DUPLICATE, "Журнал: повтор с тем же ref отклонён (" + r2 + ")");
                plugin.eco().reward(fake, 0, "SELFTEST", ref + ":g", "test", c -> false, r3 -> {
                    ok(r3 == Eco.Result.GUARD_FAILED, "Журнал: проверка условия (guard) блокирует выплату");
                    plugin.db().run(c -> Db.update(c, "DELETE FROM ledger WHERE kind='SELFTEST'"));
                    voteTest(s, dw);
                });
            });
        });
    }

    private void voteTest(CommandSender s, World dw) {
        String nick = "KsSelfTest" + (System.nanoTime() % 1000);
        plugin.votes().onVotifierVote("top-minecrafter.com", nick, "127.0.0.1", System.currentTimeMillis());
        plugin.votes().onVotifierVote("top-minecrafter.com", nick, "127.0.0.1", System.currentTimeMillis());
        plugin.votes().onVotifierVote("other-site.com", nick, "127.0.0.1", System.currentTimeMillis());
        KS.later(20, () -> plugin.db().submit(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM votes WHERE nick_lc=?")) {
                ps.setString(1, nick.toLowerCase());
                try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getInt(1) : -1; }
            }
        }).thenAccept(n -> KS.main(() -> {
            ok(n == 1, "Голосование: голос Top-Minecrafter записан один раз, чужой сервис отклонён (" + n + ")");
            plugin.db().run(c -> Db.update(c, "DELETE FROM votes WHERE nick_lc=?", nick.toLowerCase()));
            dungeonTest(s, dw);
        })));
    }

    private void dungeonTest(CommandSender s, World dw) {
        if (dw == null) { finish(s); return; }
        DungeonInstance in = new DungeonInstance(50, dw, Theme.CRYPT, 42);
        int treasure = 0, puzzle = 0, boss = 0;
        for (int x = 0; x < DungeonInstance.N; x++) for (int z = 0; z < DungeonInstance.N; z++) {
            switch (in.roles[x][z]) {
                case TREASURE -> treasure++;
                case PUZZLE -> puzzle++;
                case BOSS -> boss++;
                default -> {}
            }
        }
        ok(puzzle == 1 && boss == 1 && treasure >= 1, "Подземелье: планировка (сокровищ " + treasure + ", головоломка " + puzzle + ", босс " + boss + ")");
        long t0 = System.currentTimeMillis();
        in.build(() -> {
            ok(dw.getBlockAt(in.x0 + 3, DungeonInstance.Y0, in.z0 + 3).getType() != Material.AIR, "Подземелье: пол построен");
            ok(in.puzzleButtons.size() == 4, "Подземелье: 4 кнопки головоломки");
            ok(!in.chests.isEmpty(), "Подземелье: сундуки сокровищ (" + in.chests.size() + ")");
            report.add("       постройка заняла " + (System.currentTimeMillis() - t0) + " мс");
            in.clear(() -> {
                ok(dw.getBlockAt(in.x0 + 3, DungeonInstance.Y0, in.z0 + 3).getType() == Material.AIR, "Подземелье: очищено после прохождения");
                finish(s);
            });
        });
    }

    private void finish(CommandSender s) {
        for (String l : report) s.sendMessage(l);
        s.sendMessage("SELFTEST " + (failed == 0 ? "PASSED" : "FAILED: " + failed));
    }
}
