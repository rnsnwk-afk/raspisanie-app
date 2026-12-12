package kz.ras.app;
import java.time.*;
public class TimetableTest {
    static int n;
    static void eq(Object a, Object b) { n++; if (!a.equals(b)) throw new AssertionError("ожидал <" + b + ">, вышло <" + a + ">"); }
    static String s(Timetable t, String when) {
        Timetable.State x = t.at(LocalDateTime.parse(when));
        return x.kind + "|" + x.title + "|" + x.detail + "|" + x.next + "|" + (x.target == null ? "-" : x.target.toLocalTime()) + "|" + x.notify;
    }
    public static void main(String[] a) throws Exception {
        Timetable t = new Timetable();
        // 2026-12-07 понедельник
        eq(s(t, "2026-12-07T07:00"), "BEFORE|Классный час||8:00–8:25|08:00|false");
        eq(t.at(LocalDateTime.parse("2026-12-07T07:00")).wake.toLocalTime(), LocalTime.of(7, 30));
        eq(s(t, "2026-12-07T07:30"), "BEFORE|Классный час||8:00–8:25|08:00|true");
        eq(s(t, "2026-12-07T08:10"), "LESSON|Классный час||Дальше: Русский, каб. 312|08:25|true");
        eq(s(t, "2026-12-07T08:25"), "BREAK|Русский|каб. 312|1 урок, 8:30–9:05|08:30|true");
        eq(s(t, "2026-12-07T11:29:59"), "LESSON|Казахский|каб. 309/103|Дальше: Алгебра, каб. 220|11:30|true");
        eq(s(t, "2026-12-07T13:29"), "LESSON|Биология|каб. 319|Последний урок|13:30|true");
        eq(s(t, "2026-12-07T13:30"), "DONE|Завтра к 8:00||Первый урок: Английский, каб. 105/318|-|false");
        eq(s(t, "2026-12-08T10:00"), "LESSON|Геометрия|каб. 220|Дальше: Физика, каб. 219|10:20|true");
        eq(s(t, "2026-12-11T12:20"), "LESSON|Казахский|каб. 314/313|Последний урок|12:55|true");
        eq(s(t, "2026-12-11T13:00"), "DONE|В понедельник к 8:00||Первый урок: Русский, каб. 312|-|false");
        eq(s(t, "2026-12-13T13:00"), "DONE|Завтра к 8:00||Первый урок: Русский, каб. 312|-|false");
        eq(t.at(LocalDateTime.parse("2026-12-09T12:20")).brief, "→ Информатика, 217/218");
        eq(t.at(LocalDateTime.parse("2026-12-07T11:50")).brief, "→ Физра");
        eq(t.at(LocalDateTime.parse("2026-12-10T08:42")).brief, "2 урок, 8:45–9:25");
        // каждую минуту недели: пробуждение всегда в будущем
        for (LocalDateTime d = LocalDateTime.parse("2026-12-07T00:00"); d.getDayOfMonth() < 14; d = d.plusMinutes(1)) {
            Timetable.State x = t.at(d);
            if (!x.wake.isAfter(d) || x.notify && x.target == null) throw new AssertionError(d);
        }
        // группы
        Timetable g = new Timetable();
        eq(g.splitLessons().size(), 6);
        eq(g.groupsChosen(), false);
        g.groups.put("Казахский|309/103", "103");
        eq(s(g, "2026-12-07T11:00"), "LESSON|Казахский|каб. 103|Дальше: Алгебра, каб. 220|11:30|true");
        eq(s(g, "2026-12-08T11:30"), "LESSON|Казахский|каб. 309/216|Дальше: История, каб. 315|12:05|true");
        for (String k : g.splitLessons().keySet()) g.groups.put(k, "1");
        eq(g.groupsChosen(), true);
        // замены: только на свою дату
        LocalDate thu = LocalDate.parse("2026-12-10");
        g = new Timetable();
        g.change(thu, 1, "Химия", "317");
        eq(s(g, "2026-12-10T09:00"), "LESSON|Химия|каб. 317|Дальше: Геометрия, каб. 220|9:25|true".replace("9:25", "09:25"));
        eq(s(g, "2026-12-17T09:00"), "LESSON|История|каб. 212|Дальше: Геометрия, каб. 220|09:25|true");
        g.change(thu, 1, "История", "212");
        eq(g.changes.size(), 0);
        g.change(thu, 6, "", "");
        eq(s(g, "2026-12-10T12:30"), "LESSON|Английский|каб. 129/218|Последний урок|12:55|true");
        g.change(thu, 0, "", "");
        eq(s(g, "2026-12-09T15:00"), "DONE|Завтра к 8:45||Первый урок: История, каб. 212|-|false");
        g.forgetBefore(thu);
        eq(g.changes.size(), 2);
        g.forgetBefore(thu.plusDays(1));
        eq(g.changes.size(), 0);
        LocalDate mon = LocalDate.parse("2026-12-07");
        for (int i = 0; i < 7; i++) g.change(mon, i, "", "");
        eq(g.slots(mon).size(), 0);
        // каникулы
        g.holidays.add(new LocalDate[]{LocalDate.parse("2026-12-28"), LocalDate.parse("2027-01-10")});
        eq(s(g, "2026-12-28T09:00"), "DONE|11 января к 8:00||Первый урок: Русский, каб. 312|-|false");
        eq(g.at(LocalDateTime.parse("2027-01-10T09:00")).label, "Зимние каникулы");
        eq(s(g, "2027-01-10T09:00"), "DONE|Завтра к 8:00||Первый урок: Русский, каб. 312|-|false");
        eq(g.at(LocalDateTime.parse("2027-01-11T08:40")).kind, Timetable.Kind.LESSON);
        g.forgetBefore(LocalDate.parse("2027-01-11"));
        eq(g.holidays.size(), 0);
        // вшитые каникулы и праздники
        g = new Timetable();
        for (String[] h : Timetable.DAYS_OFF) {
            LocalDate a1 = LocalDate.parse(h[0]), b1 = LocalDate.parse(h[1]);
            eq(b1.isBefore(a1), false);
            eq(Timetable.dayIndex(a1) < 5, true);
            eq(g.slots(a1).size() + g.slots(b1).size(), 0);
        }
        eq(s(g, "2026-12-15T14:00"), "DONE|В четверг к 8:00||Первый урок: Казахский, каб. 309/103|-|false");
        eq(g.at(LocalDateTime.parse("2026-12-16T09:00")).label, "День независимости");
        eq(s(g, "2027-05-25T15:00"), "DONE|1 сентября к 8:00||Первый урок: Биология, каб. 319|-|false");
        eq(g.holiday(LocalDate.parse("2027-05-17")) == null, true);
        g.schoolOpen.add("2026-12-16");
        eq(g.at(LocalDateTime.parse("2026-12-16T09:00")).kind, Timetable.Kind.LESSON);
        g.holidays.add(new LocalDate[]{LocalDate.parse("2027-02-01"), LocalDate.parse("2027-02-02")});
        eq(g.at(LocalDateTime.parse("2027-02-01T09:00")).label, "Каникулы");
        // правка школы поверх сохранённого старого расписания
        for (String[] c : new String[][]{{"217", "129"}, {"218", "218"}, {"217/218", "129/218"}, {null, "129/218"}}) {
            Timetable o = new Timetable();
            o.days[3] = o.days[3].replace("129/218", "217/218").replace("Физика|219", "Физика|999");
            if (c[0] != null) o.groups.put("Английский|217/218", c[0]);
            o.groups.put("Информатика|217/218", "217");
            o.applyUpdates(0);
            eq(o.usual(3, 5)[1], c[1]);
            eq(o.usual(3, 6)[1], "999");
            eq(o.usual(2, 6)[1], "217");
        }
        Timetable own = new Timetable();
        own.days[3] = own.days[3].replace("129/218", "217/218");
        own.applyUpdates(1);
        eq(own.usual(3, 5)[1], "217/218");
        // обновление из интернета: чужие правки приходят, свои остаются
        Timetable base = new Timetable(), fresh = new Timetable(), me = new Timetable();
        fresh.setLesson(3, 5, "Английский", "130/220");
        fresh.setLesson(4, 6, "Труд", "103");
        fresh.setLesson(0, 6, "", "");
        fresh.setLesson(1, 1, "Химия", "999");
        fresh.types[2] = 1;
        fresh.bells[0] = fresh.bells[0].replace("13:00-13:40", "13:00-13:45");
        fresh.daysOff = new String[][]{{"2026-12-09", "2026-12-09", "Карантин"}};
        me.setLesson(1, 1, "Химия", "111");
        me.groups.put("Английский|129/218", "218");
        me.change(LocalDate.parse("2026-12-10"), 0, "Труд", "1");
        me.merge(base, fresh);
        eq(me.usual(3, 5)[1], "220");
        eq(me.usual(4, 6)[0], "Труд");
        eq(me.lessons(0).size(), 6);
        eq(me.usual(1, 1)[1], "111");
        eq(me.types[2], 1);
        eq(me.bells[0].endsWith("13:45"), true);
        eq(me.holiday(LocalDate.parse("2026-12-09")), "Карантин");
        eq(me.lessonsOn(LocalDate.parse("2026-12-10")).get(0)[0], "Труд");
        String before = String.join("#", me.days) + me.groups;
        me.merge(fresh, fresh);
        eq(String.join("#", me.days) + me.groups, before);
        // разбор файла
        if (a.length > 0) {
            String json = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(a[0])), "UTF-8");
            School.parse(json);
            for (String[] bad : new String[][]{{"8:00-8:40", "8:00-7:40"}, {"2026-12-16", "2026-13-16"}, {"\"types\"", "\"typo\""}, {"[1,", "[7,"}}) {
                if (!json.contains(bad[0])) continue;
                try { School.parse(json.replace(bad[0], bad[1])); } catch (IllegalArgumentException e) { n++; continue; }
                throw new AssertionError("принял " + bad[1]);
            }
        }
        // замены для всех и объявление
        Timetable sc = new Timetable();
        LocalDate dec10 = LocalDate.parse("2026-12-10"), sat = LocalDate.parse("2026-12-12");
        sc.schoolChanges.put("2026-12-10|1", "Казахский|309/103");
        sc.schoolChanges.put("2026-12-10|6", "|");
        sc.schoolChanges.put("2026-12-12|0", "Химия|317");
        sc.groups.put("Казахский|309/103", "103");
        eq(String.join(",", sc.lessonsOn(dec10).get(1)), "Казахский,103");
        eq(s(sc, "2026-12-10T12:30"), "LESSON|Английский|каб. 129/218|Последний урок|12:55|true");
        eq(s(sc, "2026-12-12T08:10"), "LESSON|Химия|каб. 317|Последний урок|08:40|true");
        eq(sc.lessonsOn(dec10.plusDays(7)).get(1)[0], "История");
        eq(sc.isChanged(dec10, 1) && !sc.isMyChange(dec10, 1), true);
        sc.change(dec10, 1, "Физра", "");
        eq(sc.lessonsOn(dec10).get(1)[0], "Физра");
        sc.change(dec10, 1, "Казахский", "103");
        eq(sc.isMyChange(dec10, 1), false);
        sc.change(dec10, 1, "История", "212");
        eq(sc.lessonsOn(dec10).get(1)[0], "История");
        if (a.length > 0) {
            String base0 = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(a[0])), "UTF-8");
            org.json.JSONObject jo = new org.json.JSONObject(base0);
            jo.put("changes", new org.json.JSONObject().put("2026-12-10|1", "Химия|317"));
            jo.put("notice", new org.json.JSONObject().put("text", "Завтра к 8:45").put("until", "2026-12-11"));
            School sp = School.parse(jo.toString());
            eq(sp.table.schoolChanges.size(), 1);
            eq(sp.noticeOn(LocalDate.parse("2026-12-11")), "Завтра к 8:45");
            eq(sp.noticeOn(LocalDate.parse("2026-12-12")), "");
            for (String bad : new String[]{"2026-12-10|15", "2026-13-10|1", "x"}) {
                jo.put("changes", new org.json.JSONObject().put(bad, "Химия|317"));
                try { School.parse(jo.toString()); } catch (IllegalArgumentException e) { n++; continue; }
                throw new AssertionError("принял замену " + bad);
            }
        }
        // счётчик каникул
        Timetable hw = new Timetable();
        eq(hw.untilBreak(LocalDate.parse("2026-12-03")), "Зимние каникулы через 15 учебных дней");
        eq(hw.untilBreak(LocalDate.parse("2026-12-24")), "Зимние каникулы через 1 учебный день");
        eq(hw.untilBreak(LocalDate.parse("2026-12-22")), "Зимние каникулы через 3 учебных дня");
        eq(hw.untilBreak(LocalDate.parse("2026-12-26")), "Зимние каникулы: учебных дней больше нет");
        eq(hw.untilBreak(LocalDate.parse("2026-12-30")), "");
        // план на завтра
        LocalDate thu10 = LocalDate.parse("2026-12-10");
        Timetable pl = new Timetable();
        eq(pl.dayPlan(thu10)[0], "Завтра к 8:00, 7 уроков");
        eq(pl.dayPlan(thu10)[1], "Казахский, История, Геометрия, География, Химия, Английский, Физика");
        eq(pl.dayPlan(LocalDate.parse("2026-12-07"))[2].startsWith("Классный час\n1. Русский, каб. 312\n"), true);
        eq(pl.dayPlan(LocalDate.parse("2026-12-16")) == null && pl.dayPlan(LocalDate.parse("2026-12-13")) == null, true);
        pl.schoolChanges.put("2026-12-10|0", "|");
        pl.change(thu10, 1, "Химия", "317");
        eq(pl.dayPlan(thu10)[0], "Завтра к 8:45, 6 уроков");
        eq(pl.dayPlan(thu10)[1], "Замены: 2 урок Химия, каб. 317, 1 урока не будет (Казахский)");
        eq(pl.dayPlan(thu10)[2].startsWith("2. Химия, каб. 317 (замена)\n3. Геометрия"), true);
        // вторая смена: понедельник без классного часа
        Timetable two = new Timetable();
        two.bells[1] = "-\n14:15-14:50\n14:55-15:30\n15:45-16:20\n16:35-17:10\n17:25-18:00\n18:05-18:40";
        eq(s(two, "2026-12-07T14:20"), "LESSON|Русский|каб. 312|Дальше: Литература, каб. 312|14:50|true");
        eq(s(two, "2026-12-07T10:00"), "BEFORE|Русский|каб. 312|1 урок, 14:15–14:50|14:15|false");
        eq(two.dayPlan(LocalDate.parse("2026-12-07"))[0], "Завтра к 14:15, 6 уроков");
        for (String bad : new String[]{"-", "8:00-8:40\n-"}) {
            try { Timetable.parseBells(bad); } catch (IllegalArgumentException e) { n++; continue; }
            throw new AssertionError("принял " + bad);
        }
        eq(School.grades("{\"classes\":[{\"id\":\"9d\",\"name\":\"9Д\",\"shift\":1},{\"id\":\"10a\",\"name\":\"10А\",\"shift\":1}]}").size(), 2);
        eq(School.grades("").size() + School.grades("{").size() + School.grades("{\"classes\":[{\"id\":\"../x\",\"name\":\"9Д\",\"shift\":1}]}").size(), 0);
        // коды тем
        java.util.Random rnd = new java.util.Random(1);
        for (int k = 0; k < 3000; k++) {
            int kinds = 1 + rnd.nextInt(21);
            int[] pal = new int[kinds], th = new int[Theme.COUNT];
            for (int i = 0; i < kinds; i++) pal[i] = 0xFF000000 | rnd.nextInt(0x1000000);
            for (int i = 0; i < th.length; i++) th[i] = pal[k % 3 == 0 ? i % kinds : rnd.nextInt(kinds)];
            String code = Theme.encode(th);
            if (!java.util.Arrays.equals(Theme.decode(code), th)) throw new AssertionError(code);
            if (!java.util.Arrays.equals(Theme.decode("Лови тему: " + code.toLowerCase() + " класс"), th)) throw new AssertionError(code);
            if (Theme.decode(code.substring(0, code.length() - 3)) != null) throw new AssertionError("обрезанный " + code);
            int p = 4 + rnd.nextInt(code.length() - 6);
            String bad = code.substring(0, p) + (code.charAt(p) == 'A' ? 'B' : 'A') + code.substring(p + 1);
            if (Theme.decode(bad) != null) throw new AssertionError("опечатка " + bad);
            n++;
        }
        for (String t0 : new String[]{"", "RAS-", "RAS-A", "привет", "RAS-AAAAAAAAAAAAAAAA"}) eq(Theme.decode(t0) == null, true);
        eq(Theme.NAMES.length == Theme.COUNT && Theme.ON.length == Theme.COUNT, true);
        eq(Theme.readable(0xFF000000, 0xFF050505), 0xFFFFFFFF);
        eq(Theme.readable(0xFFFFFFFF, 0xFFFFFFFF), 0xFF000000);
        eq(Theme.readable(0xFF1B6B4C, 0xFFFFFFFF), 0xFF1B6B4C);
        // коды Premium
        if (a.length > 1) {
            eq(Premium.valid("TESTA-TESTB", a[1]), true);
            eq(Premium.valid("TESTA-TESTB", "Держи код: " + a[1].toLowerCase() + " спасибо"), true);
            eq(Premium.valid("TESTA-TESTC", a[1]), false);
            eq(Premium.valid("TESTA-TESTB", a[1].substring(0, a[1].length() - 4)), false);
            eq(Premium.valid("TESTA-TESTB", a[1].replace(a[1].charAt(40), a[1].charAt(40) == 'A' ? 'B' : 'A')), false);
            for (String t0 : new String[]{"", "PRO-", "PRO-AAAA", "RAS-AAAA"}) eq(Premium.valid("TESTA-TESTB", t0), false);
        }
        // правка: окно, удаление, пустое расписание
        t.setLesson(1, 2, "", "");
        eq(s(t, "2026-12-08T09:30"), "BREAK|Физика|каб. 219|4 урок, 10:35–11:15|10:35|true");
        t.setLesson(1, 6, "", "");
        eq(t.lessons(1).size(), 6);
        t.setLesson(5, 0, "Химия", "спортзал");
        eq(s(t, "2026-12-12T08:10"), "LESSON|Химия|спортзал|Последний урок|08:40|true");
        t.setLesson(5, 0, "", "");
        eq(t.lessons(5).size(), 0);
        for (int i = 0; i < 6; i++) t.days[i] = "";
        eq(s(t, "2026-12-08T09:30"), "DONE|Расписание пустое|||-|false");
        for (String bad : new String[]{"", "abc", "9:00-8:00", "8:00-25:00", "8:00-8:40\n8:30-9:00"}) {
            try { Timetable.parseBells(bad); } catch (IllegalArgumentException e) { n++; continue; }
            throw new AssertionError("принял: " + bad);
        }
        eq(Timetable.parseBells("8.00 – 8.40").get(0)[1], 520);
        System.out.println("Тесты: " + n + " OK");
    }
}
