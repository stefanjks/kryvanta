package net.kryvanta.kcore.role;

import java.util.Locale;
import org.bukkit.Material;

/**
 * Должности KRYVANTA. Две ветки: модерация (Helper → Moderator → Admin → SRAdmin)
 * и техническая (Tech → TechAdmin). Owner стоит над обеими.
 */
public enum Role {
    OWNER("owner", "Owner", "Владелец", Track.ALL, 100, "ownermenu", Material.NETHERITE_INGOT, "&4"),
    TECHADMIN("techadmin", "TechAdmin", "Тех. администратор", Track.TECH, 60, "techadminmenu", Material.COMPARATOR, "&3"),
    SRADMIN("sradmin", "SRAdmin", "Старший администратор", Track.MOD, 50, "sradminmenu", Material.DIAMOND_SWORD, "&5"),
    ADMIN("admin", "Admin", "Администратор", Track.MOD, 40, "adminmenu", Material.IRON_SWORD, "&c"),
    MODERATOR("moderator", "Moderator", "Модератор", Track.MOD, 30, "modmenu", Material.SHIELD, "&9"),
    TECH("tech", "Tech", "Технический специалист", Track.TECH, 25, "techmenu", Material.REDSTONE, "&b"),
    HELPER("helper", "Helper", "Хелпер", Track.MOD, 20, "helpermenu", Material.GOLDEN_APPLE, "&a");

    public enum Track { MOD, TECH, ALL }

    public final String key;
    public final String title;
    public final String ru;
    public final Track track;
    public final int weight;
    public final String menuCommand;
    public final Material icon;
    public final String color;

    Role(String key, String title, String ru, Track track, int weight, String menuCommand, Material icon, String color) {
        this.key = key;
        this.title = title;
        this.ru = ru;
        this.track = track;
        this.weight = weight;
        this.menuCommand = menuCommand;
        this.icon = icon;
        this.color = color;
    }

    /** Есть ли у этой должности всё, что есть у required (по ветке). */
    public boolean covers(Role required) {
        if (required == null || this == required || this == OWNER) return true;
        if (required == OWNER) return false;
        return this.track == required.track && this.weight >= required.weight;
    }

    /** Строго старше (для защиты сотрудников от наказаний). */
    public boolean outranks(Role other) {
        if (other == null) return true;
        if (this == OWNER) return other != OWNER;
        if (other == OWNER) return false;
        return this.weight > other.weight;
    }

    public String upper() {
        return title.toUpperCase(Locale.ROOT);
    }

    public static Role parse(String s) {
        if (s == null) return null;
        String t = s.trim().toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
        return switch (t) {
            case "owner", "владелец" -> OWNER;
            case "techadmin", "техадмин" -> TECHADMIN;
            case "sradmin", "senioradmin", "ga", "старшийадмин" -> SRADMIN;
            case "admin", "админ" -> ADMIN;
            case "moderator", "mod", "moder", "модер", "модератор" -> MODERATOR;
            case "tech", "тех" -> TECH;
            case "helper", "хелпер" -> HELPER;
            default -> null;
        };
    }

    /** Порядок проверки групп: самая старшая должность побеждает. */
    public static final Role[] PRIORITY = {OWNER, TECHADMIN, SRADMIN, ADMIN, MODERATOR, TECH, HELPER};
}
