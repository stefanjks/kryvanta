package net.kryvanta.survival.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Данные игрока в памяти. Меняются только в основном потоке. */
public final class PlayerState {
    public final UUID uuid;
    public String name;
    public long firstSeen, lastSeen;
    public long questXp, questsDone, dailyDone, votes, rep;
    public long eventsJoined, dungeonsDone, bossKills, contractsDone, meteors;
    public long activeMinutes, newbieHelps, profChanged;
    public String title, profession;
    public final Map<String, ProfXp> prof = new HashMap<>();
    public final Set<String> achievements = new HashSet<>();
    public final Map<String, QP> quests = new HashMap<>();
    public String activityDay;
    public long activityMinutes;
    public boolean dirty;
    public boolean activityDirty;
    public boolean loadedFromDb;

    public PlayerState(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name;
    }

    public QP qp(String quest, String period) {
        return quests.computeIfAbsent(quest + "|" + period, k -> new QP(quest, period));
    }

    public QP peek(String quest, String period) {
        return quests.get(quest + "|" + period);
    }

    public ProfXp profXp(String p) {
        return prof.computeIfAbsent(p, k -> new ProfXp());
    }

    public static final class QP {
        public final String quest, period;
        public long progress;
        public boolean claimed;
        public boolean notified;
        public boolean dirty;

        public QP(String quest, String period) {
            this.quest = quest;
            this.period = period;
        }
    }

    public static final class ProfXp {
        public long xp;
        public String day = "";
        public long dayXp;
        public boolean dirty;
    }
}
