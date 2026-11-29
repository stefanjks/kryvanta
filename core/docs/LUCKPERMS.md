# LuckPerms для KRYVANTA CORE 2.0

Должность = группа LuckPerms, в которой игрок состоит **напрямую** (owner → OWNER, sradmin → SRADMIN …; группы
настраиваются в `config.yml → roles`). Право вида `kryvanta.role.*` должность не даёт — так нельзя случайно «выдать должность» правом.

Конфигурацию LuckPerms плагин не сбрасывает. Сам он меняет только группы должностей через `/setrole`.

## Что выполнить (docs/lp-setup.txt)

Только добавляет: группы `sradmin` (над admin), `tech`, `techadmin`, вес admin = 40, наборы прав KRYVANTA и недостающие права
Essentials (`essentials.togglejail` для Helper — по ТЗ Helper сажает в тюрьму).

## Наборы прав (plugin.yml)

| Набор | Что внутри |
|---|---|
| `kryvanta.bundle.helper` | work, menu.helper, staffchat, staff.notify, freeze, punish.info, anticheat.alerts |
| `kryvanta.bundle.moderator` | helper + menu.moderator, reports, punish.warn, punish.mute, punish.history |
| `kryvanta.bundle.admin` | moderator + menu.admin, punish.info.full |
| `kryvanta.bundle.sradmin` | admin + menu.sradmin, punish.revoke, notes, setrole, staff.manage, staff.control, staff.alerts |
| `kryvanta.bundle.tech` | work, menu.tech, staffchat, staff.notify, tech |
| `kryvanta.bundle.techadmin` | tech + menu.techadmin, tech.admin, setrole, staff.manage, staff.control |
| `kryvanta.bundle.owner` | всё (у owner и так `*`) |

Права KryvantaCore 1.2.0, которые уже выданы (`kryvanta.punish.*`, `kryvanta.freeze`, `kryvanta.reports`,
`kryvanta.staff.notify`, `kryvanta.anticheat.alerts`), используются дальше с тем же смыслом.

## Права «только на смене»

Плагин добавляет в LuckPerms контекст `kryvanta-work` (`true` на смене, `false` вне её). Им можно выдавать права,
которые должны работать только в рабочем режиме, например:

```
lp group helper permission set grim.alerts true kryvanta-work=true
```

Это дополнительный слой: служебные команды из `commands.yml` и так закрыты вне смены.

## Найдено при аудите (не менялось, нужно ваше решение)

| Что | Риск | Предложение |
|---|---|---|
| `kry_cam` (камера стрима) в группе owner | с паролем AuthMe камеры можно получить `*` | вывести из owner, дать отдельную группу с нужными правами |
| admin: `luckperms.user.parent.add`, `luckperms.user.permission.set`, `minecraft.command.op/deop/give` | Admin может сделать себя владельцем через LuckPerms | убрать (KRYVANTA CORE и так запрещает Admin `/lp` и `/op`) |
| helper: `essentials.give`, `minecraft.command.give`, `bukkit.command.restart`, `essentials.gamemode` | лишние права | убрать |
| helper и admin: `minecraft.command.gamemode` с контекстами `server=lp`, `server=set`… | мусор от неудачной команды | удалить эти записи |
| пустая группа `lox` | — | удалить |
