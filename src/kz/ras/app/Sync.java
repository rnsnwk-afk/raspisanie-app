package kz.ras.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Скачивает общее расписание, меняет код Premium на активацию и раз в день сообщает свой номер, класс и версию. Отчёты о вылетах шлёт Crash. */
public class Sync extends JobService {
    /** Откуда качать. Можно добавить запасные адреса, они пробуются по порядку. */
    private static final String[] HOSTS = {"https://your-domain.example/"};
    static final long HOUR = 3600_000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean busy;
    private static long lastTry;

    interface Done { void done(boolean ok); }
    /** Открытый экран приложения: перечитать расписание. */
    static Runnable onChange;

    /** Проверяет, если прошлая удачная проверка была давно. Вызывать из главного потока. */
    static void maybe(Context c, long gap) {
        long now = System.currentTimeMillis();
        if (Math.abs(now - Store.synced(c)) < gap || Math.abs(now - lastTry) < 5 * 60_000) return;
        run(c, ok -> { });
    }

    /** По сигналу сервера. Если проверка как раз идёт, она могла застать старое, поэтому повторяем после неё. */
    static void fresh(Context c, Runnable done) {
        if (busy) { MAIN.postDelayed(() -> fresh(c, done), 1500); return; }
        run(c, ok -> done.run());
    }

    static void run(Context context, Done cb) {
        if (busy) { cb.done(false); return; }
        busy = true;
        lastTry = System.currentTimeMillis();
        Context c = context.getApplicationContext();
        String id = Store.classId(c);
        new Thread(() -> {
            String text = null, list = grades();
            for (String host : HOSTS) {
                try {
                    String t = new String(get(host + file(id), 200_000), "UTF-8");
                    School.parse(t);
                    text = t;
                    break;
                } catch (IOException | RuntimeException e) {
                    android.util.Log.w("Raspisanie", host, e);
                }
            }
            if (text != null) { hello(c); Crash.send(c); }
            String got = text;
            MAIN.post(() -> {
                busy = false;
                if (list != null) Store.saveGrades(c, list);
                if (got != null && id.equals(Store.classId(c))) apply(c, got);   // класс могли сменить, пока качали
                cb.done(got != null);
            });
        }).start();
    }

    private static void apply(Context c, String text) {
        School fresh = School.parse(text), old = Store.school(c);
        Store.setSynced(c);
        // запасной адрес может отдать старую копию
        if (fresh.data < old.data || fresh.appCode < old.appCode) return;
        if (text.equals(Store.schoolText(c))) return;   // ничего нового: виджет и уведомление не трогаем
        Timetable t = Store.load(c);
        t.merge(old.table, fresh.table);
        Store.saveSchool(c, text);
        Store.save(c, t);
        Updater.update(c);
        if (onChange != null) onChange.run();
        tellAboutApp(c, fresh);
        tellNotice(c, fresh.noticeOn(java.time.LocalDate.now()));
    }

    /** Получает номер или отмечается раз в день. Не из главного потока. Неудача не страшна: повторим при следующей проверке. */
    static synchronized void hello(Context c) {
        if (!Store.welcomed(c)) return;         // класс ещё не выбран
        String mark = java.time.LocalDate.now() + " " + Store.classId(c) + " " + myName(c);
        if (Store.userId(c) > 0 && mark.equals(Store.userMark(c))) return;
        try {
            int id = post("admin/api/hello", new org.json.JSONObject().put("key", Store.userKey(c)).put("class", Store.classId(c)).put("version", myName(c))).optInt("id");
            if (id > 0) Store.setUserId(c, id, mark);
        } catch (IOException | org.json.JSONException e) {
            android.util.Log.w("Raspisanie", "hello", e);
        }
    }

    /** 9Д живёт в старом файле: его читают и прежние версии приложения. */
    static String file(String classId) { return classId.equals(Store.FIRST_CLASS) ? "update.json" : "c/" + classId + ".json"; }

