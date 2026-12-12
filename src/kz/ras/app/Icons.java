package kz.ras.app;

import java.util.Locale;

/** Иконка по названию предмета. Незнакомый предмет получает общую. */
final class Icons {
    private static final Object[][] SUBJECTS = {
        {R.drawable.ic_users, "классный час", "кл. час"},
        {R.drawable.ic_book_open, "литератур", "чтение", "әдебиет"},
        {R.drawable.ic_message_circle, "казах", "қазақ"},
        {R.drawable.ic_languages, "англ", "немец", "француз", "иностр", "ағылшын"},
        {R.drawable.ic_book_open_text, "русск", "орыс"},
        {R.drawable.ic_sigma, "алгебр", "матем"},
        {R.drawable.ic_ruler, "геометр", "черчен"},
        {R.drawable.ic_atom, "физик", "астроном"},
        {R.drawable.ic_flask_conical, "хими"},
        {R.drawable.ic_leaf, "биолог", "естеств"},
        {R.drawable.ic_globe, "географ"},
        {R.drawable.ic_scroll_text, "вс. ист", "вс.ист", "всемир"},
        {R.drawable.ic_landmark, "истор", "тарих"},
        {R.drawable.ic_scale, "прав", "обществ"},
        {R.drawable.ic_laptop, "информ", "програм"},
        {R.drawable.ic_volleyball, "физра", "физкульт", "физ-ра", "физическая", "спорт"},
        {R.drawable.ic_hammer, "труд", "технолог"},
        {R.drawable.ic_music, "музык"},
        {R.drawable.ic_paintbrush, "изо", "рисов", "искусств"},
        {R.drawable.ic_shield, "нвп", "обж", "нвтп"},
    };

    static int subject(String name) {
        String s = name.toLowerCase(Locale.ROOT);
        for (Object[] row : SUBJECTS)
            for (int i = 1; i < row.length; i++) if (s.startsWith((String) row[i])) return (Integer) row[0];
        return R.drawable.ic_graduation_cap;
    }

    static int now(Timetable.State st) { return st.kind == Timetable.Kind.DONE ? R.drawable.ic_calendar_days : subject(st.title); }
}
