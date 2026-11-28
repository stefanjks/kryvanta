package net.kryvanta.survival;

import net.kryvanta.survival.ach.AchievementService;
import net.kryvanta.survival.cmd.Commands;
import net.kryvanta.survival.contract.ContractService;
import net.kryvanta.survival.core.Activity;
import net.kryvanta.survival.core.Db;
import net.kryvanta.survival.core.Discord;
import net.kryvanta.survival.core.Eco;
import net.kryvanta.survival.core.Fmt;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.core.Periods;
import net.kryvanta.survival.core.PlacedBlocks;
import net.kryvanta.survival.core.PlayerStore;
import net.kryvanta.survival.core.ReturnStore;
import net.kryvanta.survival.dungeon.DungeonListener;
import net.kryvanta.survival.dungeon.DungeonService;
import net.kryvanta.survival.event.EventListener;
import net.kryvanta.survival.event.EventManager;
import net.kryvanta.survival.gui.MenuListener;
import net.kryvanta.survival.hook.VotifierHook;
import net.kryvanta.survival.menu.Menus;
import net.kryvanta.survival.prof.GameplayListener;
import net.kryvanta.survival.prof.ProfessionService;
import net.kryvanta.survival.profile.LeaderboardService;
import net.kryvanta.survival.profile.RepService;
import net.kryvanta.survival.quest.QuestService;
import net.kryvanta.survival.settle.ClaimListener;
import net.kryvanta.survival.settle.SettlementService;
import net.kryvanta.survival.vote.VoteService;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.milkbowl.vault.chat.Chat;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;

/**
 * ✦ KRYVANTA Survival ✦ — задания, голосование, события, поселения, контракты, подземелья,
 * профессии, профиль, достижения, топы и главное меню. Экономика — существующая KRY (Vault/Essentials).
 */
public final class KSPlugin extends JavaPlugin implements Listener {
    private Db db;
    private Eco eco;
    private Periods periods;
    private PlayerStore players;
    private PlacedBlocks placed;
    private Activity activity;
    private QuestService quests;
    private VoteService votes;
    private ProfessionService professions;
    private AchievementService achievements;
    private RepService rep;
    private LeaderboardService leaders;
    private SettlementService settlements;
    private ContractService contracts;
    private EventManager events;
    private DungeonService dungeons;
    private ReturnStore returns;
    private Discord discord;
    private Menus menus;
    private Chat chat;
    private String lastDailyPost = "";

    @Override
    public void onEnable() {
        KS.init(this);
        saveDefaultConfig();
        if (!new File(getDataFolder(), "quests.yml").exists()) saveResource("quests.yml", false);
        if (!new File(getDataFolder(), "achievements.yml").exists()) saveResource("achievements.yml", false);
        periods = new Periods(ZoneId.of(getConfig().getString("timezone", "Europe/Moscow")));
        try {
            db = new Db(new File(getDataFolder(), "data.db"), getLogger());
            db.sync(c -> { Db.createSchema(c); return null; }, 30);
        } catch (Exception e) {
            getLogger().severe("Не удалось открыть базу данных: " + e.getMessage());
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        eco = new Eco(this);
        if (!eco.hook()) getLogger().severe("Экономика Vault не найдена! Награды KRY выдаваться не будут. Нужны Vault/VaultUnlocked + EssentialsX.");
        else getLogger().info("Экономика KRY: " + eco.providerName());
        hookChat();
        discord = new Discord(getLogger());
        players = new PlayerStore(this);
        placed = new PlacedBlocks();
        activity = new Activity(this);
        quests = new QuestService(this);
        votes = new VoteService(this);
        professions = new ProfessionService(this);
        achievements = new AchievementService(this);
        rep = new RepService(this);
        leaders = new LeaderboardService(this);
        settlements = new SettlementService(this);
        contracts = new ContractService(this);
        returns = new ReturnStore(this);
        events = new EventManager(this);
        dungeons = new DungeonService(this);
        menus = new Menus(this);
        loadFiles();
        settlements.load();
        contracts.load();
        returns.load();
        events.init();
        dungeons.init();

        var pm = Bukkit.getPluginManager();
        pm.registerEvents(this, this);
        pm.registerEvents(new MenuListener(), this);
        pm.registerEvents(placed, this);
        pm.registerEvents(activity, this);
        pm.registerEvents(new GameplayListener(this), this);
        pm.registerEvents(new ClaimListener(this), this);
        pm.registerEvents(new EventListener(this), this);
        pm.registerEvents(new DungeonListener(this), this);

        Commands cmds = new Commands(this);
        for (String c : new String[]{"menu", "quests", "daily", "vote", "events", "settlement", "contracts", "contract", "dungeon",
                "profession", "achievements", "profile", "leaders", "rep", "ksurv"}) {
            PluginCommand pc = getCommand(c);
            if (pc == null) continue;
            pc.setExecutor(cmds);
            pc.setTabCompleter(cmds);
        }

        if (VotifierHook.tryHook(this)) {
            votes.setVotifierHooked(true);
            getLogger().info("[Голосование] Votifier найден — голоса Top-Minecrafter проверяются автоматически.");
        } else {
            getLogger().info("[Голосование] Votifier не установлен — голоса подтверждает администрация (/ksurv vote approve <ник>).");
        }
        if (pm.isPluginEnabled("PlaceholderAPI")) {
            try {
                new net.kryvanta.survival.hook.PapiExpansion(this).register();
                getLogger().info("PlaceholderAPI: плейсхолдеры %ksurv_...% зарегистрированы.");
            } catch (Throwable t) {
                getLogger().warning("PlaceholderAPI: не удалось зарегистрировать: " + t);
            }
        }

        for (Player p : Bukkit.getOnlinePlayers()) players.get(p);
        activity.start();
        leaders.start();
        KS.timer(1200, 1200, () -> {
            players.saveAll();
            quests.refresh(true);
            quests.flushCommunity();
            settlements.flush();
            dailyPost();
        });
        KS.timer(6000, 6000, () -> {
            contracts.tick();
            achievements.checkAllOnline();
        });
        getLogger().info("✦ KryvantaSurvival " + getPluginMeta().getVersion() + " включён ✦");
    }

    private void hookChat() {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) return;
        try {
            RegisteredServiceProvider<Chat> rsp = Bukkit.getServicesManager().getRegistration(Chat.class);
            if (rsp != null) chat = rsp.getProvider();
        } catch (Throwable ignored) {}
    }