    /** Список открытых классов. Пустая строка: его ещё нет, null: нет связи. Не из главного потока. */
    static String grades() {
        try {
            return new String(get(HOSTS[0] + "classes.json", 50_000), "UTF-8");
        } catch (IOException e) {
            return "HTTP 404".equals(e.getMessage()) ? "" : null;
        }
    }

    /** Расписание класса целиком. Не из главного потока. */
    static String download(String classId) throws IOException {
        String t = new String(getFile(file(classId)), "UTF-8");
        try {
            School.parse(t);
        } catch (IllegalArgumentException e) {
            throw new IOException(e);
        }
        return t;
    }

    private static byte[] getFile(String name) throws IOException { return get(HOSTS[0] + name, 200_000); }

    static org.json.JSONObject post(String path, org.json.JSONObject body) throws IOException, org.json.JSONException {
        HttpURLConnection h = (HttpURLConnection) new URL(HOSTS[0] + path).openConnection();
        h.setConnectTimeout(10_000);
        h.setReadTimeout(20_000);
        h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/json");
        h.setRequestProperty("X-Ras", "1");
        try {
            byte[] b = body.toString().getBytes("UTF-8");
            h.setFixedLengthStreamingMode(b.length);
            h.getOutputStream().write(b);
            InputStream in = h.getResponseCode() < 400 ? h.getInputStream() : h.getErrorStream();
            if (in == null) throw new IOException("HTTP " + h.getResponseCode());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0 && out.size() < 20_000; ) out.write(buf, 0, n);
            return new org.json.JSONObject(out.toString("UTF-8"));
        } finally {
            h.disconnect();
        }
    }

    static byte[] get(String url, int limit) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(10_000);
        h.setReadTimeout(15_000);
        h.setUseCaches(false);
        try {
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            InputStream in = h.getInputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > limit) throw new IOException("слишком большой файл");
            }
            return out.toByteArray();
        } finally {
            h.disconnect();
        }
    }

    /** Ссылка на новую версию: её скачивает браузер, самому приложению право на установку не нужно. */
    static String appUrl(School s) { return HOSTS[0] + s.appFile; }

    static int myCode(Context c) { return (int) me(c).getLongVersionCode(); }
    static String myName(Context c) { return me(c).versionName; }

    private static android.content.pm.PackageInfo me(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Объявление класса: один раз на каждый новый текст. */
    private static void tellNotice(Context c, String text) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (text.isEmpty()) { nm.cancel(3); Store.setSeenNotice(c, ""); return; }
        if (text.equals(Store.seenNotice(c))) return;
        Store.setSeenNotice(c, text);
        nm.createNotificationChannel(new NotificationChannel("notices", "Объявления", NotificationManager.IMPORTANCE_DEFAULT));
        nm.notify(3, new Notification.Builder(c, "notices").setSmallIcon(R.drawable.ic_bell).setColor(c.getColor(R.color.icon_bg))
                .setContentTitle("Объявление").setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true).build());
    }

    /** Одно тихое уведомление на каждую новую версию. */
    private static void tellAboutApp(Context c, School s) {
        if (s.appCode <= myCode(c) || Store.told(c) >= s.appCode) return;
        Store.setTold(c, s.appCode);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("updates", "Новые версии", NotificationManager.IMPORTANCE_LOW));
        nm.notify(2, new Notification.Builder(c, "updates").setSmallIcon(R.drawable.ic_download).setColor(c.getColor(R.color.icon_bg))
                .setContentTitle("Вышла версия " + s.appName).setContentText("Нажми, чтобы обновить приложение")
                .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true).build());
    }

    // ---------- проверка в фоне раз в 6 часов ----------

    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js.getPendingJob(1) == null)
            js.schedule(new JobInfo.Builder(1, new ComponentName(c, Sync.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(6 * HOUR).setPersisted(true).build());
    }

    @Override public boolean onStartJob(JobParameters p) { run(this, ok -> jobFinished(p, false)); return true; }
    @Override public boolean onStopJob(JobParameters p) { return false; }
}
