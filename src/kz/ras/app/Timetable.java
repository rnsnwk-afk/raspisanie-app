package kz.ras.app;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Расписание и расчёт «что сейчас». Без Android-классов, чтобы проверять тестами. */
final class Timetable {
    static final int DAYS = 6;                 // Пн..Сб
    static final int NORMAL = 0, CLASS_HOUR = 1;
    static final int NOTIFY_BEFORE_MIN = 30;

    static final String[] DEFAULT_BELLS = {
        "8:00-8:40\n8:45-9:25\n9:40-10:20\n10:35-11:15\n11:25-12:05\n12:15-12:55\n13:00-13:40",
        // первая строка: классный час
        "8:00-8:25\n8:30-9:05\n9:20-9:55\n10:10-10:45\n10:55-11:30\n11:40-12:15\n12:20-12:55\n13:00-13:30"
    };
    static final String[] DEFAULT_DAYS = {
        "Русский|312\nЛитература|312\nГеография|106\nКазахский|309/103\nАлгебра|220\nФизра|\nБиология|319",
        "Английский|105/318\nХимия|317\nГеометрия|220\nФизика|219\nКазахский|309/216\nИстория|315\nТруд|103",
        "Биология|319\nАлгебра|220\nРусский|312\nЛитература|312\nФизра|\nОсновы права|129\nИнформатика|217/218",
        "Казахский|309/103\nИстория|212\nГеометрия|220\nГеография|319\nХимия|317\nАнглийский|129/218\nФизика|219",
        "Английский|105/318\nФизра|\nЛитература|312\nВс. история|315\nАлгебра|220\nКазахский|314/313",
        ""
    };
    static final int[] DEFAULT_TYPES = {CLASS_HOUR, NORMAL, NORMAL, NORMAL, NORMAL, NORMAL};
    // Всё вшитое ниже не менять: это точка отсчёта для старых установок. Новое расписание идёт через school.json и publish.sh.

    /** Дни без уроков на 2026–2027 учебный год: каникулы по приказу Минпросвещения, праздники с переносами. */
    static final String[][] DAYS_OFF = {
        {"2026-12-16", "2026-12-16", "День независимости"},
        {"2026-12-28", "2027-01-10", "Зимние каникулы"},
        {"2027-03-08", "2027-03-08", "Международный женский день"},
        {"2027-03-15", "2027-03-15", "День Конституции"},
        {"2027-03-22", "2027-03-28", "Весенние каникулы"},
        {"2027-05-03", "2027-05-03", "Выходной за 1 мая"},
        {"2027-05-07", "2027-05-07", "День защитника Отечества"},
        {"2027-05-10", "2027-05-10", "Выходной за 9 мая"},
        {"2027-05-26", "2027-08-31", "Летние каникулы"},
    };
    private static final String[] ON_DAY = {"В понедельник", "Во вторник", "В среду", "В четверг", "В пятницу", "В субботу"};

    private static final String[] MONTHS = {"января", "февраля", "марта", "апреля", "мая", "июня",
        "июля", "августа", "сентября", "октября", "ноября", "декабря"};

    static final class Slot {
        int num, start, end;                   // num 0 = классный час; минуты от полуночи
        String subject, room;
        String withRoom() { return room.isEmpty() ? subject : subject + ", " + roomText(room); }
        String time() { return hm(start) + "–" + hm(end); }
    }

    enum Kind { LESSON, BREAK, BEFORE, DONE }

    static final class State {
        Kind kind;
        Slot current;                          // идёт сейчас (LESSON)
        String label, title, detail = "", timerLabel = "", next = "";
        String brief = "";                     // короткое next для свёрнутого уведомления
        LocalDateTime target;                  // куда идёт отсчёт, null если некуда
        LocalDateTime wake;                    // когда пересчитать
        boolean notify;
    }

