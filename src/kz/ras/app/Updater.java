package kz.ras.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.SystemClock;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

/** Перерисовывает виджет и уведомление и ставит будильник на следующий звонок. Отсчёт секунд ведёт сама система. */
final class Updater {
    private static final String CHANNEL = "lessons";
    static final int NOTE_ID = 1;
    /** Когда показанное устареет. */
    static volatile LocalDateTime wake;

    static void update(Context c) {
        Timetable.State st = now(c);
        wake = st.wake;
        schedule(c, st);
        widgets(c, st);
        notification(c, st);
        Auto.update(c, st, LocalDateTime.now());
    }

    static Timetable.State now(Context c) { return Store.load(c).at(LocalDateTime.now()); }

    private static long millis(LocalDateTime t) { return t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(); }

    private static void schedule(Context c, Timetable.State st) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = PendingIntent.getBroadcast(c, 0, new Intent(c, TickReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long at = millis(st.wake);
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
    }

    private static PendingIntent open(Context c) {
        return PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    private static void timer(RemoteViews v, Timetable.State st) {
        long base = SystemClock.elapsedRealtime() + millis(st.target) - System.currentTimeMillis();
        v.setChronometerCountDown(R.id.timer, true);
        v.setChronometer(R.id.timer, base, null, true);
    }

    private static void widgets(Context c, Timetable.State st) {
        AppWidgetManager wm = AppWidgetManager.getInstance(c);
        ComponentName me = new ComponentName(c, ScheduleWidget.class);
        if (wm.getAppWidgetIds(me).length == 0) return;
        Extras x = new Extras(c);
        Bitmap photo = x.widgetPhoto ? x.widgetBitmap(c) : null;
        try {
            wm.updateAppWidget(me, views(c, st, x, photo));
        } catch (IllegalArgumentException e) {   // на этом телефоне фото не помещается в память виджета
            wm.updateAppWidget(me, views(c, st, x, null));
        }
    }

    private static RemoteViews views(Context c, Timetable.State st, Extras x, Bitmap photo) {
        RemoteViews full = widget(c, st, R.layout.widget, x, photo);
        if (Build.VERSION.SDK_INT < 31) return full;
        Map<SizeF, RemoteViews> sizes = new HashMap<>();
        sizes.put(new SizeF(100, 40), widget(c, st, R.layout.widget_row, x, photo));
        sizes.put(new SizeF(100, 120), widget(c, st, R.layout.widget_small, x, photo));
        sizes.put(new SizeF(230, 112), full);
        return new RemoteViews(sizes);
    }

    private static RemoteViews widget(Context c, Timetable.State st, int layout, Extras x, Bitmap photo) {
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);
        Look look = new Look(c);
        int[] all = look.outside(c);
        boolean row = layout == R.layout.widget_row;
        boolean full = layout == R.layout.widget;
        int wide = full ? 190 : row ? 210 : 150;
        line(c, v, x, R.id.title, R.id.title_image, row && !st.detail.isEmpty() ? st.title + ", " + st.detail : st.title, full ? 21 : 16, true, wide);
        line(c, v, x, R.id.next, R.id.next_image, row && st.kind == Timetable.Kind.BREAK ? "Перемена · " + st.next : st.next, full ? 14 : 12, false, full ? 290 : wide);
        boolean pause = st.kind == Timetable.Kind.BREAK;
        if (!row) {
            line(c, v, x, R.id.label, R.id.label_image, st.label, full ? 13 : 12, false, wide);
            line(c, v, x, R.id.detail, R.id.detail_image, st.detail, full ? 15 : 13, false, wide);
            v.setTextViewText(R.id.timer_label, st.timerLabel);
            look.widget(all, v, R.id.label, "setTextColor", pause ? Theme.W_BREAK : Theme.W_LABEL);
            look.widget(all, v, R.id.label_image, "setColorFilter", pause ? Theme.W_BREAK : Theme.W_LABEL);
            look.widget(all, v, R.id.detail_image, "setColorFilter", Theme.W_ROOM);
            look.widget(all, v, R.id.detail, "setTextColor", Theme.W_ROOM);
            look.widget(all, v, R.id.timer_label, "setTextColor", Theme.W_NEXT);
        }
        if (full) {
            v.setImageViewResource(R.id.subject, Icons.now(st));
            look.widget(all, v, R.id.subject, "setColorFilter", pause ? Theme.W_BREAK : Theme.W_LABEL);
        }
        if (layout == R.layout.widget) look.widget(all, v, R.id.divider, "setBackgroundColor", Theme.W_LINE);
        look.widget(all, v, R.id.title, "setTextColor", Theme.W_TITLE);
        look.widget(all, v, R.id.title_image, "setColorFilter", Theme.W_TITLE);
        look.widget(all, v, R.id.next_image, "setColorFilter", Theme.W_NEXT);
        look.widget(all, v, R.id.next, "setTextColor", Theme.W_NEXT);
        look.widget(all, v, R.id.timer, "setTextColor", pause ? Theme.W_BREAK : Theme.W_TIMER);
        look.widget(all, v, R.id.back, "setColorFilter", Theme.W_BG);
        v.setViewVisibility(R.id.photo, photo == null ? View.GONE : View.VISIBLE);
        if (photo != null) v.setImageViewBitmap(R.id.photo, photo);
        v.setInt(R.id.back, "setImageAlpha", photo == null ? 255 : x.dim * 255 / 100);
        v.setViewVisibility(R.id.timer_box, st.target == null ? View.GONE : View.VISIBLE);
        if (st.target != null) timer(v, st);
        else v.setChronometer(R.id.timer, SystemClock.elapsedRealtime(), null, false);
        v.setOnClickPendingIntent(R.id.root, open(c));
        return v;
    }

    /** Строка обычным текстом или картинкой, если выбран свой шрифт. Размеры в dp. */
    private static void line(Context c, RemoteViews v, Extras x, int text, int image, String s, float size, boolean bold, int maxWidth) {
        boolean own = x.font != 0 && !s.isEmpty();
        v.setTextViewText(text, s);
        v.setViewVisibility(text, own || s.isEmpty() ? View.GONE : View.VISIBLE);
        v.setViewVisibility(image, own ? View.VISIBLE : View.GONE);
        if (!own) return;
        v.setImageViewBitmap(image, x.textImage(c, s, size, bold, maxWidth));
        v.setContentDescription(image, s);      // чтобы картинку читал TalkBack
    }

    private static RemoteViews note(Context c, Timetable.State st, int layout, String next) {
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);
        v.setViewVisibility(R.id.detail, st.detail.isEmpty() ? View.GONE : View.VISIBLE);
        Extras x = new Extras(c);
        boolean big = layout == R.layout.notification_big;
        line(c, v, x, R.id.title, R.id.title_image, st.title, big ? 19 : 14, true, big ? 125 : 130);
        line(c, v, x, R.id.detail, R.id.detail_image, st.detail, big ? 18 : 13, false, big ? 125 : 130);
        line(c, v, x, R.id.next, R.id.next_image, next, big ? 14 : 11, false, big ? 225 : 130);
        if (st.target != null) timer(v, st);
        else v.setViewVisibility(R.id.timer, View.GONE);
        Look.note(new Look(c).outside(c), v);
        Bitmap photo = x.notePhoto ? x.noteBitmap(c) : null;
        v.setViewVisibility(R.id.photo, photo == null ? View.GONE : View.VISIBLE);
        if (photo != null) v.setImageViewBitmap(R.id.photo, photo);
        v.setInt(R.id.back, "setImageAlpha", photo == null ? 255 : x.dim * 255 / 100);
        return v;
    }

