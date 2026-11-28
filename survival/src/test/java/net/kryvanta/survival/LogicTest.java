package net.kryvanta.survival;

import net.kryvanta.survival.core.Db;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.Periods;
import net.kryvanta.survival.dungeon.DungeonInstance;
import net.kryvanta.survival.dungeon.Theme;
import net.kryvanta.survival.quest.Category;
import net.kryvanta.survival.quest.QuestDef;
import net.kryvanta.survival.quest.QuestService;
import net.kryvanta.survival.quest.QuestType;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class LogicTest {

    @Test
    void periodsUseMoscowTime() {
        Periods p = new Periods(ZoneId.of("Europe/Moscow"));
        // 2026-11-28 21:30 UTC = 2026-11-29 00:30 МСК
        assertEquals("2026-11-29", p.day(Instant.parse("2026-11-28T21:30:00Z")));
        assertEquals("2026-11-28", p.day(Instant.parse("2026-11-28T20:59:00Z")));
        assertEquals("2026-W48", p.week(Instant.parse("2026-11-28T12:00:00Z")));
        assertEquals("2026-W49", p.week(Instant.parse("2026-11-30T12:00:00Z")));
    }

    @Test
    void questFiltersSupportMultipleKeys() {
        QuestDef d = new QuestDef("x", Category.DAILY, QuestType.MINE, Set.of("IRON_ORE"), 64, 10, 1, "n", List.of(), Material.PAPER, null, false, 1, 1);
        assertTrue(d.matches("DEEPSLATE_IRON_ORE|IRON_ORE"));
        assertTrue(d.matches("iron_ore"));
        assertFalse(d.matches("COAL_ORE"));
        assertFalse(d.matches(null));
        QuestDef any = new QuestDef("y", Category.DAILY, QuestType.KILL, Set.of(), 1, 1, 1, "n", List.of(), Material.PAPER, null, false, 1, 1);
        assertTrue(any.matches("ZOMBIE|MONSTER"));
    }

    @Test
    void questLevels() {
        assertEquals(1, QuestService.level(0));
        assertEquals(2, QuestService.level(40));
        assertEquals(QuestService.xpForLevel(5), 40L * 16);
        for (long l = 1; l < 50; l++) assertEquals(l, QuestService.level(QuestService.xpForLevel(l)));
    }

    @Test
    void formatting() {
        assertEquals("1 250 KRY", Fmt.kry(1250));
        assertEquals("1 000 000", Fmt.num(1_000_000));
        assertEquals("Diamond Ore", Fmt.material("DIAMOND_ORE"));
        assertTrue(Fmt.esc("<red>hack</red>").contains("\\<red>"));
    }

    /** Журнал: UNIQUE(ref) не даёт записать выплату дважды; выплата за голос — один раз. */
    @Test
    void ledgerAndVotesAreIdempotent() throws Exception {
        try (Connection c = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            Db.createSchema(c);
            String ins = "INSERT INTO ledger(uuid,name,amount,kind,ref,status,created,note) VALUES('u','n',250,'VOTE','vote:1','DONE',0,'') ON CONFLICT(ref) DO NOTHING";
            assertEquals(1, Db.update(c, ins));
            assertEquals(0, Db.update(c, ins));
            String vote = "INSERT INTO votes(nick_lc,nick,service,day,received,source) VALUES('finch39','Finch39','top-minecrafter.com','2026-11-28',1,'VOTIFIER') ON CONFLICT DO NOTHING";
            assertEquals(1, Db.update(c, vote));
            assertEquals(0, Db.update(c, vote));
            assertEquals(1, Db.update(c, "UPDATE votes SET claimed_by='u', claimed_at=5 WHERE id=1 AND claimed_at IS NULL"));
            assertEquals(0, Db.update(c, "UPDATE votes SET claimed_by='x', claimed_at=6 WHERE id=1 AND claimed_at IS NULL"));
            // казна: снятие не уходит в минус
            Db.update(c, "INSERT INTO settlements(name,owner,treasury,created) VALUES('Test','u',100,0)");
            assertEquals(0, Db.update(c, "UPDATE settlements SET treasury=treasury-? WHERE id=1 AND treasury>=?", 150, 150));
            assertEquals(1, Db.update(c, "UPDATE settlements SET treasury=treasury-? WHERE id=1 AND treasury>=?", 100, 100));
            // контракт: оплата и возврат взаимоисключающие
            Db.update(c, "INSERT INTO contracts(creator,creator_name,type,title,amount,reward,status,created,expires) VALUES('a','A','BUILD','t',1,500,'DISPUTED',0,0)");
            assertEquals(1, Db.update(c, "UPDATE contracts SET status='COMPLETED' WHERE id=1 AND status='DISPUTED'"));
            assertEquals(0, Db.update(c, "UPDATE contracts SET status='REFUNDED' WHERE id=1 AND status='DISPUTED'"));
            // настройка поселений: общее задание засчитывается в казну один раз
            String sq = "INSERT INTO settlement_quests(sid,quest,period,total,done) VALUES(1,'q','w',10,1) ON CONFLICT(sid,quest,period) DO UPDATE SET total=excluded.total, done=1 WHERE settlement_quests.done=0";
            assertEquals(1, Db.update(c, sq));
            assertEquals(0, Db.update(c, sq));
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM ledger")) {
                rs.next();
                assertEquals(1, rs.getInt(1));
            }
        }
    }

    /** Подземелье: босс один, вход к нему только из головоломки, все комнаты достижимы. */
    @Test
    void dungeonLayoutInvariants() {
        int n = DungeonInstance.N;
        for (long seed = 0; seed < 300; seed++) {
            DungeonInstance in = new DungeonInstance(0, null, Theme.CRYPT, seed);
            int boss = 0, puzzle = 0, treasure = 0;
            for (int x = 0; x < n; x++) for (int z = 0; z < n; z++) {
                switch (in.roles[x][z]) {
                    case BOSS -> boss++;
                    case PUZZLE -> puzzle++;
                    case TREASURE -> treasure++;
                    default -> {}
                }
            }
            assertEquals(1, boss, "seed " + seed);
            assertEquals(1, puzzle, "seed " + seed);
            assertTrue(treasure >= 1, "seed " + seed);
            assertEquals(DungeonInstance.Role.START, in.roles[0][0]);
            assertEquals(1, Math.abs(in.bossX - in.puzzleX) + Math.abs(in.bossZ - in.puzzleZ));
            int[][] d = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            int links = 0;
            for (int[] o : d) if (in.linked(in.bossX, in.bossZ, in.bossX + o[0], in.bossZ + o[1])) links++;
            assertEquals(1, links, "к боссу ведёт ровно один проход, seed " + seed);
            boolean[][] seen = new boolean[n][n];
            Deque<int[]> q = new ArrayDeque<>();
            q.add(new int[]{0, 0});
            seen[0][0] = true;
            int count = 1;
            while (!q.isEmpty()) {
                int[] c = q.poll();
                for (int[] o : d) {
                    int nx = c[0] + o[0], nz = c[1] + o[1];
                    if (nx < 0 || nz < 0 || nx >= n || nz >= n || seen[nx][nz] || !in.linked(c[0], c[1], nx, nz)) continue;
                    seen[nx][nz] = true;
                    count++;
                    q.add(new int[]{nx, nz});
                }
            }
            assertEquals(n * n, count, "все комнаты достижимы, seed " + seed);
        }
    }
}
