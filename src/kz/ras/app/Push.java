package kz.ras.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Мгновенный сигнал «на сервере новое». Сам текст не несёт: приложение скачивает всё со своего сервера. */
public class Push extends FirebaseMessagingService {
    /** Подписка на сигналы своего класса. Без сервисов Google просто не сработает, останется обычная проверка. */
    static void subscribe(Context c) {
        if (FirebaseApp.getApps(c).isEmpty() || !Store.welcomed(c)) return;
        SharedPreferences p = Store.prefs(c);
        String want = "class_" + Store.classId(c), have = p.getString("topic", "");
        if (want.equals(have)) return;
        if (!have.isEmpty()) FirebaseMessaging.getInstance().unsubscribeFromTopic(have);
        FirebaseMessaging.getInstance().subscribeToTopic(want).addOnCompleteListener(t -> {
            if (t.isSuccessful()) p.edit().putString("topic", want).apply();
            else android.util.Log.w("Raspisanie", "push", t.getException());
        });
    }

    /** Вызывается не в главном потоке. Ждём загрузку, пока система даёт нам время, иначе она может усыпить приложение на полпути. */
    @Override public void onMessageReceived(RemoteMessage m) {
        CountDownLatch done = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> Sync.fresh(this, done::countDown));
        try {
            done.await(18, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
