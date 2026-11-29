package net.kryvanta.kcore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.Set;
import net.kryvanta.kcore.guard.CommandRules;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.util.Text;
import org.junit.jupiter.api.Test;

class CoreLogicTest {

    @Test
    void roleHierarchy() {
        assertTrue(Role.OWNER.covers(Role.TECHADMIN));
        assertTrue(Role.SRADMIN.covers(Role.HELPER));
        assertTrue(Role.ADMIN.covers(Role.MODERATOR));
        assertFalse(Role.HELPER.covers(Role.ADMIN));
        assertFalse(Role.MODERATOR.covers(Role.SRADMIN));
        assertFalse(Role.TECHADMIN.covers(Role.HELPER), "техническая ветка не даёт модерацию");
        assertFalse(Role.SRADMIN.covers(Role.TECH), "модерация не даёт техническую ветку");
        assertFalse(Role.ADMIN.covers(Role.OWNER));
        assertTrue(Role.OWNER.outranks(Role.SRADMIN));
        assertFalse(Role.OWNER.outranks(Role.OWNER));
        assertFalse(Role.HELPER.outranks(Role.HELPER));
        assertFalse(Role.HELPER.outranks(Role.OWNER));
        assertTrue(Role.ADMIN.outranks(Role.MODERATOR));
    }

    @Test
    void ruleAllows() {
        CommandRules.Rule ban = new CommandRules.Rule("ban", Role.ADMIN, Set.of(), true, "ban", 0, null);
        assertFalse(ban.allows(Role.HELPER));
        assertFalse(ban.allows(Role.MODERATOR));
        assertTrue(ban.allows(Role.ADMIN));
        assertTrue(ban.allows(Role.SRADMIN));
        assertFalse(ban.allows(Role.TECH));
        assertFalse(ban.allows(Role.TECHADMIN));
        assertTrue(ban.allows(Role.OWNER));
        CommandRules.Rule setrole = new CommandRules.Rule("setrole", null, EnumSet.of(Role.SRADMIN, Role.TECHADMIN), true, null, -1, null);
        assertTrue(setrole.allows(Role.SRADMIN));
        assertTrue(setrole.allows(Role.TECHADMIN));
        assertFalse(setrole.allows(Role.ADMIN));
        assertFalse(setrole.allows(Role.TECH));
        assertFalse(setrole.allows(null));
    }

    @Test
    void labels() {
        assertEquals("ban", CommandRules.strip("Essentials:BAN"));
        assertEquals("lp", CommandRules.strip("luckperms:lp"));
        assertEquals("gamemode", CommandRules.strip("gamemode"));
    }

    @Test
    void durations() {
        assertEquals(600_000, Text.parseDuration("10m"));
        assertEquals(5_400_000, Text.parseDuration("1h30m"));
        assertEquals(86_400_000, Text.parseDuration("1d"));
        assertEquals(600_000, Text.parseDuration("10м"));
        assertEquals(-1, Text.parseDuration("perm"));
        assertEquals(-1, Text.parseDuration("10x"));
        assertEquals(-1, Text.parseDuration("флуд"));
        assertEquals("2 часа 35 минут", Text.duration(9_300_000));
        assertEquals("1 час 20 минут", Text.duration(4_800_000));
        assertEquals("45 минут", Text.duration(2_700_000));
        assertEquals("3 часа 10 минут", Text.duration(11_400_000));
        assertEquals("1 день 1 час 1 минута", Text.duration(90_060_000));
    }

    @Test
    void colorsAndIp() {
        assertEquals("§6§lKRY", Text.color("&6&lKRY"));
        assertEquals("89.149.*.*", Text.maskIp("89.149.88.198"));
    }
}
