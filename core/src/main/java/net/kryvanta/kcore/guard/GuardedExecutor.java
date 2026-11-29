package net.kryvanta.kcore.guard;

import java.util.List;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.command.TabExecutor;

/**
 * Обёртка исполнителя чужой команды: сначала проверка KRYVANTA CORE, потом сама команда.
 * Ловит запуск из GUI и других плагинов (performCommand / dispatchCommand), куда чат-событие не доходит.
 * Подсказки по Tab передаются оригиналу без изменений.
 */
public final class GuardedExecutor implements TabExecutor {
    private final CommandGuard guard;
    private final CommandExecutor delegate;

    GuardedExecutor(CommandGuard guard, CommandExecutor delegate) {
        this.guard = guard;
        this.delegate = delegate;
    }

    CommandExecutor delegate() {
        return delegate;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!guard.checkWrapped(sender, command, label, args)) return true;
        return delegate.onCommand(sender, command, label, args);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return delegate instanceof TabCompleter tc ? tc.onTabComplete(sender, command, label, args) : null;
    }
}
