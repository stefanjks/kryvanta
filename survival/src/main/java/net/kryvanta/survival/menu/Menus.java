package net.kryvanta.survival.menu;

import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.ach.AchievementMenu;
import net.kryvanta.survival.contract.ContractMenu;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.dungeon.DungeonMenu;
import net.kryvanta.survival.event.EventMenu;
import net.kryvanta.survival.prof.ProfessionMenu;
import net.kryvanta.survival.profile.LeaderboardMenu;
import net.kryvanta.survival.profile.ProfileMenu;
import net.kryvanta.survival.quest.Category;
import net.kryvanta.survival.quest.QuestMenu;
import net.kryvanta.survival.settle.SettlementMenu;
import net.kryvanta.survival.vote.VoteMenu;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.UUID;

/** Точка входа во все меню. */
public final class Menus {
    private final KSPlugin plugin;

    public Menus(KSPlugin plugin) { this.plugin = plugin; }

    public void main(Player p) { new MainMenu(plugin, p).open(); }
    public void quests(Player p, Category c) { new QuestMenu(plugin, p, c).open(); }
    public void vote(Player p) { new VoteMenu(plugin, p).open(); }
    public void events(Player p) { new EventMenu(plugin, p).open(); }
    public void settlements(Player p) { new SettlementMenu(plugin, p).open(); }
    public void contracts(Player p, ContractMenu.View v) { new ContractMenu(plugin, p, v).open(); }
    public void dungeons(Player p) { new DungeonMenu(plugin, p).open(); }
    public void professions(Player p) { new ProfessionMenu(plugin, p).open(); }
    public void achievements(Player p) { new AchievementMenu(plugin, p).open(); }
    public void leaders(Player p) { new LeaderboardMenu(plugin, p).open(); }

    public void profile(Player viewer, UUID target, String name) {
        OfflinePlayer op = Bukkit.getOfflinePlayer(target);
        plugin.players().loadOffline(target, name).thenAccept(st -> KS.main(() -> {
            if (!viewer.isOnline()) return;
            if (st == null) { viewer.sendMessage(Fmt.msg(Fmt.RED + "Игрок не найден.")); return; }
            if (st.name == null) st.name = op.getName() != null ? op.getName() : name;
            new ProfileMenu(plugin, viewer, op, st).open();
        }));
    }
}