    final String[] days = DEFAULT_DAYS.clone();
    final String[] bells = DEFAULT_BELLS.clone();
    final int[] types = DEFAULT_TYPES.clone();
    String[][] daysOff = DAYS_OFF;
    /** «Казахский|309/103» -> свой кабинет (или «309/103», если выбрано показывать оба). */
    final Map<String, String> groups = new TreeMap<>();
    /** «2026-12-03|1» (дата и номер места с нуля) -> «Предмет|кабинет»; «|» значит, что урока не будет. */
    final Map<String, String> changes = new TreeMap<>();
    /** Первые дни тех daysOff, которые ученик отключил: в его школе тогда учатся. */
    final Set<String> schoolOpen = new TreeSet<>();
    /** Замены для всего класса из админки, в том же виде, что changes. Своя замена важнее. */
    Map<String, String> schoolChanges = new TreeMap<>();
    /** Добавленные вручную дни без уроков: первый и последний включительно. */
    final List<LocalDate[]> holidays = new ArrayList<>();

    static String dateText(LocalDate d) { return d.getDayOfMonth() + " " + MONTHS[d.getMonthValue() - 1]; }

    /** Название каникул или праздника, null в обычный день. */
    String holiday(LocalDate d) {
        String s = d.toString();
        for (String[] h : daysOff)
            if (s.compareTo(h[0]) >= 0 && s.compareTo(h[1]) <= 0 && !schoolOpen.contains(h[0])) return h[2];
        for (LocalDate[] h : holidays) if (!d.isBefore(h[0]) && !d.isAfter(h[1])) return "Каникулы";
        return null;
    }

    /** Уроки с двумя кабинетами: ключ -> варианты. */
    Map<String, String[]> splitLessons() {
        Map<String, String[]> out = new LinkedHashMap<>();
        for (int d = 0; d < DAYS; d++)
            for (String[] l : lessons(d)) {
                String[] rooms = l[1].trim().split("\\s*/\\s*");
                if (!l[0].isEmpty() && rooms.length > 1) out.put(l[0] + "|" + l[1], rooms);
            }
        return out;
    }

    boolean groupsChosen() { return groups.keySet().containsAll(splitLessons().keySet()); }

    /** Обычный урок дня, но уже со своим кабинетом. */
    String[] usual(int day, int index) {
        List<String[]> ls = lessons(day);
        if (index >= ls.size()) return new String[]{"", ""};
        return myRoom(ls.get(index));
    }

    private String[] myRoom(String[] l) {
        String mine = groups.get(l[0] + "|" + l[1]);
        return new String[]{l[0], mine == null ? l[1] : mine};
    }

    private static String[] split(String s) { int i = s.indexOf('|'); return new String[]{s.substring(0, i), s.substring(i + 1)}; }

    /** Урок на дату без учёта своей замены. */
    private String[] common(LocalDate date, int index) {
        String c = schoolChanges.get(date + "|" + index);
        return c == null ? usual(dayIndex(date), index) : myRoom(split(c));
    }

    boolean isMyChange(LocalDate date, int index) { return changes.containsKey(date + "|" + index); }
    boolean isChanged(LocalDate date, int index) { return isMyChange(date, index) || schoolChanges.containsKey(date + "|" + index); }

    /** Уроки на конкретную дату с учётом замен. */
    List<String[]> lessonsOn(LocalDate date) {
        List<String[]> out = new ArrayList<>();
        int day = dayIndex(date);
        if (day >= DAYS || holiday(date) != null) return out;
        int n = lessons(day).size();
        for (String k : schoolChanges.keySet())  // в админке можно добавить урок в конец дня
            if (k.startsWith(date + "|")) n = Math.max(n, Integer.parseInt(k.substring(11)) + 1);
        for (int i = 0; i < n; i++) {
            String c = changes.get(date + "|" + i);
            out.add(c == null ? common(date, i) : split(c));
        }
        return out;
    }