    private void loadFiles() {
        quests.load(load("quests.yml"));
        achievements.load(load("achievements.yml"));
        discord.configure(getConfig().getString("discord.webhook-url", ""), getConfig().getString("discord.staff-webhook-url", ""),
                getConfig().getString("discord.username", "KRYVANTA"));
    }

    private YamlConfiguration load(String name) {
        File f = new File(getDataFolder(), name);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        var def = getResource(name);
        if (def != null) y.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(def, StandardCharsets.UTF_8)));
        return y;
    }

    public void reloadAll() {
        reloadConfig();
        loadFiles();
    }

    private void dailyPost() {
        String at = getConfig().getString("discord.activity-post-time", "23:50");
        String now = String.format("%02d:%02d", periods.hour(), periods.minute());
        String key = periods.day();
        if (!now.equals(at) || key.equals(lastDailyPost) || !discord.enabled()) return;
        lastDailyPost = key;
        leaders.postDailyActivity();
    }

    @Override
    public void onDisable() {
        try { if (events != null) events.shutdown(); } catch (Throwable t) { getLogger().warning("events.shutdown: " + t); }
        try { if (dungeons != null) dungeons.shutdown(); } catch (Throwable t) { getLogger().warning("dungeons.shutdown: " + t); }
        if (players != null) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                var s = players.cached(p.getUniqueId());
                if (s != null) { s.lastSeen = System.currentTimeMillis(); s.dirty = true; }
            }
            players.saveAll();
        }
        if (quests != null) quests.flushCommunity();
        if (settlements != null) settlements.flush();
        if (db != null) db.close();
        if (discord != null) discord.shutdown();
    }

    // ------------------------------------------------------------------ вход/выход

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        if (e.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        try {
            players.preload(e.getUniqueId(), e.getName());
        } catch (Throwable t) {
            getLogger().warning("Не удалось загрузить данные игрока " + e.getName() + ": " + t);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        var s = players.get(p);
        s.lastSeen = System.currentTimeMillis();
        s.dirty = true;
        settlements.touchName(p);
        KS.later(60, () -> {
            if (!p.isOnline()) return;
            contracts.remind(p);
            achievements.check(p);
            var vq = votes.quest();
            if (vq != null && quests.status(p, vq) != QuestService.Status.CLAIMED && getConfig().getBoolean("vote.remind-on-join", true)) {
                p.sendMessage(Fmt.msg(Fmt.RED + "❤ " + Fmt.GRAY + "Поддержи KRYVANTA голосом на Top-Minecrafter и получи " + Fmt.GOLD + Fmt.kry(vq.reward())
                        + Fmt.GRAY + "! " + Fmt.GOLD + "<click:run_command:'/vote'><hover:show_text:'Открыть голосование'>[Голосовать]</hover></click>"));
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        players.unload(e.getPlayer().getUniqueId());
    }

    /** Префикс игрока из LuckPerms (через Vault Chat) в формате MiniMessage. */
    public String chatPrefix(OfflinePlayer p) {
        if (chat == null) return "";
        try {
            String raw = chat.getPlayerPrefix(null, p);
            if (raw == null || raw.isBlank()) return "";
            if (raw.indexOf('<') >= 0 && raw.indexOf('>') > raw.indexOf('<')) return raw;
            var comp = LegacyComponentSerializer.builder().character('&').hexColors().build().deserialize(raw.replace('§', '&'));
            return Fmt.MM.serialize(comp);
        } catch (Throwable t) {
            return "";
        }
    }

    // ------------------------------------------------------------------ доступ к сервисам

    public Db db() { return db; }
    public Eco eco() { return eco; }
    public Periods periods() { return periods; }
    public PlayerStore players() { return players; }
    public PlacedBlocks placed() { return placed; }
    public Activity activity() { return activity; }
    public QuestService quests() { return quests; }
    public VoteService votes() { return votes; }
    public ProfessionService professions() { return professions; }
    public AchievementService achievements() { return achievements; }
    public RepService rep() { return rep; }
    public LeaderboardService leaders() { return leaders; }
    public SettlementService settlements() { return settlements; }
    public ContractService contracts() { return contracts; }
    public EventManager events() { return events; }
    public DungeonService dungeons() { return dungeons; }
    public ReturnStore returns() { return returns; }
    public Discord discord() { return discord; }
    public Menus menus() { return menus; }
}
