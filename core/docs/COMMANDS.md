# Таблица команд KRYVANTA CORE 2.0

«Смена» — нужен рабочий режим `/work`. Должность «и выше» — в своей ветке (модерация: Helper → Moderator → Admin → SRAdmin;
техника: Tech → TechAdmin). Owner может всё. Правила меняются в `plugins/KryvantaCore/commands.yml`.

## Команды KRYVANTA CORE

| Команда | Кто | Смена | Право LuckPerms | Что делает |
|---|---|---|---|---|
| `/work` | любой сотрудник | — | `kryvanta.work` (для входа) | Меню KRYVANTA STAFF SYSTEM, начало и конец смены |
| `/helpermenu` | Helper | да | `kryvanta.menu.helper` | Меню Helper |
| `/modmenu` | Moderator | да | `kryvanta.menu.moderator` | Меню Moderator |
| `/adminmenu` | Admin | да | `kryvanta.menu.admin` | Меню Admin |
| `/sradminmenu` | SRAdmin | да | `kryvanta.menu.sradmin` | Меню SRAdmin |
| `/techmenu` | Tech | да | `kryvanta.menu.tech` | Техническая панель |
| `/techadminmenu` | TechAdmin | да | `kryvanta.menu.techadmin` | Техническая панель + настройки ядра |
| `/ownermenu` | Owner | да | — | Меню владельца, открывает все меню |
| `/stafftime [today\|yesterday\|week\|month\|all\|online]` | Owner и кому он разрешил | — | — | Рабочее время персонала |
| `/stafftime grant\|revoke <ник>` | Owner | — | — | Разрешить или запретить просмотр статистики |
| `/staffchat <текст>`, `/sc` | Helper / Tech и выше | да | `kryvanta.staffchat` | Чат персонала (без текста — режим «всё в staff-чат») |
| `/report <ник> [причина]` | все игроки | — | `kryvanta.report` (по умолчанию да) | Жалоба (без причины — выбор категории в меню) |
| `/reports [номер\|all]` | Moderator | да | `kryvanta.reports` | Жалобы: взять в работу, решить, отклонить |
| `/freeze <ник> [минуты] [причина]` | Helper | да | `kryvanta.freeze` | Заморозить для проверки |
| `/unfreeze <ник>` | Helper | да | `kryvanta.freeze` | Разморозить |
| `/playerinfo <ник>`, `/pinfo` | Helper (полный профиль — Admin) | да | `kryvanta.punish.info` (`.full`) | Профиль: статус, наиграно, варны, жалобы, флаги Grim; Admin — история наказаний и входов |
| `/warn <ник> <причина>` | Moderator | да | `kryvanta.punish.warn` | Предупреждение (сгорает через 30 дней) |
| `/history <ник>` | Moderator | да | `kryvanta.punish.history` | История наказаний (SRAdmin — отмена) |
| `/tempmute <ник> <время> [причина]` | Moderator | да | `kryvanta.punish.mute` | Временный мут через Essentials |
| `/setrole <ник> <должность\|none>` | SRAdmin (Helper, Moderator), TechAdmin (Tech), Owner (все) | да | `kryvanta.setrole` | Должность через группы LuckPerms |
| `/staffnote <ник> <текст>` | SRAdmin | да | `kryvanta.notes` | Внутренняя заметка об игроке |
| `/ipbind <ник> <ip>`, `/ipunbind <ник>` | Owner, консоль | да | — | Привязка IP сотрудника (смена только с этого IP) |
| `/kcore [status\|reload\|selftest]` | персонал / TechAdmin / Owner | да | — | Статус, перечитать конфиги, самопроверка |

## Команды других плагинов под контролем

| Команда | Плагин | Должность | Смена |
|---|---|---|---|
| `/mute` (повторный `/mute` по замученному = снятие мута — только Admin) | Essentials | Helper | да |
| `/kick` | Essentials | Helper | да |
| `/jail`, `/unjail` (`/togglejail`) | Essentials | Helper | да |
| `/co` | CoreProtect | Helper | да |
| `/grim` | GrimAC | Helper | да |
| `/vmute`, `/vmutelist` | Plasmo Voice | Helper | да |
| `/vanish` | Essentials | Moderator | да |
| `/invsee`, `/enderchest`, `/inv` | Essentials, InvSee | Moderator | да |
| `/ir` | InventoryRollbackPlus | Moderator | да |
| `/socialspy` | Essentials | Moderator | да |
| `/gamemode 3` (`/gmsp`, `/spectator`) | Essentials / ванилла | Moderator | да |
| `/ban`, `/tempban`, `/banip`, `/unban`, `/unbanip`, `/unmute`, `/vunmute` | Essentials, Plasmo Voice | Admin | да |
| `/tp`, `/tphere`, `/tppos`, `/tpo`, `/tpohere`, `/heal`, `/feed`, `/clear` | Essentials | Admin | да |
| `/gamemode 0/1/2`, режим другому игроку, `/gmc`, `/gms`, `/gmt` | Essentials / ванилла | Owner | да |
| `/op`, `/deop`, `/lp` (`/luckperms`, `/perms`), `/give`, `/effect`, `/potion`, `/tpall`, `/stop`, `/restart`, `/reload`, `/execute`, `/sudo`, `/whitelist`, `/eco`, `/essentials`, `/kill`, `/item`, `/enchant`, `/xp`, `/god`, `/fly`, `/speed`, `/paper`, `/spigot`, `/vreload` | разные | Owner | да |

Командные блоки: все команды из таблицы запрещены (`security.command-blocks: block`).
