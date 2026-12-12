'use strict';
const $ = id => document.getElementById(id);
const DAYS = ['Понедельник', 'Вторник', 'Среда', 'Четверг', 'Пятница', 'Суббота'];
const TABS = ['Замены', 'Расписание', 'Звонки', 'Каникулы', 'Объявление', 'Premium', 'Новое', 'Люди', 'Вход', 'Ошибки'];
let live, t, hint = '', only = false, keys = [], users = [], codes = [], crashes = [], tab = 0, day = 0, date = iso(new Date()), lastCode = '';

function iso(d) { return new Date(d - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10); }
// Все тексты попадают на страницу только как текст, не как HTML
function el(tag, props = {}, ...kids) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) k in e ? e[k] = v : e.setAttribute(k, v);
  e.append(...kids);
  return e;
}
function icon(i) {
  const ns = 'http://www.w3.org/2000/svg', s = document.createElementNS(ns, 'svg'), u = document.createElementNS(ns, 'use');
  u.setAttribute('href', '#' + (typeof i === 'number' ? 'i' + i : i));
  s.setAttribute('aria-hidden', 'true');
  s.append(u);
  return s;
}
let timer;
function say(text) { $('msg').textContent = text; $('msg').hidden = false; clearTimeout(timer); timer = setTimeout(() => $('msg').hidden = true, 5000); }

