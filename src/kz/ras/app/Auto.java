package kz.ras.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Build;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** Premium: предупреждение перед уроком, вечером план на завтра, вибрация вместо звонка на уроках. */
final class Auto {
    static final String WARN = "kz.ras.app.WARN", EVENING = "kz.ras.app.EVENING";

    /** Вызывается при каждом обновлении: на звонке, при открытии, после перезагрузки. */
    static void update(Context c, Timetable.State st, LocalDateTime now) {
        SharedPreferences p = Store.prefs(c);
        boolean on = Extras.isActive(c);
        ringer(c, p, st, on && p.getBoolean("autoSilent", false));

        int before = on ? p.getInt("warn", 0) : 0;
        boolean waiting = st.kind == Timetable.Kind.BREAK || st.kind == Timetable.Kind.BEFORE;
        LocalDateTime at = before > 0 && waiting ? st.target.minusMinutes(before) : null;
        alarm(c, WARN, at != null && at.isAfter(now) ? at : null);

        int hour = on ? p.getInt("evening", 0) : 0;
        if (hour == 0) { alarm(c, EVENING, null); return; }
        LocalDateTime tonight = now.toLocalDate().atTime(hour, 0);
        // если телефон проспал нужный час, напоминаем при первой возможности до 23:00
        if (!now.isBefore(tonight) && now.getHour() < 23) evening(c, p, now.toLocalDate());
        alarm(c, EVENING, now.isBefore(tonight) ? tonight : tonight.plusDays(1));
    }

    private static void alarm(Context c, String action, LocalDateTime at) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = PendingIntent.getBroadcast(c, 0, new Intent(c, TickReceiver.class).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (at == null) { am.cancel(pi); return; }
        long ms = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi);
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi);
    }

    // ---------- скоро урок ----------

    static void warn(Context c) {
        LocalDateTime now = LocalDateTime.now();
        Timetable.State st = Updater.now(c);
        int before = Extras.isActive(c) ? Store.prefs(c).getInt("warn", 0) : 0;
        if (before == 0 || st.target == null || st.kind == Timetable.Kind.LESSON) return;
        long left = java.time.Duration.between(now, st.target).getSeconds();
        if (left < 10 || left > before * 60 + 30) return;      // будильник опоздал или расписание изменилось
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel("warn", "Скоро урок", NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(null, null);
        ch.enableVibration(true);
        ch.setVibrationPattern(new long[]{0, 250, 150, 250});
        nm.createNotificationChannel(ch);
        nm.notify(4, new Notification.Builder(c, "warn").setSmallIcon(Icons.now(st)).setColor(c.getColor(R.color.icon_bg))
                .setContentTitle("Урок через " + Math.max(1, Math.round(left / 60f)) + " мин")
                .setContentText(st.detail.isEmpty() ? st.title : st.title + ", " + st.detail)
                .setContentIntent(open(c)).setAutoCancel(true).setTimeoutAfter(left * 1000).build());
    }

    private static PendingIntent open(Context c) {
        return PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    // ---------- вечером: план на завтра ----------

    private static void evening(Context c, SharedPreferences p, LocalDate today) {
        if (today.toString().equals(p.getString("eveningDone", ""))) return;
        p.edit().putString("eveningDone", today.toString()).apply();
        String[] plan = Store.load(c).dayPlan(today.plusDays(1));
        if (plan == null) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("evening", "План на завтра", NotificationManager.IMPORTANCE_DEFAULT));
        nm.notify(5, new Notification.Builder(c, "evening").setSmallIcon(R.drawable.ic_moon).setColor(c.getColor(R.color.icon_bg))
                .setContentTitle(plan[0]).setContentText(plan[1]).setStyle(new Notification.BigTextStyle().bigText(plan[2]))
                .setContentIntent(open(c)).setAutoCancel(true).build());
    }

    // ---------- вибрация на уроке ----------

    /** Переключает один раз в начале урока и возвращает звук, только если сама его выключила. */
    private static void ringer(Context c, SharedPreferences p, Timetable.State st, boolean on) {
        AudioManager am = c.getSystemService(AudioManager.class);
        String lesson = on && st.kind == Timetable.Kind.LESSON ? st.target.toString() : "";
        String last = p.getString("ringerLesson", "");
        if (lesson.equals(last)) return;
        try {
            if (!lesson.isEmpty()) {
                if (am.getRingerMode() == AudioManager.RINGER_MODE_NORMAL) {
                    am.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
                    p.edit().putBoolean("ringerMine", true).apply();
                }
            } else if (p.getBoolean("ringerMine", false)) {
                if (am.getRingerMode() == AudioManager.RINGER_MODE_VIBRATE) am.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
                p.edit().putBoolean("ringerMine", false).apply();
            }
        } catch (SecurityException e) {
            return;                             // включён режим «Не беспокоить»: попробуем при следующем обновлении
        }
        p.edit().putString("ringerLesson", lesson).apply();
    }
}
