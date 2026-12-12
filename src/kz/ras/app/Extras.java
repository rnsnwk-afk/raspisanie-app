package kz.ras.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.Settings;
import android.text.TextPaint;
import android.text.TextUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;

/** Возможности Premium: фото на фоне и шрифты. Без активации всё выключено. */
final class Extras {
    static final String[] FONTS = {"Обычный", "С засечками", "Печатная машинка", "Рукописный", "Круглый", "Кисть", "Плакатный", "Пиксельный", "Свой файл"};
    static final int OWN = FONTS.length - 1;
    private static final String[] FAMILY = {null, "serif", "monospace"};
    private static final int[] RES = {0, 0, 0, R.font.caveat, R.font.comfortaa, R.font.pacifico, R.font.russoone, R.font.pressstart, 0};
    private static final float[] SCALE = {1, 1, 0.95f, 1.15f, 1, 0.95f, 1, 0.68f, 1};

    final boolean active, hasPhoto, appPhoto, widgetPhoto, notePhoto;
    final int dim, focus, font;                 // focus: какая часть фото видна, 0 верх или лево, 100 низ или право

    Extras(Context c) {
        SharedPreferences p = Store.prefs(c);
        active = isActive(c);
        hasPhoto = active && photo(c).exists();
        appPhoto = hasPhoto && p.getBoolean("photoApp", false);
        notePhoto = hasPhoto && p.getBoolean("photoNote", true);
        widgetPhoto = hasPhoto && p.getBoolean("photoWidget", true);
        dim = Math.max(0, Math.min(90, p.getInt("dim", 50)));
        focus = Math.max(0, Math.min(100, p.getInt("focus", 50)));
        int f = active ? p.getInt("font", 0) : 0;
        font = f < 0 || f >= FONTS.length || f == OWN && !fontFile(c).exists() ? 0 : f;
    }

    static void set(Context c, String key, boolean v) { Store.prefs(c).edit().putBoolean(key, v).apply(); }
    static void set(Context c, String key, int v) { Store.prefs(c).edit().putInt(key, v).apply(); }

    // ---------- активация ----------

    private static String checkedCode;
    private static boolean checkedResult;

    static synchronized boolean isActive(Context c) {
        String code = Store.prefs(c).getString("premium", "");
        if (code.isEmpty()) return false;
        if (!code.equals(checkedCode)) { checkedResult = Premium.valid(phone(c), code); checkedCode = code; }
        return checkedResult;
    }

