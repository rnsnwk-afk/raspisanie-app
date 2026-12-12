'use strict';
// Живой макет начальных экранов: ничего не сохраняет и не меняет
const $ = id => document.getElementById(id), root = document.documentElement;
let data, at = 0, cls = null, grade = null, color = 'green', day = Math.min(4, (new Date().getDay() + 6) % 7), tick;
const rooms = {};
const DAY = ['Пн', 'Вт', 'Ср', 'Чт', 'Пт'];
const ICON = [['Литература', 'book-open'], ['Казахский', 'message-circle'], ['Английский', 'languages'], ['Русский', 'book-open-text'], ['Алгебра', 'sigma'], ['Математика', 'sigma'], ['Геометрия', 'ruler'], ['Физика', 'atom'], ['Химия', 'flask-conical'], ['Биология', 'leaf'], ['Естеств', 'leaf'], ['География', 'globe'], ['Вс. история', 'scroll-text'], ['История', 'landmark'], ['Основы права', 'scale'], ['Информатика', 'laptop'], ['Физра', 'volleyball'], ['Труд', 'hammer'], ['Музыка', 'music'], ['НВП', 'shield']];

function el(tag, props = {}, ...kids) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) if (k === 'css') e.style.cssText = v; else if (k in e) e[k] = v; else e.setAttribute(k, v);
  e.append(...kids);
  return e;
}
function icon(name) {
  const ns = 'http://www.w3.org/2000/svg', s = document.createElementNS(ns, 'svg'), u = document.createElementNS(ns, 'use');
  s.setAttribute('viewBox', '0 0 24 24'); s.setAttribute('aria-hidden', 'true'); u.setAttribute('href', '#' + name); s.append(u);
  return s;
}
const tile = name => el('div', { className: 'tile' }, icon(name));
const item = (i, title, sub) => el('div', { className: 'item' }, tile(i), el('div', {}, el('b', {}, title), el('small', {}, sub)));
const go = (text, f = next, off = false) => el('button', { className: 'go', textContent: text, onclick: f, disabled: off });
const skip = text => el('button', { className: 'skip', textContent: text, onclick: next });
const grow = () => el('div', { className: 'grow' });
const stagger = (box, step = 55, from = 0) => [...box.children].forEach((c, i) => c.style.animationDelay = from + i * step + 'ms');

function welcome() {
  let left = 12 * 60 + 45;
  const clock = el('b', {}, '12:45');
  clearInterval(tick);
  tick = setInterval(() => { left = left > 0 ? left - 1 : 2399; clock.textContent = String(left / 60 | 0).padStart(2, '0') + ':' + String(left % 60).padStart(2, '0'); }, 1000);
  return [el('h1', {}, 'Привет! Теперь урок всегда перед глазами'), el('p', {}, 'Так он выглядит на экране блокировки:'),
    el('div', { className: 'note' }, el('small', {}, 'Расписание · 3 урок · до 10:20'), el('div', { className: 'plate' }, clock, el('div', {}, el('em', {}, 'Геометрия'), el('br'), 'каб. 220', el('br'), '→ География, 319'))),
    item('layout-grid', 'Виджет на главном экране', 'Урок, кабинет и время до звонка'), item('megaphone', 'Замены и объявления', 'Приходят сами через интернет'), item('palette', 'Темы на любой вкус', 'Можно собрать свою'),
    grow(), go('Начать')];
}

function choose() {
  const grades = [...new Set(data.classes.map(c => parseInt(c.name)))], letters = el('div', { className: 'grid pop' }), info = el('p', { css: 'min-height:2.8rem' }), ok = go('Дальше', next, !cls), h = el('h2', {}, 'Буква');
  const gs = el('div', { className: 'grid pop' }, ...grades.map(g => el('button', { className: 'chip', textContent: g, 'aria-pressed': String(g === grade), onclick: e => {
    grade = g; cls = null; ok.disabled = true;
    [...gs.children].forEach(b => b.setAttribute('aria-pressed', String(b === e.currentTarget)));
    show();
  } })));
  stagger(gs, 40, 150);
  const about = () => { info.textContent = cls ? `${cls.name}, ${cls.shift} смена. Уроки с ${data.bells[cls.shift][0][0].split('-')[0]}, в понедельник с ${cls.shift === 1 ? '8:00' : '14:15'}.` : ''; };
  function show() {
    h.hidden = !grade;
    letters.replaceChildren(...data.classes.filter(c => parseInt(c.name) === grade).map(c => el('button', { className: 'chip', textContent: c.name.slice(-1), 'aria-label': c.name, 'aria-pressed': String(c === cls), onclick: e => {
      cls = c; ok.disabled = false; for (const k in rooms) delete rooms[k];
      [...letters.children].forEach(b => b.setAttribute('aria-pressed', String(b === e.currentTarget)));
      about();
    } })));
    stagger(letters, 45);
    about();
  }
  show();
  return [el('h1', {}, 'В каком ты классе?'), el('p', {}, 'Расписание подставится само. Потом класс можно сменить в настройках.'), el('h2', {}, 'Класс'), gs, h, letters, info, grow(), ok];
}

