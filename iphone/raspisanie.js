// Расписание 9Д: виджет для айфона. Данные берёт с того же сервера, что и приложение на Android.
const URL_DATA = "https://your-domain.example/update.json"
const GREEN = new Color("#1B6B4C"), WHITE = new Color("#FFFFFF"), SOFT = new Color("#CFE3D9")
const ON_DAY = ["В понедельник", "Во вторник", "В среду", "В четверг", "В пятницу", "В субботу", "В воскресенье"]
const MONTHS = ["января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря"]

// ---------- файлы на телефоне ----------
const fm = FileManager.local()
const file = name => fm.joinPath(fm.documentsDirectory(), name)
function read(name) { try { return JSON.parse(fm.readString(file(name))) } catch (e) { return null } }
function write(name, value) { fm.writeString(file(name), JSON.stringify(value)) }

async function load() {
  try {
    const r = new Request(URL_DATA)
    r.timeoutInterval = 8
    const d = await r.loadJSON()
    if (!Array.isArray(d.days) || !Array.isArray(d.bells) || !Array.isArray(d.types)) throw new Error("не расписание")
    write("raspisanie-data.json", d)
    return d
  } catch (e) {
    return read("raspisanie-data.json")       // нет интернета: последнее сохранённое
  }
}

// ---------- уроки, правила те же, что в приложении ----------
const two = n => String(n).padStart(2, "0")
const ymd = d => d.getFullYear() + "-" + two(d.getMonth() + 1) + "-" + two(d.getDate())
const plus = (d, n) => new Date(d.getFullYear(), d.getMonth(), d.getDate() + n)
const at = (d, min) => new Date(d.getFullYear(), d.getMonth(), d.getDate(), 0, min)
const hm = m => Math.floor(m / 60) + ":" + two(m % 60)
const weekday = d => (d.getDay() + 6) % 7
const cut = s => { const i = s.indexOf("|"); return i < 0 ? [s, ""] : [s.slice(0, i), s.slice(i + 1)] }
const roomText = r => /^\d/.test(r) ? "каб. " + r : r
const withRoom = s => s.subject + (s.room ? ", " + roomText(s.room) : "")

function holiday(t, d) {
  const s = ymd(d), h = (t.daysOff || []).find(h => s >= h[0] && s <= h[1])
  return h ? h[2] : null
}

function slots(t, groups, d) {
  const day = weekday(d), date = ymd(d), changes = t.changes || {}
  if (day > 5 || holiday(t, d)) return []
  const list = (t.days[day] || []).slice()
  for (const k of Object.keys(changes)) {
    if (!k.startsWith(date + "|")) continue
    const i = Number(k.slice(11))
    while (list.length <= i) list.push("|")
    list[i] = changes[k]
  }
  if (!list.some(l => cut(l)[0])) return []
  const times = t.bells[t.types[day]].map(b => {
    const m = b.match(/(\d+):(\d+)-(\d+):(\d+)/)
    return m ? { start: m[1] * 60 + +m[2], end: m[3] * 60 + +m[4] } : null
  })
  const shift = t.types[day] === 1 ? 1 : 0, out = []
  if (shift && times[0]) out.push({ num: 0, subject: "Классный час", room: "", ...times[0] })
  list.forEach((l, i) => {
    const [subject, room] = cut(l), time = times[i + shift]
    if (subject && time) out.push({ num: i + 1, subject, room: groups[l] || room, changed: (date + "|" + i) in changes, ...time })
  })
  return out
}

function state(t, groups, now) {
  const today = slots(t, groups, now), min = now.getHours() * 60 + now.getMinutes()
  const i = today.findIndex(s => min < s.end)
  if (i >= 0) {
    const s = today[i], n = today[i + 1], rest = today.slice(i)
    if (min >= s.start) return {
      label: (s.num ? s.num + " урок" : "Сейчас") + " · до " + hm(s.end), title: s.subject, detail: roomText(s.room),
      timer: "до звонка", target: at(now, s.end), next: n ? "Дальше: " + withRoom(n) : "Последний урок",
      short: "до " + hm(s.end), rest
    }
    return {
      label: i ? "Перемена" : "Скоро в школу", title: s.subject, detail: roomText(s.room), timer: "до урока", target: at(now, s.start),
      next: (s.num ? s.num + " урок, " : "") + hm(s.start) + "–" + hm(s.end), short: "в " + hm(s.start), rest
    }
  }
  const st = { label: holiday(t, now) || (today.length ? "Уроки закончились" : "Сегодня уроков нет"), title: "Расписание пустое", detail: "", next: "", short: "", rest: [] }
  for (let d = 1; d <= 150; d++) {
    const day = plus(now, d), list = slots(t, groups, day)
    if (!list.length) continue
    st.title = (d === 1 ? "Завтра" : d < 7 ? ON_DAY[weekday(day)] : day.getDate() + " " + MONTHS[day.getMonth()]) + " к " + hm(list[0].start)
    st.next = "Первый урок: " + withRoom(list[0].num === 0 && list[1] ? list[1] : list[0])
    st.rest = list
    break
  }
  return st
}

// Айфон сам решает, когда обновить виджет. Просим к следующему звонку, но не реже раза в час, чтобы приходили замены.
function refreshAt(st, now) {
  const hour = now.getTime() + 3600000
  return new Date(st.target ? Math.min(st.target.getTime() + 1000, hour) : Math.min(at(plus(now, 1), 0).getTime() + 1000, hour))
}

// ---------- рисунок ----------
function text(box, s, size, color, bold, lines) {
  const t = box.addText(s)
  t.font = bold ? Font.boldSystemFont(size) : Font.systemFont(size)
  if (color) t.textColor = color
  t.lineLimit = lines || 1
  t.minimumScaleFactor = 0.7
  return t
}

