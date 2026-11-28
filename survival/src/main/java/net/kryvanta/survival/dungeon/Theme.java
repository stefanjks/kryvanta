package net.kryvanta.survival.dungeon;

import org.bukkit.Material;
import org.bukkit.entity.EntityType;

/** Оформление и обитатели подземелья. */
public enum Theme {
    CRYPT("Забытый склеп", new Material[]{Material.STONE_BRICKS, Material.MOSSY_STONE_BRICKS, Material.CRACKED_STONE_BRICKS},
            new Material[]{Material.COBBLESTONE, Material.MOSSY_COBBLESTONE}, Material.LANTERN, Material.GLOWSTONE,
            new EntityType[]{EntityType.ZOMBIE, EntityType.SKELETON, EntityType.ZOMBIE, EntityType.HUSK},
            EntityType.ZOMBIE, "Король Склепа"),
    DEEP("Глубинные пещеры", new Material[]{Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_TILES, Material.CRACKED_DEEPSLATE_BRICKS},
            new Material[]{Material.DEEPSLATE_TILES, Material.COBBLED_DEEPSLATE}, Material.SOUL_LANTERN, Material.OCHRE_FROGLIGHT,
            new EntityType[]{EntityType.SKELETON, EntityType.CAVE_SPIDER, EntityType.SPIDER, EntityType.STRAY},
            EntityType.SPIDER, "Королева Пауков"),
    NETHER("Пылающая цитадель", new Material[]{Material.NETHER_BRICKS, Material.RED_NETHER_BRICKS, Material.CRACKED_NETHER_BRICKS},
            new Material[]{Material.BLACKSTONE, Material.POLISHED_BLACKSTONE_BRICKS}, Material.LANTERN, Material.SHROOMLIGHT,
            new EntityType[]{EntityType.BLAZE, EntityType.MAGMA_CUBE, EntityType.WITHER_SKELETON, EntityType.HUSK},
            EntityType.PIGLIN_BRUTE, "Владыка Пламени"),
    TEMPLE("Затонувший храм", new Material[]{Material.PRISMARINE_BRICKS, Material.PRISMARINE, Material.DARK_PRISMARINE},
            new Material[]{Material.PRISMARINE_BRICKS, Material.DARK_PRISMARINE}, Material.SEA_LANTERN, Material.SEA_LANTERN,
            new EntityType[]{EntityType.DROWNED, EntityType.STRAY, EntityType.DROWNED, EntityType.ZOMBIE},
            EntityType.DROWNED, "Страж Глубин");

    public final String label;
    public final Material[] walls;
    public final Material[] floors;
    public final Material lamp;
    public final Material ceilingLight;
    public final EntityType[] mobs;
    public final EntityType boss;
    public final String bossName;

    Theme(String label, Material[] walls, Material[] floors, Material lamp, Material ceilingLight, EntityType[] mobs, EntityType boss, String bossName) {
        this.label = label;
        this.walls = walls;
        this.floors = floors;
        this.lamp = lamp;
        this.ceilingLight = ceilingLight;
        this.mobs = mobs;
        this.boss = boss;
        this.bossName = bossName;
    }
}
