# Аудит сервера ✦ KRYVANTA ✦ перед установкой KRYVANTA CORE 2.0

Дата: 29.11.2026. Сервер: `Blogger_Finch39_20` (Nexuz #624), Paper **1.21.11-132**, Java 25, offline-mode.
Как проверял: консоль (`plugins`, `version`, `help`, `lp`), файлы `plugins/*`, `logs/latest.log`, конфиги.
Ничего не удалял и не отключал до подтверждения владельца.

**После подтверждения (29.11, вечер):** бэкап `before-kryvanta-core-2-2026-11-29` (16,9 ГБ) и экспорт LuckPerms; удалены неактивные `KryvantaCore-1.1.0.jar.bak` и `KryvantaCore-1.2.0.jar.1`; установлен Plasmo Voice 2.1.17, игрокам выданы `pv.activation.proximity`, `pv.list`, `pv.reconnect`, Helper — `pv.mute`, `pv.mutelist`. Загрузить jar KRYVANTA CORE через панель не удалось: Nexuz отклоняет любые `.jar` (ошибка 500), поэтому StaffSystem оставлен включённым до загрузки нового плагина.

## 0. Что сломано прямо сейчас

| Что | Последствие | Что сделано |
|---|---|---|
| LuckPerms не работал с 14:54 до 17:46 МСК: jar положили в `plugins/` в 15:07, после запуска сервера | Ни у кого не было рангов и прав. KryvantaCreators не запускался, VIP-модуль Kryvanta был выключен | Сервер перезапущен в 17:46 (с разрешения). LuckPerms 5.5.88 и KryvantaCreators работают |
| Grim шлёт флаги командой `kryvanta acflag …` (`GrimAC/punishments.yml`) для KryvantaCore 1.2.0, а он выключен | Команда уходит в `/kryvanta` плагина Kryvanta 2.0, флаги теряются | KRYVANTA CORE 2.0 снова принимает эти флаги, `punishments.yml` менять не нужно |
| Kryvanta 2.0 каждые 30 с пишет «Сайт недоступен» | Мусор в консоли: Nexuz не достаёт до Vercel | Не трогал, вопрос сайта |

## 1. Полный список плагинов (35 загружено)

| Плагин | Версия | Назначение | Команды | Права | GUI | LuckPerms | 1.21.11 | Конфликты / замечания |
|---|---|---|---|---|---|---|---|---|
| AuthMe | 6.0.1-b2770 | Вход по паролю (пиратка) | /login, /register, /authme | authme.* | нет | через Vault | да | `protectInventory` выключен: нужен отдельный PacketEvents |
| Backuper | 4.1.3 | Автобэкапы (каждый день в 21:00 по времени сервера) | /backuper | backuper.* | нет | права | да | — |
| ChatSentinel | 2.0.3 | Фильтр чата (спам, мат) | /chatsentinel | chatsentinel.* | нет | права | да | — |
| Chunky | 1.4.40 | Прогрузка мира | /chunky | chunky.* | нет | права | да | — |
| CoreProtect | CE 24.1 | Лог блоков, откаты | /co | coreprotect.* | нет | права | да | **не трогать** |
| CustomEnchantments | 1.0.0 | Свои зачарования | — | — | нет | — | да | — |
| **Essentials** | 2.22.0 | **Баны, муты, тюрьма, кик, vanish, tp, gamemode, invsee, heal, экономика KRY** | /ban /tempban /banip /unban /unbanip /mute (/unmute — алиас), /kick, /togglejail (/jail, /unjail), /vanish, /invsee, /enderchest, /tp /tphere /tppos, /heal /feed /clear, /gamemode … | essentials.* | нет | Vault + LP | да | /ec перехватил Kryvanta (VIP эндер-сундук) |
| EssentialsChat | 2.22.0 | Формат чата с префиксом LuckPerms | — | essentials.chat.* | нет | префиксы Vault | да | **Дубль**: Kryvanta 2.0 тоже форматирует чат (`chat-format`) |
| GSit | 3.8.0 | /sit /lay /crawl | /gsit /glay /gcrawl … | gsit.* | нет | права | да | — |
| **GrimAC** | 2.3.74 | **Античит** | /grim | grim.* | нет | права (grim.alerts у helper) | да | Предупреждает: ViaBackwards на 1.21.2+ не поддерживается (старые клиенты → ложные флаги). **Не трогать** |
| InvSee | 1.1.0 (свой) | Просмотр инвентаря | /inv | invsee.use | да | права | да | Дублирует Essentials /invsee и /enderchest |
| InventoryRollbackPlus | 1.8.5 | Возврат инвентаря после смерти | /ir | inventoryrollbackplus.* | да | права | да | — |
| Kryvanta | 2.0.0 (свой) | Сайт, VIP, `/link`, VIP-верстаки, префиксы, **шапка таба, сайдбар, формат чата** | /kvip /link /vip /viprewards /vipsettings /ec /craft /board /kryvanta … | kryvanta.vip.* и др. | да | LP API (VIP-группа) | да | **Дубль TAB**: свои команды в табе (273 блокировки в `TAB/anti-override.log`), своя шапка и сайдбар (у TAB тоже включены). Дубль формата чата с EssentialsChat |
| KryvantaAIBridge | 1.1.0 (свой) | Мост к стриму KRYVANTA LIVE | /krybridge | — | нет | — | да | — |
| KryvantaCreators | 1.0.0 (свой) | Программа блогеров | /creatoradmin /creator /announce /live … | kryvanta.creator.* | да | **зависит от LP** | да | До 17:46 не запускался (не было LP) |
| KryvantaNewbieGuard | 1.0.1 (свой) | Защита новичков, /kchest | /newbie /kchest | — | нет | — | да | — |
| KryvantaSpawn | 1.0.0 (свой) | Спавн | /spawn /setspawn | kryvanta.spawn.* | нет | — | да | — |
| KryvantaSurvival | 1.0.0 (свой) | Задания, события, поселения, /menu | /menu /quests /ksurv … | kryvanta.survival.* | да | права | да | — |
| **LuckPerms** | 5.5.88 | **Права и должности** | /lp | luckperms.* | веб-редактор | — | да | **не трогать**. Проблемы прав — раздел 4 |
| Marry | 2.1.1 | Браки | /marry /divorce | marry.* | да | — | да | — |
| Multiverse-Core / Portals | 5.8.2 / 5.3.0 | Миры и порталы | /mv /mvp | multiverse.* | нет | права | да | — |
| NEARAntiCheat | 1.0.0 (свой) | Второй античит, «осторожные проверки» | /ac (меню) | — | да | — | да | **Работает параллельно с Grim**: два античита на одни нарушения |
| NearoHub | 1.0.0 (свой) | Хаб, порталы | /hub /sethub /nearohub /ncmd | nearohub.* | нет | — | да | /back уступил Essentials (у NearoHub остался `nearohub:back`) |
| Papermatica | 1.0.0-SNAPSHOT | Поддержка Litematica | /papermatica | — | нет | — | да | — |
| PlaceholderAPI | 2.12.3 | Плейсхолдеры | /papi | — | нет | расширение luckperms | да | — |
| SkinsRestorer | 15.12.6 | Скины на пиратке | /skin | skinsrestorer.* | да | права | да | — |
| **StaffSystem** | 1.0.0 | **Персонал: смены, меню, роли** | /work /staffmenu /ownermenu /setrole /sc /check /ipbind /ipunbind /prefix | staffsystem.* | да | своя ролевая система **мимо LP**, перехватывает `%luckperms_prefix%` | да | **Полностью пересекается с KRYVANTA CORE 2.0** — раздел 2 |
| **TAB** | 6.2.1 | **Таб, ники над головой, сайдбар** | /tab, /sb | tab.* | нет | `%luckperms_prefix%` | да | Главный по табу. Блокирует чужие команды (Kryvanta, StaffSystem) |
| Vault (VaultUnlocked) | 2.20.3 | Мост экономики и прав | — | — | — | — | да | — |
| ViaVersion / ViaBackwards | 5.12.3 | Вход с других версий | /viaver | — | — | — | да | См. Grim |
| voicechat | 2.6.25 | Simple Voice Chat | /voicechat | voicechat.* | — | права | да | Папка `PlasmoVoice` без jar — остаток старого мода |
| WorldEdit / WorldGuard | 7.4.6 / 7.0.17 | Редактирование, регионы | //…, /rg | worldedit.*, worldguard.* | нет | права | да | — |

**Не загружаются (лежат в plugins):** `KryvantaCore-1.1.0.jar.bak`, `KryvantaCore-1.2.0.jar.1`, папка `PlasmoVoice`.

## 2. Два административных плагина и Grim

### KryvantaCore 1.2.0 — выключен (переименован в `.jar.1`)
- Был основным ядром модерации: жалобы (`/report`, `/reports`, лимиты), предупреждения с истечением, freeze с разрешёнными командами, история наказаний,
  приём флагов Grim (`kryvanta acflag`) с очками подозрительности, свой античит (выключен), детектор иксрея по рудам (выключен), закрытие Незера/Энда (worldlock), рубка деревьев (timber), экран вайтлиста, /ktp с журналом.
- Права, которые до сих пор выданы в LuckPerms: `kryvanta.punish.*`, `kryvanta.freeze`, `kryvanta.reports`, `kryvanta.staff.notify`, `kryvanta.staffmenu`, `kryvanta.moderation`, `kryvanta.owner`, `kryvanta.anticheat.alerts`.
- **Данные:** `plugins/KryvantaCore/kryvanta.db` — таблицы `punishments`, `reports`, `freezes`, `ac_events`, `mining_totals`, `placed_ores`. Это важная история, её не трогаю.
- Исходников нет ни в репозитории, ни в чатах, скачать jar с хостинга в мою среду нельзя. Поэтому 2.0 написан заново,
  **на той же базе `kryvanta.db` и с теми же правами**: история жалоб, наказаний и заморозок продолжится.

### StaffSystem 1.0.0 — работает
- Смены `/work` (считает только общее время, без истории сессий), `/staffmenu`, `/ownermenu`, `/setrole <ник> moder|admin|ga|owner|none`, `/sc`,
  `/check` (вызов на проверку с таймером), `/ipbind` (привязка сотрудника к IP), `/prefix` (личные префиксы), защита сотрудников от урона.
- Роли хранит **у себя** (`data.yml`: 3 игрока с ролью owner), а не в LuckPerms. Регистрирует `%staff_prefix%` и подменяет `%luckperms_prefix%`.
- История: 3 записи тюрьмы в `data.yml`.

### GrimAC 2.3.74
- Ловит нарушения сам, алерты получают все с `grim.alerts` (сейчас группа helper и выше), история — `/grim history <ник>`.
- KRYVANTA CORE его **не заменяет и не выключает**: принимает его флаги (ту же команду `kryvanta acflag`), пишет в журнал, показывает в профиле игрока
  и уведомляет персонал на смене. Кнопки меню вызывают `/grim history`, `/grim alerts`, `/grim spectate`.

## 3. Что оставить, что перенести, что можно убрать

**Оставить как есть:** LuckPerms, TAB, GrimAC, CoreProtect, Essentials (+Chat), InventoryRollbackPlus, AuthMe, все игровые плагины.

**Перенести в KRYVANTA CORE 2.0:**

| Откуда | Функция | Как в 2.0 |
|---|---|---|
| StaffSystem | `/work`, смены | Staff Mode с историей каждой сессии, рестартами, отчётами |
| StaffSystem | `/staffmenu`, `/ownermenu` | 7 меню должностей + `/stafftime` |
| StaffSystem | `/setrole` | `/setrole` через группы LuckPerms (своих ролей мимо LP нет) |
| StaffSystem | `/sc` | `/staffchat` (алиас `/sc`) |
| StaffSystem | `/check`, защита от урона, `/ipbind` | `/freeze [мин]`, неуязвимость на смене, привязка IP при входе в Staff Mode |
| KryvantaCore 1.2.0 | жалобы, варны, freeze, история, флаги Grim | те же таблицы `kryvanta.db`, те же права `kryvanta.*` |
| — | баны, муты, тюрьма, vanish, tp | **не переносятся**: остаются в Essentials, KRYVANTA CORE вызывает его команды и проверяет доступ |

**Не переносятся** (нет исходников, и они выключены вместе с 1.2.0): timber, worldlock, детектор иксрея, свой античит, экран вайтлиста. Если они нужны — это отдельная задача.

**Кандидаты на удаление — только с твоего разрешения** (перед этим бэкап jar и папки):

| Кандидат | Почему не нужен | Риск |
|---|---|---|
| StaffSystem 1.0.0 | Все функции в 2.0. Занимает `/work`, `/staffmenu`, `/ownermenu`, `/sc`, `/setrole` — без отключения 2.0 не сможет взять эти команды | 3 записи тюрьмы переношу в базу 2.0. Роли owner у тех же 3 игроков уже есть в LuckPerms |
| `KryvantaCore-1.1.0.jar.bak`, `KryvantaCore-1.2.0.jar.1` | Заменяет 2.0, не загружаются | Нет. Папку `plugins/KryvantaCore` с базой **оставляю** |
| ~~Папка `PlasmoVoice`~~ | **Не удалять:** по просьбе владельца поставлен Plasmo Voice 2.1.17 (UDP на порту игры 41058), папка с его config.toml используется | — |
| InvSee 1.1.0 (`/inv`) | Дублирует `/invsee` и `/enderchest` из Essentials | Им пользуется владелец. Решай сам |
| NEARAntiCheat 1.0.0 | Второй античит рядом с Grim | Не знаю, что он ловит такого, чего не ловит Grim. Предлагаю сначала посмотреть его журнал |

**Настройки, не удаление (тоже с твоего разрешения):** в `plugins/Kryvanta/config.yml` выключить `tab.enabled`, `sidebar.enabled` и формат чата — таб и сайдбар рисует TAB, чат форматирует EssentialsChat.

## 4. LuckPerms: найденные проблемы (ничего не менял)

- Группы: `owner(100) → admin → moderator(30) → helper(20) → default`, плюс `kryvanta_vip`, `twitch`, `youtube`, `tiktok`, `media`, пустая `lox`. Треков нет.
  Групп `sradmin`, `tech`, `techadmin` нет. Сотрудников в helper/moderator/admin нет, в owner — finch39, vind1corn, **kry_cam**.
- **kry_cam (камера стрима) — в группе owner**, то есть с `*`. На пиратском сервере это риск: кто узнает пароль AuthMe камеры, получит всё.
- **admin** может выдавать себе группы (`luckperms.user.parent.add`, `luckperms.user.permission.set`), имеет `minecraft.command.op/deop/give`, `minecraft.command.*`, `essentials.*` — то есть сам может стать владельцем.
  У admin нет веса (в meta `weight=30`, как у moderator).
- **helper** имеет `essentials.give`, `minecraft.command.give`, `essentials.gamemode`, `bukkit.command.restart`.
- **moderator** имеет `essentials.ban`, `essentials.tempban`, `essentials.unban`, `essentials.tp` — по ТЗ это уровень Admin.
- У helper и admin есть «битые» права `minecraft.command.gamemode` с мусорными контекстами (`server=lp`, `server=set`…) — следы неудачной команды.
- У `default` стоит `*` = false: всё, что не выдано явно, запрещено.

KRYVANTA CORE 2.0 закрывает всё это **на своей стороне**: `/op`, `/deop`, `/lp`, `/give`, `/stop`, `/gamemode 0/1`, разрешены только Owner, баны — только с Admin,
и только в Staff Mode, независимо от того, что выдано в LuckPerms. Чистку самих прав в LuckPerms предлагаю отдельно (`docs/LUCKPERMS.md`), без сброса.

## 5. Конфликты

1. StaffSystem ↔ KRYVANTA CORE: одинаковые команды. Решение — отключить StaffSystem (с разрешения).
2. TAB ↔ Kryvanta 2.0 ↔ StaffSystem: три системы префиксов в табе. Решение — префиксы только у TAB (`%luckperms_prefix%`), рабочий префикс 2.0 ставит через API TAB временно, LuckPerms не меняет.
3. EssentialsChat ↔ Kryvanta 2.0: два формата чата.
4. Grim ↔ NEARAntiCheat: два античита.
5. Grim → `kryvanta acflag` уходит не в тот плагин (исправляется установкой 2.0).
6. Kryvanta `/ec` перекрывает алиас Essentials (Essentials `/enderchest` работает).
7. ViaBackwards на 1.21.11 — Grim предупреждает о ложных срабатываниях на старых клиентах.

## 6. Итоговая архитектура

| Функция | Отвечает |
|---|---|
| Права и должности | **LuckPerms** (helper, moderator, admin, sradmin, tech, techadmin, owner) |
| Таб, ник над головой, сайдбар | **TAB** (обычный префикс из LuckPerms; на смене — рабочий префикс через API TAB) |
| Формат чата | **EssentialsChat** |
| Античит | **GrimAC** (флаги → журнал и уведомления KRYVANTA CORE) |
| Баны, муты, тюрьма, кик, vanish, invsee, tp, gamemode, heal | **Essentials** (KRYVANTA CORE проверяет доступ и пишет в журнал) |
| Логи блоков и откаты | **CoreProtect** |
| Откат инвентаря | **InventoryRollbackPlus** |
| Жалобы, предупреждения, freeze, профиль игрока, заметки | **KRYVANTA CORE** (база KryvantaCore 1.2.0) |
| Staff Mode, меню должностей, контроль команд, staff-чат | **KRYVANTA CORE** |
| Рабочее время и Owner Analytics | **KRYVANTA CORE** |
| История действий персонала | **KRYVANTA CORE** (единый журнал: команды, наказания, отказы, флаги Grim) + CoreProtect для блоков |
