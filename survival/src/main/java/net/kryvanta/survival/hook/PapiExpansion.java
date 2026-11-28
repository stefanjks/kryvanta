package net.kryvanta.survival.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.PlayerState;
import net.kryvanta.survival.prof.Profession;
import net.kryvanta.survival.quest.QuestService;
import net.kryvanta.survival.settle.Settlement;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

/**
 * Плейсхолдеры для TAB, чата и т.д.:
 * %ksurv_title% %ksurv_profession% %ksurv_profession_level% %ksurv_quest_level% %ksurv_quests%
 * %ksurv_settlement% %ksurv_votes% %ksurv_rep% %ksurv_dungeons% %ksurv_event%
 */
public final class PapiExpansion extends PlaceholderExpansion {
    private final KSPlugin plugin;

    public PapiExpansion(KSPlugin plugin) { this.plugin = plugin; }

    @Override public @NotNull String getIdentifier() { return "ksurv"; }
    @Override public @NotNull String getAuthor() { return "KRYVANTA"; }
    @Override public @NotNull String getVersion() { return plugin.getPluginMeta().getVersion(); }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        if (params.equalsIgnoreCase("event")) {
            var cur = plugin.events().current();
            return cur == null ? "" : Fmt.MM.stripTags(cur.type.label);
        }
        if (player == null) return "";
        PlayerState s = plugin.players().cached(player.getUniqueId());
        if (s == null) return "";
        return switch (params.toLowerCase()) {
            case "title" -> {
                String t = plugin.achievements().titleOf(s);
                yield t.isEmpty() ? "" : LegacyComponentSerializer.legacySection().serialize(Fmt.mm(t));
            }
            case "title_plain" -> Fmt.MM.stripTags(plugin.achievements().titleOf(s));
            case "profession" -> {
                Profession p = Profession.parse(s.profession);
                yield p == null ? "" : p.label;
            }
            case "profession_level" -> {
                Profession p = Profession.parse(s.profession);
                yield p == null ? "0" : String.valueOf(plugin.professions().level(s, p));
            }
            case "profession_xp" -> {
                Profession p = Profession.parse(s.profession);
                yield p == null ? "0" : String.valueOf(plugin.professions().xp(s, p));
            }
            case "quest_level" -> String.valueOf(QuestService.level(s.questXp));
            case "quests" -> String.valueOf(s.questsDone);
            case "settlement" -> {
                Settlement st = plugin.settlements().of(player.getUniqueId());
                yield st == null ? "" : st.name;
            }
            case "votes" -> String.valueOf(s.votes);
            case "rep" -> String.valueOf(s.rep);
            case "dungeons" -> String.valueOf(s.dungeonsDone);
            default -> null;
        };
    }
}
