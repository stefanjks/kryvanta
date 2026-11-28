package net.kryvanta.survival.ach;

import org.bukkit.Material;

public record AchievementDef(
        String id,
        String name,
        String description,
        Material icon,
        AchType type,
        long value,
        long reward,
        String title,
        boolean cosmetic,
        boolean announce
) {}
