// Автотесты KRYVANTA CORE 2.0: настоящие клиенты (mineflayer) на тестовом Paper 1.21.11
// с LuckPerms, EssentialsX, TAB, PlaceholderAPI, Plasmo Voice.
const mineflayer = require('mineflayer');
const fs = require('fs');
const SRV = '/home/claude/testsrv';
const cmd = c => fs.appendFileSync(SRV + '/cmd.txt', c + '\n');
const sleep = ms => new Promise(r => setTimeout(r, ms));
const strip = s => String(s).replace(/§[0-9a-fk-orx]/gi, '');
const logLines = () => fs.readFileSync(SRV + '/log.txt', 'utf8').split('\n');
const logSince = n => logLines().slice(n).map(l => l.replace(/\x1b\[[0-9;]*m/g, ''));
const results = [];
const ok = (num, cond, text) => {
  const line = `${cond ? '[OK]  ' : '[FAIL]'} ${num ? '#' + num + ' ' : ''}${text}`;
  results.push({ num, cond, text, line });
  console.log(line);
};

async function mk(name) {
  for (let attempt = 0; attempt < 10; attempt++) {
    try { return await mk_old(name); } catch (e) { await sleep(2500); }
  }
  throw new Error('cannot connect ' + name);
}
function mk_old(name) {
  return new Promise((resolve, reject) => {
    const b = mineflayer.createBot({ host: '127.0.0.1', port: 25599, username: name, version: '1.21.11', auth: 'offline', hideErrors: true });
    b.msgs = [];
    b.on('messagestr', m => b.msgs.push(strip(m)));
    b.on('kicked', r => { b.kickedReason = JSON.stringify(r); });
    b.on('error', e => { b.err = e; });
    b.once('spawn', () => resolve(b));
    setTimeout(() => reject(new Error('spawn timeout ' + name)), 30000);
  });
}

async function say(b, text, wait = 900) {
  const from = b.msgs.length;
  b.chat(text);
  await sleep(wait);
  return b.msgs.slice(from).join(' | ');
}

async function openWin(b, text, wait = 2500) {
  const from = b.msgs.length;
  const p = new Promise(r => { const f = w => r(w); b.once('windowOpen', f); setTimeout(() => { b.removeListener('windowOpen', f); r(null); }, wait); });
  b.chat(text);
  const w = await p;
  return { w, chat: b.msgs.slice(from).join(' | ') };
}

const title = w => (w ? strip(typeof w.title === 'string' ? w.title : JSON.stringify(w.title)) : '');

async function click(b, slot, wait = 900) {
  const p = new Promise(r => { const f = w => r(w); b.once('windowOpen', f); setTimeout(() => { b.removeListener('windowOpen', f); r(null); }, wait); });
  await b.clickWindow(slot, 0, 0).catch(() => {});
  return await p;
}

async function work(b, on) {
  const before = b.msgs.length;
  const { w } = await openWin(b, '/work');
  if (!w) return 'no window: ' + b.msgs.slice(before).join(' | ');
  if (on) {
    const confirm = await click(b, 20, 1500);
    if (!confirm) return 'no confirm';
    await click(b, 11, 500);
  } else {
    await click(b, 11, 500);
  }
  await sleep(800);
  if (b.currentWindow) b.closeWindow(b.currentWindow);
  return b.msgs.slice(before).join(' | ');
}

function tabName(viewer, target) {
  const p = viewer.players[target];
  if (!p || !p.displayName) return '';
  return strip(p.displayName.toString());
}

(async () => {
  const names = ['T_Owner', 'T_SrAdmin', 'T_Admin', 'T_Mod', 'T_Helper', 'T_Tech', 'T_TechAdm', 'T_Player', 'T_Dummy'];
  const B = {};
  for (const n of names) { B[n] = await mk(n); await sleep(400); }
  cmd('lp user T_Owner parent set owner');
  cmd('lp user T_SrAdmin parent set sradmin');
  cmd('lp user T_Admin parent set admin');
  cmd('lp user T_Mod parent set moderator');
  cmd('lp user T_Helper parent set helper');
  cmd('lp user T_Tech parent set tech');
  cmd('lp user T_TechAdm parent set techadmin');
  await sleep(5000);
  cmd('minecraft:tp T_Player 10 -60 10');
  cmd('minecraft:tp T_Dummy 12 -60 10');
  await sleep(1000);
  const { Helper, Mod, Admin, SrAdmin, Tech, TechAdm, Owner, Player, Dummy } = {
    Helper: B.T_Helper, Mod: B.T_Mod, Admin: B.T_Admin, SrAdmin: B.T_SrAdmin, Tech: B.T_Tech, TechAdm: B.T_TechAdm, Owner: B.T_Owner, Player: B.T_Player, Dummy: B.T_Dummy
  };

  // ---------- без рабочего режима всё служебное закрыто
  let r = await say(Helper, '/mute T_Player 1m test');
  ok(3, /рабочем режиме/.test(r) && !/muted|заглуш/i.test(Player.msgs.join(' ')), 'Helper: /mute без Staff Mode запрещён — ' + r.slice(0, 90));
  r = await say(Helper, '/kick T_Dummy test');
  ok(3, /рабочем режиме/.test(r) && !Dummy.kickedReason, 'Helper: /kick без Staff Mode запрещён');
  r = await say(Helper, '/freeze T_Player');
  ok(3, /рабочем режиме/.test(r), 'Helper: /freeze без Staff Mode запрещён');
  r = await say(Mod, '/gamemode 3');
  ok(4, /рабочем режиме/.test(r) && Mod.game.gameMode !== 'spectator', 'Moderator: /gamemode 3 без Staff Mode запрещён');
  r = await say(Admin, '/ban T_Dummy test');
  ok(5, /рабочем режиме/.test(r) && !Dummy.kickedReason, 'Admin: /ban без Staff Mode запрещён');
  r = await say(Admin, '/banip 10.11.12.13 test');
  ok(5, /рабочем режиме/.test(r), 'Admin: /banip без Staff Mode запрещён');
  r = await openWin(Helper, '/helpermenu');
  ok(null, !r.w && /рабочем режиме/.test(r.chat), 'Helper: меню без Staff Mode не открывается');

  // ---------- вход в смену
  const tabBefore = tabName(Player, 'T_Mod');
  for (const b of [Owner, SrAdmin, Admin, Mod, Helper, Tech, TechAdm]) {
    const res = await work(b, true);
    ok(null, /смена началась/.test(res), b.username + ': вход в Staff Mode через /work с подтверждением');
  }
  const t0 = Date.now();
  await sleep(2500);
  const tabAfter = tabName(Player, 'T_Mod');
  ok(13, /MOD WORK/.test(tabAfter) && !/MOD WORK/.test(tabBefore), `TAB: до смены «${tabBefore}», на смене «${tabAfter}»`);
  ok(13, /HELPER WORK/.test(tabName(Player, 'T_Helper')) && /OWNER WORK/.test(tabName(Player, 'T_Owner')) && /TECH WORK/.test(tabName(Player, 'T_Tech')),
    'TAB: рабочие префиксы HELPER/OWNER/TECH WORK видны другим игрокам');

  // ---------- 1. Helper не может открыть Admin Menu
  r = await openWin(Helper, '/adminmenu');
  ok(1, !r.w && /другой должности|ADMIN/.test(r.chat), 'Helper не открывает /adminmenu — ' + r.chat.slice(0, 80));
  r = await openWin(Helper, '/helpermenu');
  ok(null, !!r.w && /Helper/.test(title(r.w)), 'Helper открывает своё меню: ' + title(r.w));
  if (Helper.currentWindow) Helper.closeWindow(Helper.currentWindow);
  r = await openWin(Mod, '/sradminmenu');
  ok(null, !r.w, 'Moderator не открывает /sradminmenu');
  r = await openWin(Admin, '/ownermenu');
  ok(null, !r.w, 'Admin не открывает /ownermenu');
  r = await openWin(Tech, '/techadminmenu');
  ok(null, !r.w, 'Tech не открывает /techadminmenu');

  // ---------- 2. Helper не может /ban (и алиасы)
  for (const c of ['/ban T_Player test', '/essentials:ban T_Player test', '/eban T_Player test', '/minecraft:ban T_Player', '/tempban T_Player 1d x']) {
    r = await say(Helper, c);
    ok(2, /Необходимая должность: ADMIN/.test(r), `Helper: ${c.split(' ')[0]} запрещён`);
  }
  await sleep(500);
  ok(2, !Player.kickedReason, 'T_Player не забанен');

  // ---------- 3. Helper на смене: мут, кик, freeze, тюрьма
  r = await say(Helper, '/mute T_Player 2m флуд', 1500);
  ok(3, /muted|заглушен|заглуш|мут/i.test(Player.msgs.slice(-6).join(' ')) || /заглуш/i.test(r), 'Helper: /mute на смене работает — ' + r.slice(0, 80));
  r = await say(Helper, '/mute T_Player');
  ok(null, /Снять мут может только/.test(r), 'Helper: повторный /mute (снятие мута) запрещён — только Admin');
  r = await say(Helper, '/freeze T_Player 5 проверка', 1500);
  ok(3, /ЗАМОРОЖЕН/.test(Player.msgs.slice(-8).join(' ')), 'Helper: /freeze на смене — игрок заморожен');
  const pos0 = Player.entity.position.clone();
  Player.setControlState('forward', true); await sleep(1200); Player.setControlState('forward', false);
  ok(null, Player.entity.position.distanceTo(pos0) < 0.6, 'Замороженный не может ходить (сдвиг ' + Player.entity.position.distanceTo(pos0).toFixed(2) + ')');
  r = await say(Player, '/spawn');
  ok(null, /заморожены/.test(r), 'Замороженный не может использовать посторонние команды');
  r = await say(Helper, '/unfreeze T_Player', 1200);
  ok(3, /разморожен/i.test(r), 'Helper: /unfreeze');
  r = await say(Owner, '/setjail jail', 1200);
  r = await say(Helper, '/jail T_Player jail 1m', 1500);
  ok(3, !/нет доступа|рабочем режиме/.test(r) && /тюрьм|jail/i.test(r + Player.msgs.slice(-5).join(' ')), 'Helper: /jail на смене — ' + r.slice(0, 80));
  r = await say(Helper, '/unjail T_Player', 1200);
  r = await say(Helper, '/kick T_Dummy проверка кика', 1500);
  ok(3, !!Dummy.kickedReason, 'Helper: /kick на смене — T_Dummy кикнут');
  B.T_Dummy = await mk('T_Dummy'); await sleep(800);

  // ---------- 4. Moderator /gamemode 3 на смене
  r = await say(Mod, '/gamemode 3', 1200);
  ok(4, Mod.game.gameMode === 'spectator', 'Moderator: /gamemode 3 на смене → spectator');
  for (const c of ['/gamemode 1', '/gamemode creative', '/gmc', '/gamemode 0', '/minecraft:gamemode creative']) {
    r = await say(Mod, c);
    ok(4, /OWNER/.test(r) && Mod.game.gameMode === 'spectator', `Moderator: ${c} запрещён (только Owner)`);
  }
  r = await say(Mod, '/gamemode 3 T_Player');
  ok(null, /OWNER/.test(r), 'Moderator: режим другому игроку запрещён');

  // ---------- 5. Admin /ban, /banip на смене
  r = await say(Admin, '/banip 10.11.12.13 тест', 1500);
  ok(5, !/нет доступа|рабочем режиме/.test(r), 'Admin: /banip на смене выполнен — ' + r.slice(0, 80));
  r = await say(Admin, '/unbanip 10.11.12.13', 1200);
  r = await say(Admin, '/ban T_Dummy тест бана', 1800);
  ok(5, !!B.T_Dummy.kickedReason, 'Admin: /ban на смене — T_Dummy забанен');
  r = await say(Admin, '/unban T_Dummy', 1200);
  ok(null, !/нет доступа/.test(r), 'Admin: /unban на смене');

  // ---------- 6, 7. Admin: /op, /lp
  for (const c of ['/op T_Admin', '/minecraft:op T_Admin', '/deop T_Owner']) {
    r = await say(Admin, c);
    ok(6, /Необходимая должность: OWNER/.test(r), `Admin: ${c.split(' ')[0]} запрещён`);
  }
  for (const c of ['/lp user T_Admin parent add owner', '/luckperms editor', '/perms user T_Admin info', '/luckperms:lp user T_Admin parent add owner']) {
    r = await say(Admin, c);
    ok(7, /Необходимая должность: OWNER/.test(r), `Admin: ${c.split(' ')[0]} запрещён`);
  }
  for (const c of ['/give T_Admin diamond 64', '/stop', '/reload', '/effect give T_Admin speed', '/tpall']) {
    r = await say(Admin, c);
    ok(null, /OWNER/.test(r), `Admin: ${c.split(' ')[0]} запрещён`);
  }

  // ---------- 8. SRAdmin не может назначить Owner
  r = await say(SrAdmin, '/setrole T_Player owner', 1200);
  ok(8, /не можете выдать/.test(r), 'SRAdmin: /setrole owner запрещён — ' + r.slice(0, 80));
  r = await say(SrAdmin, '/setrole T_Player techadmin', 1200);
  ok(8, /не можете выдать/.test(r), 'SRAdmin: /setrole techadmin запрещён');
  r = await say(SrAdmin, '/lp user T_Player parent add owner');
  ok(8, /OWNER/.test(r), 'SRAdmin: /lp запрещён');
  r = await say(SrAdmin, '/setrole T_Player helper', 2500);
  ok(null, /теперь/.test(r), 'SRAdmin: /setrole helper работает');
  r = await say(SrAdmin, '/setrole T_Player none', 2500);
  ok(null, /теперь/.test(r), 'SRAdmin: снять должность');
  r = await say(SrAdmin, '/setrole T_Admin none', 1200);
  ok(null, /не можете менять/.test(r), 'SRAdmin: не может снять Admin (только Helper/Moderator)');

  // ---------- 9. Tech не может наказывать
  for (const c of ['/mute T_Player 1m x', '/kick T_Player x', '/ban T_Player x', '/warn T_Player x', '/freeze T_Player', '/jail T_Player jail 1m', '/tempmute T_Player 1m x']) {
    r = await say(Tech, c);
    ok(9, /нет доступа|Необходимая должность/.test(r), `Tech: ${c.split(' ')[0]} запрещён`);
  }
  r = await openWin(Tech, '/techmenu');
  ok(null, !!r.w && /Tech/.test(title(r.w)), 'Tech открывает /techmenu');
  if (Tech.currentWindow) Tech.closeWindow(Tech.currentWindow);

  // ---------- 10. TechAdmin не может менять владельца
  r = await say(TechAdm, '/setrole T_Owner none', 1200);
  ok(10, /не можете менять|OWNER|владельца/.test(r), 'TechAdmin: /setrole T_Owner none запрещён — ' + r.slice(0, 80));
  r = await say(TechAdm, '/setrole T_Player owner', 1200);
  ok(10, /не можете выдать/.test(r), 'TechAdmin: выдать Owner запрещено');
  r = await say(TechAdm, '/lp user T_Owner parent remove owner');
  ok(10, /OWNER/.test(r), 'TechAdmin: /lp запрещён');
  r = await say(TechAdm, '/ban T_Player x');
  ok(null, /нет доступа/.test(r), 'TechAdmin: наказания недоступны');

  // ---------- 11. Owner открывает все меню
  for (const m of ['ownermenu', 'techadminmenu', 'sradminmenu', 'adminmenu', 'modmenu', 'helpermenu', 'techmenu']) {
    r = await openWin(Owner, '/' + m);
    ok(11, !!r.w, `Owner: /${m} → «${title(r.w)}»`);
    if (Owner.currentWindow) Owner.closeWindow(Owner.currentWindow);
    await sleep(300);
  }

  // ---------- жалобы, варны, профиль, staff-чат, Grim
  r = await say(Player, '/report T_Dummy читы на скорость', 1500);
  ok(null, /отправлена/.test(r), 'Игрок: /report');
  ok(null, /Жалоба #\d+/.test(Mod.msgs.slice(-6).join(' ')), 'Moderator на смене получил уведомление о жалобе');
  r = await openWin(Mod, '/reports');
  ok(null, !!r.w && /Жалобы/.test(title(r.w)), 'Moderator: /reports открывает меню жалоб');
  if (Mod.currentWindow) Mod.closeWindow(Mod.currentWindow);
  r = await say(Mod, '/warn T_Player оскорбления', 1500);
  ok(null, /Предупреждение выдано/.test(r), 'Moderator: /warn');
  r = await say(Helper, '/warn T_Player x');
  ok(null, /MODERATOR/.test(r), 'Helper: /warn запрещён (с Moderator)');
  r = await say(Helper, '/playerinfo T_Player', 1500);
  ok(null, /ПРОФИЛЬ/.test(r), 'Helper: /playerinfo');
  r = await say(Helper, '/sc привет команда', 1000);
  ok(null, /привет команда/.test(Owner.msgs.slice(-4).join(' ')), 'Staff-чат доходит до Owner');
  ok(null, !/привет команда/.test(Player.msgs.slice(-4).join(' ')), 'Staff-чат не виден игрокам');
  r = await say(Helper, '/mute T_Owner 1m test');
  ok(null, /Нельзя применить к сотруднику/.test(r), 'Helper не может замутить Owner (защита сотрудников)');
  let n = logLines().length;
  cmd('kryvanta acflag T_Player Speed 12 verbose test');
  await sleep(1200);

  // ---------- командный блок
  n = logLines().length;
  cmd('setblock 3 -60 3 minecraft:command_block{Command:"ban T_Player из командного блока",auto:1b}');
  await sleep(2500);
  const cb = logSince(n).join('\n');
  ok(null, /Командный блок/.test(cb) && !Player.kickedReason, 'Командный блок: служебная команда заблокирована');
  cmd('setblock 3 -60 3 minecraft:air');

  // ---------- 16. После выхода из /work команды закрыты
  r = await say(Mod, '/vanish', 1000);
  ok(null, !/нет доступа|рабочем режиме/.test(r), 'Moderator на смене: /vanish работает');
  const modBefore = Mod.game.gameMode;
  const out = await work(Mod, false);
  ok(16, /Смена завершена/.test(out), 'Moderator: выход из смены с подтверждением');
  await sleep(1000);
  ok(16, Mod.game.gameMode === 'survival', `Игровой режим возвращён (${modBefore} → ${Mod.game.gameMode})`);
  ok(13, !/MOD WORK/.test(tabName(Player, 'T_Mod')), 'TAB: после выхода рабочий префикс снят — «' + tabName(Player, 'T_Mod') + '»');
  for (const c of ['/vanish', '/gamemode 3', '/warn T_Player x', '/tempmute T_Player 1m x']) {
    r = await say(Mod, c);
    ok(16, /рабочем режиме/.test(r), `Moderator вне смены: ${c.split(' ')[0]} запрещён`);
  }
  r = await openWin(Mod, '/modmenu');
  ok(16, !r.w, 'Moderator вне смены: меню не открывается');
  const before = Mod.msgs.length;
  cmd('essentials:sudo T_Mod vanish');
  await sleep(1500);
  ok(16, /рабочем режиме/.test(Mod.msgs.slice(before).join(' ')), 'Обход через performCommand (sudo из консоли) тоже запрещён');

  // ---------- 12. Owner видит все сессии
  await sleep(2000);
  r = await say(Owner, '/stafftime today', 2500);
  ok(12, /СЕГОДНЯ/.test(r) && /T_Helper/.test(r) && /T_Mod/.test(r) && /T_Tech/.test(r), 'Owner: /stafftime today — ' + r.slice(0, 160));
  r = await openWin(Owner, '/stafftime');
  ok(12, !!r.w && /STAFF ACTIVITY/.test(title(r.w)), 'Owner: /stafftime открывает STAFF ACTIVITY');
  if (r.w) {
    const w2 = await click(Owner, 10, 2500);
    ok(12, !!w2 && /СЕГОДНЯ/.test(title(w2)), 'Owner: раздел «Сегодня» — ' + title(w2));
    if (w2) {
      const items = w2.slots.slice(0, 54).filter(s => s && s.name === 'player_head').length;
      ok(12, items >= 6, 'Owner: в «Сегодня» видны сотрудники: ' + items);
    }
    if (Owner.currentWindow) Owner.closeWindow(Owner.currentWindow);
  }
  r = await say(Admin, '/stafftime');
  ok(null, /OWNER/.test(r), 'Admin: /stafftime без разрешения владельца закрыт');
  r = await say(Owner, '/stafftime grant T_Admin', 1000);
  r = await openWin(Admin, '/stafftime');
  ok(null, !!r.w, 'Admin: /stafftime после разрешения владельца открывается');
  if (Admin.currentWindow) Admin.closeWindow(Admin.currentWindow);

  const elapsed = Date.now() - t0;
  fs.writeFileSync('/home/claude/bots/phase1.json', JSON.stringify({ t0, elapsed, results }, null, 1));
  console.log('ИТОГ фазы 1:', results.filter(x => x.cond).length, 'OK,', results.filter(x => !x.cond).length, 'FAIL');
  // Helper остаётся на смене — проверка рестарта (фаза 2)
  for (const b of Object.values(B)) if (b.username !== 'T_Helper') b.quit();
  await sleep(1500);
  process.exit(0);
})().catch(e => { console.error('CRASH', e); process.exit(1); });
