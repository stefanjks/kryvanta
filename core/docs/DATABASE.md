# База KRYVANTA CORE 2.0 — `plugins/KryvantaCore/kryvanta.db` (SQLite)

Та же база, что у KryvantaCore 1.2.0. Таблицы 1.2.0 остаются, недостающие колонки добавляются (`ALTER TABLE ADD COLUMN`),
ничего не удаляется. Время — миллисекунды UTC. Все запросы — в отдельном фоновом потоке.

## Таблицы 1.2.0 (используются дальше)

| Таблица | Колонки | Добавлено в 2.0 |
|---|---|---|
| `punishments` | id, time, uuid, name, type, reason, duration_ms, actor, ip, active | actor_uuid, source, revoked_by, revoked_at |
| `reports` | id, created, reporter_uuid, reporter_name, target_uuid, target_name, category, description, status | handler_uuid, handler_name, handled_at, resolution |
| `freezes` | id, uuid, name, frozen_by, since, ended, ended_by, quit_count | until_ms, reason |
| `ac_events`, `mining_totals`, `placed_ores` | (данные 1.2.0) | не трогаются |

`punishments.type`: BAN, TEMPBAN, IPBAN, MUTE, TEMPMUTE, KICK, JAIL, WARN, FREEZE (+ записи 1.2.0 и StaffSystem как были).

## Новые таблицы

```sql
-- рабочие смены
staff_sessions(id, uuid, name, role, start_ms, end_ms, last_seen, duration_ms, end_reason, punishments, actions, reports, closed)
-- end_reason: MANUAL (сам), QUIT (вышел с сервера), SHUTDOWN (остановка), CRASH (сбой: закрыта по last_seen),
--             FORCED (завершил старший), BLOCKED (заблокирован), ROLE_CHANGED (сменилась должность)
-- «незавершённая» смена = end_reason ≠ MANUAL

-- единый журнал действий персонала
staff_actions(id, time, uuid, name, role, session_id, kind, command, target, allowed, details)
-- kind: COMMAND, PUNISH, REPORT, DENIED, WORK_ON, WORK_OFF, ROLE, BLOCK, CONSOLE, CMDBLOCK, NOTE, FREEZE, REVOKE, SETTING

staff_alerts(id, time, uuid, name, type, details)      -- подозрительные действия
staff_blocks(uuid PK, name, blocked_by, reason, since)  -- заблокированные сотрудники
staff_ip(uuid, name, ip, added_by, since)               -- привязка IP
stafftime_access(uuid PK, name, granted_by, since)      -- кому владелец разрешил /stafftime
daily_reports(day PK 'yyyy-MM-dd', created, text)       -- дневные отчёты
staff_notes(id, time, target_uuid, target_name, author, text)
login_history(id, uuid, name, ip, joined, quit)
grim_flags(id, time, uuid, name, check_name, vl, verbose)
kcore_meta(key PK, value)                               -- версия схемы, отметка импорта StaffSystem
```

Индексы: `staff_sessions(uuid)`, `staff_sessions(start_ms)`, `staff_actions(time)`, `staff_actions(uuid)`,
`login_history(uuid)`, `grim_flags(uuid)`, `punishments(uuid)`, `freezes(uuid)`.
