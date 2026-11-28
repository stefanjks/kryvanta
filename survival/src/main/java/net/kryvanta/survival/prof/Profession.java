package net.kryvanta.survival.prof;

import org.bukkit.Material;

import java.util.Locale;

public enum Profession {
    MINER("Шахтёр", Material.IRON_PICKAXE, "Добывай природные руды под землёй."),
    FARMER("Фермер", Material.GOLDEN_HOE, "Собирай спелый урожай и разводи животных."),
    FISHER("Рыбак", Material.FISHING_ROD, "Лови рыбу и находи сокровища в воде."),
    SMITH("Кузнец", Material.ANVIL, "Куй инструменты и броню, чини и улучшай вещи."),
    TRADER("Торговец", Material.EMERALD, "Торгуй с жителями и выполняй контракты игроков.");

    public final String label;
    public final Material icon;
    public final String about;

    Profession(String label, Material icon, String about) {
        this.label = label;
        this.icon = icon;
        this.about = about;
    }

    public static Profession parse(String s) {
        if (s == null) return null;
        try {
            return valueOf(s.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