    /** Вечернее напоминание про этот день: [заголовок, коротко, подробно]. null, если уроков нет. */
    String[] dayPlan(LocalDate date) {
        List<Slot> ss = slots(date);
        if (ss.isEmpty()) return null;
        int n = 0;
        StringBuilder all = new StringBuilder(), names = new StringBuilder(), changed = new StringBuilder();
        for (Slot s : ss) {
            if (s.num == 0) { all.append("Классный час\n"); continue; }
            n++;
            boolean c = isChanged(date, s.num - 1);
            all.append(s.num).append(". ").append(s.withRoom()).append(c ? " (замена)" : "").append('\n');
            names.append(names.length() > 0 ? ", " : "").append(s.subject);
            if (c) changed.append(changed.length() > 0 ? ", " : "").append(s.num).append(" урок ").append(s.withRoom());
        }
        List<String[]> ls = lessonsOn(date);
        for (int i = 0; i < ls.size(); i++) if (ls.get(i)[0].isEmpty() && isChanged(date, i)) {
            String was = usual(dayIndex(date), i)[0];
            String off = (i + 1) + " урока не будет" + (was.isEmpty() ? "" : " (" + was + ")");
            all.append(off).append('\n');
            changed.append(changed.length() > 0 ? ", " : "").append(off);
        }
        int t = n % 10, h = n % 100;
        return new String[]{"Завтра к " + hm(ss.get(0).start) + ", " + n + (t == 1 && h != 11 ? " урок" : t >= 2 && t <= 4 && (h < 12 || h > 14) ? " урока" : " уроков"),
                changed.length() > 0 ? "Замены: " + changed : names.toString(), all.toString().trim()};
    }

    /** «Зимние каникулы через 17 учебных дней». Пусто, если каникулы уже идут или неизвестны. */
    String untilBreak(LocalDate today) {
        LocalDate start = null;
        String name = "";
        for (String[] h : daysOff) {
            LocalDate a = LocalDate.parse(h[0]), b = LocalDate.parse(h[1]);
            if (b.isBefore(a.plusDays(4)) || schoolOpen.contains(h[0]) || b.isBefore(today)) continue;   // праздники в один день не считаем
            if (!a.isAfter(today)) return "";
            if (start == null || a.isBefore(start)) { start = a; name = h[2]; }
        }
        if (start == null) return "";
        int n = 0;
        for (LocalDate d = today.plusDays(1); d.isBefore(start); d = d.plusDays(1)) if (!slots(d).isEmpty()) n++;
        if (n == 0) return name + ": учебных дней больше нет";
        int t = n % 10, h = n % 100;
        return name + " через " + n + (t == 1 && h != 11 ? " учебный день" : t >= 2 && t <= 4 && (h < 12 || h > 14) ? " учебных дня" : " учебных дней");
    }

    void change(LocalDate date, int index, String subject, String room) {
        String[] u = common(date, index);
        String s = clean(subject), r = s.isEmpty() ? "" : clean(room);
        if (s.equals(u[0]) && r.equals(u[1])) undoChange(date, index);
        else changes.put(date + "|" + index, s + "|" + r);
    }

    void undoChange(LocalDate date, int index) { changes.remove(date + "|" + index); }

    /** Для перехода с версий до 1.6, больше не увеличивать. */
    static final int DATA_VERSION = 1;

    /** Вносит правки школы в расписание, сохранённое на телефоне старой версией. Остальные изменения ученика не трогает. */
    void applyUpdates(int savedVersion) {
        if (savedVersion < 1) changeRoom(3, "Английский", "217/218", "217", "129/218", "129");
    }

    /** Принимает новое общее расписание: берёт всё, что ученик не менял сам (то есть что совпадает со старым общим). */
    void merge(Timetable old, Timetable fresh) {
        for (int d = 0; d < DAYS; d++) {
            List<String[]> was = old.lessons(d), now = fresh.lessons(d), mine = lessons(d);
            int n = Math.max(mine.size(), Math.max(was.size(), now.size()));
            for (int i = 0; i < n; i++) {
                String[] w = item(was, i), f = item(now, i), m = item(mine, i);
                if (!m[0].equals(w[0]) || !m[1].equals(w[1])) continue;
                setLesson(d, i, f[0], f[1]);
                moveGroup(w, f);
            }
            if (types[d] == old.types[d]) types[d] = fresh.types[d];
        }
        for (int i = 0; i < bells.length; i++) if (bells[i].equals(old.bells[i])) bells[i] = fresh.bells[i];
        daysOff = fresh.daysOff;
    }

    private static String[] item(List<String[]> l, int i) { return i < l.size() ? l.get(i) : new String[]{"", ""}; }