function split() {
  const m = new Map();
  cls.days.forEach((d, i) => d.forEach(l => { const [s, r] = l.split('|'); if (r.includes('/')) { if (!m.has(l)) m.set(l, [s, r.split('/'), new Set()]); m.get(l)[2].add(DAY[i]); } }));
  return [...m];
}
function groups() {
  const list = split(), box = el('div', {});
  for (const [key, [subject, rs, when]] of list) {
    const two = el('div', { className: 'two' }, ...rs.map(r => el('button', { className: 'chip', textContent: r, 'aria-pressed': String(rooms[key] === r), onclick: e => {
      rooms[key] = r; [...two.children].forEach(b => b.setAttribute('aria-pressed', String(b === e.currentTarget)));
    } })));
    box.append(el('div', { className: 'card', css: 'margin-bottom:.6rem' }, el('b', {}, subject), el('small', { css: 'color:var(--m)' }, ' · ' + [...when].join(', ')), two));
  }
  return [el('h1', {}, 'Твои кабинеты'), el('p', {}, list.length ? 'На этих уроках класс делится на группы. Выбери, куда ходишь ты.' : 'Твой класс на группы не делится, выбирать нечего.'), box, grow(), go('Дальше'), skip('Выберу потом')];
}

function theme() {
  const C = { green: '#1b6b4c', blue: '#1f5fbf', teal: '#0b6e7c', pink: '#b02a6b', gray: '#3d4a52' };
  const dots = el('div', { className: 'dots pop' }, ...Object.entries(C).map(([n, c]) => el('button', { css: 'background:' + c, 'aria-label': n, 'aria-pressed': String(n === color), onclick: e => {
    color = n; root.dataset.c = n; [...dots.children].forEach(b => b.setAttribute('aria-pressed', String(b === e.currentTarget)));
  } }, icon('check'))));
  return [el('h1', {}, 'Выбери цвет'), el('p', {}, 'Им станут приложение, виджет и уведомление. Светлая или тёмная тема как в телефоне.'), dots, nowCard(), el('div', { className: 'card' }, ...lessons(cls, day).slice(0, 3)), grow(), go('Дальше')];
}

const allow = () => [el('h1', {}, 'Чтобы урок не пропадал'), el('p', {}, 'Телефон спросит два разрешения. Без них урок не появится на экране блокировки или сменится с опозданием.'),
  item('bell', 'Уведомления', 'Показывать урок и таймер'), item('battery-charging', 'Работа в фоне', 'Менять урок точно по звонку'), grow(), go('Разрешить'), skip('Не сейчас')];
const widget = () => [el('h1', {}, 'Поставим виджет?'), el('p', {}, 'Текущий урок будет прямо на главном экране телефона.'), nowCard(), grow(), go('Поставить виджет'), skip('Не сейчас')];

function ready() {
  const ok = el('div', { className: 'done' }); ok.append(icon('check')); ok.firstChild.innerHTML = '<path d="M20 6 9 17l-5-5"/>';
  return [ok, el('h1', { css: 'text-align:center' }, 'Всё готово!'), el('p', { css: 'text-align:center' }, 'Расписание ' + cls.name + ' загружено. Удачи на уроках!'), grow(), go('Открыть расписание')];
}

