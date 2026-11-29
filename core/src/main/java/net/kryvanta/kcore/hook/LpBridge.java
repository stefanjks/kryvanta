package net.kryvanta.kcore.hook;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.context.ContextConsumer;
import net.luckperms.api.context.ContextSet;
import net.luckperms.api.context.ImmutableContextSet;
import net.luckperms.api.event.EventSubscription;
import net.luckperms.api.event.user.UserDataRecalculateEvent;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.matcher.NodeMatcher;
import net.luckperms.api.node.types.InheritanceNode;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Всё общение с LuckPerms. Класс загружается только если LuckPerms установлен.
 * Должность берётся из групп, в которых игрок состоит напрямую. Конфигурацию LuckPerms плагин не сбрасывает:
 * меняет группы только командой /setrole и только на группы должностей.
 */
public final class LpBridge {
    public static final String WORK_CONTEXT = "kryvanta-work";

    private final LuckPerms lp;
    private ContextCalculator<Player> calculator;
    private EventSubscription<UserDataRecalculateEvent> sub;

    public LpBridge() {
        this.lp = LuckPermsProvider.get();
    }

    /** Группы, в которых игрок состоит напрямую (только загруженные пользователи — онлайн). */
    public Set<String> directGroups(UUID uuid) {
        User u = lp.getUserManager().getUser(uuid);
        if (u == null) return Set.of();
        return groupsOf(u);
    }

    private static Set<String> groupsOf(User u) {
        Set<String> out = new HashSet<>();
        for (InheritanceNode n : u.getNodes(NodeType.INHERITANCE)) {
            if (!n.hasExpired() && n.getValue()) out.add(n.getGroupName().toLowerCase(Locale.ROOT));
        }
        return out;
    }

    public CompletableFuture<Set<String>> loadGroups(UUID uuid) {
        return lp.getUserManager().loadUser(uuid).thenApply(LpBridge::groupsOf);
    }

    /** Все пользователи, состоящие в этих группах напрямую: uuid → группы. */
    public CompletableFuture<Map<UUID, Set<String>>> members(Collection<String> groups) {
        Map<UUID, Set<String>> out = new HashMap<>();
        CompletableFuture<?>[] all = groups.stream().map(g -> lp.getUserManager()
                .searchAll(NodeMatcher.key(InheritanceNode.builder(g).build()))
                .thenAccept(map -> {
                    synchronized (out) {
                        for (UUID id : map.keySet()) out.computeIfAbsent(id, k -> new HashSet<>()).add(g.toLowerCase(Locale.ROOT));
                    }
                })).toArray(CompletableFuture[]::new);
        return CompletableFuture.allOf(all).thenApply(v -> out);
    }

    public CompletableFuture<String> lookupName(UUID uuid) {
        return lp.getUserManager().lookupUsername(uuid);
    }

    public boolean groupExists(String group) {
        return lp.getGroupManager().getGroup(group) != null;
    }

    /** Убрать группы remove и добавить add (null — только убрать). */
    public CompletableFuture<Void> setGroups(UUID uuid, Collection<String> remove, String add) {
        return lp.getUserManager().modifyUser(uuid, user -> {
            for (String g : remove) {
                user.data().clear(n -> n instanceof InheritanceNode in && in.getGroupName().equalsIgnoreCase(g));
            }
            if (add != null) user.data().add(InheritanceNode.builder(add).build());
        });
    }

    public String prefix(Player p) {
        try {
            String s = lp.getPlayerAdapter(Player.class).getMetaData(p).getPrefix();
            return s == null ? "" : s;
        } catch (Throwable t) {
            return "";
        }
    }

    /** Контекст kryvanta-work=true/false: права «только на смене» в LuckPerms. */
    public void registerContext(Predicate<Player> working) {
        calculator = new ContextCalculator<>() {
            @Override
            public void calculate(Player target, ContextConsumer consumer) {
                consumer.accept(WORK_CONTEXT, working.test(target) ? "true" : "false");
            }

            @Override
            public ContextSet estimatePotentialContexts() {
                return ImmutableContextSet.builder().add(WORK_CONTEXT, "true").add(WORK_CONTEXT, "false").build();
            }
        };
        lp.getContextManager().registerCalculator(calculator);
    }

    public void signal(Player p) {
        try {
            lp.getContextManager().signalContextUpdate(p);
        } catch (Throwable ignored) {
        }
    }

    public void onUserChange(Plugin plugin, Consumer<UUID> consumer) {
        sub = lp.getEventBus().subscribe(plugin, UserDataRecalculateEvent.class, e -> consumer.accept(e.getUser().getUniqueId()));
    }

    public void close() {
        if (calculator != null) lp.getContextManager().unregisterCalculator(calculator);
        if (sub != null) sub.close();
    }

    public List<String> allGroups() {
        return lp.getGroupManager().getLoadedGroups().stream().map(g -> g.getName()).sorted().toList();
    }
}