function timer(box, st, size, color) {
  const d = box.addDate(st.target)
  d.applyTimerStyle()
  d.font = Font.boldMonospacedSystemFont(size)
  if (color) d.textColor = color
  d.lineLimit = 1
  d.minimumScaleFactor = 0.6
  return d
}

function main(box, st, big) {
  text(box, st.label, 12, SOFT)
  box.addSpacer(2)
  text(box, st.title, big ? 20 : 18, WHITE, true, st.target ? 1 : 2)
  if (st.detail) text(box, st.detail, 14, WHITE)
  box.addSpacer()
  if (st.target) {
    timer(box, st, big ? 28 : 25, WHITE)
    text(box, st.timer, 11, SOFT)
    box.addSpacer(4)
  }
  if (st.next) text(box, st.next, 12, WHITE, false, 2)
}

function rows(box, st, count, size) {
  st.rest.slice(0, count).forEach((s, i) => {
    if (i) box.addSpacer(size > 12 ? 7 : 4)
    const r = box.addStack()
    r.centerAlignContent()
    const time = text(r, hm(s.start), size, SOFT)
    time.font = Font.regularMonospacedSystemFont(size)
    r.addSpacer(6)
    text(r, s.subject + (s.changed ? " (замена)" : ""), size, WHITE, i === 0 && !!st.target)
    r.addSpacer()
    if (s.room) text(r, s.room, size, WHITE)
  })
}

function draw(t, groups, family, now) {
  const w = new ListWidget()
  if (!t) {
    text(w, "Нет интернета. Расписание появится, когда телефон подключится", 12, null, false, 4)
    w.refreshAfterDate = new Date(now.getTime() + 15 * 60000)
    return w
  }
  const st = state(t, groups, now)
  w.refreshAfterDate = refreshAt(st, now)
  if (family === "accessoryInline") {
    w.addText(st.target ? [st.title, st.rest[0].room, st.short].filter(Boolean).join(" ") : st.title)
    return w
  }
  if (family === "accessoryCircular") {
    w.addAccessoryWidgetBackground = true
    if (st.target) {
      text(w, st.rest[0].room || st.title, 12, null, true).centerAlignText()
      timer(w, st, 12).centerAlignText()
    } else text(w, st.rest.length ? hm(st.rest[0].start) : "нет", 14, null, true).centerAlignText()
    return w
  }
  if (family === "accessoryRectangular") {
    text(w, st.title + (st.target && st.rest[0].room ? ", " + st.rest[0].room : ""), 15, null, true)
    if (st.target) {
      const r = w.addStack()
      r.centerAlignContent()
      text(r, st.timer + " ", 13)
      timer(r, st, 13)
    } else text(w, st.label, 13)
    if (st.next) text(w, st.next, 12)
    return w
  }
  w.backgroundColor = GREEN
  w.setPadding(14, 14, 14, 14)
  const note = t.notice && t.notice.until >= ymd(now) ? t.notice.text.replace(/\s+/g, " ") : ""
  if (family === "medium") {
    const row = w.addStack(), left = row.addStack()
    left.layoutVertically()
    left.size = new Size(130, 0)
    main(left, st, false)
    row.addSpacer(12)
    const right = row.addStack()
    right.layoutVertically()
    rows(right, st, note ? 4 : 6, 12)
    if (note) { right.addSpacer(5); text(right, note, 11, SOFT, false, 2) }
  } else if (family === "large") {
    main(w, st, true)
    w.addSpacer(14)
    rows(w, st, 8, 15)
    if (note) { w.addSpacer(10); text(w, note, 13, SOFT, false, 3) }
  } else main(w, st, false)
  return w
}

// ---------- выбор кабинетов, когда класс делится на группы ----------
function splits(t) {
  const all = t.days.flat().concat(Object.values(t.changes || {}))
  return [...new Set(all)].filter(l => cut(l)[0] && cut(l)[1].includes("/"))
}

async function choose(t, groups, only) {
  for (const l of only) {
    const [subject, rooms] = cut(l), list = rooms.split("/").map(r => r.trim()), a = new Alert()
    const days = t.days.map((d, i) => d.includes(l) ? ON_DAY[i].toLowerCase() : "").filter(Boolean)
    a.title = subject
    a.message = "В каком кабинете твоя группа" + (days.length ? " " + days.join(" и ") : "") + "?"
    list.forEach(r => a.addAction(r))
    a.addCancelAction("Пропустить")
    const i = await a.presentAlert()
    if (i >= 0) groups[l] = list[i]; else delete groups[l]
  }
  write("raspisanie-groups.json", groups)
}

// ---------- запуск ----------
const table = await load(), groups = read("raspisanie-groups.json") || {}
if (config.runsInWidget || config.runsInAccessoryWidget) {
  Script.setWidget(draw(table, groups, config.widgetFamily || "small", new Date()))
} else if (!table) {
  const a = new Alert()
  a.title = "Нет интернета"
  a.message = "Подключись и запусти ещё раз."
  a.addAction("Понятно")
  await a.presentAlert()
} else if (!fm.fileExists(file("raspisanie-groups.json"))) {
  await choose(table, groups, splits(table))
  await draw(table, groups, "large", new Date()).presentLarge()
} else {
  const a = new Alert()
  a.title = "Расписание 9Д"
  a.addAction("Показать уроки")
  a.addAction("Выбрать мои кабинеты")
  a.addCancelAction("Закрыть")
  const i = await a.presentSheet()
  if (i === 1) await choose(table, groups, splits(table))
  if (i >= 0) await draw(table, groups, "large", new Date()).presentLarge()
}
Script.complete()
