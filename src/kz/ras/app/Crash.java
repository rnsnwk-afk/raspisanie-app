package kz.ras.app;

import android.content.Context;
import android.os.Build;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/** Отчёт о вылете: записываем на телефон, отправляем при следующем запуске. Хранится только последний. */
final class Crash {
    private static final int LIMIT = 6000;
    private static File file(Context c) { return new File(c.getFilesDir(), "crash.json"); }

    static void install(Context c) {
        Thread.UncaughtExceptionHandler system = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                save(c, e);
            } catch (Throwable x) {             // здесь нельзя упасть ещё раз: система должна узнать о первой ошибке
                Log.w("Raspisanie", "crash", x);
            }
            if (system != null) system.uncaughtException(t, e);
        });
        if (file(c).exists()) new Thread(() -> send(c)).start();
    }

    static void save(Context c, Throwable e) throws IOException, JSONException {
        JSONObject o = new JSONObject().put("version", Sync.myName(c)).put("android", Build.VERSION.SDK_INT)
                .put("model", Build.MANUFACTURER + " " + Build.MODEL).put("trace", trace(e));
        Files.write(file(c).toPath(), o.toString().getBytes("UTF-8"));
    }

    /** Не из главного потока. Без связи отчёт останется до следующего раза. */
    static synchronized boolean send(Context c) {
        File f = file(c);
        if (!f.exists()) return false;
        long when = f.lastModified();
        boolean drop = System.currentTimeMillis() - when > 7 * 24 * Sync.HOUR, ok = false;
        try {
            JSONObject o = new JSONObject(new String(Files.readAllBytes(f.toPath()), "UTF-8"));
            ok = Sync.post("admin/api/crash", o.put("key", Store.userKey(c)).put("class", Store.classId(c))).optBoolean("ok");
        } catch (JSONException e) {
            drop = true;                        // файл записался не до конца
        } catch (IOException e) {
            Log.w("Raspisanie", "crash", e);
        }
        if ((ok || drop) && f.lastModified() == when) f.delete();
        return ok;
    }

    static String trace(Throwable e) {
        StringBuilder s = new StringBuilder();
        for (int depth = 0; e != null && depth < 4; e = e.getCause(), depth++) {
            String m = String.valueOf(e.getMessage()).replaceAll("\\s+", " ");
            s.append(depth == 0 ? "" : "Caused by: ").append(e.getClass().getName()).append(": ").append(m.length() > 200 ? m.substring(0, 200) : m).append('\n');
            StackTraceElement[] st = e.getStackTrace();
            for (int i = 0; i < st.length && i < 25; i++)
                s.append("at ").append(st[i].getClassName()).append('.').append(st[i].getMethodName()).append(':').append(st[i].getLineNumber()).append('\n');
        }
        return s.length() > LIMIT ? s.substring(0, LIMIT) : s.toString();
    }
}
