package kz.ras.app;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.widget.RemoteViews;

/** Выбранное оформление: готовое (вид и цвет) или своя тема. */
final class Look {
    static final int AUTO = 0, LIGHT = 1, DARK = 2, BLACK = 3;
    static final String[] MODES = {"Как в телефоне", "Светлая", "Тёмная", "Чёрная"};
    static final String[] COLORS = {"Зелёный", "Синий", "Бирюзовый", "Розовый", "Графит"};
    static final int[] ACCENT = {R.color.accent, R.color.accent_blue, R.color.accent_teal, R.color.accent_pink, R.color.accent_gray};
    private static final int[] ON_ACCENT = {R.color.on_accent, R.color.on_accent_blue, R.color.on_accent_teal, R.color.on_accent_pink, R.color.on_accent_gray};
    static final int[] STYLE = {0, R.style.Accent_blue, R.style.Accent_teal, R.style.Accent_pink, R.style.Accent_gray};
    /** Уведомление не зависит от темы шторки: своя плашка и белый текст. */
    static final int[] NOTE = {0xFF1B6B4C, 0xFF1F5FBF, 0xFF0B6E7C, 0xFFB02A6B, 0xFF3D4A52};
    /** Цвета готовых тем по порядку Theme, от BG до W_LINE. */
    private static final int[] RES = {
        R.color.bg, R.color.card, R.color.text, R.color.muted, R.color.line, R.color.accent, R.color.on_accent, R.color.pause,
        R.color.card, R.color.accent, R.color.text, R.color.text, R.color.accent, R.color.pause, R.color.muted, R.color.line
    };

    final int mode, color;
    final int[] custom;                         // своя тема, null если готовая

    Look(Context c) {
        mode = clamp(Store.mode(c), MODES.length);
        color = clamp(Store.color(c), COLORS.length);
        custom = Theme.decode(Store.custom(c));
    }

    private static int clamp(int v, int n) { return v >= 0 && v < n ? v : 0; }

    /** Настройка «светло/темно» поверх системной, null если как в телефоне. */
    Configuration override(Context c) {
        if (custom == null && mode == AUTO) return null;
        boolean light = custom != null ? Theme.light(custom[Theme.BG]) > 0.18 : mode == LIGHT;
        Configuration o = new Configuration();
        o.fontScale = 0;                        // не задано: размер шрифта остаётся системным
        o.uiMode = (c.getResources().getConfiguration().uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (light ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES);
        return o;
    }

    private int res(int slot) {
        int id = RES[slot];
        return id == R.color.accent ? ACCENT[color] : id == R.color.on_accent ? ON_ACCENT[color] : id;
    }

    /** Все цвета оформления. Для готовых тем контекст должен быть уже с override. */
    int[] colors(Context c) {
        if (custom != null) return custom.clone();
        int[] out = new int[Theme.COUNT];
        for (int i = 0; i < RES.length; i++) out[i] = c.getColor(res(i));
        if (mode == BLACK) {
            out[Theme.BG] = out[Theme.W_BG] = 0xFF000000;
            out[Theme.CARD] = 0xFF141614;
            out[Theme.LINE] = out[Theme.W_LINE] = 0xFF2A2E2B;
        }
        out[Theme.N_BG] = mode == BLACK ? 0xFF000000 : NOTE[color];
        out[Theme.N_TITLE] = out[Theme.N_ROOM] = 0xFFFFFFFF;
        out[Theme.N_TIMER] = mode == BLACK ? out[Theme.ACCENT] : 0xFFFFFFFF;
        out[Theme.N_NEXT] = 0xFFEAEAEA;
        return out;
    }

    /** То же для виджета и уведомления, где override ещё не применён. */
    int[] outside(Context c) {
        Configuration o = override(c);
        return colors(o == null ? c : c.createConfigurationContext(o));
    }

    /** Виджет рисует лаунчер, поэтому «как в телефоне» отдаём ссылкой на цвет: тогда он сам меняется днём и ночью. */
    void widget(int[] all, RemoteViews v, int id, String method, int slot) {
        if (custom == null && mode == AUTO && Build.VERSION.SDK_INT >= 31) v.setColor(id, method, res(slot));
        else v.setInt(id, method, all[slot]);
    }

    static void note(int[] all, RemoteViews v) {
        v.setInt(R.id.back, "setColorFilter", all[Theme.N_BG]);
        v.setTextColor(R.id.title, all[Theme.N_TITLE]);
        v.setTextColor(R.id.detail, all[Theme.N_ROOM]);
        v.setTextColor(R.id.next, all[Theme.N_NEXT]);
        v.setInt(R.id.title_image, "setColorFilter", all[Theme.N_TITLE]);
        v.setInt(R.id.detail_image, "setColorFilter", all[Theme.N_ROOM]);
        v.setInt(R.id.next_image, "setColorFilter", all[Theme.N_NEXT]);
        v.setTextColor(R.id.timer, all[Theme.N_TIMER]);
    }
}
