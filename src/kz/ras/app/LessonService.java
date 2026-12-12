package kz.ras.app;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Работает только во время уроков. Одних будильников мало: OPPO их задерживает, и отсчёт уходит в минус.
 * Служба меняет урок сама, а после сна телефона сверяется сразу при включении экрана.
 */
public class LessonService extends Service {
    static volatile boolean running;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable check = this::check;
    private final BroadcastReceiver wakeups = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { check(); }
    };

    @Override public void onCreate() {
        super.onCreate();
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_TIME_TICK);
        registerReceiver(wakeups, f);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        try {
            startForeground(Updater.NOTE_ID, Updater.note(this, Updater.now(this)));
        } catch (RuntimeException e) {          // система не разрешила: остаются будильники
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        Updater.update(this);                   // если уроки уже кончились, сам остановит службу
        check();
        return START_STICKY;
    }

    /** Перерисовывает, только если урок сменился: смахнутое уведомление не возвращается до звонка. */
    private void check() {
        handler.removeCallbacks(check);
        if (!running) return;
        LocalDateTime now = LocalDateTime.now();
        if (Updater.wake == null || !now.isBefore(Updater.wake)) Updater.update(this);
        Sync.maybe(this, Sync.HOUR);
        if (running) handler.postDelayed(check, Math.max(50, Duration.between(LocalDateTime.now(), Updater.wake).toMillis() + 20));
    }

    @Override public void onDestroy() {
        running = false;
        handler.removeCallbacks(check);
        unregisterReceiver(wakeups);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
