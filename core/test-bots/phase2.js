// Фаза 2: время смен, сохранение после рестарта и после «падения» сервера, дневной отчёт.
const mineflayer = require('mineflayer');
const fs = require('fs');
const { execSync, spawn } = require('child_process');
const sqlite = require('path');
const SRV = '/home/claude/testsrv';
const DB = SRV + '/plugins/KryvantaCore/kryvanta.db';
const cmd = c => fs.appendFileSync(SRV + '/cmd.txt', c + '\n');
const sleep = ms => new Promise(r => setTimeout(r, ms));
const strip = s => String(s).replace(/§[0-9a-fk-orx]/gi, '');
const results = [];
const ok = (num, cond, text) => {
  const line = `${cond ? '[OK]  ' : '[FAIL]'} ${num ? '#' + num + ' ' : ''}${text}`;
  results.push({ num, cond, text, line });
  console.log(line);
};
const q = sql => JSON.parse(execSync(`python3 -c "import sqlite3,json,sys; c=sqlite3.connect('file:${DB}?mode=ro', uri=True); print(json.dumps([list(r) for r in c.execute(sys.argv[1])]))" "${sql}"`).toString());

async function mk(name) {
  for (let attempt = 0; attempt < 12; attempt++) {
    try {
      return await new Promise((resolve, reject) => {
        const b = mineflayer.createBot({ host: '127.0.0.1', port: 25599, username: name, version: '1.21.11', auth: 'offline', hideErrors: true });
        b.msgs = [];
        b.on('messagestr', m => b.msgs.push(strip(m)));
        b.on('error', e => reject(e));
        b.on('end', () => reject(new Error('end')));
        b.once('spawn', () => resolve(b));
        setTimeout(() => reject(new Error('spawn timeout ' + name)), 20000);
      });
    } catch (e) {
      await sleep(2500);
    }
  }
  throw new Error('cannot connect ' + name);
}
async function say(b, text, wait = 900) {
  const from = b.msgs.length;
  b.chat(text);
  await sleep(wait);
  return b.msgs.slice(from).join(' | ');
}
async function click(b, slot, wait = 1200) {
  const p = new Promise(r => { const f = w => r(w); b.once('windowOpen', f); setTimeout(() => { b.removeListener('windowOpen', f); r(null); }, wait); });
  await b.clickWindow(slot, 0, 0).catch(() => {});
  return await p;
}
async function openWin(b, text, wait = 2500) {
  const p = new Promise(r => { const f = w => r(w); b.once('windowOpen', f); setTimeout(() => { b.removeListener('windowOpen', f); r(null); }, wait); });
  b.chat(text);
  return await p;
}
async function workOn(b) {
  const w = await openWin(b, '/work');
  if (!w) return false;
  const c = await click(b, 20, 1500);
  if (!c) return false;
  await click(b, 11, 500);
  await sleep(700);
  return b.msgs.slice(-8).join(' ').includes('смена началась');
}
function startServer() {
  fs.writeFileSync(SRV + '/cmd.txt', '');
  spawn('sh', ['-c', `cd ${SRV} && tail -f cmd.txt | java -Xmx3G -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar paper.jar --nogui > log.txt 2>&1`], { detached: true, stdio: 'ignore' }).unref();
}
async function waitUp() {
  for (let i = 0; i < 80; i++) {
    await sleep(3000);
    try { if (/Done \(/.test(fs.readFileSync(SRV + '/log.txt', 'utf8'))) return true; } catch {}
  }
  return false;
}
async function waitDown() {
  for (let i = 0; i < 40; i++) {
    await sleep(1500);
    try { execSync('pgrep -x java'); } catch { return true; }
  }
  return false;
}

(async () => {
  // вчерашняя смена (для дневного отчёта) — как будто сервер был выключен в полночь
  const y = Date.now() - 26 * 3600_000;
  const { execFileSync } = require('child_process');
  execFileSync('python3', ['/home/claude/bots/dbexec.py', DB, "DELETE FROM staff_sessions WHERE uuid='00000000-0000-0000-0000-0000000000aa'", 'DELETE FROM daily_reports']);
  execFileSync('python3', ['/home/claude/bots/dbexec.py', DB, `INSERT INTO staff_sessions(uuid,name,role,start_ms,end_ms,last_seen,duration_ms,end_reason,punishments,actions,reports,closed) VALUES('00000000-0000-0000-0000-0000000000aa','Finch39','MODERATOR',${y},${y + 9300000},${y + 9300000},9300000,'MANUAL',3,12,2,1)`]);

  let Helper = await mk('T_Helper'); await sleep(500);
  let Mod = await mk('T_Mod'); await sleep(500);
  let Owner = await mk('T_Owner'); await sleep(500);
  const Player = await mk('T_Player'); await sleep(1500);

  cmd('essentials:unmute T_Player');
  await sleep(800);
  await say(Player, '/report T_Dummy спам в чате', 1500);
  ok(null, await workOn(Helper), 'Helper вошёл в смену');
  const tHelper = Date.now();
  ok(null, await workOn(Mod), 'Moderator вошёл в смену');
  let r = await say(Mod, '/tempmute T_Player 5m флуд', 1500);
  ok(null, /muted|заглуш/i.test(Player.msgs.slice(-5).join(' ') + r), 'Moderator: /tempmute на смене — ' + r.slice(0, 70));
  r = await say(Mod, '/unmute T_Player');
  ok(null, /ADMIN/.test(r), 'Moderator: /unmute запрещён (только Admin)');
  // жалоба → «решена»
  const w = await openWin(Mod, '/reports');
  if (w) {
    const card = await click(Mod, 10, 2000);
    if (card) { await click(Mod, 11, 800); }
  }
  await sleep(1500);
  ok(null, /решена/.test(Mod.msgs.slice(-5).join(' ')), 'Moderator: жалоба закрыта через меню');
  r = await say(Mod, '/work', 1000);
  if (Mod.currentWindow) await click(Mod, 11, 500);
  await sleep(1000);
  const modRow = q("select reports, punishments, end_reason from staff_sessions where name='T_Mod' order by id desc limit 1")[0];
  ok(14, modRow && modRow[0] === 1 && modRow[1] === 1 && modRow[2] === 'MANUAL', 'Сессия Moderator: 1 жалоба, 1 наказание, завершена вручную — ' + JSON.stringify(modRow));

  // ждём «пульс» (каждые 30 с) и останавливаем сервер штатно
  await sleep(33000);
  cmd('stop');
  const tStop = Date.now();
  execSync('sleep 8; pkill -x tail; true');
  ok(null, await waitDown(), 'Сервер остановлен командой stop');
  let row = q("select duration_ms, end_reason, closed from staff_sessions where name='T_Helper' order by id desc limit 1")[0];
  const expect1 = tStop - tHelper;
  ok(15, row && row[2] === 1 && row[1] === 'SHUTDOWN' && Math.abs(row[0] - expect1) < 4000,
    `Смена Helper при остановке закрыта: SHUTDOWN, ${Math.round(row[0] / 1000)} с (ожидалось ~${Math.round(expect1 / 1000)} с)`);

  startServer();
  ok(15, await waitUp(), 'Сервер запущен снова');
  await sleep(2000);
  Helper = await mk('T_Helper'); await sleep(500);
  Owner = await mk('T_Owner'); await sleep(1500);
  r = await say(Helper, '/mute T_Player 1m x');
  ok(15, /рабочем режиме/.test(r), 'После рестарта Staff Mode сам не включается — команды закрыты');
  const daily = q("select day, text from daily_reports");
  ok(14, daily.length >= 1 && /Finch39/.test(daily[0][1]) && /2 часа 35 минут/.test(daily[0][1]), 'Дневной отчёт за вчера создан и сохранён: ' + (daily[0] ? daily[0][0] : 'нет'));
  ok(null, await workOn(Owner), 'Owner вошёл в смену после рестарта');
  r = await say(Owner, '/stafftime today', 2500);
  ok(15, /T_Helper/.test(r) && /T_Mod/.test(r) && /T_Admin/.test(r), 'После рестарта /stafftime показывает смены до рестарта');
  r = await say(Owner, '/stafftime yesterday', 2500);
  ok(14, /Finch39 — 2 часа 35 минут/.test(r), 'Вчерашняя смена: «Finch39 — 2 часа 35 минут»');

  // «падение»: kill -9 во время смены
  ok(null, await workOn(Helper), 'Helper снова на смене');
  const tCrash0 = Date.now();
  await sleep(38000);
  execSync('pkill -9 -x java; pkill -x tail; true');
  const tKill = Date.now();
  await waitDown();
  await sleep(20000); // сервер «лежит» 20 секунд — это время не должно засчитаться
  startServer();
  ok(15, await waitUp(), 'Сервер поднят после аварийного завершения');
  await sleep(2000);
  row = q("select duration_ms, end_reason, closed, start_ms, last_seen from staff_sessions where name='T_Helper' order by id desc limit 1")[0];
  const worked = tKill - tCrash0;
  ok(15, row && row[2] === 1 && row[1] === 'CRASH' && row[0] <= worked + 1000 && row[0] >= worked - 16000,
    `Смена при сбое закрыта по последнему «пульсу»: CRASH, ${Math.round(row[0] / 1000)} с из ~${Math.round(worked / 1000)} с работы; 20 с простоя не засчитаны`);
  const total = q("select count(*), sum(duration_ms) from staff_sessions")[0];
  ok(15, total[0] >= 10, `Все смены на месте после двух рестартов: ${total[0]} шт., ${Math.round(total[1] / 60000)} мин`);
  const lost = q("select count(*) from staff_sessions where closed=0")[0][0];
  ok(14, lost === 0, 'Нет «висящих» незакрытых смен');

  fs.writeFileSync('/home/claude/bots/phase2.json', JSON.stringify({ results }, null, 1));
  console.log('ИТОГ фазы 2:', results.filter(x => x.cond).length, 'OK,', results.filter(x => !x.cond).length, 'FAIL');
  process.exit(0);
})().catch(e => { console.error('CRASH', e); process.exit(1); });