    private static void notification(Context c, Timetable.State st) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (!st.notify || !Store.notifyOn(c) || !nm.areNotificationsEnabled()) {
            if (LessonService.running) {
                LessonService.running = false;
                c.stopService(new Intent(c, LessonService.class));
            }
            nm.cancel(NOTE_ID);
            return;
        }
        // Одинаковое уведомление заново не показываем: в открытой шторке это видно как мигание
        long base = SystemClock.elapsedRealtime() + millis(st.target) - System.currentTimeMillis();
        String look = signature(c, st);
        if (!look.equals(shown) || Math.abs(base - shownBase) > 1500 || !visible(nm)) {
            nm.notify(NOTE_ID, note(c, st));
            shown = look;
            shownBase = base;                   // сдвинется, если на телефоне перевели часы
        }
        if (!LessonService.running) {
            try {
                c.startForegroundService(new Intent(c, LessonService.class));
            } catch (IllegalStateException e) {
                // из фона запускать не всегда можно; уведомление уже показано, службу запустит следующий звонок
            }
        }
    }

    private static String shown = "";
    private static long shownBase;

    private static boolean visible(NotificationManager nm) {
        for (android.service.notification.StatusBarNotification n : nm.getActiveNotifications()) if (n.getId() == NOTE_ID) return true;
        return false;
    }

    /** Всё, от чего зависит вид уведомления. */
    private static String signature(Context c, Timetable.State st) {
        Extras x = new Extras(c);
        return String.join("\n", st.kind.name(), st.label, st.title, st.detail, st.next, st.brief, st.timerLabel, st.target.toString(),
                Store.mode(c) + " " + Store.color(c) + " " + Store.custom(c), String.valueOf(c.getResources().getConfiguration().uiMode),
                x.font + " " + (x.font == Extras.OWN ? Extras.fontFile(c).lastModified() : 0),
                x.notePhoto + " " + x.dim + " " + x.focus + " " + (x.notePhoto ? Extras.photo(c).lastModified() : 0));
    }

    static Notification note(Context c, Timetable.State st) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        // Обычная важность, но без звука: «тихие» уведомления система может прятать с экрана блокировки.
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Текущий урок", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.setShowBadge(false);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);

        // Публичная версия с тем же содержимым: её показывают, когда на блокировке включено скрытие уведомлений.
        Notification open = builder(c, st).build();
        return builder(c, st).setPublicVersion(open).build();
    }

    private static Notification.Builder builder(Context c, Timetable.State st) {
        String title = st.detail.isEmpty() ? st.title : st.title + ", " + st.detail;
        if (st.kind != Timetable.Kind.LESSON) title = "Дальше: " + title;
        RemoteViews small = note(c, st, R.layout.notification, st.brief);
        RemoteViews big = note(c, st, R.layout.notification_big, st.next);
        big.setTextViewText(R.id.timer_label, st.timerLabel);
        int[] all = new Look(c).outside(c);
        big.setTextColor(R.id.timer_label, all[Theme.N_NEXT]);

        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(Icons.now(st))
                .setColor(all[Theme.N_BG])
                .setColorized(true)          // где система разрешает, цветной будет вся карточка
                .setContentTitle(title)
                .setContentText(st.next)
                .setSubText(st.label)
                .setStyle(new Notification.DecoratedCustomViewStyle())
                .setCustomContentView(small)
                .setCustomBigContentView(big)
                .setContentIntent(open(c))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_STATUS)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false);
        // если службы нет и система не разбудит нас на звонке, устаревший урок исчезнет, а не уйдёт в минус
        if (st.target != null) b.setTimeoutAfter(Math.max(0, millis(st.target) - System.currentTimeMillis()) + 3000);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b;
    }
}
