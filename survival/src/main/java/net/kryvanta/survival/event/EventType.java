package net.kryvanta.survival.event;

import org.bukkit.Material;

import java.util.Locale;

public enum EventType {
    METEOR("☄️ Падение метеорита", Material.MAGMA_BLOCK, "С неба падает метеорит. Найди его и разбей киркой — всем, кто помог, достанется добыча.", false),
    BLOOD_MOON("🌑 Кровавая луна", Material.REDSTONE_BLOCK, "Ночью мобы сильнее и их больше. Убивай кровавых мобов — получай награду.", false),
    SIEGE("🧟 Осада деревни", Material.IRON_DOOR, "Волны монстров атакуют деревню на арене. Защити жителей вместе с другими игроками.", true),
    RARE_MINE("💎 Редкая шахта", Material.DIAMOND_ORE, "На 10 минут открывается шахта, богатая рудами. Успей добыть побольше!", true),
    WORLD_BOSS("👹 Мировой босс", Material.WITHER_SKELETON_SKULL, "Повелитель Пустоты появляется на арене. Награда делится по урону.", true);

    public final String label;
    public final Material icon;
    public final String about;
    public final boolean arena;

    EventType(String label, Material icon, String about, boolean arena) {
        this.label = label;
        this.icon = icon;
        this.about = about;
        this.arena = arena;
    }

    public String key() { return name().toLowerCase(Locale.ROOT); }

    public static EventType parse(String s) {
        if (s == null) return null;
        String n = s.toUpperCase(Locale.ROOT).replace('-', '_');
        if (n.equals("BOSS")) n = "WORLD_BOSS";
        if (n.equals("MINE")) n = "RARE_MINE";
        if (n.equals("BLOODMOON")) n = "BLOOD_MOON";
        try { return valueOf(n); } catch (IllegalArgumentException e) { return null; }
    }
}