async function api(name, body) {
  let r;
  try {
    r = await fetch('api/' + name, body ? { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Ras': '1' }, body: JSON.stringify(body) } : {});
  } catch { throw new Error('Нет связи с сервером'); }
  const j = await r.json().catch(() => ({ error: 'Сервер не отвечает' }));
  if (r.status === 401 && name !== 'login') show(false);
  if (!r.ok) throw Object.assign(new Error(j.error || 'Ошибка'), { status: r.status });
  return j;
}

function show(inside) { $('login').hidden = inside; $('app').hidden = !inside; if (!inside) { $('bar').hidden = true; offerFinger(); } }
function accept(table) {
  live = table;
  t = structuredClone(table);
  t.changes ??= {}; t.notice ??= { text: '', until: '' }; t.premium ??= { price: '', contact: '' };
  draft = JSON.stringify(t);
}
let draft = '';
function dirty() { $('bar').hidden = JSON.stringify(t) === draft; }
async function start() {
  try { const s = await api('state'); codes = s.codes; users = s.users; crashes = s.crashes; keys = s.keys; only = s.only; hint = s.hint; accept(s.table); show(true); render(); }
  catch (e) { if (e.status !== 401) { show(false); say(e.message); } }
}

const split = s => { const i = s.indexOf('|'); return i < 0 ? [s, ''] : [s.slice(0, i), s.slice(i + 1)]; };
const join = (a, b) => a.replaceAll('|', '/').trim() + '|' + (a.trim() ? b.replaceAll('|', '/').trim() : '');
const same = (a, b) => join(...split(a)) === join(...split(b));

function field(label, value, on, props = {}) { return el('label', {}, label, el(props.tag || 'input', { value, oninput: e => { on(e.target.value); dirty(); }, ...props })); }

function changes(v) {
  v.append(field('День', date, () => {}, { type: 'date', onchange: e => { if (e.target.value) { date = e.target.value; render(); } } }));
  const wd = (new Date(date + 'T12:00').getDay() + 6) % 7;
  const off = t.daysOff.find(h => h[0] <= date && date <= h[1]);
  if (wd > 5 || off) { v.append(el('p', {}, off ? 'В этот день нет уроков: ' + off[2] : 'Воскресенье, уроков нет')); return; }
  v.append(el('p', {}, DAYS[wd] + '. Замена действует только в этот день и видна всему классу. Крестик отменяет урок.'));
  const usual = t.days[wd], count = Math.max(usual.length, ...Object.keys(t.changes).filter(k => k.startsWith(date + '|')).map(k => +k.split('|')[1] + 1), 0);
  const row = i => {
    const key = date + '|' + i, base = usual[i] ?? '|', now = t.changes[key] ?? base, [s, r] = split(now), gone = key in t.changes && !s;
    const a = el('input', { value: gone ? split(base)[0] : s, disabled: gone, 'aria-label': 'Предмет, урок ' + (i + 1), placeholder: 'Нет урока' });
    const b = el('input', { value: gone ? split(base)[1] : r, disabled: gone, 'aria-label': 'Кабинет, урок ' + (i + 1), placeholder: 'Каб.' });
    const line = el('div', { className: 'row' + (key in t.changes ? ' changed' : '') + (gone ? ' off' : '') }, String(i + 1), a, b,
      el('button', { title: key in t.changes ? 'Вернуть обычный урок' : 'Урока не будет',
        onclick: () => { if (key in t.changes) delete t.changes[key]; else t.changes[key] = '|'; render(); } }, icon(key in t.changes ? 'undo' : 'close')));
    a.oninput = b.oninput = () => {
      const x = join(a.value, b.value);
      if (same(x, base)) delete t.changes[key]; else t.changes[key] = x;
      line.classList.toggle('changed', key in t.changes);
      dirty();
    };
    return line;
  };
  for (let i = 0; i < count; i++) v.append(row(i));
  const max = t.bells[t.types[wd]].length - t.types[wd];
  if (count < max) { const add = el('button', { textContent: 'Добавить урок', onclick: () => add.replaceWith(row(count)) }); v.append(add); }
}

function schedule(v) {
  v.append(el('label', {}, 'День', el('select', { onchange: e => { day = +e.target.value; render(); } }, ...DAYS.map((d, i) => el('option', { value: i, selected: i === day }, d)))));
  v.append(el('p', {}, 'Это постоянное расписание. Для одного дня есть вкладка «Замены».'));
  t.days[day].forEach((l, i) => {
    const [s, r] = split(l), a = el('input', { value: s, 'aria-label': 'Предмет, урок ' + (i + 1), placeholder: 'Нет урока' }), b = el('input', { value: r, 'aria-label': 'Кабинет, урок ' + (i + 1), placeholder: 'Каб.' });
    a.oninput = b.oninput = () => { t.days[day][i] = join(a.value, b.value); dirty(); };
    v.append(el('div', { className: 'row' }, String(i + 1), a, b, el('button', { title: 'Убрать, следующие сдвинутся', onclick: () => { t.days[day].splice(i, 1); render(); } }, icon('close'))));
  });
  if (t.days[day].length < 15) v.append(el('button', { textContent: 'Добавить урок', onclick: () => { t.days[day].push('|'); render(); } }));
  v.append(el('label', { className: 'check' }, el('input', { type: 'checkbox', checked: !!t.types[day], onchange: e => { t.types[day] = +e.target.checked; dirty(); } }), 'В этот день классный час'));
}

function bells(v) {
  v.append(el('p', {}, 'Каждая строка: один урок, например 8:00-8:40.'));
  ['Обычные звонки', 'Звонки с классным часом (первая строка: классный час)'].forEach((name, i) =>
    v.append(field(name, t.bells[i].join('\n'), x => t.bells[i] = x.split('\n').map(s => s.trim()).filter(Boolean), { tag: 'textarea' })));
}

function holidays(v) {
  v.append(el('p', {}, 'Дни без уроков. Для одного дня поставь одинаковые даты.'));
  t.daysOff.forEach((h, i) => v.append(el('div', { className: 'off3' },
    el('input', { className: 'n', value: h[2], 'aria-label': 'Название', placeholder: 'Название', oninput: e => { h[2] = e.target.value; dirty(); } }),
    el('button', { title: 'Удалить', onclick: () => { t.daysOff.splice(i, 1); render(); } }, icon('close')),
    el('input', { type: 'date', value: h[0], 'aria-label': 'Первый день', onchange: e => { h[0] = e.target.value; dirty(); } }),
    el('input', { type: 'date', value: h[1], 'aria-label': 'Последний день', onchange: e => { h[1] = e.target.value; dirty(); } }))));
  v.append(el('button', { textContent: 'Добавить', onclick: () => { const d = iso(new Date()); t.daysOff.push([d, d, '']); render(); } }));
}

function notice(v) {
  v.append(el('p', {}, 'Появится на главном экране приложения и один раз придёт уведомлением. Чтобы убрать, сотри текст.'));
  v.append(field('Текст, до 300 знаков', t.notice.text, x => { t.notice.text = x; if (x && !t.notice.until) { t.notice.until = iso(new Date()); $('until').value = t.notice.until; } }, { tag: 'textarea', maxLength: 300 }));
  v.append(field('Показывать до этого дня включительно', t.notice.until, x => t.notice.until = x, { type: 'date', id: 'until' }));
}

async function act(name, body, ask) {
  if (ask && !confirm(ask)) return;
  try { const r = await api(name, body); codes = r.codes; if (r.code) lastCode = r.code; render(); } catch (x) { say(x.message); }
}
const copy = text => navigator.clipboard.writeText(text).then(() => say('Скопировано'), () => say('Выдели код и скопируй вручную'));

function premium(v) {
  const note = el('input', { placeholder: 'Необязательно, видишь только ты', maxLength: 60 });
  v.append(el('h2', {}, 'Новый одноразовый код'), el('p', {}, 'Отправь код покупателю. Он сработает на одном телефоне, который введёт его первым.'), el('label', {}, 'Кому', note));
  v.append(el('button', { className: 'main', textContent: 'Создать код', onclick: e => { e.target.disabled = true; act('code', { note: note.value }).then(() => e.target.disabled = false); } }));
  if (lastCode) v.append(el('code', {}, lastCode), el('button', { textContent: 'Скопировать код', onclick: () => copy(lastCode) }));
  v.append(el('h2', {}, 'Что видят покупатели'), field('Цена', t.premium.price, x => t.premium.price = x, { maxLength: 100 }), field('Куда писать', t.premium.contact, x => t.premium.contact = x, { maxLength: 200 }));
  v.append(el('h2', {}, `Коды: ${codes.length}, использовано ${codes.filter(c => c.phone).length}`));
  for (const c of codes) v.append(el('div', { className: 'code' },
    el('b', {}, c.code), el('p', {}, [c.note, 'создан ' + c.created, c.phone ? 'использован ' + c.used + (c.user ? ', ID ' + c.user : '') : 'ещё не использован'].filter(Boolean).join(' · ')),
    c.phone ? el('button', { textContent: 'Разрешить другой телефон', onclick: () => act('unbind', { code: c.code }, 'Код снова можно будет ввести один раз, например на новом телефоне. На старом Premium останется. Разрешить?') })
      : el('button', { textContent: 'Скопировать', onclick: () => copy(c.code) }),
    el('button', { textContent: 'Удалить', onclick: () => act('remove', { code: c.code }, c.phone ? 'Удалить из списка? На телефоне покупателя Premium останется.' : 'Удалить код? Ввести его больше не получится.') })));
}

// Вход по отпечатку: палец проверяет телефон, на сервер уходит только подпись
const b64 = b => btoa(String.fromCharCode(...new Uint8Array(b))).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '');
const bytes = s => Uint8Array.from(atob(s.replaceAll('-', '+').replaceAll('_', '/')), c => c.charCodeAt(0));
const creds = ids => ids.map(id => ({ type: 'public-key', id: bytes(id) }));
const canFinger = async () => { try { return await PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable(); } catch { return false; } };
const reason = e => e.name === 'NotAllowedError' ? 'Отпечаток не подтверждён' : e.name === 'InvalidStateError' ? 'На этом телефоне вход по отпечатку уже включён' : e.message;

async function fingerLogin() {
  try {
    const q = await api('key-ask', { x: 1 });
    if (!q.have.length) throw new Error('Вход по отпечатку не включён. Войди по паролю');
    const c = await navigator.credentials.get({ publicKey: { challenge: bytes(q.challenge), rpId: q.rp, allowCredentials: creds(q.have), userVerification: 'required', timeout: 60000 } });
    await api('key-login', { id: b64(c.rawId), client: b64(c.response.clientDataJSON), auth: b64(c.response.authenticatorData), signature: b64(c.response.signature) });
    await start();
  } catch (e) { say(reason(e)); }
}
async function offerFinger() {
  try {
    const q = await api('key-ask', { x: 1 }), ok = q.have.length && await canFinger();
    $('finger').hidden = !ok; $('pwl').hidden = $('enter').hidden = q.only; $('nofinger').hidden = !q.only || ok; $('pw').required = !q.only;
  } catch { $('finger').hidden = true; }
}

async function entry(v) {
  v.append(el('h2', {}, 'Вход по отпечатку'), el('p', {}, 'Отпечаток остаётся в телефоне, сюда приходит только подтверждение.'));
  for (const k of keys) v.append(el('div', { className: 'code' }, el('b', {}, k.name), el('p', {}, 'включён ' + k.created), el('button', { textContent: 'Отключить', onclick: async () => {
    if (!confirm('Отключить вход по отпечатку для «' + k.name + '»?')) return;
    try { keys = (await api('key-remove', { id: k.id })).keys; render(); } catch (e) { say(e.message); }
  } })));
  if (keys.length) v.append(el('label', { className: 'check' }, el('input', { type: 'checkbox', checked: only, onchange: async e => {
    const on = e.target.checked;
    if (on && !confirm('Выключить вход по паролю? Войти можно будет только отпечатком.')) { e.target.checked = false; return; }
    try { only = (await api('only', { on })).only; say(only ? 'Теперь вход только по отпечатку' : 'Вход по паролю снова работает'); } catch (x) { say(x.message); }
    e.target.checked = only;
  } }), 'Входить только по отпечатку'));
  const pw = el('input', { type: 'password', autocomplete: 'current-password' }), name = el('input', { value: 'Мой телефон', maxLength: 40 });
  const add = el('button', { className: 'main', textContent: 'Включить на этом телефоне', onclick: async () => {
    add.disabled = true;
    try {
      const q = await api('key-add', { password: pw.value });
      const c = await navigator.credentials.create({ publicKey: { challenge: bytes(q.challenge), rp: { id: q.rp, name: 'Админка расписания' }, user: { id: new TextEncoder().encode('admin'), name: 'admin', displayName: 'Админ' },
        pubKeyCredParams: [{ type: 'public-key', alg: -7 }], excludeCredentials: creds(q.have), authenticatorSelection: { authenticatorAttachment: 'platform', residentKey: 'preferred', userVerification: 'required' }, attestation: 'none', timeout: 60000 } });
      keys = (await api('key-save', { id: b64(c.rawId), client: b64(c.response.clientDataJSON), auth: b64(c.response.getAuthenticatorData()), public: b64(c.response.getPublicKey()), name: name.value })).keys;
      render(); say('Готово, теперь можно входить по отпечатку');
    } catch (e) { say(reason(e)); add.disabled = false; }
  } });
  const box = el('div'); v.append(box);
  if (await canFinger()) box.append(el('label', {}, 'Пароль ещё раз', pw), el('label', {}, 'Название', name), add);
  else box.append(el('p', {}, 'Этот браузер не видит сканер. Открой админку в Chrome и проверь, что на телефоне включена блокировка экрана с отпечатком.'));
  v.append(el('h2', {}, 'Пароль'), el('p', {}, hint + 'Смена пароля закрывает все входы, отключает все отпечатки и снова разрешает вход по паролю. Так можно вернуться, если отпечаток перестал работать.'));
  v.append(el('h2', {}, 'Вход'), el('button', { textContent: 'Выйти из админки', onclick: async () => { try { await api('logout', { x: 1 }); } catch {} lastCode = ''; show(false); } }));
}

function people(v) {
  const ago = d => Math.round((new Date(iso(new Date())) - new Date(d)) / 864e5), n = f => users.filter(f).length;
  const grade = c => c.slice(0, -1) + ({ a: 'А', b: 'Б', v: 'В', g: 'Г', d: 'Д', e: 'Е', l: 'Л' }[c.slice(-1)] || c.slice(-1));
  const count = f => { const m = {}; users.forEach(u => m[f(u)] = (m[f(u)] || 0) + 1); return Object.entries(m).sort((a, b) => b[1] - a[1]).map(x => x.join(': ')).join(', '); };
  v.append(el('h2', {}, 'Всего: ' + users.length), el('p', {}, `Сегодня ${n(u => ago(u.seen) < 1)}, за неделю ${n(u => ago(u.seen) < 7)}. Номер получают все, у кого версия 3.1 и новее.`));
  if (!users.length) return;
  v.append(el('p', {}, 'Классы: ' + count(u => grade(u.class))), el('p', {}, 'Версии: ' + count(u => u.version)));
  const list = el('div'), find = el('input', { inputMode: 'numeric', placeholder: 'Найти по ID', 'aria-label': 'Найти по ID', oninput: () => fill() });
  const fill = () => list.replaceChildren(...users.filter(u => !find.value.trim() || String(u.id) === find.value.trim()).slice(0, 300).map(u => {
    const pro = codes.find(c => c.user === u.id), d = ago(u.seen);
    return el('div', { className: 'code' }, el('b', {}, 'ID ' + u.id), el('p', {}, [grade(u.class), 'версия ' + u.version, 'активность: ' + (d < 1 ? 'сегодня' : d === 1 ? 'вчера' : d + ' дн. назад'), 'появился номер ' + u.created, pro ? 'Premium' + (pro.note ? ': ' + pro.note : '') : ''].filter(Boolean).join(' · ')),
      el('button', { textContent: 'Удалить', onclick: async () => { if (!confirm(`Удалить ID ${u.id}? Если человек пользуется приложением, он получит новый номер.`)) return; try { users = (await api('forget', { id: u.id })).users; render(); } catch (e) { say(e.message); } } }));
  }));
  v.append(find, list); fill();
}

function errors(v) {
  v.append(el('h2', {}, crashes.length ? 'Разных ошибок: ' + crashes.length : 'Ошибок нет'),
    el('p', {}, 'Если приложение вылетит у кого-то с версией 3.3 или новее, отчёт появится здесь после следующего запуска. Скопируй его и пришли Claude.'));
  for (const c of crashes) {
    const about = [`версия ${c.version}`, `раз: ${c.count}`, c.first === c.last ? c.last : `с ${c.first} по ${c.last}`, c.phones.join('; '), c.ids.length ? 'ID ' + c.ids.join(', ') : ''].filter(Boolean).join(' · ');
    v.append(el('div', { className: 'code' }, el('b', {}, c.trace.split('\n')[0]), el('p', {}, about),
      el('details', {}, el('summary', {}, 'Место в коде'), el('code', { className: 'trace' }, c.trace)),
      el('button', { textContent: 'Скопировать', onclick: () => copy(about + '\n' + c.trace) }),
      el('button', { textContent: 'Убрать', onclick: async () => { try { crashes = (await api('crash-remove', { sig: c.sig })).crashes; render(); } catch (e) { say(e.message); } } })));
  }
}

// Что готовится, но в приложение ещё не попало
async function fresh(v) {
  v.append(el('h2', {}, 'Начальные экраны и вся школа'), el('p', {}, 'Это черновик, ученики его не видят. Пройди экраны как новый пользователь и посмотри расписание любого класса.'),
    el('button', { className: 'main', textContent: 'Открыть предпросмотр', onclick: () => location.href = 'preview' }));
  const box = el('div'); v.append(box);
  try {
    const d = await api('preview');
    const by = {}; d.blanks.forEach(b => (by[b.class] ??= []).push(`${b.day}, ${b.lesson} урок, ${b.subject}`));
    box.append(el('h2', {}, `Уточнить кабинеты: ${d.blanks.length}`), el('p', {}, 'На фото они не читаются. Спроси у этих классов.'),
      el('ul', {}, ...Object.entries(by).map(([c, l]) => el('li', {}, el('b', {}, c), ': ' + l.join('; ')))),
      el('h2', {}, 'Два класса в одном кабинете'), el('p', {}, 'Так получилось по листам. Возможно, ошибка в самом расписании.'),
      el('ul', {}, ...d.same.map(x => el('li', {}, `${x.day}, ${x.lesson} урок, каб. ${x.room}: ${x.who.join(' и ')}`))),
      el('h2', {}, 'Спорные места'), el('ul', {}, ...d.notes.map(n => el('li', {}, n))));
  } catch (e) { box.append(el('p', {}, e.message)); }
}

function render() {
  $('tabs').replaceChildren(...TABS.map((n, i) => el('button', { role: 'tab', 'aria-selected': String(i === tab), onclick: () => { tab = i; render(); } }, icon(i), i === 9 && crashes.length ? n + ': ' + crashes.length : n)));
  $('view').replaceChildren();
  [changes, schedule, bells, holidays, notice, premium, fresh, people, entry, errors][tab]($('view'));
  dirty();
}

$('login').onsubmit = async e => {
  e.preventDefault();
  try { await api('login', { password: $('pw').value }); $('pw').value = ''; await start(); } catch (x) { say(x.message); }
};
$('finger').onclick = fingerLogin;
$('undo').onclick = () => { accept(live); render(); };
$('save').onclick = async () => {
  $('save').disabled = true;
  try { const r = await api('save', { base: live.data, table: t }); accept(r.table); render(); say('Сохранено. Телефоны увидят при следующей проверке'); }
  catch (x) { say(x.message); }
  $('save').disabled = false;
};
addEventListener('beforeunload', e => { if (!$('bar').hidden) e.preventDefault(); });
start();
