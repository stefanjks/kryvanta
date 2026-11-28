package net.kryvanta.survival.quest;

import org.bukkit.Material;

import java.util.List;
import java.util.Set;

/** Описание задания из quests.yml. */
public record QuestDef(
        String id,
        Category category,
        QuestType type,
        Set<String> filters,
        long amount,
        long reward,
        long xp,
        String name,
        List<String> description,
        Material icon,
        String profession,
        boolean always,
        int weight,
        long minContribution
) {
    /** key может содержать несколько меток через «|», например «DEEPSLATE_IRON_ORE|IRON_ORE» или «ZOMBIE|MONSTER». */
    public boolean matches(String key) {
        if (filters.isEmpty()) return true;
        if (key == null) return false;
        for (String k : key.toUpperCase().split("\\|")) if (filters.contains(k)) return true;
        return false;
    }
}
