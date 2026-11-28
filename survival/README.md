# ✦ KryvantaSurvival ✦

Новые игровые системы сервера **✦ KRYVANTA ✦** (Paper 1.21.11, Java 21+). Отдельный плагин рядом с
Kryvanta 2.0.0, KryvantaCore, KryvantaCreators и другими. Существующие плагины, ранги LuckPerms, префиксы,
экономика и базы данных не меняются.

* **Экономика**: используется существующая KRY — EssentialsX Economy через Vault. Своей валюты нет.
* **Данные**: `plugins/KryvantaSurvival/data.db` (SQLite). Все выплаты и списания пишутся в таблицу `ledger`
  с уникальным ключом, поэтому одну и ту же награду нельзя получить дважды (повторный клик, лаг, перезапуск).
* **Миры**: `kryvanta_events` (арены событий) и `kryvanta_dungeons` (подземелья). Это пустые миры.
  Основной мир и постройки игроков они не трогают.

## Установка

1. Сделай бэкап сервера (Nexuz → «Бэкапы»).
2. Положи `KryvantaSurvival-1.0.0.jar` в `plugins/`. Нужны Vault (VaultUnlocked), EssentialsX и LuckPerms; WorldGuard и PlaceholderAPI необязательны.
3. Перезапусти сервер. Создадутся `config.yml`, `quests.yml`, `achievements.yml` и два мира событий.
4. Проверь в консоли: `ksurv status` и `ksurv selftest` (самопроверка, ничего не платит).
5. Права: по умолчанию игрокам доступно всё нужное, OP получают админ-права. Модераторам для
   подтверждения голосов: `lp group moderator permission set kryvanta.survival.vote.approve true`.

Сборка: `cd survival && mvn package` → `target/KryvantaSurvival-1.0.0.jar` (GitHub Actions собирает
артефакт `KryvantaSurvival` при каждом пуше).

## Команды игроков

| Команда | Что делает |
|---|---|
| `/menu` | Главное меню: задания, голосование, события, поселения, контракты, подземелья, профессии, достижения, профиль, топ |
| `/quests`, `/daily` | Задания (ежедневные, еженедельные, особые, события, сообщество, поселение, профессия) |
| `/vote` (`check`, `request`) | ❤️ Поддержи KRYVANTA! — ссылка, проверка голоса, заявка администратору |
| `/events` (`join`, `leave`) | События и вход на арену |
| `/settlement …` | Поселения: `create`, `invite`, `accept`, `leave`, `kick`, `promote`, `demote`, `transfer`, `desc`, `deposit`, `withdraw`, `claim`, `unclaim`, `info`, `disband confirm` |
| `/contracts` (`mine`) | Доска контрактов |
| `/contract gather/deliver/find <кол-во> <награда>` | Контракт на предмет из руки |
| `/contract build <награда> <описание>` | Контракт на постройку |
| `/dungeon` (`invite`, `accept`, `leave`, `start`) | Подземелья и группа до 4 игроков |
| `/profession [название]` | Профессии |
| `/achievements` | Достижения и титулы |
| `/profile [ник]` | Профиль игрока |
| `/leaders` | Топ игроков (`/top` занят Essentials) |
| `/rep <ник>` | Уважение игроку. Если «спасибо» говорит новичок, засчитывается «Помочь новичку» |

## Команды администрации (`/ksurv`)

`reload` · `status` · `event start <meteor|blood_moon|siege|rare_mine|world_boss>` · `event stop` ·
`vote approve|deny <ник>` · `vote pending` · `contract resolve <id> pay|refund` · `contract` (список споров) ·
`settlement disband <название>` · `dungeon` (остановить все) · `bypass` (обход защиты поселений/арен) ·
`ledger <ник>` (журнал KRY) · `stream <событие> [зритель]` · `selftest` (только консоль).

## Права LuckPerms

| Право | По умолчанию | Назначение |
|---|---|---|
| `kryvanta.survival.use` | все | меню и команды игроков |
| `kryvanta.survival.settlement.create` | все | основание поселений |
| `kryvanta.survival.contract.create` | все | создание контрактов |
| `kryvanta.survival.vote.approve` | OP | подтверждение голосов |
| `kryvanta.survival.stream` | OP | `/ksurv stream` (для KRYVANTA LIVE) |
| `kryvanta.survival.admin` | OP | всё администрирование (включает два права выше) |

## Голосование Top-Minecrafter

API для опроса голосов у Top-Minecrafter нет. Голоса он отправляет на сервер через **Votifier**
(NuVotifier v2, подписаны токеном). Награда выдаётся только за голос, который реально пришёл.
Нажатие кнопки или открытие сайта голос не засчитывает.

* **Сейчас (без Votifier)**: игрок голосует → «Проверить голосование» → «Заявка администратору». Админ видит
  заявку в игре и в Discord (вебхук администрации), проверяет её на сайте и пишет `/ksurv vote approve <ник>`.
  Награда — 250 KRY и опыт заданий, не чаще раза в сутки.
* **Автоматически**: установи NuVotifier 2.x, выдели ему отдельный порт (на Nexuz все три доп. порта сейчас
  заняты: игра, AI Bridge, ресурспак Marry) и впиши адрес, порт и токен в личном кабинете Top-Minecrafter
  (вкладка Votifier). Плагин подхватит Votifier сам, ручное подтверждение можно оставить запасным.

## Discord и стрим

* `config.yml → discord.webhook-url`: анонсы событий, важных достижений и голосов, таблица активности за день.
  Координаты в Discord не отправляются никогда.
* `discord.staff-webhook-url`: заявки на голос и споры по контрактам.
* KRYVANTA LIVE / стрим-интерактив: команда консоли `ksurv stream meteor <ник зрителя>`. Разрешённые события
  и перезарядка задаются в `stream`. В белый список KryvantaAIBridge добавь команду `ksurv stream`.

## Плейсхолдеры (PlaceholderAPI, для TAB/чата)

`%ksurv_title%` · `%ksurv_profession%` · `%ksurv_profession_level%` · `%ksurv_quest_level%` · `%ksurv_quests%` ·
`%ksurv_settlement%` · `%ksurv_votes%` · `%ksurv_rep%` · `%ksurv_dungeons%` · `%ksurv_event%`

## Честная игра (без Pay-to-Win)

Всё в плагине зарабатывается только игрой, купить ничего нельзя. Профессии дают KRY и титулы, боевых
бонусов нет. Опыт и задания считают только природные руды (поставленная игроком руда, а также руда,
сдвинутая поршнем, не засчитываются). Мобы из спавнеров не считаются, АФК время не идёт, у профессий
есть дневной лимит опыта.
