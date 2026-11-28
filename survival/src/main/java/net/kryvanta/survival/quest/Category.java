package net.kryvanta.survival.quest;

import org.bukkit.Material;

/** Категории заданий и их период обновления. */
public enum Category {
    DAILY("Ежедневные", Material.CLOCK, Period.DAY),
    WEEKLY("Еженедельные", Material.WRITABLE_BOOK, Period.WEEK),
    SPECIAL("Особые", Material.NETHER_STAR, Period.ONCE),
    EVENT("События сервера", Material.FIREWORK_ROCKET, Period.WEEK),
    COMMUNITY("Задания сообщества", Material.BEACON, Period.WEEK),
    SETTLEMENT("Задания поселения", Material.BELL, Period.WEEK),
    PROFESSION("Задания профессии", Material.IRON_PICKAXE, Period.DAY);

    public enum Period { DAY, WEEK, ONCE }

    public final String label;
    public final Material icon;
    public final Period period;

    Category(String label, Material icon, Period period) {
        this.label = label;
        this.icon = icon;
        this.period = period;
    }
}
