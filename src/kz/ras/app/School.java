package kz.ras.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;

/** Общее расписание из интернета (update.json). Либо разбирается целиком, либо отвергается. */
final class School {
    int data;                                  // номер расписания, только растёт
    final Timetable table = new Timetable();
    int appCode;
    String price = "", contact = "";           // Premium: цена и к кому обращаться, можно не указывать
    String notice = "", noticeUntil = "";       // объявление и последний день показа
    String appName = "", appFile = "", appSha = "";

    static School parse(String text) {
        try {
            JSONObject o = new JSONObject(text);
            School s = new School();
            s.data = o.getInt("data");
            JSONArray days = o.getJSONArray("days"), bells = o.getJSONArray("bells"), types = o.getJSONArray("types");
            require(days.length() == Timetable.DAYS && types.length() == Timetable.DAYS && bells.length() == 2, "не те размеры списков");
            for (int i = 0; i < Timetable.DAYS; i++) {
                s.table.days[i] = lines(days.getJSONArray(i));
                for (String[] l : s.table.lessons(i)) require(l[0].equals(l[0].trim()) && l[1].indexOf('|') < 0, "урок " + l[0]);
                s.table.types[i] = types.getInt(i);
                require(s.table.types[i] == 0 || s.table.types[i] == 1, "types: только 0 или 1");
            }
            for (int i = 0; i < 2; i++) {
                s.table.bells[i] = lines(bells.getJSONArray(i));
                Timetable.parseBells(s.table.bells[i]);
            }
            JSONArray off = o.getJSONArray("daysOff");
            String[][] list = new String[off.length()][];
            for (int i = 0; i < list.length; i++) {
                JSONArray h = off.getJSONArray(i);
                list[i] = new String[]{h.getString(0), h.getString(1), h.getString(2)};
                LocalDate a = LocalDate.parse(list[i][0]), b = LocalDate.parse(list[i][1]);
                require(!b.isBefore(a), "даты " + list[i][2]);
            }
            s.table.daysOff = list;
            JSONObject ch = o.optJSONObject("changes");
            if (ch != null) for (java.util.Iterator<String> it = ch.keys(); it.hasNext(); ) {
                String k = it.next(), v = ch.getString(k);
                require(k.matches("\\d{4}-\\d\\d-\\d\\d\\|([0-9]|1[0-4])"), "замена " + k);
                LocalDate.parse(k.substring(0, 10));
                require(v.indexOf('|') >= 0 && v.indexOf('|') == v.lastIndexOf('|') && v.indexOf('\n') < 0 && v.indexOf('\t') < 0, "замена " + k);
                s.table.schoolChanges.put(k, v);
            }
            JSONObject note = o.optJSONObject("notice");
            if (note != null) {
                s.notice = note.getString("text");
                s.noticeUntil = LocalDate.parse(note.getString("until")).toString();
                require(s.notice.length() <= 300, "слишком длинное объявление");
            }
            JSONObject pro = o.optJSONObject("premium");
            if (pro != null) {
                s.price = pro.optString("price", "");
                s.contact = pro.optString("contact", "");
                require(s.price.length() <= 100 && s.contact.length() <= 200, "слишком длинный текст premium");
            }
            JSONObject app = o.optJSONObject("app");
            if (app != null) {
                s.appCode = app.getInt("code");
                s.appName = app.getString("name");
                s.appFile = app.getString("file");
                s.appSha = app.getString("sha256");
                require(s.appFile.matches("[A-Za-z0-9._-]+\\.apk") && s.appSha.matches("[0-9a-f]{64}"), "app");
            }
            return s;
        } catch (JSONException | java.time.DateTimeException e) {
            throw new IllegalArgumentException("Ошибка в расписании: " + e.getMessage(), e);
        }
    }

    static final class Grade { String id, name; int shift; }

    /** classes.json: какие классы можно выбрать. С ошибкой или пустой: выбирать не из чего. */
    static java.util.List<Grade> grades(String json) {
        java.util.List<Grade> out = new java.util.ArrayList<>();
        if (json.isEmpty()) return out;
        try {
            JSONArray a = new JSONObject(json).getJSONArray("classes");
            for (int i = 0; i < a.length(); i++) {
                Grade g = new Grade();
                g.id = a.getJSONObject(i).getString("id");
                g.name = a.getJSONObject(i).getString("name");
                g.shift = a.getJSONObject(i).getInt("shift");
                require(g.id.matches("\\d{1,2}[a-z]") && g.name.matches("\\d{1,2}[А-Я]"), "класс " + g.name);
                out.add(g);
            }
            return out;
        } catch (JSONException | IllegalArgumentException e) {
            return new java.util.ArrayList<>();
        }
    }

    /** Текст объявления, если его ещё пора показывать, иначе пусто. */
    /** Имя в Telegram. Если в админке в поле «Куда писать» есть @имя, берём его. */
    String telegram() {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("@([A-Za-z][A-Za-z0-9_]{4,31})").matcher(contact);
        return m.find() ? m.group(1) : "respisaniee";
    }

    String noticeOn(LocalDate day) { return noticeUntil.compareTo(day.toString()) >= 0 ? notice : ""; }

    private static void require(boolean ok, String what) {
        if (!ok) throw new IllegalArgumentException("Ошибка в расписании: " + what);
    }

    private static String lines(JSONArray a) throws JSONException {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.length(); i++) {
            String s = a.getString(i);
            require(s.indexOf('\n') < 0 && s.indexOf('\t') < 0, "лишний перенос строки");
            sb.append(i > 0 ? "\n" : "").append(s);
        }
        return sb.toString();
    }
}