    /** Меняет одноразовый код на активацию. Ответ в главном потоке: null, если всё получилось, иначе текст ошибки. */
    static void redeem(Context context, String code, java.util.function.Consumer<String> done) {
        Context c = context.getApplicationContext();
        String phone = phone(c);
        new Thread(() -> {
            String error, activation = "";
            try {
                org.json.JSONObject r = Sync.post("admin/api/redeem", new org.json.JSONObject().put("code", code).put("phone", phone).put("key", Store.userKey(c)));
                activation = r.optString("activation");
                error = activation.isEmpty() ? r.optString("error", "Сервер ответил непонятно") : null;
            } catch (IOException | org.json.JSONException e) {
                error = "Нет связи с сервером. Проверь интернет и попробуй ещё раз";
            }
            String text = activation, problem = error;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
                    done.accept(problem != null ? problem : activate(c, text) ? null : "Активация не подошла. Напиши продавцу"));
        }).start();
    }

    static boolean activate(Context c, String text) {
        if (!Premium.valid(phone(c), text)) return false;
        Store.prefs(c).edit().putString("premium", text).apply();
        return true;
    }

    /** Номер для активации: отпечаток, по которому нельзя узнать ни телефон, ни человека. Переустановку переживает. */
    static String phone(Context c) {
        String id = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(("raspisanie:" + id).getBytes("UTF-8"));
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < 10; i++) s.append(i == 5 ? "-" : "").append(Theme.ABC.charAt(h[i] & 31));
            return s.toString();
        } catch (java.security.NoSuchAlgorithmException | java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------- шрифты ----------

    static File fontFile(Context c) { return new File(c.getFilesDir(), "font.ttf"); }

    static Typeface typeface(Context c, int font) {
        try {
            if (font == OWN) return Typeface.createFromFile(fontFile(c));
            if (RES[font] != 0) return c.getResources().getFont(RES[font]);
        } catch (RuntimeException e) {
            return Typeface.DEFAULT;
        }
        return font < FAMILY.length && FAMILY[font] != null ? Typeface.create(FAMILY[font], Typeface.NORMAL) : Typeface.DEFAULT;
    }

    static float scale(int font) { return SCALE[font]; }

    /** Виджет и уведомление рисует система и свой шрифт не возьмёт, поэтому отдаём ей готовую картинку. Белую: цвет накладывается потом. */
    Bitmap textImage(Context c, String s, float size, boolean bold, int maxWidth) {
        float d = c.getResources().getDisplayMetrics().density;
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        Typeface t = Typeface.create(typeface(c, font), bold ? Typeface.BOLD : Typeface.NORMAL);
        p.setTypeface(t);
        p.setFakeBoldText(bold && !t.isBold());
        p.setTextSize(size * SCALE[font] * d);
        p.setColor(0xFFFFFFFF);
        String line = TextUtils.ellipsize(s, p, maxWidth * d, TextUtils.TruncateAt.END).toString();
        // высота как у обычного текста этого размера: размашистый шрифт не должен раздвинуть строки
        int h = Math.max(1, Math.round(size * 1.22f * d));
        Paint.FontMetrics m = p.getFontMetrics();
        float tall = m.descent - m.ascent, k = Math.min(1, h * 1.12f / tall);
        p.setTextSize(p.getTextSize() * k);
        m = p.getFontMetrics();
        Bitmap b = Bitmap.createBitmap(Math.max(1, (int) Math.ceil(p.measureText(line)) + Math.round(3 * d)), h, Bitmap.Config.ARGB_8888);
        b.setDensity(c.getResources().getDisplayMetrics().densityDpi);
        new Canvas(b).drawText(line, d, (h - m.ascent - m.descent) / 2, p);
        return b;
    }

    static void importFont(Context c, Uri uri) throws IOException {
        File tmp = new File(c.getFilesDir(), "font.tmp");
        try {
            try (InputStream in = c.getContentResolver().openInputStream(uri); FileOutputStream out = new FileOutputStream(tmp)) {
                if (in == null) throw new IOException("нет файла");
                byte[] buf = new byte[16384];
                long total = 0;
                for (int n; (n = in.read(buf)) > 0; ) {
                    if ((total += n) > 20_000_000) throw new IOException("слишком большой файл");
                    out.write(buf, 0, n);
                }
            }
            // у повреждённого файла Android молча вернёт обычный шрифт или null
            Typeface t = new Typeface.Builder(tmp).build();
            if (t == null || t.equals(Typeface.DEFAULT)) throw new IOException("это не шрифт");
            if (!tmp.renameTo(fontFile(c))) throw new IOException("не сохранился");
        } catch (RuntimeException e) {
            throw new IOException(e);
        } finally {
            tmp.delete();
        }
    }

    // ---------- фото ----------

    static File photo(Context c) { return new File(c.getFilesDir(), "photo.jpg"); }
    static Bitmap appBitmap(Context c) { return BitmapFactory.decodeFile(photo(c).getPath()); }

    /** Размеры маленькие: слишком тяжёлые виджет и уведомление система не покажет. */
    Bitmap widgetBitmap(Context c) { return part(c, "photo_w2.jpg", 800, 400); }
    Bitmap noteBitmap(Context c) { return part(c, "photo_n2.jpg", 640, 280); }

    private Bitmap part(Context c, String name, int w, int h) {
        File f = new File(c.getFilesDir(), name);
        if (!f.exists()) {
            Bitmap b = appBitmap(c);
            if (b == null) return null;
            Bitmap cut = crop(b, (float) w / h, focus);
            try {
                write(c, cut.getWidth() > w ? Bitmap.createScaledBitmap(cut, w, h, true) : cut, f);
            } catch (IOException e) {
                return null;
            }
        }
        return BitmapFactory.decodeFile(f.getPath());
    }

    /** Вырезает часть нужной формы. focus двигает рамку по той стороне, которая не помещается. */
    static Bitmap crop(Bitmap b, float aspect, int focus) {
        int w = Math.max(1, Math.min(b.getWidth(), Math.round(b.getHeight() * aspect))), h = Math.max(1, Math.min(b.getHeight(), Math.round(w / aspect)));
        return Bitmap.createBitmap(b, (b.getWidth() - w) * focus / 100, (b.getHeight() - h) * focus / 100, w, h);
    }

    /** Нарезка устарела: сменилось фото или видимая часть. */
    static void forgetParts(Context c) {
        for (String n : new String[]{"photo_w2.jpg", "photo_n2.jpg", "photo_widget.jpg", "photo_note.jpg"}) new File(c.getFilesDir(), n).delete();
    }

    static void deletePhoto(Context c) { photo(c).delete(); forgetParts(c); }

    /** Сохраняет уменьшенную копию: оригинал потом можно удалить. Вызывать не из главного потока. */
    static void importPhoto(Context c, Uri uri) throws IOException {
        try {
            Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.getContentResolver(), uri), (d, info, src) -> {
                int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                float k = Math.min(1f, 2000f / Math.max(w, h));
                d.setTargetSize(Math.max(1, Math.round(w * k)), Math.max(1, Math.round(h * k)));
                d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
            write(c, b, photo(c));
            forgetParts(c);
        } catch (RuntimeException | OutOfMemoryError e) {
            throw new IOException(e);
        }
    }

    private static void write(Context c, Bitmap b, File to) throws IOException {
        File tmp = new File(c.getFilesDir(), to.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            if (!b.compress(Bitmap.CompressFormat.JPEG, 88, out)) throw new IOException("не сохранилось");
        }
        if (!tmp.renameTo(to)) throw new IOException("не сохранилось");
    }
}