const min = s => { const [h, m] = s.split(':'); return h * 60 + +m; };
function bellsOf(c, d) { const b = data.bells[c.shift]; return d === 0 ? b[1].slice(1) : b[0]; }
function nowCard() {
  const n = new Date(), d = (n.getDay() + 6) % 7, m = n.getHours() * 60 + n.getMinutes();
  let a = 'Сейчас', b = 'Уроков нет', c = '';
  if (d < 5) {
    const bs = bellsOf(cls, d), i = cls.days[d].findIndex((_, i) => m < min(bs[i].split('-')[1]));
    if (i < 0) a = 'Уроки закончились', b = 'До завтра!';
    else { const [s, r] = cls.days[d][i].split('|'), [f, t] = bs[i].split('-'); a = m >= min(f) ? `${i + 1} урок · до ${t}` : `Дальше ${i + 1} урок · в ${f}`; b = s; c = r ? 'каб. ' + (rooms[cls.days[d][i]] || r) : ''; }
  }
  return el('div', { className: 'now' }, a, el('b', {}, b), c);
}
function lessons(c, d) {
  const bs = bellsOf(c, d);
  return c.days[d].map((l, i) => {
    const [s, r] = l.split('|'), lost = data.blanks.some(x => x.class === c.name && x.day.startsWith(['пон', 'вто', 'сре', 'чет', 'пят'][d]) && x.lesson === i + 1);
    return el('div', { className: 'les' }, el('i', {}, i + 1), tile((ICON.find(x => s.startsWith(x[0])) || [0, 'graduation-cap'])[1]), el('div', {}, s, el('small', {}, bs[i].replace('-', '–'))), lost ? el('strong', { className: 'q' }, 'уточнить') : el('strong', {}, rooms[l] || r));
  });
}
function home() {
  const list = el('div', { className: 'card in' });
  const fill = () => { list.replaceChildren(...lessons(cls, day)); stagger(list, 30); };
  const days = el('div', { className: 'days' }, ...DAY.map((n, i) => el('button', { textContent: n, 'aria-pressed': String(i === day), onclick: e => { day = i; [...days.children].forEach(b => b.setAttribute('aria-pressed', String(b === e.currentTarget))); fill(); } })));
  fill();
  return [el('h1', {}, cls.name), nowCard(), days, list, el('button', { className: 'skip', textContent: 'Посмотреть другой класс', onclick: () => show(1, -1) }), el('button', { className: 'skip', textContent: 'Запустить сначала', onclick: () => location.reload() })];
}

const STEPS = [welcome, choose, groups, theme, allow, widget, ready, home];
const next = () => show(at + 1, 1);
let busy = false;
function show(i, dir) {
  if (busy) return;
  clearInterval(tick);
  const old = $('stage').lastElementChild, s = el('section', { className: 'scr in' }, ...STEPS[i]());
  at = i;
  stagger(s, 60, dir ? 120 : 0);
  $('top').style.opacity = i === 0 || i > 5 ? 0 : 1; $('top').inert = i === 0 || i > 5;
  $('bar').firstElementChild.style.transform = `scaleX(${i / 6})`;
  $('stage')[dir < 0 ? 'prepend' : 'append'](s);
  if (!old || !dir) { old?.remove(); return; }
  if (matchMedia('(prefers-reduced-motion:reduce)').matches) { old.remove(); return; }
  busy = true;
  const o = { duration: 480, easing: 'cubic-bezier(.22,.9,.25,1)', fill: 'both' }, far = ['translateX(100%)', 'none'], near = ['translateX(-28%)', 'none'];
  s.animate({ transform: dir > 0 ? far : near }, o);
  old.animate({ transform: dir > 0 ? near.toReversed() : far.toReversed(), filter: dir > 0 ? ['none', 'brightness(.85)'] : ['none', 'none'] }, o).finished.then(() => { old.remove(); busy = false; });
}

function splash() {
  const s = el('div', { id: 'splash' });
  s.innerHTML = '<svg viewBox="0 0 24 24"><path pathLength="1" d="M21 7.5V6a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h3.5"/><path pathLength="1" d="M16 2v4" style="animation-delay:.35s"/><path pathLength="1" d="M8 2v4" style="animation-delay:.25s"/><path pathLength="1" d="M3 10h5" style="animation-delay:.45s"/><circle pathLength="1" cx="16" cy="16" r="6" style="animation-delay:.5s"/><path pathLength="1" class="hand" d="M17.5 17.5 16 16.3V14"/></svg>';
  s.append(el('div', {}, ...[...'Расписание'].map((c, i) => el('span', { css: `animation-delay:${900 + i * 45}ms` }, c))));
  $('phone').append(s);
  setTimeout(() => { show(0, 0); s.classList.add('out'); setTimeout(() => s.remove(), 900); }, matchMedia('(prefers-reduced-motion:reduce)').matches ? 500 : 2300);
}

$('back').onclick = () => show(at - 1, -1);
$('top').style.opacity = 0;
fetch('api/preview').then(r => { if (!r.ok) throw 0; return r.json(); }).then(d => { data = d; splash(); }).catch(() => location.href = './');
