package kz.ras.app;

import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

/** Своя тема: список цветов и код для обмена. Код содержит сами цвета, сервер не нужен. */
final class Theme {
    static final int BG = 0, CARD = 1, TEXT = 2, MUTED = 3, LINE = 4, ACCENT = 5, ON_ACCENT = 6, MARK = 7;
    static final int W_BG = 8, W_LABEL = 9, W_TITLE = 10, W_ROOM = 11, W_TIMER = 12, W_BREAK = 13, W_NEXT = 14, W_LINE = 15;
    static final int N_BG = 16, N_TITLE = 17, N_ROOM = 18, N_TIMER = 19, N_NEXT = 20;
    static final int COUNT = 21;

    static final String[] NAMES = {
        "Фон", "Карточки", "Текст", "Мелкий текст", "Нажатие", "Главный цвет", "Текст на главном цвете", "Пометка «замена»",
        "Фон", "Номер урока", "Предмет", "Кабинет", "Таймер на уроке", "Таймер на перемене", "Следующий урок", "Линия",
        "Фон", "Предмет", "Кабинет", "Таймер", "Следующий урок"
    };
    /** На каком фоне лежит цвет, -1 если это не текст. */
    static final int[] ON = {-1, -1, CARD, CARD, -1, -1, ACCENT, CARD, -1, W_BG, W_BG, W_BG, W_BG, W_BG, W_BG, -1, -1, N_BG, N_BG, N_BG, N_BG};

    static final String ABC = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";   // без знаков, которые портят мессенджеры
    private static final Pattern CODE = Pattern.compile("RAS-([A-Z2-7]+)");

    /** Байты: версия, число разных цветов n (0 = все подряд), цвета, номера по 4 бита, 2 байта проверки. */
    static String encode(int[] c) {
        int[] uniq = new int[COUNT], at = new int[COUNT];
        int n = 0;
        for (int i = 0; i < COUNT; i++) {
            int rgb = c[i] & 0xFFFFFF, k = 0;
            while (k < n && uniq[k] != rgb) k++;
            if (k == n) uniq[n++] = rgb;
            at[i] = k;
        }
        boolean raw = n > 16;
        byte[] b = new byte[2 + (raw ? COUNT * 3 : n * 3 + (COUNT + 1) / 2) + 2];
        b[0] = 1;
        b[1] = (byte) (raw ? 0 : n);
        int p = 2;
        for (int i = 0; i < (raw ? COUNT : n); i++) {
            int rgb = raw ? c[i] : uniq[i];
            b[p++] = (byte) (rgb >> 16); b[p++] = (byte) (rgb >> 8); b[p++] = (byte) rgb;
        }
        if (!raw) for (int i = 0; i < COUNT; i++) b[p + i / 2] |= (byte) (at[i] << (i % 2 == 0 ? 4 : 0));
        int crc = crc(b);
        b[b.length - 2] = (byte) (crc >> 8);
        b[b.length - 1] = (byte) crc;
        StringBuilder s = new StringBuilder("RAS-");
        int acc = 0, bits = 0;
        for (byte x : b) {
            acc = (acc << 8 | x & 255) & 0xFFFF;
            for (bits += 8; bits >= 5; bits -= 5) s.append(ABC.charAt(acc >> (bits - 5) & 31));
        }
        if (bits > 0) s.append(ABC.charAt(acc << (5 - bits) & 31));
        return s.toString();
    }

    /** Находит код внутри любого текста. null, если кода нет или в нём ошибка. */
    static int[] decode(String text) {
        Matcher m = CODE.matcher(text.toUpperCase(Locale.ROOT));
        if (!m.find()) return null;
        byte[] b = unbase32(m.group(1));
        if (b.length < 4 || b[0] != 1) return null;
        int n = b[1];
        if (n < 0 || n > 16 || b.length != 2 + (n == 0 ? COUNT * 3 : n * 3 + (COUNT + 1) / 2) + 2) return null;
        if (((b[b.length - 2] & 255) << 8 | b[b.length - 1] & 255) != crc(b)) return null;
        int[] out = new int[COUNT];
        for (int i = 0; i < COUNT; i++) {
            int k = n == 0 ? i : b[2 + n * 3 + i / 2] >> (i % 2 == 0 ? 4 : 0) & 15;
            if (n != 0 && k >= n) return null;
            int q = 2 + k * 3;
            out[i] = 0xFF000000 | (b[q] & 255) << 16 | (b[q + 1] & 255) << 8 | b[q + 2] & 255;
        }
        return out;
    }

    static byte[] unbase32(String s) {
        byte[] b = new byte[s.length() * 5 / 8];
        int acc = 0, bits = 0, p = 0;
        for (int i = 0; i < s.length(); i++) {
            acc = (acc << 5 | ABC.indexOf(s.charAt(i))) & 0xFFFF;
            bits += 5;
            if (bits >= 8) { bits -= 8; b[p++] = (byte) (acc >> bits); }
        }
        return b;
    }

    private static int crc(byte[] b) {
        CRC32 c = new CRC32();
        c.update(Arrays.copyOf(b, b.length - 2));
        return (int) c.getValue() & 0xFFFF;
    }

    static double light(int c) { return 0.2126 * lin(c >> 16 & 255) + 0.7152 * lin(c >> 8 & 255) + 0.0722 * lin(c & 255); }
    private static double lin(int v) { double x = v / 255.0; return x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4); }

    /** От 1 (сливается) до 21 (чёрное на белом). */
    static double contrast(int a, int b) {
        double x = light(a), y = light(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    /** Если текст совсем сливается с фоном, чёрный или белый: иначе из неудачной темы не выбраться. */
    static int readable(int text, int bg) {
        return contrast(text, bg) >= 1.6 ? text : light(bg) > 0.18 ? 0xFF000000 : 0xFFFFFFFF;
    }
}