    /** Кабинеты группы поменялись: выбранная группа остаётся той же по порядку. */
    private void moveGroup(String[] was, String[] now) {
        String mine = groups.get(was[0] + "|" + was[1]);
        String[] a = was[1].trim().split("\\s*/\\s*"), b = now[1].trim().split("\\s*/\\s*");
        if (mine == null || !was[0].equals(now[0]) || was[1].equals(now[1]) || a.length != b.length) return;
        String next = now[1];
        for (int i = 0; i < a.length; i++) if (a[i].equals(mine)) next = b[i];
        groups.putIfAbsent(now[0] + "|" + now[1], next);
    }

    private void changeRoom(int day, String subject, String oldRooms, String oldMine, String newRooms, String newMine) {
        String from = subject + "|" + oldRooms, to = subject + "|" + newRooms;
        String[] ls = days[day].split("\n", -1);
        boolean found = false;
        for (int i = 0; i < ls.length; i++) if (ls[i].equals(from)) { ls[i] = to; found = true; }
        if (!found) return;
        days[day] = String.join("\n", ls);
        String mine = groups.remove(from);
        if (mine != null) groups.put(to, mine.equals(oldMine) ? newMine : mine.equals(oldRooms) ? newRooms : mine);
    }

    /** Убирает прошедшие замены и каникулы. */
    void forgetBefore(LocalDate today) {
        changes.keySet().removeIf(k -> k.substring(0, 10).compareTo(today.toString()) < 0);
        holidays.removeIf(h -> h[1].isBefore(today));
    }

    static String hm(int m) { return m / 60 + ":" + (m % 60 < 10 ? "0" : "") + m % 60; }

    static String roomText(String r) {
        return !r.isEmpty() && Character.isDigit(r.charAt(0)) ? "каб. " + r : r;
    }

    /** Разбирает звонки, по одному «8:00-8:40» в строке. Бросает IllegalArgumentException с понятным текстом. */
    static final int[] NO_TIME = {-1, -1};

    static List<int[]> parseBells(String text) {
        List<int[]> out = new ArrayList<>();
        int prev = 0;
        for (String raw : text.split("\n")) {
            String s = raw.trim();
            if (s.isEmpty()) continue;
            if (s.equals("-") && out.isEmpty()) { out.add(NO_TIME); continue; }   // классного часа нет или время неизвестно
            if (!s.matches("\\d{1,2}[:.]\\d{2}\\s*[-–—]\\s*\\d{1,2}[:.]\\d{2}"))
                throw new IllegalArgumentException("Не понял строку «" + s + "». Нужно так: 8:00-8:40");
            String[] p = s.split("\\s*[-–—:.]\\s*");
            int h1 = Integer.parseInt(p[0]), m1 = Integer.parseInt(p[1]), h2 = Integer.parseInt(p[2]), m2 = Integer.parseInt(p[3]);
            int a = h1 * 60 + m1, b = h2 * 60 + m2;
            if (h1 > 23 || h2 > 23 || m1 > 59 || m2 > 59 || b <= a || a < prev)
                throw new IllegalArgumentException("Проверь время в строке «" + s + "»");
            prev = b;
            out.add(new int[]{a, b});
        }
        if (out.isEmpty() || out.size() == 1 && out.get(0) == NO_TIME) throw new IllegalArgumentException("Нужен хотя бы один звонок");
        return out;
    }

    /** Уроки дня вместе с пустыми местами: [предмет, кабинет]. */
    List<String[]> lessons(int day) {
        List<String[]> out = new ArrayList<>();
        if (days[day].isEmpty()) return out;
        for (String l : days[day].split("\n", -1)) {
            int i = l.indexOf('|');
            out.add(i < 0 ? new String[]{l, ""} : new String[]{l.substring(0, i), l.substring(i + 1)});
        }
        return out;
    }

    void setLesson(int day, int index, String subject, String room) {
        List<String[]> ls = lessons(day);
        while (ls.size() <= index) ls.add(new String[]{"", ""});
        ls.set(index, new String[]{clean(subject), clean(room)});
        while (!ls.isEmpty() && ls.get(ls.size() - 1)[0].isEmpty()) ls.remove(ls.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ls.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(ls.get(i)[0]).append('|').append(ls.get(i)[0].isEmpty() ? "" : ls.get(i)[1]);
        }
        days[day] = sb.toString();
    }

