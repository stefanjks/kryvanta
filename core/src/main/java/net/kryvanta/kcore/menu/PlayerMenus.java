package net.kryvanta.kcore.menu;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.kryvanta.kcore.KryvantaCore;
import net.kryvanta.kcore.data.FreezeService;
import net.kryvanta.kcore.data.PlayerData;
import net.kryvanta.kcore.guard.CommandGuard;
import net.kryvanta.kcore.role.Role;
import net.kryvanta.kcore.util.Items;
import net.kryvanta.kcore.util.Text;
import org.bukkit.BanEntry;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.profile.PlayerProfile;

/** Игроки: список онлайн, действия с игроком, наказания с причинами и сроками, история, заметки. */
public final class PlayerMenus {
    private final KryvantaCore plugin;

    public PlayerMenus(KryvantaCore plugin) {
        this.plugin = plugin;
    }

    public void online(Player p, int page, Runnable back) {
        List<Gui.Entry> e = new ArrayList<>();
        List<Player> list = new ArrayList<>(Bukkit.getOnlinePlayers());
        list.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));
        for (Player t : list) {
            Role r = plugin.roles().role(t);
            List<String> lore = new ArrayList<>();
            lore.add("&7Должность: " + (r == null ? "&fигрок" : r.color + r.title + (plugin.staff().isWorking(t) ? " &a(на смене)" : "")));
            lore.add("&7Пинг: &f" + t.getPing() + " мс &8| &7режим: &f" + t.getGameMode().name().toLowerCase());
            lore.add("&7Мир: &f" + t.getWorld().getName());
            if (plugin.freeze().isFrozen(t.getUniqueId())) lore.add("&b❄ заморожен");
            if (plugin.essentials().isMuted(t.getUniqueId())) lore.add("&c✉ в муте");
            if (plugin.essentials().isJailed(t.getUniqueId())) lore.add("&c▦ в тюрьме");
            lore.add("");
            lore.add("&eНажмите — действия");
            Runnable self = () -> online(p, page, back);
            e.add(new Gui.Entry(Items.head(t.getUniqueId(), t.getName()).name("&f" + t.getName()).lore(lore).build(),
                    Menu.Req.role(Role.HELPER, "kryvanta.punish.info"), (pl, c) -> actions(pl, t.getName(), self)));
        }
        Gui.list(plugin, p, "&8✦ &aОнлайн-игроки &8(" + list.size() + ")", e, page, true, back, null);
    }

    /** Действия с игроком (онлайн или офлайн по нику). Кнопки по должности смотрящего. */
    public void actions(Player p, String name, Runnable back) {
        Player online = Bukkit.getPlayerExact(name);
        UUID uuid = online != null ? online.getUniqueId() : CommandGuard.resolve(name);
        if (uuid == null) {
            p.sendMessage(Text.color("&cИгрок не найден."));
            return;
        }
        String tn = online != null ? online.getName() : name;
        Role tr = plugin.roles().role(uuid);
        Runnable self = () -> actions(p, tn, back);
        Menu m = new Menu(plugin, p, 6, "&8✦ &fИгрок: &e" + tn, true).frame();
        m.set(4, Items.head(uuid, tn).name("&f&l" + tn).lore("&7Загрузка профиля…").build());

        // HELPER
        m.button(10, Items.of(Material.GOLDEN_APPLE).name("&6Профиль").lore("&7Подробно в чат.", "&8/playerinfo " + tn).build(),
                Menu.Req.role(Role.HELPER, "kryvanta.punish.info"), (pl, c) -> {
                    pl.closeInventory();
                    pl.performCommand("playerinfo " + tn);
                });
        m.button(11, Items.of(Material.PAPER).name("&cМут").lore("&7Выбрать причину и срок.", "&8Essentials /mute").build(),
                Menu.Req.role(Role.HELPER, null), (pl, c) -> reason(pl, "mute", tn, r -> duration(pl, "mute", tn,
                        d -> run(pl, "mute " + tn + (d.equals("perm") ? "" : " " + d) + " " + r), self), self));
        m.button(12, Items.of(Material.LEATHER_BOOTS).name("&cКик").lore("&8Essentials /kick").build(), Menu.Req.role(Role.HELPER, null),
                (pl, c) -> reason(pl, "kick", tn, r -> run(pl, "kick " + tn + " " + r), self));
        boolean frozen = plugin.freeze().isFrozen(uuid);
        m.button(13, Items.of(frozen ? Material.BLUE_ICE : Material.PACKED_ICE).name(frozen ? "&bРазморозить" : "&bЗаморозить")
                        .lore(frozen ? "&7Снять заморозку." : "&7Остановить игрока для проверки.").build(),
                Menu.Req.role(Role.HELPER, "kryvanta.freeze"), (pl, c) -> {
                    pl.closeInventory();
                    pl.performCommand((frozen ? "unfreeze " : "freeze ") + tn);
                });
        m.button(14, Items.of(Material.IRON_BARS).name("&cТюрьма").lore("&7Тюрьма Essentials: &f" + plugin.settings().s("jail-name", "jail"), "&8/jail").build(),
                Menu.Req.role(Role.HELPER, null), (pl, c) -> duration(pl, "jail", tn,
                        d -> run(pl, "jail " + tn + " " + plugin.settings().s("jail-name", "jail") + (d.equals("perm") ? "" : " " + d)), self));
        m.button(15, Items.of(Material.TARGET).name("&4История Grim").lore("&8/grim history " + tn).build(), Menu.Req.role(Role.HELPER, null),
                (pl, c) -> run(pl, "grim history " + tn));
        m.button(16, Items.of(Material.NAME_TAG).name("&dЗаметки").lore("&7Внутренние заметки персонала.").build(),
                Menu.Req.role(Role.SRADMIN, "kryvanta.notes"), (pl, c) -> notes(pl, uuid, tn, self));

        // MODERATOR
        m.button(19, Items.of(Material.YELLOW_DYE).name("&eПредупреждение").lore("&8/warn").build(), Menu.Req.role(Role.MODERATOR, "kryvanta.punish.warn"),
                (pl, c) -> reason(pl, "warn", tn, r -> run(pl, "warn " + tn + " " + r), self));
        m.button(20, Items.of(Material.CLOCK).name("&cВременный мут").lore("&8/tempmute").build(), Menu.Req.role(Role.MODERATOR, "kryvanta.punish.mute"),
                (pl, c) -> reason(pl, "mute", tn, r -> duration(pl, "mute", tn, d -> run(pl, "tempmute " + tn + " " + (d.equals("perm") ? "1d" : d) + " " + r), self), self));
        m.button(21, Items.of(Material.BOOK).name("&eИстория наказаний").build(), Menu.Req.role(Role.MODERATOR, "kryvanta.punish.history"),
                (pl, c) -> history(pl, uuid, tn, self));
        m.button(22, Items.of(Material.CHEST).name("&6Инвентарь").lore("&8/invsee").build(), Menu.Req.role(Role.MODERATOR, null), (pl, c) -> run(pl, "invsee " + tn));
        m.button(23, Items.of(Material.ENDER_CHEST).name("&6Эндер-сундук").lore("&8/enderchest").build(), Menu.Req.role(Role.MODERATOR, null),
                (pl, c) -> run(pl, "enderchest " + tn));
        m.button(24, Items.of(Material.ENDER_EYE).name("&3Наблюдать").lore("&7Grim: смотреть глазами игрока", "&8/grim spectate").build(),
                Menu.Req.role(Role.MODERATOR, null), (pl, c) -> run(pl, "grim spectate " + tn));

        // ADMIN
        m.button(28, Items.of(Material.NETHERITE_SWORD).name("&4Бан").lore("&7Причина и срок (навсегда или временно).").build(), Menu.Req.role(Role.ADMIN, null),
                (pl, c) -> reason(pl, "ban", tn, r -> duration(pl, "ban", tn,
                        d -> run(pl, d.equals("perm") ? "ban " + tn + " " + r : "tempban " + tn + " " + d + " " + r), self), self));
        m.button(29, Items.of(Material.ANVIL).name("&4Бан по IP").lore("&8/banip").build(), Menu.Req.role(Role.ADMIN, null),
                (pl, c) -> reason(pl, "ban", tn, r -> Gui.confirm(plugin, pl, "&4Бан по IP: " + tn, Items.of(Material.ANVIL).name("&4Бан по IP " + tn).lore("&7Причина: &f" + r).build(),
                        "Забанить IP", true, x -> run(x, "banip " + tn + " " + r), self), self));
        m.button(30, Items.of(Material.ENDER_PEARL).name("&9Телепорт к игроку").lore("&8/tp").build(), Menu.Req.role(Role.ADMIN, null), (pl, c) -> run(pl, "tp " + tn));
        m.button(31, Items.of(Material.LEAD).name("&9Телепорт к себе").lore("&8/tphere").build(), Menu.Req.role(Role.ADMIN, null), (pl, c) -> run(pl, "tphere " + tn));
        m.button(32, Items.of(Material.GOLDEN_CARROT).name("&aВылечить и накормить").lore("&8/heal + /feed").build(), Menu.Req.role(Role.ADMIN, null), (pl, c) -> {
            pl.performCommand("heal " + tn);
            pl.performCommand("feed " + tn);
        });
        m.button(33, Items.of(Material.LAVA_BUCKET).name("&cОчистить инвентарь").lore("&8/clear").build(), Menu.Req.role(Role.ADMIN, null),
                (pl, c) -> Gui.confirm(plugin, pl, "&cОчистить инвентарь?", Items.of(Material.LAVA_BUCKET).name("&cОчистить инвентарь " + tn).lore("&cОтменить нельзя!").build(),
                        "Очистить", true, x -> run(x, "clearinventory " + tn), self));
        m.button(34, Items.of(Material.COMPASS).name("&9История входов").lore("&7Последние заходы игрока.").build(), Menu.Req.role(Role.ADMIN, "kryvanta.punish.info.full"),
                (pl, c) -> logins(pl, uuid, tn, self));

        // SRADMIN
        m.button(37, Items.of(Material.MILK_BUCKET).name("&5Отменить наказание").lore("&7Активные наказания игрока.").build(),
                Menu.Req.role(Role.SRADMIN, "kryvanta.punish.revoke"), (pl, c) -> history(pl, uuid, tn, self));
        m.button(38, Items.of(Material.REDSTONE).name("&4Флаги Grim").lore("&7Что Grim прислал о игроке.").build(), Menu.Req.role(Role.MODERATOR, "kryvanta.anticheat.alerts"),
                (pl, c) -> flags(pl, uuid, tn, self));
        Gui.nav(m, back);
        m.open(p);

        String u = uuid.toString();
        plugin.data().activeWarns(u).thenCombine(plugin.data().history(u, 200), (w, h) -> new Object[]{w, h})
                .thenCombine(plugin.data().flagsSince(u, System.currentTimeMillis() - 86_400_000L), (a, f) -> new Object[]{a[0], a[1], f})
                .thenCombine(plugin.reports().countOpenAgainst(u), (a, r) -> new Object[]{a[0], a[1], a[2], r})
                .thenAccept(a -> Gui.main(plugin, () -> {
                    if (p.getOpenInventory().getTopInventory().getHolder() != m) return;
                    @SuppressWarnings("unchecked") List<PlayerData.Punishment> h = (List<PlayerData.Punishment>) a[1];
                    OfflinePlayer op = Bukkit.getOfflinePlayer(uuid);
                    List<String> lore = new ArrayList<>();
                    lore.add("&7Должность: " + (tr == null ? "&fигрок" : tr.color + tr.title));
                    lore.add("&7Статус: " + (online != null ? "&aонлайн" : "&7офлайн"));
                    if (op.getFirstPlayed() > 0) lore.add("&7Первый вход: &f" + Text.dateTime(op.getFirstPlayed(), plugin.settings().zone));
                    if (online == null && op.getLastSeen() > 0) lore.add("&7Был: &f" + Text.dateTime(op.getLastSeen(), plugin.settings().zone));
                    lore.add("&7Активных варнов: &e" + a[0]);
                    lore.add("&7Наказаний всего: &f" + h.size());
                    lore.add("&7Открытых жалоб на него: &f" + a[3]);
                    lore.add("&7Флагов Grim за сутки: " + ((Integer) a[2] > 0 ? "&c" : "&a") + a[2]);
                    if (plugin.freeze().isFrozen(uuid)) lore.add("&b❄ заморожен");
                    if (plugin.essentials().isMuted(uuid)) lore.add("&c✉ в муте");
                    if (plugin.essentials().isJailed(uuid)) lore.add("&c▦ в тюрьме");
                    m.set(4, Items.head(uuid, tn).name("&f&l" + tn).lore(lore).build());
                }));
    }

    /** Выполнить команду от имени сотрудника — её проверит Command Permission Manager и запишет в журнал. */
    private void run(Player p, String cmd) {
        p.closeInventory();
        p.performCommand(cmd);
    }

    private void reason(Player p, String type, String target, Consumer<String> then, Runnable back) {
        List<Gui.Entry> e = new ArrayList<>();
        for (String r : plugin.settings().list("reasons." + type)) {
            e.add(new Gui.Entry(Items.of(Material.PAPER).name("&f" + r).lore("&eВыбрать").build(), Menu.Req.onDuty(), (pl, c) -> then.accept(r)));
        }
        e.add(new Gui.Entry(Items.of(Material.WRITABLE_BOOK).name("&eСвоя причина").lore("&7Написать в чат").build(), Menu.Req.onDuty(),
                (pl, c) -> plugin.prompt().ask(pl, "Причина для " + target + ":", then)));
        Gui.list(plugin, p, "&8✦ &cПричина &8→ &f" + target, e, 0, true, back, null);
    }

    private void duration(Player p, String type, String target, Consumer<String> then, Runnable back) {
        List<Gui.Entry> e = new ArrayList<>();
        for (String d : plugin.settings().list("durations." + type)) {
            boolean perm = d.equalsIgnoreCase("perm");
            long ms = Text.parseDuration(d);
            e.add(new Gui.Entry(Items.of(perm ? Material.NETHERITE_INGOT : Material.CLOCK).name(perm ? "&4Навсегда" : "&f" + Text.duration(ms)).lore("&8" + d).build(),
                    Menu.Req.onDuty(), (pl, c) -> then.accept(d)));
        }
        if (!type.equals("ban") && !type.equals("jail")) {
            e.add(new Gui.Entry(Items.of(Material.BEDROCK).name("&cБез срока").build(), Menu.Req.onDuty(), (pl, c) -> then.accept("perm")));
        }
        Gui.list(plugin, p, "&8✦ &cСрок &8→ &f" + target, e, 0, true, back, null);
    }

    public void history(Player p, UUID uuid, String name, Runnable back) {
        plugin.data().history(uuid.toString(), 112).thenAccept(list -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            for (PlayerData.Punishment x : list) e.add(punishmentEntry(x, () -> history(p, uuid, name, back)));
            Gui.list(plugin, p, "&8✦ &eНаказания: &f" + name, e, 0, true, back, null);
        }));
    }

    public void recent(Player p, Runnable back) {
        plugin.data().recent(112).thenAccept(list -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            for (PlayerData.Punishment x : list) e.add(punishmentEntry(x, () -> recent(p, back)));
            Gui.list(plugin, p, "&8✦ &eПоследние наказания", e, 0, true, back, null);
        }));
    }

    private Gui.Entry punishmentEntry(PlayerData.Punishment x, Runnable reopen) {
        boolean active = x.active() && !x.expired();
        Material icon = switch (x.type().toUpperCase()) {
            case "BAN", "TEMPBAN", "IPBAN" -> Material.NETHERITE_SWORD;
            case "MUTE", "TEMPMUTE" -> Material.PAPER;
            case "KICK" -> Material.LEATHER_BOOTS;
            case "WARN" -> Material.YELLOW_DYE;
            case "JAIL" -> Material.IRON_BARS;
            case "FREEZE" -> Material.PACKED_ICE;
            default -> Material.BOOK;
        };
        List<String> lore = new ArrayList<>();
        lore.add("&7Игрок: &f" + x.name());
        lore.add("&7Кто: &f" + x.actor());
        lore.add("&7Когда: &f" + Text.dateTime(x.time(), plugin.settings().zone));
        if (x.durationMs() > 0) lore.add("&7Срок: &f" + Text.duration(x.durationMs()));
        if (x.reason() != null) lore.addAll(Text.wrap(x.reason(), 34, "&7Причина: &f"));
        lore.add(x.revokedBy() != null ? "&8Отменено: " + x.revokedBy() : active ? "&cАктивно" : "&8Истекло / неактивно");
        boolean canRevoke = active && x.revokedBy() == null;
        if (canRevoke) lore.add("&5Нажмите — отменить (SRAdmin)");
        ItemStackHolder h = new ItemStackHolder(Items.of(icon).name("&f#" + x.id() + " &c" + x.type().toUpperCase()).lore(lore).glow(active).build());
        if (!canRevoke) return Gui.Entry.info(h.item);
        return new Gui.Entry(h.item, Menu.Req.role(Role.SRADMIN, "kryvanta.punish.revoke"), (pl, c) ->
                Gui.confirm(plugin, pl, "&5Отменить наказание #" + x.id() + "?", h.item, "Отменить наказание", true, y -> plugin.data().revoke(y, x), reopen));
    }

    private record ItemStackHolder(org.bukkit.inventory.ItemStack item) {}

    private void notes(Player p, UUID uuid, String name, Runnable back) {
        plugin.data().notes(uuid.toString(), 100).thenAccept(list -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            e.add(new Gui.Entry(Items.of(Material.WRITABLE_BOOK).name("&a+ Добавить заметку").build(), Menu.Req.role(Role.SRADMIN, "kryvanta.notes"),
                    (pl, c) -> plugin.prompt().ask(pl, "Текст заметки о " + name + ":", t -> plugin.data().addNote(pl, uuid, name, t))));
            for (PlayerData.Note n : list) {
                List<String> lore = new ArrayList<>(Text.wrap(n.text(), 34, "&f"));
                lore.add("&8" + n.author() + ", " + Text.dateTime(n.time(), plugin.settings().zone));
                e.add(Gui.Entry.info(Items.of(Material.NAME_TAG).name("&dЗаметка #" + n.id()).lore(lore).build()));
            }
            Gui.list(plugin, p, "&8✦ &dЗаметки: &f" + name, e, 0, true, back, null);
        }));
    }

    private void logins(Player p, UUID uuid, String name, Runnable back) {
        boolean owner = plugin.roles().role(p) == Role.OWNER;
        plugin.data().logins(uuid.toString(), 112).thenAccept(list -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            for (PlayerData.Login l : list) {
                e.add(Gui.Entry.info(Items.of(Material.OAK_DOOR).name("&f" + Text.dateTime(l.joined(), plugin.settings().zone))
                        .lore("&7Вышел: &f" + (l.quit() > 0 ? Text.time(l.quit(), plugin.settings().zone) + " &8(" + Text.shortDuration(l.quit() - l.joined()) + ")" : "&aещё на сервере"),
                                "&7IP: &f" + (owner ? l.ip() : Text.maskIp(l.ip()))).build()));
            }
            Gui.list(plugin, p, "&8✦ &9Входы: &f" + name, e, 0, true, back, null);
        }));
    }

    private void flags(Player p, UUID uuid, String name, Runnable back) {
        plugin.data().flags(uuid.toString(), 112).thenAccept(list -> Gui.main(plugin, () -> {
            List<Gui.Entry> e = new ArrayList<>();
            for (PlayerData.Flag f : list) {
                List<String> lore = new ArrayList<>();
                lore.add("&7VL: &c" + (int) f.vl());
                lore.add("&7Когда: &f" + Text.dateTime(f.time(), plugin.settings().zone));
                if (f.verbose() != null) lore.addAll(Text.wrap(f.verbose(), 34, "&8"));
                e.add(Gui.Entry.info(Items.of(Material.REDSTONE).name("&4" + f.check()).lore(lore).build()));
            }
            Gui.list(plugin, p, "&8✦ &4Grim: &f" + name, e, 0, true, back, null);
        }));
    }

    public void frozen(Player p, Runnable back) {
        List<Gui.Entry> e = new ArrayList<>();
        for (FreezeService.Frozen f : plugin.freeze().all().values()) {
            boolean on = Bukkit.getPlayer(f.uuid()) != null;
            e.add(new Gui.Entry(Items.head(f.uuid(), f.name()).name("&b" + f.name()).lore("&7Заморозил: &f" + f.by(),
                    "&7С: &f" + Text.dateTime(f.since(), plugin.settings().zone), on ? "&aонлайн" : "&7офлайн", "", "&eНажмите — разморозить").build(),
                    Menu.Req.role(Role.HELPER, "kryvanta.freeze"), (pl, c) -> {
                        pl.closeInventory();
                        pl.performCommand("unfreeze " + f.name());
                    }));
        }
        Gui.list(plugin, p, "&8✦ &bЗамороженные", e, 0, true, back, null);
    }

    public void bans(Player p, Runnable back) {
        List<Gui.Entry> e = new ArrayList<>();
        org.bukkit.ban.ProfileBanList list = Bukkit.getBanList(org.bukkit.BanList.Type.PROFILE);
        for (BanEntry<?> b : list.getEntries()) {
            Object t = b.getBanTarget();
            String n = t instanceof com.destroystokyo.paper.profile.PlayerProfile pp ? pp.getName()
                    : t instanceof PlayerProfile bp ? bp.getName() : null;
            if (n == null) continue;
            e.add(new Gui.Entry(Items.of(Material.NETHERITE_SWORD).name("&c" + n).lore("&7Кто: &f" + b.getSource(),
                    "&7Когда: &f" + (b.getCreated() == null ? "?" : Text.dateTime(b.getCreated().getTime(), plugin.settings().zone)),
                    "&7До: &f" + (b.getExpiration() == null ? "навсегда" : Text.dateTime(b.getExpiration().getTime(), plugin.settings().zone)),
                    "&7Причина: &f" + Text.cut(String.valueOf(b.getReason()), 40), "", "&eНажмите — разбанить").build(),
                    Menu.Req.role(Role.ADMIN, null), (pl, c) -> Gui.confirm(plugin, pl, "&aРазбанить " + n + "?", Items.of(Material.NETHERITE_SWORD).name("&c" + n).build(),
                    "Разбанить", true, x -> run(x, "unban " + n), () -> bans(pl, back))));
        }
        Gui.list(plugin, p, "&8✦ &cБаны", e, 0, true, back, null);
    }
}
