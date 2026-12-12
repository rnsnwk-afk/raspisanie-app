package kz.ras.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class Store {
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("timetable", Context.MODE_PRIVATE); }

    static Timetable load(Context c) {
        SharedPreferences p = prefs(c);
        Timetable t = new Timetable(), base = school(c).table;
        for (int i = 0; i < Timetable.DAYS; i++) { t.days[i] = base.days[i]; t.types[i] = base.types[i]; }
        for (int i = 0; i < 2; i++) t.bells[i] = base.bells[i];
        t.daysOff = base.daysOff;
        t.schoolChanges = base.schoolChanges;
        for (int i = 0; i < Timetable.DAYS; i++) {
            t.days[i] = p.getString("day" + i, t.days[i]);
            t.types[i] = p.getInt("type" + i, t.types[i]);
        }
        for (int i = 0; i < 2; i++) t.bells[i] = p.getString("bells" + i, t.bells[i]);
        read(p.getString("groups", ""), t.groups);
        read(p.getString("changes", ""), t.changes);
        for (String l : p.getString("holidays", "").split("\n"))
            if (!l.isEmpty()) t.holidays.add(new LocalDate[]{LocalDate.parse(l.substring(0, 10)), LocalDate.parse(l.substring(11))});
        for (String d : p.getString("schoolOpen", "").split(" ")) if (!d.isEmpty()) t.schoolOpen.add(d);
        t.applyUpdates(p.getInt("data", 0));
        t.forgetBefore(LocalDate.now());
        return t;
    }

    static void save(Context c, Timetable t) {
        SharedPreferences.Editor e = prefs(c).edit();
        for (int i = 0; i < Timetable.DAYS; i++) e.putString("day" + i, t.days[i]).putInt("type" + i, t.types[i]);
        for (int i = 0; i < 2; i++) e.putString("bells" + i, t.bells[i]);
        StringBuilder h = new StringBuilder();
        for (LocalDate[] r : t.holidays) h.append(r[0]).append(' ').append(r[1]).append('\n');
        e.putString("groups", write(t.groups)).putString("changes", write(t.changes)).putString("holidays", h.toString());
        e.putInt("data", Timetable.DATA_VERSION).putString("schoolOpen", String.join(" ", t.schoolOpen));
        e.apply();
    }

    // строки вида «ключ<TAB>значение»
    private static void read(String s, Map<String, String> m) {
        for (String l : s.split("\n")) {
            int i = l.indexOf('\t');
            if (i > 0) m.put(l.substring(0, i), l.substring(i + 1));
        }
    }

    private static String write(Map<String, String> m) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> x : m.entrySet()) sb.append(x.getKey()).append('\t').append(x.getValue()).append('\n');
        return sb.toString();
    }

    /** Последнее общее расписание из интернета, а до первой загрузки вшитое. */
    /** Класс: «9d». Те, кто поставил приложение до выбора класса, все из 9Д. */
    static final String FIRST_CLASS = "9d";
    static String classId(Context c) { return prefs(c).getString("class", FIRST_CLASS); }

    /** Список открытых классов с сервера, пусто, если выбирать не из чего. */
    static List<School.Grade> grades(Context c) { return School.grades(prefs(c).getString("classes", "")); }
    static void saveGrades(Context c, String json) { prefs(c).edit().putString("classes", json).apply(); }

    /** Случайный ключ этой установки. По нему сервер узнаёт свой номер, с телефоном и именем он не связан. */
    static synchronized String userKey(Context c) {
        String k = prefs(c).getString("userKey", "");
        if (!k.isEmpty()) return k;
        byte[] b = new byte[16];
        new java.security.SecureRandom().nextBytes(b);
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        prefs(c).edit().putString("userKey", s.toString()).commit();
        return s.toString();
    }

    /** Номер, который выдал сервер, 0 пока не выдан. */
    static int userId(Context c) { return prefs(c).getInt("userId", 0); }
    static void setUserId(Context c, int id, String mark) { prefs(c).edit().putInt("userId", id).putString("userMark", mark).apply(); }
    static String userMark(Context c) { return prefs(c).getString("userMark", ""); }

    /** Начальные экраны уже пройдены или приложение стояло раньше. */
    static boolean welcomed(Context c) { return prefs(c).getBoolean("welcomed", false) || prefs(c).contains("day0") || prefs(c).contains("school") || prefs(c).contains("groups"); }
    static void setWelcomed(Context c) { prefs(c).edit().putBoolean("welcomed", true).apply(); }

    /** Новый класс: расписание и всё, что к нему относилось, начинается с чистого листа. Темы, Premium и свои каникулы остаются. */
    static void switchClass(Context c, String id, String json) {
        SharedPreferences.Editor e = prefs(c).edit();
        for (int i = 0; i < Timetable.DAYS; i++) e.remove("day" + i).remove("type" + i);
        for (int i = 0; i < 2; i++) e.remove("bells" + i);
        e.remove("groups").remove("changes").remove("seenNotice").putInt("data", Timetable.DATA_VERSION);
        e.putString("class", id).putString("school", json).commit();
    }

    static School school(Context c) {
        String s = prefs(c).getString("school", "");
        if (!s.isEmpty()) try { return School.parse(s); } catch (IllegalArgumentException e) { /* вернём вшитое */ }
        return new School();
    }

    static String schoolText(Context c) { return prefs(c).getString("school", ""); }
    static void saveSchool(Context c, String json) { prefs(c).edit().putString("school", json).apply(); }
    static long synced(Context c) { return prefs(c).getLong("synced", 0); }
    static void setSynced(Context c) { prefs(c).edit().putLong("synced", System.currentTimeMillis()).apply(); }
    static int told(Context c) { return prefs(c).getInt("told", 0); }
    static void setTold(Context c, int code) { prefs(c).edit().putInt("told", code).apply(); }

    static int mode(Context c) { return prefs(c).getInt("mode", 0); }
    static int color(Context c) { return prefs(c).getInt("color", 0); }
    static void setLook(Context c, int mode, int color) { prefs(c).edit().putInt("mode", mode).putInt("color", color).putString("custom", "").apply(); }
    static String custom(Context c) { return prefs(c).getString("custom", ""); }
    static void setCustom(Context c, String code) { prefs(c).edit().putString("custom", code).apply(); }

    /** Свои темы: [название, код]. */
    static List<String[]> themes(Context c) {
        List<String[]> out = new ArrayList<>();
        for (String l : prefs(c).getString("themes", "").split("\n")) {
            int i = l.indexOf('\t');
            if (i > 0 && Theme.decode(l.substring(i + 1)) != null) out.add(new String[]{l.substring(0, i), l.substring(i + 1)});
        }
        return out;
    }

    static void saveThemes(Context c, List<String[]> themes) {
        StringBuilder sb = new StringBuilder();
        for (String[] t : themes) sb.append(t[0]).append('\t').append(t[1]).append('\n');
        prefs(c).edit().putString("themes", sb.toString()).apply();
    }

    static String seenNotice(Context c) { return prefs(c).getString("seenNotice", ""); }
    static void setSeenNotice(Context c, String s) { prefs(c).edit().putString("seenNotice", s).apply(); }

    static boolean notifyOn(Context c) { return prefs(c).getBoolean("notify", true); }
    static void setNotify(Context c, boolean on) { prefs(c).edit().putBoolean("notify", on).apply(); }
}