    private static String clean(String s) { return s.replace('|', '/').replace('\n', ' ').replace('\t', ' ').trim(); }

    List<Slot> slots(LocalDate date) {
        List<Slot> out = new ArrayList<>();
        List<String[]> ls = lessonsOn(date);
        boolean any = false;
        for (String[] l : ls) any |= !l[0].isEmpty();
        if (!any) return out;
        int day = dayIndex(date);
        List<int[]> bs = parseBells(bells[types[day]]);
        int shift = types[day] == CLASS_HOUR ? 1 : 0;
        if (shift == 1 && bs.get(0) != NO_TIME) out.add(slot(0, bs.get(0), "Классный час", ""));
        for (int i = 0; i < ls.size() && i + shift < bs.size(); i++)
            if (!ls.get(i)[0].isEmpty()) out.add(slot(i + 1, bs.get(i + shift), ls.get(i)[0], ls.get(i)[1]));
        return out;
    }

    private static Slot slot(int num, int[] t, String subject, String room) {
        Slot s = new Slot();
        s.num = num; s.start = t[0]; s.end = t[1]; s.subject = subject; s.room = room;
        return s;
    }

    static int dayIndex(LocalDate d) { return d.getDayOfWeek().getValue() - 1; }

    State at(LocalDateTime now) {
        LocalDate date = now.toLocalDate();
        int min = now.getHour() * 60 + now.getMinute();
        List<Slot> today = slots(date);
        State st = new State();
        for (int i = 0; i < today.size(); i++) {
            Slot s = today.get(i);
            if (min >= s.end) continue;
            if (min >= s.start) {
                st.kind = Kind.LESSON;
                st.current = s;
                st.label = (s.num == 0 ? "Сейчас" : s.num + " урок") + " · до " + hm(s.end);
                st.title = s.subject;
                st.detail = roomText(s.room);
                st.timerLabel = "до звонка";
                st.next = i + 1 < today.size() ? "Дальше: " + today.get(i + 1).withRoom() : "Последний урок";
                st.brief = st.next;
                if (i + 1 < today.size()) {
                    Slot n = today.get(i + 1);
                    st.brief = "→ " + n.subject + (n.room.isEmpty() ? "" : ", " + n.room);
                }
                st.target = date.atStartOfDay().plusMinutes(s.end);
                st.wake = st.target;
                st.notify = true;
            } else {
                st.kind = i == 0 ? Kind.BEFORE : Kind.BREAK;
                st.label = i == 0 ? "Скоро в школу" : "Перемена";
                st.title = s.subject;
                st.detail = roomText(s.room);
                st.timerLabel = "до урока";
                st.next = (s.num == 0 ? "" : s.num + " урок, ") + s.time();
                st.brief = st.next;
                st.target = date.atStartOfDay().plusMinutes(s.start);
                st.notify = i > 0 || min >= s.start - NOTIFY_BEFORE_MIN;
                st.wake = st.notify ? st.target : st.target.minusMinutes(NOTIFY_BEFORE_MIN);
            }
            return st;
        }
        st.kind = Kind.DONE;
        st.label = holiday(date) != null ? holiday(date) : today.isEmpty() ? "Сегодня уроков нет" : "Уроки закончились";
        st.title = "Расписание пустое";
        st.wake = date.plusDays(1).atStartOfDay();
        for (int d = 1; d <= 150; d++) {
            List<Slot> ss = slots(date.plusDays(d));
            if (ss.isEmpty()) continue;
            Slot first = ss.get(0);
            st.title = (d == 1 ? "Завтра" : d < 7 ? ON_DAY[dayIndex(date.plusDays(d))] : dateText(date.plusDays(d))) + " к " + hm(first.start);
            Slot lesson = first.num == 0 && ss.size() > 1 ? ss.get(1) : first;
            st.next = "Первый урок: " + lesson.withRoom();
            break;
        }
        return st;
    }
}
